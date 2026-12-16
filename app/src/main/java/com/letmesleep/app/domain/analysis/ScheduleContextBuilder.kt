package com.letmesleep.app.domain.analysis

import com.letmesleep.app.domain.security.SensitiveTextRedactor
import java.time.OffsetDateTime

/**
 * Extracts ONLY the minimal, relevant schedule context for today and tomorrow
 * so the full weekly timetable and addresses are never sent to cloud AI by default.
 * Explicit message facts always override stale schedule background.
 */
object ScheduleContextBuilder {

    fun buildMinimalSummary(
        profile: UserProfileContext,
        now: OffsetDateTime,
        redactSensitive: Boolean = true
    ): String? {
        if (!profile.enableScheduleInAi) return null
        val hasAnyScheduleInfo = profile.weeklySchedule.any { it.enabled } ||
            profile.specialExceptions.isNotEmpty() ||
            profile.normalWakeTime.isNotBlank()
        if (!hasAnyScheduleInfo) return null

        val todayDate = now.toLocalDate()
        val tomorrowDate = todayDate.plusDays(1)
        val todayDow = todayDate.dayOfWeek.value
        val tomorrowDow = tomorrowDate.dayOfWeek.value

        val todayEx = profile.specialExceptions.firstOrNull { it.dateIso == todayDate.toString() }
        val tomorrowEx = profile.specialExceptions.firstOrNull { it.dateIso == tomorrowDate.toString() }

        val todaySlots = profile.weeklySchedule.filter { it.enabled && (it.dayOfWeek == 0 || it.dayOfWeek == todayDow) }
        val tomorrowSlots = profile.weeklySchedule.filter { it.enabled && (it.dayOfWeek == 0 || it.dayOfWeek == tomorrowDow) }

        val parts = mutableListOf<String>()
        parts.add("日常起床:${profile.normalWakeTime.ifBlank { "未知" }}")
        parts.add("洗漱准备:${profile.morningPrepMinutes}分, 通勤:${profile.commuteMinutes}分")

        val todayType = when {
            todayEx?.isDayOff == true -> "今日例外休息(${todayEx.note.ifBlank { "调休/假期" }})"
            todayEx != null -> "今日例外安排(${todayEx.note})"
            todayDow in profile.workdays -> "今日工作日/上课日"
            else -> "今日休息日"
        }
        parts.add(todayType)

        if (todaySlots.isNotEmpty() && todayEx?.isDayOff != true) {
            val s = todaySlots.take(4).joinToString("、") { "${it.startTime}-${it.endTime} ${it.label}".trim() }
            parts.add("今日固定安排:$s")
        }

        val tomorrowType = when {
            tomorrowEx?.isDayOff == true -> "明日例外休息(${tomorrowEx.note.ifBlank { "调休/假期" }})"
            tomorrowEx != null -> "明日例外安排(${tomorrowEx.note})"
            tomorrowDow in profile.workdays -> "明日工作日/上课日"
            else -> "明日休息日"
        }
        parts.add(tomorrowType)

        if (tomorrowSlots.isNotEmpty() && tomorrowEx?.isDayOff != true) {
            val s = tomorrowSlots.take(4).joinToString("、") { "${it.startTime}-${it.endTime} ${it.label}".trim() }
            parts.add("明日固定安排:$s")
        }

        val joined = parts.joinToString("；")
        return if (redactSensitive) SensitiveTextRedactor.redact(joined) else joined
    }

    /**
     * Strips full weekly timetable and addresses before sending to cloud AI,
     * keeping only identity keywords and the minimal relevant 48h schedule summary.
     */
    fun sanitizeProfileForCloud(
        profile: UserProfileContext,
        includeSchedule: Boolean
    ): UserProfileContext {
        return if (includeSchedule) {
            profile.copy(
                weeklySchedule = emptyList(),
                specialExceptions = emptyList()
            )
        } else {
            profile.copy(
                locations = "",
                enableScheduleInAi = false,
                workdays = emptyList(),
                normalWakeTime = "",
                morningPrepMinutes = 0,
                commuteMinutes = 0,
                weeklySchedule = emptyList(),
                specialExceptions = emptyList()
            )
        }
    }
}
