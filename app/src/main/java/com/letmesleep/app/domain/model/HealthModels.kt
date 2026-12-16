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

enum class DndCallAllowMode(
    val label: String,
    val shortLabel: String,
    val description: String
) {
    ANYONE("允许全部来电", "全部放行", "值守勿扰期间不拦截任何来电呼入"),
    CONTACTS("仅通讯录联系人", "仅通讯录", "仅放行已存入系统通讯录的联系人来电"),
    STARRED("仅星标联系人", "仅星标", "仅放行系统通讯录中标记为星标/收藏的联系人"),
    NONE("全部静音拦截", "全部拦截", "值守期间拦截所有来电（可配合重复来电放行）");

    companion object {
        fun fromName(raw: String?): DndCallAllowMode =
            entries.firstOrNull { it.name == raw } ?: ANYONE
    }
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
