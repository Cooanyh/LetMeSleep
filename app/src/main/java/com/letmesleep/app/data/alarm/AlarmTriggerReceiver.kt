package com.letmesleep.app.data.alarm

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.R
import com.letmesleep.app.feature.ringing.RingingActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

class AlarmTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? LetMeSleepApp ?: return
        AlarmChannels.ensureChannels(context)

        when (intent.action) {
            ACTION_TRIGGER_TEST_ALARM -> {
                acquireBriefWakeLock(context)
                app.container.testAlarmController.markFired()
                val fgsResult = runCatching {
                    AlarmRingingService.start(
                        context = context,
                        notificationId = 2001,
                        planId = null,
                        title = "测试唤醒闹钟",
                        reason = "T0 用户主动触发的真实闹钟测试",
                        latestSafeWakeAtMillis = null,
                        repeatCount = 0,
                        isTest = true
                    )
                }
                if (fgsResult.isFailure) {
                    val fallbackNonce = UUID.randomUUID().toString()
                    val token = AlarmRingingService.buildToken(null, 0, true, 0, fallbackNonce)
                    app.container.alarmSoundPlayer.startAlarmSound()
                    showAlarmNotificationAndLaunch(
                        context = context,
                        notificationId = 2001,
                        planId = null,
                        title = "测试唤醒闹钟",
                        reason = "T0 用户主动触发的真实闹钟测试",
                        latestSafeWakeAtMillis = null,
                        repeatCount = 0,
                        isTest = true,
                        alarmToken = token
                    )
                }
            }
            ACTION_TRIGGER_WAKE_PLAN -> {
                val planId = intent.getStringExtra(EXTRA_PLAN_ID) ?: return
                acquireBriefWakeLock(context)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        verifyAndFirePlan(context, app, planId)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_STOP_ALARM -> {
                val planId = intent.getStringExtra(EXTRA_PLAN_ID)
                val alarmToken = intent.getStringExtra(EXTRA_ALARM_TOKEN)
                if (planId != null) {
                    AlarmRingingService.completePlan(context, planId, alarmToken)
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            val plan = app.container.database.wakePlanDao().getPlanById(planId)
                            if (plan != null) {
                                app.container.database.wakePlanDao().upsertPlan(plan.copy(state = "ACKNOWLEDGED"))
                                app.container.alarmExecutionTracker.recordUserStopped(plan.id, plan.revision)
                                if (plan.planType == "SESSION_END") {
                                    app.container.restSessionManager.endActiveSession()
                                }
                            }
                        } finally {
                            pendingResult.finish()
                        }
                    }
                } else {
                    AlarmRingingService.stop(context)
                    app.container.alarmSoundPlayer.stopAlarmSound()
                    val nm = context.getSystemService(NotificationManager::class.java)
                    nm?.cancel(2001)
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            app.container.dndController.disableProbeRule()
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
                if (planId != null && !AlarmRingingService.hasPendingAlarms()) {
                    val nm = context.getSystemService(NotificationManager::class.java)
                    nm?.cancel(2002)
                }
            }
            else -> {
                Log.w(TAG, "Unhandled alarm action")
            }
        }
    }

    internal suspend fun verifyAndFirePlan(context: Context, app: LetMeSleepApp, planId: String) {
        val db = app.container.database
        val tracker = app.container.alarmExecutionTracker
        val now = System.currentTimeMillis()
        val pm = context.getSystemService(PowerManager::class.java)
        val screenInteractive = runCatching { pm?.isInteractive }.getOrNull()

        val plan = db.wakePlanDao().getPlanById(planId) ?: return
        tracker.recordSystemTriggered(
            planId = plan.id,
            revision = plan.revision,
            sessionId = plan.sessionId,
            planType = plan.planType,
            targetAtMillis = plan.targetAtMillis,
            screenInteractive = screenInteractive,
            nowMillis = now
        )

        val session = db.restSessionDao().getById(plan.sessionId)
        if (session == null || session.state !in setOf("ACTIVE", "DEGRADED", "RECOVERING")) {
            tracker.recordTerminated(
                planId = plan.id,
                revision = plan.revision,
                status = AlarmExecutionTracker.STATUS_IGNORED_STALE,
                reason = "会话已结束或不存在 (state=${session?.state ?: "NONE"})",
                sessionId = plan.sessionId,
                planType = plan.planType,
                targetAtMillis = plan.targetAtMillis,
                nowMillis = now
            )
            return
        }
        if (plan.state != "SCHEDULED") {
            tracker.recordTerminated(
                planId = plan.id,
                revision = plan.revision,
                status = AlarmExecutionTracker.STATUS_IGNORED_STALE,
                reason = "计划状态非 SCHEDULED (state=${plan.state})",
                sessionId = plan.sessionId,
                planType = plan.planType,
                targetAtMillis = plan.targetAtMillis,
                nowMillis = now
            )
            return
        }

        if (now < plan.targetAtMillis - EARLY_TOLERANCE_MILLIS) {
            // Premature trigger: reschedule instead of ringing early
            app.container.outboxProcessor.enqueueSchedule(plan)
            app.container.outboxProcessor.flushPending()
            return
        }

        if (OutboxProcessor.isPlanExpired(plan.planType, plan.targetAtMillis, now)) {
            db.wakePlanDao().markPlanExpiredIfActive(plan.id)
            tracker.recordTerminated(
                planId = plan.id,
                revision = plan.revision,
                status = AlarmExecutionTracker.STATUS_EXPIRED,
                reason = "闹钟触发已超过允许延迟上限，按过期处理不响铃",
                sessionId = plan.sessionId,
                planType = plan.planType,
                targetAtMillis = plan.targetAtMillis,
                nowMillis = now
            )
            return
        }

        // Verify event revision & status if tied to an event
        if (plan.eventId != null) {
            val event = db.eventDao().getEventById(plan.eventId)
            if (event == null || event.revision != plan.revision || event.status in setOf("CANCELLED", "RESOLVED")) {
                db.wakePlanDao().upsertPlan(plan.copy(state = "CANCELLED"))
                tracker.recordTerminated(
                    planId = plan.id,
                    revision = plan.revision,
                    status = AlarmExecutionTracker.STATUS_IGNORED_STALE,
                    reason = "关联事件已取消、关闭或版本过期",
                    sessionId = plan.sessionId,
                    planType = plan.planType,
                    targetAtMillis = plan.targetAtMillis,
                    nowMillis = now
                )
                return
            }
        }

        // Atomically claim SCHEDULED -> FIRING to guarantee idempotency across concurrent triggers
        val claimedRows = db.wakePlanDao().claimPlanForFiring(plan.id, plan.revision)
        if (claimedRows == 0) {
            return
        }

        val triggerNonce = UUID.randomUUID().toString()
        val fgsResult = runCatching {
            AlarmRingingService.start(
                context = context,
                notificationId = 2002,
                planId = plan.id,
                title = plan.title,
                reason = plan.reason,
                latestSafeWakeAtMillis = plan.latestSafeWakeAtMillis,
                repeatCount = plan.repeatCount,
                isTest = false,
                revision = plan.revision,
                planType = plan.planType,
                triggerNonce = triggerNonce
            )
        }
        if (fgsResult.isFailure) {
            val token = AlarmRingingService.buildToken(
                plan.id,
                plan.revision,
                false,
                plan.repeatCount,
                triggerNonce
            )
            val playRes = AlarmPlaybackCoordinator.startPlayback(
                player = app.container.alarmSoundPlayer,
                isStopped = { AlarmRingingService.lastStoppedToken == token }
            )
            if (playRes.isSuccess) {
                tracker.recordAudioStarted(plan.id, plan.revision, System.currentTimeMillis())
            } else {
                tracker.recordAudioFailed(
                    plan.id,
                    plan.revision,
                    playRes.exceptionOrNull()?.message
                        ?: playRes.exceptionOrNull()?.javaClass?.simpleName
                        ?: "audio_fallback_failed",
                    System.currentTimeMillis()
                )
            }
            showAlarmNotificationAndLaunch(
                context = context,
                notificationId = 2002,
                planId = plan.id,
                title = plan.title,
                reason = plan.reason,
                latestSafeWakeAtMillis = plan.latestSafeWakeAtMillis,
                repeatCount = plan.repeatCount,
                isTest = false,
                revision = plan.revision,
                planType = plan.planType,
                alarmToken = token
            )
        }
    }

    private fun showAlarmNotificationAndLaunch(
        context: Context,
        notificationId: Int,
        planId: String?,
        title: String,
        reason: String,
        latestSafeWakeAtMillis: Long?,
        repeatCount: Int,
        isTest: Boolean,
        revision: Int = 0,
        planType: String? = null,
        alarmToken: String? = null
    ) {
        val fullScreenIntent = Intent(context, RingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(RingingActivity.EXTRA_PLAN_ID, planId)
            putExtra(RingingActivity.EXTRA_PLAN_TYPE, planType)
            putExtra(RingingActivity.EXTRA_TITLE, title)
            putExtra(RingingActivity.EXTRA_REASON, reason)
            putExtra(RingingActivity.EXTRA_LATEST_SAFE_MILLIS, latestSafeWakeAtMillis ?: -1L)
            putExtra(RingingActivity.EXTRA_REPEAT_COUNT, repeatCount)
            putExtra(RingingActivity.EXTRA_IS_TEST, isTest)
            putExtra(RingingActivity.EXTRA_REVISION, revision)
            if (alarmToken != null) {
                putExtra(RingingActivity.EXTRA_ALARM_TOKEN, alarmToken)
            }
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(context, AlarmTriggerReceiver::class.java).apply {
            action = ACTION_STOP_ALARM
            putExtra(EXTRA_PLAN_ID, planId)
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 100,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, AlarmChannels.getActiveUrgentChannelId(context))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setContentIntent(fullScreenPendingIntent)
            .addAction(0, "停止响铃", stopPendingIntent)
            .setOngoing(true)
            .setAutoCancel(false)
        val notification = AlarmChannels.applyAlarmLockscreenPrivacy(
            context = context,
            builder = builder,
            isTest = isTest,
            displayTitle = title,
            reason = reason
        ).build()

        val nm = context.getSystemService(NotificationManager::class.java)
        runCatching { nm?.notify(notificationId, notification) }
        runCatching { context.startActivity(fullScreenIntent) }
    }

    private fun acquireBriefWakeLock(context: Context): PowerManager.WakeLock? {
        return runCatching {
            val pm = context.getSystemService(PowerManager::class.java) ?: return null
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "letmesleep:alarm_trigger").apply {
                acquire(15_000L)
            }
        }.getOrNull()
    }

    companion object {
        private const val TAG = "AlarmTriggerReceiver"
        private const val EARLY_TOLERANCE_MILLIS = 30_000L
        const val ACTION_TRIGGER_TEST_ALARM = "com.letmesleep.app.action.TRIGGER_TEST_ALARM"
        const val ACTION_TRIGGER_WAKE_PLAN = "com.letmesleep.app.action.TRIGGER_WAKE_PLAN"
        const val ACTION_STOP_ALARM = "com.letmesleep.app.action.STOP_ALARM"
        const val EXTRA_PLAN_ID = "extra_plan_id"
        const val EXTRA_ALARM_TOKEN = "extra_alarm_token"
    }
}
