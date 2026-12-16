package com.letmesleep.app.domain.briefing

import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.ui.components.UiFormatters
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Pure-Kotlin deterministic newspaper generator for「枕边报 / THE PILLOW POST」.
 * Strictly separates factual message progression from internal guard decisions & wakeup reasoning,
 * ensures informative news headlines & dual-dimension classification, and avoids template repetition.
 */
object LocalBriefingGenerator {

    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val monthDayClockFmt = DateTimeFormatter.ofPattern("M月d日 HH:mm")

    private val closingNotes = listOf(
        "愿你睡得安心，醒得从容。",
        "新的一段清醒时光，从这里从容开始。",
        "重要安排已列明，余下事项按节奏处理即可。",
        "休息已经结束，祝你接下来一切顺遂。",
        "纷杂的消息已帮你理顺，现在可以轻装出发。"
    )

    private val followUpStopwords = setOf(
        "通知", "消息", "群聊", "安排", "事项", "更新", "情况", "提醒",
        "关于", "最新", "确认", "进行", "大家", "一下", "今天", "明日", "本周"
    )

    // Internal guard/decision jargon that MUST NEVER leak into main news prose
    private val internalGuardDecisionMarkers = listOf(
        "命中高风险", "命中关键词", "命中紧急", "高风险规则", "保守起见", "立即响铃",
        "提前响铃", "建议尽快醒来", "尽快醒来处理", "AI判定", "本地兜底", "关键词回退",
        "默认智能联合", "IGNORE_TO_SUMMARY", "SCHEDULE_WAKE", "WAKE_IMMEDIATE",
        "DEFER_TO_SESSION_END", "FALLBACK", "resolutionEvidenceIds", "evidenceIds",
        "schemaVersion", "matchedEventId", "触发安全唤醒", "判定风险较高"
    )

    fun generate(
        ctx: BriefingSessionContext,
        issueNumber: Int = 1,
        zoneId: ZoneId = ZoneId.systemDefault(),
        editorialNotice: String? = null,
        referenceNowMillis: Long = ctx.endAtMillis
    ): BriefingContent {
        val greeting = BriefingEditionResolver.resolveGreeting(ctx.endAtMillis, zoneId)
        val greetingWithName = if (ctx.userNickname.isNotBlank()) {
            "$greeting，${ctx.userNickname}"
        } else {
            greeting
        }
        val guardNote = buildGuardNote(ctx, zoneId)
        val closingNote = closingNotes[abs(issueNumber + ctx.sessionId.hashCode()) % closingNotes.size]
        val endDate = Instant.ofEpochMilli(ctx.endAtMillis).atZone(zoneId).toLocalDate()

        // Special state 1: No messages and no events
        if (ctx.messages.isEmpty() && ctx.events.isEmpty()) {
            val metrics = BriefingOverviewMetrics(
                capturedMessageCount = guardNote.capturedMessageCount,
                organizedEventCount = 0,
                articleCount = 0,
                shortNewsCount = 0,
                todoCount = 0
            )
            return if (ctx.coverageGaps.isNotEmpty()) {
                BriefingContent(
                    headline = "休息期间未收录消息，但监听曾有中断",
                    introduction = "$greetingWithName。本次休息持续 ${UiFormatters.formatDurationChinese(guardNote.restDurationMillis)}，未捕获到新消息，但通知监听曾出现 ${ctx.coverageGaps.size} 次中断，中断时段可能存在漏收。",
                    isQuietEdition = false,
                    isCompactSingleMessage = false,
                    overviewMetrics = metrics,
                    guardNote = guardNote,
                    closingNote = closingNote,
                    editorialNotice = editorialNotice,
                    validationScopeSummary = "纯本地规则确定性生成，已核验监听中断与覆盖范围。"
                )
            } else {
                BriefingContent(
                    headline = "本期一切平静",
                    introduction = "$greetingWithName。在你休息期间没有捕获到新消息，可以按原有安排从容开始。",
                    isQuietEdition = true,
                    isCompactSingleMessage = false,
                    overviewMetrics = metrics,
                    guardNote = guardNote,
                    closingNote = closingNote,
                    editorialNotice = editorialNotice,
                    validationScopeSummary = "纯本地规则确定性生成，休息期间无待发送云端上下文。"
                )
            }
        }

        val messageById = ctx.messages.associateBy { it.messageId }
        val decisionsByEvent = ctx.decisions.groupBy { it.eventId }

        // Special state 2: Exactly one message and at most one event -> compact single-message edition
        if (ctx.messages.size == 1 && ctx.events.size <= 1) {
            val singleMsg = ctx.messages.first()
            val singleEv = ctx.events.firstOrNull()
            val singleProgression = singleEv?.let { ev ->
                val evMsgs = ev.evidenceMessageIds.mapNotNull { messageById[it] }.sortedBy { it.receivedAtMillis }
                EventProgressionAnalyzer.analyze(
                    ev = ev,
                    evMessages = evMsgs,
                    evDecisions = decisionsByEvent[ev.eventId].orEmpty().sortedBy { it.createdAtMillis },
                    sessionStartMillis = ctx.startAtMillis,
                    sessionEndMillis = ctx.endAtMillis,
                    zoneId = zoneId,
                    referenceNowMillis = referenceNowMillis
                )
            }

            val singleArticle = if (singleEv != null) {
                buildArticleFromEvent(
                    ctx = ctx,
                    ev = singleEv,
                    messageById = messageById,
                    progression = singleProgression,
                    decisionsByEvent = decisionsByEvent,
                    endDate = endDate,
                    zoneId = zoneId,
                    referenceNowMillis = referenceNowMillis,
                    preferLead = isLeadEligible(singleEv, listOfNotNull(messageById[singleEv.evidenceMessageIds.firstOrNull()]), singleProgression)
                )
            } else {
                buildSingleStandaloneMessageArticle(singleMsg, ctx, endDate, zoneId)
            }

            val todos = buildTodos(ctx, zoneId, referenceNowMillis)
            val leadList = if (singleArticle.isLeadStory) listOf(singleArticle) else emptyList()
            val secList = if (singleArticle.isLeadStory) emptyList() else listOf(
                BriefingSection(
                    sectionId = "sec:single",
                    title = singleArticle.category,
                    articles = listOf(singleArticle)
                )
            )
            val intro = if (singleArticle.hasInsufficientContent) {
                "$greetingWithName。休息期间仅收到一条来自「${singleMsg.conversationLabel}」的简短或正文受限消息，内容暂不足以确认具体事项。"
            } else {
                "$greetingWithName。休息期间仅收到「${singleMsg.conversationLabel}」的一条消息：${singleArticle.title}。"
            }
            val urgentAlert = leadList.firstOrNull { it.isUrgent && !it.isCancelledOrResolved }?.let {
                BriefingUrgentAlert("优先关注：${it.title}", it.articleId)
            }
            return BriefingContent(
                headline = singleArticle.title,
                introduction = intro,
                isQuietEdition = false,
                isCompactSingleMessage = true,
                overviewMetrics = BriefingOverviewMetrics(
                    capturedMessageCount = guardNote.capturedMessageCount,
                    organizedEventCount = ctx.events.size,
                    articleCount = 1,
                    shortNewsCount = 0,
                    todoCount = todos.count { it.status !in setOf("CANCELLED", "RESOLVED") }
                ),
                urgentAlert = urgentAlert,
                leadArticles = leadList,
                sections = secList,
                todos = todos,
                guardNote = guardNote,
                closingNote = closingNote,
                editorialNotice = editorialNotice,
                validationScopeSummary = "纯本地规则确定性生成，已按单条消息精简排版。"
            )
        }

        // Standard multi-message / multi-event organization
        val sortedEvents = ctx.events.sortedWith(
            compareByDescending<BriefingSourceEvent> { eventPriorityScore(it, ctx, messageById) }
                .thenByDescending { it.updatedAtMillis }
        )

        val progressionByEvent = sortedEvents.associate { ev ->
            val evMsgs = ev.evidenceMessageIds.mapNotNull { messageById[it] }.sortedBy { it.receivedAtMillis }
            val evDecs = decisionsByEvent[ev.eventId].orEmpty().sortedBy { it.createdAtMillis }
            ev.eventId to EventProgressionAnalyzer.analyze(
                ev = ev,
                evMessages = evMsgs,
                evDecisions = evDecs,
                sessionStartMillis = ctx.startAtMillis,
                sessionEndMillis = ctx.endAtMillis,
                zoneId = zoneId,
                referenceNowMillis = referenceNowMillis
            )
        }

        val leadEvents = sortedEvents.filter { ev ->
            val evMsgs = ev.evidenceMessageIds.mapNotNull { messageById[it] }
            isLeadEligible(ev, evMsgs, progressionByEvent[ev.eventId])
        }.take(2)
        val leadIds = leadEvents.map { it.eventId }.toSet()
        val otherEvents = sortedEvents.filter { it.eventId !in leadIds }

        val leadArticles = leadEvents.map { ev ->
            buildArticleFromEvent(
                ctx = ctx,
                ev = ev,
                messageById = messageById,
                progression = progressionByEvent[ev.eventId],
                decisionsByEvent = decisionsByEvent,
                endDate = endDate,
                zoneId = zoneId,
                referenceNowMillis = referenceNowMillis,
                preferLead = true
            )
        }

        val timelines = sortedEvents.mapNotNull { ev ->
            val prog = progressionByEvent[ev.eventId] ?: return@mapNotNull null
            val evMsgs = ev.evidenceMessageIds.mapNotNull { messageById[it] }
            val cls = EventClassifier.classify(ev, evMsgs, prog)
            val composed = HeadlineComposer.compose(ev, evMsgs, prog, cls.changeType, null, zoneId)
            BriefingEventTimeline(
                eventId = ev.eventId,
                title = composed.title,
                sourceLabel = ev.conversationLabel,
                finalEffectiveStatus = prog.finalEffectiveStatus,
                isCancelled = ev.status == "CANCELLED" && !prog.isRestored,
                isResolved = ev.status == "RESOLVED",
                hasConflict = prog.hasConflict,
                isExpandedByDefault = prog.isExpandedByDefault,
                collapsedSummary = prog.collapsedSummary,
                steps = prog.steps,
                evidenceIds = ev.evidenceMessageIds
            )
        }

        val substantiveOtherEvents = otherEvents.filter { ev ->
            val evMsgs = ev.evidenceMessageIds.mapNotNull { messageById[it] }
            val hasVisibleText = evMsgs.any { it.visibility != "MISSING" && it.content.isNotBlank() }
            val hasHiddenOrPurged = evMsgs.any { it.visibility == "MISSING" } ||
                ev.evidenceMessageIds.any { it !in messageById } ||
                (ctx.totalEventLinkedEvidenceCount[ev.eventId] ?: 0) > evMsgs.size
            ev.requiresUser == "YES" ||
                ev.risk in setOf("CRITICAL", "HIGH", "MEDIUM") ||
                ev.status in setOf("UPDATED", "CANCELLED") ||
                ev.matchedWatchIntent ||
                matchFollowUp(ev, ctx, evMsgs) != null ||
                hasHiddenOrPurged ||
                (evMsgs.size >= 2 && hasVisibleText)
        }
        val otherArticles = substantiveOtherEvents.map { ev ->
            buildArticleFromEvent(
                ctx = ctx,
                ev = ev,
                messageById = messageById,
                progression = progressionByEvent[ev.eventId],
                decisionsByEvent = decisionsByEvent,
                endDate = endDate,
                zoneId = zoneId,
                referenceNowMillis = referenceNowMillis,
                preferLead = false
            )
        }
        val sections = otherArticles
            .groupBy { it.category }
            .entries
            .mapIndexed { idx, (category, articles) ->
                BriefingSection(
                    sectionId = "sec:$idx:$category",
                    title = category,
                    articles = articles
                )
            }

        val coveredEventIds = leadIds + substantiveOtherEvents.map { it.eventId }.toSet()
        val coveredMessageIds = ctx.events
            .filter { it.eventId in coveredEventIds }
            .flatMap { it.evidenceMessageIds }
            .toSet()

        val remainingMessages = ctx.messages.filter { it.messageId !in coveredMessageIds }
        val shortNews = buildShortNews(
            remainingMessages = remainingMessages,
            minorEvents = ctx.events.filter { it.eventId !in coveredEventIds },
            endDate = endDate,
            zoneId = zoneId
        )
        val todos = buildTodos(ctx, zoneId, referenceNowMillis)

        val headline = buildHeadline(ctx, leadArticles, sections, shortNews, todos)
        val introduction = buildIntroduction(greetingWithName, ctx, leadArticles, sections, shortNews, todos)
        val allArticles = leadArticles + sections.flatMap { it.articles }
        val urgentTarget = allArticles.firstOrNull { it.isUrgent && !it.isCancelledOrResolved }
        val urgentAlert = urgentTarget?.let {
            BriefingUrgentAlert(
                label = "优先关注：${it.title}",
                targetArticleId = it.articleId
            )
        }

        return BriefingContent(
            headline = headline,
            introduction = introduction,
            isQuietEdition = false,
            isCompactSingleMessage = false,
            overviewMetrics = BriefingOverviewMetrics(
                capturedMessageCount = guardNote.capturedMessageCount,
                organizedEventCount = ctx.events.size,
                articleCount = allArticles.size,
                shortNewsCount = shortNews.size,
                todoCount = todos.count { it.status !in setOf("CANCELLED", "RESOLVED") }
            ),
            urgentAlert = urgentAlert,
            leadArticles = leadArticles,
            timelines = timelines,
            sections = sections,
            shortNews = shortNews,
            todos = todos,
            guardNote = guardNote,
            closingNote = closingNote,
            editorialNotice = editorialNotice,
            validationScopeSummary = "纯本地规则确定性生成，已分离消息事实与值守研判并核验时间线与待办边界。"
        )
    }

    private fun buildSingleStandaloneMessageArticle(
        msg: BriefingSourceMessage,
        ctx: BriefingSessionContext,
        endDate: LocalDate,
        zoneId: ZoneId
    ): BriefingArticle {
        val timeStr = formatStepClock(msg.receivedAtMillis, endDate, zoneId)
        val isHidden = msg.visibility == "MISSING" || msg.content.isBlank()
        val fakeEv = BriefingSourceEvent(
            eventId = "msg:${msg.messageId}",
            sessionId = msg.sessionId,
            conversationId = msg.conversationId,
            conversationLabel = msg.conversationLabel,
            conversationType = msg.conversationType,
            title = msg.conversationLabel,
            status = "OPEN",
            risk = "LOW",
            urgency = "CAN_WAIT",
            completionDeadlineAtIso = null,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = null,
            revision = 1,
            requiresUser = "UNKNOWN",
            reason = "",
            updatedAtMillis = msg.receivedAtMillis,
            matchedWatchIntent = false,
            watchIntentEvidence = null,
            evidenceMessageIds = listOf(msg.messageId)
        )
        val cls = EventClassifier.classify(fakeEv, listOf(msg), null)
        val composed = HeadlineComposer.compose(fakeEv, listOf(msg), null, cls.changeType, null, zoneId)
        val body = if (isHidden) {
            "${msg.senderLabel}于 $timeStr 发来通知，受系统折叠或隐藏设置限制未能读取具体正文。"
        } else {
            "${msg.senderLabel}于 $timeStr 提及：「${summarizeMessageSnippet(msg.content, msg.visibility, 110)}」"
        }
        return BriefingArticle(
            articleId = "msg:${msg.messageId}",
            title = composed.title,
            category = cls.domainCategory,
            changeLabel = cls.changeType,
            sourceLabel = formatConversationSource(msg.conversationLabel, msg.conversationType, listOf(msg.senderLabel)),
            timeLabel = timeStr,
            paragraphs = listOf(body),
            hasInsufficientContent = composed.isInsufficientContent,
            totalRelatedMessageCount = 1,
            viewableEvidenceCount = if (!isHidden) 1 else 0,
            preRestMessageCount = if (msg.receivedAtMillis < ctx.startAtMillis) 1 else 0,
            conversationId = msg.conversationId,
            evidenceIds = listOf(msg.messageId),
            uncertainties = if (msg.visibility != "FULL") {
                listOf("原通知处于折叠或部分隐藏状态，可能未展示完整内容。")
            } else emptyList()
        )
    }

    private fun buildHeadline(
        ctx: BriefingSessionContext,
        leadArticles: List<BriefingArticle>,
        sections: List<BriefingSection>,
        shortNews: List<BriefingShortNewsItem>,
        todos: List<BriefingTodoItem>
    ): String {
        leadArticles.firstOrNull()?.let { return it.title }
        sections.firstOrNull()?.articles?.firstOrNull { !it.hasInsufficientContent }?.let { return it.title }
        val activeTodo = todos.firstOrNull { it.status !in setOf("CANCELLED", "RESOLVED") }
        if (activeTodo != null) return activeTodo.title
        sections.firstOrNull()?.articles?.firstOrNull()?.let { return it.title }
        if (shortNews.isNotEmpty()) {
            return if (ctx.restMode == RestMode.NIGHT) "夜间消息平稳，日常沟通一览" else "小憩期间收到若干日常消息"
        }
        return if (ctx.coverageGaps.isNotEmpty()) "值守期间监听曾中断" else "本期消息概览"
    }

    private fun buildIntroduction(
        greetingWithName: String,
        ctx: BriefingSessionContext,
        leadArticles: List<BriefingArticle>,
        sections: List<BriefingSection>,
        shortNews: List<BriefingShortNewsItem>,
        todos: List<BriefingTodoItem>
    ): String {
        val gapNote = if (ctx.coverageGaps.isNotEmpty()) {
            "另需注意，期间监听曾中断 ${ctx.coverageGaps.size} 次。"
        } else {
            ""
        }
        val allArticles = leadArticles + sections.flatMap { it.articles }
        val informativeArticles = allArticles.filter { !it.hasInsufficientContent }
        val highlights = (informativeArticles.ifEmpty { allArticles }).take(3)

        return when {
            highlights.isNotEmpty() -> {
                val mainSummary = highlights.joinToString("，") { it.title }
                val remainingArticlesCount = (allArticles.size - highlights.size).coerceAtLeast(0)
                val shortSources = shortNews.take(2).joinToString("、") { it.source }
                val tail = buildString {
                    if (remainingArticlesCount > 0) append("，另有 $remainingArticlesCount 篇已归类报道")
                    if (shortNews.isNotEmpty()) {
                        append(if (remainingArticlesCount > 0) "及 " else "，另有 ")
                        append("$shortSources")
                        if (shortNews.size > 2) append("等 ${shortNews.size} 则") else append("的")
                        append("短讯")
                    }
                }
                "$greetingWithName。$mainSummary$tail。$gapNote"
            }
            todos.isNotEmpty() -> {
                val todoNames = todos.take(2).joinToString("、") { it.title }
                "$greetingWithName。休息期间未有突发急件，$todoNames 等 ${todos.size} 项安排记入待办。$gapNote"
            }
            shortNews.isNotEmpty() -> {
                val sources = shortNews.take(3).joinToString("、") { it.source }
                val inRestCount = ctx.messages.count { it.receivedAtMillis >= ctx.startAtMillis }
                    .let { if (it > 0) it else ctx.messages.size }
                "$greetingWithName。休息期间收到 $sources 等处共 $inRestCount 条消息，以常规交流为主，无急需处理事项。$gapNote"
            }
            else -> "$greetingWithName。休息期间的通知已归纳完毕。$gapNote"
        }.trim()
    }

    private fun buildArticleFromEvent(
        ctx: BriefingSessionContext,
        ev: BriefingSourceEvent,
        messageById: Map<String, BriefingSourceMessage>,
        progression: EventProgressionAnalyzer.ProgressionAnalysis?,
        decisionsByEvent: Map<String, List<BriefingSourceDecision>>,
        endDate: LocalDate,
        zoneId: ZoneId,
        referenceNowMillis: Long,
        preferLead: Boolean
    ): BriefingArticle {
        val uniqueEvidenceIds = ev.evidenceMessageIds.distinct()
        val evMessages = uniqueEvidenceIds
            .mapNotNull { messageById[it] }
            .sortedBy { it.receivedAtMillis }
        val evDecisions = decisionsByEvent[ev.eventId].orEmpty().sortedBy { it.createdAtMillis }

        val rawDeadlineIso = ev.completionDeadlineAtIso ?: ev.interventionDeadlineAtIso
        val isCancelled = ev.status == "CANCELLED" && progression?.isRestored != true
        val isResolved = ev.status == "RESOLVED"
        val deadlineFriendly = if (!isCancelled && !isResolved) {
            UiFormatters.formatIsoToFriendlyLocal(rawDeadlineIso, zoneId)
        } else null
        val deadlinePassed = !isCancelled && !isResolved &&
            EventProgressionAnalyzer.isDeadlinePassed(rawDeadlineIso, referenceNowMillis)

        // Separate classification (domain + change type) using factual messages ONLY
        val classification = EventClassifier.classify(ev, evMessages, progression)
        val composedHeadline = HeadlineComposer.compose(
            ev = ev,
            evMessages = evMessages,
            progression = progression,
            changeLabel = classification.changeType,
            deadlineFriendly = deadlineFriendly,
            zoneId = zoneId
        )

        val followUp = matchFollowUp(ev, ctx, evMessages)
        val effectiveLead = preferLead && composedHeadline.allowAsLeadStory
        val category = if (followUp != null && !effectiveLead) "后续报道" else classification.domainCategory

        val lastUpdateMillis = evMessages.lastOrNull()?.receivedAtMillis ?: ev.updatedAtMillis
        val timeLabel = formatStepClock(lastUpdateMillis, endDate, zoneId)
        val inRestMessages = evMessages.filter { it.receivedAtMillis >= ctx.startAtMillis }
        val preRestMessages = evMessages.filter { it.receivedAtMillis < ctx.startAtMillis }
        val senders = evMessages.map { it.senderLabel }.filter { it.isNotBlank() && it != "未知发信人" }.distinct()
        val sourceLine = formatConversationSource(ev.conversationLabel, ev.conversationType, senders)

        val totalLinkedCount = maxOf(ctx.totalEventLinkedEvidenceCount[ev.eventId] ?: 0, uniqueEvidenceIds.size)
        val viewableCount = evMessages.count { it.visibility != "MISSING" && it.content.isNotBlank() }
        val purgedCount = (totalLinkedCount - evMessages.size).coerceAtLeast(0)

        // Strictly separate factual paragraphs from guard decisions / unverified user inference
        val paragraphs = composeFactualParagraphs(
            ctx = ctx,
            ev = ev,
            evMessages = evMessages,
            inRestMessages = inRestMessages,
            preRestMessages = preRestMessages,
            progression = progression,
            followUp = followUp,
            isCancelled = isCancelled,
            isResolved = isResolved,
            endDate = endDate,
            zoneId = zoneId
        )

        val evidenceUserRelation = ev.watchIntentEvidence?.takeIf { it.isNotBlank() }?.let { raw ->
            "关联依据：睡前设定的「${UiFormatters.humanizeText(raw, zoneId)}」与消息原文相符。"
        }

        val subtitle = buildNonRedundantSubtitle(
            title = composedHeadline.title,
            ev = ev,
            evMessages = evMessages,
            progression = progression,
            followUp = followUp,
            deadlineFriendly = deadlineFriendly,
            deadlinePassed = deadlinePassed,
            isCancelled = isCancelled,
            isResolved = isResolved
        )

        // Only add leadText when it adds distinct new synthesis beyond headline + subtitle
        val leadText = when {
            progression?.hasConflict == true -> "不同发送人在近时段给出冲突安排，尚无法自动确定唯一版本。"
            isCancelled && !composedHeadline.title.contains("取消") -> "最新通知已确认取消，此前安排不再执行。"
            progression?.isRestored == true && deadlineFriendly != null ->
                "经历暂缓/取消后重新恢复，当前截止为 $deadlineFriendly。"
            else -> null
        }

        val nextAction = buildPostWakeAction(
            ev = ev,
            evMessages = evMessages,
            progression = progression,
            deadlineFriendly = deadlineFriendly,
            deadlinePassed = deadlinePassed,
            isCancelled = isCancelled,
            isResolved = isResolved,
            isInsufficient = composedHeadline.isInsufficientContent
        )

        val latestStatus = when {
            progression?.hasConflict == true -> progression.finalEffectiveStatus
            isCancelled -> "已确认取消，无需按原计划处理。"
            isResolved -> "已完结，无需再次跟进。"
            deadlinePassed && deadlineFriendly != null -> "原定截止（$deadlineFriendly）已过，处理状态待确认。"
            else -> null
        }

        val guardDecisionSummary = buildGuardDecisionSummary(ev, evDecisions, ctx, zoneId)

        val uncertainties = buildList {
            if (evMessages.any { it.visibility != "FULL" }) {
                add("部分原始通知受折叠或隐藏限制，细节可能不完整。")
            }
            if (composedHeadline.isInsufficientContent) {
                add("原文信息较简短或内容不可见，当前尚无法确认是否确需紧急介入。")
            }
            if (purgedCount > 0) {
                add("另有 $purgedCount 条关联原始消息因保留策略或手动清理已不可见。")
            }
            if (progression?.hasConflict == true) {
                add("消息存在冲突表述，请查看原文确认最终版本。")
            }
            if (progression?.steps?.any { it.changeKind == EventChangeKind.UNCONFIRMED } == true) {
                add("通知提及待定或另行通知，仍需留意后续跟进。")
            }
            if (ev.requiresUser == "UNKNOWN" && !composedHeadline.isInsufficientContent) {
                add("是否需要本人介入尚未得到消息明确指明，建议自行核对原文。")
            }
        }

        return BriefingArticle(
            articleId = "ev:${ev.eventId}",
            title = composedHeadline.title,
            subtitle = subtitle,
            category = category,
            changeLabel = classification.changeType,
            sourceLabel = sourceLine,
            timeLabel = timeLabel,
            leadText = leadText,
            paragraphs = paragraphs,
            latestStatus = latestStatus,
            userRelation = null,
            nextAction = nextAction,
            evidenceAttributionNote = evidenceUserRelation,
            guardDecisionSummary = guardDecisionSummary,
            hasInsufficientContent = composedHeadline.isInsufficientContent,
            deadlineLabel = deadlineFriendly,
            deadlineAtIso = if (!isCancelled && !isResolved) rawDeadlineIso else null,
            deadlinePassedUnconfirmed = deadlinePassed,
            isUrgent = !isCancelled && !isResolved && !composedHeadline.isInsufficientContent &&
                ev.risk in setOf("CRITICAL", "HIGH"),
            isCancelledOrResolved = isCancelled || isResolved,
            isLeadStory = effectiveLead,
            isFollowUpArticle = followUp != null,
            followUpId = followUp?.followUpId,
            priorIssueNumber = followUp?.priorIssueNumber,
            priorSessionId = followUp?.sourceSessionId,
            totalRelatedMessageCount = totalLinkedCount,
            viewableEvidenceCount = viewableCount,
            purgedEvidenceCount = purgedCount,
            preRestMessageCount = preRestMessages.size,
            conversationId = ev.conversationId,
            eventIds = listOf(ev.eventId),
            evidenceIds = uniqueEvidenceIds,
            uncertainties = uncertainties
        )
    }

    private fun composeFactualParagraphs(
        ctx: BriefingSessionContext,
        ev: BriefingSourceEvent,
        evMessages: List<BriefingSourceMessage>,
        inRestMessages: List<BriefingSourceMessage>,
        preRestMessages: List<BriefingSourceMessage>,
        progression: EventProgressionAnalyzer.ProgressionAnalysis?,
        followUp: BriefingFollowUpLink?,
        isCancelled: Boolean,
        isResolved: Boolean,
        endDate: LocalDate,
        zoneId: ZoneId
    ): List<String> {
        val result = mutableListOf<String>()

        if (followUp != null) {
            val priorStr = followUp.priorIssueNumber?.let {
                "本报${BriefingEditionResolver.formatShortIssueNumber(it)}"
            } ?: "前期报刊"
            result += "${priorStr}曾关注的「${followUp.title}」在本次休息期间迎来新动态。"
        }

        if (evMessages.isEmpty()) {
            val safeFact = sanitizePureFactualReason(ev.reason, zoneId)
            result += safeFact.ifBlank { "已有本地事件记录，但原始通知正文因过期或隐私设置未保留。" }
            return result
        }

        if (evMessages.size == 1) {
            val msg = evMessages.first()
            val timeStr = formatStepClock(msg.receivedAtMillis, endDate, zoneId)
            val prefix = if (msg.receivedAtMillis < ctx.startAtMillis) "休息前（$timeStr）" else timeStr
            val bodyText = if (msg.visibility == "MISSING" || msg.content.isBlank()) {
                "${ev.conversationLabel}内 ${msg.senderLabel} 于 $prefix 发来消息，因通知正文被隐藏或折叠，具体内容暂不可见。"
            } else {
                "${ev.conversationLabel}中 ${msg.senderLabel} 于 $prefix 发送：「${summarizeMessageSnippet(msg.content, msg.visibility, 115)}」。"
            }
            result += bodyText
        } else {
            val firstMsg = evMessages.first()
            val lastMsg = evMessages.last()
            val firstTime = formatStepClock(firstMsg.receivedAtMillis, endDate, zoneId)
            val lastTime = formatStepClock(lastMsg.receivedAtMillis, endDate, zoneId)

            val backgroundIntro = if (preRestMessages.isNotEmpty() && inRestMessages.isNotEmpty()) {
                "休前（$firstTime）已有相关消息铺垫；本次休息期间（截至 $lastTime）${ev.conversationLabel}内又收到 ${inRestMessages.size} 条更新。"
            } else {
                "从 $firstTime 至 $lastTime，${ev.conversationLabel}内围绕此事共有 ${evMessages.size} 条连续消息。"
            }

            val latestOutcome = when {
                isCancelled -> "最新一条（${lastMsg.senderLabel}，$lastTime）明确已取消：${summarizeMessageSnippet(lastMsg.content, lastMsg.visibility, 90)}。"
                isResolved -> "最新进展显示该事项已处理完成。"
                progression?.hasConflict == true ->
                    "其中 ${lastMsg.senderLabel} 于 $lastTime 的表述与前文存在差异：${summarizeMessageSnippet(lastMsg.content, lastMsg.visibility, 90)}。"
                lastMsg.visibility == "MISSING" || lastMsg.content.isBlank() ->
                    "最新一条（$lastTime）正文受限不可见。"
                else ->
                    "最新进展（$lastTime）提到：${summarizeMessageSnippet(lastMsg.content, lastMsg.visibility, 96)}。"
            }
            result += "$backgroundIntro $latestOutcome".trim()

            val activeSupplements = progression?.activeSupplements.orEmpty()
            if (!isCancelled && activeSupplements.isNotEmpty()) {
                val joinedSupps = activeSupplements.take(2).joinToString("；") { it.take(56) }
                result += "此前补充的具体要求仍然有效：$joinedSupps。"
            }
        }
        return result
    }

    private fun buildNonRedundantSubtitle(
        title: String,
        ev: BriefingSourceEvent,
        evMessages: List<BriefingSourceMessage>,
        progression: EventProgressionAnalyzer.ProgressionAnalysis?,
        followUp: BriefingFollowUpLink?,
        deadlineFriendly: String?,
        deadlinePassed: Boolean,
        isCancelled: Boolean,
        isResolved: Boolean
    ): String? {
        if (followUp != null) {
            val priorRef = followUp.priorIssueNumber?.let {
                BriefingEditionResolver.formatShortIssueNumber(it)
            } ?: "前期刊物"
            return "接续${priorRef}关注 · ${followUp.title}"
        }
        if (progression?.hasConflict == true) return "存在不同时间或安排表述，待核对原文确认"
        if (isCancelled) return "此前相关安排不再执行"
        if (isResolved) return "该事项已在休息期间完结"
        if (deadlinePassed && deadlineFriendly != null) return "原定 $deadlineFriendly 截止，当前处理状态待确认"

        val visibleCombined = evMessages.joinToString(" ") { it.content }
        if (visibleCombined.contains("模板不变") || visibleCombined.contains("方式不变") || visibleCombined.contains("通道不变")) {
            return "提交方式与既有规范保持不变"
        }
        if (progression?.activeSupplements?.isNotEmpty() == true) {
            return "此前补充的格式与材料要求仍需一并核对"
        }
        if (deadlineFriendly != null && !title.contains(deadlineFriendly.substringAfterLast(" "))) {
            return "有效截止时间：$deadlineFriendly"
        }
        return null
    }

    private fun buildPostWakeAction(
        ev: BriefingSourceEvent,
        evMessages: List<BriefingSourceMessage>,
        progression: EventProgressionAnalyzer.ProgressionAnalysis?,
        deadlineFriendly: String?,
        deadlinePassed: Boolean,
        isCancelled: Boolean,
        isResolved: Boolean,
        isInsufficient: Boolean
    ): String? {
        if (isCancelled || isResolved) return null
        if (progression?.hasConflict == true) return "点开下方消息依据核对先后发送内容，再决定后续安排。"
        if (isInsufficient) return "如想确认来意，醒后可点击查看消息依据或在原应用中核实。"
        if (deadlinePassed && deadlineFriendly != null) {
            return "原截止时间（$deadlineFriendly）已过，处理状态待确认，建议核对实际进度。"
        }
        val combined = evMessages.joinToString(" ") { it.content }
        return when {
            ev.requiresUser == "YES" && progression?.activeSupplements?.isNotEmpty() == true && deadlineFriendly != null ->
                "请于 $deadlineFriendly 前办理，并对照补充命名或材料要求核对无误。"
            ev.requiresUser == "YES" && deadlineFriendly != null ->
                "请留意在 $deadlineFriendly 前处理完毕。"
            ev.requiresUser == "YES" && (combined.contains("方便") || combined.contains("吗") || combined.contains("回复")) ->
                "醒后可按自身日程回复确认时间。"
            ev.requiresUser == "YES" ->
                "醒后可按需处理或回复。"
            else -> null
        }
    }

    private fun buildGuardDecisionSummary(
        ev: BriefingSourceEvent,
        evDecisions: List<BriefingSourceDecision>,
        ctx: BriefingSessionContext,
        zoneId: ZoneId
    ): String {
        val latestDec = evDecisions.maxByOrNull { it.createdAtMillis }
        val wakePlan = ctx.wakePlans.lastOrNull { it.eventId == ev.eventId }
        val exec = wakePlan?.let { p -> ctx.alarmExecutions.lastOrNull { it.planId == p.planId } }

        return buildList {
            if (latestDec != null) {
                add("值守研判动作：${UiFormatters.friendlyDecisionSummary(latestDec.action, latestDec.targetWakeAtMillis, zoneId)}")
                val cleanDecReason = UiFormatters.humanizeText(latestDec.reason, zoneId)
                if (cleanDecReason.isNotBlank()) {
                    add("研判说明：$cleanDecReason")
                }
                add("校验状态：${UiFormatters.formatValidationStatus(latestDec.validationStatus)}")
            } else {
                add("该事件未触发独立唤醒，仅纳入本期简报汇总。")
            }
            if (exec != null) {
                add("闹钟执行：${exec.status}")
            }
        }.joinToString("\n")
    }

    /**
     * Sanitizes historical event reasons strictly for rare cases where all raw messages
     * were purged; removes internal decision jargon completely.
     */
    private fun sanitizePureFactualReason(rawReason: String, zoneId: ZoneId): String {
        if (rawReason.isBlank()) return ""
        val clean = UiFormatters.humanizeText(rawReason, zoneId)
            .replace(Regex("""^[（(]?命中[^）)]*[）)]?"""), "")
            .replace(Regex("""[（(][^）)]*(?:evidenceIds|resolutionEvidenceIds|schemaVersion|matchedEventId)[^）)]*[）)]"""), "")
            .trim()
        if (internalGuardDecisionMarkers.any { clean.contains(it, ignoreCase = true) }) {
            return ""
        }
        return clean
    }

    private fun buildShortNews(
        remainingMessages: List<BriefingSourceMessage>,
        minorEvents: List<BriefingSourceEvent>,
        endDate: LocalDate,
        zoneId: ZoneId
    ): List<BriefingShortNewsItem> {
        val result = mutableListOf<BriefingShortNewsItem>()
        val coveredConvIds = mutableSetOf<String>()

        remainingMessages
            .groupBy { it.conversationId }
            .values
            .sortedByDescending { msgs -> msgs.maxOf { it.receivedAtMillis } }
            .forEach { msgs ->
                val sorted = msgs.sortedBy { it.receivedAtMillis }
                val first = sorted.first()
                val last = sorted.last()
                coveredConvIds.add(first.conversationId)
                val relatedEvent = minorEvents.firstOrNull { it.conversationId == first.conversationId }
                val summary = if (relatedEvent != null) {
                    val msgSummary = summarizeConversationMessages(sorted)
                    val safeEvFact = sanitizePureFactualReason(relatedEvent.reason, zoneId)
                    if (sorted.all { it.visibility == "MISSING" } && safeEvFact.isNotBlank()) safeEvFact else msgSummary
                } else {
                    summarizeConversationMessages(sorted)
                }
                result.add(
                    BriefingShortNewsItem(
                        id = "short:${first.conversationId}",
                        source = first.conversationLabel,
                        summary = summary,
                        timeLabel = formatStepClock(last.receivedAtMillis, endDate, zoneId),
                        messageCount = sorted.size,
                        conversationId = first.conversationId,
                        evidenceIds = sorted.takeLast(8).map { it.messageId }
                    )
                )
            }

        minorEvents
            .filter { it.conversationId !in coveredConvIds }
            .forEach { ev ->
                val safeSummary = sanitizePureFactualReason(ev.reason, zoneId)
                    .ifBlank { HeadlineComposer.smartShortenHeadline(ev.title, 26) }
                result.add(
                    BriefingShortNewsItem(
                        id = "short:ev:${ev.eventId}",
                        source = ev.conversationLabel,
                        summary = safeSummary,
                        timeLabel = formatStepClock(ev.updatedAtMillis, endDate, zoneId),
                        messageCount = ev.evidenceMessageIds.size.coerceAtLeast(1),
                        conversationId = ev.conversationId,
                        evidenceIds = ev.evidenceMessageIds
                    )
                )
            }

        return result.take(10)
    }

    private fun summarizeConversationMessages(msgs: List<BriefingSourceMessage>): String {
        val senders = msgs.map { it.senderLabel }
            .filter { it.isNotBlank() && it != "未知发信人" }
            .distinct()
        val substantiveSnippets = msgs
            .filter { it.visibility != "MISSING" && it.content.isNotBlank() }
            .filterNot { isFillerChatter(it.content) }
            .map { summarizeMessageSnippet(it.content, it.visibility, maxLen = 46) }
            .distinct()
        val fallbackSnippets = msgs
            .filter { it.visibility != "MISSING" && it.content.isNotBlank() }
            .map { summarizeMessageSnippet(it.content, it.visibility, maxLen = 46) }
            .distinct()
        val chosenSnippets = if (substantiveSnippets.isNotEmpty()) substantiveSnippets else fallbackSnippets

        if (chosenSnippets.isEmpty()) {
            return "收到 ${msgs.size} 条动态，受系统通知折叠或隐藏限制未能读取正文。"
        }
        if (msgs.size == 1) {
            val m = msgs.first()
            return if (m.conversationType == "PRIVATE") {
                "提到：${chosenSnippets.first()}"
            } else {
                "${m.senderLabel}提及：${chosenSnippets.first()}"
            }
        }
        val senderPrefix = when {
            senders.size == 1 -> "${senders.first()}发送 ${msgs.size} 条消息"
            senders.size >= 2 -> "${senders.take(2).joinToString("、")}等共有 ${msgs.size} 条交流"
            else -> "共有 ${msgs.size} 条动态"
        }
        val topicPreview = chosenSnippets.takeLast(2).joinToString("；")
        return "$senderPrefix，提及：$topicPreview。"
    }

    private fun isFillerChatter(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.length <= 4) {
            return trimmed in setOf("哈哈", "哈哈哈", "好的", "收到", "嗯嗯", "ok", "OK", "666", "1", "+1", "赞", "哦哦", "？", "?")
        }
        return Regex("""^(哈+|呵+|收到+|好的+|ok+|666+|\[表情\]|\[图片\])$""", RegexOption.IGNORE_CASE).matches(trimmed)
    }

    fun buildTodos(
        ctx: BriefingSessionContext,
        zoneId: ZoneId = ZoneId.systemDefault(),
        referenceNowMillis: Long = ctx.endAtMillis
    ): List<BriefingTodoItem> {
        val messageById = ctx.messages.associateBy { it.messageId }
        val decisionsByEvent = ctx.decisions.groupBy { it.eventId }
        val wakePlansByEvent = ctx.wakePlans.groupBy { it.eventId }

        return ctx.events
            .filter { ev ->
                val evMsgs = ev.evidenceMessageIds.mapNotNull { messageById[it] }
                val hasVisibleOrStructuredFact = evMsgs.any { it.visibility != "MISSING" && it.content.isNotBlank() } ||
                    ev.completionDeadlineAtIso != null ||
                    ev.interventionDeadlineAtIso != null
                ev.status !in setOf("CANCELLED", "RESOLVED") && (
                    ev.requiresUser == "YES" ||
                        (ev.risk in setOf("CRITICAL", "HIGH", "MEDIUM") && hasVisibleOrStructuredFact) ||
                        ev.completionDeadlineAtIso != null ||
                        ev.interventionDeadlineAtIso != null ||
                        ev.matchedWatchIntent
                    )
            }
            .sortedWith(
                compareByDescending<BriefingSourceEvent> { eventPriorityScore(it, ctx, messageById) }
                    .thenBy { it.completionDeadlineAtIso ?: it.interventionDeadlineAtIso ?: "9999" }
            )
            .map { ev ->
                val evMsgs = ev.evidenceMessageIds.mapNotNull { messageById[it] }
                val deadlineIso = ev.completionDeadlineAtIso ?: ev.interventionDeadlineAtIso
                val deadlineFriendly = UiFormatters.formatIsoToFriendlyLocal(deadlineIso, zoneId)
                val deadlinePassed = EventProgressionAnalyzer.isDeadlinePassed(deadlineIso, referenceNowMillis)
                val cls = EventClassifier.classify(ev, evMsgs, null)
                val composed = HeadlineComposer.compose(ev, evMsgs, null, cls.changeType, deadlineFriendly, zoneId)

                val latestDec = decisionsByEvent[ev.eventId]?.maxByOrNull { it.createdAtMillis }
                val firedPlan = wakePlansByEvent[ev.eventId]?.lastOrNull {
                    it.state in setOf("ACKNOWLEDGED", "FIRING", "SCHEDULED")
                }
                val wakeLabel = when {
                    firedPlan != null && firedPlan.state == "ACKNOWLEDGED" ->
                        "曾于 ${formatClock(firedPlan.targetAtMillis, zoneId)} 响铃唤醒"
                    latestDec?.action == "DEFER_TO_SESSION_END" -> "已延后至醒后处理"
                    else -> null
                }

                val urgencyTag = when {
                    deadlinePassed -> "截止已过"
                    cls.changeType == "延期" || cls.changeType == "改期" -> cls.changeType
                    ev.urgency == "IMMEDIATE" || (ev.risk == "CRITICAL" && !composed.isInsufficientContent) -> "今日必办"
                    deadlineIso != null && ev.risk == "HIGH" -> "即将到期"
                    deadlineIso != null -> "有时限"
                    ev.conversationType == "PRIVATE" && ev.requiresUser == "YES" -> "需回复"
                    else -> "待确认"
                }

                BriefingTodoItem(
                    eventId = ev.eventId,
                    conversationId = ev.conversationId,
                    title = composed.title,
                    sourceLabel = ev.conversationLabel,
                    urgencyTag = urgencyTag,
                    status = ev.status,
                    deadlineLabel = deadlineFriendly,
                    deadlineAtIso = deadlineIso,
                    deadlinePassedUnconfirmed = deadlinePassed,
                    latestEffectiveSummary = buildTodoSummary(ev, composed.isInsufficientContent, deadlineFriendly, deadlinePassed),
                    wakeRecordLabel = wakeLabel,
                    estimatedMinutes = ev.estimatedMaxMinutes,
                    evidenceIds = ev.evidenceMessageIds,
                    isUrgent = !deadlinePassed && !composed.isInsufficientContent &&
                        (ev.risk in setOf("CRITICAL", "HIGH") || ev.urgency == "IMMEDIATE")
                )
            }
    }

    private fun buildTodoSummary(
        ev: BriefingSourceEvent,
        isInsufficient: Boolean,
        deadlineFriendly: String?,
        deadlinePassed: Boolean
    ): String {
        val base = when {
            deadlinePassed && deadlineFriendly != null -> "原截止时间（$deadlineFriendly）已过，处理状态待确认"
            isInsufficient -> "原文内容简短或受限，待醒后核对"
            deadlineFriendly != null -> "$deadlineFriendly 前"
            ev.requiresUser == "YES" -> "醒后核对并回复"
            else -> "醒后留意确认"
        }
        return if (ev.estimatedMaxMinutes != null && !deadlinePassed && !isInsufficient) {
            "$base · 约 ${ev.estimatedMaxMinutes} 分钟"
        } else {
            base
        }
    }

    fun buildGuardNote(
        ctx: BriefingSessionContext,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): BriefingGuardNote {
        val durationMillis = (ctx.endAtMillis - ctx.startAtMillis).coerceAtLeast(0L)
        val durationText = UiFormatters.formatDurationChinese(durationMillis)
        val inRestCount = ctx.messages.count { it.receivedAtMillis >= ctx.startAtMillis }
        val preRestCount = (ctx.messages.size - inRestCount).coerceAtLeast(0)
        val endDate = Instant.ofEpochMilli(ctx.endAtMillis).atZone(zoneId).toLocalDate()

        val effectiveWakes = ctx.alarmExecutions.count {
            it.planType == "EVENT_WAKE" && it.status in setOf("AUDIO_PLAYED", "USER_ACKNOWLEDGED")
        }.let { execCount ->
            if (execCount > 0) execCount
            else ctx.wakePlans.count { it.planType == "EVENT_WAKE" && it.state in setOf("ACKNOWLEDGED", "FIRING") }
        }

        val gapSummaries = ctx.coverageGaps.map { gap ->
            val startStr = formatStepClock(gap.startAtMillis, endDate, zoneId)
            val endStr = gap.endAtMillis?.let { formatStepClock(it, endDate, zoneId) }
            val cleanCause = UiFormatters.sanitizeGapCause(gap.cause)
            if (endStr != null && endStr != startStr) {
                "$startStr 至 $endStr 监听或调度曾中断（$cleanCause）"
            } else {
                "$startStr 前后发生覆盖中断（$cleanCause）"
            }
        }

        val summarySentence = buildString {
            append("本次休息持续 $durationText，期间新收录 $inRestCount 条通知")
            if (preRestCount > 0) {
                append("（另参考 $preRestCount 条休息前背景消息）")
            }
            append("，整理出 ${ctx.events.size} 件独立事项，")
            append(if (effectiveWakes == 0) "期间未主动提前唤醒你。" else "期间共触发 $effectiveWakes 次提前唤醒。")
            if (ctx.aiFallbackCount > 0) {
                append(" 其中 ${ctx.aiFallbackCount} 次分析改由本地规则兜底。")
            }
            if (ctx.incompleteAnalysisCount > 0) {
                append(" 另有 ${ctx.incompleteAnalysisCount} 条消息在结束前未完成在线分析。")
            }
        }

        val honestyFootnote = if (ctx.coverageGaps.isNotEmpty()) {
            "覆盖说明：休息期间存在监听或权限中断记录，中断时段内可能有通知未被收录。"
        } else {
            "覆盖说明：仅记录系统实际投递到通知栏且本应用可读取的内容；折叠、隐藏或未弹窗通知可能无法收录。"
        }

        return BriefingGuardNote(
            restDurationMillis = durationMillis,
            capturedMessageCount = inRestCount,
            organizedEventCount = ctx.events.size,
            actualWakeCount = effectiveWakes,
            hasCoverageGaps = ctx.coverageGaps.isNotEmpty(),
            coverageGapSummaries = gapSummaries,
            aiFallbackUsed = ctx.aiFallbackCount > 0,
            incompleteAnalysisCount = ctx.incompleteAnalysisCount,
            summarySentence = summarySentence,
            honestyFootnote = honestyFootnote
        )
    }

    internal fun matchFollowUp(
        ev: BriefingSourceEvent,
        ctx: BriefingSessionContext,
        evMessages: List<BriefingSourceMessage>
    ): BriefingFollowUpLink? {
        if (ctx.activeFollowUps.isEmpty()) return null
        val candidates = ctx.activeFollowUps.filter { fu ->
            fu.conversationId == ev.conversationId && fu.conversationId.isNotBlank()
        }
        if (candidates.isEmpty()) return null

        val hasNewUpdateSinceLastEval: (BriefingFollowUpLink) -> Boolean = { fu ->
            evMessages.any { it.receivedAtMillis > fu.lastEvaluatedAtMillis } ||
                ev.updatedAtMillis > fu.lastEvaluatedAtMillis
        }

        val directEventMatch = candidates.firstOrNull { fu ->
            fu.sourceEventId.isNotBlank() &&
                fu.sourceEventId == ev.eventId &&
                hasNewUpdateSinceLastEval(fu)
        }
        if (directEventMatch != null) return directEventMatch

        val combinedEventText = "${ev.title} ${evMessages.joinToString(" ") { it.content }}"
        return candidates
            .filter { hasNewUpdateSinceLastEval(it) }
            .mapNotNull { fu ->
                val score = topicOverlapScore(fu.title, combinedEventText)
                if (score > 0) fu to score else null
            }
            .maxWithOrNull(
                compareBy<Pair<BriefingFollowUpLink, Int>> { it.second }
                    .thenByDescending { it.first.lastEvaluatedAtMillis }
            )?.first
    }

    private fun topicOverlapScore(followUpTitle: String, candidateText: String): Int {
        val tokens = extractMeaningfulBigrams(followUpTitle)
        if (tokens.isEmpty()) return 0
        val matches = tokens.count { candidateText.contains(it, ignoreCase = true) }
        val minRequired = if (followUpTitle.length <= 4) 1 else 2
        return if (matches >= minRequired || (tokens.size == 1 && matches == 1 && tokens.first().length >= 3)) {
            matches
        } else {
            0
        }
    }

    private fun extractMeaningfulBigrams(title: String): Set<String> {
        val cleaned = followUpStopwords.fold(title) { acc, sw -> acc.replace(sw, " ") }
        val chunks = cleaned.split(Regex("[\\s，。、“”\"'：:（）()·\\-—]+"))
            .map { it.trim() }
            .filter { it.length >= 2 }
        val out = mutableSetOf<String>()
        chunks.forEach { chunk ->
            if (chunk.length <= 4) {
                out += chunk
            } else {
                for (i in 0..(chunk.length - 3)) {
                    out += chunk.substring(i, i + 3)
                }
            }
        }
        return out
    }

    private fun isLeadEligible(
        ev: BriefingSourceEvent,
        evMsgs: List<BriefingSourceMessage>,
        progression: EventProgressionAnalyzer.ProgressionAnalysis?
    ): Boolean {
        if (ev.status == "RESOLVED") return false
        val cls = EventClassifier.classify(ev, evMsgs, progression)
        val composed = HeadlineComposer.compose(ev, evMsgs, progression, cls.changeType, null, ZoneId.systemDefault())
        if (!composed.allowAsLeadStory) return false

        if (ev.matchedWatchIntent) return true
        if (ev.risk in setOf("CRITICAL", "HIGH")) return true
        if (ev.urgency == "IMMEDIATE") return true
        if (ev.requiresUser == "YES" && (ev.completionDeadlineAtIso != null || ev.interventionDeadlineAtIso != null)) return true
        if (ev.status == "CANCELLED" && ev.revision > 1) return true
        return false
    }

    private fun eventPriorityScore(
        ev: BriefingSourceEvent,
        ctx: BriefingSessionContext,
        messageById: Map<String, BriefingSourceMessage>
    ): Int {
        val evMsgs = ev.evidenceMessageIds.mapNotNull { messageById[it] }
        val visible = evMsgs.any { it.visibility != "MISSING" && it.content.isNotBlank() }
        var score = 0
        if (visible) score += 20
        if (ev.status !in setOf("CANCELLED", "RESOLVED")) score += 50
        if (ev.matchedWatchIntent) score += 40
        if (ctx.activeFollowUps.any { it.conversationId == ev.conversationId }) score += 25
        score += when (ev.risk) {
            "CRITICAL" -> 100
            "HIGH" -> 70
            "MEDIUM" -> 35
            "LOW" -> 10
            else -> 15
        }
        if (ev.urgency == "IMMEDIATE") score += 45
        if (ev.requiresUser == "YES") score += 30
        if (ev.completionDeadlineAtIso != null || ev.interventionDeadlineAtIso != null) score += 20
        return score
    }

    internal fun inferCategory(convLabel: String, convType: String, combinedText: String): String {
        val pseudoEvent = BriefingSourceEvent(
            eventId = "cat",
            sessionId = "s",
            conversationId = "c",
            conversationLabel = convLabel,
            conversationType = convType,
            title = combinedText,
            status = "OPEN",
            risk = "LOW",
            urgency = "CAN_WAIT",
            completionDeadlineAtIso = null,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = null,
            revision = 1,
            requiresUser = "NO",
            reason = "",
            updatedAtMillis = 0L,
            matchedWatchIntent = false,
            watchIntentEvidence = null,
            evidenceMessageIds = emptyList()
        )
        return EventClassifier.classify(pseudoEvent, emptyList(), null).domainCategory
    }

    private fun formatConversationSource(
        convLabel: String,
        convType: String,
        senders: List<String>
    ): String {
        if (convType != "GROUP" || senders.isEmpty()) return convLabel
        val senderHint = when {
            senders.size == 1 -> senders.first()
            else -> "${senders.first()}等"
        }
        return "$convLabel · $senderHint"
    }

    private fun summarizeMessageSnippet(content: String, visibility: String, maxLen: Int = 84): String {
        if (visibility == "MISSING" || content.isBlank()) return "（系统未提供正文内容）"
        val oneLine = content.replace(Regex("\\s+"), " ").trim()
        return if (oneLine.length <= maxLen) oneLine else oneLine.take(maxLen - 1) + "…"
    }

    private fun formatStepClock(millis: Long, refEndDate: LocalDate, zoneId: ZoneId): String {
        val zdt = Instant.ofEpochMilli(millis).atZone(zoneId)
        val msgDate = zdt.toLocalDate()
        return if (msgDate != refEndDate && ChronoUnit.DAYS.between(msgDate, refEndDate) > 1) {
            zdt.format(monthDayClockFmt)
        } else if (msgDate == refEndDate.minusDays(1)) {
            if (zdt.hour >= 18) "昨晚 ${zdt.format(clockFmt)}" else zdt.format(monthDayClockFmt)
        } else {
            zdt.format(clockFmt)
        }
    }

    private fun formatClock(millis: Long, zoneId: ZoneId): String =
        Instant.ofEpochMilli(millis).atZone(zoneId).format(clockFmt)
}
