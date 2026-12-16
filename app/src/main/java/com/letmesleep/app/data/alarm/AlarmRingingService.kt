package com.letmesleep.app.data.alarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.R
import com.letmesleep.app.feature.ringing.RingingActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID

class AlarmRingingService : Service() {

    private var screenWakeLock: PowerManager.WakeLock? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_RINGING -> {
                stopRingingAndSelf()
                return START_NOT_STICKY
            }
            ACTION_COMPLETE_PLAN -> {
                val app = applicationContext as? LetMeSleepApp
                val completedPlanId = intent.getStringExtra(EXTRA_PLAN_ID)
                val completedToken = intent.getStringExtra(EXTRA_ALARM_TOKEN)
                serviceScope.launch {
                    handleCompleteAndAdvance(app, completedPlanId, completedToken)
                }
                return START_NOT_STICKY
            }
            ACTION_START_RINGING -> {
                val app = applicationContext as? LetMeSleepApp
                AlarmChannels.ensureChannels(this)

                val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 2002)
                val planId = intent.getStringExtra(EXTRA_PLAN_ID)
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "唤醒闹钟"
                val reason = intent.getStringExtra(EXTRA_REASON) ?: "到达计划唤醒时间"
                val latestSafeMillis = intent.getLongExtra(EXTRA_LATEST_SAFE_MILLIS, -1L)
                val repeatCount = intent.getIntExtra(EXTRA_REPEAT_COUNT, 0)
                val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)
                val revision = intent.getIntExtra(EXTRA_REVISION, 0)
                val planType = intent.getStringExtra(EXTRA_PLAN_TYPE)
                val triggerNonce = intent.getStringExtra(EXTRA_TRIGGER_NONCE).orEmpty()
                val token = buildToken(planId, revision, isTest, repeatCount, triggerNonce)

                val request = RingingRequest(
                    token = token,
                    notificationId = notificationId,
                    planId = planId,
                    planType = planType,
                    title = title,
                    reason = reason,
                    latestSafeMillis = latestSafeMillis,
                    repeatCount = repeatCount,
                    isTest = isTest,
                    revision = revision
                )

                val currentActive = ringingQueue.active
                val initialDisplay = currentActive ?: request
                val initialPendingCount = if (currentActive != null && currentActive.token != request.token) {
                    ringingQueue.pendingCount() + 1
                } else {
                    ringingQueue.pendingCount()
                }
                val initialIntent = buildRingingActivityIntent(initialDisplay, initialPendingCount)
                val initialNotification = buildAlarmNotification(
                    request = initialDisplay,
                    pendingCount = initialPendingCount,
                    fullScreenIntent = initialIntent
                )

                // Always enter foreground before any async checks or early stops when started via startForegroundService
                ServiceCompat.startForeground(this, initialDisplay.notificationId, initialNotification, foregroundServiceType())

                serviceScope.launch {
                    if (!isTest && planId != null && app != null && !isPlanValidForRinging(app, planId, revision)) {
                        app.container.alarmExecutionTracker.recordTerminated(
                            planId = planId,
                            revision = revision,
                            status = AlarmExecutionTracker.STATUS_IGNORED_STALE,
                            reason = "响铃服务二次复核未通过（计划已取消或会话/事件已变更）"
                        )
                        if (ringingQueue.active == null) {
                            stopRingingAndSelf()
                        }
                        return@launch
                    }

                    when (val outcome = ringingQueue.enqueueOrActivate(request)) {
                        is EnqueueRingingOutcome.IgnoredStopped -> {
                            if (ringingQueue.active == null) {
                                stopRingingAndSelf()
                            }
                        }
                        is EnqueueRingingOutcome.AlreadyActive -> {
                            syncCompanionFlags()
                        }
                        is EnqueueRingingOutcome.QueuedBehindActive -> {
                            syncCompanionFlags()
                            if (planId != null && app != null) {
                                app.container.alarmExecutionTracker.recordForegroundServiceStarted(
                                    planId,
                                    revision,
                                    System.currentTimeMillis()
                                )
                            }
                            presentActiveRequest(app, outcome.active, outcome.pendingCount, startPlayback = false)
                        }
                        is EnqueueRingingOutcome.StartNow -> {
                            syncCompanionFlags()
                            presentActiveRequest(app, outcome.request, outcome.pendingCount, startPlayback = true)
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun handleCompleteAndAdvance(
        app: LetMeSleepApp?,
        completedPlanId: String?,
        completedToken: String?
    ) {
        while (true) {
            when (val outcome = ringingQueue.completeAndAdvance(completedPlanId, completedToken)) {
                is CompleteRingingOutcome.NoOp -> {
                    if (ringingQueue.active == null) {
                        stopRingingAndSelf()
                    }
                    return
                }
                is CompleteRingingOutcome.RemovedPending -> {
                    syncCompanionFlags()
                    presentActiveRequest(app, outcome.active, outcome.pendingCount, startPlayback = false)
                    return
                }
                is CompleteRingingOutcome.AllStopped -> {
                    stopRingingAndSelf()
                    return
                }
                is CompleteRingingOutcome.AdvanceToNext -> {
                    val next = outcome.next
                    if (!next.isTest && next.planId != null && app != null &&
                        !isPlanValidForRinging(app, next.planId, next.revision)
                    ) {
                        app.container.alarmExecutionTracker.recordTerminated(
                            planId = next.planId,
                            revision = next.revision,
                            status = AlarmExecutionTracker.STATUS_IGNORED_STALE,
                            reason = "队列推进时复核未通过（计划已取消或事件已变更）"
                        )
                        // Continue loop to pop any subsequent queued plan
                        continue
                    }
                    syncCompanionFlags()
                    presentActiveRequest(app, next, outcome.pendingCount, startPlayback = true)
                    return
                }
            }
        }
    }

    private suspend fun isPlanValidForRinging(app: LetMeSleepApp, planId: String, revision: Int): Boolean {
        val db = app.container.database
        val plan = db.wakePlanDao().getPlanById(planId) ?: return false
        if (plan.state != "FIRING" || plan.revision != revision) return false
        val session = db.restSessionDao().getById(plan.sessionId) ?: return false
        if (session.state !in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING")) return false
        val eventId = plan.eventId
        if (eventId != null) {
            val event = db.eventDao().getEventById(eventId) ?: return false
            if (event.revision != revision || event.status in setOf("CANCELLED", "RESOLVED")) return false
        }
        return true
    }

    private fun presentActiveRequest(
        app: LetMeSleepApp?,
        request: RingingRequest,
        pendingCount: Int,
        startPlayback: Boolean
    ) {
        val fullScreenIntent = buildRingingActivityIntent(request, pendingCount)
        val notification = buildAlarmNotification(request, pendingCount, fullScreenIntent)
        ServiceCompat.startForeground(this, request.notificationId, notification, foregroundServiceType())

        if (startPlayback) {
            acquireScreenWakeLock()
            val playResult = AlarmPlaybackCoordinator.startPlayback(
                player = app?.container?.alarmSoundPlayer,
                isStopped = {
                    !isRinging ||
                        ringingQueue.active?.token != request.token ||
                        ringingQueue.lastStoppedToken == request.token
                }
            )
            if (request.planId != null && app != null) {
                val now = System.currentTimeMillis()
                serviceScope.launch {
                    app.container.alarmExecutionTracker.recordForegroundServiceStarted(request.planId, request.revision, now)
                    if (playResult.isSuccess) {
                        app.container.alarmExecutionTracker.recordAudioStarted(request.planId, request.revision, now)
                    } else {
                        app.container.alarmExecutionTracker.recordAudioFailed(
                            request.planId,
                            request.revision,
                            playResult.exceptionOrNull()?.message
                                ?: playResult.exceptionOrNull()?.javaClass?.simpleName
                                ?: "audio_error",
                            now
                        )
                    }
                }
            }
        }
        if (isRinging && ringingQueue.active?.token == request.token && ringingQueue.lastStoppedToken != request.token) {
            runCatching { startActivity(fullScreenIntent) }
        }
    }

    private fun foregroundServiceType(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
    } else {
        0
    }

    private fun buildRingingActivityIntent(request: RingingRequest, pendingCount: Int): Intent {
        return Intent(this, RingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(RingingActivity.EXTRA_PLAN_ID, request.planId)
            putExtra(RingingActivity.EXTRA_PLAN_TYPE, request.planType)
            putExtra(RingingActivity.EXTRA_TITLE, request.title)
            putExtra(RingingActivity.EXTRA_REASON, request.reason)
            putExtra(RingingActivity.EXTRA_LATEST_SAFE_MILLIS, request.latestSafeMillis)
            putExtra(RingingActivity.EXTRA_REPEAT_COUNT, request.repeatCount)
            putExtra(RingingActivity.EXTRA_IS_TEST, request.isTest)
            putExtra(RingingActivity.EXTRA_REVISION, request.revision)
            putExtra(RingingActivity.EXTRA_ALARM_TOKEN, request.token)
            putExtra(RingingActivity.EXTRA_PENDING_COUNT, pendingCount)
        }
    }

    override fun onDestroy() {
        ringingQueue.stopAll()
        syncCompanionFlags()
        serviceScope.cancel()
        val app = applicationContext as? LetMeSleepApp
        app?.container?.alarmSoundPlayer?.stopAlarmSound()
        releaseScreenWakeLock()
        super.onDestroy()
    }

    private fun stopRingingAndSelf() {
        ringingQueue.stopAll()
        syncCompanionFlags()
        val app = applicationContext as? LetMeSleepApp
        app?.container?.alarmSoundPlayer?.stopAlarmSound()
        releaseScreenWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildAlarmNotification(
        request: RingingRequest,
        pendingCount: Int,
        fullScreenIntent: Intent
    ): Notification {
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            request.notificationId,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AlarmTriggerReceiver::class.java).apply {
            action = AlarmTriggerReceiver.ACTION_STOP_ALARM
            putExtra(AlarmTriggerReceiver.EXTRA_PLAN_ID, request.planId)
            putExtra(AlarmTriggerReceiver.EXTRA_ALARM_TOKEN, request.token)
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            this,
            request.notificationId + 100,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val displayTitle = if (pendingCount > 0) {
            "${request.title}（另有 $pendingCount 个待处理提醒）"
        } else {
            request.title
        }

        val builder = NotificationCompat.Builder(this, AlarmChannels.getActiveUrgentChannelId(this))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setContentIntent(fullScreenPendingIntent)
            .addAction(0, "停止响铃", stopPendingIntent)
            .setOngoing(true)
            .setAutoCancel(false)
        return AlarmChannels.applyAlarmLockscreenPrivacy(
            context = this,
            builder = builder,
            isTest = request.isTest,
            displayTitle = displayTitle,
            reason = request.reason
        ).build()
    }

    @Suppress("DEPRECATION")
    private fun acquireScreenWakeLock() {
        releaseScreenWakeLock()
        runCatching {
            val pm = getSystemService(PowerManager::class.java) ?: return
            screenWakeLock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "letmesleep:screen_ringing"
            ).apply {
                acquire(10_000L)
            }
        }
    }

    private fun releaseScreenWakeLock() {
        runCatching {
            if (screenWakeLock?.isHeld == true) {
                screenWakeLock?.release()
            }
        }
        screenWakeLock = null
    }

    companion object {
        private val ringingQueue = AlarmRingingQueue()

        @Volatile
        var isRinging: Boolean = false
            private set

        @Volatile
        var activeAlarmToken: String? = null
            private set

        @Volatile
        var lastStoppedToken: String? = null
            private set

        private fun syncCompanionFlags() {
            val active = ringingQueue.active
            activeAlarmToken = active?.token
            lastStoppedToken = ringingQueue.lastStoppedToken
            isRinging = active != null
        }

        private const val ACTION_START_RINGING = "com.letmesleep.app.action.START_RINGING_SERVICE"
        private const val ACTION_STOP_RINGING = "com.letmesleep.app.action.STOP_RINGING_SERVICE"
        private const val ACTION_COMPLETE_PLAN = "com.letmesleep.app.action.COMPLETE_RINGING_PLAN"
        private const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        private const val EXTRA_PLAN_ID = "extra_plan_id"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_REASON = "extra_reason"
        private const val EXTRA_LATEST_SAFE_MILLIS = "extra_latest_safe_millis"
        private const val EXTRA_REPEAT_COUNT = "extra_repeat_count"
        private const val EXTRA_IS_TEST = "extra_is_test"
        private const val EXTRA_REVISION = "extra_revision"
        private const val EXTRA_PLAN_TYPE = "extra_plan_type"
        private const val EXTRA_TRIGGER_NONCE = "extra_trigger_nonce"
        private const val EXTRA_ALARM_TOKEN = "extra_alarm_token"

        fun hasPendingAlarms(): Boolean = ringingQueue.pendingCount() > 0

        fun buildToken(
            planId: String?,
            revision: Int,
            isTest: Boolean,
            repeatCount: Int = 0,
            triggerNonce: String = ""
        ): String {
            val base = if (isTest || planId == null) "test" else "$planId:$revision:$repeatCount"
            return if (triggerNonce.isBlank()) base else "$base:$triggerNonce"
        }

        internal fun shouldIgnoreStart(
            token: String,
            lastStopped: String?,
            isTest: Boolean
        ): Boolean = !isTest && lastStopped != null && token == lastStopped

        fun start(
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
            triggerNonce: String = UUID.randomUUID().toString()
        ) {
            val intent = Intent(context, AlarmRingingService::class.java).apply {
                action = ACTION_START_RINGING
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                putExtra(EXTRA_PLAN_ID, planId)
                putExtra(EXTRA_PLAN_TYPE, planType)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_REASON, reason)
                putExtra(EXTRA_LATEST_SAFE_MILLIS, latestSafeWakeAtMillis ?: -1L)
                putExtra(EXTRA_REPEAT_COUNT, repeatCount)
                putExtra(EXTRA_IS_TEST, isTest)
                putExtra(EXTRA_REVISION, revision)
                putExtra(EXTRA_TRIGGER_NONCE, triggerNonce)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun completePlan(context: Context, planId: String?, alarmToken: String? = null) {
            if (ringingQueue.active == null && !isRinging) {
                return
            }
            if (ringingQueue.pendingCount() == 0 &&
                (planId == null || ringingQueue.active?.planId == planId) &&
                (alarmToken == null || ringingQueue.active?.token == alarmToken)
            ) {
                stop(context)
                return
            }
            val intent = Intent(context, AlarmRingingService::class.java).apply {
                action = ACTION_COMPLETE_PLAN
                putExtra(EXTRA_PLAN_ID, planId)
                putExtra(EXTRA_ALARM_TOKEN, alarmToken)
            }
            val started = runCatching { context.startService(intent) }.isSuccess
            if (!started) {
                stop(context)
            }
        }

        fun stop(context: Context) {
            ringingQueue.stopAll()
            syncCompanionFlags()
            runCatching {
                context.stopService(Intent(context, AlarmRingingService::class.java))
            }
        }
    }
}
