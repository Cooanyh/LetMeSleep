package com.letmesleep.app.data.alarm

import com.letmesleep.app.data.db.AlarmExecutionDao
import com.letmesleep.app.data.db.AlarmExecutionRecordEntity
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.diagnostics.DiagnosticReportExporter
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

        tracker.recordUserStopped("plan-1", 1, nowMillis = 105_000L)
        rec = dao.getLatestForPlan("plan-1", 1)!!
        assertEquals(AlarmExecutionTracker.STATUS_USER_ACKNOWLEDGED, rec.status)
        assertEquals(105_000L, rec.userStoppedAtMillis)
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
