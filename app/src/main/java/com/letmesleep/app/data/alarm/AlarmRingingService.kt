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
import kotlinx.coroutines.launch

class AlarmRingingService : Service() {

    private var screenWakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_RINGING -> {
                stopRingingAndSelf()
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
                val token = buildToken(planId, revision, isTest)

                if (token == lastStoppedToken && !isTest) {
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }

                val fullScreenIntent = Intent(this, RingingActivity::class.java).apply {
                    this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(RingingActivity.EXTRA_PLAN_ID, planId)
                    putExtra(RingingActivity.EXTRA_TITLE, title)
                    putExtra(RingingActivity.EXTRA_REASON, reason)
                    putExtra(RingingActivity.EXTRA_LATEST_SAFE_MILLIS, latestSafeMillis)
                    putExtra(RingingActivity.EXTRA_REPEAT_COUNT, repeatCount)
                    putExtra(RingingActivity.EXTRA_IS_TEST, isTest)
                    putExtra(RingingActivity.EXTRA_REVISION, revision)
                    putExtra(RingingActivity.EXTRA_ALARM_TOKEN, token)
                }

                val notification = buildAlarmNotification(
                    notificationId = notificationId,
                    planId = planId,
                    title = title,
                    reason = reason,
                    fullScreenIntent = fullScreenIntent
                )

                val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                } else {
                    0
                }
                ServiceCompat.startForeground(this, notificationId, notification, fgsType)

                activeAlarmToken = token
                if (lastStoppedToken == token) {
                    lastStoppedToken = null
                }
                isRinging = true
                acquireScreenWakeLock()
                val playResult = AlarmPlaybackCoordinator.startPlayback(
                    player = app?.container?.alarmSoundPlayer,
                    isStopped = { !isRinging || activeAlarmToken != token || lastStoppedToken == token }
                )
                if (planId != null && app != null) {
                    val now = System.currentTimeMillis()
                    CoroutineScope(Dispatchers.IO).launch {
                        app.container.alarmExecutionTracker.recordForegroundServiceStarted(planId, revision, now)
                        if (playResult.isSuccess) {
                            app.container.alarmExecutionTracker.recordAudioStarted(planId, revision, now)
                        } else {
                            app.container.alarmExecutionTracker.recordAudioFailed(
                                planId,
                                revision,
                                playResult.exceptionOrNull()?.message
                                    ?: playResult.exceptionOrNull()?.javaClass?.simpleName
                                    ?: "audio_error",
                                now
                            )
                        }
                    }
                }
                if (isRinging && activeAlarmToken == token && lastStoppedToken != token) {
                    runCatching { startActivity(fullScreenIntent) }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        lastStoppedToken = activeAlarmToken ?: lastStoppedToken
        activeAlarmToken = null
        isRinging = false
        val app = applicationContext as? LetMeSleepApp
        app?.container?.alarmSoundPlayer?.stopAlarmSound()
        releaseScreenWakeLock()
        super.onDestroy()
    }

    private fun stopRingingAndSelf() {
        lastStoppedToken = activeAlarmToken ?: lastStoppedToken
        activeAlarmToken = null
        isRinging = false
        val app = applicationContext as? LetMeSleepApp
        app?.container?.alarmSoundPlayer?.stopAlarmSound()
        releaseScreenWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildAlarmNotification(
        notificationId: Int,
        planId: String?,
        title: String,
        reason: String,
        fullScreenIntent: Intent
    ): Notification {
        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            notificationId,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AlarmTriggerReceiver::class.java).apply {
            action = AlarmTriggerReceiver.ACTION_STOP_ALARM
            putExtra(AlarmTriggerReceiver.EXTRA_PLAN_ID, planId)
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            this,
            notificationId + 100,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, AlarmChannels.getActiveUrgentChannelId(this))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(reason)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setContentIntent(fullScreenPendingIntent)
            .addAction(0, "停止响铃", stopPendingIntent)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()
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
        @Volatile
        var isRinging: Boolean = false
            private set

        @Volatile
        var activeAlarmToken: String? = null
            private set

        @Volatile
        var lastStoppedToken: String? = null
            private set

        private const val ACTION_START_RINGING = "com.letmesleep.app.action.START_RINGING_SERVICE"
        private const val ACTION_STOP_RINGING = "com.letmesleep.app.action.STOP_RINGING_SERVICE"
        private const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        private const val EXTRA_PLAN_ID = "extra_plan_id"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_REASON = "extra_reason"
        private const val EXTRA_LATEST_SAFE_MILLIS = "extra_latest_safe_millis"
        private const val EXTRA_REPEAT_COUNT = "extra_repeat_count"
        private const val EXTRA_IS_TEST = "extra_is_test"
        private const val EXTRA_REVISION = "extra_revision"

        fun buildToken(planId: String?, revision: Int, isTest: Boolean): String {
            return if (isTest || planId == null) "test" else "$planId:$revision"
        }

        fun start(
            context: Context,
            notificationId: Int,
            planId: String?,
            title: String,
            reason: String,
            latestSafeWakeAtMillis: Long?,
            repeatCount: Int,
            isTest: Boolean,
            revision: Int = 0
        ) {
            val intent = Intent(context, AlarmRingingService::class.java).apply {
                action = ACTION_START_RINGING
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
                putExtra(EXTRA_PLAN_ID, planId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_REASON, reason)
                putExtra(EXTRA_LATEST_SAFE_MILLIS, latestSafeWakeAtMillis ?: -1L)
                putExtra(EXTRA_REPEAT_COUNT, repeatCount)
                putExtra(EXTRA_IS_TEST, isTest)
                putExtra(EXTRA_REVISION, revision)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            lastStoppedToken = activeAlarmToken ?: lastStoppedToken
            activeAlarmToken = null
            isRinging = false
            runCatching {
                context.stopService(Intent(context, AlarmRingingService::class.java))
            }
        }
    }
}
