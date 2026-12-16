package com.letmesleep.app.domain.briefing

import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneId

class Batch5BriefingRegressionTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun ms(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    private fun baseContext(
        events: List<BriefingSourceEvent> = emptyList(),
        messages: List<BriefingSourceMessage> = emptyList(),
        alarmExecutions: List<BriefingSourceAlarmExecution> = emptyList(),
        coverageGaps: List<BriefingSourceGap> = emptyList(),
        activeFollowUps: List<BriefingFollowUpLink> = emptyList(),
        totalEventLinkedEvidenceCount: Map<String, Int> = emptyMap(),
        blockedConversationIds: Set<String> = emptySet(),
        incompleteAnalysisCount: Int = 0
    ): BriefingSessionContext = BriefingSessionContext(
        sessionId = "s-b5",
        restMode = RestMode.NIGHT,
        guardMode = GuardMode.REAL,
        startAtMillis = ms("2026-12-16T00:00:00+08:00"),
        endAtMillis = ms("2026-12-16T07:30:00+08:00"),
        messages = messages,
        events = events,
        decisions = emptyList(),
        wakePlans = emptyList(),
        alarmExecutions = alarmExecutions,
        coverageGaps = coverageGaps,
        activeFollowUps = activeFollowUps,
        totalEventLinkedEvidenceCount = totalEventLinkedEvidenceCount,
        blockedConversationIds = blockedConversationIds,
        incompleteAnalysisCount = incompleteAnalysisCount
    )

    @Test
    fun `BRI-01 BRI-02 BRI-03 BRI-04 BRI-07 BRI-08 - BriefingValidator restores omitted urgents, dedups events, sorts primary event, checks markup and gap honesty`() {
        val msgs = (1..14).map { idx ->
            val cid = if (idx <= 2) "c-high" else "c-extra-$idx"
            BriefingSourceMessage(
                messageId = "m$idx",
                sessionId = "s-b5",
                conversationId = cid,
                conversationLabel = if (idx <= 2) "项目核心群" else "群$idx",
                conversationType = "GROUP",
                sourceApp = "WECHAT",
                senderLabel = "联系人$idx",
                content = if (idx <= 2) "紧急故障需要处理" else "普通沟通内容第$idx 条通知",
                visibility = "FULL",
                receivedAtMillis = ms("2026-12-16T01:00:00+08:00") + idx * 60_000L
            )
        }
        val evUrgent = BriefingSourceEvent(
            eventId = "ev-urgent",
            sessionId = "s-b5",
            conversationId = "c-high",
            conversationLabel = "项目核心群",
            conversationType = "GROUP",
            title = "线上服务告警",
            status = "OPEN",
            risk = "CRITICAL",
            urgency = "IMMEDIATE",
            completionDeadlineAtIso = "2026-12-16T08:00:00+08:00",
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = 20,
            revision = 1,
            requiresUser = "YES",
            reason = "核心接口出现异常需立即确认",
            updatedAtMillis = ms("2026-12-16T01:05:00+08:00"),
            matchedWatchIntent = false,
            watchIntentEvidence = null,
            evidenceMessageIds = listOf("m1", "m2")
        )
        val evLow = BriefingSourceEvent(
            eventId = "ev-low",
            sessionId = "s-b5",
            conversationId = "c-high",
            conversationLabel = "项目核心群",
            conversationType = "GROUP",
            title = "补充讨论通知",
            status = "CANCELLED",
            risk = "LOW",
            urgency = "CAN_WAIT",
            completionDeadlineAtIso = null,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = null,
            revision = 1,
            requiresUser = "NO",
            reason = "已取消",
            updatedAtMillis = ms("2026-12-16T01:04:00+08:00"),
            matchedWatchIntent = false,
            watchIntentEvidence = null,
            evidenceMessageIds = listOf("m1")
        )
        val blockedMsg = BriefingSourceMessage(
            messageId = "m-blocked",
            sessionId = "s-b5",
            conversationId = "c-blocked",
            conversationLabel = "隐私群",
            conversationType = "GROUP",
            sourceApp = "WECHAT",
            senderLabel = "隐私人",
            content = "不允许上传云端",
            visibility = "FULL",
            receivedAtMillis = ms("2026-12-16T02:00:00+08:00")
        )
        val ctx = baseContext(
            events = listOf(evLow, evUrgent),
            messages = msgs + blockedMsg,
            coverageGaps = listOf(
                BriefingSourceGap("g-1", ms("2026-12-16T03:00:00+08:00"), ms("2026-12-16T03:20:00+08:00"), "监听断开", "HIGH")
            ),
            totalEventLinkedEvidenceCount = mapOf("ev-low" to 4, "ev-urgent" to 3),
            blockedConversationIds = setOf("c-blocked")
        )
        val baseline = LocalBriefingGenerator.generate(ctx, issueNumber = 1, zoneId = shanghai, referenceNowMillis = ctx.endAtMillis)
        val validator = BriefingValidator()

        // 1) BRI-07: gap dishonesty in headline/introduction/closingNote must be sanitized to honest baseline when gaps exist
        val dishonestDraft = BriefingAiDraft(
            schemaVersion = 1,
            sessionId = "s-b5",
            headline = "一切平静",
            introduction = "风平浪静，没有任何消息遗漏。",
            closingNote = "整夜全程无遗漏且全部送达。",
            sections = listOf(
                BriefingAiSectionDraft(
                    title = "重要事项",
                    articles = listOf(
                        BriefingAiArticleDraft(
                            title = "告警通知",
                            category = "工作与学业",
                            sourceLabel = "项目核心群",
                            paragraphs = listOf("核心接口出现异常"),
                            eventIds = listOf("ev-urgent"),
                            evidenceIds = listOf("m1", "m2")
                        )
                    )
                )
            )
        )
        val dishonestRes = validator.validateAndBindFacts(ctx, dishonestDraft, baseline, shanghai, ctx.endAtMillis)
        assertTrue(dishonestRes is BriefingValidationResult.Valid)
        val sanitizedContent = (dishonestRes as BriefingValidationResult.Valid).content
        assertEquals(baseline.headline, sanitizedContent.headline)
        assertEquals(baseline.introduction, sanitizedContent.introduction)
        assertEquals(baseline.closingNote, sanitizedContent.closingNote)

        // 2) BRI-07: unsafe script markup in sourceLabel with whitespace bypass must fail validation
        val unsafeSourceDraft = dishonestDraft.copy(
            closingNote = "以上内容供醒后核对。",
            sections = listOf(
                BriefingAiSectionDraft(
                    title = "重要事项",
                    articles = listOf(
                        BriefingAiArticleDraft(
                            title = "告警通知",
                            category = "工作与学业",
                            sourceLabel = "< script >alert(1)",
                            paragraphs = listOf("正文"),
                            eventIds = listOf("ev-urgent"),
                            evidenceIds = listOf("m1")
                        )
                    )
                )
            )
        )
        assertTrue(validator.validateAndBindFacts(ctx, unsafeSourceDraft, baseline, shanghai, ctx.endAtMillis) is BriefingValidationResult.Invalid)

        // 3) BRI-01 + BRI-02 + BRI-03 + BRI-04 + BRI-08:
        val omittedUrgentDraft = BriefingAiDraft(
            schemaVersion = 1,
            sessionId = "s-b5",
            headline = "晨间摘要",
            introduction = "以下为夜间消息整理。",
            closingNote = "存在监听中断记录，醒后建议复核。",
            sections = listOf(
                BriefingAiSectionDraft(
                    title = "消息整理",
                    articles = listOf(
                        BriefingAiArticleDraft(
                            title = "补充与告警聚合",
                            category = "工作与学业",
                            paragraphs = listOf("聚合段落"),
                            eventIds = listOf("ev-low"),
                            evidenceIds = listOf("m1")
                        )
                    )
                )
            ),
            shortNews = (3..14).map { idx ->
                BriefingAiShortNewsDraft(
                    source = "群$idx",
                    summary = "短讯第$idx 条内容",
                    evidenceIds = listOf("m$idx")
                )
            }
        )
        val res = validator.validateAndBindFacts(ctx, omittedUrgentDraft, baseline, shanghai, ctx.endAtMillis)
        assertTrue(res is BriefingValidationResult.Valid)
        val content = (res as BriefingValidationResult.Valid).content
        // BRI-02: missing urgent ev-urgent from baseline must be restored!
        assertTrue((content.leadArticles + content.sections.flatMap { it.articles }).any { "ev-urgent" in it.eventIds })
        assertNotNull(content.urgentAlert)
        // BRI-08: total shortNews capped at 12 while including blocked message m-blocked!
        assertTrue(content.shortNews.size <= 12)
        assertTrue(content.shortNews.any { "m-blocked" in it.evidenceIds })

        // BRI-01 + BRI-03 + BRI-04: validate inferred eventIds, deduplication, and union purged count
        val inferredDraft = omittedUrgentDraft.copy(
            sections = listOf(
                BriefingAiSectionDraft(
                    title = "重要事项",
                    articles = listOf(
                        BriefingAiArticleDraft(
                            title = "主条",
                            category = "工作与学业",
                            paragraphs = listOf("第一条"),
                            eventIds = emptyList(),
                            evidenceIds = listOf("m1", "m2")
                        ),
                        BriefingAiArticleDraft(
                            title = "重复同事件条",
                            category = "工作与学业",
                            paragraphs = listOf("重复条"),
                            eventIds = listOf("ev-low", "ev-urgent"),
                            evidenceIds = listOf("m1", "m2")
                        )
                    )
                )
            ),
            shortNews = emptyList()
        )
        val inferredRes = validator.validateAndBindFacts(ctx, inferredDraft, baseline, shanghai, ctx.endAtMillis) as BriefingValidationResult.Valid
        val boundArticles = inferredRes.content.sections.flatMap { it.articles } + inferredRes.content.leadArticles
        assertEquals(1, boundArticles.count { it.eventIds.toSet() == setOf("ev-low", "ev-urgent") })
        val primaryBound = boundArticles.first { "ev-urgent" in it.eventIds }
        // BRI-04: purged count reflects max missing-from-session delta across linked events without double-counting shared evidence (max(4-1, 3-2) = 3)
        assertEquals(3, primaryBound.purgedEvidenceCount)
    }

    @Test
    fun `BRI-05 - SESSION_END alarm execution does not increment actualWakeCount or trigger false early wake text`() {
        val ctx = baseContext(
            alarmExecutions = listOf(
                BriefingSourceAlarmExecution(
                    planId = "plan-end",
                    planType = "SESSION_END",
                    status = "AUDIO_PLAYED",
                    targetAtMillis = ms("2026-12-16T07:30:00+08:00"),
                    audioStartedAtMillis = ms("2026-12-16T07:30:01+08:00"),
                    userStoppedAtMillis = ms("2026-12-16T07:31:00+08:00")
                )
            )
        )
        val guardNote = LocalBriefingGenerator.buildGuardNote(ctx, shanghai)
        assertEquals(0, guardNote.actualWakeCount)
        assertTrue(guardNote.summarySentence.contains("未主动提前唤醒"))
    }

    @Test
    fun `BRI-06 - non-time GaWei update stays MODIFIED_REQUIREMENT without false time supersession`() {
        val ev = BriefingSourceEvent(
            eventId = "ev-loc",
            sessionId = "s-b5",
            conversationId = "c1",
            conversationLabel = "课程群",
            conversationType = "GROUP",
            title = "早八实验提交通知",
            status = "UPDATED",
            risk = "MEDIUM",
            urgency = "TIME_BOUND",
            completionDeadlineAtIso = "2026-12-16T08:00:00+08:00",
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = 30,
            revision = 2,
            requiresUser = "YES",
            reason = "补充方式变更",
            updatedAtMillis = ms("2026-12-16T01:20:00+08:00"),
            matchedWatchIntent = false,
            watchIntentEvidence = null,
            evidenceMessageIds = listOf("m-time", "m-loc")
        )
        val m1 = BriefingSourceMessage(
            messageId = "m-time",
            sessionId = "s-b5",
            conversationId = "c1",
            conversationLabel = "课程群",
            conversationType = "GROUP",
            sourceApp = "WECHAT",
            senderLabel = "助教",
            content = "明早 08:00 前提交实验报告",
            visibility = "FULL",
            receivedAtMillis = ms("2026-12-16T01:00:00+08:00")
        )
        val m2 = BriefingSourceMessage(
            messageId = "m-loc",
            sessionId = "s-b5",
            conversationId = "c1",
            conversationLabel = "课程群",
            conversationType = "GROUP",
            sourceApp = "WECHAT",
            senderLabel = "助教",
            content = "提交方式改为在线网盘上传",
            visibility = "FULL",
            receivedAtMillis = ms("2026-12-16T01:20:00+08:00")
        )
        val analysis = EventProgressionAnalyzer.analyze(
            ev = ev,
            evMessages = listOf(m1, m2),
            evDecisions = emptyList(),
            sessionStartMillis = ms("2026-12-16T00:00:00+08:00"),
            sessionEndMillis = ms("2026-12-16T07:30:00+08:00"),
            zoneId = shanghai,
            referenceNowMillis = ms("2026-12-16T07:30:00+08:00")
        )!!
        assertFalse(analysis.steps.first().isSuperseded)
        assertEquals(EventChangeKind.MODIFIED_REQUIREMENT, analysis.steps.last().changeKind)
    }

    @Test
    fun `BRI-11 - matchFollowUp rejects single accidental bigram overlap on longer unrelated follow-up titles`() {
        val ctx = baseContext(
            activeFollowUps = listOf(
                BriefingFollowUpLink(
                    followUpId = "fu-1",
                    sourceEventId = "ev-old",
                    sourceSessionId = "s-old",
                    conversationId = "c1",
                    conversationLabel = "班级群",
                    title = "周五前提交课程实验大作业报告",
                    lastEvaluatedAtMillis = ms("2026-12-15T10:00:00+08:00")
                )
            )
        )
        val unrelatedEv = BriefingSourceEvent(
            eventId = "ev-other",
            sessionId = "s-b5",
            conversationId = "c1",
            conversationLabel = "班级群",
            conversationType = "GROUP",
            title = "通知：图书馆报告厅讲座报名",
            status = "OPEN",
            risk = "LOW",
            urgency = "CAN_WAIT",
            completionDeadlineAtIso = null,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = null,
            revision = 1,
            requiresUser = "NO",
            reason = "讲座报名",
            updatedAtMillis = ms("2026-12-16T01:00:00+08:00"),
            matchedWatchIntent = false,
            watchIntentEvidence = null,
            evidenceMessageIds = emptyList()
        )
        val matched = LocalBriefingGenerator.matchFollowUp(unrelatedEv, ctx, emptyList())
        assertNull(matched)
    }
}
