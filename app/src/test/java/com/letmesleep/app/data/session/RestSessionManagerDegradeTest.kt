package com.letmesleep.app.data.session

import com.letmesleep.app.data.alarm.OutboxProcessor
import com.letmesleep.app.data.alarm.ScheduleResult
import com.letmesleep.app.data.alarm.WakeScheduler
import com.letmesleep.app.data.db.CoverageGapDao
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.EventDao
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.EventEvidenceEntity
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.MessageEntity
import com.letmesleep.app.data.db.OutboxOperationEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.db.WakePlanDao
import com.letmesleep.app.data.db.WakePlanEntity
import com.letmesleep.app.data.dnd.DndController
import com.letmesleep.app.data.dnd.DndResult
import com.letmesleep.app.domain.model.AppDndRuleStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestSessionManagerDegradeTest {

    private class FakeRestSessionDao(initial: RestSessionEntity? = null) : RestSessionDao {
        val sessions = linkedMapOf<String, RestSessionEntity>().apply {
            if (initial != null) put(initial.id, initial)
        }
        override suspend fun upsert(session: RestSessionEntity) { sessions[session.id] = session }
        override fun observeActiveSession(): Flow<RestSessionEntity?> = flowOf(sessions.values.lastOrNull())
        override suspend fun getActiveSession(): RestSessionEntity? =
            sessions.values.lastOrNull { it.state in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING") }
        override fun observeLatestSession(): Flow<RestSessionEntity?> = flowOf(sessions.values.lastOrNull())
        override fun observeRecentSessions(limit: Int): Flow<List<RestSessionEntity>> = flowOf(sessions.values.toList())
        override suspend fun getById(id: String): RestSessionEntity? = sessions[id]
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { sessions.clear() }
    }

    private class FakeCoverageGapDao : CoverageGapDao {
        val gaps = mutableListOf<CoverageGapEntity>()
        override suspend fun insert(gap: CoverageGapEntity) { gaps.add(gap) }
        override fun observeRecent(): Flow<List<CoverageGapEntity>> = flowOf(gaps)
        override fun observeForSession(sessionId: String): Flow<List<CoverageGapEntity>> =
            flowOf(gaps.filter { it.sessionId == sessionId })
        override suspend fun closeOpenGaps(endAtMillis: Long) {
            gaps.replaceAll { if (it.endAtMillis == null) it.copy(endAtMillis = endAtMillis) else it }
        }
        override suspend fun deleteAll() { gaps.clear() }
    }

    private class FakeWakePlanDao : WakePlanDao {
        override suspend fun upsertPlan(plan: WakePlanEntity) = Unit
        override suspend fun upsertOutbox(op: OutboxOperationEntity) = Unit
        override suspend fun getPlanById(id: String): WakePlanEntity? = null
        override suspend fun getActivePlansForEvent(eventId: String): List<WakePlanEntity> = emptyList()
        override suspend fun getActivePlansForSession(sessionId: String): List<WakePlanEntity> = emptyList()
        override fun observeActivePlans(): Flow<List<WakePlanEntity>> = flowOf(emptyList())
        override fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>> = flowOf(emptyList())
        override suspend fun getPendingOutbox(): List<OutboxOperationEntity> = emptyList()
        override suspend fun deleteAllPlans() = Unit
        override suspend fun deleteAllOutbox() = Unit
    }

    private class FakeEventDao : EventDao {
        override suspend fun upsertEvent(event: EventEntity) = Unit
        override suspend fun insertEvidence(evidence: EventEvidenceEntity) = Unit
        override suspend fun insertDecisionLog(log: DecisionLogEntity) = Unit
        override suspend fun findActiveEventForConversation(conversationId: String): EventEntity? = null
        override suspend fun findActiveEventForSessionConversation(sessionId: String, conversationId: String): EventEntity? = null
        override suspend fun getEventById(id: String): EventEntity? = null
        override suspend fun getEvidenceMessagesForEvent(eventId: String): List<MessageEntity> = emptyList()
        override fun observeEventsForSession(sessionId: String): Flow<List<EventEntity>> = flowOf(emptyList())
        override fun observeRecentEvents(): Flow<List<EventEntity>> = flowOf(emptyList())
        override fun observeRecentDecisions(): Flow<List<DecisionLogEntity>> = flowOf(emptyList())
        override fun observeDecisionsForSession(sessionId: String): Flow<List<DecisionLogEntity>> = flowOf(emptyList())
        override suspend fun deleteDecisionsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteEventsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAllDecisions() = Unit
        override suspend fun deleteAllEvidences() = Unit
        override suspend fun deleteAllEvents() = Unit
    }

    private class FakeDndController : DndController {
        var disableCalls = 0
        private val _status = MutableStateFlow(AppDndRuleStatus.ENABLED)
        override val ruleStatus: StateFlow<AppDndRuleStatus> = _status
        override suspend fun enableOwnRule(sessionId: String): DndResult = DndResult.Success("r1")
        override suspend fun disableOwnRule(): DndResult {
            disableCalls++
            _status.value = AppDndRuleStatus.DISABLED
            return DndResult.Success("r1")
        }
        override fun inspectStatus(): AppDndRuleStatus = _status.value
    }

    @Test
    fun `listener disconnect during REAL session disables DND, degrades session, and records 1 gap`() = runTest {
        val active = RestSessionEntity(
            id = "s-real",
            mode = "NIGHT",
            guardMode = "REAL",
            startAtMillis = 1_000L,
            plannedEndAtMillis = 10_000L,
            actualEndAtMillis = null,
            state = "ACTIVE",
            policySnapshotJson = "{}",
            health = "HEALTHY"
        )
        val sessionDao = FakeRestSessionDao(active)
        val gapDao = FakeCoverageGapDao()
        val dnd = FakeDndController()
        val wakeDao = FakeWakePlanDao()
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        })

        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = FakeEventDao(),
            coverageGapDao = gapDao,
            outboxProcessor = outbox,
            dndController = dnd
        )

        val degraded = manager.handleListenerDisconnected()
        assertTrue(degraded)
        assertEquals(1, dnd.disableCalls)
        assertEquals("DEGRADED", sessionDao.sessions["s-real"]?.state)
        assertEquals("DEGRADED", sessionDao.sessions["s-real"]?.health)
        assertEquals(1, gapDao.gaps.size)
    }

    @Test
    fun `degrade during SHADOW session does not touch DND`() = runTest {
        val active = RestSessionEntity(
            id = "s-shadow",
            mode = "NAP",
            guardMode = "SHADOW",
            startAtMillis = 1_000L,
            plannedEndAtMillis = 10_000L,
            actualEndAtMillis = null,
            state = "ACTIVE",
            policySnapshotJson = "{}",
            health = "HEALTHY"
        )
        val sessionDao = FakeRestSessionDao(active)
        val gapDao = FakeCoverageGapDao()
        val dnd = FakeDndController()
        val wakeDao = FakeWakePlanDao()
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(plan: String, alarmIdentity: String) = ScheduleResult.Success
        })

        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = FakeEventDao(),
            coverageGapDao = gapDao,
            outboxProcessor = outbox,
            dndController = dnd
        )

        manager.markSessionDegraded("test")
        assertEquals(0, dnd.disableCalls)
        assertEquals("DEGRADED", sessionDao.sessions["s-shadow"]?.state)
        assertEquals(1, gapDao.gaps.size)
    }

    @Test
    fun `handleListenerDisconnected returns false when no active session`() = runTest {
        val sessionDao = FakeRestSessionDao(null)
        val gapDao = FakeCoverageGapDao()
        val dnd = FakeDndController()
        val wakeDao = FakeWakePlanDao()
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        })
        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = FakeEventDao(),
            coverageGapDao = gapDao,
            outboxProcessor = outbox,
            dndController = dnd
        )

        assertFalse(manager.handleListenerDisconnected())
        assertEquals(0, dnd.disableCalls)
        assertEquals(0, gapDao.gaps.size)
    }
}
