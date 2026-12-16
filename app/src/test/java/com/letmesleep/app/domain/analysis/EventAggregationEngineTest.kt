package com.letmesleep.app.domain.analysis

import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventAggregationEngineTest {

    private fun request(rev: Int = 1) = EventAnalysisRequest(
        requestId = "req-$rev",
        sessionId = "s-1",
        eventId = "e-1",
        eventRevision = rev,
        currentTimeIso = "2026-12-15T23:00:00+08:00",
        zoneId = "Asia/Shanghai",
        restMode = RestMode.NIGHT,
        plannedEndTimeIso = "2026-12-16T08:00:00+08:00",
        appliedStrategy = PolicyStrategy.SMART,
        conversationLabel = "测试群",
        messages = listOf(ContextMessageSnippet("m-1", "张三", "紧急：服务器挂了", "2026-12-15T22:59:00+08:00"))
    )

    @Test
    fun `stale AI response is discarded when revision bumped`() = runTest {
        val fakeAi = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                return AiCallResult.Failure("timeout", isTimeoutOrRateLimit = true)
            }
            override suspend fun testConnection(): Result<String> = Result.success("ok")
        }
        val engine = EventAggregationEngine(fakeAi)
        val outcome = engine.evaluate(
            request = request(rev = 1),
            currentRevisionProvider = { 2 }, // Bumped while AI was in flight
            priorRisk = null,
            reliableNormalWakeAt = null,
            wakeConfig = WakeCalculationConfig(15, 15)
        )
        assertFalse(outcome.accepted)
        assertEquals("STALE_DISCARDED", outcome.validationStatus)
    }

    @Test
    fun `AI failure falls back to local urgent keyword escalation`() = runTest {
        val failingAi = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                return AiCallResult.Failure("HTTP 429", isTimeoutOrRateLimit = true)
            }
            override suspend fun testConnection(): Result<String> = Result.failure(RuntimeException("429"))
        }
        val engine = EventAggregationEngine(failingAi)
        val outcome = engine.evaluate(
            request = request(rev = 1),
            currentRevisionProvider = { 1 },
            priorRisk = null,
            reliableNormalWakeAt = null,
            wakeConfig = WakeCalculationConfig(15, 15)
        )
        assertTrue(outcome.accepted)
        assertEquals("FALLBACK", outcome.validationStatus)
        assertEquals(WakeAction.WAKE_IMMEDIATE, outcome.wakeResult?.action)
    }

    @Test
    fun `fallback catches indirect group mention matching user profile context`() {
        val analyzer = LocalFallbackAnalyzer()
        val req = EventAnalysisRequest(
            requestId = "req-profile",
            sessionId = "s-1",
            eventId = "e-2",
            eventRevision = 1,
            currentTimeIso = "2026-12-15T23:00:00+08:00",
            zoneId = "Asia/Shanghai",
            restMode = RestMode.NIGHT,
            plannedEndTimeIso = "2026-12-16T08:00:00+08:00",
            appliedStrategy = PolicyStrategy.SMART,
            conversationLabel = "社团群",
            messages = listOf(ContextMessageSnippet("m-2", "副社长", "明早需要A组和社长到南校区签字", "2026-12-15T22:59:00+08:00")),
            userProfile = UserProfileContext(
                aliases = "小A",
                groups = "A组",
                roles = "社长",
                locations = "南校区"
            )
        )
        val result = analyzer.analyze(req, "offline")
        assertEquals(TriState.YES, result.requiresUser)
        assertEquals(EventRisk.HIGH, result.risk)
    }

    @Test
    fun `allowCloudAi false skips cloud provider and stays LOCAL_ONLY`() = runTest {
        var cloudCalled = false
        val fakeAi = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                cloudCalled = true
                return AiCallResult.Failure("should not be called")
            }
            override suspend fun testConnection(): Result<String> = Result.success("ok")
        }
        val engine = EventAggregationEngine(fakeAi)
        val outcome = engine.evaluate(
            request = request(rev = 1).copy(allowCloudAi = false),
            currentRevisionProvider = { 1 },
            priorRisk = null,
            reliableNormalWakeAt = null,
            wakeConfig = WakeCalculationConfig(15, 15)
        )
        assertFalse(cloudCalled)
        assertEquals("LOCAL_ONLY", outcome.validationStatus)
        assertEquals("local-privacy", outcome.modelUsed)
    }

    @Test
    fun `CATCH_UP sensitivity suppresses medium non-immediate task`() = runTest {
        val ai = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = TriState.YES,
                        risk = EventRisk.MEDIUM,
                        urgency = EventUrgency.TIME_BOUND,
                        eventStatus = EventStatus.OPEN,
                        evidenceIds = listOf("m-1"),
                        reason = "一般事项"
                    ),
                    modelUsed = "fake"
                )
            }
            override suspend fun testConnection(): Result<String> = Result.success("ok")
        }
        val engine = EventAggregationEngine(ai)
        val mediumRequest = request(rev = 1).copy(
            messages = listOf(
                ContextMessageSnippet("m-1", "张三", "明早普通课程作业提醒，请注意查看", "2026-12-15T22:59:00+08:00")
            ),
            sensitivityPreset = "CATCH_UP"
        )
        val outcome = engine.evaluate(
            request = mediumRequest,
            currentRevisionProvider = { 1 },
            priorRisk = null,
            reliableNormalWakeAt = null,
            wakeConfig = WakeCalculationConfig(15, 15)
        )
        assertEquals(TriState.NO, outcome.decision.requiresUser)
        assertEquals(WakeAction.IGNORE_TO_SUMMARY, outcome.wakeResult?.action)
    }
}
