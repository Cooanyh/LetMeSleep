package com.letmesleep.app.domain.briefing

import com.letmesleep.app.ui.components.UiFormatters
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Pure-Kotlin deterministic analyzer for multi-step event progressions.
 *
 * Strictly avoids wiping valid supplemental requirements (e.g., naming rules, logs, materials)
 * with strikethrough when an unrelated deadline is adjusted. Only facts with explicit replacement
 * or active cancellation evidence are marked [BriefingTimelineStep.isSuperseded] = true.
 */
object EventProgressionAnalyzer {

    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val monthDayClockFmt = DateTimeFormatter.ofPattern("M月d日 HH:mm")

    private val supplementKeywords = listOf(
        "补充", "另外", "还需", "还要", "附带", "注意", "命名", "日志",
        "格式", "模板", "材料", "附件", "记得", "顺便", "同时需", "一并"
    )
    private val replacementKeywords = listOf(
        "延后至", "延后到", "推迟至", "推迟到", "顺延至", "顺延到",
        "提前至", "提前到", "改至", "改到", "改为", "调整至", "调整到",
        "变更至", "变更为", "截止时间调整", "改期至", "改期到", "重定为"
    )
    private val timeExplicitKeywords = listOf(
        "延后", "推迟", "顺延", "提前", "改期", "截止时间", "重定为", "时间调", "改到"
    )
    private val modificationKeywords = listOf(
        "修改", "变更", "更换", "换到", "调整为", "更新为", "修订"
    )
    private val cancelKeywords = listOf(
        "取消", "作废", "不用交", "不用去", "不再举行", "停办", "停课", "撤回原安排", "暂不执行"
    )
    private val restoreKeywords = listOf(
        "恢复", "照常", "重新安排", "没有取消", "未取消", "按原计划继续", "继续进行", "重新开放", "仍按"
    )
    private val unconfirmedKeywords = listOf(
        "待定", "待确认", "暂未确定", "尚未确定", "未定", "稍后通知", "另行通知", "不确定", "待核实"
    )
    private val conflictExplicitKeywords = listOf(
        "说法不一", "以哪个为准", "还没统一", "有冲突", "两份通知", "到底", "刚才发错了还是"
    )
    private val timeMentionRegex = Regex("""(\d{1,2}[:：]\d{2}|上午\s*\d{1,2}\s*[点时]|下午\s*\d{1,2}\s*[点时]|今晚\s*\d{1,2}\s*[点时]|今早\s*\d{1,2}\s*[点时]|\d{1,2}点半?)""")
    private val roomMentionRegex = Regex("""([A-Za-z]?\d{3,4}室?|\d号楼\d{3}室?|线上会议|腾讯会议)""")

    data class ProgressionAnalysis(
        val steps: List<BriefingTimelineStep>,
        val hasConflict: Boolean,
        val isRestored: Boolean,
        val activeSupplements: List<String>,
        val collapsedSummary: String,
        val finalEffectiveStatus: String,
        val isExpandedByDefault: Boolean
    )

    fun analyze(
        ev: BriefingSourceEvent,
        evMessages: List<BriefingSourceMessage>,
        evDecisions: List<BriefingSourceDecision>,
        sessionStartMillis: Long,
        sessionEndMillis: Long,
        zoneId: ZoneId,
        referenceNowMillis: Long
    ): ProgressionAnalysis? {
        val hasMultiMsgs = evMessages.size >= 2
        val hasMultiDecs = evDecisions.size >= 2
        val isCancelledOrUpdated = ev.status in setOf("UPDATED", "CANCELLED", "RESOLVED")
        if (!hasMultiMsgs && !hasMultiDecs && ev.revision <= 1 && !isCancelledOrUpdated) {
            return null
        }

        val endDate = Instant.ofEpochMilli(sessionEndMillis).atZone(zoneId).toLocalDate()
        val deadlineFriendly = formatDeadlineFriendly(ev, referenceNowMillis, zoneId)
        val deadlineIso = ev.completionDeadlineAtIso ?: ev.interventionDeadlineAtIso
        val deadlinePassed = isDeadlinePassed(deadlineIso, referenceNowMillis)

        if (evMessages.isEmpty() && evDecisions.size < 2) {
            return null
        }

        val classified = if (evMessages.size >= 2) {
            classifyMessages(ev, evMessages, sessionStartMillis, endDate, zoneId)
        } else {
            classifyDecisions(ev, evDecisions, evMessages.lastOrNull(), endDate, zoneId)
        }

        val hasConflict = classified.hasConflict
        val isRestored = classified.isRestored
        val activeSupplements = classified.activeSupplements
        val isCancelled = ev.status == "CANCELLED" && !isRestored
        val isResolved = ev.status == "RESOLVED"

        val finalEffectiveStatus = when {
            hasConflict -> "通知存在不一致表述，请核对最新原始消息后确认。"
            isCancelled -> "该事项已确认取消，此前安排不再执行。"
            isResolved -> "该事项已处理完成。"
            isRestored && deadlineFriendly != null -> "事项已恢复执行，最新确认截止：$deadlineFriendly。"
            isRestored -> "事项已恢复，请按最新确认安排执行。"
            deadlinePassed && deadlineFriendly != null -> "原截止时间（$deadlineFriendly）已过，处理状态待确认。"
            deadlineFriendly != null && activeSupplements.isNotEmpty() ->
                "当前截止：$deadlineFriendly（此前有效补充要求仍保留）"
            deadlineFriendly != null -> "当前有效要求：请于 $deadlineFriendly 前处理。"
            classified.steps.any { it.changeKind == EventChangeKind.UNCONFIRMED } ->
                "关键安排尚未最终确认，建议留意后续更新。"
            else -> UiFormatters.humanizeText(ev.reason, zoneId).ifBlank { "事件安排已按最新进展更新。" }
        }

        val collapsedSummary = buildCollapsedSummary(
            ev = ev,
            steps = classified.steps,
            hasConflict = hasConflict,
            isCancelled = isCancelled,
            isRestored = isRestored,
            activeSupplements = activeSupplements,
            deadlineFriendly = deadlineFriendly,
            deadlinePassed = deadlinePassed
        )

        val isExpandedByDefault = hasConflict ||
            isCancelled ||
            isRestored ||
            ev.risk in setOf("CRITICAL", "HIGH")

        return ProgressionAnalysis(
            steps = classified.steps,
            hasConflict = hasConflict,
            isRestored = isRestored,
            activeSupplements = activeSupplements,
            collapsedSummary = collapsedSummary,
            finalEffectiveStatus = finalEffectiveStatus,
            isExpandedByDefault = isExpandedByDefault
        )
    }

    private data class InternalClassification(
        val steps: List<BriefingTimelineStep>,
        val hasConflict: Boolean,
        val isRestored: Boolean,
        val activeSupplements: List<String>
    )

    private fun classifyMessages(
        ev: BriefingSourceEvent,
        msgs: List<BriefingSourceMessage>,
        sessionStartMillis: Long,
        endDate: LocalDate,
        zoneId: ZoneId
    ): InternalClassification {
        val rawKinds = mutableListOf<EventChangeKind>()
        val timeMentionsPerStep = mutableListOf<Set<String>>()
        val roomMentionsPerStep = mutableListOf<Set<String>>()
        var seenCancelAt = -1
        var seenRestoreAfterCancel = false

        msgs.forEachIndexed { idx, m ->
            val txt = m.content
            val hasCancel = txt.containsAny(cancelKeywords)
            val hasRestore = txt.containsAny(restoreKeywords)
            val hasReplace = txt.containsAny(replacementKeywords)
            val hasSupp = txt.containsAny(supplementKeywords)
            val hasMod = txt.containsAny(modificationKeywords)
            val hasUnconfirmed = m.visibility == "MISSING" || txt.isBlank() || txt.containsAny(unconfirmedKeywords)
            val times = extractNormalizedTimes(txt)
            val rooms = roomMentionRegex.findAll(txt).map { it.value }.toSet()
            timeMentionsPerStep += times
            roomMentionsPerStep += rooms

            val hasTimeMention = times.isNotEmpty()
            val hasExplicitTimeReplace = hasReplace && (hasTimeMention || txt.containsAny(timeExplicitKeywords))
            val kind = when {
                seenCancelAt >= 0 && hasRestore -> {
                    seenRestoreAfterCancel = true
                    EventChangeKind.RESTORED
                }
                hasCancel && !hasRestore -> {
                    seenCancelAt = idx
                    EventChangeKind.CANCELLED
                }
                idx == 0 -> {
                    if (hasUnconfirmed && times.isEmpty()) EventChangeKind.UNCONFIRMED
                    else EventChangeKind.NEW_REQUIREMENT
                }
                hasUnconfirmed -> EventChangeKind.UNCONFIRMED
                // Pure supplement without changing existing time/deadline
                hasSupp && !hasExplicitTimeReplace -> EventChangeKind.SUPPLEMENT
                hasExplicitTimeReplace -> EventChangeKind.EXPLICIT_REPLACEMENT
                // Second message introducing a DIFFERENT time from an earlier non-supplement time -> replacement
                hasTimeMention && timeMentionsPerStep.take(idx).any { it.isNotEmpty() && it != times } && !hasSupp ->
                    EventChangeKind.EXPLICIT_REPLACEMENT
                hasSupp -> EventChangeKind.SUPPLEMENT
                hasReplace || hasMod -> EventChangeKind.MODIFIED_REQUIREMENT
                else -> EventChangeKind.SUPPLEMENT
            }
            rawKinds += kind
        }

        // Check for unresolved conflict across active steps
        val hasExplicitConflictCue = msgs.any { it.content.containsAny(conflictExplicitKeywords) }
        val activeNonCancelledIndices = rawKinds.indices.filter { rawKinds[it] != EventChangeKind.CANCELLED }
        val lastTwoIndices = activeNonCancelledIndices.takeLast(2)
        val hasIncompatibleLastTwo = if (lastTwoIndices.size == 2) {
            val i1 = lastTwoIndices[0]
            val i2 = lastTwoIndices[1]
            val m1 = msgs[i1]
            val m2 = msgs[i2]
            val diffSenders = m1.senderLabel != m2.senderLabel
            val closeInTime = (m2.receivedAtMillis - m1.receivedAtMillis) <= 10 * 60_000L
            val laterIsNotExplicitReplace = !m2.content.containsAny(replacementKeywords) && !m2.content.containsAny(restoreKeywords)
            val diffTimes = timeMentionsPerStep[i1].isNotEmpty() &&
                timeMentionsPerStep[i2].isNotEmpty() &&
                timeMentionsPerStep[i1] != timeMentionsPerStep[i2]
            val diffRooms = roomMentionsPerStep[i1].isNotEmpty() &&
                roomMentionsPerStep[i2].isNotEmpty() &&
                roomMentionsPerStep[i1] != roomMentionsPerStep[i2]
            val cancelVsActiveConflict = seenCancelAt >= 0 && !seenRestoreAfterCancel &&
                seenCancelAt < i2 && !m2.content.containsAny(cancelKeywords)
            (hasExplicitConflictCue) ||
                cancelVsActiveConflict ||
                (diffSenders && closeInTime && laterIsNotExplicitReplace && (diffTimes || diffRooms))
        } else {
            hasExplicitConflictCue
        }

        if (hasIncompatibleLastTwo && rawKinds.isNotEmpty()) {
            rawKinds[rawKinds.lastIndex] = EventChangeKind.CONFLICT
        }

        // Determine per-step supersession WITHOUT wiping supplements or unconfirmed/conflicting items
        val supersededFlags = BooleanArray(msgs.size) { false }
        val supersededLabels = arrayOfNulls<String>(msgs.size)

        if (ev.status == "CANCELLED" && !seenRestoreAfterCancel) {
            // Active cancellation supersedes earlier requirements, NOT the cancel step itself
            val cancelIdx = rawKinds.indexOfLast { it == EventChangeKind.CANCELLED }.takeIf { it >= 0 } ?: msgs.lastIndex
            for (i in 0 until cancelIdx) {
                supersededFlags[i] = true
                supersededLabels[i] = "因事项已取消，原要求不再执行"
            }
        } else if (!hasIncompatibleLastTwo) {
            // Track explicit replacements & restorations
            rawKinds.forEachIndexed { j, kind ->
                when (kind) {
                    EventChangeKind.EXPLICIT_REPLACEMENT -> {
                        val newTimes = timeMentionsPerStep[j]
                        // Only supersede prior deadline/time steps whose time was replaced;
                        // NEVER cross out SUPPLEMENT steps!
                        for (i in 0 until j) {
                            val prevKind = rawKinds[i]
                            val prevIsTimeBearing = prevKind == EventChangeKind.NEW_REQUIREMENT ||
                                prevKind == EventChangeKind.EXPLICIT_REPLACEMENT
                            val timeChanged = timeMentionsPerStep[i].isNotEmpty() &&
                                (
                                    (newTimes.isNotEmpty() && timeMentionsPerStep[i] != newTimes) ||
                                        (newTimes.isEmpty() && msgs[j].content.containsAny(timeExplicitKeywords))
                                    )
                            if (prevIsTimeBearing && timeChanged) {
                                supersededFlags[i] = true
                                supersededLabels[i] = "时间/节点已被 ${formatStepClock(msgs[j].receivedAtMillis, endDate, zoneId)} 新通知替代"
                            }
                        }
                    }
                    EventChangeKind.RESTORED -> {
                        // Restoration supersedes the earlier cancellation step, while keeping valid non-replaced requirements
                        for (i in 0 until j) {
                            if (rawKinds[i] == EventChangeKind.CANCELLED) {
                                supersededFlags[i] = true
                                supersededLabels[i] = "此前取消通知已撤回"
                            }
                        }
                    }
                    EventChangeKind.MODIFIED_REQUIREMENT -> {
                        val newRooms = roomMentionsPerStep[j]
                        if (newRooms.isNotEmpty()) {
                            for (i in 0 until j) {
                                if (rawKinds[i] != EventChangeKind.SUPPLEMENT &&
                                    roomMentionsPerStep[i].isNotEmpty() &&
                                    roomMentionsPerStep[i] != newRooms
                                ) {
                                    supersededFlags[i] = true
                                    supersededLabels[i] = "原地点已被新通知修改"
                                }
                            }
                        }
                    }
                    else -> Unit
                }
            }
        }

        val activeSupplements = mutableListOf<String>()
        val steps = msgs.mapIndexed { idx, msg ->
            val kind = rawKinds[idx]
            val prefixTag = if (msg.receivedAtMillis < sessionStartMillis) "[休前背景] " else ""
            val snippet = if (msg.visibility == "MISSING" || msg.content.isBlank()) {
                "（系统未提供通知正文）"
            } else {
                msg.content.replace(Regex("\\s+"), " ").trim().let {
                    if (it.length <= 84) it else it.take(83) + "…"
                }
            }
            if (kind == EventChangeKind.SUPPLEMENT && !supersededFlags[idx] && snippet != "（系统未提供通知正文）") {
                activeSupplements += snippet
            }
            BriefingTimelineStep(
                timeLabel = formatStepClock(msg.receivedAtMillis, endDate, zoneId),
                description = "$prefixTag${msg.senderLabel}：$snippet",
                isSuperseded = supersededFlags[idx],
                isLatestEffective = idx == msgs.lastIndex && !supersededFlags[idx],
                evidenceMessageId = msg.messageId,
                changeKind = kind,
                supersededTargetLabel = supersededLabels[idx]
            )
        }

        return InternalClassification(
            steps = steps,
            hasConflict = hasIncompatibleLastTwo,
            isRestored = seenRestoreAfterCancel,
            activeSupplements = activeSupplements
        )
    }

    private fun classifyDecisions(
        ev: BriefingSourceEvent,
        decisions: List<BriefingSourceDecision>,
        lastMessage: BriefingSourceMessage?,
        endDate: LocalDate,
        zoneId: ZoneId
    ): InternalClassification {
        val steps = decisions.mapIndexed { idx, dec ->
            val isLast = idx == decisions.lastIndex
            val txt = UiFormatters.humanizeText(dec.reason, zoneId).take(84)
            val kind = when {
                ev.status == "CANCELLED" && isLast -> EventChangeKind.CANCELLED
                txt.containsAny(supplementKeywords) && !txt.containsAny(replacementKeywords) -> EventChangeKind.SUPPLEMENT
                idx > 0 && txt.containsAny(replacementKeywords) -> EventChangeKind.EXPLICIT_REPLACEMENT
                idx == 0 -> EventChangeKind.NEW_REQUIREMENT
                else -> EventChangeKind.MODIFIED_REQUIREMENT
            }
            val superseded = ev.status == "CANCELLED" && !isLast
            BriefingTimelineStep(
                timeLabel = formatStepClock(dec.createdAtMillis, endDate, zoneId),
                description = txt,
                isSuperseded = superseded,
                isLatestEffective = isLast,
                evidenceMessageId = lastMessage?.messageId,
                changeKind = kind
            )
        }
        return InternalClassification(
            steps = steps,
            hasConflict = false,
            isRestored = false,
            activeSupplements = emptyList()
        )
    }

    private fun buildCollapsedSummary(
        ev: BriefingSourceEvent,
        steps: List<BriefingTimelineStep>,
        hasConflict: Boolean,
        isCancelled: Boolean,
        isRestored: Boolean,
        activeSupplements: List<String>,
        deadlineFriendly: String?,
        deadlinePassed: Boolean
    ): String {
        val countPrefix = "事件进展 · ${steps.size}次更新"
        val detail = when {
            hasConflict -> "通知中出现不一致的时间或安排表述，需核对原文确认"
            isCancelled -> "最新通知已确认取消，此前安排不再执行"
            isRestored -> "此前取消的通知已恢复执行"
            deadlinePassed && deadlineFriendly != null -> "原定截止 $deadlineFriendly 已过，处理状态待确认"
            ev.status == "UPDATED" && deadlineFriendly != null -> {
                val base = "时间调整至 $deadlineFriendly"
                if (activeSupplements.isNotEmpty()) "$base；其他已确认要求保持不变" else base
            }
            activeSupplements.isNotEmpty() -> "补充了 ${activeSupplements.size} 项具体要求，原主安排不变"
            else -> steps.lastOrNull()?.description?.take(46) ?: "共有 ${steps.size} 条进展记录"
        }
        return "$countPrefix\n$detail"
    }

    private fun formatStepClock(millis: Long, refEndDate: LocalDate, zoneId: ZoneId): String {
        val zdt = Instant.ofEpochMilli(millis).atZone(zoneId)
        val msgDate = zdt.toLocalDate()
        return if (msgDate != refEndDate && java.time.temporal.ChronoUnit.DAYS.between(msgDate, refEndDate) > 1) {
            zdt.format(monthDayClockFmt)
        } else if (msgDate == refEndDate.minusDays(1)) {
            if (zdt.hour >= 18) "昨晚 ${zdt.format(clockFmt)}" else zdt.format(monthDayClockFmt)
        } else {
            zdt.format(clockFmt)
        }
    }

    private fun extractNormalizedTimes(text: String): Set<String> =
        timeMentionRegex.findAll(text).map { match ->
            match.value.replace("：", ":").replace(" ", "")
        }.toSet()

    private fun formatDeadlineFriendly(
        ev: BriefingSourceEvent,
        @Suppress("UNUSED_PARAMETER") refNowMillis: Long,
        zoneId: ZoneId
    ): String? {
        val iso = ev.completionDeadlineAtIso ?: ev.interventionDeadlineAtIso ?: return null
        return UiFormatters.formatIsoToFriendlyLocal(iso, zoneId)
    }

    fun isDeadlinePassed(deadlineAtIso: String?, referenceNowMillis: Long): Boolean {
        if (deadlineAtIso.isNullOrBlank()) return false
        val deadlineMillis = runCatching { OffsetDateTime.parse(deadlineAtIso).toInstant().toEpochMilli() }.getOrNull()
            ?: return false
        return referenceNowMillis > deadlineMillis
    }

    private fun String.containsAny(keywords: List<String>): Boolean =
        keywords.any { this.contains(it, ignoreCase = true) }
}
