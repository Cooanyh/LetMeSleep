package com.letmesleep.app.data.alarm

import android.app.Service
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.MainActivity
import com.letmesleep.app.R
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Tapping Android's next-alarm indicator must never trigger playback.
internal fun alarmDetailsIntent(context: Context): PendingIntent =
    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE)

// AlarmManager starts this service directly: some ROMs defer even foreground broadcasts.
class AlarmDispatchService : Service() {
    companion object {
        private const val PREPARE = "com.letmesleep.app.action.PREPARE_ALARM"
        private const val CANCEL_PREPARE = "com.letmesleep.app.action.CANCEL_PREPARE_ALARM"
        private const val UNTIL = "untilElapsed"

        fun prepareIfNear(context: Context, target: Long) {
            val remaining = target - System.currentTimeMillis()
            if (remaining !in 1L..30_000L) return
            try {
                context.startForegroundService(Intent(context, AlarmDispatchService::class.java)
                    .setAction(PREPARE)
                    .putExtra(UNTIL, SystemClock.elapsedRealtime() + remaining + 5_000L))
            } catch (failure: RuntimeException) {
                // AlarmManager is already armed, even if background preparation is denied.
                android.util.Log.w("AlarmDispatch", "Preparation unavailable: ${failure.javaClass.simpleName}")
            }
        }

        fun cancelPrepareIfRunning(context: Context) {
            runCatching {
                context.startService(
                    Intent(context, AlarmDispatchService::class.java).setAction(CANCEL_PREPARE)
                )
            }
        }
    }

    private var preparedUntil = 0L
    private var cpu: PowerManager.WakeLock? = null
    private var prepareJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val serial = Mutex()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as LetMeSleepApp
        if (intent?.action == CANCEL_PREPARE) {
            prepareJob?.cancel()
            prepareJob = null
            preparedUntil = 0L
            cpu?.let { if (it.isHeld) runCatching { it.release() } }
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        startForeground(2003, NotificationCompat.Builder(this, AlarmChannels.CHANNEL_SESSION_STATUS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("正在准备唤醒提醒")
            .setSilent(true).build())
        if (intent?.action == PREPARE) {
            val now = SystemClock.elapsedRealtime()
            preparedUntil = maxOf(preparedUntil, intent.getLongExtra(UNTIL, 0L).coerceAtMost(now + 35_000L))
            val duration = preparedUntil - now
            if (duration > 0) {
                val lock = cpu ?: getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "letmesleep:prepare")
                    .apply { setReferenceCounted(false) }.also { cpu = it }
                lock.acquire(duration)
            }
            // Never trigger playback from this timer. Only the scheduled intent may do so.
            prepareJob?.cancel()
            prepareJob = scope.launch {
                delay(duration.coerceAtLeast(0L))
                serial.withLock { stopSelfResult(startId) }
            }
            return START_NOT_STICKY
        }
        scope.launch {
            val dispatchLock = runCatching {
                getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "letmesleep:dispatch")
                    ?.apply {
                        setReferenceCounted(false)
                        acquire(15_000L)
                    }
            }.getOrNull()
            try {
                serial.withLock {
                    when (intent?.action) {
                        AlarmTriggerReceiver.ACTION_TRIGGER_TEST_ALARM -> {
                            app.container.testAlarmController.markFired()
                            AlarmRingingService.start(this@AlarmDispatchService, 2001, null,
                                "测试唤醒闹钟", "用户主动触发的测试闹钟", null, 0, true, 0)
                        }
                        AlarmTriggerReceiver.ACTION_TRIGGER_WAKE_PLAN -> {
                            val id = intent.getStringExtra(AlarmTriggerReceiver.EXTRA_PLAN_ID) ?: return@withLock
                            withContext(Dispatchers.IO) {
                                AlarmTriggerReceiver().verifyAndFirePlan(this@AlarmDispatchService, app, id)
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.e("AlarmDispatch", "Alarm dispatch failed: ${failure.javaClass.simpleName}")
                if (intent?.action == AlarmTriggerReceiver.ACTION_TRIGGER_WAKE_PLAN) {
                    withContext(Dispatchers.IO) {
                        app.container.restSessionManager.markSessionDegraded("唤醒计划执行失败")
                    }
                }
            } finally {
                dispatchLock?.let { if (it.isHeld) runCatching { it.release() } }
                val remainingPrep = preparedUntil - SystemClock.elapsedRealtime()
                if (remainingPrep > 0L) {
                    delay(remainingPrep)
                }
                stopSelfResult(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        cpu?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
