package com.letmesleep.app.data.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager

object AlarmChannels {
    const val CHANNEL_URGENT_ALARM = "letmesleep_alarm_urgent"
    const val CHANNEL_URGENT_ALARM_DND = "letmesleep_alarm_urgent_dnd"
    const val CHANNEL_SESSION_STATUS = "letmesleep_session_status"

    private const val PREFS_NAME = "letmesleep_alarm_channel_meta"
    private const val KEY_ACTIVE_URGENT_CHANNEL = "active_urgent_channel_id"

    fun getActiveUrgentChannelId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_ACTIVE_URGENT_CHANNEL, CHANNEL_URGENT_ALARM) ?: CHANNEL_URGENT_ALARM
    }

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val activeId = getActiveUrgentChannelId(context)
        val existingUrgent = manager.getNotificationChannel(activeId)
        if (existingUrgent == null) {
            manager.createNotificationChannel(buildUrgentChannel(activeId))
        } else if (manager.isNotificationPolicyAccessGranted && !existingUrgent.canBypassDnd()) {
            requestEnableBypassDnd(context)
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

    fun requestEnableBypassDnd(context: Context): Pair<Boolean, String> {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return false to "NotificationManager 不可用"
        if (!manager.isNotificationPolicyAccessGranted) {
            return false to "请先授予「勿扰策略访问」权限"
        }

        val currentId = getActiveUrgentChannelId(context)
        val currentChannel = manager.getNotificationChannel(currentId)
        if (currentChannel != null && currentChannel.canBypassDnd()) {
            return true to "已开启勿扰时允许打扰"
        }

        // First try updating current channel in place
        if (currentChannel != null) {
            runCatching {
                currentChannel.setBypassDnd(true)
                manager.createNotificationChannel(currentChannel)
            }
            if (manager.getNotificationChannel(currentId)?.canBypassDnd() == true) {
                return true to "已开启勿扰时允许打扰"
            }
        }

        // If OS locked bypassDnd on legacy channel, migrate to a fresh channel with policy access granted
        val targetId = if (currentId == CHANNEL_URGENT_ALARM) CHANNEL_URGENT_ALARM_DND else CHANNEL_URGENT_ALARM
        runCatching {
            manager.createNotificationChannel(buildUrgentChannel(targetId))
        }
        val migrated = manager.getNotificationChannel(targetId)
        if (migrated != null) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACTIVE_URGENT_CHANNEL, targetId)
                .apply()
            if (currentId != targetId) {
                runCatching { manager.deleteNotificationChannel(currentId) }
            }
            if (migrated.canBypassDnd()) {
                return true to "已自动迁移并开启「勿扰时允许打扰」"
            }
        }

        val finalBypass = manager.getNotificationChannel(getActiveUrgentChannelId(context))?.canBypassDnd() == true
        return if (finalBypass) {
            true to "已开启勿扰时允许打扰"
        } else {
            false to "系统 ROM 限制自动开启，请在渠道设置中手动打开「勿扰时允许打扰」"
        }
    }

    fun inspectUrgentChannel(context: Context): Pair<Boolean, String> {
        val (ready, _, detail) = inspectUrgentChannelDetails(context)
        return ready to detail
    }

    fun inspectUrgentChannelDetails(context: Context): Triple<Boolean, Boolean, String> {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return Triple(false, false, "NotificationManager 不可用")
        val channel = manager.getNotificationChannel(getActiveUrgentChannelId(context))
            ?: return Triple(false, false, "闹钟通知渠道尚未创建")
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) {
            return Triple(false, false, "闹钟通知渠道已被用户在系统设置中关闭")
        }
        if (channel.importance < NotificationManager.IMPORTANCE_HIGH) {
            return Triple(false, channel.canBypassDnd(), "闹钟通知渠道重要性低于 HIGH（可能无法弹出全屏/声音提醒）")
        }
        val bypassDnd = channel.canBypassDnd()
        return Triple(true, bypassDnd, "渠道就绪（重要性=${channel.importance}，允许绕过勿扰=${bypassDnd}）")
    }

    private fun buildUrgentChannel(channelId: String): NotificationChannel {
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        return NotificationChannel(
            channelId,
            "紧急唤醒闹钟",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "用于需要立即或定时叫醒用户的安全闹钟提醒"
            setBypassDnd(true)
            enableVibration(true)
            setSound(alarmSound, audioAttrs)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
    }
}
