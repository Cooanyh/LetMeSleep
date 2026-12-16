package com.letmesleep.app.domain.analysis

import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.RestSessionEntity
import kotlin.math.ceil

data class AiWindowMetrics(
    val label: String,
    val totalCalls: Int,
    val successCount: Int,
    val successRatePercent: Int?,
    val timeoutCount: Int,
    val rateLimit429Count: Int,
    val structuredFailureCount: Int,
    val retryCount: Int,
    val fallbackCount: Int,
    val avgLatencyMillis: Long?,
    val p95LatencyMillis: Long?,
    val promptTokens: Int?,
    val completionTokens: Int?,
    val totalTokens: Int?,
    val estimatedCost: Double?,
    val costCurrency: String
)

data class AiQualityDashboardSnapshot(
    val currentSession: AiWindowMetrics?,
    val last7Days: AiWindowMetrics,
    val last30Days: AiWindowMetrics
)

/**
 * Computes AI quality, latency (including P95), error breakdown, token usage, and optional cost
 * purely from local Room logs & user-supplied prices (never hardcoding stale model prices).
 */
object AiQualityDashboardCalculator {

    fun calculate(
        currentSession: RestSessionEntity?,
        recentSessions: List<RestSessionEntity>,
        recentDecisions: List<DecisionLogEntity>,
        inputPricePerMillion: Double? = null,
        outputPricePerMillion: Double? = null,
        currency: String = "CNY",
        nowMillis: Long = System.currentTimeMillis()
    ): AiQualityDashboardSnapshot {
        val sessionMetrics = currentSession?.let { sess ->
            val sessDecs = recentDecisions.filter { it.sessionId == sess.id }
            computeMetrics(
                label = "本次休息",
                sessions = listOf(sess),
                decisions = sessDecs,
                inputPricePerMillion = inputPricePerMillion,
                outputPricePerMillion = outputPricePerMillion,
                currency = currency
            )
        }

        val cutoff7d = nowMillis - 7L * 24L * 3600_000L
        val cutoff30d = nowMillis - 30L * 24L * 3600_000L

        val m7 = computeMetrics(
            label = "近 7 天",
            sessions = recentSessions.filter { it.startAtMillis >= cutoff7d },
            decisions = recentDecisions.filter { it.createdAtMillis >= cutoff7d },
            inputPricePerMillion = inputPricePerMillion,
            outputPricePerMillion = outputPricePerMillion,
            currency = currency
        )
        val m30 = computeMetrics(
            label = "近 30 天",
            sessions = recentSessions.filter { it.startAtMillis >= cutoff30d },
            decisions = recentDecisions.filter { it.createdAtMillis >= cutoff30d },
            inputPricePerMillion = inputPricePerMillion,
            outputPricePerMillion = outputPricePerMillion,
            currency = currency
        )
        return AiQualityDashboardSnapshot(
            currentSession = sessionMetrics,
            last7Days = m7,
            last30Days = m30
        )
    }

    internal fun computeMetrics(
        label: String,
        sessions: List<RestSessionEntity>,
        decisions: List<DecisionLogEntity>,
        inputPricePerMillion: Double?,
        outputPricePerMillion: Double?,
        currency: String
    ): AiWindowMetrics {
        val totalCalls = sessions.sumOf { it.aiRequestCount }
        val successes = sessions.sumOf { it.aiSuccessCount }
        val successRate = if (totalCalls > 0) ((successes * 100.0) / totalCalls).toInt().coerceIn(0, 100) else null

        val timeoutFromDec = decisions.count { it.isTimeout }
        val timeoutFromSess = sessions.sumOf { it.aiTimeoutCount }
        val rate429 = decisions.count { it.isRateLimited429 }
        val timeoutCount = maxOf(timeoutFromDec, (timeoutFromSess - rate429).coerceAtLeast(0))

        val structFailures = decisions.count {
            it.isStructuredFailure || it.validationStatus in setOf("INVALID_SCHEMA", "INVALID_CROSS_FIELD")
        }
        val retries = maxOf(sessions.sumOf { it.aiRetryCount }, decisions.sumOf { it.retryCount })
        val fallbacks = maxOf(
            sessions.sumOf { it.aiFallbackCount },
            decisions.count { it.validationStatus.contains("FALLBACK") || it.model.contains("fallback") }
        )

        val latencies = decisions.mapNotNull { it.latencyMillis }.filter { it >= 0L }.sorted()
        val avgLat = if (latencies.isNotEmpty()) latencies.sum() / latencies.size else null
        val p95Lat = computeP95(latencies)

        val promptSum = sumNullable(sessions.mapNotNull { it.aiPromptTokens })
            ?: sumNullable(decisions.mapNotNull { it.promptTokens })
        val completionSum = sumNullable(sessions.mapNotNull { it.aiCompletionTokens })
            ?: sumNullable(decisions.mapNotNull { it.completionTokens })
        val totalSum = sumNullable(sessions.mapNotNull { it.aiTotalTokens })
            ?: sumNullable(decisions.mapNotNull { it.totalTokens })

        val cost = computeCostIfConfigured(
            promptTokens = promptSum,
            completionTokens = completionSum,
            inputPricePerMillion = inputPricePerMillion,
            outputPricePerMillion = outputPricePerMillion
        )

        return AiWindowMetrics(
            label = label,
            totalCalls = totalCalls,
            successCount = successes,
            successRatePercent = successRate,
            timeoutCount = timeoutCount,
            rateLimit429Count = rate429,
            structuredFailureCount = structFailures,
            retryCount = retries,
            fallbackCount = fallbacks,
            avgLatencyMillis = avgLat,
            p95LatencyMillis = p95Lat,
            promptTokens = promptSum,
            completionTokens = completionSum,
            totalTokens = totalSum,
            estimatedCost = cost,
            costCurrency = currency
        )
    }

    internal fun computeP95(sortedLatencies: List<Long>): Long? {
        if (sortedLatencies.isEmpty()) return null
        val index = (ceil(0.95 * sortedLatencies.size).toInt() - 1)
            .coerceIn(0, sortedLatencies.lastIndex)
        return sortedLatencies[index]
    }

    private fun sumNullable(values: List<Int>): Int? =
        if (values.isEmpty()) null else values.sum()

    private fun computeCostIfConfigured(
        promptTokens: Int?,
        completionTokens: Int?,
        inputPricePerMillion: Double?,
        outputPricePerMillion: Double?
    ): Double? {
        if (inputPricePerMillion == null && outputPricePerMillion == null) return null
        if (promptTokens == null && completionTokens == null) return null
        val inCost = (promptTokens ?: 0) / 1_000_000.0 * (inputPricePerMillion ?: 0.0)
        val outCost = (completionTokens ?: 0) / 1_000_000.0 * (outputPricePerMillion ?: 0.0)
        return inCost + outCost
    }
}
