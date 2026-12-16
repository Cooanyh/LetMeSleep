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
    val wakeResult: WakeCalculationResult?,
    val tokenUsage: AiTokenUsage? = null,
    val aiRequestAttempted: Boolean = false,
    val aiSucceeded: Boolean = false,
    val aiTimeoutOrRateLimit: Boolean = false,
    val aiRetryCount: Int = 0,
    val aiLatencyMillis: Long? = null,
    val aiIsTimeout: Boolean = false,
    val aiIsRateLimited429: Boolean = false,
    val aiStructuredFailure: Boolean = false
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
        wakeConfig: WakeCalculationConfig,
        budgetExceeded: Boolean = false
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

        var tokenUsage: AiTokenUsage? = null
        var aiRequestAttempted = false
        var aiSucceeded = false
        var aiTimeoutOrRateLimit = false
        var aiRetryCount = 0
        var aiLatencyMillis: Long? = null
        var aiIsTimeout = false
        var aiIsRateLimited429 = false
        var aiStructuredFailure = false

        val (finalDecision, validationStatus, modelUsed, completionDt, interventionDt) = when {
            !request.allowCloudAi -> {
                Quint(
                    fallbackAnalyzer.analyze(request, "该会话已设为禁止发送云端 AI，仅本地兜底分析"),
                    "LOCAL_ONLY",
                    "local-privacy",
                    null,
                    null
                )
            }
            budgetExceeded -> {
                Quint(
                    fallbackAnalyzer.analyze(request, "已达本轮会话 AI 调用预算上限，切换本地降级"),
                    "BUDGET_EXCEEDED_FALLBACK",
                    "local-budget",
                    null,
                    null
                )
            }
            else -> {
                aiRequestAttempted = true
                val startedAt = System.nanoTime()
                val aiResult = aiProvider.analyze(request)
                aiLatencyMillis = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(0L)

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
                        wakeResult = null,
                        tokenUsage = (aiResult as? AiCallResult.Success)?.tokenUsage,
                        aiRequestAttempted = true,
                        aiSucceeded = aiResult is AiCallResult.Success,
                        aiTimeoutOrRateLimit = (aiResult as? AiCallResult.Failure)?.isTimeoutOrRateLimit == true,
                        aiRetryCount = when (aiResult) {
                            is AiCallResult.Success -> aiResult.retryCount
                            is AiCallResult.Failure -> aiResult.retryCount
                        },
                        aiLatencyMillis = aiLatencyMillis
                    )
                }

                when (aiResult) {
                    is AiCallResult.Success -> {
                        tokenUsage = aiResult.tokenUsage
                        aiRetryCount = aiResult.retryCount
                        aiSucceeded = true
                        when (val checked = validator.validate(request, aiResult.response, priorRisk)) {
                            is DecisionValidationResult.Valid ->
                                Quint(checked.response, "VALID", aiResult.modelUsed, checked.completionDeadline, checked.interventionDeadline)
                            is DecisionValidationResult.Invalid -> {
                                aiStructuredFailure = true
                                Quint(
                                    fallbackAnalyzer.analyze(request, checked.errors.joinToString("; ")),
                                    checked.status,
                                    "${aiResult.modelUsed}->fallback",
                                    null,
                                    null
                                )
                            }
                        }
                    }
                    is AiCallResult.Failure -> {
                        aiTimeoutOrRateLimit = aiResult.isTimeoutOrRateLimit
                        aiIsRateLimited429 = aiResult.reason.contains("429")
                        aiIsTimeout = aiResult.reason.contains("Timeout", ignoreCase = true) || aiResult.reason.contains("408")
                        aiStructuredFailure = aiResult.reason.contains("Serialization", ignoreCase = true) || aiResult.reason.contains("Json", ignoreCase = true)
                        aiRetryCount = aiResult.retryCount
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
        }

        // Ambiguous cancellation guard: never auto-cancel high-risk events on uncertain/untargeted messages
        val latestMsgText = request.messages.lastOrNull()?.content.orEmpty()
        val matchedActiveEvent = finalDecision.matchedEventId?.let { id ->
            request.activeEvents.firstOrNull { it.eventId == id }
        }
        val targetIsHighRisk = matchedActiveEvent?.risk in setOf("HIGH", "CRITICAL") ||
            priorRisk in setOf(EventRisk.HIGH, EventRisk.CRITICAL)
        val isAmbiguousCancel = finalDecision.eventStatus in setOf(EventStatus.CANCELLED, EventStatus.RESOLVED) && (
            (request.activeEvents.isNotEmpty() && finalDecision.matchedEventId == null) ||
                (targetIsHighRisk && (
                    finalDecision.confidence < 0.7 ||
                        finalDecision.uncertainty.isNotEmpty() ||
                        AMBIGUOUS_CANCEL_MARKERS.any { latestMsgText.contains(it, ignoreCase = true) }
                    ))
            )
        val guardedDecision = if (isAmbiguousCancel) {
            finalDecision.copy(
                eventStatus = EventStatus.UPDATED,
                requiresUser = if (targetIsHighRisk) TriState.YES else finalDecision.requiresUser,
                reason = "${finalDecision.reason}（检测到模糊取消或他人转述，保留原高风险计划等待本人确认）"
            )
        } else {
            finalDecision
        }.let { decision ->
            UrgencyConsistencyGuard.enforce(request, decision)
        }

        val adjustedDecision = when (request.appliedStrategy) {
            PolicyStrategy.LOW_ATTENTION -> {
                if (guardedDecision.risk !in setOf(EventRisk.CRITICAL, EventRisk.HIGH)) {
                    guardedDecision.copy(
                        requiresUser = TriState.NO,
                        reason = "${guardedDecision.reason}（命中 LOW_ATTENTION，低/中风险仅入摘要）"
                    )
                } else {
                    guardedDecision
                }
            }
            PolicyStrategy.HIGH_ATTENTION -> {
                if (guardedDecision.requiresUser == TriState.UNKNOWN && guardedDecision.risk != EventRisk.LOW) {
                    guardedDecision.copy(
                        requiresUser = TriState.YES,
                        reason = "${guardedDecision.reason}（命中 HIGH_ATTENTION，不确定事项保守介入）"
                    )
                } else {
                    guardedDecision
                }
            }
            else -> guardedDecision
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
                ),
                tokenUsage = tokenUsage,
                aiRequestAttempted = aiRequestAttempted,
                aiSucceeded = aiSucceeded,
                aiTimeoutOrRateLimit = aiTimeoutOrRateLimit,
                aiRetryCount = aiRetryCount,
                aiLatencyMillis = aiLatencyMillis,
                aiIsTimeout = aiIsTimeout,
                aiIsRateLimited429 = aiIsRateLimited429,
                aiStructuredFailure = aiStructuredFailure
            )
        }

        val requiresTravel = detectTravelRequirement(request, adjustedDecision)
        val wake = wakeTimeCalculator.calculate(
            WakeCalculationInput(
                requiresUser = adjustedDecision.requiresUser,
                risk = adjustedDecision.risk,
                urgency = adjustedDecision.urgency,
                completionDeadlineAt = completionDt,
                interventionDeadlineAt = interventionDt,
                estimatedDurationMaxMinutes = adjustedDecision.estimatedDurationMinutes?.max,
                reliableNormalWakeAt = reliableNormalWakeAt,
                config = wakeConfig,
                requiresTravel = requiresTravel
            )
        )

        return EventDecisionOutcome(
            eventId = request.eventId,
            revision = request.eventRevision,
            accepted = true,
            validationStatus = validationStatus,
            modelUsed = modelUsed,
            decision = adjustedDecision,
            wakeResult = wake,
            tokenUsage = tokenUsage,
            aiRequestAttempted = aiRequestAttempted,
            aiSucceeded = aiSucceeded,
            aiTimeoutOrRateLimit = aiTimeoutOrRateLimit,
            aiRetryCount = aiRetryCount,
            aiLatencyMillis = aiLatencyMillis,
            aiIsTimeout = aiIsTimeout,
            aiIsRateLimited429 = aiIsRateLimited429,
            aiStructuredFailure = aiStructuredFailure
        )
    }

    private fun detectTravelRequirement(
        request: EventAnalysisRequest,
        decision: AiDecisionResponse
    ): Boolean {
        val text = (request.messages.joinToString(" ") { it.content } + " " + decision.reason).lowercase()
        val onlineOnly = ONLINE_ONLY_MARKERS.any { text.contains(it) }
        if (onlineOnly && !TRAVEL_MARKERS.any { text.contains(it) }) return false
        return TRAVEL_MARKERS.any { text.contains(it) }
    }

    private data class Quint(
        val decision: AiDecisionResponse,
        val status: String,
        val model: String,
        val completion: OffsetDateTime?,
        val intervention: OffsetDateTime?
    )

    companion object {
        private val AMBIGUOUS_CANCEL_MARKERS = listOf(
            "好像不用", "应该不用", "开玩笑", "逗你", "别人搞定",
            "他已经", "她已经", "听说取消", "可能取消", "大概不用"
        )
        private val TRAVEL_MARKERS = listOf(
            "集合", "到校", "教室", "实验室", "实验楼", "校区", "现场", "上课", "第一节课", "办公室", "操场", "签字", "面试"
        )
        private val ONLINE_ONLY_MARKERS = listOf(
            "线上", "腾讯会议", "提交表格", "发我", "发到邮箱", "邮箱", "网盘", "群里填", "问卷"
        )
    }
}
