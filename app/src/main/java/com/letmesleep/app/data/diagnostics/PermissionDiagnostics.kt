package com.letmesleep.app.data.diagnostics

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.letmesleep.app.data.alarm.AlarmChannels
import com.letmesleep.app.data.notification.LetMeSleepNotificationListenerService
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.AppDndRuleStatus
import com.letmesleep.app.domain.model.CapabilityStatus
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.domain.model.OverallHealth
import com.letmesleep.app.domain.model.SystemHealthSnapshot

class PermissionDiagnostics(
    private val context: Context,
    private val listenerTracker: ListenerConnectionTracker
) {
    fun inspect(
        appOwnedDndRuleStatus: AppDndRuleStatus = AppDndRuleStatus.DISABLED,
        aiProviderStatus: AiProviderStatus = AiProviderStatus.NOT_CONFIGURED
    ): SystemHealthSnapshot {
        AlarmChannels.ensureChannels(context)

        val listenerState = inspectNotificationListener()
        val postNotifications = inspectPostNotifications()
        val exactAlarm = inspectExactAlarm()
        val fullScreenIntent = inspectFullScreenIntent()
        val dndAccess = inspectDndAccess()
        val (channelReady, channelDetail) = AlarmChannels.inspectUrgentChannel(context)

        val blocking = buildList {
            when (listenerState) {
                ListenerConnectionState.NOT_GRANTED -> add("未授予通知访问权限")
                ListenerConnectionState.GRANTED_DISCONNECTED -> add("通知监听已授权但服务未连接")
                ListenerConnectionState.CONNECTED -> Unit
            }
            if (postNotifications != CapabilityStatus.GRANTED) {
                add("未授予通知发送权限 (POST_NOTIFICATIONS)")
            }
            if (exactAlarm != CapabilityStatus.GRANTED) {
                add("精确闹钟权限不可用 (SCHEDULE_EXACT_ALARM)")
            }
            if (dndAccess != CapabilityStatus.GRANTED) {
                add("未授予勿扰策略访问权限")
            }
            if (!channelReady) {
                add(channelDetail)
            }
        }

        val overall = when {
            blocking.isEmpty() -> OverallHealth.HEALTHY
            listenerState == ListenerConnectionState.NOT_GRANTED &&
                postNotifications != CapabilityStatus.GRANTED &&
                dndAccess != CapabilityStatus.GRANTED -> OverallHealth.UNKNOWN
            else -> OverallHealth.DEGRADED
        }

        return SystemHealthSnapshot(
            notificationListenerState = listenerState,
            postNotifications = postNotifications,
            exactAlarm = exactAlarm,
            fullScreenIntent = fullScreenIntent,
            dndPolicyAccess = dndAccess,
            appOwnedDndRule = appOwnedDndRuleStatus,
            alarmChannelReady = channelReady,
            alarmChannelDetail = channelDetail,
            aiProviderStatus = aiProviderStatus,
            lastCapturedAtMillis = listenerTracker.lastCapturedAtMillis.value,
            overallHealth = overall,
            blockingReasons = blocking
        )
    }

    internal fun inspectNotificationListener(): ListenerConnectionState {
        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
        val granted = enabledPackages.contains(context.packageName)
        if (!granted) return ListenerConnectionState.NOT_GRANTED
        return if (listenerTracker.isConnected.value) {
            ListenerConnectionState.CONNECTED
        } else {
            ListenerConnectionState.GRANTED_DISCONNECTED
        }
    }

    private fun inspectPostNotifications(): CapabilityStatus {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) CapabilityStatus.GRANTED else CapabilityStatus.DENIED
        } else {
            if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
                CapabilityStatus.GRANTED
            } else {
                CapabilityStatus.DENIED
            }
        }
    }

    private fun inspectExactAlarm(): CapabilityStatus {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
            ?: return CapabilityStatus.ERROR
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (alarmManager.canScheduleExactAlarms()) CapabilityStatus.GRANTED else CapabilityStatus.DENIED
        } else {
            CapabilityStatus.GRANTED
        }
    }

    private fun inspectFullScreenIntent(): CapabilityStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return CapabilityStatus.NOT_APPLICABLE
        }
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return CapabilityStatus.ERROR
        return if (nm.canUseFullScreenIntent()) CapabilityStatus.GRANTED else CapabilityStatus.DENIED
    }

    private fun inspectDndAccess(): CapabilityStatus {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return CapabilityStatus.ERROR
        return if (nm.isNotificationPolicyAccessGranted) CapabilityStatus.GRANTED else CapabilityStatus.DENIED
    }

    fun requestRebindNotificationListener(): Boolean =
        runCatching {
            val componentName = ComponentName(context, LetMeSleepNotificationListenerService::class.java)
            android.service.notification.NotificationListenerService.requestRebind(componentName)
        }.isSuccess

    fun notificationListenerSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun exactAlarmSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            appDetailsIntent()
        }
    }

    fun fullScreenIntentSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            appDetailsIntent()
        }
    }

    fun dndPolicySettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun alarmChannelSettingsIntent(): Intent =
        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, AlarmChannels.getActiveUrgentChannelId(context))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun appDetailsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
