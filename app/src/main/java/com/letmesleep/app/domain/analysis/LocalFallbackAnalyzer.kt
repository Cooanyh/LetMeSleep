package com.letmesleep.app.domain.analysis

import com.letmesleep.app.domain.policy.PolicyStrategy

class LocalFallbackAnalyzer {

    fun analyze(
        request: EventAnalysisRequest,
        fallbackReason: String
    ): AiDecisionResponse {
        val latest = request.messages.lastOrNull()
        val triggerBatch = if (request.batchMessageIds.isNotEmpty()) {
            request.messages.filter { it.messageId in request.batchMessageIds }.ifEmpty { listOfNotNull(latest) }
        } else {
            listOfNotNull(latest)
        }
        val triggerBatchText = triggerBatch.joinToString(" ") { it.content }
        val latestText = latest?.content.orEmpty()
        val triggerLower = triggerBatchText.lowercase()
        val latestLower = latestText.lowercase()

        val isUrgentKeyword = URGENT_KEYWORDS.any { triggerLower.contains(it) }
        val isCancelKeyword = CANCEL_KEYWORDS.any { latestLower.contains(it) }
        val isRoutineReminder = ROUTINE_REMINDER_KEYWORDS.any { latestLower.contains(it) } && !isUrgentKeyword
        val matchedProfileKeyword = request.userProfile.keywords()
            .firstOrNull { kw -> triggerLower.contains(kw.lowercase()) }
        val watchKeywords = request.watchIntent
            .split('、', ',', '，', ';', '；', '\n', ' ', '的', '是', '否', '要', '了', '吗')
            .map { it.trim().lowercase() }
            .filter { it.length >= 2 }
        val matchedWatchIntent = watchKeywords.firstOrNull { triggerLower.contains(it) }

        val (requiresUser, risk, urgency, status) = when {
            request.appliedStrategy == PolicyStrategy.ALWAYS_WAKE ->
                Quad(TriState.YES, EventRisk.HIGH, EventUrgency.IMMEDIATE, EventStatus.OPEN)
            isUrgentKeyword ->
                Quad(TriState.YES, EventRisk.HIGH, EventUrgency.IMMEDIATE, EventStatus.OPEN)
            matchedWatchIntent != null && !isRoutineReminder ->
                Quad(TriState.YES, EventRisk.HIGH, EventUrgency.IMMEDIATE, EventStatus.OPEN)
            matchedWatchIntent != null ->
                Quad(TriState.YES, EventRisk.MEDIUM, EventUrgency.CAN_WAIT, EventStatus.OPEN)
            matchedProfileKeyword != null && !isRoutineReminder ->
                Quad(TriState.YES, EventRisk.HIGH, EventUrgency.CAN_WAIT, EventStatus.OPEN)
            matchedProfileKeyword != null ->
                Quad(TriState.YES, EventRisk.MEDIUM, EventUrgency.CAN_WAIT, EventStatus.OPEN)
            isRoutineReminder ->
                Quad(TriState.UNKNOWN, EventRisk.LOW, EventUrgency.CAN_WAIT, EventStatus.OPEN)
            request.appliedStrategy == PolicyStrategy.HIGH_ATTENTION ->
                Quad(TriState.UNKNOWN, EventRisk.MEDIUM, EventUrgency.UNKNOWN, EventStatus.OPEN)
            isCancelKeyword ->
                Quad(TriState.UNKNOWN, EventRisk.LOW, EventUrgency.UNKNOWN, EventStatus.UNKNOWN)
            else ->
                Quad(TriState.UNKNOWN, EventRisk.LOW, EventUrgency.CAN_WAIT, EventStatus.OPEN)
        }

        val evidenceIds = latest?.let { listOf(it.messageId) } ?: emptyList()

        return AiDecisionResponse(
            schemaVersion = "1.0",
            requestId = request.requestId,
            sessionId = request.sessionId,
            eventId = request.eventId,
            eventRevision = request.eventRevision,
            requiresUser = requiresUser,
            risk = risk,
            urgency = urgency,
            eventStatus = status,
            completionDeadlineAt = null,
            interventionDeadlineAt = null,
            estimatedDurationMinutes = null,
            preparationRequired = TriState.UNKNOWN,
            confidence = 0.35,
            evidenceIds = evidenceIds,
            deadlineEvidenceIds = emptyList(),
            resolutionEvidenceIds = emptyList(),
            reason = "本地兜底分析（$fallbackReason）",
            uncertainty = listOf("AI不可用或校验未通过，已使用本地保守规则")
        )
    }

    private data class Quad(
        val requiresUser: TriState,
        val risk: EventRisk,
        val urgency: EventUrgency,
        val status: EventStatus
    )

    companion object {
        private val URGENT_KEYWORDS = listOf(
            "紧急", "救命", "立刻", "马上", "出事", "医院", "着火", "报警", "验证码", "急事", "电话", "告警", "urgent", "emergency"
        )
        private val CANCEL_KEYWORDS = listOf(
            "取消了", "不用了", "已解决", "搞定了", "没事了", "已提交"
        )
        private val ROUTINE_REMINDER_KEYWORDS = listOf(
            "记得带", "带教材", "带课本", "穿厚", "穿外套", "带伞", "拖地", "早点睡", "晚安"
        )
    }
}
