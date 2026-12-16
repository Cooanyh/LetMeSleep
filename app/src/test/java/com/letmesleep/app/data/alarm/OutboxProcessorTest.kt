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
            plans.values.filter { it.eventId == eventId && it.state in setOf("PENDING", "SCHEDULED") }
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
        override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean =
            outbox.values.any {
                it.state == "PENDING" && it.operation == operation && (it.payload == planId || it.payload.startsWith("$planId|"))
            }
        override fun observePendingOutboxCount(): Flow<Int> =
            flowOf(outbox.values.count { it.state == "PENDING" })
        override fun observeActivePlans(): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
        override fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
        override suspend fun getPendingOutbox(): List<OutboxOperationEntity> =
            outbox.values.filter { it.state == "PENDING" }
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
}
