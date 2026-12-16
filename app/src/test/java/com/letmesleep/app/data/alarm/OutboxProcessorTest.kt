package com.letmesleep.app.data.alarm

import com.letmesleep.app.data.db.OutboxOperationEntity
import com.letmesleep.app.data.db.WakePlanDao
import com.letmesleep.app.data.db.WakePlanEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxProcessorTest {

    private class InMemoryWakePlanDao : WakePlanDao {
        val plans = linkedMapOf<String, WakePlanEntity>()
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
            val plan = plans[planId] ?: return 0
            if (plan.revision == expectedRevision && plan.state == "SCHEDULED") {
                plans[planId] = plan.copy(state = "FIRING")
                return 1
            }
            return 0
        }
        override suspend fun markPlanScheduledIfPending(planId: String, expectedRevision: Int): Int {
            val plan = plans[planId] ?: return 0
            if (plan.revision == expectedRevision && plan.state == "PENDING") {
                plans[planId] = plan.copy(state = "SCHEDULED")
                return 1
            }
            return 0
        }
        override suspend fun markPlanFailedIfPending(planId: String, expectedRevision: Int): Int {
            val plan = plans[planId] ?: return 0
            if (plan.revision == expectedRevision && plan.state == "PENDING") {
                plans[planId] = plan.copy(state = "FAILED")
                return 1
            }
            return 0
        }
        override suspend fun markPlanCancelledIfActive(planId: String): Int {
            val plan = plans[planId] ?: return 0
            if (plan.state in setOf("PENDING", "SCHEDULED", "FIRING")) {
                plans[planId] = plan.copy(state = "CANCELLED")
                return 1
            }
            return 0
        }
        override suspend fun markPlanExpiredIfActive(planId: String): Int {
            val plan = plans[planId] ?: return 0
            if (plan.state in setOf("PENDING", "SCHEDULED", "FIRING")) {
                plans[planId] = plan.copy(state = "EXPIRED")
                return 1
            }
            return 0
        }
        override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean =
            outbox.values.any {
                it.state == "PENDING" && it.operation == operation && (it.payload == planId || it.payload.startsWith("$planId|"))
            }
        override fun observePendingOutboxCount(): Flow<Int> =
            flowOf(outbox.values.count { it.state == "PENDING" })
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

    @Test
    fun `schedule and cancel flow updates WakePlan and Outbox cleanly`() = runTest {
        val dao = InMemoryWakePlanDao()
        val scheduled = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        val fakeScheduler = object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity): ScheduleResult {
                scheduled.add(plan.id)
                return ScheduleResult.Success
            }
            override suspend fun cancel(planId: String, alarmIdentity: String): ScheduleResult {
                cancelled.add(planId)
                return ScheduleResult.Success
            }
        }

        val processor = OutboxProcessor(dao, fakeScheduler)
        val plan = WakePlanEntity(
            id = "p1",
            sessionId = "s1",
            eventId = "e1",
            planType = "EVENT_WAKE",
            revision = 1,
            targetAtMillis = 100_000L,
            latestSafeWakeAtMillis = 100_000L,
            state = "PENDING",
            alarmIdentity = "letmesleep://alarm/plan/p1",
            title = "Test",
            reason = "Reason"
        )

        processor.enqueueSchedule(plan)
        val errors1 = processor.flushPending()
        assertTrue(errors1.isEmpty())
        assertEquals(listOf("p1"), scheduled)
        assertEquals("SCHEDULED", dao.getPlanById("p1")?.state)

        processor.enqueueCancel(dao.getPlanById("p1")!!)
        val errors2 = processor.flushPending()
        assertTrue(errors2.isEmpty())
        assertEquals(listOf("p1"), cancelled)
        assertEquals("CANCELLED", dao.getPlanById("p1")?.state)
    }

    @Test
    fun `snooze increments repeatCount with fresh non-ignored trigger token`() = runTest {
        val dao = InMemoryWakePlanDao()
        val fakeScheduler = object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        }
        val processor = OutboxProcessor(dao, fakeScheduler)
        val firingPlan = WakePlanEntity(
            id = "p-snooze",
            sessionId = "s1",
            eventId = "e1",
            planType = "EVENT_WAKE",
            revision = 2,
            targetAtMillis = 100_000L,
            latestSafeWakeAtMillis = 500_000L,
            state = "FIRING",
            alarmIdentity = "letmesleep://alarm/plan/p-snooze",
            title = "Test",
            reason = "Reason",
            repeatCount = 0
        )
        dao.upsertPlan(firingPlan)

        val firstToken = AlarmRingingService.buildToken(firingPlan.id, firingPlan.revision, false, firingPlan.repeatCount, "nonce-1")
        val snoozeResult = processor.scheduleSnooze("p-snooze", 400_000L)
        assertTrue(snoozeResult.isSuccess)
        val updated = dao.getPlanById("p-snooze")!!
        assertEquals("SCHEDULED", updated.state)
        assertEquals(1, updated.repeatCount)
        assertEquals(400_000L, updated.targetAtMillis)

        val secondToken = AlarmRingingService.buildToken(updated.id, updated.revision, false, updated.repeatCount, "nonce-2")
        org.junit.Assert.assertFalse(AlarmRingingService.shouldIgnoreStart(secondToken, firstToken, isTest = false))
    }

    @Test
    fun `snooze scheduler failure preserves FIRING plan and does not leave pending retry`() = runTest {
        val dao = InMemoryWakePlanDao()
        val failingScheduler = object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Failure("缺少精确闹钟权限")
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        }
        val processor = OutboxProcessor(dao, failingScheduler)
        val firingPlan = WakePlanEntity(
            id = "p-fail",
            sessionId = "s1",
            eventId = "e1",
            planType = "EVENT_WAKE",
            revision = 1,
            targetAtMillis = 100_000L,
            latestSafeWakeAtMillis = 500_000L,
            state = "FIRING",
            alarmIdentity = "letmesleep://alarm/plan/p-fail",
            title = "Test",
            reason = "Reason",
            repeatCount = 0
        )
        dao.upsertPlan(firingPlan)

        val res = processor.scheduleSnooze("p-fail", 400_000L)
        assertTrue(res.isFailure)
        val persisted = dao.getPlanById("p-fail")!!
        assertEquals("FIRING", persisted.state)
        assertEquals(100_000L, persisted.targetAtMillis)
        assertEquals(0, persisted.repeatCount)
        assertTrue(dao.getPendingOutbox().isEmpty())
    }

    @Test
    fun `flushPending skips already ACKNOWLEDGED plan`() = runTest {
        val dao = InMemoryWakePlanDao()
        var scheduleCalls = 0
        val scheduler = object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity): ScheduleResult {
                scheduleCalls++
                return ScheduleResult.Success
            }
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        }
        val processor = OutboxProcessor(dao, scheduler)
        val plan = WakePlanEntity(
            id = "p-ack",
            sessionId = "s1",
            eventId = "e1",
            planType = "EVENT_WAKE",
            revision = 1,
            targetAtMillis = 100_000L,
            latestSafeWakeAtMillis = 100_000L,
            state = "PENDING",
            alarmIdentity = "letmesleep://alarm/plan/p-ack",
            title = "Test",
            reason = "Reason"
        )
        processor.enqueueSchedule(plan)
        dao.upsertPlan(plan.copy(state = "ACKNOWLEDGED"))

        val errors = processor.flushPending()
        assertTrue(errors.isEmpty())
        assertEquals(0, scheduleCalls)
        assertEquals("ACKNOWLEDGED", dao.getPlanById("p-ack")?.state)
    }

    @Test
    fun `concurrent cancel during scheduler call disarms scheduler and preserves CANCELLED`() = runTest {
        val dao = InMemoryWakePlanDao()
        val cancelledIds = mutableListOf<String>()
        val scheduler = object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity): ScheduleResult {
                // Simulate concurrent cancellation landing in Room before schedule finishes
                dao.markPlanCancelledIfActive(plan.id)
                return ScheduleResult.Success
            }
            override suspend fun cancel(planId: String, alarmIdentity: String): ScheduleResult {
                cancelledIds.add(planId)
                return ScheduleResult.Success
            }
        }
        val processor = OutboxProcessor(dao, scheduler)
        val plan = WakePlanEntity(
            id = "p-race",
            sessionId = "s1",
            eventId = "e1",
            planType = "SESSION_END",
            revision = 1,
            targetAtMillis = 200_000L,
            latestSafeWakeAtMillis = 200_000L,
            state = "PENDING",
            alarmIdentity = "letmesleep://alarm/plan/p-race",
            title = "End",
            reason = "End"
        )
        processor.enqueueSchedule(plan)
        val errors = processor.flushPending()
        assertTrue(errors.isEmpty())
        assertEquals("CANCELLED", dao.getPlanById("p-race")?.state)
        assertEquals(listOf("p-race"), cancelledIds)
    }

    @Test
    fun `isPlanExpired enforces separate grace bounds for SESSION_END and EVENT_WAKE`() {
        val now = 1_000_000_000L
        assertTrue(OutboxProcessor.isPlanExpired("SESSION_END", now - OutboxProcessor.SESSION_END_GRACE_MILLIS - 1L, now))
        org.junit.Assert.assertFalse(OutboxProcessor.isPlanExpired("SESSION_END", now - 5 * 60_000L, now))
        assertTrue(OutboxProcessor.isPlanExpired("EVENT_WAKE", now - OutboxProcessor.EVENT_WAKE_GRACE_MILLIS - 1L, now))
        org.junit.Assert.assertFalse(OutboxProcessor.isPlanExpired("EVENT_WAKE", now - 10 * 60_000L, now))
    }
}
