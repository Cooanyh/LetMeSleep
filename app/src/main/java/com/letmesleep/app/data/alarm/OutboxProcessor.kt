package com.letmesleep.app.data.alarm

import com.letmesleep.app.data.db.OutboxOperationEntity
import com.letmesleep.app.data.db.WakePlanDao
import com.letmesleep.app.data.db.WakePlanEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class OutboxProcessor(
    private val wakePlanDao: WakePlanDao,
    private val wakeScheduler: WakeScheduler,
    private val alarmExecutionTracker: AlarmExecutionTracker? = null
) {
    private val mutex = Mutex()

    suspend fun enqueueSchedule(plan: WakePlanEntity) = mutex.withLock {
        enqueueScheduleLocked(plan, allowFromFiring = false)
    }

    suspend fun enqueueCancel(plan: WakePlanEntity) = mutex.withLock {
        enqueueCancelLocked(plan)
    }

    suspend fun scheduleSnooze(planId: String, snoozeTargetMillis: Long): Result<WakePlanEntity> = mutex.withLock {
        val currentPlan = wakePlanDao.getPlanById(planId)
            ?: return@withLock Result.failure(IllegalStateException("未找到闹钟计划"))
        if (currentPlan.state !in setOf("FIRING", "SCHEDULED")) {
            return@withLock Result.failure(IllegalStateException("当前计划状态(${currentPlan.state})不可延后提醒"))
        }
        val snoozedPlan = currentPlan.copy(
            targetAtMillis = snoozeTargetMillis,
            repeatCount = currentPlan.repeatCount + 1,
            state = "PENDING"
        )
        enqueueScheduleLocked(snoozedPlan, allowFromFiring = true)
        val errors = flushPendingLocked()
        if (errors.isNotEmpty()) {
            // Keep current ringing plan intact and mark failed snooze outbox ops so they cannot re-fire later
            wakePlanDao.upsertPlan(currentPlan)
            wakePlanDao.getPendingOutbox()
                .filter { it.operation == OP_SCHEDULE && it.payload == planId }
                .forEach { pendingOp ->
                    wakePlanDao.upsertOutbox(pendingOp.copy(state = "FAILED", lastError = errors.first()))
                }
            return@withLock Result.failure(IllegalStateException(errors.first()))
        }
        val persisted = wakePlanDao.getPlanById(planId) ?: snoozedPlan.copy(state = "SCHEDULED")
        Result.success(persisted)
    }

    suspend fun flushPending(): List<String> = mutex.withLock {
        flushPendingLocked()
    }

    suspend fun reconcileActiveSession(sessionId: String, nowMillis: Long): List<String> = mutex.withLock {
        val activePlans = wakePlanDao.getActivePlansForSession(sessionId)
        for (plan in activePlans) {
            if (isPlanExpired(plan.planType, plan.targetAtMillis, nowMillis)) {
                val expired = wakePlanDao.markPlanExpiredIfActive(plan.id)
                if (expired > 0) {
                    alarmExecutionTracker?.recordTerminated(
                        planId = plan.id,
                        revision = plan.revision,
                        status = AlarmExecutionTracker.STATUS_EXPIRED,
                        reason = "计划已过期（系统时间变化或错过窗口）",
                        sessionId = plan.sessionId,
                        planType = plan.planType,
                        targetAtMillis = plan.targetAtMillis,
                        nowMillis = nowMillis
                    )
                }
            } else if (plan.state == "SCHEDULED" || plan.state == "PENDING") {
                enqueueScheduleLocked(plan, allowFromFiring = false)
            }
        }
        flushPendingLocked()
    }

    private suspend fun enqueueScheduleLocked(plan: WakePlanEntity, allowFromFiring: Boolean) {
        val existing = wakePlanDao.getPlanById(plan.id)
        if (existing != null && existing.revision >= plan.revision) {
            if (existing.state in setOf("CANCELLED", "EXPIRED", "ACKNOWLEDGED")) {
                return
            }
            if (!allowFromFiring && existing.state == "FIRING") {
                return
            }
        }
        wakePlanDao.upsertPlan(plan.copy(state = "PENDING"))
        if (!wakePlanDao.hasPendingOutboxForPlan(plan.id, OP_SCHEDULE, "${plan.id}|%")) {
            wakePlanDao.upsertOutbox(
                OutboxOperationEntity(
                    id = UUID.randomUUID().toString(),
                    operation = OP_SCHEDULE,
                    payload = plan.id,
                    state = "PENDING",
                    attempts = 0,
                    lastError = null,
                    createdAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun enqueueCancelLocked(plan: WakePlanEntity) {
        val updated = wakePlanDao.markPlanCancelledIfActive(plan.id)
        if (updated == 0 && wakePlanDao.getPlanById(plan.id) == null) {
            wakePlanDao.upsertPlan(plan.copy(state = "CANCELLED"))
        }
        // Supersede any pending SCHEDULE ops for the same planId so they cannot resurrect it
        wakePlanDao.getPendingOutbox()
            .filter { it.operation == OP_SCHEDULE && it.payload == plan.id }
            .forEach { pendingSchedule ->
                wakePlanDao.upsertOutbox(pendingSchedule.copy(state = "DONE"))
            }
        if (!wakePlanDao.hasPendingOutboxForPlan(plan.id, OP_CANCEL, "${plan.id}|%")) {
            wakePlanDao.upsertOutbox(
                OutboxOperationEntity(
                    id = UUID.randomUUID().toString(),
                    operation = OP_CANCEL,
                    payload = "${plan.id}|${plan.alarmIdentity}",
                    state = "PENDING",
                    attempts = 0,
                    lastError = null,
                    createdAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun flushPendingLocked(): List<String> {
        val errors = mutableListOf<String>()
        val pending = wakePlanDao.getPendingOutbox()
        for (op in pending) {
            when (op.operation) {
                OP_SCHEDULE -> {
                    val plan = wakePlanDao.getPlanById(op.payload)
                    if (plan == null || plan.state != "PENDING") {
                        wakePlanDao.upsertOutbox(op.copy(state = "DONE"))
                        continue
                    }
                    when (val res = wakeScheduler.schedule(plan)) {
                        is ScheduleResult.Success -> {
                            val transitioned = wakePlanDao.markPlanScheduledIfPending(plan.id, plan.revision)
                            if (transitioned > 0) {
                                wakePlanDao.upsertOutbox(op.copy(state = "DONE", attempts = op.attempts + 1))
                                alarmExecutionTracker?.recordRegistered(
                                    sessionId = plan.sessionId,
                                    planId = plan.id,
                                    revision = plan.revision,
                                    planType = plan.planType,
                                    targetAtMillis = plan.targetAtMillis,
                                    scheduleSuccess = true
                                )
                            } else {
                                // Concurrently cancelled/expired/acknowledged while scheduling: disarm AlarmManager
                                wakeScheduler.cancel(plan.id, plan.alarmIdentity)
                                wakePlanDao.upsertOutbox(op.copy(state = "DONE", attempts = op.attempts + 1))
                            }
                        }
                        is ScheduleResult.Failure -> {
                            wakePlanDao.markPlanFailedIfPending(plan.id, plan.revision)
                            wakePlanDao.upsertOutbox(
                                op.copy(
                                    state = if (op.attempts >= 2) "FAILED" else "PENDING",
                                    attempts = op.attempts + 1,
                                    lastError = res.reason
                                )
                            )
                            alarmExecutionTracker?.recordRegistered(
                                sessionId = plan.sessionId,
                                planId = plan.id,
                                revision = plan.revision,
                                planType = plan.planType,
                                targetAtMillis = plan.targetAtMillis,
                                scheduleSuccess = false,
                                failureReason = res.reason
                            )
                            errors.add(res.reason)
                        }
                    }
                }
                OP_CANCEL -> {
                    val parts = op.payload.split('|', limit = 2)
                    val planId = parts.getOrNull(0).orEmpty()
                    val identity = parts.getOrNull(1).orEmpty()
                    when (val res = wakeScheduler.cancel(planId, identity)) {
                        is ScheduleResult.Success -> {
                            wakePlanDao.upsertOutbox(op.copy(state = "DONE", attempts = op.attempts + 1))
                            val plan = wakePlanDao.getPlanById(planId)
                            if (plan != null && plan.state == "CANCELLED") {
                                alarmExecutionTracker?.recordTerminated(
                                    planId = plan.id,
                                    revision = plan.revision,
                                    status = AlarmExecutionTracker.STATUS_CANCELLED,
                                    reason = "计划已取消",
                                    sessionId = plan.sessionId,
                                    planType = plan.planType,
                                    targetAtMillis = plan.targetAtMillis
                                )
                            }
                        }
                        is ScheduleResult.Failure -> {
                            wakePlanDao.upsertOutbox(
                                op.copy(
                                    state = if (op.attempts >= 2) "FAILED" else "PENDING",
                                    attempts = op.attempts + 1,
                                    lastError = res.reason
                                )
                            )
                            errors.add(res.reason)
                        }
                    }
                }
            }
        }
        return errors
    }

    companion object {
        const val OP_SCHEDULE = "SCHEDULE"
        const val OP_CANCEL = "CANCEL"
        const val SESSION_END_GRACE_MILLIS = 15 * 60 * 1000L
        const val EVENT_WAKE_GRACE_MILLIS = 30 * 60 * 1000L

        fun isPlanExpired(planType: String, targetAtMillis: Long, nowMillis: Long): Boolean {
            val grace = if (planType == "SESSION_END") SESSION_END_GRACE_MILLIS else EVENT_WAKE_GRACE_MILLIS
            return targetAtMillis < nowMillis - grace
        }
    }
}
