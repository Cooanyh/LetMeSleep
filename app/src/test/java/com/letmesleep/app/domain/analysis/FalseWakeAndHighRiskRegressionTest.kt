package com.letmesleep.app.domain.analysis

import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.domain.scheduling.WakeTimeCalculator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneOffset

/**
 * P0-5 synthetic regression suite verifying false-wake protection vs high-risk missed-wake guards.
 */
class FalseWakeAndHighRiskRegressionTest {

    private val nowDt = OffsetDateTime.parse("2026-12-16T02:00:00+08:00")
    private val morningWakeDt = OffsetDateTime.parse("2026-12-16T07:30:00+08:00")
    private val wakeCalc = WakeTimeCalculator(Clock.fixed(nowDt.toInstant(), ZoneOffset.ofHours(8)))
    private val nightConfig = WakeCalculationConfig(preparationMinutes = 15, safetyBufferMinutes = 15, attentionWindowMinutes = 60)

    private fun baseRequest(
        messages: List<ContextMessageSnippet>,
        strategy: PolicyStrategy = PolicyStrategy.SMART,
        plannedEndIso: String? = morningWakeDt.toString(),
        isPrivate: Boolean = false,
        userProfile: UserProfileContext = UserProfileContext(aliases = "小明", groups = "计科1班", roles = "实验组长"),
        watchIntent: String = "",
        activeEvents: List<ActiveEventSummary> = emptyList()
    ) = EventAnalysisRequest(
        requestId = "req-1",
        sessionId = "s-1",
        eventId = "ev-new",
        eventRevision = 1,
        currentTimeIso = nowDt.toString(),
        zoneId = "Asia/Shanghai",
        restMode = RestMode.NIGHT,
        plannedEndTimeIso = plannedEndIso,
        appliedStrategy = strategy,
        conversationLabel = "课程通知群",
        messages = messages,
        userProfile = userProfile,
        activeEvents = activeEvents,
        isPrivateChat = isPrivate,
        watchIntent = watchIntent
    )

    private fun fixedAiEngine(builder: (EventAnalysisRequest) -> AiDecisionResponse): EventAggregationEngine {
        val provider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult =
                AiCallResult.Success(builder(request), "fake-model")
            override suspend fun testConnection(): Result<String> = Result.success("ok")
        }
        return EventAggregationEngine(provider, wakeTimeCalculator = wakeCalc)
    }

    @Test
    fun `contradictory AI CAN_WAIT on immediate emergency is overridden to WAKE_IMMEDIATE`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.YES,
                risk = EventRisk.HIGH,
                urgency = EventUrgency.CAN_WAIT, // Contradictory AI hallucination
                eventStatus = EventStatus.OPEN,
                evidenceIds = listOf("m1"),
                reason = "似乎稍后处理"
            )
        }
        val req = baseRequest(listOf(ContextMessageSnippet("m1", "运维", "突发！机房服务器挂了，立刻处理！", nowDt.toString())))
        val out = engine.evaluate(req, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(EventUrgency.IMMEDIATE, out.decision.urgency)
        assertEquals(WakeAction.WAKE_IMMEDIATE, out.wakeResult?.action)
    }

    @Test
    fun `scenario 1 routine textbook reminder does NOT falsely wake user`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.YES,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.CAN_WAIT,
                eventStatus = EventStatus.OPEN,
                evidenceIds = listOf("m1"),
                reason = "常规课前提醒带教材"
            )
        }
        val req = baseRequest(listOf(ContextMessageSnippet("m1", "李老师", "明天上课记得带教材", nowDt.toString())))
        val out = engine.evaluate(req, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(WakeAction.DEFER_TO_SESSION_END, out.wakeResult?.action)
        assertNull(out.wakeResult?.targetWakeAt)
        assertTrue(out.wakeResult?.highlightInBriefing == true)

        // Even under fallback mode, routine reminder must not wake immediately
        val fallbackOut = EventAggregationEngine(object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest) = AiCallResult.Failure("offline")
            override suspend fun testConnection() = Result.failure<String>(RuntimeException())
        }, wakeTimeCalculator = wakeCalc).evaluate(req, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertNotEquals(WakeAction.WAKE_IMMEDIATE, fallbackOut.wakeResult?.action)
    }

    @Test
    fun `scenario 2 report due tomorrow afternoon defers when wake 0730 is earlier`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.YES,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.TIME_BOUND,
                eventStatus = EventStatus.OPEN,
                completionDeadlineAt = "2026-12-16T17:00:00+08:00",
                estimatedDurationMinutes = EstimatedDurationMinutes(20, 30),
                evidenceIds = listOf("m1"),
                deadlineEvidenceIds = listOf("m1"),
                reason = "明天下午五点前交报告"
            )
        }
        val req = baseRequest(listOf(ContextMessageSnippet("m1", "辅导员", "明天下午五点前提交报告", nowDt.toString())))
        val out = engine.evaluate(req, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(WakeAction.DEFER_TO_SESSION_END, out.wakeResult?.action)
    }

    @Test
    fun `scenario 3 gather at 0700 schedules wake at 0600 (0700 - 30 - 15 - 15)`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.YES,
                risk = EventRisk.HIGH,
                urgency = EventUrgency.TIME_BOUND,
                eventStatus = EventStatus.OPEN,
                completionDeadlineAt = "2026-12-16T07:00:00+08:00",
                estimatedDurationMinutes = EstimatedDurationMinutes(15, 30),
                evidenceIds = listOf("m1"),
                deadlineEvidenceIds = listOf("m1"),
                reason = "明早七点准时集合"
            )
        }
        val req = baseRequest(listOf(ContextMessageSnippet("m1", "班长", "明早七点操场集合", nowDt.toString())))
        val out = engine.evaluate(req, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(WakeAction.SCHEDULE_WAKE, out.wakeResult?.action)
        assertEquals(OffsetDateTime.parse("2026-12-16T06:00:00+08:00").toInstant(), out.wakeResult?.targetWakeAt)
    }

    @Test
    fun `scenario 4 reschedule 30 minutes earlier moves wake time to 0530`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 2,
                requiresUser = TriState.YES,
                risk = EventRisk.HIGH,
                urgency = EventUrgency.TIME_BOUND,
                eventStatus = EventStatus.UPDATED,
                completionDeadlineAt = "2026-12-16T06:30:00+08:00",
                estimatedDurationMinutes = EstimatedDurationMinutes(15, 30),
                evidenceIds = listOf("m2"),
                deadlineEvidenceIds = listOf("m2"),
                reason = "集合时间提前半小时至06:30"
            )
        }
        val req = baseRequest(listOf(ContextMessageSnippet("m2", "班长", "集合时间提前半小时，6:30到", nowDt.toString())))
            .copy(eventRevision = 2)
        val out = engine.evaluate(req, { 2 }, EventRisk.HIGH, morningWakeDt.toInstant(), nightConfig)
        assertEquals(WakeAction.SCHEDULE_WAKE, out.wakeResult?.action)
        assertEquals(OffsetDateTime.parse("2026-12-16T05:30:00+08:00").toInstant(), out.wakeResult?.targetWakeAt)
    }

    @Test
    fun `scenario 5 explicit cancellation revokes wake plan`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 2,
                requiresUser = TriState.NO,
                risk = EventRisk.LOW,
                urgency = EventUrgency.CAN_WAIT,
                eventStatus = EventStatus.CANCELLED,
                confidence = 0.95,
                evidenceIds = listOf("m2"),
                resolutionEvidenceIds = listOf("m2"),
                reason = "明早集合已正式取消"
            )
        }
        val req = baseRequest(listOf(ContextMessageSnippet("m2", "班长", "通知：明早集合取消，大家不用早起了", nowDt.toString())))
            .copy(eventRevision = 2)
        val out = engine.evaluate(req, { 2 }, EventRisk.HIGH, morningWakeDt.toInstant(), nightConfig)
        assertEquals(EventStatus.CANCELLED, out.decision.eventStatus)
        assertEquals(WakeAction.IGNORE_TO_SUMMARY, out.wakeResult?.action)
    }

    @Test
    fun `scenario 6 and 7 forwarded third-party task and partial student notice do not wake non-target user`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.NO,
                risk = EventRisk.LOW,
                urgency = EventUrgency.CAN_WAIT,
                eventStatus = EventStatus.OPEN,
                evidenceIds = listOf("m1"),
                reason = "仅针对未交名单中的其他同学，与本人无关"
            )
        }
        val req1 = baseRequest(listOf(ContextMessageSnippet("m1", "同学", "转发：请计算机2班张三明早去领表", nowDt.toString())))
        val out1 = engine.evaluate(req1, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(WakeAction.IGNORE_TO_SUMMARY, out1.wakeResult?.action)

        val req2 = baseRequest(listOf(ContextMessageSnippet("m1", "老师", "以下3位同学明早补测：李四、王五、赵六", nowDt.toString())))
        val out2 = engine.evaluate(req2, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(WakeAction.IGNORE_TO_SUMMARY, out2.wakeResult?.action)
    }

    @Test
    fun `scenario 8 multi-user group chatter does NOT falsely escalate`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.NO,
                risk = EventRisk.LOW,
                urgency = EventUrgency.CAN_WAIT,
                eventStatus = EventStatus.OPEN,
                evidenceIds = listOf("m4"),
                reason = "普通群聊闲聊刷屏"
            )
        }
        val msgs = listOf(
            ContextMessageSnippet("m1", "同学A", "哈哈还没睡", "2026-12-16T02:00:00+08:00"),
            ContextMessageSnippet("m2", "同学B", "我也醒着", "2026-12-16T02:00:20+08:00"),
            ContextMessageSnippet("m3", "同学C", "明天早八", "2026-12-16T02:00:40+08:00"),
            ContextMessageSnippet("m4", "同学D", "晚安啦", "2026-12-16T02:01:00+08:00")
        )
        val out = engine.evaluate(baseRequest(msgs), { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(WakeAction.IGNORE_TO_SUMMARY, out.wakeResult?.action)
    }

    @Test
    fun `scenario 9 family consecutive urgent contact escalates to WAKE_IMMEDIATE`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.UNKNOWN,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.CAN_WAIT,
                eventStatus = EventStatus.OPEN,
                evidenceIds = listOf("m2"),
                reason = "私聊消息"
            )
        }
        val msgs = listOf(
            ContextMessageSnippet("m1", "妈妈", "在吗？", "2026-12-16T02:00:00+08:00"),
            ContextMessageSnippet("m2", "妈妈", "快接电话急事！", "2026-12-16T02:01:00+08:00")
        )
        val out = engine.evaluate(baseRequest(msgs, isPrivate = true), { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(WakeAction.WAKE_IMMEDIATE, out.wakeResult?.action)
        assertEquals(EventRisk.HIGH, out.decision.risk)
    }

    @Test
    fun `scenario 10 already submitted resolves event and cancels wake`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 2,
                requiresUser = TriState.NO,
                risk = EventRisk.LOW,
                urgency = EventUrgency.CAN_WAIT,
                eventStatus = EventStatus.RESOLVED,
                confidence = 0.9,
                evidenceIds = listOf("m2"),
                resolutionEvidenceIds = listOf("m2"),
                reason = "本人已提交，无需再提醒"
            )
        }
        val out = engine.evaluate(
            baseRequest(listOf(ContextMessageSnippet("m2", "小明", "我刚刚已提交完成了", nowDt.toString()))).copy(eventRevision = 2),
            { 2 }, EventRisk.MEDIUM, morningWakeDt.toInstant(), nightConfig
        )
        assertEquals(EventStatus.RESOLVED, out.decision.eventStatus)
        assertEquals(WakeAction.IGNORE_TO_SUMMARY, out.wakeResult?.action)
    }

    @Test
    fun `scenario 11 and 12 natural wake without deadline does not fabricate alarm while fixed wake defers`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.YES,
                risk = EventRisk.HIGH,
                urgency = EventUrgency.CAN_WAIT,
                eventStatus = EventStatus.OPEN,
                evidenceIds = listOf("m1"),
                reason = "高关注但可稍后处理的事项"
            )
        }
        val req = baseRequest(listOf(ContextMessageSnippet("m1", "导师", "记得明天检查实验数据", nowDt.toString())), plannedEndIso = null)
        val naturalOut = engine.evaluate(req, { 1 }, null, null, nightConfig)
        assertEquals(WakeAction.IGNORE_TO_SUMMARY, naturalOut.wakeResult?.action)
        assertNull(naturalOut.wakeResult?.targetWakeAt)
        assertTrue(naturalOut.wakeResult?.highlightInBriefing == true)

        val fixedOut = engine.evaluate(req, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(WakeAction.DEFER_TO_SESSION_END, fixedOut.wakeResult?.action)
    }

    @Test
    fun `scenario 13 explicit watchIntent matches and marks requiresUser YES`() = runTest {
        val analyzer = LocalFallbackAnalyzer()
        val req = baseRequest(
            messages = listOf(ContextMessageSnippet("m1", "张老师", "通知：明天停课一次", nowDt.toString())),
            watchIntent = "等待张老师通知是否停课"
        )
        val res = analyzer.analyze(req, "offline")
        assertEquals(TriState.YES, res.requiresUser)
        assertEquals(EventRisk.HIGH, res.risk)
    }

    @Test
    fun `urgency UNKNOWN or missing-deadline TIME_BOUND on emergency escalates to WAKE_IMMEDIATE`() = runTest {
        val unknownEngine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.YES,
                risk = EventRisk.MEDIUM,
                urgency = EventUrgency.UNKNOWN,
                eventStatus = EventStatus.OPEN,
                evidenceIds = listOf("m1"),
                reason = "不确定紧迫度"
            )
        }
        val emergencyReq = baseRequest(listOf(ContextMessageSnippet("m1", "家人", "救命，突发事故送医院了！", nowDt.toString())))
        val outUnknown = unknownEngine.evaluate(emergencyReq, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(EventRisk.HIGH, outUnknown.decision.risk)
        assertEquals(EventUrgency.IMMEDIATE, outUnknown.decision.urgency)
        assertEquals(WakeAction.WAKE_IMMEDIATE, outUnknown.wakeResult?.action)

        val timeBoundNoDeadlineEngine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.YES,
                risk = EventRisk.LOW,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = null,
                eventStatus = EventStatus.OPEN,
                evidenceIds = listOf("m1"),
                reason = "未提取到截止时间"
            )
        }
        val outNoDeadline = timeBoundNoDeadlineEngine.evaluate(emergencyReq, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(EventRisk.HIGH, outNoDeadline.decision.risk)
        assertEquals(EventUrgency.IMMEDIATE, outNoDeadline.decision.urgency)
        assertEquals(WakeAction.WAKE_IMMEDIATE, outNoDeadline.wakeResult?.action)
    }

    @Test
    fun `valid HIGH TIME_BOUND emergency with explicit future deadline preserves scheduled wake`() = runTest {
        val engine = fixedAiEngine { req ->
            AiDecisionResponse(
                schemaVersion = "1.0",
                requestId = req.requestId,
                sessionId = req.sessionId,
                eventId = req.eventId,
                eventRevision = 1,
                requiresUser = TriState.YES,
                risk = EventRisk.HIGH,
                urgency = EventUrgency.TIME_BOUND,
                completionDeadlineAt = "2026-12-16T06:00:00+08:00",
                estimatedDurationMinutes = EstimatedDurationMinutes(15, 30),
                eventStatus = EventStatus.OPEN,
                evidenceIds = listOf("m1"),
                deadlineEvidenceIds = listOf("m1"),
                reason = "紧急集合明早六点"
            )
        }
        val req = baseRequest(listOf(ContextMessageSnippet("m1", "队长", "紧急集合，明早6点到操场", nowDt.toString())))
        val out = engine.evaluate(req, { 1 }, null, morningWakeDt.toInstant(), nightConfig)
        assertEquals(EventUrgency.TIME_BOUND, out.decision.urgency)
        assertEquals(WakeAction.SCHEDULE_WAKE, out.wakeResult?.action)
        assertEquals(OffsetDateTime.parse("2026-12-16T05:00:00+08:00").toInstant(), out.wakeResult?.targetWakeAt)
    }
}
