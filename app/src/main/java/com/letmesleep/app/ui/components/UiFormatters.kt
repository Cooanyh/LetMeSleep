package com.letmesleep.app.ui.components

import java.util.Locale
import kotlin.math.max

/**
 * Pure Kotlin semantic formatters so the UI never leaks raw backend enum names.
 */
object UiFormatters {

    fun formatRestMode(mode: String): String = when (mode.uppercase(Locale.ROOT)) {
        "NIGHT" -> "夜间睡眠"
        "NAP" -> "短时小憩"
        else -> mode
    }

    fun formatGuardMode(guardMode: String): String = when (guardMode.uppercase(Locale.ROOT)) {
        "REAL" -> "真实值守"
        "SHADOW" -> "影子模式"
        else -> guardMode
    }

    fun formatSessionState(state: String): String = when (state.uppercase(Locale.ROOT)) {
        "STARTING" -> "启动中"
        "ACTIVE" -> "值守中"
        "ENDING" -> "结束中"
        "COMPLETED" -> "已完成"
        "DEGRADED" -> "已降级"
        "RECOVERING" -> "恢复中"
        "FAILED" -> "启动失败"
        else -> state
    }

    fun formatPolicyStrategy(strategy: String): String = when (strategy.uppercase(Locale.ROOT)) {
        "ALWAYS_WAKE" -> "必醒提醒"
        "HIGH_ATTENTION" -> "高关注判断"
        "SMART" -> "智能联合判断"
        "LOW_ATTENTION" -> "尽量静默"
        "NEVER_WAKE" -> "硬静默"
        else -> strategy
    }

    fun formatPolicyStrategyShort(strategy: String): String = when (strategy.uppercase(Locale.ROOT)) {
        "ALWAYS_WAKE" -> "必醒"
        "HIGH_ATTENTION" -> "高关注"
        "SMART" -> "智能"
        "LOW_ATTENTION" -> "尽量静默"
        "NEVER_WAKE" -> "硬静默"
        else -> strategy
    }

    fun formatPolicyMode(mode: String): String = when (mode.uppercase(Locale.ROOT)) {
        "ALL" -> "全部模式"
        "NIGHT" -> "仅夜间"
        "NAP" -> "仅小憩"
        else -> mode
    }

    fun formatRiskLabel(risk: String): String = when (risk.uppercase(Locale.ROOT)) {
        "CRITICAL" -> "极高风险"
        "HIGH" -> "高风险"
        "MEDIUM" -> "中等风险"
        "LOW" -> "低风险"
        "NONE" -> "无风险"
        "UNKNOWN" -> "待评估"
        else -> risk
    }

    fun formatUrgencyLabel(urgency: String): String = when (urgency.uppercase(Locale.ROOT)) {
        "IMMEDIATE" -> "立即处理"
        "SOON" -> "近期处理"
        "FLEXIBLE" -> "时间充裕"
        "NONE" -> "无需处理"
        "UNKNOWN" -> "待定"
        else -> urgency
    }

    fun formatRequiresUser(req: String): String = when (req.uppercase(Locale.ROOT)) {
        "YES" -> "需本人介入"
        "NO" -> "无需本人"
        "UNCERTAIN", "UNKNOWN" -> "待确认"
        else -> req
    }

    fun formatWakeAction(action: String): String {
        val upper = action.uppercase(Locale.ROOT)
        val isShadow = upper.startsWith("SHADOW_")
        val core = if (isShadow) upper.removePrefix("SHADOW_") else upper
        val label = when (core) {
            "WAKE_IMMEDIATE" -> "立即唤醒"
            "SCHEDULE_WAKE" -> "定时安全唤醒"
            "DEFER_TO_SESSION_END" -> "延后至结束摘要"
            "IGNORE_TO_SUMMARY" -> "仅记入摘要"
            "NONE" -> "无需唤醒"
            else -> core
        }
        return if (isShadow) "影子模拟 · $label" else label
    }

    fun formatVisibilityLabel(visibility: String): String = when (visibility.uppercase(Locale.ROOT)) {
        "FULL" -> "完整可见"
        "PARTIAL" -> "部分受限"
        "HIDDEN" -> "内容隐藏"
        "FOLDED" -> "已折叠"
        else -> visibility
    }

    fun formatDndRuleStatus(statusName: String): String = when (statusName.uppercase(Locale.ROOT)) {
        "ENABLED" -> "已接管勿扰"
        "DISABLED" -> "待机中"
        "UNAVAILABLE" -> "不可用"
        "ERROR" -> "异常"
        else -> statusName
    }

    fun formatHealthLabel(healthName: String): String = when (healthName.uppercase(Locale.ROOT)) {
        "HEALTHY" -> "系统就绪"
        "DEGRADED" -> "部分受限"
        "BROKEN" -> "不可用"
        else -> healthName
    }

    fun formatValidationStatus(status: String): String = when (status.uppercase(Locale.ROOT)) {
        "VALID" -> "校验通过"
        "FALLBACK_LOCAL" -> "本地兜底"
        "REPAIRED" -> "已自动修正"
        "REJECTED" -> "已拦截"
        "STALE_DISCARDED" -> "过期已丢弃"
        else -> status
    }

    fun formatDurationChinese(durationMillis: Long): String {
        val safeMillis = max(0L, durationMillis)
        val totalMinutes = (safeMillis / 60_000L).toInt()
        if (totalMinutes < 1) return "< 1分钟"
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours == 0 -> "${minutes}分钟"
            minutes == 0 -> "${hours}小时"
            else -> "${hours}小时${minutes}分"
        }
    }

    fun formatElapsedClock(durationMillis: Long): String {
        val safeSeconds = max(0L, durationMillis / 1000L)
        val hours = safeSeconds / 3600L
        val minutes = (safeSeconds % 3600L) / 60L
        val seconds = safeSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun greetingForHour(hourOfDay: Int): String = when (hourOfDay) {
        in 22..23, in 0..4 -> "夜深了，安心入睡"
        in 5..8 -> "清晨好，准备唤醒"
        in 9..11 -> "上午好，高效专注"
        in 12..14 -> "午后小憩片刻"
        in 15..18 -> "下午好，保持精力"
        else -> "晚上好，准备休息"
    }
}
