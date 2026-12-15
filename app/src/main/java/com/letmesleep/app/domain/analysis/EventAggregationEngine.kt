package com.letmesleep.app.domain.analysis

import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.domain.scheduling.WakeCalculationInput
import com.letmesleep.app.domain.scheduling.WakeCalculationResult
import com.letmesleep.app.domain.scheduling.WakeTimeCalculator
import java.time.Instant
import java.time.OffsetDateTime

data class EventDecisionOutcome(
    val eventId: String,
    val revision: Int,
    val accepted: Boolean,
    val validationStatus: String,
    val modelUsed: String,
    val decision: AiDecisionResponse,
    val wakeResult: WakeCalculationResult?
)

class EventAggregationEngine(
    private val aiProvider: AiProvider,
    private val validator: DecisionValidator = DecisionValidator(),
    private val fallbackAnalyzer: LocalFallbackAnalyzer = LocalFallbackAnalyzer(),
    private val wakeTimeCalculator: WakeTimeCalculator = WakeTimeCalculator()
) {
    suspend fun evaluate(
        request: EventAnalysisRequest,
        currentRevisionProvider: () -> Int,
        priorRisk: EventRisk?,
        reliableNormalWakeAt: Instant?,
        wakeConfig: WakeCalculationConfig
    ): EventDecisionOutcome {
        // Hard policies bypass AI for immediate wake or hard silence
        if (request.appliedStrategy == PolicyStrategy.ALWAYS_WAKE) {
            val forced = fallbackAnalyzer.analyze(request, "命中 ALWAYS_WAKE 硬规则")
            val wake = wakeTimeCalculator.calculate(
                WakeCalculationInput(
                    requiresUser = TriState.YES,
                    risk = EventRisk.HIGH,
                    urgency = EventUrgency.IMMEDIATE,
                    completionDeadlineAt = null,
                    interventionDeadlineAt = null,
                    estimatedDurationMaxMinutes = null,
                    reliableNormalWakeAt = reliableNormalWakeAt,
                    config = wakeConfig
                )
            )
            return EventDecisionOutcome(
                eventId = request.eventId,
                revision = request.eventRevision,
                accepted = true,
                validationStatus = "VALID",
                modelUsed = "local-policy",
                decision = forced,
                wakeResult = wake
            )
        }

        if (request.appliedStrategy == PolicyStrategy.NEVER_WAKE) {
            val silenced = AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = request.requestId,
                sessionId = request.sessionId,
                eventId = request.eventId,
                eventRevision = request.eventRevision,
                requiresUser = TriState.NO,
                risk = EventRisk.LOW,
                urgency = EventUrgency.CAN_WAIT,
                eventStatus = EventStatus.OPEN,
                preparationRequired = TriState.NO,
                confidence = 1.0,
                evidenceIds = request.messages.lastOrNull()?.let { listOf(it.messageId) } ?: emptyList(),
                deadlineEvidenceIds = emptyList(),
                resolutionEvidenceIds = emptyList(),
                reason = "命中 NEVER_WAKE 硬静默规则，仅记入摘要",
                uncertainty = emptyList()
            )
            return EventDecisionOutcome(
                eventId = request.eventId,
                revision = request.eventRevision,
                accepted = true,
                validationStatus = "VALID",
                modelUsed = "local-policy",
                decision = silenced,
                wakeResult = WakeCalculationResult(
                    action = WakeAction.IGNORE_TO_SUMMARY,
                    targetWakeAt = null,
                    latestSafeWakeAt = null,
                    withinAttentionWindow = false,
                    highlightInBriefing = false,
                    explanation = "命中 NEVER_WAKE，仅加入摘要"
                )
            )
        }

        val (finalDecision, validationStatus, modelUsed, completionDt, interventionDt) = if (!request.allowCloudAi) {
            Quint(
                fallbackAnalyzer.analyze(request, "该会话已设为禁止发送云端 AI，仅本地兜底分析"),
                "LOCAL_ONLY",
                "local-privacy",
                null,
                null
            )
        } else {
            val aiResult = aiProvider.analyze(request)

            // Discard stale AI result if newer message already bumped eventRevision
            if (currentRevisionProvider() != request.eventRevision) {
                val staleFallback = fallbackAnalyzer.analyze(request, "响应返回时事件版本已过期")
                return EventDecisionOutcome(
                    eventId = request.eventId,
                    revision = request.eventRevision,
                    accepted = false,
                    validationStatus = "STALE_DISCARDED",
                    modelUsed = (aiResult as? AiCallResult.Success)?.modelUsed ?: "none",
                    decision = staleFallback,
                    wakeResult = null
                )
            }

            when (aiResult) {
                is AiCallResult.Success -> {
                    when (val checked = validator.validate(request, aiResult.response, priorRisk)) {
                        is DecisionValidationResult.Valid ->
                            Quint(checked.response, "VALID", aiResult.modelUsed, checked.completionDeadline, checked.interventionDeadline)
                        is DecisionValidationResult.Invalid ->
                            Quint(
                                fallbackAnalyzer.analyze(request, checked.errors.joinToString("; ")),
                                checked.status,
                                "${aiResult.modelUsed}->fallback",
                                null,
                                null
                            )
                    }
                }
                is AiCallResult.Failure -> {
                    Quint(
                        fallbackAnalyzer.analyze(request, aiResult.reason),
                        "FALLBACK",
                        "local-fallback",
                        null,
                        null
                    )
                }
            }
        }

        val adjustedDecision = when (request.appliedStrategy) {
            PolicyStrategy.LOW_ATTENTION -> {
                if (finalDecision.risk !in setOf(EventRisk.CRITICAL, EventRisk.HIGH)) {
                    finalDecision.copy(
                        requiresUser = TriState.NO,
                        reason = "${finalDecision.reason}（命中 LOW_ATTENTION，低/中风险仅入摘要）"
                    )
                } else {
                    finalDecision
                }
            }
            PolicyStrategy.HIGH_ATTENTION -> {
                if (finalDecision.requiresUser == TriState.UNKNOWN && finalDecision.risk != EventRisk.LOW) {
                    finalDecision.copy(
                        requiresUser = TriState.YES,
                        reason = "${finalDecision.reason}（命中 HIGH_ATTENTION，不确定事项保守介入）"
                    )
                } else {
                    finalDecision
                }
            }
            else -> finalDecision
        }.let { decision ->
            when (request.sensitivityPreset) {
                "CATCH_UP" -> {
                    if (decision.risk in setOf(EventRisk.LOW, EventRisk.MEDIUM) && decision.urgency != EventUrgency.IMMEDIATE) {
                        decision.copy(
                            requiresUser = TriState.NO,
                            reason = "${decision.reason}（补觉模式降噪）"
                        )
                    } else {
                        decision
                    }
                }
                "ON_CALL" -> {
                    if (decision.requiresUser == TriState.UNKNOWN && decision.risk != EventRisk.LOW) {
                        decision.copy(
                            requiresUser = TriState.YES,
                            reason = "${decision.reason}（待命模式保守介入）"
                        )
                    } else {
                        decision
                    }
                }
                else -> decision
            }
        }.let { decision ->
            if (decision.eventStatus in setOf(EventStatus.CANCELLED, EventStatus.RESOLVED)) {
                decision
            } else {
                val burst = BurstUrgencyDetector.detect(request.messages, request.isPrivateChat)
                if (burst.escalated && (decision.risk != EventRisk.CRITICAL && !(decision.risk == EventRisk.HIGH && decision.urgency == EventUrgency.IMMEDIATE))) {
                    decision.copy(
                        requiresUser = TriState.YES,
                        risk = EventRisk.HIGH,
                        urgency = EventUrgency.IMMEDIATE,
                        reason = "${decision.reason}（${burst.reason}）"
                    )
                } else {
                    decision
                }
            }
        }

        if (adjustedDecision.eventStatus == EventStatus.CANCELLED || adjustedDecision.eventStatus == EventStatus.RESOLVED) {
            return EventDecisionOutcome(
                eventId = request.eventId,
                revision = request.eventRevision,
                accepted = true,
                validationStatus = validationStatus,
                modelUsed = modelUsed,
                decision = adjustedDecision,
                wakeResult = WakeCalculationResult(
                    action = WakeAction.IGNORE_TO_SUMMARY,
                    targetWakeAt = null,
                    latestSafeWakeAt = null,
                    withinAttentionWindow = false,
                    highlightInBriefing = false,
                    explanation = "事件已取消或解决，撤销相关唤醒计划"
                )
            )
        }

        val wake = wakeTimeCalculator.calculate(
            WakeCalculationInput(
                requiresUser = adjustedDecision.requiresUser,
                risk = adjustedDecision.risk,
                urgency = adjustedDecision.urgency,
                completionDeadlineAt = completionDt,
                interventionDeadlineAt = interventionDt,
                estimatedDurationMaxMinutes = adjustedDecision.estimatedDurationMinutes?.max,
                reliableNormalWakeAt = reliableNormalWakeAt,
                config = wakeConfig
            )
        )

        return EventDecisionOutcome(
            eventId = request.eventId,
            revision = request.eventRevision,
            accepted = true,
            validationStatus = validationStatus,
            modelUsed = modelUsed,
            decision = adjustedDecision,
            wakeResult = wake
        )
    }

    private data class Quint(
        val decision: AiDecisionResponse,
        val status: String,
        val model: String,
        val completion: OffsetDateTime?,
        val intervention: OffsetDateTime?
    )
}
