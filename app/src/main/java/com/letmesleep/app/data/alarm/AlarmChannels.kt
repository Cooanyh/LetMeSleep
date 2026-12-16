package com.letmesleep.app.data.alarm

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import com.letmesleep.app.MainActivity
import com.letmesleep.app.R

object AlarmChannels {
    const val CHANNEL_URGENT_ALARM = "letmesleep_alarm_urgent"
    const val CHANNEL_URGENT_ALARM_DND = "letmesleep_alarm_urgent_dnd"
    const val CHANNEL_SESSION_STATUS = "letmesleep_session_status"
    const val CHANNEL_BRIEFING_READY = "letmesleep_briefing_ready"
    private const val BRIEFING_NOTIFICATION_ID = 2010

    private const val PREFS_NAME = "letmesleep_alarm_channel_meta"
    private const val KEY_ACTIVE_URGENT_CHANNEL = "active_urgent_channel_id"
    private const val KEY_HIDE_CONTENT_ON_LOCKSCREEN = "hide_content_on_lockscreen"

    fun isLockscreenContentHidden(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_HIDE_CONTENT_ON_LOCKSCREEN, false)
    }

    fun setLockscreenContentHidden(context: Context, hidden: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_HIDE_CONTENT_ON_LOCKSCREEN, hidden).apply()
    }

    fun applyAlarmLockscreenPrivacy(
        context: Context,
        builder: NotificationCompat.Builder,
        isTest: Boolean,
        displayTitle: String,
        reason: String
    ): NotificationCompat.Builder {
        val hide = !isTest && isLockscreenContentHidden(context)
        if (!hide) {
            return builder
                .setContentTitle(displayTitle)
                .setContentText(reason)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }
        val publicNotification = NotificationCompat.Builder(context, getActiveUrgentChannelId(context))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("安全唤醒")
            .setContentText("已开启锁屏隐私保护，解锁后查看详情")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        val isLocked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        return builder
            .setContentTitle(if (isLocked) "安全唤醒" else displayTitle)
            .setContentText(if (isLocked) "已开启锁屏隐私保护，解锁后查看详情" else reason)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
    }

    fun getActiveUrgentChannelId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_ACTIVE_URGENT_CHANNEL, CHANNEL_URGENT_ALARM) ?: CHANNEL_URGENT_ALARM
    }

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val activeId = getActiveUrgentChannelId(context)
        val existingUrgent = manager.getNotificationChannel(activeId)
        if (existingUrgent == null) {
            manager.createNotificationChannel(buildUrgentChannel(activeId, context))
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

        if (manager.getNotificationChannel(CHANNEL_BRIEFING_READY) == null) {
            val briefingChannel = NotificationChannel(
                CHANNEL_BRIEFING_READY,
                "枕边报送达通知",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "休息结束后静默提示新一期枕边报已整理完成（不展示敏感内容）"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(briefingChannel)
        }
    }

    /**
     * Posts a silent, privacy-safe notification when a briefing finishes in the background.
     * Never includes chat excerpts, sender names, or private headlines on lockscreen/shade.
     */
    fun postBriefingReadyNotification(context: Context, sessionId: String, editionLabel: String) {
        ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_BRIEFING_SESSION_ID, sessionId)
        }
        val pi = PendingIntent.getActivity(
            context,
            BRIEFING_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_BRIEFING_READY)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("枕边报已送达")
            .setContentText("$editionLabel 已整理完毕，轻点阅读")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { manager.notify(BRIEFING_NOTIFICATION_ID, notification) }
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
            manager.createNotificationChannel(buildUrgentChannel(targetId, context))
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

    private fun buildUrgentChannel(channelId: String, context: Context): NotificationChannel {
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
            lockscreenVisibility = if (isLockscreenContentHidden(context)) {
                Notification.VISIBILITY_PRIVATE
            } else {
                Notification.VISIBILITY_PUBLIC
            }
        }
    }
}
