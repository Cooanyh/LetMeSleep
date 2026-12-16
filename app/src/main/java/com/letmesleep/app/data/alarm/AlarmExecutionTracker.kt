package com.letmesleep.app.data.alarm

import com.letmesleep.app.data.db.AlarmExecutionDao
import com.letmesleep.app.data.db.AlarmExecutionRecordEntity
import java.util.UUID

class AlarmExecutionTracker(
    private val dao: AlarmExecutionDao
) {
    suspend fun recordRegistered(
        sessionId: String?,
        planId: String,
        revision: Int,
        planType: String,
        targetAtMillis: Long,
        scheduleSuccess: Boolean,
        failureReason: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val existing = dao.getLatestForPlan(planId, revision)
        val record = (existing ?: AlarmExecutionRecordEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            planId = planId,
            revision = revision,
            planType = planType,
            createdAtMillis = nowMillis,
            targetAtMillis = targetAtMillis,
            status = STATUS_REGISTERED,
            updatedAtMillis = nowMillis
        )).copy(
            scheduleSuccess = scheduleSuccess,
            status = if (scheduleSuccess) STATUS_REGISTERED else STATUS_FAILED,
            terminationReason = if (scheduleSuccess) null else failureReason?.take(160),
            updatedAtMillis = nowMillis
        )
        dao.upsert(record)
    }

    suspend fun recordSystemTriggered(
        planId: String,
        revision: Int,
        sessionId: String? = null,
        planType: String = "EVENT_WAKE",
        targetAtMillis: Long = 0L,
        screenInteractive: Boolean? = null,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val existing = dao.getLatestForPlan(planId, revision)
        val base = existing ?: AlarmExecutionRecordEntity(
            id = UUID.randomUUID().toString(),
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
        dao.upsert(
            base.copy(
                callbackArrivedAtMillis = base.callbackArrivedAtMillis ?: nowMillis,
                actualDelayMillis = base.actualDelayMillis ?: delay,
                screenStateAtTrigger = screenState,
                status = if (base.status in TERMINAL_OR_HIGHER_THAN_TRIGGERED) base.status else STATUS_SYSTEM_TRIGGERED,
                updatedAtMillis = nowMillis
            )
        )
    }

    suspend fun recordForegroundServiceStarted(
        planId: String,
        revision: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val existing = dao.getLatestForPlan(planId, revision) ?: return
        dao.upsert(
            existing.copy(
                foregroundServiceStartedAtMillis = existing.foregroundServiceStartedAtMillis ?: nowMillis,
                updatedAtMillis = nowMillis
            )
        )
    }

    suspend fun recordAudioStarted(
        planId: String,
        revision: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val existing = dao.getLatestForPlan(planId, revision) ?: return
        dao.upsert(
            existing.copy(
                audioStartedAtMillis = existing.audioStartedAtMillis ?: nowMillis,
                status = if (existing.status == STATUS_USER_ACKNOWLEDGED) existing.status else STATUS_AUDIO_PLAYED,
                updatedAtMillis = nowMillis
            )
        )
    }

    suspend fun recordAudioFailed(
        planId: String,
        revision: Int,
        reason: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val existing = dao.getLatestForPlan(planId, revision) ?: return
        dao.upsert(
            existing.copy(
                audioFailureReason = reason.take(160),
                updatedAtMillis = nowMillis
            )
        )
    }

    suspend fun recordRingingActivityShown(
        planId: String,
        revision: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val existing = dao.getLatestForPlan(planId, revision) ?: return
        dao.upsert(
            existing.copy(
                ringingActivityShownAtMillis = existing.ringingActivityShownAtMillis ?: nowMillis,
                updatedAtMillis = nowMillis
            )
        )
    }

    suspend fun recordUserStopped(
        planId: String,
        revision: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val existing = dao.getLatestForPlan(planId, revision) ?: return
        dao.upsert(
            existing.copy(
                userStoppedAtMillis = existing.userStoppedAtMillis ?: nowMillis,
                status = STATUS_USER_ACKNOWLEDGED,
                updatedAtMillis = nowMillis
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
    ) {
        val existing = dao.getLatestForPlan(planId, revision)
        val base = existing ?: AlarmExecutionRecordEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            planId = planId,
            revision = revision,
            planType = planType,
            createdAtMillis = nowMillis,
            targetAtMillis = targetAtMillis,
            status = status,
            updatedAtMillis = nowMillis
        )
        dao.upsert(
            base.copy(
                status = status,
                terminationReason = reason.take(160),
                updatedAtMillis = nowMillis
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

        private val TERMINAL_OR_HIGHER_THAN_TRIGGERED = setOf(
            STATUS_AUDIO_PLAYED,
            STATUS_USER_ACKNOWLEDGED
        )
    }
}
