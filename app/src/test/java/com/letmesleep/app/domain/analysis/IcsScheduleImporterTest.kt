package com.letmesleep.app.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class IcsScheduleImporterTest {

    private val shanghaiZone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `parses weekly RRULE with BYDAY, folded lines, location, and skips VALARM`() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            PRODID:-//Test//Test//CN
            BEGIN:VEVENT
            SUMMARY:高等数学
             (上)
            LOCATION:教A-201
            DTSTART;TZID=Asia/Shanghai:20261214T080000
            DTEND;TZID=Asia/Shanghai:20261214T094000
            RRULE:FREQ=WEEKLY;BYDAY=MO,WE;UNTIL=20270120T235959Z
            BEGIN:VALARM
            ACTION:DISPLAY
            TRIGGER:-PT15M
            DESCRIPTION:Reminder
            END:VALARM
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val result = IcsScheduleImporter.parse(
            icsContent = ics,
            targetZoneId = shanghaiZone,
            referenceDate = LocalDate.of(2026, 12, 16)
        )

        assertEquals(1, result.totalEventsScanned)
        assertEquals(2, result.slots.size)
        assertEquals(1, result.slots[0].dayOfWeek)
        assertEquals(3, result.slots[1].dayOfWeek)
        assertEquals("08:00", result.slots[0].startTime)
        assertEquals("09:40", result.slots[0].endTime)
        assertEquals("高等数学(上) (教A-201)", result.slots[0].label)
    }

    @Test
    fun `collapses repeated single-week university VEVENTs and converts UTC to Shanghai`() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            SUMMARY:操作系统\,实验
            DTSTART:20261215T060000Z
            DURATION:PT1H40M
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:操作系统\,实验
            DTSTART:20261222T060000Z
            DURATION:PT1H40M
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:第16周
            DTSTART;VALUE=DATE:20261214
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:已取消体育课
            STATUS:CANCELLED
            DTSTART;TZID=Asia/Shanghai:20261216T100000
            DTEND;TZID=Asia/Shanghai:20261216T114000
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val result = IcsScheduleImporter.parse(
            icsContent = ics,
            targetZoneId = shanghaiZone,
            referenceDate = LocalDate.of(2026, 12, 16)
        )

        assertEquals(4, result.totalEventsScanned)
        assertEquals(1, result.skippedAllDayCount)
        assertEquals(1, result.skippedCancelledCount)
        assertEquals(1, result.slots.size)
        val slot = result.slots.first()
        assertEquals(2, slot.dayOfWeek) // 2026-12-15 is Tuesday
        assertEquals("14:00", slot.startTime) // 06:00Z -> 14:00+08:00
        assertEquals("15:40", slot.endTime)
        assertEquals("操作系统,实验", slot.label)
    }

    @Test
    fun `skips expired RRULE with UNTIL before referenceDate and supports DAILY`() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            SUMMARY:去年旧课
            DTSTART;TZID=Asia/Shanghai:20250901T080000
            DTEND;TZID=Asia/Shanghai:20250901T094000
            RRULE:FREQ=WEEKLY;BYDAY=MO;UNTIL=20251230T235959Z
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:每日早会
            DTSTART;TZID=China Standard Time:20261216T090000
            DTEND;TZID=China Standard Time:20261216T092000
            RRULE:FREQ=DAILY
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val result = IcsScheduleImporter.parse(
            icsContent = ics,
            targetZoneId = shanghaiZone,
            referenceDate = LocalDate.of(2026, 12, 16)
        )

        assertEquals(1, result.skippedExpiredCount)
        assertEquals(1, result.slots.size)
        assertEquals(0, result.slots[0].dayOfWeek)
        assertEquals("09:00", result.slots[0].startTime)
        assertEquals("09:20", result.slots[0].endTime)
    }

    @Test
    fun `mergeSlots deduplicates against existing schedule`() {
        val existing = listOf(
            ScheduleSlot(id = "1", dayOfWeek = 1, startTime = "08:00", endTime = "09:40", label = "高数")
        )
        val imported = listOf(
            ScheduleSlot(id = "2", dayOfWeek = 1, startTime = "08:00", endTime = "09:40", label = "高数"),
            ScheduleSlot(id = "3", dayOfWeek = 2, startTime = "10:00", endTime = "11:40", label = "英语")
        )

        val merged = IcsScheduleImporter.mergeSlots(existing, imported, replaceExisting = false)
        assertEquals(2, merged.size)
        assertTrue(merged.any { it.label == "高数" && it.dayOfWeek == 1 })
        assertTrue(merged.any { it.label == "英语" && it.dayOfWeek == 2 })

        val replaced = IcsScheduleImporter.mergeSlots(existing, imported.drop(1), replaceExisting = true)
        assertEquals(1, replaced.size)
        assertEquals("英语", replaced.first().label)
    }

    @Test
    fun `skips isolated one-off events, COUNT=1, biweekly INTERVAL, and RECURRENCE-ID overrides`() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            SUMMARY:一次性面试
            DTSTART;TZID=Asia/Shanghai:20261217T140000
            DTEND;TZID=Asia/Shanghai:20261217T150000
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:单次Count1日程
            DTSTART;TZID=Asia/Shanghai:20261218T090000
            DTEND;TZID=Asia/Shanghai:20261218T100000
            RRULE:FREQ=WEEKLY;COUNT=1
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:单双周实验
            DTSTART;TZID=Asia/Shanghai:20261216T160000
            DTEND;TZID=Asia/Shanghai:20261216T180000
            RRULE:FREQ=WEEKLY;INTERVAL=2
            END:VEVENT
            BEGIN:VEVENT
            SUMMARY:调课临时改动
            RECURRENCE-ID;TZID=Asia/Shanghai:20261216T080000
            DTSTART;TZID=Asia/Shanghai:20261216T100000
            DTEND;TZID=Asia/Shanghai:20261216T110000
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val result = IcsScheduleImporter.parse(
            icsContent = ics,
            targetZoneId = shanghaiZone,
            referenceDate = LocalDate.of(2026, 12, 16)
        )
        assertTrue(result.slots.isEmpty())
        assertEquals(4, result.skippedNonRecurringOrUnsupportedCount)
    }
}
