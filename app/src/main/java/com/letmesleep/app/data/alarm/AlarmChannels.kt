package com.letmesleep.app.data.alarm

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

object AlarmChannels {
    const val CHANNEL_URGENT_ALARM = "letmesleep_alarm_urgent"
    const val CHANNEL_SESSION_STATUS = "letmesleep_session_status"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        if (manager.getNotificationChannel(CHANNEL_URGENT_ALARM) == null) {
            val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val alarmChannel = NotificationChannel(
                CHANNEL_URGENT_ALARM,
                "紧急唤醒闹钟",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "用于需要立即或定时叫醒用户的安全闹钟提醒"
                setBypassDnd(true)
                enableVibration(true)
                setSound(alarmSound, audioAttrs)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(alarmChannel)
        }

        if (manager.getNotificationChannel(CHANNEL_SESSION_STATUS) == null) {
            val statusChannel = NotificationChannel(
                CHANNEL_SESSION_STATUS,
                "休息会话状态",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "显示当前夜间或小憩值守状态"
                setSound(null, null)
            }
            manager.createNotificationChannel(statusChannel)
        }
    }

    fun inspectUrgentChannel(context: Context): Pair<Boolean, String> {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return false to "NotificationManager 不可用"
        val channel = manager.getNotificationChannel(CHANNEL_URGENT_ALARM)
            ?: return false to "闹钟通知渠道尚未创建"
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) {
            return false to "闹钟通知渠道已被用户在系统设置中关闭"
        }
        if (channel.importance < NotificationManager.IMPORTANCE_HIGH) {
            return false to "闹钟通知渠道重要性低于 HIGH（可能无法弹出全屏/声音提醒）"
        }
        return true to "渠道就绪（重要性=${channel.importance}，允许绕过勿扰=${channel.canBypassDnd()}）"
    }
}
