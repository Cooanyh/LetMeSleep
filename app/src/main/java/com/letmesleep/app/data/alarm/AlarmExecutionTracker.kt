package com.letmesleep.app.data.alarm

import androidx.room.withTransaction
import com.letmesleep.app.data.db.AlarmExecutionDao
import com.letmesleep.app.data.db.AlarmExecutionRecordEntity
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.domain.security.SensitiveTextRedactor
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AlarmExecutionTracker(
    private val dao: AlarmExecutionDao,
    private val database: LetMeSleepDatabase? = null
) {
    private val mutex = Mutex()

    private suspend fun <T> runSerializedTransaction(block: suspend () -> T): T {
        return mutex.withLock {
            if (database != null) {
                database.withTransaction { block() }
            } else {
                block()
            }
        }
    }

    suspend fun recordRegistered(
        sessionId: String?,
        planId: String,
        revision: Int,
        planType: String,
        targetAtMillis: Long,
        scheduleSuccess: Boolean,
        failureReason: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ) = runSerializedTransaction {
        val existing = dao.getLatestForPlan(planId, revision)
        val safeFailure = failureReason?.let { SensitiveTextRedactor.redact(it).take(160) }
        if (existing == null) {
            dao.upsert(
                AlarmExecutionRecordEntity(
                    id = recordId(planId, revision),
                    sessionId = sessionId,
                    planId = planId,
                    revision = revision,
                    planType = planType,
                    createdAtMillis = nowMillis,
                    targetAtMillis = targetAtMillis,
                    scheduleSuccess = scheduleSuccess,
                    status = if (scheduleSuccess) STATUS_REGISTERED else STATUS_FAILED,
                    terminationReason = if (scheduleSuccess) null else safeFailure,
                    updatedAtMillis = nowMillis,
                    scheduledAtMillis = nowMillis
                )
            )
            return@runSerializedTransaction
        }

        // Preserve terminal or post-trigger states; only allow FAILED pre-trigger schedule retry -> REGISTERED
        val canUpdateStatus = existing.status !in TERMINAL_STATES &&
            existing.status !in POST_TRIGGER_STATES &&
            (existing.status != STATUS_FAILED || existing.callbackArrivedAtMillis == null)

        val nextStatus = if (canUpdateStatus) {
            if (scheduleSuccess) STATUS_REGISTERED else STATUS_FAILED
        } else {
            existing.status
        }
        val nextTermination = if (canUpdateStatus) {
            if (scheduleSuccess) null else safeFailure
        } else {
            existing.terminationReason
        }
        dao.upsert(
            existing.copy(
                sessionId = existing.sessionId ?: sessionId,
                scheduleSuccess = scheduleSuccess,
                scheduledAtMillis = existing.scheduledAtMillis ?: nowMillis,
                status = nextStatus,
                terminationReason = nextTermination,
                updatedAtMillis = maxOf(existing.updatedAtMillis, nowMillis)
            )
        )
    }

    suspend fun recordSystemTriggered(
        planId: String,
        revision: Int,
        sessionId: String? = null,
        planType: String = "EVENT_WAKE",
        targetAtMillis: Long = 0L,
        screenInteractive: Boolean? = null,
        nowMillis: Long = System.currentTimeMillis()
    ) = runSerializedTransaction {
        val existing = dao.getLatestForPlan(planId, revision)
        val base = existing ?: AlarmExecutionRecordEntity(
            id = recordId(planId, revision),
            sessionId = sessionId,
            planId = planId,
            revision = revision,
            planType = planType,
            createdAtMillis = nowMillis,
            targetAtMillis = targetAtMillis,
            status = STATUS_SYSTEM_TRIGGERED,
            updatedAtMillis = nowMillis
        )
        val delay = if (base.targetAtMillis > 0L) nowMillis - base.targetAtMillis else null
        val screenState = when (screenInteractive) {
            true -> "INTERACTIVE"
            false -> "NON_INTERACTIVE"
            null -> "UNKNOWN"
        }
        val resolvedScreenState = if (base.screenStateAtTrigger != "UNKNOWN") {
            base.screenStateAtTrigger
        } else {
            screenState
        }
        val preserveStatus = base.status in TERMINAL_STATES ||
            base.status == STATUS_AUDIO_PLAYED ||
            base.status == STATUS_FAILED

        dao.upsert(
            base.copy(
                sessionId = base.sessionId ?: sessionId,
                callbackArrivedAtMillis = base.callbackArrivedAtMillis ?: nowMillis,
                actualDelayMillis = base.actualDelayMillis ?: delay,
                screenStateAtTrigger = resolvedScreenState,
                status = if (preserveStatus) base.status else STATUS_SYSTEM_TRIGGERED,
                updatedAtMillis = maxOf(base.updatedAtMillis, nowMillis)
            )
        )
    }

    suspend fun recordForegroundServiceStarted(
        planId: String,
        revision: Int,
        nowMillis: Long = System.currentTimeMillis(),
        sessionId: String? = null,
        planType: String = "EVENT_WAKE",
        targetAtMillis: Long = 0L
    ) = runSerializedTransaction {
        val existing = dao.getLatestForPlan(planId, revision) ?: AlarmExecutionRecordEntity(
            id = recordId(planId, revision),
            sessionId = sessionId,
            planId = planId,
            revision = revision,
            planType = planType,
            createdAtMillis = nowMillis,
            targetAtMillis = targetAtMillis,
            status = STATUS_SYSTEM_TRIGGERED,
            updatedAtMillis = nowMillis
        )
        dao.upsert(
            existing.copy(
                foregroundServiceStartedAtMillis = existing.foregroundServiceStartedAtMillis ?: nowMillis,
                updatedAtMillis = maxOf(existing.updatedAtMillis, nowMillis)
            )
        )
    }

    suspend fun recordAudioStarted(
        planId: String,
        revision: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) = runSerializedTransaction {
        val existing = dao.getLatestForPlan(planId, revision) ?: return@runSerializedTransaction
        val isTerminal = existing.status in TERMINAL_STATES || existing.status == STATUS_FAILED
        dao.upsert(
            existing.copy(
                audioRequestedAtMillis = existing.audioRequestedAtMillis ?: nowMillis,
                audioStartedAtMillis = existing.audioStartedAtMillis ?: nowMillis,
                observableAudioStarted = true,
                status = if (isTerminal) existing.status else STATUS_AUDIO_PLAYED,
                updatedAtMillis = maxOf(existing.updatedAtMillis, nowMillis)
            )
        )
    }

    suspend fun recordAudioFailed(
        planId: String,
        revision: Int,
        reason: String,
        nowMillis: Long = System.currentTimeMillis()
    ) = runSerializedTransaction {
        val existing = dao.getLatestForPlan(planId, revision) ?: return@runSerializedTransaction
        val safeReason = SensitiveTextRedactor.redact(reason).take(160)
        // Never overwrite USER_ACKNOWLEDGED or CANCELLED/EXPIRED/IGNORED_STALE;
        // if audio was never started, ensure status is not marked AUDIO_PLAYED.
        val nextStatus = when {
            existing.status in TERMINAL_STATES -> existing.status
            existing.status == STATUS_AUDIO_PLAYED && existing.audioStartedAtMillis == null -> STATUS_SYSTEM_TRIGGERED
            else -> existing.status
        }
        dao.upsert(
            existing.copy(
                audioRequestedAtMillis = existing.audioRequestedAtMillis ?: nowMillis,
                observableAudioStarted = existing.observableAudioStarted ?: false,
                audioFailureReason = existing.audioFailureReason ?: safeReason,
                status = nextStatus,
                updatedAtMillis = maxOf(existing.updatedAtMillis, nowMillis)
            )
        )
    }

    suspend fun recordRingingActivityShown(
        planId: String,
        revision: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) = runSerializedTransaction {
        val existing = dao.getLatestForPlan(planId, revision) ?: return@runSerializedTransaction
        // UI display records visual timestamp only; NEVER marks audio as started or overrides audio failure.
        dao.upsert(
            existing.copy(
                ringingActivityShownAtMillis = existing.ringingActivityShownAtMillis ?: nowMillis,
                updatedAtMillis = maxOf(existing.updatedAtMillis, nowMillis)
            )
        )
    }

    suspend fun recordUserStopped(
        planId: String,
        revision: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) = runSerializedTransaction {
        val existing = dao.getLatestForPlan(planId, revision) ?: return@runSerializedTransaction
        val nextStatus = if (existing.status in setOf(STATUS_CANCELLED, STATUS_EXPIRED, STATUS_IGNORED_STALE)) {
            existing.status
        } else {
            STATUS_USER_ACKNOWLEDGED
        }
        dao.upsert(
            existing.copy(
                userStoppedAtMillis = existing.userStoppedAtMillis ?: nowMillis,
                status = nextStatus,
                updatedAtMillis = maxOf(existing.updatedAtMillis, nowMillis)
            )
        )
    }

    suspend fun recordTerminated(
        planId: String,
        revision: Int,
        status: String,
        reason: String,
        sessionId: String? = null,
        planType: String = "EVENT_WAKE",
        targetAtMillis: Long = 0L,
        nowMillis: Long = System.currentTimeMillis()
    ) = runSerializedTransaction {
        val safeReason = SensitiveTextRedactor.redact(reason).take(160)
        val existing = dao.getLatestForPlan(planId, revision)
        val base = existing ?: AlarmExecutionRecordEntity(
            id = recordId(planId, revision),
            sessionId = sessionId,
            planId = planId,
            revision = revision,
            planType = planType,
            createdAtMillis = nowMillis,
            targetAtMillis = targetAtMillis,
            status = status,
            updatedAtMillis = nowMillis
        )
        // Once user acknowledged or already in another terminal state, do not overwrite status.
        val keepExistingTerminal = existing != null && existing.status in TERMINAL_STATES
        dao.upsert(
            base.copy(
                status = if (keepExistingTerminal) existing!!.status else status,
                terminationReason = if (keepExistingTerminal) existing?.terminationReason ?: safeReason else safeReason,
                updatedAtMillis = maxOf(base.updatedAtMillis, nowMillis)
            )
        )
    }

    companion object {
        const val STATUS_REGISTERED = "REGISTERED"
        const val STATUS_SYSTEM_TRIGGERED = "SYSTEM_TRIGGERED"
        const val STATUS_AUDIO_PLAYED = "AUDIO_PLAYED"
        const val STATUS_USER_ACKNOWLEDGED = "USER_ACKNOWLEDGED"
        const val STATUS_CANCELLED = "CANCELLED"
        const val STATUS_EXPIRED = "EXPIRED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_IGNORED_STALE = "IGNORED_STALE"

        private val POST_TRIGGER_STATES = setOf(
            STATUS_SYSTEM_TRIGGERED,
            STATUS_AUDIO_PLAYED
        )

        private val TERMINAL_STATES = setOf(
            STATUS_USER_ACKNOWLEDGED,
            STATUS_CANCELLED,
            STATUS_EXPIRED,
            STATUS_IGNORED_STALE
        )

        fun recordId(planId: String, revision: Int): String = "$planId:$revision"
    }
}
