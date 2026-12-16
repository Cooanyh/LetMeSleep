package com.letmesleep.app.domain.analysis

import kotlinx.coroutines.delay

/**
 * Retries transient cloud AI failures (timeouts, rate limits, 5xx, network/JSON glitches)
 * with exponential backoff up to [maxRetries] times before falling back to local rules.
 */
object AiRetryPolicy {

    suspend fun executeWithRetry(
        maxRetries: Int = 3,
        initialDelayMillis: Long = 500L,
        delayFn: suspend (Long) -> Unit = { delay(it) },
        block: suspend (attempt: Int) -> AiCallResult
    ): AiCallResult {
        val safeMaxRetries = maxRetries.coerceAtLeast(0)
        var delayMillis = initialDelayMillis.coerceAtLeast(0L)

        for (attempt in 0..safeMaxRetries) {
            when (val result = block(attempt)) {
                is AiCallResult.Success -> return result
                is AiCallResult.Failure -> {
                    val maxAttemptsForFailure = if (isJsonDecodeFailure(result)) {
                        minOf(safeMaxRetries, 1)
                    } else {
                        safeMaxRetries
                    }
                    val canRetry = attempt < maxAttemptsForFailure && isRetryableFailure(result)
                    if (!canRetry) {
                        return if (attempt > 0 && isRetryableFailure(result)) {
                            result.copy(reason = "${result.reason}（已自动重试 ${attempt} 次均失败）")
                        } else {
                            result
                        }
                    }
                    if (delayMillis > 0L) {
                        delayFn(delayMillis)
                    }
                    delayMillis *= 2
                }
            }
        }
        return AiCallResult.Failure("AI 请求失败")
    }

    fun isRetryableFailure(failure: AiCallResult.Failure): Boolean {
        if (failure.isTimeoutOrRateLimit) return true
        val reason = failure.reason
        return RETRYABLE_MARKERS.any { reason.contains(it, ignoreCase = true) }
    }

    private fun isJsonDecodeFailure(failure: AiCallResult.Failure): Boolean =
        failure.reason.contains("SerializationException", ignoreCase = true) ||
            failure.reason.contains("JsonDecodingException", ignoreCase = true)

    private val RETRYABLE_MARKERS = listOf(
        "HTTP 408",
        "HTTP 429",
        "HTTP 500",
        "HTTP 502",
        "HTTP 503",
        "HTTP 504",
        "SocketTimeoutException",
        "ConnectException",
        "UnknownHostException",
        "IOException",
        "SSLException",
        "SerializationException",
        "JsonDecodingException"
    )
}
