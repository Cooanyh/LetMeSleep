package com.letmesleep.app.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EventMatcherTest {

    private val reportEvent = ActiveEventSummary(
        eventId = "ev-report",
        title = "班级群 · 实验报告提交",
        status = "OPEN",
        risk = "HIGH",
        completionDeadlineAt = "2026-12-16T09:00:00+08:00",
        reason = "明天上午九点前交实验报告"
    )

    private val gatherEvent = ActiveEventSummary(
        eventId = "ev-gather",
        title = "班级群 · 校门口集合",
        status = "OPEN",
        risk = "MEDIUM",
        completionDeadlineAt = "2026-12-16T08:30:00+08:00",
        reason = "明天八点半学校门口集合"
    )

    @Test
    fun `ai explicit match selects target event and null creates new event`() {
        val matched = EventMatcher.resolveTargetEventId(
            aiMatchedEventId = "ev-report",
            messageContent = "实验报告延期到下午五点",
            activeEvents = listOf(reportEvent, gatherEvent),
            isFallback = false
        )
        assertEquals("ev-report", matched)

        val separate = EventMatcher.resolveTargetEventId(
            aiMatchedEventId = null,
            messageContent = "明天八点半学校门口集合",
            activeEvents = listOf(reportEvent),
            isFallback = false
        )
        assertNull(separate)
    }

    @Test
    fun `fallback keeps distinct matters separate while matching updates to same topic`() {
        val distinct = EventMatcher.resolveTargetEventId(
            aiMatchedEventId = null,
            messageContent = "明天八点半学校门口集合",
            activeEvents = listOf(reportEvent),
            isFallback = true
        )
        assertNull(distinct)

        val updated = EventMatcher.resolveTargetEventId(
            aiMatchedEventId = null,
            messageContent = "实验报告延期到下午五点",
            activeEvents = listOf(reportEvent, gatherEvent),
            isFallback = true
        )
        assertEquals("ev-report", updated)
    }
}
