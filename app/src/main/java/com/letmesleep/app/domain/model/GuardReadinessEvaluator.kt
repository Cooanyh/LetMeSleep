package com.letmesleep.app.domain.model

data class GuardReadinessInput(
    val notificationListenerState: ListenerConnectionState,
    val postNotifications: CapabilityStatus,
    val exactAlarm: CapabilityStatus,
    val fullScreenIntent: CapabilityStatus,
    val dndPolicyAccess: CapabilityStatus,
    val appOwnedDndRule: AppDndRuleStatus,
    val alarmChannelReady: Boolean,
    val alarmChannelDetail: String,
    val alarmChannelBypassDnd: Boolean,
    val aiProviderStatus: AiProviderStatus,
    val lastCapturedAtMillis: Long?,
    val lockscreenVerifiedAtMillis: Long = 0L,
    val dndVerifiedAtMillis: Long = 0L,
    val savedCapabilityFingerprint: String = "",
    val hasBlockingFault: Boolean = false,
    val blockingFaultReason: String? = null
)

data class GuardReadinessResult(
    val snapshot: SystemHealthSnapshot,
    val shouldInvalidateVerifications: Boolean
)

object GuardReadinessEvaluator {

    fun computeCapabilityFingerprint(
        notificationListenerState: ListenerConnectionState,
        postNotifications: CapabilityStatus,
        exactAlarm: CapabilityStatus,
        fullScreenIntent: CapabilityStatus,
        dndPolicyAccess: CapabilityStatus,
        alarmChannelReady: Boolean,
        alarmChannelBypassDnd: Boolean
    ): String {
        return listOf(
            notificationListenerState.name,
            postNotifications.name,
            exactAlarm.name,
            fullScreenIntent.name,
            dndPolicyAccess.name,
            alarmChannelReady.toString(),
            alarmChannelBypassDnd.toString()
        ).joinToString("|")
    }

    fun evaluate(input: GuardReadinessInput): GuardReadinessResult {
        val fingerprint = computeCapabilityFingerprint(
            notificationListenerState = input.notificationListenerState,
            postNotifications = input.postNotifications,
            exactAlarm = input.exactAlarm,
            fullScreenIntent = input.fullScreenIntent,
            dndPolicyAccess = input.dndPolicyAccess,
            alarmChannelReady = input.alarmChannelReady,
            alarmChannelBypassDnd = input.alarmChannelBypassDnd
        )

        val missingCapabilities = buildList {
            when (input.notificationListenerState) {
                ListenerConnectionState.NOT_GRANTED -> add("未授予通知访问权限")
                ListenerConnectionState.GRANTED_DISCONNECTED -> add("通知监听已授权但服务未连接")
                ListenerConnectionState.CONNECTED -> Unit
            }
            if (input.postNotifications != CapabilityStatus.GRANTED) {
                add("未授予通知发送权限 (POST_NOTIFICATIONS)")
            }
            if (input.exactAlarm != CapabilityStatus.GRANTED) {
                add("精确闹钟权限不可用 (SCHEDULE_EXACT_ALARM)")
            }
            if (input.fullScreenIntent == CapabilityStatus.DENIED || input.fullScreenIntent == CapabilityStatus.ERROR) {
                add("未授予锁屏全屏提醒权限 (USE_FULL_SCREEN_INTENT)")
            }
            if (input.dndPolicyAccess != CapabilityStatus.GRANTED) {
                add("未授予勿扰策略访问权限")
            }
            if (!input.alarmChannelReady) {
                add(input.alarmChannelDetail)
            } else if (!input.alarmChannelBypassDnd) {
                add("闹钟通知渠道未开启「勿扰时允许打扰」")
            }
        }

        val allPermissionsReady = missingCapabilities.isEmpty()
        val hasAnyStoredVerification = input.lockscreenVerifiedAtMillis > 0L || input.dndVerifiedAtMillis > 0L
        val fingerprintChanged = input.savedCapabilityFingerprint.isNotBlank() &&
            input.savedCapabilityFingerprint != fingerprint

        // Invalidate stored verifications if permissions/channel degraded or fingerprint drifted
        val shouldInvalidate = hasAnyStoredVerification && (!allPermissionsReady || fingerprintChanged)

        val lockscreenVerified = input.lockscreenVerifiedAtMillis > 0L &&
            !shouldInvalidate &&
            !input.hasBlockingFault

        val dndVerified = input.dndVerifiedAtMillis > 0L &&
            !shouldInvalidate &&
            !input.hasBlockingFault

        val verificationMissing = buildList {
            if (!lockscreenVerified) {
                add("尚未完成锁屏响铃真机核验")
            }
            if (!dndVerified) {
                add("尚未完成真实勿扰响铃核验")
            }
        }

        val blockingReasons = buildList {
            if (input.hasBlockingFault) {
                add(input.blockingFaultReason?.takeIf { it.isNotBlank() } ?: "存在阻断真实值守的未解决故障")
            }
            addAll(missingCapabilities)
            addAll(verificationMissing)
        }

        val readinessState = when {
            input.notificationListenerState == ListenerConnectionState.NOT_GRANTED &&
                input.postNotifications != CapabilityStatus.GRANTED &&
                input.dndPolicyAccess != CapabilityStatus.GRANTED &&
                !hasAnyStoredVerification -> GuardReadinessState.UNKNOWN

            input.hasBlockingFault ||
                input.notificationListenerState == ListenerConnectionState.GRANTED_DISCONNECTED ||
                input.fullScreenIntent == CapabilityStatus.DENIED ||
                (input.alarmChannelReady && !input.alarmChannelBypassDnd) -> {
                if (input.notificationListenerState == ListenerConnectionState.NOT_GRANTED ||
                    input.postNotifications != CapabilityStatus.GRANTED ||
                    input.exactAlarm != CapabilityStatus.GRANTED ||
                    input.dndPolicyAccess != CapabilityStatus.GRANTED ||
                    !input.alarmChannelReady
                ) {
                    GuardReadinessState.UNAVAILABLE
                } else {
                    GuardReadinessState.DEGRADED
                }
            }

            !allPermissionsReady -> GuardReadinessState.UNAVAILABLE
            lockscreenVerified && dndVerified -> GuardReadinessState.VERIFIED
            else -> GuardReadinessState.READY
        }

        val overallHealth = when (readinessState) {
            GuardReadinessState.VERIFIED -> OverallHealth.HEALTHY
            GuardReadinessState.UNKNOWN -> OverallHealth.UNKNOWN
            GuardReadinessState.READY,
            GuardReadinessState.DEGRADED,
            GuardReadinessState.UNAVAILABLE -> OverallHealth.DEGRADED
        }

        val snapshot = SystemHealthSnapshot(
            notificationListenerState = input.notificationListenerState,
            postNotifications = input.postNotifications,
            exactAlarm = input.exactAlarm,
            fullScreenIntent = input.fullScreenIntent,
            dndPolicyAccess = input.dndPolicyAccess,
            appOwnedDndRule = input.appOwnedDndRule,
            alarmChannelReady = input.alarmChannelReady,
            alarmChannelDetail = input.alarmChannelDetail,
            aiProviderStatus = input.aiProviderStatus,
            lastCapturedAtMillis = input.lastCapturedAtMillis,
            overallHealth = overallHealth,
            blockingReasons = blockingReasons,
            alarmChannelBypassDnd = input.alarmChannelBypassDnd,
            lockscreenAlarmVerified = lockscreenVerified,
            dndAlarmVerified = dndVerified,
            hasBlockingFault = input.hasBlockingFault,
            readinessState = readinessState,
            missingCapabilities = missingCapabilities,
            verificationMissingReasons = verificationMissing,
            capabilityFingerprint = fingerprint
        )
        return GuardReadinessResult(
            snapshot = snapshot,
            shouldInvalidateVerifications = shouldInvalidate
        )
    }
}
