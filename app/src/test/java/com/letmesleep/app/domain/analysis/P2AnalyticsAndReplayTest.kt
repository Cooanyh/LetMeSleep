package com.letmesleep.app.domain.analysis

import com.letmesleep.app.data.analysis.AnalysisQueueSnapshot
import com.letmesleep.app.data.db.AlarmExecutionRecordEntity
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.feedback.WakeFeedbackRecord
import com.letmesleep.app.data.feedback.WakeFeedbackType
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.scheduling.WakeAction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class P2AnalyticsAndReplayTest {

    @Test
    fun `HistoricalSessionReplayer returns insufficientData when session has no events or decisions`() = runTest {
        val emptySess = RestSessionEntity("s-empty", "NIGHT", "SHADOW", 1000L, 5000L, 5000L, "COMPLETED", "{}", "HEALTHY")
        val report = HistoricalSessionReplayer.replay(
            session = emptySess,
            events = emptyList(),
            decisions = emptyList(),
            params = ReplaySimulationParams()
        )
        assertFalse(report.sufficientData)
        assertTrue(report.items.isEmpty())
    }

    @Test
    fun `HistoricalSessionReplayer simulates strategy change locally and computes bounded sleep gain`() = runTest {
        val start = OffsetDateTime.parse("2026-12-16T01:00:00+08:00")
        val plannedEnd = OffsetDateTime.parse("2026-12-16T07:30:00+08:00")
        val dl = OffsetDateTime.parse("2026-12-16T07:00:00+08:00")

        val sess = RestSessionEntity(
            id = "s-hist",
            mode = "NIGHT",
            guardMode = "REAL",
            startAtMillis = start.toInstant().toEpochMilli(),
            plannedEndAtMillis = plannedEnd.toInstant().toEpochMilli(),
            actualEndAtMillis = plannedEnd.toInstant().toEpochMilli(),
            state = "COMPLETED",
            policySnapshotJson = "{}",
            health = "HEALTHY"
        )
        val ev = EventEntity(
            id = "ev-1",
            sessionId = "s-hist",
            conversationId = "c-1",
            title = "常规通知",
            status = "OPEN",
            risk = "MEDIUM",
            urgency = "TIME_BOUND",
            completionDeadlineAtIso = dl.toString(),
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = 20,
            revision = 1,
            requiresUser = "YES",
            reason = "常规通知",
            updatedAtMillis = start.plusHours(1).toInstant().toEpochMilli()
        )
        val histTarget = start.plusHours(2).toInstant().toEpochMilli() // 03:00 early wake
        val dec = DecisionLogEntity(
            id = "d-1",
            requestId = "r-1",
            sessionId = "s-hist",
            eventId = "ev-1",
            eventRevision = 1,
            model = "gpt-4o-mini",
            outcome = "WAKE_IMMEDIATE",
            reason = "提前唤醒",
            validationStatus = "VALID",
            action = "WAKE_IMMEDIATE",
            targetWakeAtMillis = histTarget,
            createdAtMillis = start.plusHours(2).toInstant().toEpochMilli()
        )

        val report = HistoricalSessionReplayer.replay(
            session = sess,
            events = listOf(ev),
            decisions = listOf(dec),
            params = ReplaySimulationParams(
                strategy = PolicyStrategy.SMART,
                sensitivityPreset = "BALANCED",
                preparationMinutes = 15,
                safetyBufferMinutes = 15,
                allowCloudReanalysis = false
            )
        )
        assertTrue(report.sufficientData)
        assertFalse(report.usedCloudReanalysis)
        assertEquals(1, report.items.size)
        val item = report.items.first()
        // Safe wake = 07:00 - 20 - 15 - 15 = 06:10 (vs historical 03:00 -> +190 min sleep gain!)
        assertEquals(WakeAction.SCHEDULE_WAKE, item.simulatedAction)
        assertEquals(190L, item.theoreticalSleepGainMinutes)
        assertEquals(190L, report.totalTheoreticalSleepGainMinutes)
    }

    @Test
    fun `GuardHealthReportBuilder distinguishes effective wakes and keeps honest disclaimers`() {
        val sess = RestSessionEntity(
            id = "s-1",
            mode = "NIGHT",
            guardMode = "REAL",
            startAtMillis = 100_000L,
            plannedEndAtMillis = 400_000L,
            actualEndAtMillis = 400_000L,
            state = "COMPLETED",
            policySnapshotJson = "{}",
            health = "HEALTHY",
            watchIntentSnapshot = "等张老师通知",
            aiRequestCount = 4,
            aiSuccessCount = 3,
            aiFailureCount = 1,
            aiFallbackCount = 1
        )
        val execs = listOf(
            AlarmExecutionRecordEntity("a1", "s-1", "p1", 1, "EVENT_WAKE", 200_000L, 250_000L, actualDelayMillis = 120L, status = "USER_ACKNOWLEDGED", updatedAtMillis = 250_500L),
            AlarmExecutionRecordEntity("a2", "s-1", "p2", 1, "EVENT_WAKE", 210_000L, 260_000L, actualDelayMillis = 80L, status = "REGISTERED", updatedAtMillis = 210_000L)
        )
        val report = GuardHealthReportBuilder.build(
            session = sess,
            capturedMessageCount = 12,
            events = listOf(EventEntity("e1", "s-1", "c1", "T", "OPEN", "MEDIUM", "CAN_WAIT", null, null, null, 1, "YES", "r", 200_000L)),
            decisions = emptyList(),
            gaps = listOf(CoverageGapEntity("g1", "s-1", 150_000L, 160_000L, "gap", "MEDIUM")),
            alarmExecutions = execs,
            queueSnapshot = AnalysisQueueSnapshot(backlogCount = 2),
            feedbackRecords = listOf(WakeFeedbackRecord("e1", "c1", WakeFeedbackType.FALSE_WAKE, 300_000L)),
            pendingFollowUpCount = 1
        )
        assertEquals(300_000L, report.totalGuardDurationMillis)
        assertEquals(12, report.capturedMessageCount)
        assertEquals(1, report.effectiveWakeCount) // Only a1 reached USER_ACKNOWLEDGED
        assertEquals(100L, report.avgAlarmDelayMillis)
        assertEquals(120L, report.maxAlarmDelayMillis)
        assertEquals(1, report.confirmedFalseWakeCount)
        assertTrue(report.unmatchedWatchIntent)
        assertEquals(1, report.pendingFollowUpCount)
        assertTrue(report.zeroGapsDisclaimer.isNotBlank())
        assertTrue(report.alarmAudioDisclaimer.isNotBlank())
    }

    @Test
    fun `AiQualityDashboardCalculator computes P95 latency, missing tokens as null, and optional pricing only when configured`() {
        val now = 1_000_000_000L
        val sess = RestSessionEntity(
            id = "s-ai",
            mode = "NIGHT",
            guardMode = "SHADOW",
            startAtMillis = now - 10_000L,
            plannedEndAtMillis = now,
            actualEndAtMillis = now,
            state = "COMPLETED",
            policySnapshotJson = "{}",
            health = "HEALTHY",
            aiRequestCount = 20,
            aiSuccessCount = 18,
            aiFailureCount = 2,
            aiTimeoutCount = 1,
            aiRetryCount = 3,
            aiFallbackCount = 2,
            aiPromptTokens = null,
            aiCompletionTokens = null,
            aiTotalTokens = null
        )
        val decs = (1..20).map { idx ->
            DecisionLogEntity(
                id = "d-$idx",
                requestId = "req-$idx",
                sessionId = "s-ai",
                eventId = "e-$idx",
                eventRevision = 1,
                model = "m",
                outcome = "IGNORE_TO_SUMMARY",
                reason = "r",
                validationStatus = if (idx == 20) "INVALID_CROSS_FIELD" else "VALID",
                action = "IGNORE_TO_SUMMARY",
                targetWakeAtMillis = null,
                createdAtMillis = now - 5_000L + idx,
                latencyMillis = idx * 100L,
                isRateLimited429 = idx == 19,
                isTimeout = idx == 18,
                isStructuredFailure = idx == 20
            )
        }

        val noPrice = AiQualityDashboardCalculator.calculate(
            currentSession = sess,
            recentSessions = listOf(sess),
            recentDecisions = decs,
            nowMillis = now
        )
        val m = noPrice.currentSession!!
        assertEquals(20, m.totalCalls)
        assertEquals(90, m.successRatePercent)
        assertEquals(1, m.rateLimit429Count)
        assertEquals(1, m.timeoutCount)
        assertEquals(1, m.structuredFailureCount)
        assertEquals(1900L, m.p95LatencyMillis) // 95th percentile of 100..2000 is 1900
        assertNull(m.totalTokens)
        assertNull(m.estimatedCost)

        val priced = AiQualityDashboardCalculator.calculate(
            currentSession = sess.copy(aiPromptTokens = 1_000_000, aiCompletionTokens = 500_000, aiTotalTokens = 1_500_000),
            recentSessions = listOf(sess.copy(aiPromptTokens = 1_000_000, aiCompletionTokens = 500_000, aiTotalTokens = 1_500_000)),
            recentDecisions = decs,
            inputPricePerMillion = 2.0,
            outputPricePerMillion = 6.0,
            nowMillis = now
        )
        assertEquals(5.0, priced.currentSession?.estimatedCost ?: -1.0, 0.0001)
    }

    @Test
    fun `HistoricalSessionReplayer never sends blocked conversations to cloud AI`() = runTest {
        val start = OffsetDateTime.parse("2026-12-16T00:00:00+08:00")
        val end = OffsetDateTime.parse("2026-12-16T08:00:00+08:00")
        val sess = RestSessionEntity(
            id = "s-block-1",
            mode = "NIGHT",
            guardMode = "REAL",
            startAtMillis = start.toInstant().toEpochMilli(),
            plannedEndAtMillis = end.toInstant().toEpochMilli(),
            actualEndAtMillis = end.toInstant().toEpochMilli(),
            state = "COMPLETED",
            policySnapshotJson = "{}",
            health = "HEALTHY"
        )
        val blockedEv = EventEntity(
            id = "ev-blocked",
            sessionId = "s-block-1",
            conversationId = "conv-blocked",
            title = "私密会话",
            status = "OPEN",
            risk = "MEDIUM",
            urgency = "CAN_WAIT",
            completionDeadlineAtIso = null,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = 10,
            revision = 1,
            requiresUser = "UNKNOWN",
            reason = "local",
            updatedAtMillis = start.plusHours(1).toInstant().toEpochMilli()
        )
        val calledConvLabels = mutableListOf<String>()
        val spyAi = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                calledConvLabels.add(request.conversationLabel)
                return AiCallResult.Failure("not_expected")
            }
            override suspend fun testConnection(): Result<String> = Result.success("ok")
        }
        val report = HistoricalSessionReplayer.replay(
            session = sess,
            events = listOf(blockedEv),
            decisions = emptyList(),
            evidenceByEventId = mapOf(
                "ev-blocked" to listOf(ContextMessageSnippet("m1", "隐私联系人", "明早见", start.plusHours(1).toString()))
            ),
            params = ReplaySimulationParams(
                allowCloudReanalysis = true,
                blockedConversationIds = setOf("conv-blocked")
            ),
            aiProvider = spyAi
        )
        assertTrue(calledConvLabels.isEmpty())
        assertFalse(report.usedCloudReanalysis)
    }
}
