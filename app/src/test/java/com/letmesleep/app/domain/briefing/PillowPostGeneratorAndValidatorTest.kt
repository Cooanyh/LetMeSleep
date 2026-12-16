package com.letmesleep.app.domain.briefing

import com.letmesleep.app.data.ai.OpenAiBriefingEditorialProvider
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneId

class PillowPostGeneratorAndValidatorTest {

    private val shanghaiZone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun ms(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    @Test
    fun `8 and 9 - merges multiple messages of same event while keeping separate events independent`() {
        val ctx = BriefingSessionContext(
            sessionId = "s-multi",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:10:00+08:00"),
            endAtMillis = ms("2026-12-16T07:30:00+08:00"),
            messages = listOf(
                BriefingSourceMessage("m1", "s-multi", "c1", "班级群", "GROUP", "WECHAT", "班长", "今晚要交实验报告", "FULL", ms("2026-12-16T00:20:00+08:00")),
                BriefingSourceMessage("m2", "s-multi", "c1", "班级群", "GROUP", "WECHAT", "助教", "报告命名格式为学号+姓名", "FULL", ms("2026-12-16T01:00:00+08:00")),
                BriefingSourceMessage("m3", "s-multi", "c1", "班级群", "GROUP", "WECHAT", "林同学", "明天下午三点篮球赛记得来看", "FULL", ms("2026-12-16T01:30:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    eventId = "ev-report",
                    sessionId = "s-multi",
                    conversationId = "c1",
                    conversationLabel = "班级群",
                    conversationType = "GROUP",
                    title = "提交实验报告",
                    status = "UPDATED",
                    risk = "HIGH",
                    urgency = "TIME_BOUND",
                    completionDeadlineAtIso = "2026-12-16T10:00:00+08:00",
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = 30,
                    revision = 2,
                    requiresUser = "YES",
                    reason = "班长与助教先后发布实验报告提交及命名要求",
                    updatedAtMillis = ms("2026-12-16T01:00:00+08:00"),
                    matchedWatchIntent = false,
                    watchIntentEvidence = null,
                    evidenceMessageIds = listOf("m1", "m2")
                ),
                BriefingSourceEvent(
                    eventId = "ev-bball",
                    sessionId = "s-multi",
                    conversationId = "c1",
                    conversationLabel = "班级群",
                    conversationType = "GROUP",
                    title = "下午三点篮球赛",
                    status = "OPEN",
                    risk = "MEDIUM",
                    urgency = "CAN_WAIT",
                    completionDeadlineAtIso = null,
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = null,
                    revision = 1,
                    requiresUser = "YES",
                    reason = "同学通知明天下午篮球赛",
                    updatedAtMillis = ms("2026-12-16T01:30:00+08:00"),
                    matchedWatchIntent = false,
                    watchIntentEvidence = null,
                    evidenceMessageIds = listOf("m3")
                )
            )
        )

        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 1, zoneId = shanghaiZone)
        val allArticles = content.leadArticles + content.sections.flatMap { it.articles }

        // Event 1 merged m1 + m2 into 1 article; Event 2 stayed independent
        val reportArticle = allArticles.firstOrNull { "ev-report" in it.eventIds }
        val bballArticle = allArticles.firstOrNull { "ev-bball" in it.eventIds }
        assertNotNull(reportArticle)
        assertNotNull(bballArticle)
        assertEquals(listOf("m1", "m2"), reportArticle!!.evidenceIds)
        assertEquals(listOf("m3"), bballArticle!!.evidenceIds)
        assertEquals(2, content.todos.size)
    }

    @Test
    fun `10 - rescheduled event highlights latest effective status and marks earlier steps superseded`() {
        val ctx = BriefingSessionContext(
            sessionId = "s-reschedule",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-15T22:00:00+08:00"),
            endAtMillis = ms("2026-12-16T07:30:00+08:00"),
            messages = listOf(
                BriefingSourceMessage("m1", "s-reschedule", "c1", "班级交流群", "GROUP", "WECHAT", "张老师", "原定09:00交报告", "FULL", ms("2026-12-15T22:30:00+08:00")),
                BriefingSourceMessage("m2", "s-reschedule", "c1", "班级交流群", "GROUP", "WECHAT", "张老师", "最新延后到今天15:00前提交", "FULL", ms("2026-12-16T06:30:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    eventId = "ev-1",
                    sessionId = "s-reschedule",
                    conversationId = "c1",
                    conversationLabel = "班级交流群",
                    conversationType = "GROUP",
                    title = "实验报告提交",
                    status = "UPDATED",
                    risk = "HIGH",
                    urgency = "TIME_BOUND",
                    completionDeadlineAtIso = "2026-12-16T15:00:00+08:00",
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = 40,
                    revision = 2,
                    requiresUser = "YES",
                    reason = "老师将截止时间延后至15:00",
                    updatedAtMillis = ms("2026-12-16T06:30:00+08:00"),
                    matchedWatchIntent = false,
                    watchIntentEvidence = null,
                    evidenceMessageIds = listOf("m1", "m2")
                )
            )
        )

        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 2, zoneId = shanghaiZone)
        assertEquals(1, content.timelines.size)
        val timeline = content.timelines.first()
        assertTrue(timeline.finalEffectiveStatus.contains("12月16日 15:00"))
        assertTrue(timeline.steps.first().isSuperseded)
        assertTrue(timeline.steps.last().isLatestEffective)
        assertTrue(content.todos.first().deadlineLabel?.contains("15:00") == true)
    }

    @Test
    fun `11 - cancelled event is excluded from active todos and marked cancelled`() {
        val ctx = BriefingSessionContext(
            sessionId = "s-cancel",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:00:00+08:00"),
            endAtMillis = ms("2026-12-16T07:30:00+08:00"),
            messages = listOf(
                BriefingSourceMessage("m1", "s-cancel", "c1", "项目群", "GROUP", "WECHAT", "PM", "明早8点例会", "FULL", ms("2026-12-16T00:15:00+08:00")),
                BriefingSourceMessage("m2", "s-cancel", "c1", "项目群", "GROUP", "WECHAT", "PM", "例会已取消", "FULL", ms("2026-12-16T06:10:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    eventId = "ev-cancel",
                    sessionId = "s-cancel",
                    conversationId = "c1",
                    conversationLabel = "项目群",
                    conversationType = "GROUP",
                    title = "早间项目例会",
                    status = "CANCELLED",
                    risk = "LOW",
                    urgency = "CAN_WAIT",
                    completionDeadlineAtIso = "2026-12-16T08:00:00+08:00",
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = 30,
                    revision = 2,
                    requiresUser = "NO",
                    reason = "PM 已取消早间例会",
                    updatedAtMillis = ms("2026-12-16T06:10:00+08:00"),
                    matchedWatchIntent = false,
                    watchIntentEvidence = null,
                    evidenceMessageIds = listOf("m1", "m2")
                )
            )
        )

        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 3, zoneId = shanghaiZone)
        assertTrue("Cancelled event must not enter active todos", content.todos.isEmpty())
        val allArticles = content.leadArticles + content.sections.flatMap { it.articles }
        val art = allArticles.first { "ev-cancel" in it.eventIds }
        assertTrue(art.isCancelledOrResolved)
        assertTrue(art.latestStatus?.contains("取消") == true)
    }

    @Test
    fun `12 and 13 - validator rejects forged evidenceId and cross-session eventId`() {
        val validator = BriefingValidator()
        val ctx = BriefingSessionContext(
            sessionId = "session-A",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.SHADOW,
            startAtMillis = ms("2026-12-16T00:00:00+08:00"),
            endAtMillis = ms("2026-12-16T07:00:00+08:00"),
            messages = listOf(
                BriefingSourceMessage("msg-A1", "session-A", "c1", "群A", "GROUP", "WECHAT", "甲", "通知", "FULL", ms("2026-12-16T01:00:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    eventId = "ev-A1",
                    sessionId = "session-A",
                    conversationId = "c1",
                    conversationLabel = "群A",
                    conversationType = "GROUP",
                    title = "事项A",
                    status = "OPEN",
                    risk = "MEDIUM",
                    urgency = "CAN_WAIT",
                    completionDeadlineAtIso = null,
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = null,
                    revision = 1,
                    requiresUser = "YES",
                    reason = "测试",
                    updatedAtMillis = ms("2026-12-16T01:00:00+08:00"),
                    matchedWatchIntent = false,
                    watchIntentEvidence = null,
                    evidenceMessageIds = listOf("msg-A1")
                )
            )
        )
        val baseline = LocalBriefingGenerator.generate(ctx, 1, shanghaiZone)

        // Bad evidenceId
        val badEvidenceDraft = BriefingAiDraft(
            schemaVersion = 1,
            sessionId = "session-A",
            headline = "头条",
            introduction = "导读",
            leadArticles = listOf(
                BriefingAiArticleDraft(
                    title = "标题",
                    category = "动态",
                    paragraphs = listOf("正文"),
                    eventIds = listOf("ev-A1"),
                    evidenceIds = listOf("msg-FOREIGN-999")
                )
            ),
            closingNote = "晚安"
        )
        assertTrue(validator.validateAndBindFacts(ctx, badEvidenceDraft, baseline, shanghaiZone) is BriefingValidationResult.Invalid)

        // Cross-session eventId
        val crossSessionEventDraft = BriefingAiDraft(
            schemaVersion = 1,
            sessionId = "session-A",
            headline = "头条",
            introduction = "导读",
            leadArticles = listOf(
                BriefingAiArticleDraft(
                    title = "标题",
                    category = "动态",
                    paragraphs = listOf("正文"),
                    eventIds = listOf("ev-OTHER-SESSION"),
                    evidenceIds = listOf("msg-A1")
                )
            ),
            closingNote = "晚安"
        )
        assertTrue(validator.validateAndBindFacts(ctx, crossSessionEventDraft, baseline, shanghaiZone) is BriefingValidationResult.Invalid)
    }

    @Test
    fun `16 and 17 - blocked conversation excluded and STRICT mode anonymizes labels in cloud payload`() {
        val ctx = BriefingSessionContext(
            sessionId = "s-priv",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:00:00+08:00"),
            endAtMillis = ms("2026-12-16T07:00:00+08:00"),
            userNickname = "张小明",
            watchIntent = "手机13800138000来电",
            messages = listOf(
                BriefingSourceMessage("m-open", "s-priv", "conv-open", "公开班群", "GROUP", "WECHAT", "王老师", "明早交表，联系 13912345678", "FULL", ms("2026-12-16T01:00:00+08:00")),
                BriefingSourceMessage("m-secret", "s-priv", "conv-blocked", "私密家庭群", "GROUP", "WECHAT", "妈妈", "密码是998877", "FULL", ms("2026-12-16T02:00:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    eventId = "ev-open",
                    sessionId = "s-priv",
                    conversationId = "conv-open",
                    conversationLabel = "公开班群",
                    conversationType = "GROUP",
                    title = "交表通知",
                    status = "OPEN",
                    risk = "HIGH",
                    urgency = "TIME_BOUND",
                    completionDeadlineAtIso = null,
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = null,
                    revision = 1,
                    requiresUser = "YES",
                    reason = "王老师通知交表",
                    updatedAtMillis = ms("2026-12-16T01:00:00+08:00"),
                    matchedWatchIntent = false,
                    watchIntentEvidence = null,
                    evidenceMessageIds = listOf("m-open")
                ),
                BriefingSourceEvent(
                    eventId = "ev-secret",
                    sessionId = "s-priv",
                    conversationId = "conv-blocked",
                    conversationLabel = "私密家庭群",
                    conversationType = "GROUP",
                    title = "家里秘密",
                    status = "OPEN",
                    risk = "LOW",
                    urgency = "CAN_WAIT",
                    completionDeadlineAtIso = null,
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = null,
                    revision = 1,
                    requiresUser = "NO",
                    reason = "家庭消息",
                    updatedAtMillis = ms("2026-12-16T02:00:00+08:00"),
                    matchedWatchIntent = false,
                    watchIntentEvidence = null,
                    evidenceMessageIds = listOf("m-secret")
                )
            ),
            blockedConversationIds = setOf("conv-blocked"),
            privacyLevel = "STRICT",
            redactBeforeAi = true
        )

        val payloadHelper = OpenAiBriefingEditorialProvider(
            settingsRepository = null,
            cipher = object : TextCipher {
                override fun encrypt(plainText: String) = plainText
                override fun decrypt(cipherText: String) = cipherText
            }
        )
        // Use helper method directly with allowed messages/events filtered
        val allowedMsgs = ctx.messages.filter { it.conversationId !in ctx.blockedConversationIds }
        val allowedEvs = ctx.events.filter { it.conversationId !in ctx.blockedConversationIds }
        val payloadJson = payloadHelper.buildSanitizedEditorialPayload(
            ctx = ctx,
            allowedMessages = allowedMsgs,
            allowedEvents = allowedEvs,
            privacyLevel = "STRICT",
            redactSensitive = true
        )

        assertFalse(payloadJson.contains("私密家庭群"))
        assertFalse(payloadJson.contains("998877"))
        assertFalse(payloadJson.contains("公开班群"))
        assertFalse(payloadJson.contains("王老师"))
        assertFalse(payloadJson.contains("13912345678"))
        assertFalse(payloadJson.contains("13800138000"))
        assertFalse(payloadJson.contains("张小明"))
        assertTrue(payloadJson.contains("会话-1"))
        assertTrue(payloadJson.contains("联系人-1"))
        assertTrue(payloadJson.contains("[手机号已脱敏]"))
    }

    @Test
    fun `18 - zero messages without gaps produces calm quiet edition`() {
        val ctx = BriefingSessionContext(
            sessionId = "s-empty",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:00:00+08:00"),
            endAtMillis = ms("2026-12-16T07:45:00+08:00")
        )
        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 5, zoneId = shanghaiZone)
        assertTrue(content.isQuietEdition)
        assertEquals("本期一切平静", content.headline)
        assertFalse(content.guardNote.hasCoverageGaps)
    }

    @Test
    fun `19 - coverage gap prevents claiming everything is calm`() {
        val ctx = BriefingSessionContext(
            sessionId = "s-gap",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:00:00+08:00"),
            endAtMillis = ms("2026-12-16T07:45:00+08:00"),
            coverageGaps = listOf(
                BriefingSourceGap(
                    gapId = "g1",
                    startAtMillis = ms("2026-12-16T03:12:00+08:00"),
                    endAtMillis = ms("2026-12-16T03:16:00+08:00"),
                    cause = "通知监听服务断开",
                    severity = "HIGH"
                )
            )
        )
        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 6, zoneId = shanghaiZone)
        assertFalse(content.isQuietEdition)
        assertFalse(content.headline.contains("一切平静"))
        assertFalse(content.introduction.contains("一切平静"))
        assertTrue(content.guardNote.hasCoverageGaps)
        assertTrue(content.guardNote.coverageGapSummaries.first().contains("03:12"))
    }

    @Test
    fun `20 - afternoon nap uses afternoon greeting and nap edition never morning greeting`() {
        val endMs = ms("2026-12-16T14:40:00+08:00")
        val edition = BriefingEditionResolver.resolveEditionLabel(RestMode.NAP, endMs, shanghaiZone)
        val greeting = BriefingEditionResolver.resolveGreeting(endMs, shanghaiZone)
        assertEquals("午后小憩版", edition)
        assertEquals("下午好", greeting)

        val ctx = BriefingSessionContext(
            sessionId = "s-nap",
            restMode = RestMode.NAP,
            guardMode = GuardMode.SHADOW,
            startAtMillis = ms("2026-12-16T14:00:00+08:00"),
            endAtMillis = endMs
        )
        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 7, zoneId = shanghaiZone)
        assertTrue(content.introduction.startsWith("下午好"))
        assertFalse(content.introduction.contains("早上好"))
    }
}
