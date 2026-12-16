package com.letmesleep.app.data.alarm

import com.letmesleep.app.data.db.AlarmExecutionDao
import com.letmesleep.app.data.db.AlarmExecutionRecordEntity
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.diagnostics.DiagnosticReportExporter
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmExecutionTrackerTest {

    private class FakeAlarmExecutionDao : AlarmExecutionDao {
        val records = linkedMapOf<String, AlarmExecutionRecordEntity>()
        override suspend fun upsert(record: AlarmExecutionRecordEntity) { records[record.id] = record }
        override suspend fun getLatestForPlan(planId: String, revision: Int): AlarmExecutionRecordEntity? =
            records.values.lastOrNull { it.planId == planId && it.revision == revision }
        override suspend fun getLatestByPlanId(planId: String): AlarmExecutionRecordEntity? =
            records.values.lastOrNull { it.planId == planId }
        override fun observeForSession(sessionId: String): Flow<List<AlarmExecutionRecordEntity>> =
            flowOf(records.values.filter { it.sessionId == sessionId })
        override suspend fun getForSessionSync(sessionId: String): List<AlarmExecutionRecordEntity> =
            records.values.filter { it.sessionId == sessionId }
        override fun observeRecent(limit: Int): Flow<List<AlarmExecutionRecordEntity>> =
            flowOf(records.values.take(limit))
        override suspend fun getRecent(limit: Int): List<AlarmExecutionRecordEntity> =
            records.values.take(limit)
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun trimToLimit(keepLimit: Int) = Unit
        override suspend fun deleteAll() { records.clear() }
    }

    @Test
    fun `tracks 4 distinct states and delay accurately while keeping unknown fields null`() = runTest {
        val dao = FakeAlarmExecutionDao()
        val tracker = AlarmExecutionTracker(dao)

        tracker.recordRegistered("s1", "plan-1", 1, "EVENT_WAKE", 100_000L, true, nowMillis = 90_000L)
        var rec = dao.getLatestForPlan("plan-1", 1)!!
        assertEquals(AlarmExecutionTracker.STATUS_REGISTERED, rec.status)
        assertNull(rec.callbackArrivedAtMillis)
        assertEquals("UNKNOWN", rec.screenStateAtTrigger)

        tracker.recordSystemTriggered("plan-1", 1, screenInteractive = false, nowMillis = 101_500L)
        rec = dao.getLatestForPlan("plan-1", 1)!!
        assertEquals(AlarmExecutionTracker.STATUS_SYSTEM_TRIGGERED, rec.status)
        assertEquals(1_500L, rec.actualDelayMillis)
        assertEquals("NON_INTERACTIVE", rec.screenStateAtTrigger)

        tracker.recordAudioStarted("plan-1", 1, nowMillis = 101_700L)
        rec = dao.getLatestForPlan("plan-1", 1)!!
        assertEquals(AlarmExecutionTracker.STATUS_AUDIO_PLAYED, rec.status)
        assertEquals(101_700L, rec.audioStartedAtMillis)
        assertEquals(true, rec.observableAudioStarted)

        tracker.recordUserStopped("plan-1", 1, nowMillis = 105_000L)
        rec = dao.getLatestForPlan("plan-1", 1)!!
        assertEquals(AlarmExecutionTracker.STATUS_USER_ACKNOWLEDGED, rec.status)
        assertEquals(105_000L, rec.userStoppedAtMillis)
    }

    @Test
    fun `concurrent callbacks preserve all timestamps and maintain unique plan-revision record`() = runTest {
        val dao = FakeAlarmExecutionDao()
        val tracker = AlarmExecutionTracker(dao)

        tracker.recordRegistered("s1", "plan-conc", 2, "EVENT_WAKE", 50_000L, true, nowMillis = 10_000L)

        coroutineScope {
            launch { tracker.recordSystemTriggered("plan-conc", 2, screenInteractive = false, nowMillis = 50_100L) }
            launch { tracker.recordForegroundServiceStarted("plan-conc", 2, nowMillis = 50_120L) }
            launch { tracker.recordAudioStarted("plan-conc", 2, nowMillis = 50_150L) }
            launch { tracker.recordRingingActivityShown("plan-conc", 2, nowMillis = 50_200L) }
        }

        assertEquals(1, dao.records.size)
        val rec = dao.getLatestForPlan("plan-conc", 2)!!
        assertNotNull(rec.scheduledAtMillis)
        assertEquals(50_100L, rec.callbackArrivedAtMillis)
        assertEquals(50_120L, rec.foregroundServiceStartedAtMillis)
        assertEquals(50_150L, rec.audioStartedAtMillis)
        assertEquals(50_200L, rec.ringingActivityShownAtMillis)
        assertEquals(AlarmExecutionTracker.STATUS_AUDIO_PLAYED, rec.status)
    }

    @Test
    fun `audio failure cannot be overwritten as AUDIO_PLAYED by subsequent UI display`() = runTest {
        val dao = FakeAlarmExecutionDao()
        val tracker = AlarmExecutionTracker(dao)

        tracker.recordRegistered("s1", "plan-fail", 1, "EVENT_WAKE", 50_000L, true, nowMillis = 10_000L)
        tracker.recordSystemTriggered("plan-fail", 1, screenInteractive = false, nowMillis = 50_100L)
        tracker.recordAudioFailed("plan-fail", 1, "MediaPlayer:IOException 13800138000", nowMillis = 50_130L)
        tracker.recordRingingActivityShown("plan-fail", 1, nowMillis = 50_200L)

        val rec = dao.getLatestForPlan("plan-fail", 1)!!
        assertEquals(AlarmExecutionTracker.STATUS_SYSTEM_TRIGGERED, rec.status)
        assertNull(rec.audioStartedAtMillis)
        assertEquals(false, rec.observableAudioStarted)
        assertNotNull(rec.audioFailureReason)
        assertFalse(rec.audioFailureReason!!.contains("13800138000"))
        assertEquals(50_200L, rec.ringingActivityShownAtMillis)
    }

    @Test
    fun `late callbacks after user stopped fill missing evidence without reverting terminal status`() = runTest {
        val dao = FakeAlarmExecutionDao()
        val tracker = AlarmExecutionTracker(dao)

        tracker.recordRegistered("s1", "plan-ooo", 1, "EVENT_WAKE", 50_000L, true, nowMillis = 10_000L)
        tracker.recordSystemTriggered("plan-ooo", 1, screenInteractive = false, nowMillis = 50_100L)
        tracker.recordUserStopped("plan-ooo", 1, nowMillis = 51_000L)

        // Late callbacks arrive out of order after user already stopped
        tracker.recordForegroundServiceStarted("plan-ooo", 1, nowMillis = 50_120L)
        tracker.recordAudioStarted("plan-ooo", 1, nowMillis = 50_150L)
        tracker.recordRingingActivityShown("plan-ooo", 1, nowMillis = 50_200L)
        tracker.recordTerminated("plan-ooo", 1, AlarmExecutionTracker.STATUS_EXPIRED, "stale cleanup", nowMillis = 52_000L)

        val rec = dao.getLatestForPlan("plan-ooo", 1)!!
        assertEquals(AlarmExecutionTracker.STATUS_USER_ACKNOWLEDGED, rec.status)
        assertEquals(50_120L, rec.foregroundServiceStartedAtMillis)
        assertEquals(50_150L, rec.audioStartedAtMillis)
        assertEquals(50_200L, rec.ringingActivityShownAtMillis)
        assertEquals(51_000L, rec.userStoppedAtMillis)
    }

    @Test
    fun `duplicate system triggers preserve first arrival time and single record`() = runTest {
        val dao = FakeAlarmExecutionDao()
        val tracker = AlarmExecutionTracker(dao)

        tracker.recordRegistered("s1", "plan-dup", 1, "EVENT_WAKE", 50_000L, true, nowMillis = 10_000L)
        tracker.recordSystemTriggered("plan-dup", 1, screenInteractive = false, nowMillis = 50_050L)
        tracker.recordSystemTriggered("plan-dup", 1, screenInteractive = true, nowMillis = 50_500L)

        assertEquals(1, dao.records.size)
        val rec = dao.getLatestForPlan("plan-dup", 1)!!
        assertEquals(50_050L, rec.callbackArrivedAtMillis)
        assertEquals(50L, rec.actualDelayMillis)
        assertEquals("NON_INTERACTIVE", rec.screenStateAtTrigger)
    }

    @Test
    fun `diagnostic report contains no sensitive keys or message content`() {
        val report = DiagnosticReportExporter.buildReport(
            health = SystemHealthSnapshot.placeholder(),
            executions = listOf(
                AlarmExecutionRecordEntity(
                    id = "r1",
                    sessionId = "s1",
                    planId = "plan-12345678",
                    revision = 1,
                    planType = "EVENT_WAKE",
                    createdAtMillis = 1000L,
                    targetAtMillis = 2000L,
                    status = "REGISTERED",
                    updatedAtMillis = 1000L
                )
            ),
            gaps = listOf(
                CoverageGapEntity("g1", "s1", 1000L, null, "NLS disconnected", "HIGH")
            ),
            nowMillis = 5000L
        )
        val encoded = Json.encodeToString(report)
        assertFalse(encoded.contains("sk-"))
        assertFalse(encoded.contains("apiKey", ignoreCase = true))
    }
}
