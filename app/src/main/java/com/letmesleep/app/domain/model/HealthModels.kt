package com.letmesleep.app.domain.model

enum class CapabilityStatus {
    GRANTED,
    DENIED,
    NOT_APPLICABLE,
    ERROR
}

enum class ListenerConnectionState {
    NOT_GRANTED,
    GRANTED_DISCONNECTED,
    CONNECTED
}

enum class AppDndRuleStatus {
    ENABLED,
    DISABLED,
    UNAVAILABLE,
    ERROR
}

enum class AiProviderStatus {
    CONNECTED,
    NOT_CONFIGURED,
    ERROR
}

enum class OverallHealth {
    HEALTHY,
    DEGRADED,
    UNKNOWN
}

enum class GuardReadinessState {
    UNKNOWN,
    READY,
    VERIFIED,
    DEGRADED,
    UNAVAILABLE
}

data class SystemHealthSnapshot(
    val notificationListenerState: ListenerConnectionState,
    val postNotifications: CapabilityStatus,
    val exactAlarm: CapabilityStatus,
    val fullScreenIntent: CapabilityStatus,
    val dndPolicyAccess: CapabilityStatus,
    val appOwnedDndRule: AppDndRuleStatus,
    val alarmChannelReady: Boolean,
    val alarmChannelDetail: String,
    val aiProviderStatus: AiProviderStatus,
    val lastCapturedAtMillis: Long?,
    val overallHealth: OverallHealth,
    val blockingReasons: List<String>,
    val alarmChannelBypassDnd: Boolean = false,
    val lockscreenAlarmVerified: Boolean = false,
    val dndAlarmVerified: Boolean = false,
    val hasBlockingFault: Boolean = false,
    val readinessState: GuardReadinessState = GuardReadinessState.UNKNOWN,
    val missingCapabilities: List<String> = emptyList(),
    val verificationMissingReasons: List<String> = emptyList(),
    val capabilityFingerprint: String = ""
) {
    val permissionsReady: Boolean
        get() = notificationListenerState == ListenerConnectionState.CONNECTED &&
            postNotifications == CapabilityStatus.GRANTED &&
            exactAlarm == CapabilityStatus.GRANTED &&
            (fullScreenIntent == CapabilityStatus.GRANTED || fullScreenIntent == CapabilityStatus.NOT_APPLICABLE) &&
            dndPolicyAccess == CapabilityStatus.GRANTED &&
            alarmChannelReady &&
            alarmChannelBypassDnd

    val canStartRealGuard: Boolean
        get() = readinessState == GuardReadinessState.VERIFIED

    companion object {
        fun placeholder(): SystemHealthSnapshot = SystemHealthSnapshot(
            notificationListenerState = ListenerConnectionState.NOT_GRANTED,
            postNotifications = CapabilityStatus.DENIED,
            exactAlarm = CapabilityStatus.DENIED,
            fullScreenIntent = CapabilityStatus.NOT_APPLICABLE,
            dndPolicyAccess = CapabilityStatus.DENIED,
            appOwnedDndRule = AppDndRuleStatus.DISABLED,
            alarmChannelReady = false,
            alarmChannelDetail = "正在检测...",
            aiProviderStatus = AiProviderStatus.NOT_CONFIGURED,
            lastCapturedAtMillis = null,
            overallHealth = OverallHealth.UNKNOWN,
            blockingReasons = emptyList(),
            alarmChannelBypassDnd = false,
            lockscreenAlarmVerified = false,
            dndAlarmVerified = false,
            hasBlockingFault = false,
            readinessState = GuardReadinessState.UNKNOWN
        )
    }
}

data class NotificationSampleItem(
    val id: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val textPreview: String,
    val postedAtMillis: Long,
    val visibilityLabel: String
)
