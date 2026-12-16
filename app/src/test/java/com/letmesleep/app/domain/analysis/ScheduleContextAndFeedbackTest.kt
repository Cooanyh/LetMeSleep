package com.letmesleep.app.domain.analysis

import com.letmesleep.app.data.feedback.FeedbackReasonCode
import com.letmesleep.app.data.feedback.FeedbackSuggestionActionLog
import com.letmesleep.app.data.feedback.SuggestionDecisionState
import com.letmesleep.app.data.feedback.WakeFeedbackRecord
import com.letmesleep.app.data.feedback.WakeFeedbackType
import com.letmesleep.app.domain.policy.FeedbackRuleSuggestionEngine
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RuleSuggestionKind
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.domain.scheduling.WakeCalculationInput
import com.letmesleep.app.domain.scheduling.WakeTimeCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneOffset

class ScheduleContextAndFeedbackTest {

    @Test
    fun `ScheduleContextBuilder exports only today and tomorrow and respects disable flag`() {
        val wednesday = OffsetDateTime.parse("2026-12-16T22:00:00+08:00") // 2026-12-16 is Wednesday (3)
        val profile = UserProfileContext(
            aliases = "小陈",
            locations = "南校区3号楼",
            enableScheduleInAi = true,
            workdays = listOf(1, 2, 3, 4, 5),
            normalWakeTime = "07:30",
            morningPrepMinutes = 15,
            commuteMinutes = 20,
            weeklySchedule = listOf(
                ScheduleSlot("s1", dayOfWeek = 1, startTime = "08:00", endTime = "09:40", label = "周一高数"),
                ScheduleSlot("s2", dayOfWeek = 3, startTime = "14:00", endTime = "15:40", label = "周三实验课"),
                ScheduleSlot("s3", dayOfWeek = 4, startTime = "10:00", endTime = "11:40", label = "周四数据结构")
            ),
            specialExceptions = listOf(
                SpecialDateException("e1", dateIso = "2026-12-17", isDayOff = true, note = "校庆停课")
            )
        )

        val summary = ScheduleContextBuilder.buildMinimalSummary(profile, wednesday)!!
        assertTrue(summary.contains("周三实验课"))
        assertTrue(summary.contains("校庆停课"))
        assertFalse("Full weekly timetable must not leak Monday class", summary.contains("周一高数"))

        val cloudProfile = ScheduleContextBuilder.sanitizeProfileForCloud(profile, includeSchedule = false)
        assertTrue(cloudProfile.weeklySchedule.isEmpty())
        assertTrue(cloudProfile.specialExceptions.isEmpty())
        assertEquals("", cloudProfile.locations)
        assertTrue(cloudProfile.workdays.isEmpty())
        assertEquals("", cloudProfile.normalWakeTime)
        assertEquals(0, cloudProfile.morningPrepMinutes)
        assertEquals(0, cloudProfile.commuteMinutes)
        assertFalse(cloudProfile.enableScheduleInAi)

        val disabled = ScheduleContextBuilder.buildMinimalSummary(profile.copy(enableScheduleInAi = false), wednesday)
        assertNull(disabled)
    }

    @Test
    fun `WakeTimeCalculator deducts commute only once for physical attendance without double-deducting prep`() {
        val now = OffsetDateTime.parse("2026-12-16T02:00:00+08:00").toInstant()
        val calc = WakeTimeCalculator(Clock.fixed(now, ZoneOffset.ofHours(8)))

        // 07:30 class, D=07:30, P=10, W=15, commute=20, B=15 => S = 07:30 - 60 = 06:30
        val travelRes = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = OffsetDateTime.parse("2026-12-16T07:30:00+08:00"),
                interventionDeadlineAt = null,
                estimatedDurationMaxMinutes = 10,
                reliableNormalWakeAt = OffsetDateTime.parse("2026-12-16T08:00:00+08:00").toInstant(),
                config = WakeCalculationConfig(preparationMinutes = 15, safetyBufferMinutes = 15, commuteMinutes = 20),
                requiresTravel = true
            )
        )
        assertEquals(WakeAction.SCHEDULE_WAKE, travelRes.action)
        assertEquals(OffsetDateTime.parse("2026-12-16T06:30:00+08:00").toInstant(), travelRes.targetWakeAt)

        // Online submission: commute NOT deducted => S = 07:30 - (10+15+15) = 06:50
        val onlineRes = calc.calculate(
            WakeCalculationInput(
                requiresUser = TriState.YES,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = OffsetDateTime.parse("2026-12-16T07:30:00+08:00"),
                interventionDeadlineAt = null,
                estimatedDurationMaxMinutes = 10,
                reliableNormalWakeAt = OffsetDateTime.parse("2026-12-16T08:00:00+08:00").toInstant(),
                config = WakeCalculationConfig(preparationMinutes = 15, safetyBufferMinutes = 15, commuteMinutes = 20),
                requiresTravel = false
            )
        )
        assertEquals(OffsetDateTime.parse("2026-12-16T06:50:00+08:00").toInstant(), onlineRes.targetWakeAt)
    }

    @Test
    fun `FeedbackRuleSuggestionEngine never triggers on 1 false wake and supports accept-reject-revert`() {
        val singleFalse = listOf(
            WakeFeedbackRecord("e1", "conv-class", WakeFeedbackType.FALSE_WAKE, 1000L, FeedbackReasonCode.ROUTINE_CLASS_REMINDER)
        )
        assertTrue(FeedbackRuleSuggestionEngine.generateSuggestions(singleFalse, emptyList()).isEmpty())

        val repeatedFalse = listOf(
            WakeFeedbackRecord("e1", "conv-class", WakeFeedbackType.FALSE_WAKE, 1000L, FeedbackReasonCode.ROUTINE_CLASS_REMINDER),
            WakeFeedbackRecord("e2", "conv-class", WakeFeedbackType.FALSE_WAKE, 2000L, FeedbackReasonCode.ROUTINE_CLASS_REMINDER)
        )
        val suggestions = FeedbackRuleSuggestionEngine.generateSuggestions(
            records = repeatedFalse,
            actionLogs = emptyList(),
            conversationNames = mapOf("conv-class" to "课程群")
        )
        assertEquals(1, suggestions.size)
        val s = suggestions.first()
        assertEquals(RuleSuggestionKind.LOWER_TO_LOW_ATTENTION, s.kind)
        assertEquals(PolicyStrategy.LOW_ATTENTION, s.targetStrategy)

        // Rejected suggestion is hidden
        val afterReject = FeedbackRuleSuggestionEngine.generateSuggestions(
            records = repeatedFalse,
            actionLogs = listOf(
                FeedbackSuggestionActionLog(s.suggestionId, "conv-class", SuggestionDecisionState.REJECTED, "LOW_ATTENTION", updatedAtMillis = 3000L)
            )
        )
        assertTrue(afterReject.isEmpty())

        // Reverted suggestion shows reverted label
        val afterRevert = FeedbackRuleSuggestionEngine.generateSuggestions(
            records = repeatedFalse,
            actionLogs = listOf(
                FeedbackSuggestionActionLog(s.suggestionId, "conv-class", SuggestionDecisionState.REVERTED, "LOW_ATTENTION", updatedAtMillis = 4000L)
            )
        )
        assertEquals("已撤销", afterRevert.first().statusLabel)
    }
}
