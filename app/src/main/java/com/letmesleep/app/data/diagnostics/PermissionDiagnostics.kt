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
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.AppDndRuleStatus
import com.letmesleep.app.domain.model.CapabilityStatus
import com.letmesleep.app.domain.model.GuardReadinessEvaluator
import com.letmesleep.app.domain.model.GuardReadinessInput
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.domain.model.SystemHealthSnapshot

class PermissionDiagnostics(
    private val context: Context,
    private val listenerTracker: ListenerConnectionTracker
) {
    fun inspect(
        appOwnedDndRuleStatus: AppDndRuleStatus = AppDndRuleStatus.DISABLED,
        aiProviderStatus: AiProviderStatus = AiProviderStatus.NOT_CONFIGURED,
        settings: AppSettings = AppSettings(),
        hasBlockingFault: Boolean = false,
        blockingFaultReason: String? = null
    ): SystemHealthSnapshot {
        AlarmChannels.ensureChannels(context)

        val listenerState = inspectNotificationListener()
        val postNotifications = inspectPostNotifications()
        val exactAlarm = inspectExactAlarm()
        val fullScreenIntent = inspectFullScreenIntent()
        val dndAccess = inspectDndAccess()
        val (channelReady, channelBypassDnd, channelDetail) = AlarmChannels.inspectUrgentChannelDetails(context)

        val result = GuardReadinessEvaluator.evaluate(
            GuardReadinessInput(
                notificationListenerState = listenerState,
                postNotifications = postNotifications,
                exactAlarm = exactAlarm,
                fullScreenIntent = fullScreenIntent,
                dndPolicyAccess = dndAccess,
                appOwnedDndRule = appOwnedDndRuleStatus,
                alarmChannelReady = channelReady,
                alarmChannelDetail = channelDetail,
                alarmChannelBypassDnd = channelBypassDnd,
                aiProviderStatus = aiProviderStatus,
                lastCapturedAtMillis = listenerTracker.lastCapturedAtMillis.value,
                lockscreenVerifiedAtMillis = settings.lockscreenAlarmVerifiedAtMillis,
                dndVerifiedAtMillis = settings.dndAlarmVerifiedAtMillis,
                savedCapabilityFingerprint = settings.verificationCapabilityFingerprint,
                hasBlockingFault = hasBlockingFault,
                blockingFaultReason = blockingFaultReason
            )
        )
        return result.snapshot
    }

    suspend fun inspectAndSyncVerification(
        settingsRepository: AppSettingsRepository,
        settings: AppSettings,
        appOwnedDndRuleStatus: AppDndRuleStatus = AppDndRuleStatus.DISABLED,
        aiProviderStatus: AiProviderStatus = AiProviderStatus.NOT_CONFIGURED,
        hasBlockingFault: Boolean = false,
        blockingFaultReason: String? = null
    ): SystemHealthSnapshot {
        AlarmChannels.ensureChannels(context)
        val listenerState = inspectNotificationListener()
        val postNotifications = inspectPostNotifications()
        val exactAlarm = inspectExactAlarm()
        val fullScreenIntent = inspectFullScreenIntent()
        val dndAccess = inspectDndAccess()
        val (channelReady, channelBypassDnd, channelDetail) = AlarmChannels.inspectUrgentChannelDetails(context)

        val result = GuardReadinessEvaluator.evaluate(
            GuardReadinessInput(
                notificationListenerState = listenerState,
                postNotifications = postNotifications,
                exactAlarm = exactAlarm,
                fullScreenIntent = fullScreenIntent,
                dndPolicyAccess = dndAccess,
                appOwnedDndRule = appOwnedDndRuleStatus,
                alarmChannelReady = channelReady,
                alarmChannelDetail = channelDetail,
                alarmChannelBypassDnd = channelBypassDnd,
                aiProviderStatus = aiProviderStatus,
                lastCapturedAtMillis = listenerTracker.lastCapturedAtMillis.value,
                lockscreenVerifiedAtMillis = settings.lockscreenAlarmVerifiedAtMillis,
                dndVerifiedAtMillis = settings.dndAlarmVerifiedAtMillis,
                savedCapabilityFingerprint = settings.verificationCapabilityFingerprint,
                hasBlockingFault = hasBlockingFault,
                blockingFaultReason = blockingFaultReason
            )
        )
        if (result.shouldInvalidateVerifications) {
            settingsRepository.invalidateAlarmVerifications()
        }
        return result.snapshot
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
