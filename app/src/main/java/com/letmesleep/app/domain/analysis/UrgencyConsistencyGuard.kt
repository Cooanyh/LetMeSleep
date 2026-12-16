package com.letmesleep.app.domain.analysis

/**
 * Prevents contradictory AI CAN_WAIT / requiresUser=NO outputs from suppressing explicit
 * immediate-emergency evidence, while avoiding false escalation on routine checklists.
 */
object UrgencyConsistencyGuard {

    fun enforce(
        request: EventAnalysisRequest,
        decision: AiDecisionResponse
    ): AiDecisionResponse {
        if (decision.eventStatus == EventStatus.CANCELLED || decision.eventStatus == EventStatus.RESOLVED) {
            return decision
        }

        val relevantMessages = if (decision.evidenceIds.isNotEmpty()) {
            val idSet = decision.evidenceIds.toSet()
            request.messages.filter { it.messageId in idSet }.ifEmpty { listOfNotNull(request.messages.lastOrNull()) }
        } else {
            listOfNotNull(request.messages.lastOrNull())
        }
        val text = relevantMessages.joinToString(" ") { it.content }.lowercase()
        if (text.isBlank()) return decision

        val hasImmediateEmergency = IMMEDIATE_EMERGENCY_MARKERS.any { text.contains(it) }
        val isRoutineChecklist = ROUTINE_REMINDER_MARKERS.any { text.contains(it) } && !hasImmediateEmergency

        val hasExplicitDeadline = !decision.completionDeadlineAt.isNullOrBlank() ||
            !decision.interventionDeadlineAt.isNullOrBlank()
        val isSafeScheduledEmergency = decision.requiresUser == TriState.YES &&
            decision.risk in setOf(EventRisk.HIGH, EventRisk.CRITICAL) &&
            (decision.urgency == EventUrgency.IMMEDIATE ||
                (decision.urgency == EventUrgency.TIME_BOUND && hasExplicitDeadline))

        // Guard 1: Upgrade under-classified or uncertain decisions when message carries explicit immediate emergency markers
        if (hasImmediateEmergency && !isSafeScheduledEmergency) {
            val upgradedRisk = when (decision.risk) {
                EventRisk.CRITICAL -> EventRisk.CRITICAL
                else -> EventRisk.HIGH
            }
            return decision.copy(
                requiresUser = TriState.YES,
                risk = upgradedRisk,
                urgency = EventUrgency.IMMEDIATE,
                reason = "${decision.reason}（本地一致性校验：检测到明确紧急或立即处理信号，已覆盖暂缓或不确定判断）"
            )
        }

        // Guard 2: Routine reminder without deadline should not be escalated as HIGH+IMMEDIATE
        if (isRoutineChecklist &&
            decision.completionDeadlineAt == null &&
            decision.interventionDeadlineAt == null &&
            decision.risk == EventRisk.HIGH &&
            decision.urgency == EventUrgency.IMMEDIATE
        ) {
            return decision.copy(
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.CAN_WAIT,
                reason = "${decision.reason}（本地一致性校验：常规事前叮嘱且无早于起床的截止时间，降噪延后至醒后处理）"
            )
        }

        return decision
    }

    private val IMMEDIATE_EMERGENCY_MARKERS = listOf(
        "立刻", "马上", "出事", "救命", "着火", "急救", "医院", "报警",
        "服务器挂", "机房", "严重故障", "告警", "快接电话", "紧急集合", "快回电话", "emergency", "urgent"
    )

    private val ROUTINE_REMINDER_MARKERS = listOf(
        "记得带", "带教材", "带课本", "穿厚", "穿外套", "带伞", "拖地", "早点睡", "晚安"
    )
}
