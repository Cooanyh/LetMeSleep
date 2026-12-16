package com.letmesleep.app.data.alarm

import com.letmesleep.app.data.db.OutboxOperationEntity
import com.letmesleep.app.data.db.WakePlanDao
import com.letmesleep.app.data.db.WakePlanEntity
import java.util.UUID

class OutboxProcessor(
    private val wakePlanDao: WakePlanDao,
    private val wakeScheduler: WakeScheduler,
    private val alarmExecutionTracker: AlarmExecutionTracker? = null
) {
    suspend fun enqueueSchedule(plan: WakePlanEntity) {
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

    suspend fun enqueueCancel(plan: WakePlanEntity) {
        wakePlanDao.upsertPlan(plan.copy(state = "CANCELLED"))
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

    suspend fun flushPending(): List<String> {
        val errors = mutableListOf<String>()
        val pending = wakePlanDao.getPendingOutbox()
        for (op in pending) {
            when (op.operation) {
                OP_SCHEDULE -> {
                    val plan = wakePlanDao.getPlanById(op.payload)
                    if (plan == null || plan.state == "CANCELLED" || plan.state == "EXPIRED") {
                        wakePlanDao.upsertOutbox(op.copy(state = "DONE"))
                        continue
                    }
                    when (val res = wakeScheduler.schedule(plan)) {
                        is ScheduleResult.Success -> {
                            wakePlanDao.upsertPlan(plan.copy(state = "SCHEDULED"))
                            wakePlanDao.upsertOutbox(op.copy(state = "DONE", attempts = op.attempts + 1))
                            alarmExecutionTracker?.recordRegistered(
                                sessionId = plan.sessionId,
                                planId = plan.id,
                                revision = plan.revision,
                                planType = plan.planType,
                                targetAtMillis = plan.targetAtMillis,
                                scheduleSuccess = true
                            )
                        }
                        is ScheduleResult.Failure -> {
                            wakePlanDao.upsertPlan(plan.copy(state = "FAILED"))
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
                            if (plan != null) {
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

    suspend fun reconcileActiveSession(sessionId: String, nowMillis: Long): List<String> {
        val activePlans = wakePlanDao.getActivePlansForSession(sessionId)
        for (plan in activePlans) {
            if (plan.targetAtMillis < nowMillis - GRACE_PAST_MILLIS) {
                wakePlanDao.upsertPlan(plan.copy(state = "EXPIRED"))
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
            } else if (plan.state == "SCHEDULED" || plan.state == "PENDING") {
                enqueueSchedule(plan)
            }
        }
        return flushPending()
    }

    companion object {
        const val OP_SCHEDULE = "SCHEDULE"
        const val OP_CANCEL = "CANCEL"
        private const val GRACE_PAST_MILLIS = 5 * 60 * 1000L
    }
}
