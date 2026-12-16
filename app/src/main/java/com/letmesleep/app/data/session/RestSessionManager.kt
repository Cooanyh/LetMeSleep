package com.letmesleep.app.data.session

import com.letmesleep.app.data.alarm.AlarmExecutionTracker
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
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.model.AppDndRuleStatus
import com.letmesleep.app.domain.model.CapabilityStatus
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.domain.session.RestSessionStateMachine
import com.letmesleep.app.domain.session.SessionStartOutcome
import com.letmesleep.app.domain.session.SessionStartRequest
import com.letmesleep.app.domain.session.SessionState
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class RestSessionManager(
    private val restSessionDao: RestSessionDao,
    private val wakePlanDao: WakePlanDao,
    private val eventDao: EventDao,
    private val coverageGapDao: CoverageGapDao,
    private val outboxProcessor: OutboxProcessor,
    private val dndController: DndController,
    private val diagnostics: PermissionDiagnostics? = null,
    private val alarmSoundPlayer: AlarmSoundPlayer? = null,
    private val stateMachine: RestSessionStateMachine = RestSessionStateMachine(),
    private val settingsRepository: AppSettingsRepository? = null,
    private val alarmExecutionTracker: AlarmExecutionTracker? = null,
    private val healthProvider: (suspend (AppDndRuleStatus) -> SystemHealthSnapshot)? = null,
    private val onSessionEnded: (suspend (sessionId: String) -> Unit)? = null,
    private val onStopRingingPlan: ((planId: String?) -> Unit)? = null
) {
    private val sessionTransitionMutex = Mutex()

    suspend fun startSession(
        mode: RestMode,
        requestedGuardMode: GuardMode,
        plannedEndAtMillis: Long?,
        maxSafetyCapMinutes: Int = if (mode == RestMode.NIGHT) 12 * 60 else 180
    ): Result<RestSessionEntity> = sessionTransitionMutex.withLock {
        val nonTerminal = restSessionDao.getNonTerminalSession()
        if (nonTerminal?.state == SessionState.ENDING.name) {
            val finishRes = finishEndingSessionLocked(nonTerminal)
            if (finishRes.isFailure) {
                return@withLock Result.failure(
                    finishRes.exceptionOrNull() ?: IllegalStateException("上一会话退出清理尚未完成，暂无法开启新会话")
                )
            }
        } else if (nonTerminal?.state == SessionState.STARTING.name) {
            rollbackStartingSessionLocked(nonTerminal)
        }

        val existing = restSessionDao.getActiveSession()
        val currentState = existing?.let { runCatching { SessionState.valueOf(it.state) }.getOrNull() }
        val settings = settingsRepository?.settings?.firstOrNull() ?: AppSettings()
        val dndStatus = dndController.inspectStatus()
        val health = when {
            healthProvider != null -> healthProvider.invoke(dndStatus)
            diagnostics != null && settingsRepository != null ->
                diagnostics.inspectAndSyncVerification(settingsRepository, settings, dndStatus)
            diagnostics != null ->
                diagnostics.inspect(dndStatus, settings = settings)
            else -> return@withLock Result.failure(IllegalStateException("PermissionDiagnostics 未初始化"))
        }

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
            return@withLock Result.failure(IllegalStateException(outcome.reason))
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
            health = health.overallHealth.name,
            watchIntentSnapshot = settings.watchIntentText.takeIf { it.isNotBlank() },
            watchIntentOneTime = settings.watchIntentOneTime
        )
        restSessionDao.upsert(session)

        if (ready.effectiveGuardMode == GuardMode.REAL) {
            when (val dndRes = dndController.enableOwnRule(sessionId)) {
                is DndResult.Failure -> {
                    restSessionDao.upsert(session.copy(state = SessionState.FAILED.name, actualEndAtMillis = System.currentTimeMillis(), health = "DEGRADED"))
                    return@withLock Result.failure(IllegalStateException(dndRes.reason))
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
                val disableRes = dndController.disableOwnRule()
                if (disableRes is DndResult.Failure) {
                    coverageGapDao.insert(
                        CoverageGapEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = sessionId,
                            startAtMillis = System.currentTimeMillis(),
                            endAtMillis = null,
                            cause = "启动闹钟失败后回滚勿扰规则失败: ${disableRes.reason}",
                            severity = "HIGH"
                        )
                    )
                }
                restSessionDao.upsert(session.copy(state = SessionState.FAILED.name, actualEndAtMillis = System.currentTimeMillis(), health = "DEGRADED"))
                return@withLock Result.failure(
                    IllegalStateException(
                        if (disableRes is DndResult.Failure) {
                            "闹钟调度失败且回滚勿扰失败(${disableRes.reason}): ${errors.first()}"
                        } else {
                            "闹钟调度失败，已回滚勿扰规则: ${errors.first()}"
                        }
                    )
                )
            }
        }

        session = session.copy(state = SessionState.ACTIVE.name)
        restSessionDao.upsert(session)
        Result.success(session)
    }

    suspend fun extendActiveSession(extraMinutes: Int): Result<RestSessionEntity> = sessionTransitionMutex.withLock {
        if (extraMinutes <= 0) {
            return@withLock Result.failure(IllegalArgumentException("延长时间必须大于 0 分钟"))
        }
        val active = restSessionDao.getActiveSession()
            ?: return@withLock Result.failure(IllegalStateException("当前没有进行中的休息会话"))
        if (active.state != SessionState.ACTIVE.name) {
            return@withLock Result.failure(IllegalStateException("当前会话状态不支持延长"))
        }
        val currentEnd = active.plannedEndAtMillis
            ?: return@withLock Result.failure(IllegalStateException("自然醒会话无需延长定时"))

        val newEndMillis = currentEnd + extraMinutes * 60_000L
        val updatedRows = restSessionDao.updatePlannedEndIfActive(active.id, newEndMillis)
        if (updatedRows == 0) {
            return@withLock Result.failure(IllegalStateException("会话状态已变更，无法延长时间"))
        }
        val updatedSession = active.copy(plannedEndAtMillis = newEndMillis)

        if (active.guardMode == GuardMode.REAL.name) {
            val allPlans = wakePlanDao.getPlansForSessionSync(active.id)
                .filter { it.state in setOf("PENDING", "SCHEDULED", "FIRING") }
            allPlans.filter { it.planType == "SESSION_END" }.forEach { oldPlan ->
                if (oldPlan.state == "FIRING") {
                    onStopRingingPlan?.invoke(oldPlan.id)
                }
                outboxProcessor.enqueueCancel(oldPlan)
            }
            val newPlanId = UUID.randomUUID().toString()
            val mode = runCatching { RestMode.valueOf(active.mode) }.getOrDefault(RestMode.NAP)
            val nextRevision = (allPlans.filter { it.planType == "SESSION_END" }.maxOfOrNull { it.revision } ?: 1) + 1
            outboxProcessor.enqueueSchedule(
                WakePlanEntity(
                    id = newPlanId,
                    sessionId = active.id,
                    eventId = null,
                    planType = "SESSION_END",
                    revision = nextRevision,
                    targetAtMillis = newEndMillis,
                    latestSafeWakeAtMillis = newEndMillis,
                    state = "PENDING",
                    alarmIdentity = "letmesleep://alarm/plan/$newPlanId",
                    title = if (mode == RestMode.NIGHT) "夜间睡眠结束" else "小憩结束",
                    reason = "已延长 ${extraMinutes} 分钟，到达计划结束时间"
                )
            )
            val errors = outboxProcessor.flushPending()
            if (errors.isNotEmpty()) {
                markSessionDegradedLocked("延长会话闹钟调度失败: ${errors.first()}")
                return@withLock Result.failure(IllegalStateException("延长闹钟调度失败: ${errors.first()}"))
            }
        }
        Result.success(updatedSession)
    }

    suspend fun endActiveSession(): Result<Unit> {
        return endActiveSessionAndReturnId().map { }
    }

    suspend fun endActiveSessionAndReturnId(): Result<String?> = sessionTransitionMutex.withLock {
        val nonTerminal = restSessionDao.getNonTerminalSession() ?: return@withLock Result.success(null)
        if (nonTerminal.state == SessionState.STARTING.name) {
            rollbackStartingSessionLocked(nonTerminal)
            return@withLock Result.success(nonTerminal.id)
        }
        finishEndingSessionLocked(nonTerminal)
    }

    private suspend fun finishEndingSessionLocked(active: RestSessionEntity): Result<String?> {
        restSessionDao.upsert(active.copy(state = SessionState.ENDING.name))

        val plans = wakePlanDao.getPlansForSessionSync(active.id)
            .filter { it.state in setOf("PENDING", "SCHEDULED", "FIRING") }
        for (plan in plans) {
            outboxProcessor.enqueueCancel(plan)
        }
        val outboxErrors = outboxProcessor.flushPending()

        onStopRingingPlan?.invoke(null)
        alarmSoundPlayer?.stopAlarmSound()

        val dndRes = if (active.guardMode == GuardMode.REAL.name) {
            dndController.disableOwnRule()
        } else {
            DndResult.Success("shadow")
        }

        if (outboxErrors.isNotEmpty()) {
            coverageGapDao.insert(
                CoverageGapEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = active.id,
                    startAtMillis = System.currentTimeMillis(),
                    endAtMillis = null,
                    cause = "结束会话取消闹钟失败: ${outboxErrors.first()}",
                    severity = "HIGH"
                )
            )
        }

        if (dndRes is DndResult.Failure) {
            coverageGapDao.insert(
                CoverageGapEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = active.id,
                    startAtMillis = System.currentTimeMillis(),
                    endAtMillis = null,
                    cause = "结束会话退出本应用勿扰规则失败: ${dndRes.reason}",
                    severity = "HIGH"
                )
            )
            restSessionDao.upsert(
                active.copy(
                    state = SessionState.DEGRADED.name,
                    health = "DEGRADED",
                    actualEndAtMillis = null
                )
            )
            return Result.failure(IllegalStateException("结束会话时关闭勿扰失败，请恢复权限后重试结束: ${dndRes.reason}"))
        }

        restSessionDao.upsert(
            active.copy(
                state = SessionState.COMPLETED.name,
                actualEndAtMillis = System.currentTimeMillis()
            )
        )
        onSessionEnded?.invoke(active.id)
        if (active.watchIntentOneTime) {
            settingsRepository?.clearWatchIntentIfOneTime()
        }
        return Result.success(active.id)
    }

    private suspend fun rollbackStartingSessionLocked(starting: RestSessionEntity) {
        val now = System.currentTimeMillis()
        val plans = wakePlanDao.getPlansForSessionSync(starting.id)
            .filter { it.state in setOf("PENDING", "SCHEDULED", "FIRING") }
        for (plan in plans) {
            outboxProcessor.enqueueCancel(plan)
        }
        outboxProcessor.flushPending()
        onStopRingingPlan?.invoke(null)
        alarmSoundPlayer?.stopAlarmSound()
        if (starting.guardMode == GuardMode.REAL.name) {
            dndController.disableOwnRule()
        }
        restSessionDao.upsert(
            starting.copy(
                state = SessionState.FAILED.name,
                actualEndAtMillis = now,
                health = "DEGRADED"
            )
        )
        coverageGapDao.insert(
            CoverageGapEntity(
                id = UUID.randomUUID().toString(),
                sessionId = starting.id,
                startAtMillis = now,
                endAtMillis = now,
                cause = "上次会话在启动过程中被中断，已自动回滚并清理勿扰/计划",
                severity = "MEDIUM"
            )
        )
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
    ) = sessionTransitionMutex.withLock {
        val session = restSessionDao.getById(sessionId) ?: return@withLock
        if (session.state !in setOf(
                SessionState.STARTING.name,
                SessionState.ACTIVE.name,
                SessionState.DEGRADED.name,
                SessionState.RECOVERING.name
            )
        ) {
            return@withLock
        }

        val liveEvent = eventDao.getEventById(eventId)
        if (liveEvent != null) {
            if (liveEvent.revision > revision) {
                return@withLock
            }
            if (liveEvent.status in setOf("CANCELLED", "RESOLVED") &&
                action !in setOf(WakeAction.IGNORE_TO_SUMMARY, WakeAction.DEFER_TO_SESSION_END)
            ) {
                return@withLock
            }
        }

        val exceedsPlannedWake = action == WakeAction.SCHEDULE_WAKE &&
            session.plannedEndAtMillis != null &&
            (targetWakeAtMillis ?: Long.MAX_VALUE) >= session.plannedEndAtMillis

        // Cancel older plans (or same-revision plans on defer/ignore/exceed) including FIRING plans
        val existingPlans = wakePlanDao.getActivePlansForEvent(eventId)
        for (old in existingPlans) {
            val shouldCancel = old.revision < revision ||
                (old.revision == revision && (
                    exceedsPlannedWake ||
                        action == WakeAction.IGNORE_TO_SUMMARY ||
                        action == WakeAction.DEFER_TO_SESSION_END
                    ))
            if (shouldCancel) {
                if (old.state == "FIRING") {
                    onStopRingingPlan?.invoke(old.id)
                }
                outboxProcessor.enqueueCancel(old)
            }
        }

        if (guardMode != GuardMode.REAL.name || session.guardMode != GuardMode.REAL.name || exceedsPlannedWake) {
            outboxProcessor.flushPending()
            return@withLock
        }

        when (action) {
            WakeAction.WAKE_IMMEDIATE, WakeAction.SCHEDULE_WAKE -> {
                // Idempotent guard: do not schedule duplicate plan for same eventId + revision
                val alreadyExists = existingPlans.any {
                    it.revision == revision && it.state in setOf("PENDING", "SCHEDULED", "FIRING")
                }
                if (alreadyExists) {
                    outboxProcessor.flushPending()
                    return@withLock
                }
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
            markSessionDegradedLocked("闹钟调度失败: ${errors.first()}")
        }
    }

    suspend fun handleListenerDisconnected(): Boolean = sessionTransitionMutex.withLock {
        val active = restSessionDao.getActiveSession() ?: return@withLock false
        markSessionDegradedLocked("通知监听服务断开，已自动退出本应用勿扰规则")
        true
    }

    suspend fun markSessionDegraded(cause: String) = sessionTransitionMutex.withLock {
        markSessionDegradedLocked(cause)
    }

    private suspend fun markSessionDegradedLocked(cause: String) {
        val active = restSessionDao.getActiveSession() ?: return
        var finalCause = cause
        if (active.guardMode == GuardMode.REAL.name) {
            val dndRes = dndController.disableOwnRule()
            if (dndRes is DndResult.Failure) {
                finalCause = "$cause（且退出勿扰失败: ${dndRes.reason}）"
            }
        }
        restSessionDao.upsert(active.copy(state = SessionState.DEGRADED.name, health = "DEGRADED"))
        coverageGapDao.insert(
            CoverageGapEntity(
                id = UUID.randomUUID().toString(),
                sessionId = active.id,
                startAtMillis = System.currentTimeMillis(),
                endAtMillis = null,
                cause = finalCause,
                severity = "HIGH"
            )
        )
    }

    suspend fun reconcileOnStartupOrSystemChange() = sessionTransitionMutex.withLock {
        val nonTerminal = restSessionDao.getNonTerminalSession()
        if (nonTerminal == null) {
            outboxProcessor.flushPending()
            if (dndController.inspectStatus() == AppDndRuleStatus.ENABLED) {
                dndController.disableOwnRule()
            }
            return@withLock
        }

        when (nonTerminal.state) {
            SessionState.ENDING.name -> {
                finishEndingSessionLocked(nonTerminal)
                return@withLock
            }
            SessionState.STARTING.name -> {
                rollbackStartingSessionLocked(nonTerminal)
                return@withLock
            }
        }

        val now = System.currentTimeMillis()
        // Clean up any stale FIRING plans left over from process death/reboot mid-ring
        val firingPlans = wakePlanDao.getFiringPlansForSession(nonTerminal.id)
        for (plan in firingPlans) {
            val expired = wakePlanDao.markPlanExpiredIfActive(plan.id)
            if (expired > 0) {
                alarmExecutionTracker?.recordTerminated(
                    planId = plan.id,
                    revision = plan.revision,
                    status = AlarmExecutionTracker.STATUS_EXPIRED,
                    reason = "进程重启/系统变更清理遗留响铃状态",
                    sessionId = plan.sessionId,
                    planType = plan.planType,
                    targetAtMillis = plan.targetAtMillis,
                    nowMillis = now
                )
            }
        }

        if (nonTerminal.guardMode == GuardMode.REAL.name) {
            val settings = settingsRepository?.settings?.firstOrNull() ?: AppSettings()
            val dndStatus = dndController.inspectStatus()
            val health = when {
                healthProvider != null -> healthProvider.invoke(dndStatus)
                diagnostics != null && settingsRepository != null ->
                    diagnostics.inspectAndSyncVerification(settingsRepository, settings, dndStatus)
                diagnostics != null ->
                    diagnostics.inspect(dndStatus, settings = settings)
                else -> null
            }
            val disconnected = health != null && health.notificationListenerState != ListenerConnectionState.CONNECTED
            val exactAlarmRevoked = health != null && health.exactAlarm != CapabilityStatus.GRANTED
            if ((disconnected || exactAlarmRevoked) && nonTerminal.state != SessionState.DEGRADED.name) {
                val reason = if (exactAlarmRevoked) {
                    "检测到精确闹钟权限被撤销，已自动退出本应用勿扰规则"
                } else {
                    "检测到通知监听服务未连接，已自动退出本应用勿扰规则"
                }
                markSessionDegradedLocked(reason)
            } else if (!disconnected && !exactAlarmRevoked && nonTerminal.state == SessionState.ACTIVE.name) {
                // Re-assert own DND rule after reboot / package replace if healthy
                val dndRes = dndController.enableOwnRule(nonTerminal.id)
                if (dndRes is DndResult.Failure) {
                    markSessionDegradedLocked("重启恢复勿扰规则失败: ${dndRes.reason}")
                }
            }
            // Losing notification access must not lose the user's scheduled wake-up.
            val errors = outboxProcessor.reconcileActiveSession(nonTerminal.id, now)
            if (errors.isNotEmpty()) {
                markSessionDegradedLocked("重启/系统变更对账失败: ${errors.first()}")
            }
        }
    }
}
