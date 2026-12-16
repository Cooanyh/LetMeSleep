package com.letmesleep.app.domain

import com.letmesleep.app.data.alarm.OutboxProcessor
import com.letmesleep.app.data.alarm.ScheduleResult
import com.letmesleep.app.data.alarm.WakeScheduler
import com.letmesleep.app.data.db.OutboxOperationEntity
import com.letmesleep.app.data.db.WakePlanDao
import com.letmesleep.app.data.db.WakePlanEntity
import com.letmesleep.app.domain.analysis.AiCallResult
import com.letmesleep.app.domain.analysis.AiDecisionResponse
import com.letmesleep.app.domain.analysis.AiProvider
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.EstimatedDurationMinutes
import com.letmesleep.app.domain.analysis.EventAggregationEngine
import com.letmesleep.app.domain.analysis.EventAnalysisRequest
import com.letmesleep.app.domain.analysis.EventRisk
import com.letmesleep.app.domain.analysis.EventStatus
import com.letmesleep.app.domain.analysis.EventUrgency
import com.letmesleep.app.domain.analysis.TriState
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.domain.scheduling.WakeTimeCalculator
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.domain.session.RestSessionStateMachine
import com.letmesleep.app.domain.session.SessionStartOutcome
import com.letmesleep.app.domain.session.SessionStartRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneOffset

class MvpEndToEndScenarioTest {

    private class FakeWakePlanDao : WakePlanDao {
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
        override suspend fun claimPlanForFiring(planId: String, expectedRevision: Int): Int = 0
        override suspend fun markPlanScheduledIfPending(planId: String, expectedRevision: Int): Int {
            val p = plans[planId] ?: return 0
            if (p.revision == expectedRevision && p.state == "PENDING") { plans[planId] = p.copy(state = "SCHEDULED"); return 1 }
            return 0
        }
        override suspend fun markPlanFailedIfPending(planId: String, expectedRevision: Int): Int {
            val p = plans[planId] ?: return 0
            if (p.revision == expectedRevision && p.state == "PENDING") { plans[planId] = p.copy(state = "FAILED"); return 1 }
            return 0
        }
        override suspend fun markPlanCancelledIfActive(planId: String): Int {
            val p = plans[planId] ?: return 0
            if (p.state in setOf("PENDING", "SCHEDULED", "FIRING")) { plans[planId] = p.copy(state = "CANCELLED"); return 1 }
            return 0
        }
        override suspend fun markPlanExpiredIfActive(planId: String): Int {
            val p = plans[planId] ?: return 0
            if (p.state in setOf("PENDING", "SCHEDULED", "FIRING")) { plans[planId] = p.copy(state = "EXPIRED"); return 1 }
            return 0
        }
        override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean =
            outbox.values.any { it.state == "PENDING" && it.operation == operation && (it.payload == planId || it.payload.startsWith("$planId|")) }
        override fun observePendingOutboxCount(): Flow<Int> = flowOf(0)
        override fun observeActivePlans(): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
        override fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
        override suspend fun getPlansForSessionSync(sessionId: String): List<WakePlanEntity> = plans.values.filter { it.sessionId == sessionId }
        override suspend fun getPendingOutbox(): List<OutboxOperationEntity> = outbox.values.filter { it.state == "PENDING" }
        override suspend fun deleteExpiredOrTerminalPlans(cutoffMillis: Long) = Unit
        override suspend fun deleteCompletedOutbox(cutoffMillis: Long) = Unit
        override suspend fun deleteAllPlans() { plans.clear() }
        override suspend fun deleteAllOutbox() { outbox.clear() }
    }

    @Test
    fun `7-step nap scenario handles casual chat, deadline wake, and trusted reschedule`() = runTest {
        val now = OffsetDateTime.parse("2026-12-15T14:00:00+08:00").toInstant()
        val napEnd = OffsetDateTime.parse("2026-12-15T14:30:00+08:00").toInstant()
        val sm = RestSessionStateMachine()
        val startOutcome = sm.evaluateStart(
            currentActiveState = null,
            request = SessionStartRequest(
                mode = RestMode.NAP,
                requestedGuardMode = GuardMode.REAL,
                canStartRealGuard = true,
                plannedEndAtMillis = napEnd.toEpochMilli(),
                maxSafetyCapMillis = napEnd.toEpochMilli() + 3_600_000L
            )
        )
        assertTrue(startOutcome is SessionStartOutcome.Ready)

        val fakeAi = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                return when (request.eventId) {
                    "e-casual" -> AiCallResult.Success(
                        AiDecisionResponse(
                            schemaVersion = "1.0",
                            requestId = request.requestId,
                            sessionId = request.sessionId,
                            eventId = request.eventId,
                            eventRevision = request.eventRevision,
                            requiresUser = TriState.NO,
                            risk = EventRisk.LOW,
                            urgency = EventUrgency.CAN_WAIT,
                            eventStatus = EventStatus.OPEN,
                            evidenceIds = listOf("m-casual"),
                            reason = "群内普通闲聊"
                        ),
                        modelUsed = "fake-gpt"
                    )
                    "e-task" -> if (request.eventRevision == 1) {
                        AiCallResult.Success(
                            AiDecisionResponse(
                                schemaVersion = "1.0",
                                requestId = request.requestId,
                                sessionId = request.sessionId,
                                eventId = request.eventId,
                                eventRevision = 1,
                                requiresUser = TriState.YES,
                                risk = EventRisk.MEDIUM,
                                urgency = EventUrgency.TIME_BOUND,
                                eventStatus = EventStatus.OPEN,
                                completionDeadlineAt = "2026-12-15T14:50:00+08:00",
                                estimatedDurationMinutes = EstimatedDurationMinutes(5, 10),
                                evidenceIds = listOf("m-task-1"),
                                deadlineEvidenceIds = listOf("m-task-1"),
                                reason = "14:50前确认A组材料"
                            ),
                            modelUsed = "fake-gpt"
                        )
                    } else {
                        AiCallResult.Success(
                            AiDecisionResponse(
                                schemaVersion = "1.0",
                                requestId = request.requestId,
                                sessionId = request.sessionId,
                                eventId = request.eventId,
                                eventRevision = 2,
                                requiresUser = TriState.YES,
                                risk = EventRisk.MEDIUM,
                                urgency = EventUrgency.TIME_BOUND,
                                eventStatus = EventStatus.UPDATED,
                                completionDeadlineAt = "2026-12-15T15:30:00+08:00",
                                estimatedDurationMinutes = EstimatedDurationMinutes(5, 10),
                                evidenceIds = listOf("m-task-1", "m-task-2"),
                                deadlineEvidenceIds = listOf("m-task-2"),
                                reason = "改期至15:30前"
                            ),
                            modelUsed = "fake-gpt"
                        )
                    }
                    else -> AiCallResult.Failure("unknown")
                }
            }

            override suspend fun testConnection(): Result<String> = Result.success("ok")
        }

        val engine = EventAggregationEngine(
            aiProvider = fakeAi,
            wakeTimeCalculator = WakeTimeCalculator(Clock.fixed(now, ZoneOffset.ofHours(8)))
        )

        // Step 2: Casual chat -> IGNORE_TO_SUMMARY
        val casualOutcome = engine.evaluate(
            request = EventAnalysisRequest(
                requestId = "r1", sessionId = "s1", eventId = "e-casual", eventRevision = 1,
                currentTimeIso = "2026-12-15T14:01:00+08:00", zoneId = "Asia/Shanghai",
                restMode = RestMode.NAP, plannedEndTimeIso = "2026-12-15T14:30:00+08:00",
                appliedStrategy = PolicyStrategy.SMART, conversationLabel = "水群",
                messages = listOf(ContextMessageSnippet("m-casual", "同学", "中午吃啥", "2026-12-15T14:01:00+08:00"))
            ),
            currentRevisionProvider = { 1 }, priorRisk = null, reliableNormalWakeAt = napEnd,
            wakeConfig = WakeCalculationConfig(preparationMinutes = 5, safetyBufferMinutes = 10)
        )
        assertEquals(WakeAction.IGNORE_TO_SUMMARY, casualOutcome.wakeResult?.action)

        // Step 3-4: Task with 14:50 deadline -> S = 14:50 - 10 - 5 - 10 = 14:25 (< 14:30 nap end)
        val taskRev1 = engine.evaluate(
            request = EventAnalysisRequest(
                requestId = "r2", sessionId = "s1", eventId = "e-task", eventRevision = 1,
                currentTimeIso = "2026-12-15T14:05:00+08:00", zoneId = "Asia/Shanghai",
                restMode = RestMode.NAP, plannedEndTimeIso = "2026-12-15T14:30:00+08:00",
                appliedStrategy = PolicyStrategy.SMART, conversationLabel = "社团群",
                messages = listOf(ContextMessageSnippet("m-task-1", "副社长", "请A组14:50前确认", "2026-12-15T14:05:00+08:00")),
                userProfile = UserProfileContext(groups = "A组")
            ),
            currentRevisionProvider = { 1 }, priorRisk = null, reliableNormalWakeAt = napEnd,
            wakeConfig = WakeCalculationConfig(preparationMinutes = 5, safetyBufferMinutes = 10)
        )
        assertEquals(WakeAction.SCHEDULE_WAKE, taskRev1.wakeResult?.action)

        val dao = FakeWakePlanDao()
        val processor = OutboxProcessor(dao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        })
        val plan1 = WakePlanEntity(
            id = "p-rev1", sessionId = "s1", eventId = "e-task", planType = "EVENT_WAKE",
            revision = 1, targetAtMillis = taskRev1.wakeResult!!.targetWakeAt!!.toEpochMilli(),
            latestSafeWakeAtMillis = taskRev1.wakeResult!!.latestSafeWakeAt!!.toEpochMilli(),
            state = "PENDING", alarmIdentity = "letmesleep://alarm/plan/p-rev1", title = "Task", reason = "rev1"
        )
        processor.enqueueSchedule(plan1)
        processor.flushPending()
        assertEquals("SCHEDULED", dao.getPlanById("p-rev1")?.state)

        // Step 5: Rescheduled to 15:30 -> S = 15:05 (> 14:30 nap end -> DEFER_TO_SESSION_END), cancel rev 1
        val taskRev2 = engine.evaluate(
            request = EventAnalysisRequest(
                requestId = "r3", sessionId = "s1", eventId = "e-task", eventRevision = 2,
                currentTimeIso = "2026-12-15T14:10:00+08:00", zoneId = "Asia/Shanghai",
                restMode = RestMode.NAP, plannedEndTimeIso = "2026-12-15T14:30:00+08:00",
                appliedStrategy = PolicyStrategy.SMART, conversationLabel = "社团群",
                messages = listOf(
                    ContextMessageSnippet("m-task-1", "副社长", "请A组14:50前确认", "2026-12-15T14:05:00+08:00"),
                    ContextMessageSnippet("m-task-2", "副社长", "改到15:30前确认", "2026-12-15T14:10:00+08:00")
                ),
                userProfile = UserProfileContext(groups = "A组")
            ),
            currentRevisionProvider = { 2 }, priorRisk = EventRisk.MEDIUM, reliableNormalWakeAt = napEnd,
            wakeConfig = WakeCalculationConfig(preparationMinutes = 5, safetyBufferMinutes = 10)
        )
        assertEquals(WakeAction.DEFER_TO_SESSION_END, taskRev2.wakeResult?.action)
        processor.enqueueCancel(dao.getPlanById("p-rev1")!!)
        processor.flushPending()
        assertEquals("CANCELLED", dao.getPlanById("p-rev1")?.state)
    }
}
