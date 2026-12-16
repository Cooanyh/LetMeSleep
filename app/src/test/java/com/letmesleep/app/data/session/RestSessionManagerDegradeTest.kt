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
        override suspend fun getNonTerminalSession(): RestSessionEntity? =
            sessions.values.lastOrNull { it.state in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING", "ENDING") }
        override suspend fun updatePlannedEndIfActive(sessionId: String, newEndMillis: Long): Int {
            val s = sessions[sessionId] ?: return 0
            if (s.state == "ACTIVE") {
                sessions[sessionId] = s.copy(plannedEndAtMillis = newEndMillis)
                return 1
            }
            return 0
        }
        override fun observeLatestSession(): Flow<RestSessionEntity?> = flowOf(sessions.values.lastOrNull())
        override fun observeRecentSessions(limit: Int): Flow<List<RestSessionEntity>> = flowOf(sessions.values.toList())
        override suspend fun getById(id: String): RestSessionEntity? = sessions[id]
        override suspend fun getSessionsSince(sinceMillis: Long): List<RestSessionEntity> =
            sessions.values.filter { it.startAtMillis >= sinceMillis }
        override suspend fun getLastEndedSession(): RestSessionEntity? = null
        override suspend fun getRecentEndedSessions(limit: Int): List<RestSessionEntity> = emptyList()
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { sessions.clear() }
        override suspend fun tryReserveAiCallBudget(sessionId: String, maxCalls: Int): Int = 1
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
        override fun observeUnresolved(): Flow<List<CoverageGapEntity>> =
            flowOf(gaps.filter { it.endAtMillis == null })
        override fun observeForSession(sessionId: String): Flow<List<CoverageGapEntity>> =
            flowOf(gaps.filter { it.sessionId == sessionId })
        override suspend fun getForSessionSync(sessionId: String): List<CoverageGapEntity> =
            gaps.filter { it.sessionId == sessionId }
        override suspend fun closeOpenGaps(endAtMillis: Long) {
            gaps.replaceAll { if (it.endAtMillis == null) it.copy(endAtMillis = endAtMillis) else it }
        }
        override suspend fun countGapsSince(sinceMillis: Long): Int =
            gaps.count { it.startAtMillis >= sinceMillis }
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { gaps.clear() }
    }

    private class FakeWakePlanDao(initialPlans: List<WakePlanEntity> = emptyList()) : WakePlanDao {
        val plans = linkedMapOf<String, WakePlanEntity>().apply {
            initialPlans.forEach { put(it.id, it) }
        }
        val outbox = linkedMapOf<String, OutboxOperationEntity>()
        override suspend fun upsertPlan(plan: WakePlanEntity) { plans[plan.id] = plan }
        override suspend fun upsertOutbox(op: OutboxOperationEntity) { outbox[op.id] = op }
        override suspend fun getPlanById(id: String): WakePlanEntity? = plans[id]
        override suspend fun getActivePlansForEvent(eventId: String): List<WakePlanEntity> =
            plans.values.filter { it.eventId == eventId && it.state in setOf("PENDING", "SCHEDULED", "FIRING") }
        override suspend fun getActivePlansForSession(sessionId: String): List<WakePlanEntity> =
            plans.values.filter { it.sessionId == sessionId && it.state in setOf("PENDING", "SCHEDULED") }
        override suspend fun getFiringPlansForSession(sessionId: String): List<WakePlanEntity> =
            plans.values.filter { it.sessionId == sessionId && it.state == "FIRING" }
        override suspend fun claimPlanForFiring(planId: String, expectedRevision: Int): Int {
            val p = plans[planId] ?: return 0
            if (p.revision == expectedRevision && p.state == "SCHEDULED") {
                plans[planId] = p.copy(state = "FIRING")
                return 1
            }
            return 0
        }
        override suspend fun markPlanScheduledIfPending(planId: String, expectedRevision: Int): Int {
            val p = plans[planId] ?: return 0
            if (p.revision == expectedRevision && p.state == "PENDING") {
                plans[planId] = p.copy(state = "SCHEDULED")
                return 1
            }
            return 0
        }
        override suspend fun markPlanFailedIfPending(planId: String, expectedRevision: Int): Int {
            val p = plans[planId] ?: return 0
            if (p.revision == expectedRevision && p.state == "PENDING") {
                plans[planId] = p.copy(state = "FAILED")
                return 1
            }
            return 0
        }
        override suspend fun markPlanCancelledIfActive(planId: String): Int {
            val p = plans[planId] ?: return 0
            if (p.state in setOf("PENDING", "SCHEDULED", "FIRING")) {
                plans[planId] = p.copy(state = "CANCELLED")
                return 1
            }
            return 0
        }
        override suspend fun markPlanExpiredIfActive(planId: String): Int {
            val p = plans[planId] ?: return 0
            if (p.state in setOf("PENDING", "SCHEDULED", "FIRING")) {
                plans[planId] = p.copy(state = "EXPIRED")
                return 1
            }
            return 0
        }
        override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean =
            outbox.values.any { it.state == "PENDING" && it.operation == operation && (it.payload == planId || it.payload.startsWith("$planId|")) }
        override fun observePendingOutboxCount(): Flow<Int> = flowOf(0)
        override fun observeActivePlans(): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
        override fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
        override suspend fun getPlansForSessionSync(sessionId: String): List<WakePlanEntity> =
            plans.values.filter { it.sessionId == sessionId }
        override suspend fun getPendingOutbox(): List<OutboxOperationEntity> =
            outbox.values.filter { it.state == "PENDING" }
        override suspend fun deleteExpiredOrTerminalPlans(cutoffMillis: Long) = Unit
        override suspend fun deleteCompletedOutbox(cutoffMillis: Long) = Unit
        override suspend fun deleteAllPlans() { plans.clear() }
        override suspend fun deleteAllOutbox() { outbox.clear() }
    }

    private class FakeEventDao(initialEvents: List<EventEntity> = emptyList()) : EventDao {
        val events = linkedMapOf<String, EventEntity>().apply {
            initialEvents.forEach { put(it.id, it) }
        }
        override suspend fun upsertEvent(event: EventEntity) { events[event.id] = event }
        override suspend fun insertEvidence(evidence: EventEvidenceEntity) = Unit
        override suspend fun insertDecisionLog(log: DecisionLogEntity) = Unit
        override suspend fun findActiveEventForConversation(conversationId: String): EventEntity? = null
        override suspend fun findActiveEventForSessionConversation(sessionId: String, conversationId: String): EventEntity? = null
        override suspend fun findActiveEventsForSessionConversation(sessionId: String, conversationId: String): List<EventEntity> = emptyList()
        override suspend fun getEventById(id: String): EventEntity? = events[id]
        override suspend fun updateEventStatus(eventId: String, status: String, updatedAtMillis: Long) = Unit
        override suspend fun getEvidencesForEvents(eventIds: List<String>): List<EventEvidenceEntity> = emptyList()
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
        assertFalse(gapDao.gaps.first().cause.contains("session="))
        assertEquals(1, gapDao.gaps.count { it.endAtMillis == null })
        gapDao.closeOpenGaps(2_000L)
        assertEquals(0, gapDao.gaps.count { it.endAtMillis == null })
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
        val wakeDao = FakeWakePlanDao(listOf(existingPlan))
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
        val wakeDao = FakeWakePlanDao(listOf(sessionEndPlan))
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
        val wakeDao = FakeWakePlanDao()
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

    @Test
    fun `handleWakeAction cancels FIRING plan and stale lower revision cannot cancel higher revision`() = runTest {
        val active = RestSessionEntity(
            id = "s-firing",
            mode = "NIGHT",
            guardMode = "REAL",
            startAtMillis = 1_000L,
            plannedEndAtMillis = 500_000L,
            actualEndAtMillis = null,
            state = "ACTIVE",
            policySnapshotJson = "{}",
            health = "HEALTHY"
        )
        val liveEvent = EventEntity(
            id = "ev-1",
            sessionId = "s-firing",
            conversationId = "c1",
            title = "Test",
            status = "UPDATED",
            risk = "HIGH",
            urgency = "TIME_BOUND",
            completionDeadlineAtIso = null,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = 10,
            revision = 3,
            requiresUser = "YES",
            reason = "Updated",
            updatedAtMillis = 2_000L
        )
        val rev3Plan = WakePlanEntity(
            id = "p-rev3",
            sessionId = "s-firing",
            eventId = "ev-1",
            planType = "EVENT_WAKE",
            revision = 3,
            targetAtMillis = 200_000L,
            latestSafeWakeAtMillis = 200_000L,
            state = "FIRING",
            alarmIdentity = "letmesleep://alarm/plan/p-rev3",
            title = "Test",
            reason = "Updated"
        )
        val sessionDao = FakeRestSessionDao(active)
        val wakeDao = FakeWakePlanDao(listOf(rev3Plan))
        val eventDao = FakeEventDao(listOf(liveEvent))
        val gapDao = FakeCoverageGapDao()
        val dnd = FakeDndController()
        val stoppedPlans = mutableListOf<String?>()
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        })
        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = eventDao,
            coverageGapDao = gapDao,
            outboxProcessor = outbox,
            dndController = dnd,
            onStopRingingPlan = { planId -> stoppedPlans.add(planId) }
        )

        // Stale rev-2 IGNORE callback must NOT cancel live rev-3 plan
        manager.handleWakeAction("s-firing", "REAL", "ev-1", 2, WakeAction.IGNORE_TO_SUMMARY, null, null, "Old", "Stale")
        assertEquals("FIRING", wakeDao.plans["p-rev3"]?.state)
        assertTrue(stoppedPlans.isEmpty())

        // Trusted rev-4 IGNORE callback MUST cancel FIRING rev-3 plan and stop ringing
        eventDao.events["ev-1"] = liveEvent.copy(revision = 4, status = "CANCELLED")
        manager.handleWakeAction("s-firing", "REAL", "ev-1", 4, WakeAction.IGNORE_TO_SUMMARY, null, null, "Cancelled", "Done")
        assertEquals("CANCELLED", wakeDao.plans["p-rev3"]?.state)
        assertEquals(listOf<String?>("p-rev3"), stoppedPlans)
    }

    @Test
    fun `reconcile recovers ENDING session, rolls back STARTING session, and cleans orphan DND`() = runTest {
        val endingSession = RestSessionEntity(
            id = "s-ending",
            mode = "NAP",
            guardMode = "REAL",
            startAtMillis = 1_000L,
            plannedEndAtMillis = 100_000L,
            actualEndAtMillis = null,
            state = "ENDING",
            policySnapshotJson = "{}",
            health = "HEALTHY"
        )
        val endPlan = WakePlanEntity(
            id = "p-end",
            sessionId = "s-ending",
            eventId = null,
            planType = "SESSION_END",
            revision = 1,
            targetAtMillis = 100_000L,
            latestSafeWakeAtMillis = 100_000L,
            state = "SCHEDULED",
            alarmIdentity = "letmesleep://alarm/plan/p-end",
            title = "End",
            reason = "End"
        )
        val sessionDao = FakeRestSessionDao(endingSession)
        val wakeDao = FakeWakePlanDao(listOf(endPlan))
        val dnd = FakeDndController()
        var endedCallbackId: String? = null
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        })
        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = FakeEventDao(),
            coverageGapDao = FakeCoverageGapDao(),
            outboxProcessor = outbox,
            dndController = dnd,
            onSessionEnded = { endedCallbackId = it }
        )

        manager.reconcileOnStartupOrSystemChange()
        assertEquals("COMPLETED", sessionDao.sessions["s-ending"]?.state)
        assertEquals("CANCELLED", wakeDao.plans["p-end"]?.state)
        assertEquals(1, dnd.disableCalls)
        assertEquals("s-ending", endedCallbackId)

        // STARTING session left behind after crash should roll back to FAILED
        sessionDao.sessions.clear()
        val startingSession = endingSession.copy(id = "s-starting", state = "STARTING")
        sessionDao.sessions["s-starting"] = startingSession
        dnd.enableOwnRule("s-starting")
        manager.reconcileOnStartupOrSystemChange()
        assertEquals("FAILED", sessionDao.sessions["s-starting"]?.state)
        assertEquals(AppDndRuleStatus.DISABLED, dnd.inspectStatus())
    }

    @Test
    fun `endActiveSession marks DEGRADED and fails when disableOwnRule fails`() = runTest {
        val active = RestSessionEntity(
            id = "s-dnd-fail",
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
        val wakeDao = FakeWakePlanDao()
        val failingDnd = object : DndController {
            private val _status = MutableStateFlow(AppDndRuleStatus.ENABLED)
            override val ruleStatus: StateFlow<AppDndRuleStatus> = _status
            override suspend fun enableOwnRule(sessionId: String) = DndResult.Success("r1")
            override suspend fun disableOwnRule() = DndResult.Failure("缺少勿扰策略访问权限")
            override fun inspectStatus() = _status.value
        }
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
            dndController = failingDnd
        )

        val res = manager.endActiveSessionAndReturnId()
        assertTrue(res.isFailure)
        assertEquals("DEGRADED", sessionDao.sessions["s-dnd-fail"]?.state)
        assertEquals(1, gapDao.gaps.size)
    }

    @Test
    fun `extendActiveSession updates active end time and cancels old SESSION_END`() = runTest {
        val active = RestSessionEntity(
            id = "s-ext",
            mode = "NAP",
            guardMode = "REAL",
            startAtMillis = 1_000L,
            plannedEndAtMillis = 100_000L,
            actualEndAtMillis = null,
            state = "ACTIVE",
            policySnapshotJson = "{}",
            health = "HEALTHY"
        )
        val oldPlan = WakePlanEntity(
            id = "p-old-end",
            sessionId = "s-ext",
            eventId = null,
            planType = "SESSION_END",
            revision = 1,
            targetAtMillis = 100_000L,
            latestSafeWakeAtMillis = 100_000L,
            state = "SCHEDULED",
            alarmIdentity = "letmesleep://alarm/plan/p-old-end",
            title = "End",
            reason = "End"
        )
        val sessionDao = FakeRestSessionDao(active)
        val wakeDao = FakeWakePlanDao(listOf(oldPlan))
        val dnd = FakeDndController()
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        })
        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = FakeEventDao(),
            coverageGapDao = FakeCoverageGapDao(),
            outboxProcessor = outbox,
            dndController = dnd
        )

        val res = manager.extendActiveSession(10)
        assertTrue(res.isSuccess)
        assertEquals(700_000L, sessionDao.sessions["s-ext"]?.plannedEndAtMillis)
        assertEquals("CANCELLED", wakeDao.plans["p-old-end"]?.state)
        assertEquals(2, wakeDao.plans.size)
    }
}
