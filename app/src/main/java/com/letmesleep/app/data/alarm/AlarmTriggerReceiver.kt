package com.letmesleep.app.data.alarm

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.R
import com.letmesleep.app.feature.ringing.RingingActivity

class AlarmTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? LetMeSleepApp ?: return
        AlarmChannels.ensureChannels(context)

        when (intent.action) {
            ACTION_TRIGGER_TEST_ALARM -> {
                app.container.testAlarmController.markFired()
                app.container.alarmSoundPlayer.startAlarmSound()
                showAlarmNotificationAndLaunch(
                    context = context,
                    notificationId = 2001,
                    title = "测试唤醒闹钟",
                    reason = "T0 用户主动触发的真实闹钟测试",
                    isTest = true
                )
            }
            ACTION_STOP_ALARM -> {
                app.container.alarmSoundPlayer.stopAlarmSound()
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.cancel(2001)
                nm?.cancel(2002)
            }
            else -> {
                Log.w(TAG, "Unhandled alarm action")
            }
        }
    }

    private fun showAlarmNotificationAndLaunch(
        context: Context,
        notificationId: Int,
        title: String,
        reason: String,
        isTest: Boolean
    ) {
        val fullScreenIntent = Intent(context, RingingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(RingingActivity.EXTRA_TITLE, title)
            putExtra(RingingActivity.EXTRA_REASON, reason)
            putExtra(RingingActivity.EXTRA_IS_TEST, isTest)
        }
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(context, AlarmTriggerReceiver::class.java).apply {
            action = ACTION_STOP_ALARM
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 100,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, AlarmChannels.CHANNEL_URGENT_ALARM)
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

        val nm = context.getSystemService(NotificationManager::class.java)
        runCatching {
            nm?.notify(notificationId, notification)
        }
        runCatching {
            context.startActivity(fullScreenIntent)
        }
    }

    companion object {
        private const val TAG = "AlarmTriggerReceiver"
        const val ACTION_TRIGGER_TEST_ALARM = "com.letmesleep.app.action.TRIGGER_TEST_ALARM"
        const val ACTION_STOP_ALARM = "com.letmesleep.app.action.STOP_ALARM"
    }
}
