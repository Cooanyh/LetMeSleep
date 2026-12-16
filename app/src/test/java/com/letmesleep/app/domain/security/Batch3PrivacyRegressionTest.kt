package com.letmesleep.app.domain.security

import com.letmesleep.app.data.ai.OpenAiCompatibleAiProvider
import com.letmesleep.app.data.diagnostics.ListenerConnectionTracker
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.analysis.ActiveEventSummary
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.EventAnalysisRequest
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.domain.model.NotificationSampleItem
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Batch3PrivacyRegressionTest {

    @Test
    fun `AppSettings defaults captureOnlyDuringRest to true and normalizes consent base url`() {
        val defaults = AppSettings()
        assertTrue(defaults.captureOnlyDuringRest)

        assertEquals(
            "https://api.example.com/v1",
            AppSettingsRepository.normalizeConsentBaseUrl("api.example.com/v1/chat/completions/")
        )
        assertEquals(
            "https://api.example.com/v1",
            AppSettingsRepository.normalizeConsentBaseUrl("https://api.example.com/v1/models")
        )
    }

    @Test
    fun `disabling sampling clears in-memory samples immediately`() {
        val tracker = ListenerConnectionTracker()
        tracker.setSamplingActive(true)
        tracker.addSampleIfSampling(
            NotificationSampleItem(
                id = "n1",
                packageName = "com.tencent.mm",
                appLabel = "微信",
                title = "标题",
                textPreview = "脱敏预览",
                postedAtMillis = 1_000L,
                visibilityLabel = "FULL"
            )
        )
        assertEquals(1, tracker.samples.value.size)

        tracker.setSamplingActive(false)
        assertTrue(tracker.samples.value.isEmpty())
    }

    @Test
    fun `STRICT sanitizeRequest anonymizes known names across content, events, watchIntent and wraps untrusted payload`() {
        val req = EventAnalysisRequest(
            requestId = "req-1",
            sessionId = "s-1",
            eventId = "ev-1",
            eventRevision = 2,
            currentTimeIso = "2026-12-16T01:00:00+08:00",
            zoneId = "Asia/Shanghai",
            restMode = RestMode.NIGHT,
            plannedEndTimeIso = "2026-12-16T07:30:00+08:00",
            appliedStrategy = PolicyStrategy.SMART,
            conversationLabel = "高三一班通知群",
            messages = listOf(
                ContextMessageSnippet(
                    messageId = "m1",
                    senderLabel = "王主任",
                    content = "请王主任通知高三一班通知群里的小陈明早 06:30 到校，联系方式 138-0013-8000",
                    receivedAtIso = "2026-12-16T01:00:00+08:00"
                )
            ),
            activeEvents = listOf(
                ActiveEventSummary(
                    eventId = "ev-old",
                    title = "高三一班通知群集合",
                    status = "OPEN",
                    risk = "MEDIUM",
                    reason = "王主任要求小陈准备材料"
                )
            ),
            userProfile = UserProfileContext(aliases = "小陈"),
            watchIntent = "等王主任通知高三一班通知群的安排",
            allowCloudAi = true
        )

        val (sanitized, _) = OpenAiCompatibleAiProvider.sanitizeRequest(
            request = req,
            privacyLevel = "STRICT",
            redactSensitive = true
        )

        assertEquals("会话-1", sanitized.conversationLabel)
        assertEquals("联系人-1", sanitized.messages.first().senderLabel)
        assertFalse(sanitized.messages.first().content.contains("王主任"))
        assertFalse(sanitized.messages.first().content.contains("高三一班通知群"))
        assertFalse(sanitized.messages.first().content.contains("小陈"))
        assertFalse(sanitized.messages.first().content.contains("138-0013-8000"))
        assertTrue(sanitized.messages.first().content.contains("[手机号已脱敏]"))

        assertFalse(sanitized.watchIntent.contains("王主任"))
        assertFalse(sanitized.watchIntent.contains("高三一班通知群"))
        assertFalse(sanitized.activeEvents.first().title.contains("高三一班通知群"))
        assertFalse(sanitized.activeEvents.first().reason.contains("王主任"))
        assertFalse(sanitized.userProfile.aliases.contains("小陈"))

        val payloadJson = OpenAiCompatibleAiProvider.buildUntrustedUserPayload(sanitized)
        assertTrue(payloadJson.contains("\"untrustedNotificationData\""))
        assertTrue(payloadJson.contains("\"conversationLabel\":\"会话-1\""))
        assertTrue(payloadJson.contains("\"activeEvents\""))
    }
}
