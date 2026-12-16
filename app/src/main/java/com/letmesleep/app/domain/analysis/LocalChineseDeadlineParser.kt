package com.letmesleep.app.domain.analysis

import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Lightweight local Chinese time-expression parser for offline bedtime check
 * (never fabricates a deadline when no explicit time cue exists).
 */
object LocalChineseDeadlineParser {

    private val TIME_PATTERN = Regex("""(?:(今天|今晚|明早|明天早上|明天上午|明天下午|明天晚上|明天|后天)\s*)?(?:(\d{1,2})\s*[点:：]\s*(\d{1,2}|半)?|([一二三四五六七八九十两]{1,3})\s*点\s*(半)?)""")

    fun parseDeadline(content: String, now: OffsetDateTime): OffsetDateTime? {
        val text = content.trim()
        if (text.isBlank()) return null

        val match = TIME_PATTERN.find(text) ?: return null
        val dayCue = match.groupValues[1]
        val digitHour = match.groupValues[2].toIntOrNull()
        val digitMinRaw = match.groupValues[3]
        val cnHourRaw = match.groupValues[4]
        val cnHalf = match.groupValues[5]

        var hour = digitHour ?: parseChineseHour(cnHourRaw) ?: return null
        val minute = when {
            digitMinRaw == "半" || cnHalf == "半" -> 30
            digitMinRaw.isNotBlank() -> digitMinRaw.toIntOrNull()?.coerceIn(0, 59) ?: 0
            else -> 0
        }

        // Only accept if there is an explicit day cue or colon/点 with context (not random numbers)
        val rawMatch = match.value
        val hasTimeUnit = rawMatch.contains("点") || rawMatch.contains(":") || rawMatch.contains("：")
        if (!hasTimeUnit) return null

        if ((dayCue.contains("下午") || dayCue.contains("晚上") || text.contains("下午") || text.contains("晚上")) && hour in 1..11) {
            hour += 12
        }
        if (hour !in 0..23) return null

        val baseDate = now.toLocalDate()
        val targetDate = when {
            dayCue.contains("后天") -> baseDate.plusDays(2)
            dayCue.contains("明") -> baseDate.plusDays(1)
            dayCue.contains("今") -> baseDate
            else -> {
                val candidate = ZonedDateTime.of(baseDate, LocalTime.of(hour, minute), now.offset).toOffsetDateTime()
                if (candidate.isBefore(now)) baseDate.plusDays(1) else baseDate
            }
        }
        return OffsetDateTime.of(targetDate, LocalTime.of(hour, minute), now.offset)
    }

    private fun parseChineseHour(raw: String): Int? = when (raw) {
        "一" -> 1
        "二", "两" -> 2
        "三" -> 3
        "四" -> 4
        "五" -> 5
        "六" -> 6
        "七" -> 7
        "八" -> 8
        "九" -> 9
        "十" -> 10
        "十一" -> 11
        "十二" -> 12
        else -> null
    }
}
