package com.letmesleep.app.domain.briefing

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Pure-Kotlin factual news headline composer.
 * Ensures headlines explain WHAT happened using verified notification facts & state changes,
 * never leaking raw contact/group/app names alone as formal lead stories and never chopping words mid-token.
 */
object HeadlineComposer {

    data class ComposedHeadline(
        val title: String,
        val isInsufficientContent: Boolean,
        val allowAsLeadStory: Boolean
    )

    private val genericPlaceholders = setOf(
        "微信", "QQ", "通知", "消息", "新消息", "系统通知", "群聊", "私聊", "会话", "未知", "待确认"
    )
    private val vaguePingWords = setOf(
        "在吗", "在不在", "吗", "?", "？", "嗯", "哦", "看下", "看一下", "出来一下", "发你了", "1", "收到"
    )
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun compose(
        ev: BriefingSourceEvent,
        evMessages: List<BriefingSourceMessage>,
        progression: EventProgressionAnalyzer.ProgressionAnalysis?,
        changeLabel: String?,
        deadlineFriendly: String?,
        zoneId: ZoneId
    ): ComposedHeadline {
        val visibleMsgs = evMessages.filter { it.visibility != "MISSING" && it.content.isNotBlank() }
        val visibleCombined = visibleMsgs.joinToString(" ") { it.content }.trim()

        val allHidden = evMessages.isNotEmpty() && visibleMsgs.isEmpty()
        if (allHidden) {
            val conservativeTitle = if (ev.conversationType == "PRIVATE") {
                "收到来自${ev.conversationLabel}的待确认消息"
            } else {
                "${ev.conversationLabel}有新动态（正文受限）"
            }
            return ComposedHeadline(
                title = smartShortenHeadline(conservativeTitle, 28),
                isInsufficientContent = true,
                allowAsLeadStory = false
            )
        }

        val isVagueOnly = visibleMsgs.isNotEmpty() &&
            visibleMsgs.all { m -> m.content.trim().length <= 5 || m.content.trim() in vaguePingWords } &&
            ev.completionDeadlineAtIso == null &&
            ev.interventionDeadlineAtIso == null

        if (isVagueOnly) {
            val who = visibleMsgs.lastOrNull()?.senderLabel?.takeIf { it.isNotBlank() && it != "未知发信人" }
                ?: ev.conversationLabel
            val t = if (ev.conversationType == "PRIVATE") {
                "收到${who}发来的简短询问"
            } else {
                "${ev.conversationLabel}内有简短提及待回应"
            }
            return ComposedHeadline(
                title = smartShortenHeadline(t, 28),
                isInsufficientContent = true,
                allowAsLeadStory = false
            )
        }

        val cleanedRawTitle = stripSourcePrefixes(ev.title, ev.conversationLabel, evMessages)
        val rawTitleIsNonEventLabel = isNonEventTitle(cleanedRawTitle, ev, evMessages)

        val subject = if (!rawTitleIsNonEventLabel) {
            cleanedRawTitle
        } else {
            extractSubjectFromVisibleMessages(ev, visibleMsgs, visibleCombined)
        }

        if (subject.isNullOrBlank()) {
            val fallbackTitle = if (ev.conversationType == "PRIVATE") {
                "收到一条待确认的私人消息"
            } else {
                "${ev.conversationLabel}收到待确认通知"
            }
            return ComposedHeadline(
                title = smartShortenHeadline(fallbackTitle, 28),
                isInsufficientContent = true,
                allowAsLeadStory = false
            )
        }

        val enriched = enrichSubjectWithChange(
            subject = subject,
            ev = ev,
            visibleCombined = visibleCombined,
            progression = progression,
            changeLabel = changeLabel,
            deadlineFriendly = deadlineFriendly,
            zoneId = zoneId
        )

        val finalTitle = smartShortenHeadline(enriched, maxLen = 28)
        return ComposedHeadline(
            title = finalTitle,
            isInsufficientContent = false,
            allowAsLeadStory = true
        )
    }

    private fun stripSourcePrefixes(
        rawTitle: String,
        convLabel: String,
        msgs: List<BriefingSourceMessage>
    ): String {
        var out = rawTitle.trim()
        if (out.startsWith("$convLabel · ")) out = out.removePrefix("$convLabel · ").trim()
        if (out.startsWith("$convLabel：")) out = out.removePrefix("$convLabel：").trim()
        if (out.startsWith("$convLabel:")) out = out.removePrefix("$convLabel:").trim()
        msgs.map { it.senderLabel }.distinct().forEach { sender ->
            if (out.startsWith("$sender · ")) out = out.removePrefix("$sender · ").trim()
            if (out.startsWith("$sender：")) out = out.removePrefix("$sender：").trim()
        }
        return out
    }

    private fun isNonEventTitle(
        cleanedTitle: String,
        ev: BriefingSourceEvent,
        msgs: List<BriefingSourceMessage>
    ): Boolean {
        if (cleanedTitle.isBlank()) return true
        if (cleanedTitle in genericPlaceholders) return true
        if (cleanedTitle.equals(ev.conversationLabel, ignoreCase = true)) return true
        if (msgs.any { it.senderLabel.isNotBlank() && it.senderLabel.equals(cleanedTitle, ignoreCase = true) }) {
            return true
        }
        // Single short token without any Chinese action/event noun (e.g. "Coren", "Alex")
        val asciiWordOnly = Regex("""^[A-Za-z0-9_.\-]{1,20}$""").matches(cleanedTitle)
        if (asciiWordOnly) return true
        return false
    }

    private fun extractSubjectFromVisibleMessages(
        ev: BriefingSourceEvent,
        visibleMsgs: List<BriefingSourceMessage>,
        combined: String
    ): String? {
        if (combined.isBlank()) return null
        val sender = visibleMsgs.lastOrNull()?.senderLabel
            ?.takeIf { it.isNotBlank() && it != "未知发信人" }
            ?: ev.conversationLabel

        return when {
            combined.contains("查宿舍") || combined.contains("查寝") -> {
                val building = Regex("""(\d+号楼|[一二三四五六七八九十]+号楼|[A-Za-z]\d?栋)""").find(combined)?.value.orEmpty()
                "${building}宿舍检查通知"
            }
            combined.contains("实验报告") -> "实验报告提交安排"
            combined.contains("快递") || combined.contains("丰巢") || combined.contains("驿站") -> {
                val gate = Regex("""([东南西北]门驿站|[东南西北]门丰巢柜?|丰巢柜)""").find(combined)?.value ?: "驿站"
                "${gate}快递待取"
            }
            combined.contains("聚餐") || combined.contains("约饭") || combined.contains("吃晚饭") ->
                "${sender}询问聚餐时间"
            combined.contains("预答辩") || combined.contains("答辩") -> "课题组答辩安排"
            combined.contains("评审会") || combined.contains("例会") || combined.contains("开会") || combined.contains("会议") ->
                "工作会议安排"
            combined.contains("服务器") || combined.contains("维护") ->
                "平台服务器维护动态"
            else -> {
                val lastSnippet = visibleMsgs.last().content
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                if (lastSnippet.length <= 5) null else smartShortenHeadline(lastSnippet, 22)
            }
        }
    }

    private fun enrichSubjectWithChange(
        subject: String,
        ev: BriefingSourceEvent,
        visibleCombined: String,
        progression: EventProgressionAnalyzer.ProgressionAnalysis?,
        changeLabel: String?,
        deadlineFriendly: String?,
        zoneId: ZoneId
    ): String {
        val compactClock = ev.completionDeadlineAtIso ?: ev.interventionDeadlineAtIso
        val hhmmSuffix = compactClock?.let {
            runCatching { Instant.ofEpochMilli(java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()).atZone(zoneId).format(clockFmt) }.getOrNull()
        } ?: deadlineFriendly?.substringAfterLast(" ")

        if (progression?.hasConflict == true) {
            return if (subject.contains("冲突") || subject.contains("待确认")) subject else "${subject}存在不同通知"
        }
        if (ev.status == "CANCELLED" && progression?.isRestored != true) {
            return if (subject.contains("取消")) subject else "${subject}已取消"
        }
        if (progression?.isRestored == true) {
            return if (subject.contains("恢复")) subject else "${subject}已恢复"
        }
        return when (changeLabel) {
            "延期" -> when {
                subject.contains("延") && hhmmSuffix != null && !subject.contains(hhmmSuffix) -> "$subject（至$hhmmSuffix）"
                subject.contains("延") -> subject
                hhmmSuffix != null -> "${subject}延至今日${hhmmSuffix}"
                else -> "${subject}延期"
            }
            "提前" -> when {
                subject.contains("提前") -> subject
                hhmmSuffix != null -> "${subject}提前至$hhmmSuffix"
                else -> "${subject}时间提前"
            }
            "改期" -> when {
                subject.contains("改") || subject.contains("调整") || subject.contains("延") -> subject
                hhmmSuffix != null -> "${subject}改至$hhmmSuffix"
                else -> "${subject}时间调整"
            }
            else -> {
                if (visibleCombined.contains("更换") || visibleCombined.contains("改在")) {
                    val room = Regex("""([A-Za-z]?\d{3,4}室?|\d号楼\d{3}室?|腾讯会议|线上会议)""").find(visibleCombined)?.value
                    if (room != null && !subject.contains(room)) "$subject（地点变更）" else subject
                } else {
                    subject
                }
            }
        }
    }

    /**
     * Trims long titles at punctuation or clean boundaries without severing time, dates, or words.
     */
    fun smartShortenHeadline(raw: String, maxLen: Int = 28): String {
        val clean = raw.replace(Regex("""\s+"""), " ").trim().trimEnd('。', '，', ',', '、', ';', '；')
        if (clean.length <= maxLen) return clean

        val slice = clean.take(maxLen)
        val puncIdx = maxOf(
            slice.lastIndexOf('，'),
            slice.lastIndexOf('；'),
            slice.lastIndexOf('：'),
            slice.lastIndexOf('、'),
            slice.lastIndexOf(' ')
        )
        if (puncIdx >= maxLen / 2) {
            return slice.substring(0, puncIdx).trim()
        }
        // Avoid trailing an unclosed digit or single character from an English token
        var cut = maxLen
        while (cut > maxLen / 2 && cut < clean.length) {
            val prev = clean[cut - 1]
            val next = clean[cut]
            val splitsDigitOrAscii = (prev.isDigit() && (next.isDigit() || next == ':' || next in "时点分日月")) ||
                (prev in 'A'..'Z' || prev in 'a'..'z') && (next in 'A'..'Z' || next in 'a'..'z')
            if (splitsDigitOrAscii) cut-- else break
        }
        return clean.substring(0, cut).trim()
    }
}
