package com.letmesleep.app.domain.scheduling

import com.letmesleep.app.domain.analysis.EventRisk
import com.letmesleep.app.domain.analysis.EventUrgency
import com.letmesleep.app.domain.analysis.TriState
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

class WakeTimeCalculatorTest {

    @Test
    fun `spec night example 0210 message with 0700 deadline wakes at 0600`() {
        val now = OffsetDateTime.parse("2026-12-16T02:10:00+08:00").toInstant()
        val calc = WakeTimeCalculator(Clock.fixed(now, ZoneOffset.ofHours(8)))

        val result = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = OffsetDateTime.parse("2026-12-16T07:00:00+08:00"),
                interventionDeadlineAt = null,
                estimatedDurationMaxMinutes = 30,
                reliableNormalWakeAt = OffsetDateTime.parse("2026-12-16T08:00:00+08:00").toInstant(),
                config = WakeCalculationConfig(preparationMinutes = 15, safetyBufferMinutes = 15)
            )
        )

        assertEquals(WakeAction.SCHEDULE_WAKE, result.action)
        assertEquals(OffsetDateTime.parse("2026-12-16T06:00:00+08:00").toInstant(), result.targetWakeAt)
    }

    @Test
    fun `spec nap example defers when normal wake 1420 is earlier than 1435`() {
        val now = OffsetDateTime.parse("2026-12-16T14:00:00+08:00").toInstant()
        val calc = WakeTimeCalculator(Clock.fixed(now, ZoneOffset.ofHours(8)))

        val result = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = OffsetDateTime.parse("2026-12-16T15:00:00+08:00"),
                interventionDeadlineAt = null,
                estimatedDurationMaxMinutes = 10,
                reliableNormalWakeAt = OffsetDateTime.parse("2026-12-16T14:20:00+08:00").toInstant(),
                config = WakeCalculationConfig(preparationMinutes = 5, safetyBufferMinutes = 10)
            )
        )

        assertEquals(WakeAction.DEFER_TO_SESSION_END, result.action)
        org.junit.Assert.assertNull(result.targetWakeAt)
        org.junit.Assert.assertTrue(result.highlightInBriefing)
        assertEquals(OffsetDateTime.parse("2026-12-16T14:35:00+08:00").toInstant(), result.latestSafeWakeAt)
    }

    @Test
    fun `uses minimum of S1 and S2 without double deducting P from interventionDeadlineAt`() {
        val now = OffsetDateTime.parse("2026-12-16T01:00:00+08:00").toInstant()
        val calc = WakeTimeCalculator(Clock.fixed(now, ZoneOffset.ofHours(8)))

        val result = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.HIGH,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = OffsetDateTime.parse("2026-12-16T07:00:00+08:00"), // S1 = 07:00 - 30 - 15 - 15 = 06:00
                interventionDeadlineAt = OffsetDateTime.parse("2026-12-16T05:30:00+08:00"), // S2 = 05:30 - 15 - 15 = 05:00
                estimatedDurationMaxMinutes = 30,
                reliableNormalWakeAt = null,
                config = WakeCalculationConfig(preparationMinutes = 15, safetyBufferMinutes = 15)
            )
        )

        assertEquals(WakeAction.SCHEDULE_WAKE, result.action)
        assertEquals(OffsetDateTime.parse("2026-12-16T05:00:00+08:00").toInstant(), result.targetWakeAt)
    }

    @Test
    fun `cross midnight and natural wake without E schedules exact S`() {
        val now = OffsetDateTime.parse("2026-12-15T23:30:00+08:00").toInstant()
        val calc = WakeTimeCalculator(Clock.fixed(now, ZoneOffset.ofHours(8)))

        val result = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = OffsetDateTime.parse("2026-12-16T01:00:00+08:00"),
                interventionDeadlineAt = null,
                estimatedDurationMaxMinutes = 20,
                reliableNormalWakeAt = null,
                config = WakeCalculationConfig(preparationMinutes = 15, safetyBufferMinutes = 15)
            )
        )

        assertEquals(WakeAction.SCHEDULE_WAKE, result.action)
        assertEquals(OffsetDateTime.parse("2026-12-16T00:10:00+08:00").toInstant(), result.targetWakeAt)
    }

    @Test
    fun `past latest safe wake triggers immediate`() {
        val now = Instant.parse("2026-12-16T06:05:00+08:00")
        val calc = WakeTimeCalculator(Clock.fixed(now, ZoneOffset.ofHours(8)))

        val result = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = OffsetDateTime.parse("2026-12-16T06:30:00+08:00"),
                interventionDeadlineAt = null,
                estimatedDurationMaxMinutes = 10,
                reliableNormalWakeAt = null,
                config = WakeCalculationConfig(preparationMinutes = 15, safetyBufferMinutes = 15)
            )
        )

        assertEquals(WakeAction.WAKE_IMMEDIATE, result.action)
    }

    @Test
    fun `high risk within custom attention window upgrades to WAKE_IMMEDIATE`() {
        val now = OffsetDateTime.parse("2026-12-16T05:10:00+08:00").toInstant()
        val calc = WakeTimeCalculator(Clock.fixed(now, ZoneOffset.ofHours(8)))

        // S = 07:00 - 30 - 15 - 15 = 06:00 (50 mins away, inside 60-min window)
        val within = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.HIGH,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = OffsetDateTime.parse("2026-12-16T07:00:00+08:00"),
                interventionDeadlineAt = null,
                estimatedDurationMaxMinutes = 30,
                reliableNormalWakeAt = null,
                config = WakeCalculationConfig(
                    preparationMinutes = 15,
                    safetyBufferMinutes = 15,
                    attentionWindowMinutes = 60
                )
            )
        )
        assertEquals(WakeAction.WAKE_IMMEDIATE, within.action)

        // Same scenario with 30-min attention window stays SCHEDULE_WAKE
        val outside = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.HIGH,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = OffsetDateTime.parse("2026-12-16T07:00:00+08:00"),
                interventionDeadlineAt = null,
                estimatedDurationMaxMinutes = 30,
                reliableNormalWakeAt = null,
                config = WakeCalculationConfig(
                    preparationMinutes = 15,
                    safetyBufferMinutes = 15,
                    attentionWindowMinutes = 30
                )
            )
        )
        assertEquals(WakeAction.SCHEDULE_WAKE, outside.action)
    }

    @Test
    fun `high risk CAN_WAIT without deadline defers to reliable normal wake instead of waking immediately`() {
        val now = OffsetDateTime.parse("2026-12-16T08:08:00+08:00").toInstant()
        val plannedWake = OffsetDateTime.parse("2026-12-16T09:30:00+08:00").toInstant()
        val calc = WakeTimeCalculator(Clock.fixed(now, ZoneOffset.ofHours(8)))

        val result = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.HIGH,
                urgency = EventUrgency.CAN_WAIT,
                completionDeadlineAt = null,
                interventionDeadlineAt = null,
                estimatedDurationMaxMinutes = 30,
                reliableNormalWakeAt = plannedWake,
                config = WakeCalculationConfig(preparationMinutes = 15, safetyBufferMinutes = 15)
            )
        )

        assertEquals(WakeAction.DEFER_TO_SESSION_END, result.action)
        org.junit.Assert.assertTrue(result.highlightInBriefing)
        assertEquals(plannedWake, result.latestSafeWakeAt)
    }
}
