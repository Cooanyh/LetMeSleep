package com.letmesleep.app.domain.scheduling

import com.letmesleep.app.domain.analysis.EventRisk
import com.letmesleep.app.domain.analysis.EventUrgency
import com.letmesleep.app.domain.analysis.TriState
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

data class WakeCalculationConfig(
    val preparationMinutes: Int,
    val safetyBufferMinutes: Int,
    val attentionWindowMinutes: Int = 60,
    val defaultUnknownDurationMinutes: Int = 30,
    val commuteMinutes: Int = 0
)

enum class WakeAction {
    WAKE_IMMEDIATE,
    SCHEDULE_WAKE,
    DEFER_TO_SESSION_END,
    IGNORE_TO_SUMMARY
}

data class WakeCalculationInput(
    val requiresUser: TriState,
    val risk: EventRisk,
    val urgency: EventUrgency,
    val completionDeadlineAt: OffsetDateTime?,
    val interventionDeadlineAt: OffsetDateTime?,
    val estimatedDurationMaxMinutes: Int?,
    val reliableNormalWakeAt: Instant?,
    val config: WakeCalculationConfig,
    val requiresTravel: Boolean = false
)

data class WakeCalculationResult(
    val action: WakeAction,
    val targetWakeAt: Instant?,
    val latestSafeWakeAt: Instant?,
    val withinAttentionWindow: Boolean,
    val highlightInBriefing: Boolean,
    val explanation: String
)

class WakeTimeCalculator(
    private val clock: Clock = Clock.systemDefaultZone()
) {
    private val localTimeFmt = DateTimeFormatter.ofPattern("MM-dd HH:mm")

    private fun formatLocal(instant: Instant): String =
        localTimeFmt.format(instant.atZone(clock.zone))
    fun calculate(input: WakeCalculationInput): WakeCalculationResult {
        val now = clock.instant()

        if (input.requiresUser == TriState.NO && input.risk != EventRisk.CRITICAL && input.risk != EventRisk.HIGH) {
            return WakeCalculationResult(
                action = WakeAction.IGNORE_TO_SUMMARY,
                targetWakeAt = null,
                latestSafeWakeAt = null,
                withinAttentionWindow = false,
                highlightInBriefing = false,
                explanation = "无需本人介入且风险较低，归入休息摘要。"
            )
        }

        if (input.urgency == EventUrgency.IMMEDIATE || input.risk == EventRisk.CRITICAL) {
            return WakeCalculationResult(
                action = WakeAction.WAKE_IMMEDIATE,
                targetWakeAt = now,
                latestSafeWakeAt = now,
                withinAttentionWindow = true,
                highlightInBriefing = true,
                explanation = "事件紧迫度为立即处理或风险极高，立即唤醒。"
            )
        }

        val prep = Duration.ofMinutes(input.config.preparationMinutes.toLong())
        val commuteMin = if (input.requiresTravel && input.config.commuteMinutes > 0) input.config.commuteMinutes else 0
        val commute = Duration.ofMinutes(commuteMin.toLong())
        val buffer = Duration.ofMinutes(input.config.safetyBufferMinutes.toLong())
        val effectiveDurationMin = input.estimatedDurationMaxMinutes ?: input.config.defaultUnknownDurationMinutes
        val duration = Duration.ofMinutes(effectiveDurationMin.toLong())

        val s1: Instant? = input.completionDeadlineAt?.toInstant()?.minus(duration)?.minus(prep)?.minus(commute)?.minus(buffer)
        val s2: Instant? = input.interventionDeadlineAt?.toInstant()?.minus(prep)?.minus(commute)?.minus(buffer)

        val latestSafe: Instant? = when {
            s1 != null && s2 != null -> if (s1.isBefore(s2)) s1 else s2
            s1 != null -> s1
            s2 != null -> s2
            else -> null
        }

        if (latestSafe == null) {
            val normalWake = input.reliableNormalWakeAt
            return if (input.urgency == EventUrgency.CAN_WAIT && normalWake != null && normalWake.isAfter(now)) {
                WakeCalculationResult(
                    action = WakeAction.DEFER_TO_SESSION_END,
                    targetWakeAt = null,
                    latestSafeWakeAt = normalWake,
                    withinAttentionWindow = false,
                    highlightInBriefing = true,
                    explanation = "可稍后处理的事项且无早于计划起床的截止时间，延后至计划起床 (${formatLocal(normalWake)}) 后在简报突出提示。"
                )
            } else if (input.urgency == EventUrgency.CAN_WAIT && normalWake == null) {
                WakeCalculationResult(
                    action = WakeAction.IGNORE_TO_SUMMARY,
                    targetWakeAt = null,
                    latestSafeWakeAt = null,
                    withinAttentionWindow = false,
                    highlightInBriefing = input.requiresUser != TriState.NO,
                    explanation = "当前为自然醒模式且无明确截止时间，事项可稍后处理，不编造闹钟，已归入休息摘要并在醒后突出提示。"
                )
            } else if (input.requiresUser == TriState.YES && input.risk == EventRisk.HIGH) {
                WakeCalculationResult(
                    action = WakeAction.WAKE_IMMEDIATE,
                    targetWakeAt = now,
                    latestSafeWakeAt = now,
                    withinAttentionWindow = true,
                    highlightInBriefing = true,
                    explanation = "高风险且需要本人介入但缺少明确截止时间，保守立即提醒。"
                )
            } else {
                WakeCalculationResult(
                    action = WakeAction.IGNORE_TO_SUMMARY,
                    targetWakeAt = null,
                    latestSafeWakeAt = null,
                    withinAttentionWindow = false,
                    highlightInBriefing = input.requiresUser != TriState.NO,
                    explanation = "无明确截止时间，不编造闹钟，归入休息摘要并在结束后突出提示。"
                )
            }
        }

        val withinAttention = !latestSafe.isAfter(now.plus(Duration.ofMinutes(input.config.attentionWindowMinutes.toLong())))

        val normalWake = input.reliableNormalWakeAt
        if (normalWake != null && !normalWake.isAfter(latestSafe)) {
            return WakeCalculationResult(
                action = WakeAction.DEFER_TO_SESSION_END,
                targetWakeAt = null,
                latestSafeWakeAt = latestSafe,
                withinAttentionWindow = withinAttention,
                highlightInBriefing = true,
                explanation = "计算唤醒时间 (${formatLocal(latestSafe)}) 不早于计划起床时间 (${formatLocal(normalWake)})，已自动取消唤醒，转为普通无提醒待办记入简报。"
            )
        }

        if (!latestSafe.isAfter(now)) {
            return WakeCalculationResult(
                action = WakeAction.WAKE_IMMEDIATE,
                targetWakeAt = now,
                latestSafeWakeAt = latestSafe,
                withinAttentionWindow = true,
                highlightInBriefing = true,
                explanation = "计算得到的最晚安全唤醒时间 (${formatLocal(latestSafe)}) 已到达或已过，立即唤醒。"
            )
        }

        if (input.risk == EventRisk.HIGH && withinAttention) {
            return WakeCalculationResult(
                action = WakeAction.WAKE_IMMEDIATE,
                targetWakeAt = now,
                latestSafeWakeAt = latestSafe,
                withinAttentionWindow = true,
                highlightInBriefing = true,
                explanation = "高风险事项最晚唤醒时间 (${formatLocal(latestSafe)}) 已进入 ${input.config.attentionWindowMinutes} 分钟紧急介入窗口，提前立即唤醒。"
            )
        }

        val commuteDesc = if (commuteMin > 0) "、通勤(${commuteMin}分钟)" else ""
        return WakeCalculationResult(
            action = WakeAction.SCHEDULE_WAKE,
            targetWakeAt = latestSafe,
            latestSafeWakeAt = latestSafe,
            withinAttentionWindow = withinAttention,
            highlightInBriefing = true,
            explanation = "按截止时间扣除耗时上界(${effectiveDurationMin}分钟)、准备(${input.config.preparationMinutes}分钟)${commuteDesc}与缓冲(${input.config.safetyBufferMinutes}分钟)，计划于 ${formatLocal(latestSafe)} 唤醒。"
        )
    }
}
