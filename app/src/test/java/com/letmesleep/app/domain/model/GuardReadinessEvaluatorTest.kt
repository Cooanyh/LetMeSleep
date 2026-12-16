package com.letmesleep.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardReadinessEvaluatorTest {

    private fun fullPermissionsInput(
        lockscreenVerifiedAt: Long = 0L,
        dndVerifiedAt: Long = 0L,
        savedFingerprint: String = "",
        listenerState: ListenerConnectionState = ListenerConnectionState.CONNECTED,
        exactAlarm: CapabilityStatus = CapabilityStatus.GRANTED,
        channelReady: Boolean = true,
        channelBypassDnd: Boolean = true,
        aiStatus: AiProviderStatus = AiProviderStatus.NOT_CONFIGURED,
        hasFault: Boolean = false
    ) = GuardReadinessInput(
        notificationListenerState = listenerState,
        postNotifications = CapabilityStatus.GRANTED,
        exactAlarm = exactAlarm,
        fullScreenIntent = CapabilityStatus.GRANTED,
        dndPolicyAccess = CapabilityStatus.GRANTED,
        appOwnedDndRule = AppDndRuleStatus.DISABLED,
        alarmChannelReady = channelReady,
        alarmChannelDetail = if (channelReady) "ready" else "channel_closed",
        alarmChannelBypassDnd = channelBypassDnd,
        aiProviderStatus = aiStatus,
        lastCapturedAtMillis = null,
        lockscreenVerifiedAtMillis = lockscreenVerifiedAt,
        dndVerifiedAtMillis = dndVerifiedAt,
        savedCapabilityFingerprint = savedFingerprint,
        hasBlockingFault = hasFault
    )

    @Test
    fun `permissions granted without manual verification is READY and blocks real guard`() {
        val result = GuardReadinessEvaluator.evaluate(fullPermissionsInput())
        assertEquals(GuardReadinessState.READY, result.snapshot.readinessState)
        assertTrue(result.snapshot.permissionsReady)
        assertFalse(result.snapshot.canStartRealGuard)
        assertFalse(result.shouldInvalidateVerifications)
    }

    @Test
    fun `permissions granted with both verifications and AI unconfigured is VERIFIED`() {
        val fp = GuardReadinessEvaluator.computeCapabilityFingerprint(
            ListenerConnectionState.CONNECTED,
            CapabilityStatus.GRANTED,
            CapabilityStatus.GRANTED,
            CapabilityStatus.GRANTED,
            CapabilityStatus.GRANTED,
            alarmChannelReady = true,
            alarmChannelBypassDnd = true
        )
        val result = GuardReadinessEvaluator.evaluate(
            fullPermissionsInput(
                lockscreenVerifiedAt = 1_000L,
                dndVerifiedAt = 2_000L,
                savedFingerprint = fp,
                aiStatus = AiProviderStatus.NOT_CONFIGURED
            )
        )
        assertEquals(GuardReadinessState.VERIFIED, result.snapshot.readinessState)
        assertTrue(result.snapshot.canStartRealGuard)
        assertFalse(result.shouldInvalidateVerifications)
    }

    @Test
    fun `revoking exact alarm after verification invalidates verification and marks UNAVAILABLE`() {
        val fp = GuardReadinessEvaluator.computeCapabilityFingerprint(
            ListenerConnectionState.CONNECTED,
            CapabilityStatus.GRANTED,
            CapabilityStatus.GRANTED,
            CapabilityStatus.GRANTED,
            CapabilityStatus.GRANTED,
            alarmChannelReady = true,
            alarmChannelBypassDnd = true
        )
        val result = GuardReadinessEvaluator.evaluate(
            fullPermissionsInput(
                lockscreenVerifiedAt = 1_000L,
                dndVerifiedAt = 2_000L,
                savedFingerprint = fp,
                exactAlarm = CapabilityStatus.DENIED
            )
        )
        assertEquals(GuardReadinessState.UNAVAILABLE, result.snapshot.readinessState)
        assertFalse(result.snapshot.canStartRealGuard)
        assertFalse(result.snapshot.lockscreenAlarmVerified)
        assertFalse(result.snapshot.dndAlarmVerified)
        assertTrue(result.shouldInvalidateVerifications)
    }

    @Test
    fun `closing alarm channel invalidates verification and blocks real guard`() {
        val result = GuardReadinessEvaluator.evaluate(
            fullPermissionsInput(
                lockscreenVerifiedAt = 1_000L,
                dndVerifiedAt = 2_000L,
                channelReady = false
            )
        )
        assertEquals(GuardReadinessState.UNAVAILABLE, result.snapshot.readinessState)
        assertTrue(result.shouldInvalidateVerifications)
        assertFalse(result.snapshot.canStartRealGuard)
    }

    @Test
    fun `listener disconnected marks DEGRADED and invalidates verification`() {
        val result = GuardReadinessEvaluator.evaluate(
            fullPermissionsInput(
                lockscreenVerifiedAt = 1_000L,
                dndVerifiedAt = 2_000L,
                listenerState = ListenerConnectionState.GRANTED_DISCONNECTED
            )
        )
        assertEquals(GuardReadinessState.DEGRADED, result.snapshot.readinessState)
        assertTrue(result.shouldInvalidateVerifications)
        assertFalse(result.snapshot.canStartRealGuard)
    }

    @Test
    fun `initial ungranted state returns UNKNOWN`() {
        val result = GuardReadinessEvaluator.evaluate(
            GuardReadinessInput(
                notificationListenerState = ListenerConnectionState.NOT_GRANTED,
                postNotifications = CapabilityStatus.DENIED,
                exactAlarm = CapabilityStatus.DENIED,
                fullScreenIntent = CapabilityStatus.DENIED,
                dndPolicyAccess = CapabilityStatus.DENIED,
                appOwnedDndRule = AppDndRuleStatus.DISABLED,
                alarmChannelReady = false,
                alarmChannelDetail = "not ready",
                alarmChannelBypassDnd = false,
                aiProviderStatus = AiProviderStatus.NOT_CONFIGURED,
                lastCapturedAtMillis = null
            )
        )
        assertEquals(GuardReadinessState.UNKNOWN, result.snapshot.readinessState)
        assertFalse(result.snapshot.canStartRealGuard)
    }
}
