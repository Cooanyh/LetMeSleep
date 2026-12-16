package com.letmesleep.app.domain.analysis

import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.domain.scheduling.WakeCalculationInput
import com.letmesleep.app.domain.scheduling.WakeTimeCalculator
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

data class ReplaySimulationParams(
    val strategy: PolicyStrategy = PolicyStrategy.SMART,
    val sensitivityPreset: String = "BALANCED", // BALANCED | CATCH_UP | ON_CALL
    val preparationMinutes: Int = 15,
    val safetyBufferMinutes: Int = 15,
    val attentionWindowMinutes: Int = 60,
    val overridePlannedEndMillis: Long? = null,
    val allowCloudReanalysis: Boolean = false, // Default false: purely local replay
    val blockedConversationIds: Set<String> = emptySet()
)

data class HistoricalReplayItem(
    val eventId: String,
    val title: String,
    val historicalAction: String,
    val simulatedAction: WakeAction,
    val historicalTargetWakeAtMillis: Long?,
    val simulatedTargetWakeAtMillis: Long?,
    val latestSafeWakeAtMillis: Long?,
    val wakeDiffMinutes: Long?,
    val theoreticalSleepGainMinutes: Long,
    val whyChanged: String,
    val escalationEvidence: List<String>
)

data class HistoricalReplayReport(
    val sessionId: String,
    val sufficientData: Boolean,
    val insufficientReason: String? = null,
    val usedCloudReanalysis: Boolean = false,
    val items: List<HistoricalReplayItem> = emptyList(),
    val totalTheoreticalSleepGainMinutes: Long = 0L
)

/**
 * Isolated historical session replay simulator.
 * - Uses injected FakeClock (Clock.fixed) per event timestamp.
 * - Never touches WakeScheduler, AlarmRingingService, DndController, or Room writes.
 * - Defaults to stored historical decisions + local recalculation; cloud reanalysis requires explicit opt-in.
 */
object HistoricalSessionReplayer {

    suspend fun replay(
        session: RestSessionEntity,
        events: List<EventEntity>,
        decisions: List<DecisionLogEntity>,
        evidenceByEventId: Map<String, List<ContextMessageSnippet>> = emptyMap(),
        params: ReplaySimulationParams,
        aiProvider: AiProvider? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): HistoricalReplayReport {
        if (events.isEmpty() && decisions.isEmpty()) {
            return HistoricalReplayReport(
                sessionId = session.id,
                sufficientData = false,
                insufficientReason = "该休息会话无历史事件或决策日志，数据不足，无法进行回放模拟。"
            )
        }

        val eventMap = events.associateBy { it.id }
        val latestDecisionByEvent = decisions
            .filter { it.validationStatus != "STALE_DISCARDED" }
            .groupBy { it.eventId }
            .mapValues { (_, list) -> list.maxByOrNull { it.createdAtMillis }!! }

        val targetEventIds = (eventMap.keys + latestDecisionByEvent.keys).distinct()
        if (targetEventIds.isEmpty()) {
            return HistoricalReplayReport(
                sessionId = session.id,
                sufficientData = false,
                insufficientReason = "该会话仅有过期丢弃记录，无有效事件可回放。"
            )
        }

        val effectivePlannedEnd = params.overridePlannedEndMillis ?: session.plannedEndAtMillis
        val reliableNormalWake = effectivePlannedEnd?.let { Instant.ofEpochMilli(it) }
        val wakeConfig = WakeCalculationConfig(
            preparationMinutes = params.preparationMinutes,
            safetyBufferMinutes = params.safetyBufferMinutes,
            attentionWindowMinutes = params.attentionWindowMinutes
        )
        val restMode = runCatching { RestMode.valueOf(session.mode) }.getOrDefault(RestMode.NIGHT)
        val items = mutableListOf<HistoricalReplayItem>()
        var cloudReanalyzedCount = 0

        for (evId in targetEventIds) {
            val ev = eventMap[evId]
            val dec = latestDecisionByEvent[evId]
            val evalTimeMillis = dec?.createdAtMillis ?: ev?.updatedAtMillis ?: session.startAtMillis
            val fakeClock = Clock.fixed(Instant.ofEpochMilli(evalTimeMillis), zoneId)
            val calc = WakeTimeCalculator(fakeClock)

            val evidenceSnippets = evidenceByEventId[evId].orEmpty()
            var baseReqUser = runCatching { TriState.valueOf(ev?.requiresUser ?: "UNKNOWN") }.getOrDefault(TriState.UNKNOWN)
            var baseRisk = runCatching { EventRisk.valueOf(ev?.risk ?: "MEDIUM") }.getOrDefault(EventRisk.MEDIUM)
            var baseUrgency = runCatching { EventUrgency.valueOf(ev?.urgency ?: "UNKNOWN") }.getOrDefault(EventUrgency.UNKNOWN)
            var completionDt = ev?.completionDeadlineAtIso?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
            var interventionDt = ev?.interventionDeadlineAtIso?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
            var estMax = ev?.estimatedMaxMinutes
            var baseReason = ev?.reason ?: dec?.reason.orEmpty()

            val provider = aiProvider
            val allowCloudForEvent = params.allowCloudReanalysis &&
                provider != null &&
                evidenceSnippets.isNotEmpty() &&
                ev?.conversationId !in params.blockedConversationIds
            // Optional cloud reanalysis ONLY when explicitly consented & enabled by user and conversation is not blocked
            if (provider != null && allowCloudForEvent) {
                cloudReanalyzedCount++
                val req = EventAnalysisRequest(
                    requestId = "replay-${session.id}-$evId",
                    sessionId = "replay-${session.id}",
                    eventId = evId,
                    eventRevision = ev?.revision ?: 1,
                    currentTimeIso = OffsetDateTime.ofInstant(fakeClock.instant(), zoneId).toString(),
                    zoneId = zoneId.id,
                    restMode = restMode,
                    plannedEndTimeIso = effectivePlannedEnd?.let {
                        OffsetDateTime.ofInstant(Instant.ofEpochMilli(it), zoneId).toString()
                    },
                    appliedStrategy = params.strategy,
                    conversationLabel = ev?.title ?: "历史会话",
                    messages = evidenceSnippets,
                    allowCloudAi = allowCloudForEvent,
                    sensitivityPreset = params.sensitivityPreset
                )
                val res = provider.analyze(req)
                if (res is AiCallResult.Success) {
                    val checked = DecisionValidator().validate(req, res.response)
                    if (checked is DecisionValidationResult.Valid) {
                        baseReqUser = checked.response.requiresUser
                        baseRisk = checked.response.risk
                        baseUrgency = checked.response.urgency
                        completionDt = checked.completionDeadline
                        interventionDt = checked.interventionDeadline
                        estMax = checked.response.estimatedDurationMinutes?.max
                        baseReason = checked.response.reason
                    }
                }
            }

            // Apply strategy and sensitivity preset locally
            val simDecision = applyLocalPolicyAndSensitivity(
                strategy = params.strategy,
                sensitivity = params.sensitivityPreset,
                reqUser = baseReqUser,
                risk = baseRisk,
                urgency = baseUrgency,
                snippets = evidenceSnippets
            )

            val simWake = if (ev?.status in setOf("CANCELLED", "RESOLVED")) {
                WakeTimeCalculator(fakeClock).let {
                    com.letmesleep.app.domain.scheduling.WakeCalculationResult(
                        action = WakeAction.IGNORE_TO_SUMMARY,
                        targetWakeAt = null,
                        latestSafeWakeAt = null,
                        withinAttentionWindow = false,
                        highlightInBriefing = false,
                        explanation = "原事件已取消或已解决，无需唤醒"
                    )
                }
            } else if (params.strategy == PolicyStrategy.NEVER_WAKE) {
                com.letmesleep.app.domain.scheduling.WakeCalculationResult(
                    action = WakeAction.IGNORE_TO_SUMMARY,
                    targetWakeAt = null,
                    latestSafeWakeAt = null,
                    withinAttentionWindow = false,
                    highlightInBriefing = false,
                    explanation = "策略模拟为 NEVER_WAKE，仅入摘要"
                )
            } else {
                calc.calculate(
                    WakeCalculationInput(
                        requiresUser = simDecision.reqUser,
                        risk = simDecision.risk,
                        urgency = simDecision.urgency,
                        completionDeadlineAt = completionDt,
                        interventionDeadlineAt = interventionDt,
                        estimatedDurationMaxMinutes = estMax,
                        reliableNormalWakeAt = reliableNormalWake,
                        config = wakeConfig
                    )
                )
            }

            val histActionRaw = dec?.action ?: "NONE"
            val histActionCore = histActionRaw.removePrefix("SHADOW_")
            val histTarget = dec?.targetWakeAtMillis
            val simTarget = when (simWake.action) {
                WakeAction.WAKE_IMMEDIATE, WakeAction.SCHEDULE_WAKE -> simWake.targetWakeAt?.toEpochMilli()
                WakeAction.DEFER_TO_SESSION_END -> effectivePlannedEnd
                WakeAction.IGNORE_TO_SUMMARY -> effectivePlannedEnd
            }

            val diffMinutes = if (histTarget != null && simTarget != null) {
                (simTarget - histTarget) / 60_000L
            } else null

            // Theoretical sleep extension without exceeding latestSafeWakeAt
            val safeUpperBound = simWake.latestSafeWakeAt?.toEpochMilli() ?: effectivePlannedEnd
            val histDidWakeEarly = histActionCore in setOf("WAKE_IMMEDIATE", "SCHEDULE_WAKE") && histTarget != null
            val simAllowsLater = simTarget != null && histTarget != null && simTarget > histTarget
            val cappedSimTarget = if (safeUpperBound != null && simTarget != null) minOf(simTarget, safeUpperBound) else simTarget
            val gainMinutes = if (histDidWakeEarly && simAllowsLater && cappedSimTarget != null && cappedSimTarget > histTarget!!) {
                (cappedSimTarget - histTarget) / 60_000L
            } else {
                0L
            }

            val changeNotes = buildList {
                if (histActionCore != simWake.action.name) {
                    add("决策动作从 $histActionCore 变为 ${simWake.action.name}")
                } else if (diffMinutes != null && diffMinutes != 0L) {
                    add("唤醒时间偏移 ${if (diffMinutes > 0) "+$diffMinutes" else "$diffMinutes"} 分钟")
                } else {
                    add("决策结果与历史一致")
                }
                if (simDecision.note.isNotBlank()) add(simDecision.note)
                if (baseReason.isNotBlank()) add(simWake.explanation)
            }

            val escalationEvidence = buildList {
                if (simDecision.risk in setOf(EventRisk.HIGH, EventRisk.CRITICAL)) {
                    add("风险等级=${simDecision.risk.name}, 紧迫度=${simDecision.urgency.name}")
                }
                if (simDecision.burstEscalated) {
                    add("连续催促检测触发升级")
                }
                evidenceSnippets.takeLast(2).forEach { snippet ->
                    add("${snippet.senderLabel}: ${snippet.content.take(40)}")
                }
            }

            items.add(
                HistoricalReplayItem(
                    eventId = evId,
                    title = ev?.title ?: "历史事件 ${evId.take(6)}",
                    historicalAction = histActionRaw,
                    simulatedAction = simWake.action,
                    historicalTargetWakeAtMillis = histTarget,
                    simulatedTargetWakeAtMillis = when (simWake.action) {
                        WakeAction.WAKE_IMMEDIATE, WakeAction.SCHEDULE_WAKE -> simWake.targetWakeAt?.toEpochMilli()
                        else -> null
                    },
                    latestSafeWakeAtMillis = simWake.latestSafeWakeAt?.toEpochMilli(),
                    wakeDiffMinutes = diffMinutes,
                    theoreticalSleepGainMinutes = gainMinutes,
                    whyChanged = changeNotes.joinToString("；"),
                    escalationEvidence = escalationEvidence
                )
            )
        }

        return HistoricalReplayReport(
            sessionId = session.id,
            sufficientData = true,
            usedCloudReanalysis = cloudReanalyzedCount > 0,
            items = items,
            totalTheoreticalSleepGainMinutes = items.sumOf { it.theoreticalSleepGainMinutes }
        )
    }

    private data class SimAdjusted(
        val reqUser: TriState,
        val risk: EventRisk,
        val urgency: EventUrgency,
        val burstEscalated: Boolean,
        val note: String
    )

    private fun applyLocalPolicyAndSensitivity(
        strategy: PolicyStrategy,
        sensitivity: String,
        reqUser: TriState,
        risk: EventRisk,
        urgency: EventUrgency,
        snippets: List<ContextMessageSnippet>
    ): SimAdjusted {
        var rUser = reqUser
        var rRisk = risk
        var rUrgency = urgency
        val notes = mutableListOf<String>()

        when (strategy) {
            PolicyStrategy.ALWAYS_WAKE -> {
                rUser = TriState.YES
                rRisk = EventRisk.HIGH
                rUrgency = EventUrgency.IMMEDIATE
                notes.add("命中 ALWAYS_WAKE")
            }
            PolicyStrategy.NEVER_WAKE -> {
                rUser = TriState.NO
                rRisk = EventRisk.LOW
                rUrgency = EventUrgency.CAN_WAIT
                notes.add("命中 NEVER_WAKE")
            }
            PolicyStrategy.LOW_ATTENTION -> {
                if (rRisk !in setOf(EventRisk.CRITICAL, EventRisk.HIGH)) {
                    rUser = TriState.NO
                    notes.add("LOW_ATTENTION 抑制中低风险")
                }
            }
            PolicyStrategy.HIGH_ATTENTION -> {
                if (rUser == TriState.UNKNOWN && rRisk != EventRisk.LOW) {
                    rUser = TriState.YES
                    notes.add("HIGH_ATTENTION 保守介入")
                }
            }
            PolicyStrategy.SMART -> Unit
        }

        when (sensitivity) {
            "CATCH_UP" -> {
                if (rRisk in setOf(EventRisk.LOW, EventRisk.MEDIUM) && rUrgency != EventUrgency.IMMEDIATE) {
                    rUser = TriState.NO
                    notes.add("补觉模式降噪")
                }
            }
            "ON_CALL" -> {
                if (rUser == TriState.UNKNOWN && rRisk != EventRisk.LOW) {
                    rUser = TriState.YES
                    notes.add("待命模式保守介入")
                }
            }
        }

        val burst = if (snippets.size >= 2) BurstUrgencyDetector.detect(snippets, isPrivateChat = false) else BurstEscalationResult(false)
        if (burst.escalated && rRisk != EventRisk.CRITICAL) {
            rUser = TriState.YES
            rRisk = EventRisk.HIGH
            rUrgency = EventUrgency.IMMEDIATE
            notes.add(burst.reason.orEmpty())
        }

        return SimAdjusted(rUser, rRisk, rUrgency, burst.escalated, notes.joinToString("；"))
    }
}
