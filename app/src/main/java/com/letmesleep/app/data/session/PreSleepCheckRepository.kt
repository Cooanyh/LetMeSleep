package com.letmesleep.app.data.session

import com.letmesleep.app.data.db.ConversationEntity
import com.letmesleep.app.data.db.EventDao
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.EventEvidenceEntity
import com.letmesleep.app.data.db.MessageEntity
import com.letmesleep.app.data.db.NotificationDao
import com.letmesleep.app.data.db.PersistentFollowUpDao
import com.letmesleep.app.data.db.PersistentFollowUpEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.EventAnalysisRequest
import com.letmesleep.app.domain.analysis.EventRisk
import com.letmesleep.app.domain.analysis.EventUrgency
import com.letmesleep.app.domain.analysis.LocalChineseDeadlineParser
import com.letmesleep.app.domain.analysis.LocalFallbackAnalyzer
import com.letmesleep.app.domain.analysis.TriState
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.domain.scheduling.WakeCalculationInput
import com.letmesleep.app.domain.scheduling.WakeTimeCalculator
import com.letmesleep.app.domain.security.SensitiveTextRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

enum class PreSleepCheckWindow(val label: String) {
    LAST_1_HOUR("最近 1 小时"),
    LAST_3_HOURS("最近 3 小时"),
    TODAY("今天"),
    SINCE_LAST_REST("上次休息结束以来")
}

enum class PreSleepItemSource {
    EVENT,
    FOLLOW_UP,
    MESSAGE
}

data class PreSleepEvidenceLine(
    val messageId: String,
    val senderLabel: String,
    val content: String,
    val receivedAtMillis: Long
)

data class PreSleepCheckItem(
    val itemId: String,
    val sourceType: PreSleepItemSource,
    val eventId: String?,
    val followUpId: String?,
    val conversationId: String,
    val title: String,
    val risk: String,
    val sourceLabel: String,
    val evidenceSummary: String,
    val rawEvidence: List<PreSleepEvidenceLine>,
    val deadlineAtIso: String?,
    val deadlineAtMillis: Long?,
    val estimatedMaxMinutes: Int?,
    val suggestedLatestWakeAtMillis: Long?,
    val conflictsWithRest: Boolean,
    val statusTags: List<String>,
    val reason: String,
    val uncertainty: List<String>,
    val isCancelledOrResolved: Boolean = false
)

data class PreSleepCheckReport(
    val window: PreSleepCheckWindow,
    val windowStartMillis: Long,
    val captureOnlyDuringRestActive: Boolean,
    val captureAvailabilityNote: String?,
    val items: List<PreSleepCheckItem>,
    val checkedAtMillis: Long
)

/**
 * Local-only Bedtime Smart Check & Cross-Session Persistent Follow-Up manager.
 * - Never reads WeChat/QQ private databases and never widens notification access.
 * - Never uploads history to cloud AI automatically and never blocks starting rest.
 * - Never creates WakePlans or AlarmManager alarms before the user confirms rest start.
 */
class PreSleepCheckRepository(
    private val notificationDao: NotificationDao,
    private val eventDao: EventDao,
    private val restSessionDao: RestSessionDao,
    private val followUpDao: PersistentFollowUpDao,
    private val cipher: TextCipher,
    private val fallbackAnalyzer: LocalFallbackAnalyzer = LocalFallbackAnalyzer(),
    private val clock: Clock = Clock.systemDefaultZone()
) {
    private val wakeCalculator = WakeTimeCalculator(clock)

    suspend fun runCheck(
        window: PreSleepCheckWindow,
        plannedEndAtMillis: Long?,
        wakeConfig: WakeCalculationConfig,
        settings: AppSettings
    ): PreSleepCheckReport = withContext(Dispatchers.IO) {
        val nowMillis = clock.millis()
        val zone = clock.zone
        val nowDt = OffsetDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)

        // Archive expired persistent follow-ups cleanly before evaluating
        followUpDao.expirePastDeadlines(nowMillis = nowMillis, updatedAtMillis = nowMillis)

        val windowStart = computeWindowStart(window, nowMillis, zone)
        val convMap = mutableMapOf<String, ConversationEntity>()
        val messages = notificationDao.getMessagesSince(windowStart, limit = 200)
        val events = eventDao.getEventsSince(windowStart, limit = 200)
        val activeFollowUps = followUpDao.getActive()

        suspend fun resolveConv(convId: String): ConversationEntity? {
            return convMap[convId] ?: notificationDao.getConversationById(convId)?.also { convMap[convId] = it }
        }

        val captureNote = if (settings.captureOnlyDuringRest && messages.isEmpty()) {
            "当前已开启「仅休息期间采集通知」，此前非休息时段未保存历史通知；以下仅检查已留存事件与持续关注事项。"
        } else {
            null
        }

        val items = mutableListOf<PreSleepCheckItem>()
        val coveredMessageIds = mutableSetOf<String>()
        val coveredEventIds = mutableSetOf<String>()
        val coveredMessageFollowUps = mutableSetOf<Pair<String, String>>()

        // 1. Evaluate active persistent follow-ups first
        for (fu in activeFollowUps) {
            fu.sourceEventId?.let { coveredEventIds.add(it) }
            if (fu.sourceEventId == null) {
                coveredMessageFollowUps.add(fu.conversationId to fu.summary)
                coveredMessageFollowUps.add(fu.conversationId to fu.title)
            }
            val sourceMsgs = fu.sourceEventId?.let { eventDao.getEvidenceMessagesForEvent(it) }.orEmpty()
            sourceMsgs.forEach { coveredMessageIds.add(it.id) }
            val evidenceLines = decryptEvidence(sourceMsgs)

            val deadlineDt = fu.deadlineAtIso?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
                ?: fu.deadlineAtMillis?.let { OffsetDateTime.ofInstant(Instant.ofEpochMilli(it), zone) }
            val riskEnum = runCatching { EventRisk.valueOf(fu.risk) }.getOrDefault(EventRisk.MEDIUM)
            val calc = wakeCalculator.calculate(
                WakeCalculationInput(
                    requiresUser = TriState.YES,
                    risk = riskEnum,
                    urgency = if (deadlineDt != null) EventUrgency.TIME_BOUND else EventUrgency.CAN_WAIT,
                    completionDeadlineAt = deadlineDt,
                    interventionDeadlineAt = null,
                    estimatedDurationMaxMinutes = fu.estimatedMaxMinutes,
                    reliableNormalWakeAt = plannedEndAtMillis?.let { Instant.ofEpochMilli(it) },
                    config = wakeConfig
                )
            )
            val suggestedWake = calc.latestSafeWakeAt?.toEpochMilli()
            val conflicts = calc.action == WakeAction.WAKE_IMMEDIATE ||
                (calc.action == WakeAction.SCHEDULE_WAKE && (plannedEndAtMillis == null || (suggestedWake ?: Long.MAX_VALUE) < plannedEndAtMillis))
            val tags = buildList {
                add("持续关注")
                if (conflicts) add("早于起床时间") else add("可延后至醒后")
            }

            followUpDao.upsert(
                fu.copy(
                    lastEvaluationNote = calc.explanation,
                    updatedAtMillis = nowMillis
                )
            )

            items.add(
                PreSleepCheckItem(
                    itemId = "fu:${fu.id}",
                    sourceType = PreSleepItemSource.FOLLOW_UP,
                    eventId = fu.sourceEventId,
                    followUpId = fu.id,
                    conversationId = fu.conversationId,
                    title = fu.title,
                    risk = fu.risk,
                    sourceLabel = fu.conversationLabel,
                    evidenceSummary = fu.summary,
                    rawEvidence = evidenceLines,
                    deadlineAtIso = deadlineDt?.toString(),
                    deadlineAtMillis = deadlineDt?.toInstant()?.toEpochMilli(),
                    estimatedMaxMinutes = fu.estimatedMaxMinutes,
                    suggestedLatestWakeAtMillis = suggestedWake,
                    conflictsWithRest = conflicts,
                    statusTags = tags,
                    reason = "${fu.summary}｜${calc.explanation}",
                    uncertainty = if (deadlineDt == null) listOf("未设定明确截止时间，建议确认是否需要提前闹钟") else emptyList()
                )
            )
        }

        // 2. Evaluate recent events (unhandled OPEN/UPDATED, plus recently UPDATED/CANCELLED for visibility)
        for (ev in events) {
            if (ev.id in coveredEventIds) continue
            val evMsgs = eventDao.getEvidenceMessagesForEvent(ev.id)
            evMsgs.forEach { coveredMessageIds.add(it.id) }
            if (ev.status == "RESOLVED" && ev.updatedAtMillis < windowStart) continue

            val conv = resolveConv(ev.conversationId)
            val sourceLabel = conv?.let { "${it.app} · ${it.displayName}" } ?: "会话"
            val evidenceLines = decryptEvidence(evMsgs)
            val isCancelledOrResolved = ev.status in setOf("CANCELLED", "RESOLVED")
            val deadlineDt = ev.completionDeadlineAtIso?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
                ?: ev.interventionDeadlineAtIso?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
            val riskEnum = runCatching { EventRisk.valueOf(ev.risk) }.getOrDefault(EventRisk.MEDIUM)
            val urgencyEnum = runCatching { EventUrgency.valueOf(ev.urgency) }.getOrDefault(EventUrgency.UNKNOWN)
            val reqEnum = runCatching { TriState.valueOf(ev.requiresUser) }.getOrDefault(TriState.UNKNOWN)

            if (!isCancelledOrResolved && reqEnum == TriState.NO && riskEnum in setOf(EventRisk.LOW, EventRisk.UNKNOWN)) {
                continue
            }

            val calc = if (!isCancelledOrResolved) {
                wakeCalculator.calculate(
                    WakeCalculationInput(
                        requiresUser = reqEnum,
                        risk = riskEnum,
                        urgency = if (deadlineDt != null && urgencyEnum == EventUrgency.UNKNOWN) EventUrgency.TIME_BOUND else urgencyEnum,
                        completionDeadlineAt = ev.completionDeadlineAtIso?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() },
                        interventionDeadlineAt = ev.interventionDeadlineAtIso?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() },
                        estimatedDurationMaxMinutes = ev.estimatedMaxMinutes,
                        reliableNormalWakeAt = plannedEndAtMillis?.let { Instant.ofEpochMilli(it) },
                        config = wakeConfig
                    )
                )
            } else null

            val suggestedWake = calc?.latestSafeWakeAt?.toEpochMilli()
            val conflicts = calc != null && (calc.action == WakeAction.WAKE_IMMEDIATE ||
                (calc.action == WakeAction.SCHEDULE_WAKE && (plannedEndAtMillis == null || (suggestedWake ?: Long.MAX_VALUE) < plannedEndAtMillis)))

            val tags = buildList {
                when (ev.status) {
                    "CANCELLED" -> add("近期已取消")
                    "RESOLVED" -> add("已处理")
                    "UPDATED" -> add("近期改期/更新")
                    else -> add("尚未处理")
                }
                if (conflicts) add("早于起床时间")
            }

            items.add(
                PreSleepCheckItem(
                    itemId = "ev:${ev.id}",
                    sourceType = PreSleepItemSource.EVENT,
                    eventId = ev.id,
                    followUpId = null,
                    conversationId = ev.conversationId,
                    title = ev.title,
                    risk = ev.risk,
                    sourceLabel = sourceLabel,
                    evidenceSummary = evidenceLines.lastOrNull()?.content ?: ev.reason,
                    rawEvidence = evidenceLines,
                    deadlineAtIso = deadlineDt?.toString(),
                    deadlineAtMillis = deadlineDt?.toInstant()?.toEpochMilli(),
                    estimatedMaxMinutes = ev.estimatedMaxMinutes,
                    suggestedLatestWakeAtMillis = suggestedWake,
                    conflictsWithRest = conflicts,
                    statusTags = tags,
                    reason = calc?.explanation ?: ev.reason,
                    uncertainty = if (deadlineDt == null && !isCancelledOrResolved) {
                        listOf("复用已有分析，暂无明确截止时间")
                    } else emptyList(),
                    isCancelledOrResolved = isCancelledOrResolved
                )
            )
        }

        // 3. Evaluate captured messages in window not yet linked to any event (100% local, zero cloud AI)
        val unlinkedByConv = messages
            .filter { it.id !in coveredMessageIds }
            .groupBy { it.conversationId }

        for ((convId, convMsgs) in unlinkedByConv) {
            val conv = resolveConv(convId) ?: continue
            val sorted = convMsgs.sortedBy { it.receivedAtMillis }
            val decryptedLines = decryptEvidence(sorted)
            val snippets = decryptedLines.map { line ->
                ContextMessageSnippet(
                    messageId = line.messageId,
                    senderLabel = line.senderLabel,
                    content = line.content,
                    receivedAtIso = OffsetDateTime.ofInstant(Instant.ofEpochMilli(line.receivedAtMillis), zone).toString()
                )
            }
            val latestSnippet = snippets.lastOrNull() ?: continue
            val redactedLatest = SensitiveTextRedactor.redact(latestSnippet.content).take(80)
            val candidateTitle = "${conv.displayName} · ${latestSnippet.senderLabel}"
            if ((convId to redactedLatest) in coveredMessageFollowUps ||
                (convId to candidateTitle) in coveredMessageFollowUps
            ) {
                convMsgs.forEach { coveredMessageIds.add(it.id) }
                continue
            }
            val localReq = EventAnalysisRequest(
                requestId = "presleep-${latestSnippet.messageId}",
                sessionId = "presleep-check",
                eventId = "presleep-${latestSnippet.messageId}",
                eventRevision = 1,
                currentTimeIso = nowDt.toString(),
                zoneId = zone.id,
                restMode = RestMode.NIGHT,
                plannedEndTimeIso = plannedEndAtMillis?.let { OffsetDateTime.ofInstant(Instant.ofEpochMilli(it), zone).toString() },
                appliedStrategy = PolicyStrategy.SMART,
                conversationLabel = conv.displayName,
                messages = snippets,
                watchIntent = settings.watchIntentText,
                allowCloudAi = false
            )
            val localDecision = fallbackAnalyzer.analyze(localReq, "睡前本地快速核查")
            val parsedDeadline = LocalChineseDeadlineParser.parseDeadline(
                snippets.joinToString(" ") { it.content },
                nowDt
            )
            val hasActionCue = parsedDeadline != null ||
                localDecision.requiresUser == TriState.YES ||
                localDecision.risk in setOf(EventRisk.HIGH, EventRisk.CRITICAL) ||
                ACTIONABLE_LOCAL_CUES.any { latestSnippet.content.contains(it) }

            if (!hasActionCue) continue

            val effectiveUrgency = when {
                localDecision.urgency == EventUrgency.IMMEDIATE -> EventUrgency.IMMEDIATE
                parsedDeadline != null -> EventUrgency.TIME_BOUND
                else -> localDecision.urgency
            }
            val effectiveRisk = if (parsedDeadline != null && localDecision.risk == EventRisk.LOW) {
                EventRisk.MEDIUM
            } else {
                localDecision.risk
            }
            val calc = wakeCalculator.calculate(
                WakeCalculationInput(
                    requiresUser = if (parsedDeadline != null) TriState.YES else localDecision.requiresUser,
                    risk = effectiveRisk,
                    urgency = effectiveUrgency,
                    completionDeadlineAt = parsedDeadline,
                    interventionDeadlineAt = null,
                    estimatedDurationMaxMinutes = 20,
                    reliableNormalWakeAt = plannedEndAtMillis?.let { Instant.ofEpochMilli(it) },
                    config = wakeConfig
                )
            )
            val suggestedWake = calc.latestSafeWakeAt?.toEpochMilli()
            val conflicts = calc.action == WakeAction.WAKE_IMMEDIATE ||
                (calc.action == WakeAction.SCHEDULE_WAKE && (plannedEndAtMillis == null || (suggestedWake ?: Long.MAX_VALUE) < plannedEndAtMillis))

            val tags = buildList {
                add("本地新识别")
                if (conflicts) add("早于起床时间")
            }

            items.add(
                PreSleepCheckItem(
                    itemId = "msg:${latestSnippet.messageId}",
                    sourceType = PreSleepItemSource.MESSAGE,
                    eventId = null,
                    followUpId = null,
                    conversationId = convId,
                    title = "${conv.displayName} · ${latestSnippet.senderLabel}",
                    risk = effectiveRisk.name,
                    sourceLabel = "${conv.app} · ${conv.displayName}",
                    evidenceSummary = SensitiveTextRedactor.redact(latestSnippet.content).take(80),
                    rawEvidence = decryptedLines,
                    deadlineAtIso = parsedDeadline?.toString(),
                    deadlineAtMillis = parsedDeadline?.toInstant()?.toEpochMilli(),
                    estimatedMaxMinutes = if (parsedDeadline != null) 20 else null,
                    suggestedLatestWakeAtMillis = suggestedWake,
                    conflictsWithRest = conflicts,
                    statusTags = tags,
                    reason = calc.explanation,
                    uncertainty = listOf("仅由本地规则快速检查（未上传云端 AI）")
                )
            )
        }

        val sortedItems = items.sortedWith(
            compareByDescending<PreSleepCheckItem> { it.conflictsWithRest && !it.isCancelledOrResolved }
                .thenBy { it.isCancelledOrResolved }
                .thenBy { it.deadlineAtMillis ?: Long.MAX_VALUE }
        )

        PreSleepCheckReport(
            window = window,
            windowStartMillis = windowStart,
            captureOnlyDuringRestActive = settings.captureOnlyDuringRest,
            captureAvailabilityNote = captureNote,
            items = sortedItems,
            checkedAtMillis = nowMillis
        )
    }

    suspend fun markItemHandled(item: PreSleepCheckItem) = withContext(Dispatchers.IO) {
        val now = clock.millis()
        item.followUpId?.let { followUpDao.updateStatus(it, "COMPLETED", now) }
        val existingEvId = item.eventId
        if (existingEvId != null) {
            val ev = eventDao.getEventById(existingEvId)
            if (ev != null) {
                eventDao.upsertEvent(ev.copy(status = "RESOLVED", updatedAtMillis = now))
            }
        } else if (item.rawEvidence.isNotEmpty()) {
            val lastMsgId = item.rawEvidence.last().messageId
            val msgSessionId = notificationDao.getMessageById(lastMsgId)?.sessionId
            val handledEventId = "presleep-handled:$lastMsgId"
            eventDao.upsertEvent(
                EventEntity(
                    id = handledEventId,
                    sessionId = msgSessionId,
                    conversationId = item.conversationId,
                    title = item.title,
                    status = "RESOLVED",
                    risk = item.risk,
                    urgency = "CAN_WAIT",
                    completionDeadlineAtIso = item.deadlineAtIso,
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = item.estimatedMaxMinutes,
                    revision = 1,
                    requiresUser = "YES",
                    reason = "睡前检查已标记处理",
                    updatedAtMillis = now
                )
            )
            item.rawEvidence.forEach { evLine ->
                eventDao.insertEvidence(
                    EventEvidenceEntity(
                        eventId = handledEventId,
                        messageId = evLine.messageId,
                        relationType = "RESOLUTION"
                    )
                )
            }
        }
    }

    suspend fun promoteToFollowUp(item: PreSleepCheckItem): PersistentFollowUpEntity = withContext(Dispatchers.IO) {
        val now = clock.millis()
        val resolvedSessionId = item.eventId?.let { eventDao.getEventById(it)?.sessionId }
            ?: item.rawEvidence.lastOrNull()?.let { notificationDao.getMessageById(it.messageId)?.sessionId }
        val existing = item.followUpId?.let { followUpDao.getById(it) }
            ?: item.eventId?.let { followUpDao.getBySourceEventId(it) }
            ?: followUpDao.getActive().firstOrNull { fu ->
                fu.conversationId == item.conversationId &&
                    fu.title == item.title &&
                    fu.summary == item.evidenceSummary
            }
        val entity = existing?.copy(
            sourceSessionId = existing.sourceSessionId ?: resolvedSessionId,
            title = item.title,
            summary = item.evidenceSummary,
            risk = item.risk,
            deadlineAtIso = item.deadlineAtIso ?: existing.deadlineAtIso,
            deadlineAtMillis = item.deadlineAtMillis ?: existing.deadlineAtMillis,
            status = "ACTIVE",
            updatedAtMillis = now
        ) ?: PersistentFollowUpEntity(
            id = UUID.randomUUID().toString(),
            sourceEventId = item.eventId,
            sourceSessionId = resolvedSessionId,
            conversationId = item.conversationId,
            conversationLabel = item.sourceLabel,
            title = item.title,
            summary = item.evidenceSummary,
            risk = item.risk,
            deadlineAtIso = item.deadlineAtIso,
            deadlineAtMillis = item.deadlineAtMillis,
            estimatedMaxMinutes = item.estimatedMaxMinutes,
            status = "ACTIVE",
            lastEvaluatedSessionId = null,
            lastEvaluationNote = item.reason,
            createdAtMillis = now,
            updatedAtMillis = now
        )
        followUpDao.upsert(entity)
        entity
    }

    suspend fun promoteEventToFollowUp(
        event: EventEntity,
        conversationLabel: String
    ): PersistentFollowUpEntity = withContext(Dispatchers.IO) {
        val now = clock.millis()
        val existing = followUpDao.getBySourceEventId(event.id)
        val dlIso = event.completionDeadlineAtIso ?: event.interventionDeadlineAtIso
        val dlMillis = dlIso?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
        val entity = existing?.copy(
            title = event.title,
            summary = event.reason,
            risk = event.risk,
            deadlineAtIso = dlIso ?: existing.deadlineAtIso,
            deadlineAtMillis = dlMillis ?: existing.deadlineAtMillis,
            status = "ACTIVE",
            updatedAtMillis = now
        ) ?: PersistentFollowUpEntity(
            id = UUID.randomUUID().toString(),
            sourceEventId = event.id,
            sourceSessionId = event.sessionId,
            conversationId = event.conversationId,
            conversationLabel = conversationLabel,
            title = event.title,
            summary = event.reason,
            risk = event.risk,
            deadlineAtIso = dlIso,
            deadlineAtMillis = dlMillis,
            estimatedMaxMinutes = event.estimatedMaxMinutes,
            status = "ACTIVE",
            lastEvaluatedSessionId = event.sessionId,
            lastEvaluationNote = event.reason,
            createdAtMillis = now,
            updatedAtMillis = now
        )
        followUpDao.upsert(entity)
        entity
    }

    suspend fun createManualFollowUp(
        title: String,
        summary: String,
        deadlineAtIso: String?,
        risk: String = "MEDIUM"
    ): PersistentFollowUpEntity = withContext(Dispatchers.IO) {
        val now = clock.millis()
        val dlMillis = deadlineAtIso?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
        val entity = PersistentFollowUpEntity(
            id = UUID.randomUUID().toString(),
            sourceEventId = null,
            sourceSessionId = null,
            conversationId = "manual-followup",
            conversationLabel = "手动持续关注",
            title = title.trim().ifBlank { "跨天待办事项" },
            summary = summary.trim().ifBlank { title.trim() },
            risk = risk,
            deadlineAtIso = deadlineAtIso,
            deadlineAtMillis = dlMillis,
            estimatedMaxMinutes = 30,
            status = "ACTIVE",
            lastEvaluatedSessionId = null,
            lastEvaluationNote = null,
            createdAtMillis = now,
            updatedAtMillis = now
        )
        followUpDao.upsert(entity)
        entity
    }

    suspend fun loadFollowUpEvidence(followUp: PersistentFollowUpEntity): List<PreSleepEvidenceLine> =
        withContext(Dispatchers.IO) {
            val evId = followUp.sourceEventId ?: return@withContext emptyList()
            decryptEvidence(eventDao.getEvidenceMessagesForEvent(evId))
        }

    /**
     * Applies user-confirmed items AFTER a rest session has started.
     * Re-validates deadlines and item statuses against current time and deduplicates
     * by deterministic eventId so joining the same follow-up multiple times never creates duplicate alarms.
     */
    suspend fun applyConfirmedItemsToSession(
        session: RestSessionEntity,
        confirmedItems: List<PreSleepCheckItem>,
        wakeConfig: WakeCalculationConfig,
        restSessionManager: RestSessionManager
    ) {
        if (confirmedItems.isEmpty()) return
        val nowMillis = clock.millis()
        val zone = clock.zone
        val reliableWake = session.plannedEndAtMillis?.let { Instant.ofEpochMilli(it) }

        for (item in confirmedItems) {
            // Re-validate live state before scheduling anything
            val liveFollowUp = item.followUpId?.let { followUpDao.getById(it) }
            if (item.followUpId != null && (liveFollowUp == null || liveFollowUp.status != "ACTIVE")) {
                continue
            }
            val liveSourceEvent = item.eventId?.let { eventDao.getEventById(it) }
            if (item.eventId != null && liveSourceEvent != null && liveSourceEvent.status in setOf("CANCELLED", "RESOLVED")) {
                continue
            }

            val deadlineIso = liveFollowUp?.deadlineAtIso ?: item.deadlineAtIso
            val deadlineDt = deadlineIso?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
            if (deadlineDt != null && deadlineDt.toInstant().toEpochMilli() < nowMillis - EXPIRED_GRACE_MILLIS) {
                liveFollowUp?.let { followUpDao.updateStatus(it.id, "EXPIRED", nowMillis) }
                continue
            }

            val riskEnum = runCatching { EventRisk.valueOf(liveFollowUp?.risk ?: item.risk) }.getOrDefault(EventRisk.MEDIUM)
            val calc = wakeCalculator.calculate(
                WakeCalculationInput(
                    requiresUser = TriState.YES,
                    risk = riskEnum,
                    urgency = if (deadlineDt != null) EventUrgency.TIME_BOUND else EventUrgency.CAN_WAIT,
                    completionDeadlineAt = deadlineDt,
                    interventionDeadlineAt = null,
                    estimatedDurationMaxMinutes = liveFollowUp?.estimatedMaxMinutes ?: item.estimatedMaxMinutes,
                    reliableNormalWakeAt = reliableWake,
                    config = wakeConfig
                )
            )

            liveFollowUp?.let { fu ->
                followUpDao.upsert(
                    fu.copy(
                        lastEvaluatedSessionId = session.id,
                        lastEvaluationNote = calc.explanation,
                        updatedAtMillis = nowMillis
                    )
                )
            }

            // Deterministic eventId guarantees re-adding the same follow-up never creates duplicate alarms
            val sessionEventId = when {
                liveFollowUp != null -> "session:${session.id}:fu:${liveFollowUp.id}"
                item.eventId != null -> "session:${session.id}:ev:${item.eventId}"
                else -> "session:${session.id}:${item.itemId}"
            }
            val existingSessionEvent = eventDao.getEventById(sessionEventId)
            val deadlineIsoStr = deadlineDt?.toString()
            val unchangedExisting = existingSessionEvent != null &&
                existingSessionEvent.status == "OPEN" &&
                existingSessionEvent.completionDeadlineAtIso == deadlineIsoStr &&
                existingSessionEvent.risk == riskEnum.name
            val nextRevision = if (unchangedExisting) {
                existingSessionEvent!!.revision
            } else {
                (existingSessionEvent?.revision ?: 0) + 1
            }
            val safeTitle = SensitiveTextRedactor.redact(liveFollowUp?.title ?: item.title)

            if (!unchangedExisting) {
                eventDao.upsertEvent(
                    EventEntity(
                        id = sessionEventId,
                        sessionId = session.id,
                        conversationId = item.conversationId,
                        title = safeTitle,
                        status = "OPEN",
                        risk = riskEnum.name,
                        urgency = if (deadlineDt != null) EventUrgency.TIME_BOUND.name else EventUrgency.CAN_WAIT.name,
                        completionDeadlineAtIso = deadlineIsoStr,
                        interventionDeadlineAtIso = null,
                        estimatedMaxMinutes = liveFollowUp?.estimatedMaxMinutes ?: item.estimatedMaxMinutes,
                        revision = nextRevision,
                        requiresUser = "YES",
                        reason = SensitiveTextRedactor.redact("睡前检查加入值守：${calc.explanation}"),
                        updatedAtMillis = nowMillis
                    )
                )
            }
            item.rawEvidence.forEach { line ->
                eventDao.insertEvidence(
                    EventEvidenceEntity(
                        eventId = sessionEventId,
                        messageId = line.messageId,
                        relationType = "PRIMARY"
                    )
                )
            }

            restSessionManager.handleWakeAction(
                sessionId = session.id,
                guardMode = session.guardMode,
                eventId = sessionEventId,
                revision = nextRevision,
                action = calc.action,
                targetWakeAtMillis = calc.targetWakeAt?.toEpochMilli(),
                latestSafeWakeAtMillis = calc.latestSafeWakeAt?.toEpochMilli(),
                title = safeTitle,
                reason = calc.explanation
            )
        }
    }

    private suspend fun computeWindowStart(
        window: PreSleepCheckWindow,
        nowMillis: Long,
        zone: ZoneId
    ): Long {
        return when (window) {
            PreSleepCheckWindow.LAST_1_HOUR -> nowMillis - 3_600_000L
            PreSleepCheckWindow.LAST_3_HOURS -> nowMillis - 3 * 3_600_000L
            PreSleepCheckWindow.TODAY -> {
                val todayStart = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate().atStartOfDay(zone)
                todayStart.toInstant().toEpochMilli()
            }
            PreSleepCheckWindow.SINCE_LAST_REST -> {
                restSessionDao.getLastEndedSession()?.actualEndAtMillis ?: (nowMillis - 12 * 3_600_000L)
            }
        }
    }

    private fun decryptEvidence(msgs: List<MessageEntity>): List<PreSleepEvidenceLine> {
        return msgs.map { m ->
            PreSleepEvidenceLine(
                messageId = m.id,
                senderLabel = m.senderLabel,
                content = cipher.decrypt(m.contentEncrypted) ?: "(密钥不可用)",
                receivedAtMillis = m.receivedAtMillis
            )
        }
    }

    companion object {
        private const val EXPIRED_GRACE_MILLIS = 15 * 60_000L
        private val ACTIONABLE_LOCAL_CUES = listOf(
            "截止", "提交", "交表", "交作业", "集合", "签字", "确认", "报告", "开会", "面试", "补测", "点名", "提前", "改期", "取消"
        )
    }
}
