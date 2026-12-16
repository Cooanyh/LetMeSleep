package com.letmesleep.app.domain.analysis

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRetryPolicyTest {

    private fun dummySuccess() = AiCallResult.Success(
        response = AiDecisionResponse(
            schemaVersion = "1.0",
            requestId = "r1",
            sessionId = "s1",
            eventId = "e1",
            eventRevision = 1,
            requiresUser = TriState.NO,
            risk = EventRisk.LOW,
            urgency = EventUrgency.CAN_WAIT,
            eventStatus = EventStatus.OPEN,
            reason = "测试通过"
        ),
        modelUsed = "test-model"
    )

    @Test
    fun `transient failure recovers on second retry without hitting max`() = runTest {
        var calls = 0
        val delays = mutableListOf<Long>()

        val result = AiRetryPolicy.executeWithRetry(
            maxRetries = 3,
            initialDelayMillis = 500L,
            delayFn = { delays.add(it) }
        ) { attempt ->
            calls++
            if (attempt < 2) {
                AiCallResult.Failure("HTTP 503", isTimeoutOrRateLimit = true)
            } else {
                dummySuccess()
            }
        }

        assertTrue(result is AiCallResult.Success)
        assertEquals(3, calls)
        assertEquals(listOf(500L, 1000L), delays)
    }

    @Test
    fun `persistent timeout retries at most 3 times and appends retry note`() = runTest {
        var calls = 0
        val delays = mutableListOf<Long>()

        val result = AiRetryPolicy.executeWithRetry(
            maxRetries = 3,
            initialDelayMillis = 500L,
            delayFn = { delays.add(it) }
        ) {
            calls++
            AiCallResult.Failure("AI 请求异常: SocketTimeoutException", isTimeoutOrRateLimit = true)
        }

        assertTrue(result is AiCallResult.Failure)
        assertEquals(4, calls)
        assertEquals(listOf(500L, 1000L, 2000L), delays)
        assertTrue((result as AiCallResult.Failure).reason.contains("已自动重试 3 次均失败"))
    }

    @Test
    fun `non-retryable auth failure stops immediately without retry`() = runTest {
        var calls = 0
        val delays = mutableListOf<Long>()

        val result = AiRetryPolicy.executeWithRetry(
            maxRetries = 3,
            initialDelayMillis = 500L,
            delayFn = { delays.add(it) }
        ) {
            calls++
            AiCallResult.Failure("AI 接口错误 (HTTP 401: invalid key)", isTimeoutOrRateLimit = false)
        }

        assertTrue(result is AiCallResult.Failure)
        assertEquals(1, calls)
        assertTrue(delays.isEmpty())
    }

    @Test
    fun `json decode failure retries at most once instead of 3 times`() = runTest {
        var calls = 0
        val delays = mutableListOf<Long>()

        val result = AiRetryPolicy.executeWithRetry(
            maxRetries = 3,
            initialDelayMillis = 500L,
            delayFn = { delays.add(it) }
        ) {
            calls++
            AiCallResult.Failure("AI 请求异常: JsonDecodingException (bad json)", isTimeoutOrRateLimit = false)
        }

        assertTrue(result is AiCallResult.Failure)
        assertEquals(2, calls)
        assertEquals(listOf(500L), delays)
    }
}
