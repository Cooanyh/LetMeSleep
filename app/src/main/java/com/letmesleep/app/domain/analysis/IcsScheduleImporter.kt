package com.letmesleep.app.domain.analysis

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

data class IcsImportResult(
    val slots: List<ScheduleSlot>,
    val totalEventsScanned: Int,
    val skippedAllDayCount: Int,
    val skippedCancelledCount: Int,
    val skippedExpiredCount: Int,
    val skippedNonRecurringOrUnsupportedCount: Int = 0
)

/**
 * Pure Kotlin RFC 5545 (.ics / iCalendar) parser tailored for weekly class/shift timetables.
 * Supports folded lines, VALARM skipping, TZID & UTC conversion, DURATION fallback,
 * RRULE (DAILY / WEEKLY + BYDAY + UNTIL), and cross-week duplicate collapsing.
 */
object IcsScheduleImporter {

    private val basicDateTimeFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val basicDateFmt = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val timeOutFmt = DateTimeFormatter.ofPattern("HH:mm")

    private val windowsTzAliases = mapOf(
        "china standard time" to "Asia/Shanghai",
        "taipei standard time" to "Asia/Taipei",
        "tokyo standard time" to "Asia/Tokyo",
        "korea standard time" to "Asia/Seoul",
        "singapore standard time" to "Asia/Singapore",
        "utc" to "UTC",
        "gmt standard time" to "Europe/London",
        "eastern standard time" to "America/New_York",
        "pacific standard time" to "America/Los_Angeles"
    )

    private data class RawProperty(
        val name: String,
        val params: Map<String, String>,
        val value: String
    )

    private data class SlotKey(
        val dayOfWeek: Int,
        val startTime: String,
        val endTime: String,
        val label: String
    )

    fun parse(
        icsContent: String,
        targetZoneId: ZoneId = ZoneId.systemDefault(),
        referenceDate: LocalDate? = LocalDate.now(targetZoneId)
    ): IcsImportResult {
        if (icsContent.isBlank()) {
            return IcsImportResult(emptyList(), 0, 0, 0, 0)
        }

        val unfoldedLines = unfoldLines(icsContent)
        var inEvent = false
        var nestedDepth = 0
        var props = mutableMapOf<String, RawProperty>()

        var totalEvents = 0
        var skippedAllDay = 0
        var skippedCancelled = 0
        var skippedExpired = 0
        var skippedNonRecurringOrUnsupported = 0

        val uniqueSlots = LinkedHashMap<SlotKey, ScheduleSlot>()
        val singleEventsByKey = LinkedHashMap<SlotKey, MutableSet<LocalDate>>()

        fun processCurrentEvent() {
            totalEvents++
            val status = props["STATUS"]?.value?.trim()?.uppercase(Locale.ROOT)
            if (status == "CANCELLED") {
                skippedCancelled++
                return
            }

            if (props.containsKey("RECURRENCE-ID") || props.containsKey("RDATE")) {
                skippedNonRecurringOrUnsupported++
                return
            }

            val summaryRaw = props["SUMMARY"]?.value?.let(::unescapeText)?.trim().orEmpty()
            if (summaryRaw.isBlank()) return
            val locationRaw = props["LOCATION"]?.value?.let(::unescapeText)?.trim().orEmpty()
            val label = if (locationRaw.isNotBlank() && !summaryRaw.contains(locationRaw)) {
                "$summaryRaw ($locationRaw)"
            } else {
                summaryRaw
            }

            val dtStartProp = props["DTSTART"] ?: return
            if (isAllDayProperty(dtStartProp)) {
                skippedAllDay++
                return
            }

            val startZdt = parseDateTimeProperty(dtStartProp, targetZoneId) ?: return
            val endZdt = props["DTEND"]?.let { parseDateTimeProperty(it, targetZoneId) }
                ?: props["DURATION"]?.value?.let { parseIsoDuration(it) }?.let { startZdt.plus(it) }
                ?: startZdt.plusMinutes(50)

            val safeEndZdt = if (endZdt.isAfter(startZdt)) endZdt else startZdt.plusMinutes(45)
            val startStr = timeOutFmt.format(startZdt)
            val endStr = timeOutFmt.format(safeEndZdt)

            val rrule = props["RRULE"]?.value?.let(::parseRrule)
            if (rrule != null) {
                val untilDate = rrule["UNTIL"]?.let { parseUntilDate(it, targetZoneId) }
                if (referenceDate != null && untilDate != null && untilDate.isBefore(referenceDate)) {
                    skippedExpired++
                    return
                }
                val count = rrule["COUNT"]?.toIntOrNull()
                val interval = rrule["INTERVAL"]?.toIntOrNull() ?: 1
                val freq = rrule["FREQ"]?.uppercase(Locale.ROOT)
                if ((count != null && count <= 1) || interval > 1 || freq !in setOf("DAILY", "WEEKLY")) {
                    skippedNonRecurringOrUnsupported++
                    return
                }
                val targetDays: List<Int> = when (freq) {
                    "DAILY" -> listOf(0)
                    "WEEKLY" -> {
                        val byDay = rrule["BYDAY"]
                        val parsedDays = if (!byDay.isNullOrBlank()) {
                            byDay.split(',').mapNotNull { parseByDayToken(it) }.distinct()
                        } else {
                            emptyList()
                        }
                        parsedDays.ifEmpty { listOf(startZdt.dayOfWeek.value) }
                    }
                    else -> emptyList()
                }
                targetDays.forEach { dow ->
                    val key = SlotKey(dow, startStr, endStr, label)
                    uniqueSlots.putIfAbsent(
                        key,
                        ScheduleSlot(
                            id = UUID.randomUUID().toString(),
                            dayOfWeek = dow,
                            startTime = startStr,
                            endTime = endStr,
                            label = label,
                            enabled = true
                        )
                    )
                }
            } else {
                val eventDate = startZdt.toLocalDate()
                if (referenceDate != null && eventDate.isBefore(referenceDate.minusDays(120))) {
                    skippedExpired++
                    return
                }
                val dow = startZdt.dayOfWeek.value
                val key = SlotKey(dow, startStr, endStr, label)
                singleEventsByKey.getOrPut(key) { linkedSetOf() }.add(eventDate)
            }
        }

        for (line in unfoldedLines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            when {
                trimmed.equals("BEGIN:VEVENT", ignoreCase = true) -> {
                    inEvent = true
                    nestedDepth = 0
                    props = mutableMapOf()
                }
                trimmed.equals("END:VEVENT", ignoreCase = true) -> {
                    if (inEvent) {
                        processCurrentEvent()
                    }
                    inEvent = false
                    nestedDepth = 0
                }
                inEvent && trimmed.startsWith("BEGIN:", ignoreCase = true) -> {
                    nestedDepth++
                }
                inEvent && trimmed.startsWith("END:", ignoreCase = true) -> {
                    if (nestedDepth > 0) nestedDepth--
                }
                inEvent && nestedDepth == 0 -> {
                    parsePropertyLine(line)?.let { prop ->
                        props[prop.name] = prop
                    }
                }
            }
        }

        // Promote non-RRULE events to weekly slots ONLY when repeated across >= 2 distinct dates (e.g., semester table exports)
        for ((key, dates) in singleEventsByKey) {
            if (dates.size >= 2) {
                uniqueSlots.putIfAbsent(
                    key,
                    ScheduleSlot(
                        id = UUID.randomUUID().toString(),
                        dayOfWeek = key.dayOfWeek,
                        startTime = key.startTime,
                        endTime = key.endTime,
                        label = key.label,
                        enabled = true
                    )
                )
            } else {
                skippedNonRecurringOrUnsupported++
            }
        }

        val sorted = uniqueSlots.values.sortedWith(
            compareBy<ScheduleSlot> { if (it.dayOfWeek == 0) 0 else it.dayOfWeek }
                .thenBy { it.startTime }
                .thenBy { it.endTime }
                .thenBy { it.label }
        )

        return IcsImportResult(
            slots = sorted,
            totalEventsScanned = totalEvents,
            skippedAllDayCount = skippedAllDay,
            skippedCancelledCount = skippedCancelled,
            skippedExpiredCount = skippedExpired,
            skippedNonRecurringOrUnsupportedCount = skippedNonRecurringOrUnsupported
        )
    }

    fun mergeSlots(
        existing: List<ScheduleSlot>,
        imported: List<ScheduleSlot>,
        replaceExisting: Boolean
    ): List<ScheduleSlot> {
        val base = if (replaceExisting) emptyList() else existing
        val map = LinkedHashMap<SlotKey, ScheduleSlot>()
        for (slot in base + imported) {
            val key = SlotKey(slot.dayOfWeek, slot.startTime.trim(), slot.endTime.trim(), slot.label.trim())
            map.putIfAbsent(key, slot)
        }
        return map.values.sortedWith(
            compareBy<ScheduleSlot> { if (it.dayOfWeek == 0) 0 else it.dayOfWeek }
                .thenBy { it.startTime }
                .thenBy { it.label }
        )
    }

    private fun unfoldLines(raw: String): List<String> {
        val normalized = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n")
        val lines = normalized.split('\n')
        val result = ArrayList<String>(lines.size)
        for (line in lines) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && result.isNotEmpty()) {
                result[result.lastIndex] = result.last() + line.substring(1)
            } else {
                result.add(line)
            }
        }
        return result
    }

    private fun parsePropertyLine(line: String): RawProperty? {
        var inQuotes = false
        var colonIdx = -1
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') {
                inQuotes = !inQuotes
            } else if (c == ':' && !inQuotes) {
                colonIdx = i
                break
            }
        }
        if (colonIdx <= 0) return null
        val left = line.substring(0, colonIdx)
        val value = line.substring(colonIdx + 1)
        val segments = left.split(';')
        val name = segments.first().trim().uppercase(Locale.ROOT)
        val params = mutableMapOf<String, String>()
        for (idx in 1 until segments.size) {
            val seg = segments[idx]
            val eq = seg.indexOf('=')
            if (eq > 0) {
                val pKey = seg.substring(0, eq).trim().uppercase(Locale.ROOT)
                val pVal = seg.substring(eq + 1).trim().trim('"')
                params[pKey] = pVal
            }
        }
        return RawProperty(name, params, value)
    }

    private fun isAllDayProperty(prop: RawProperty): Boolean {
        val valueParam = prop.params["VALUE"]?.uppercase(Locale.ROOT)
        if (valueParam == "DATE") return true
        val trimmed = prop.value.trim()
        return trimmed.length == 8 && trimmed.all(Char::isDigit)
    }

    private fun parseDateTimeProperty(prop: RawProperty, targetZoneId: ZoneId): ZonedDateTime? {
        val raw = prop.value.trim()
        val isUtc = raw.endsWith("Z", ignoreCase = true)
        val clean = raw.removeSuffix("Z").removeSuffix("z")
        val ldt = runCatching { LocalDateTime.parse(clean, basicDateTimeFmt) }.getOrNull() ?: return null
        val sourceZone = when {
            isUtc -> ZoneOffset.UTC
            prop.params["TZID"] != null -> resolveZoneId(prop.params["TZID"]!!, targetZoneId)
            else -> targetZoneId
        }
        return ldt.atZone(sourceZone).withZoneSameInstant(targetZoneId)
    }

    private fun resolveZoneId(tzid: String, fallback: ZoneId): ZoneId {
        val trimmed = tzid.trim()
        windowsTzAliases[trimmed.lowercase(Locale.ROOT)]?.let { mapped ->
            runCatching { return ZoneId.of(mapped) }
        }
        return runCatching { ZoneId.of(trimmed) }.getOrDefault(fallback)
    }

    private fun parseIsoDuration(raw: String): Duration? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("P", ignoreCase = true)) return null
        return runCatching { Duration.parse(trimmed.uppercase(Locale.ROOT)) }.getOrNull()
    }

    private fun parseRrule(raw: String): Map<String, String> {
        return raw.split(';')
            .mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq > 0) {
                    part.substring(0, eq).trim().uppercase(Locale.ROOT) to part.substring(eq + 1).trim()
                } else null
            }
            .toMap()
    }

    private fun parseUntilDate(raw: String, targetZoneId: ZoneId): LocalDate? {
        val trimmed = raw.trim()
        val clean = trimmed.removeSuffix("Z").removeSuffix("z")
        return when {
            clean.length >= 15 && clean.contains('T') -> {
                val ldt = runCatching { LocalDateTime.parse(clean.take(15), basicDateTimeFmt) }.getOrNull() ?: return null
                val srcZone = if (trimmed.endsWith("Z", ignoreCase = true)) ZoneOffset.UTC else targetZoneId
                ldt.atZone(srcZone).withZoneSameInstant(targetZoneId).toLocalDate()
            }
            clean.length >= 8 -> runCatching { LocalDate.parse(clean.take(8), basicDateFmt) }.getOrNull()
            else -> null
        }
    }

    private fun parseByDayToken(token: String): Int? {
        val code = token.trim().takeLast(2).uppercase(Locale.ROOT)
        return when (code) {
            "MO" -> 1
            "TU" -> 2
            "WE" -> 3
            "TH" -> 4
            "FR" -> 5
            "SA" -> 6
            "SU" -> 7
            else -> null
        }
    }

    private fun unescapeText(raw: String): String {
        return raw
            .replace("\\n", " ")
            .replace("\\N", " ")
            .replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\\\", "\\")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
