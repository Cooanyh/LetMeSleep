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
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.AppDndRuleStatus
import com.letmesleep.app.domain.model.CapabilityStatus
import com.letmesleep.app.domain.model.GuardReadinessState
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.domain.model.OverallHealth
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.session.GuardMode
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
        override suspend fun getSessionsSince(sinceMillis: Long): List<RestSessionEntity> =
            sessions.values.filter { it.startAtMillis >= sinceMillis }
        override suspend fun getLastEndedSession(): RestSessionEntity? = null
        override suspend fun getRecentEndedSessions(limit: Int): List<RestSessionEntity> = emptyList()
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { sessions.clear() }
        override suspend fun recordAiCallOutcome(
            sessionId: String,
            requests: Int,
            successes: Int,
            failures: Int,
            timeouts: Int,
            retries: Int,
            fallbacks: Int,
            promptTokens: Int?,
            completionTokens: Int?,
            totalTokens: Int?
        ) = Unit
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
        override suspend fun countGapsSince(sinceMillis: Long): Int =
            gaps.count { it.startAtMillis >= sinceMillis }
        override suspend fun deleteAll() { gaps.clear() }
    }

    private class FakeWakePlanDao : WakePlanDao {
        override suspend fun upsertPlan(plan: WakePlanEntity) = Unit
        override suspend fun upsertOutbox(op: OutboxOperationEntity) = Unit
        override suspend fun getPlanById(id: String): WakePlanEntity? = null
        override suspend fun getActivePlansForEvent(eventId: String): List<WakePlanEntity> = emptyList()
        override suspend fun getActivePlansForSession(sessionId: String): List<WakePlanEntity> = emptyList()
        override suspend fun getFiringPlansForSession(sessionId: String): List<WakePlanEntity> = emptyList()
        override suspend fun claimPlanForFiring(planId: String, expectedRevision: Int): Int = 0
        override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean = false
        override fun observePendingOutboxCount(): Flow<Int> = flowOf(0)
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
        override suspend fun findActiveEventsForSessionConversation(sessionId: String, conversationId: String): List<EventEntity> = emptyList()
        override suspend fun getEventById(id: String): EventEntity? = null
        override suspend fun getEvidenceMessagesForEvent(eventId: String): List<MessageEntity> = emptyList()
        override fun observeEventsForSession(sessionId: String): Flow<List<EventEntity>> = flowOf(emptyList())
        override suspend fun getEventsForSessionSync(sessionId: String): List<EventEntity> = emptyList()
        override suspend fun getEventsSince(sinceMillis: Long, limit: Int): List<EventEntity> = emptyList()
        override fun observeRecentEvents(): Flow<List<EventEntity>> = flowOf(emptyList())
        override fun observeRecentDecisions(): Flow<List<DecisionLogEntity>> = flowOf(emptyList())
        override fun observeDecisionsForSession(sessionId: String): Flow<List<DecisionLogEntity>> = flowOf(emptyList())
        override suspend fun getDecisionsForSessionSync(sessionId: String): List<DecisionLogEntity> = emptyList()
        override suspend fun getDecisionsSince(sinceMillis: Long): List<DecisionLogEntity> = emptyList()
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

    @Test
    fun `handleWakeAction cancels existing plans and skips scheduling when wake exceeds planned end`() = runTest {
        val active = RestSessionEntity(
            id = "s-real-wake",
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
        var scheduledCount = 0
        var cancelledCount = 0
        val existingPlan = WakePlanEntity(
            id = "p-old",
            sessionId = "s-real-wake",
            eventId = "ev-1",
            planType = "EVENT_WAKE",
            revision = 1,
            targetAtMillis = 8_000L,
            latestSafeWakeAtMillis = 8_000L,
            state = "SCHEDULED",
            alarmIdentity = "letmesleep://alarm/plan/p-old",
            title = "Old",
            reason = "Old"
        )
        val wakeDao = object : WakePlanDao {
            val plans = linkedMapOf("p-old" to existingPlan)
            val outbox = linkedMapOf<String, OutboxOperationEntity>()
            override suspend fun upsertPlan(plan: WakePlanEntity) { plans[plan.id] = plan }
            override suspend fun upsertOutbox(op: OutboxOperationEntity) { outbox[op.id] = op }
            override suspend fun getPlanById(id: String): WakePlanEntity? = plans[id]
            override suspend fun getActivePlansForEvent(eventId: String): List<WakePlanEntity> =
                plans.values.filter { it.eventId == eventId && it.state in setOf("PENDING", "SCHEDULED") }
            override suspend fun getActivePlansForSession(sessionId: String): List<WakePlanEntity> =
                plans.values.filter { it.sessionId == sessionId && it.state in setOf("PENDING", "SCHEDULED") }
            override suspend fun getFiringPlansForSession(sessionId: String): List<WakePlanEntity> =
                plans.values.filter { it.sessionId == sessionId && it.state == "FIRING" }
            override suspend fun claimPlanForFiring(planId: String, expectedRevision: Int): Int = 0
            override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean =
                outbox.values.any { it.state == "PENDING" && it.operation == operation && (it.payload == planId || it.payload.startsWith("$planId|")) }
            override fun observePendingOutboxCount(): Flow<Int> = flowOf(0)
            override fun observeActivePlans(): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
            override fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
            override suspend fun getPendingOutbox(): List<OutboxOperationEntity> =
                outbox.values.filter { it.state == "PENDING" }
            override suspend fun deleteAllPlans() { plans.clear() }
            override suspend fun deleteAllOutbox() { outbox.clear() }
        }
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity): ScheduleResult {
                scheduledCount++
                return ScheduleResult.Success
            }
            override suspend fun cancel(planId: String, alarmIdentity: String): ScheduleResult {
                cancelledCount++
                return ScheduleResult.Success
            }
        })
        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = FakeEventDao(),
            coverageGapDao = gapDao,
            outboxProcessor = outbox,
            dndController = dnd
        )

        manager.handleWakeAction(
            sessionId = "s-real-wake",
            guardMode = "REAL",
            eventId = "ev-1",
            revision = 2,
            action = com.letmesleep.app.domain.scheduling.WakeAction.SCHEDULE_WAKE,
            targetWakeAtMillis = 12_000L, // after plannedEndAtMillis=10_000L
            latestSafeWakeAtMillis = 12_000L,
            title = "Test",
            reason = "Late"
        )
        assertEquals(0, scheduledCount)
        assertEquals(1, cancelledCount)
        assertEquals("CANCELLED", wakeDao.plans["p-old"]?.state)
    }

    @Test
    fun `endActiveSession cancels remaining SESSION_END alarm and disables DND`() = runTest {
        val active = RestSessionEntity(
            id = "s-end",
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
        var cancelledCount = 0
        val sessionEndPlan = WakePlanEntity(
            id = "p-session-end",
            sessionId = "s-end",
            eventId = null,
            planType = "SESSION_END",
            revision = 1,
            targetAtMillis = 10_000L,
            latestSafeWakeAtMillis = 10_000L,
            state = "SCHEDULED",
            alarmIdentity = "letmesleep://alarm/plan/p-session-end",
            title = "起床",
            reason = "到点"
        )
        val wakeDao = object : WakePlanDao {
            val plans = linkedMapOf("p-session-end" to sessionEndPlan)
            val outbox = linkedMapOf<String, OutboxOperationEntity>()
            override suspend fun upsertPlan(plan: WakePlanEntity) { plans[plan.id] = plan }
            override suspend fun upsertOutbox(op: OutboxOperationEntity) { outbox[op.id] = op }
            override suspend fun getPlanById(id: String): WakePlanEntity? = plans[id]
            override suspend fun getActivePlansForEvent(eventId: String): List<WakePlanEntity> =
                plans.values.filter { it.eventId == eventId && it.state in setOf("PENDING", "SCHEDULED") }
            override suspend fun getActivePlansForSession(sessionId: String): List<WakePlanEntity> =
                plans.values.filter { it.sessionId == sessionId && it.state in setOf("PENDING", "SCHEDULED") }
            override suspend fun getFiringPlansForSession(sessionId: String): List<WakePlanEntity> =
                plans.values.filter { it.sessionId == sessionId && it.state == "FIRING" }
            override suspend fun claimPlanForFiring(planId: String, expectedRevision: Int): Int = 0
            override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean =
                outbox.values.any { it.state == "PENDING" && it.operation == operation && (it.payload == planId || it.payload.startsWith("$planId|")) }
            override fun observePendingOutboxCount(): Flow<Int> = flowOf(0)
            override fun observeActivePlans(): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
            override fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
            override suspend fun getPendingOutbox(): List<OutboxOperationEntity> =
                outbox.values.filter { it.state == "PENDING" }
            override suspend fun deleteAllPlans() { plans.clear() }
            override suspend fun deleteAllOutbox() { outbox.clear() }
        }
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(planId: String, alarmIdentity: String): ScheduleResult {
                cancelledCount++
                return ScheduleResult.Success
            }
        })
        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = FakeEventDao(),
            coverageGapDao = gapDao,
            outboxProcessor = outbox,
            dndController = dnd
        )

        val res = manager.endActiveSession()
        assertTrue(res.isSuccess)
        assertEquals(1, cancelledCount)
        assertEquals(1, dnd.disableCalls)
        assertEquals("CANCELLED", wakeDao.plans["p-session-end"]?.state)
        assertEquals("COMPLETED", sessionDao.sessions["s-end"]?.state)
    }

    @Test
    fun `startSession rejects REAL guard when readiness is READY (unverified) but allows SHADOW`() = runTest {
        val sessionDao = FakeRestSessionDao()
        val gapDao = FakeCoverageGapDao()
        val dnd = FakeDndController()
        val wakeDao = FakeWakePlanDao()
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        })
        val unverifiedHealth = SystemHealthSnapshot(
            notificationListenerState = ListenerConnectionState.CONNECTED,
            postNotifications = CapabilityStatus.GRANTED,
            exactAlarm = CapabilityStatus.GRANTED,
            fullScreenIntent = CapabilityStatus.GRANTED,
            dndPolicyAccess = CapabilityStatus.GRANTED,
            appOwnedDndRule = AppDndRuleStatus.DISABLED,
            alarmChannelReady = true,
            alarmChannelDetail = "ready",
            aiProviderStatus = AiProviderStatus.NOT_CONFIGURED,
            lastCapturedAtMillis = null,
            overallHealth = OverallHealth.DEGRADED,
            blockingReasons = listOf("尚未完成锁屏响铃真机核验"),
            alarmChannelBypassDnd = true,
            lockscreenAlarmVerified = false,
            dndAlarmVerified = false,
            readinessState = GuardReadinessState.READY
        )
        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = FakeEventDao(),
            coverageGapDao = gapDao,
            outboxProcessor = outbox,
            dndController = dnd,
            healthProvider = { unverifiedHealth }
        )

        val realAttempt = manager.startSession(RestMode.NAP, GuardMode.REAL, System.currentTimeMillis() + 600_000L)
        assertTrue(realAttempt.isFailure)

        val shadowAttempt = manager.startSession(RestMode.NAP, GuardMode.SHADOW, System.currentTimeMillis() + 600_000L)
        assertTrue(shadowAttempt.isSuccess)
    }

    @Test
    fun `handleWakeAction is idempotent for same eventId and revision`() = runTest {
        val active = RestSessionEntity(
            id = "s-idem",
            mode = "NIGHT",
            guardMode = "REAL",
            startAtMillis = 1_000L,
            plannedEndAtMillis = 100_000L,
            actualEndAtMillis = null,
            state = "ACTIVE",
            policySnapshotJson = "{}",
            health = "HEALTHY"
        )
        val sessionDao = FakeRestSessionDao(active)
        val gapDao = FakeCoverageGapDao()
        val dnd = FakeDndController()
        var scheduleCalls = 0
        val wakeDao = object : WakePlanDao {
            val plans = linkedMapOf<String, WakePlanEntity>()
            val outbox = linkedMapOf<String, OutboxOperationEntity>()
            override suspend fun upsertPlan(plan: WakePlanEntity) { plans[plan.id] = plan }
            override suspend fun upsertOutbox(op: OutboxOperationEntity) { outbox[op.id] = op }
            override suspend fun getPlanById(id: String): WakePlanEntity? = plans[id]
            override suspend fun getActivePlansForEvent(eventId: String): List<WakePlanEntity> =
                plans.values.filter { it.eventId == eventId && it.state in setOf("PENDING", "SCHEDULED") }
            override suspend fun getActivePlansForSession(sessionId: String): List<WakePlanEntity> =
                plans.values.filter { it.sessionId == sessionId && it.state in setOf("PENDING", "SCHEDULED") }
            override suspend fun getFiringPlansForSession(sessionId: String): List<WakePlanEntity> = emptyList()
            override suspend fun claimPlanForFiring(planId: String, expectedRevision: Int): Int = 0
            override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean =
                outbox.values.any { it.state == "PENDING" && it.operation == operation && (it.payload == planId || it.payload.startsWith("$planId|")) }
            override fun observePendingOutboxCount(): Flow<Int> = flowOf(0)
            override fun observeActivePlans(): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
            override fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
            override suspend fun getPendingOutbox(): List<OutboxOperationEntity> =
                outbox.values.filter { it.state == "PENDING" }
            override suspend fun deleteAllPlans() { plans.clear() }
            override suspend fun deleteAllOutbox() { outbox.clear() }
        }
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity): ScheduleResult {
                scheduleCalls++
                return ScheduleResult.Success
            }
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

        manager.handleWakeAction("s-idem", "REAL", "ev-1", 1, WakeAction.SCHEDULE_WAKE, 50_000L, 55_000L, "T", "R")
        manager.handleWakeAction("s-idem", "REAL", "ev-1", 1, WakeAction.SCHEDULE_WAKE, 50_000L, 55_000L, "T", "R")

        assertEquals(1, scheduleCalls)
        assertEquals(1, wakeDao.plans.size)
    }
}
