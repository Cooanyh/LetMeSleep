package com.letmesleep.app.domain.analysis

import java.time.OffsetDateTime

sealed interface DecisionValidationResult {
    data class Valid(
        val response: AiDecisionResponse,
        val completionDeadline: OffsetDateTime?,
        val interventionDeadline: OffsetDateTime?
    ) : DecisionValidationResult

    data class Invalid(
        val status: String, // INVALID_SCHEMA | INVALID_CROSS_FIELD
        val errors: List<String>
    ) : DecisionValidationResult
}

class DecisionValidator {

    fun validate(
        request: EventAnalysisRequest,
        response: AiDecisionResponse,
        priorRisk: EventRisk? = null
    ): DecisionValidationResult {
        val errors = mutableListOf<String>()

        if (response.schemaVersion != "1.0") {
            errors.add("schemaVersion 必须为 1.0")
        }
        if (response.requestId != request.requestId) {
            errors.add("requestId 与请求不一致")
        }
        if (response.sessionId != request.sessionId) {
            errors.add("sessionId 与请求不一致")
        }
        if (response.eventId != request.eventId) {
            errors.add("eventId 与请求不一致")
        }
        if (response.eventRevision != request.eventRevision) {
            errors.add("eventRevision 已过期或与请求不一致")
        }
        if (response.confidence.isNaN() || response.confidence !in 0.0..1.0) {
            errors.add("confidence 超出 [0, 1] 范围")
        }
        if (response.reason.isBlank()) {
            errors.add("reason 不能为空")
        }
        if (response.uncertainty.any { it.isBlank() }) {
            errors.add("uncertainty 不能包含空白项")
        }
        val normalizedResponse = response.copy(
            reason = if (response.reason.length > 400) response.reason.trim().take(397) + "..." else response.reason.trim(),
            uncertainty = response.uncertainty.map { it.trim() }.distinct()
        )

        response.estimatedDurationMinutes?.let { dur ->
            if (dur.min < 0 || dur.max < 0 || dur.max > 10080 || dur.min > dur.max) {
                errors.add("estimatedDurationMinutes 区间非法 (min=${dur.min}, max=${dur.max})")
            }
        }

        val validMessageIds = request.messages.map { it.messageId }.toSet()
        if (response.evidenceIds.size != response.evidenceIds.distinct().size) {
            errors.add("evidenceIds 存在重复项")
        }
        if (response.deadlineEvidenceIds.size != response.deadlineEvidenceIds.distinct().size) {
            errors.add("deadlineEvidenceIds 存在重复项")
        }
        if (response.resolutionEvidenceIds.size != response.resolutionEvidenceIds.distinct().size) {
            errors.add("resolutionEvidenceIds 存在重复项")
        }
        if (!validMessageIds.containsAll(response.evidenceIds)) {
            errors.add("evidenceIds 包含未在请求中提供的消息ID")
        }
        if (response.requiresUser == TriState.YES && request.messages.isNotEmpty() && response.evidenceIds.isEmpty()) {
            errors.add("requiresUser=YES 且存在输入消息时必须至少引用一条 evidenceIds")
        }

        val candidateEventIds = request.activeEvents.map { it.eventId }.toSet()
        if (!response.matchedEventId.isNullOrBlank() && response.matchedEventId !in candidateEventIds) {
            errors.add("matchedEventId 不在本次请求提供的候选事件范围内")
        }

        val evidenceSet = response.evidenceIds.toSet()
        if (!evidenceSet.containsAll(response.deadlineEvidenceIds)) {
            errors.add("deadlineEvidenceIds 必须是 evidenceIds 的子集")
        }
        if (!evidenceSet.containsAll(response.resolutionEvidenceIds)) {
            errors.add("resolutionEvidenceIds 必须是 evidenceIds 的子集")
        }

        val completionDt = response.completionDeadlineAt?.let { raw ->
            runCatching { OffsetDateTime.parse(raw) }.getOrElse {
                errors.add("completionDeadlineAt 不是合法含时区偏移的 ISO-8601 时间: $raw")
                null
            }
        }
        val interventionDt = response.interventionDeadlineAt?.let { raw ->
            runCatching { OffsetDateTime.parse(raw) }.getOrElse {
                errors.add("interventionDeadlineAt 不是合法含时区偏移的 ISO-8601 时间: $raw")
                null
            }
        }

        if ((completionDt != null || interventionDt != null) && response.deadlineEvidenceIds.isEmpty()) {
            errors.add("存在截止时间时必须提供 deadlineEvidenceIds")
        }

        if (response.eventStatus == EventStatus.CANCELLED || response.eventStatus == EventStatus.RESOLVED) {
            if (response.resolutionEvidenceIds.isEmpty()) {
                errors.add("取消或解决事件必须提供 resolutionEvidenceIds")
            }
            val effectiveRisk = priorRisk ?: response.risk
            if ((effectiveRisk == EventRisk.CRITICAL || effectiveRisk == EventRisk.HIGH) && response.confidence < 0.7) {
                errors.add("高风险事件不能凭低置信度 (${response.confidence}) 取消或解决")
            }
        }

        return if (errors.isEmpty()) {
            DecisionValidationResult.Valid(
                response = normalizedResponse,
                completionDeadline = completionDt,
                interventionDeadline = interventionDt
            )
        } else {
            DecisionValidationResult.Invalid(
                status = "INVALID_CROSS_FIELD",
                errors = errors
            )
        }
    }
}
