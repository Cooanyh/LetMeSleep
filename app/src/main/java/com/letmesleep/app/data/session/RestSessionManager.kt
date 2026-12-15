package com.letmesleep.app.data.session

import com.letmesleep.app.data.alarm.AlarmSoundPlayer
import com.letmesleep.app.data.alarm.OutboxProcessor
import com.letmesleep.app.data.db.CoverageGapDao
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.EventDao
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.db.WakePlanDao
import com.letmesleep.app.data.db.WakePlanEntity
import com.letmesleep.app.data.diagnostics.PermissionDiagnostics
import com.letmesleep.app.data.dnd.DndController
import com.letmesleep.app.data.dnd.DndResult
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.domain.session.RestSessionStateMachine
import com.letmesleep.app.domain.session.SessionStartOutcome
import com.letmesleep.app.domain.session.SessionStartRequest
import com.letmesleep.app.domain.session.SessionState
import java.util.UUID

class RestSessionManager(
    private val restSessionDao: RestSessionDao,
    private val wakePlanDao: WakePlanDao,
    private val eventDao: EventDao,
    private val coverageGapDao: CoverageGapDao,
    private val outboxProcessor: OutboxProcessor,
    private val dndController: DndController,
    private val diagnostics: PermissionDiagnostics,
    private val alarmSoundPlayer: AlarmSoundPlayer,
    private val stateMachine: RestSessionStateMachine = RestSessionStateMachine()
) {
    suspend fun startSession(
        mode: RestMode,
        requestedGuardMode: GuardMode,
        plannedEndAtMillis: Long?,
        maxSafetyCapMinutes: Int = if (mode == RestMode.NIGHT) 12 * 60 else 180
    ): Result<RestSessionEntity> {
        val existing = restSessionDao.getActiveSession()
        val currentState = existing?.let { runCatching { SessionState.valueOf(it.state) }.getOrNull() }
        val health = diagnostics.inspect(dndController.inspectStatus())

        val now = System.currentTimeMillis()
        val maxCapMillis = now + maxSafetyCapMinutes * 60_000L

        val outcome = stateMachine.evaluateStart(
            currentActiveState = currentState,
            request = SessionStartRequest(
                mode = mode,
                requestedGuardMode = requestedGuardMode,
                canStartRealGuard = health.canStartRealGuard,
                plannedEndAtMillis = plannedEndAtMillis,
                maxSafetyCapMillis = maxCapMillis
            )
        )

        if (outcome is SessionStartOutcome.Rejected) {
            return Result.failure(IllegalStateException(outcome.reason))
        }

        val ready = outcome as SessionStartOutcome.Ready
        val sessionId = UUID.randomUUID().toString()
        val effectiveEndMillis = plannedEndAtMillis ?: maxCapMillis

        var session = RestSessionEntity(
            id = sessionId,
            mode = mode.name,
            guardMode = ready.effectiveGuardMode.name,
            startAtMillis = now,
            plannedEndAtMillis = plannedEndAtMillis,
            actualEndAtMillis = null,
            state = SessionState.STARTING.name,
            policySnapshotJson = "{\"mode\":\"${mode.name}\",\"guard\":\"${ready.effectiveGuardMode.name}\"}",
            health = health.overallHealth.name
        )
        restSessionDao.upsert(session)

        if (ready.effectiveGuardMode == GuardMode.REAL) {
            when (val dndRes = dndController.enableOwnRule(sessionId)) {
                is DndResult.Failure -> {
                    restSessionDao.upsert(session.copy(state = SessionState.FAILED.name, actualEndAtMillis = System.currentTimeMillis(), health = "DEGRADED"))
                    return Result.failure(IllegalStateException(dndRes.reason))
                }
                is DndResult.Success -> Unit
            }

            // Schedule normal session end reminder (or safety cap reminder if manual)
            val endPlanId = UUID.randomUUID().toString()
            val endPlan = WakePlanEntity(
                id = endPlanId,
                sessionId = sessionId,
                eventId = null,
                planType = "SESSION_END",
                revision = 1,
                targetAtMillis = effectiveEndMillis,
                latestSafeWakeAtMillis = effectiveEndMillis,
                state = "PENDING",
                alarmIdentity = "letmesleep://alarm/plan/$endPlanId",
                title = if (mode == RestMode.NIGHT) "夜间睡眠结束" else "小憩结束",
                reason = if (plannedEndAtMillis != null) "到达计划结束时间" else "到达最长安全保护时限"
            )
            outboxProcessor.enqueueSchedule(endPlan)
            val errors = outboxProcessor.flushPending()
            if (errors.isNotEmpty()) {
                dndController.disableOwnRule()
                restSessionDao.upsert(session.copy(state = SessionState.FAILED.name, actualEndAtMillis = System.currentTimeMillis(), health = "DEGRADED"))
                return Result.failure(IllegalStateException("闹钟调度失败，已回滚勿扰规则: ${errors.first()}"))
            }
        }

        session = session.copy(state = SessionState.ACTIVE.name)
        restSessionDao.upsert(session)
        return Result.success(session)
    }

    suspend fun endActiveSession(): Result<Unit> {
        val active = restSessionDao.getActiveSession() ?: return Result.success(Unit)
        restSessionDao.upsert(active.copy(state = SessionState.ENDING.name))

        val plans = wakePlanDao.getActivePlansForSession(active.id)
        for (plan in plans) {
            outboxProcessor.enqueueCancel(plan)
        }
        outboxProcessor.flushPending()

        dndController.disableOwnRule()
        alarmSoundPlayer.stopAlarmSound()

        restSessionDao.upsert(
            active.copy(
                state = SessionState.COMPLETED.name,
                actualEndAtMillis = System.currentTimeMillis()
            )
        )
        return Result.success(Unit)
    }

    suspend fun handleWakeAction(
        sessionId: String,
        guardMode: String,
        eventId: String,
        revision: Int,
        action: WakeAction,
        targetWakeAtMillis: Long?,
        latestSafeWakeAtMillis: Long?,
        title: String,
        reason: String
    ) {
        // Cancel older plans for the same event whenever event updates/cancels/defers
        val existingPlans = wakePlanDao.getActivePlansForEvent(eventId)
        for (old in existingPlans) {
            if (old.revision < revision || action == WakeAction.IGNORE_TO_SUMMARY || action == WakeAction.DEFER_TO_SESSION_END) {
                outboxProcessor.enqueueCancel(old)
            }
        }

        if (guardMode != GuardMode.REAL.name) {
            outboxProcessor.flushPending()
            return
        }

        when (action) {
            WakeAction.WAKE_IMMEDIATE, WakeAction.SCHEDULE_WAKE -> {
                val target = targetWakeAtMillis ?: System.currentTimeMillis()
                val planId = UUID.randomUUID().toString()
                val plan = WakePlanEntity(
                    id = planId,
                    sessionId = sessionId,
                    eventId = eventId,
                    planType = "EVENT_WAKE",
                    revision = revision,
                    targetAtMillis = target,
                    latestSafeWakeAtMillis = latestSafeWakeAtMillis ?: target,
                    state = "PENDING",
                    alarmIdentity = "letmesleep://alarm/plan/$planId",
                    title = title,
                    reason = reason
                )
                outboxProcessor.enqueueSchedule(plan)
            }
            WakeAction.DEFER_TO_SESSION_END, WakeAction.IGNORE_TO_SUMMARY -> Unit
        }
        val errors = outboxProcessor.flushPending()
        if (errors.isNotEmpty()) {
            markSessionDegraded("闹钟调度失败: ${errors.first()}")
        }
    }

    suspend fun markSessionDegraded(cause: String) {
        val active = restSessionDao.getActiveSession() ?: return
        if (active.guardMode == GuardMode.REAL.name) {
            dndController.disableOwnRule()
        }
        restSessionDao.upsert(active.copy(state = SessionState.DEGRADED.name, health = "DEGRADED"))
        coverageGapDao.insert(
            CoverageGapEntity(
                id = UUID.randomUUID().toString(),
                sessionId = active.id,
                startAtMillis = System.currentTimeMillis(),
                endAtMillis = null,
                cause = cause,
                severity = "HIGH"
            )
        )
    }

    suspend fun reconcileOnStartupOrSystemChange() {
        val active = restSessionDao.getActiveSession() ?: return
        if (active.guardMode == GuardMode.REAL.name) {
            val errors = outboxProcessor.reconcileActiveSession(active.id, System.currentTimeMillis())
            if (errors.isNotEmpty()) {
                markSessionDegraded("重启/系统变更对账失败: ${errors.first()}")
            }
        }
    }
}
