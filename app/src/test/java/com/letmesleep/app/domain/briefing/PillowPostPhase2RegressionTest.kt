package com.letmesleep.app.domain.briefing

import com.letmesleep.app.data.briefing.BriefingRepository
import com.letmesleep.app.data.db.BriefingBookmarkEntity
import com.letmesleep.app.data.db.BriefingDao
import com.letmesleep.app.data.db.BriefingGenerationTaskEntity
import com.letmesleep.app.data.db.BriefingIssueEntity
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.feature.report.BriefingPreviewFixtures
import com.letmesleep.app.ui.components.UiFormatters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Comprehensive Phase 2 Pillow Post synthetic test suite covering all 18 scenarios,
 * P0 progression/factual consistency rules, AI validation/fallback, archive filtering,
 * and P2 cross-session follow-up continuity & isolation.
 */
class PillowPostPhase2RegressionTest {

    private val shanghai: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun ms(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    private class TestPlainCipher : TextCipher {
        override fun encrypt(plainText: String): String = "enc:$plainText"
        override fun decrypt(cipherText: String): String? =
            if (cipherText.startsWith("enc:")) cipherText.removePrefix("enc:") else cipherText
    }

    private class FakeBriefingDao : BriefingDao {
        val issues = linkedMapOf<String, BriefingIssueEntity>()
        val bookmarks = linkedMapOf<String, BriefingBookmarkEntity>()
        val tasks = linkedMapOf<String, BriefingGenerationTaskEntity>()

        override suspend fun upsertIssue(issue: BriefingIssueEntity) { issues[issue.sessionId] = issue }
        override suspend fun getIssueBySessionId(sessionId: String): BriefingIssueEntity? = issues[sessionId]
        override fun observeIssueBySessionId(sessionId: String): Flow<BriefingIssueEntity?> = flowOf(issues[sessionId])
        override fun observeAllIssues(): Flow<List<BriefingIssueEntity>> = flowOf(issues.values.sortedByDescending { it.restEndAtMillis })
        override suspend fun getAllIssuesSync(): List<BriefingIssueEntity> = issues.values.sortedByDescending { it.restEndAtMillis }
        override fun observeLatestIssue(): Flow<BriefingIssueEntity?> = flowOf(issues.values.maxByOrNull { it.restEndAtMillis })
        override suspend fun getLatestIssueSync(): BriefingIssueEntity? = issues.values.maxByOrNull { it.restEndAtMillis }
        override suspend fun getLatestIssueForDate(dateIso: String): BriefingIssueEntity? =
            issues.values.filter { it.publicationDateIso == dateIso }.maxByOrNull { it.restEndAtMillis }
        override suspend fun getLatestUnpresentedIssue(): BriefingIssueEntity? =
            issues.values.filter { it.autoPresentedAtMillis == null }.maxByOrNull { it.restEndAtMillis }
        override suspend fun getMaxIssueNumber(): Int? = issues.values.maxOfOrNull { it.issueNumber }
        override suspend fun updateIssueBookmarked(sessionId: String, bookmarked: Boolean, updatedAtMillis: Long) {
            issues[sessionId]?.let { issues[sessionId] = it.copy(isBookmarked = bookmarked, updatedAtMillis = updatedAtMillis) }
        }
        override suspend fun updateIssueRead(sessionId: String, isRead: Boolean, updatedAtMillis: Long) {
            issues[sessionId]?.let { issues[sessionId] = it.copy(isRead = isRead, updatedAtMillis = updatedAtMillis) }
        }
        override suspend fun markAutoPresented(sessionId: String, presentedAtMillis: Long) {
            issues[sessionId]?.let { if (it.autoPresentedAtMillis == null) issues[sessionId] = it.copy(autoPresentedAtMillis = presentedAtMillis) }
        }
        override suspend fun updateScrollAnchor(sessionId: String, anchorIndex: Int) {
            issues[sessionId]?.let { issues[sessionId] = it.copy(scrollAnchorIndex = anchorIndex) }
        }
        override suspend fun deleteIssueBySessionId(sessionId: String) { issues.remove(sessionId) }
        override suspend fun deleteIssuesOlderThan(cutoffMillis: Long) {
            issues.entries.removeIf { it.value.restEndAtMillis < cutoffMillis }
        }
        override suspend fun deleteAllIssues() { issues.clear() }
        override suspend fun upsertBookmark(bookmark: BriefingBookmarkEntity) { bookmarks[bookmark.id] = bookmark }
        override fun observeBookmarksForSession(sessionId: String): Flow<List<BriefingBookmarkEntity>> =
            flowOf(bookmarks.values.filter { it.sessionId == sessionId })
        override fun observeAllBookmarkedArticles(): Flow<List<BriefingBookmarkEntity>> =
            flowOf(bookmarks.values.filter { it.isBookmarked })
        override suspend fun getBookmarkById(id: String): BriefingBookmarkEntity? = bookmarks[id]
        override suspend fun deleteBookmarksForSession(sessionId: String) {
            bookmarks.entries.removeIf { it.value.sessionId == sessionId }
        }
        override suspend fun deleteBookmarksOlderThan(cutoffMillis: Long) {
            bookmarks.entries.removeIf { it.value.updatedAtMillis < cutoffMillis && !it.value.isBookmarked }
        }
        override suspend fun deleteAllBookmarks() { bookmarks.clear() }
        override suspend fun upsertTask(task: BriefingGenerationTaskEntity) { tasks[task.sessionId] = task }
        override suspend fun getTaskBySessionId(sessionId: String): BriefingGenerationTaskEntity? = tasks[sessionId]
        override suspend fun getRecoverableTasks(): List<BriefingGenerationTaskEntity> = emptyList()
        override suspend fun deleteTaskBySessionId(sessionId: String) { tasks.remove(sessionId) }
        override suspend fun deleteTasksOlderThan(cutoffMillis: Long) {
            tasks.entries.removeIf { it.value.updatedAtMillis < cutoffMillis }
        }
        override suspend fun deleteAllTasks() { tasks.clear() }
    }

    @Test
    fun `p0 fixture factual consistency - duration math and evidence counts match`() {
        val preview = BriefingPreviewFixtures.fullNightIssue()
        val expectedDuration = preview.restEndAtMillis - preview.restStartAtMillis
        assertEquals(7 * 3600_000L + 27 * 60_000L, expectedDuration)
        assertEquals(expectedDuration, preview.content.guardNote.restDurationMillis)
        assertTrue(preview.content.guardNote.summarySentence.contains("7小时27分"))

        val lead = preview.content.leadArticles.first()
        assertEquals(3, lead.evidenceIds.size)
        assertEquals(3, lead.effectiveRelatedCount())
        assertEquals(3, lead.effectiveViewableCount())
        // Supplemental step at 23:15 must NOT be struck out
        val steps = preview.content.timelines.first().steps
        assertEquals(EventChangeKind.SUPPLEMENT, steps[1].changeKind)
        assertFalse(steps[1].isSuperseded)
    }

    @Test
    fun `scenario 2 and 3 - deadline adjustments supersede old deadline but NEVER strike supplemental rules`() {
        val ctx = BriefingSessionContext(
            sessionId = "s-supplements",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:15:00+08:00"),
            endAtMillis = ms("2026-12-16T07:42:00+08:00"),
            messages = listOf(
                BriefingSourceMessage("m1", "s-supplements", "c-class", "软件工程一班群", "GROUP", "WECHAT", "张老师", "要求上午09:00前提交实验报告。", "FULL", ms("2026-12-15T22:30:00+08:00")),
                BriefingSourceMessage("m2", "s-supplements", "c-class", "软件工程一班群", "GROUP", "WECHAT", "助教", "补充：需按学号命名PDF并附带真机运行日志。", "FULL", ms("2026-12-15T23:15:00+08:00")),
                BriefingSourceMessage("m3", "s-supplements", "c-class", "软件工程一班群", "GROUP", "WECHAT", "张老师", "实验报告截止时间调整至15:00，模板不变。", "FULL", ms("2026-12-16T06:30:00+08:00")),
                BriefingSourceMessage("m4", "s-supplements", "c-qq", "竞赛答疑群", "GROUP", "QQ", "管理员", "补充提交截图证明材料要求，截止时间不改。", "FULL", ms("2026-12-16T01:10:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    eventId = "ev-report",
                    sessionId = "s-supplements",
                    conversationId = "c-class",
                    conversationLabel = "软件工程一班群",
                    conversationType = "GROUP",
                    title = "提交实验报告",
                    status = "UPDATED",
                    risk = "HIGH",
                    urgency = "TIME_BOUND",
                    completionDeadlineAtIso = "2026-12-16T15:00:00+08:00",
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = 40,
                    revision = 3,
                    requiresUser = "YES",
                    reason = "老师将提交截止延后至15:00，助教补充PDF与日志要求",
                    updatedAtMillis = ms("2026-12-16T06:30:00+08:00"),
                    matchedWatchIntent = false,
                    watchIntentEvidence = null,
                    evidenceMessageIds = listOf("m1", "m2", "m3")
                ),
                BriefingSourceEvent(
                    eventId = "ev-qq",
                    sessionId = "s-supplements",
                    conversationId = "c-qq",
                    conversationLabel = "竞赛答疑群",
                    conversationType = "GROUP",
                    title = "竞赛材料提交",
                    status = "UPDATED",
                    risk = "MEDIUM",
                    urgency = "TIME_BOUND",
                    completionDeadlineAtIso = "2026-12-16T20:00:00+08:00",
                    interventionDeadlineAtIso = null,
                    estimatedMaxMinutes = 15,
                    revision = 2,
                    requiresUser = "YES",
                    reason = "管理员补充截图材料要求",
                    updatedAtMillis = ms("2026-12-16T01:10:00+08:00"),
                    matchedWatchIntent = false,
                    watchIntentEvidence = null,
                    evidenceMessageIds = listOf("m4")
                )
            )
        )

        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 26, zoneId = shanghai)
        val reportTimeline = content.timelines.first { it.eventId == "ev-report" }
        assertEquals(3, reportTimeline.steps.size)
        // Step 0 (09:00) superseded by 15:00 replacement
        assertTrue(reportTimeline.steps[0].isSuperseded)
        // Step 1 (23:15 supplement: PDF naming + run log) MUST remain valid and NOT superseded
        assertEquals(EventChangeKind.SUPPLEMENT, reportTimeline.steps[1].changeKind)
        assertFalse(reportTimeline.steps[1].isSuperseded)
        // Step 2 (06:30 latest 15:00) is latest effective
        assertEquals(EventChangeKind.EXPLICIT_REPLACEMENT, reportTimeline.steps[2].changeKind)
        assertTrue(reportTimeline.steps[2].isLatestEffective)
        assertFalse(reportTimeline.steps[2].isSuperseded)
        // Collapsed summary notes other valid requirements preserved
        assertTrue(reportTimeline.collapsedSummary.contains("其他已确认要求保持不变"))

        // Lead article separates pre-rest background messages from in-rest count
        val reportArticle = content.leadArticles.first { "ev-report" in it.eventIds }
        assertEquals(2, reportArticle.preRestMessageCount)
        assertTrue(reportArticle.paragraphs.any { it.contains("学号命名") || it.contains("运行日志") })
        assertNull(reportArticle.userRelation) // No mechanical "与你的关系" stacking
        // Guard note counts only in-rest captured messages (m3, m4 = 2) and mentions 2 pre-rest background
        assertEquals(2, content.guardNote.capturedMessageCount)
        assertTrue(content.guardNote.summarySentence.contains("2 条休息前背景消息"))
    }

    @Test
    fun `scenario 1 and 5 - 42 messages forming 3 independent events plus compressed filler chatter`() {
        val baseMillis = ms("2026-12-16T00:20:00+08:00")
        val msgs = mutableListOf<BriefingSourceMessage>()
        // 30 noisy filler chat messages in dorm group mixed with 1 real signal
        val fillers = listOf("哈哈", "哈哈哈", "收到", "好的", "ok", "666", "+1", "赞", "嗯嗯", "哦哦")
        for (i in 0 until 30) {
            val content = if (i == 18) "周六晚6点校门口火锅店已订包厢" else fillers[i % fillers.size]
            msgs += BriefingSourceMessage(
                "m-noise-$i", "s-42", "c-dorm", "302宿舍群", "GROUP", "WECHAT",
                "室友${i % 4 + 1}", content, "FULL", baseMillis + i * 60_000L
            )
        }
        // Event 1: 4 messages
        for (i in 0 until 4) {
            msgs += BriefingSourceMessage(
                "m-ev1-$i", "s-42", "c-work", "项目研发群", "GROUP", "WECHAT",
                "PM", "发布检查第${i + 1}项：上午10点过评审会。", "FULL", baseMillis + (40 + i) * 60_000L
            )
        }
        // Event 2: 4 messages
        for (i in 0 until 4) {
            msgs += BriefingSourceMessage(
                "m-ev2-$i", "s-42", "c-lab", "课题组群", "GROUP", "QQ",
                "王老师", "实验平台服务器08:30恢复运行。", "FULL", baseMillis + (60 + i) * 60_000L
            )
        }
        // Event 3: 4 private messages (Scenario 4: private dinner invite)
        for (i in 0 until 4) {
            msgs += BriefingSourceMessage(
                "m-ev3-$i", "s-42", "c-lin", "林同学", "PRIVATE", "WECHAT",
                "林同学", if (i == 3) "周末方便一起吃晚饭吗？" else "在吗", "FULL", baseMillis + (80 + i) * 60_000L
            )
        }
        assertEquals(42, msgs.size)

        val ctx = BriefingSessionContext(
            sessionId = "s-42",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:10:00+08:00"),
            endAtMillis = ms("2026-12-16T07:30:00+08:00"),
            messages = msgs,
            events = listOf(
                BriefingSourceEvent(
                    "ev-pm", "s-42", "c-work", "项目研发群", "GROUP",
                    "上午10点项目评审会", "OPEN", "HIGH", "TIME_BOUND",
                    "2026-12-16T10:00:00+08:00", null, 30, 1, "YES",
                    "需按时参会汇报", baseMillis + 44 * 60_000L, false, null,
                    (0 until 4).map { "m-ev1-$it" }
                ),
                BriefingSourceEvent(
                    "ev-lab", "s-42", "c-lab", "课题组群", "GROUP",
                    "实验平台早间恢复运行", "OPEN", "MEDIUM", "CAN_WAIT",
                    null, null, null, 1, "NO",
                    "服务器08:30恢复", baseMillis + 64 * 60_000L, false, null,
                    (0 until 4).map { "m-ev2-$it" }
                ),
                BriefingSourceEvent(
                    "ev-dinner", "s-42", "c-lin", "林同学", "PRIVATE",
                    "林同学询问周末聚餐", "OPEN", "LOW", "CAN_WAIT",
                    null, null, 5, 1, "YES",
                    "私聊询问是否参加周末晚饭", baseMillis + 84 * 60_000L, false, null,
                    (0 until 4).map { "m-ev3-$it" }
                )
            )
        )

        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 30, zoneId = shanghai)
        assertEquals(42, content.guardNote.capturedMessageCount)
        assertEquals(3, content.guardNote.organizedEventCount)
        assertNotNull(content.overviewMetrics)
        assertEquals(42, content.overviewMetrics!!.capturedMessageCount)

        // All 3 independent events remain distinct articles
        val allArticles = content.leadArticles + content.sections.flatMap { it.articles }
        assertEquals(3, allArticles.size)
        // Dorm chatter compressed into short news mentioning actual火锅 reservation rather than raw 666/哈哈
        val dormDispatch = content.shortNews.firstOrNull { it.conversationId == "c-dorm" }
        assertNotNull(dormDispatch)
        assertEquals(30, dormDispatch!!.messageCount)
        assertTrue(dormDispatch.summary.contains("火锅"))
        assertFalse(dormDispatch.summary.contains("哈哈哈"))
    }

    @Test
    fun `scenario 6 and 7 - cancelled event stays cancelled, cancelled then restored stays active`() {
        val ctx = BriefingSessionContext(
            sessionId = "s-cancel-restore",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:00:00+08:00"),
            endAtMillis = ms("2026-12-16T07:30:00+08:00"),
            messages = listOf(
                BriefingSourceMessage("m1", "s-cancel-restore", "c1", "A群", "GROUP", "WECHAT", "班长", "原定明天08:30检查卫生", "FULL", ms("2026-12-16T00:10:00+08:00")),
                BriefingSourceMessage("m2", "s-cancel-restore", "c1", "A群", "GROUP", "WECHAT", "班长", "刚刚通知卫生检查已取消，不用再准备", "FULL", ms("2026-12-16T01:00:00+08:00")),
                BriefingSourceMessage("m3", "s-cancel-restore", "c2", "B群", "GROUP", "QQ", "教练", "原定周六09:00训练，记得带球衣", "FULL", ms("2026-12-16T00:20:00+08:00")),
                BriefingSourceMessage("m4", "s-cancel-restore", "c2", "B群", "GROUP", "QQ", "教练", "场地积水训练取消", "FULL", ms("2026-12-16T01:20:00+08:00")),
                BriefingSourceMessage("m5", "s-cancel-restore", "c2", "B群", "GROUP", "QQ", "教练", "已换室内馆，训练照常恢复进行，仍按09:00到场", "FULL", ms("2026-12-16T06:20:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    "ev-cancelled", "s-cancel-restore", "c1", "A群", "GROUP", "卫生检查", "CANCELLED",
                    "LOW", "CAN_WAIT", "2026-12-16T08:30:00+08:00", null, 15, 2, "NO",
                    "通知取消卫生检查", ms("2026-12-16T01:00:00+08:00"), false, null, listOf("m1", "m2")
                ),
                BriefingSourceEvent(
                    "ev-restored", "s-cancel-restore", "c2", "B群", "GROUP", "周六球队训练", "UPDATED",
                    "MEDIUM", "TIME_BOUND", "2026-12-16T09:00:00+08:00", null, 60, 3, "YES",
                    "场地变更后训练恢复照常进行", ms("2026-12-16T06:20:00+08:00"), false, null, listOf("m3", "m4", "m5")
                )
            )
        )

        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 31, zoneId = shanghai)
        // Cancelled stays out of active todos; restored stays IN todos
        assertEquals(listOf("ev-restored"), content.todos.map { it.eventId })

        val cancelTl = content.timelines.first { it.eventId == "ev-cancelled" }
        assertTrue(cancelTl.isCancelled)
        assertTrue(cancelTl.steps[0].isSuperseded)
        assertFalse(cancelTl.steps[1].isSuperseded)

        val restoreTl = content.timelines.first { it.eventId == "ev-restored" }
        assertFalse(restoreTl.isCancelled)
        assertTrue(restoreTl.isExpandedByDefault)
        // Original jersey rule NOT cancelled; intermediate cancel step superseded by restore
        assertFalse(restoreTl.steps[0].isSuperseded)
        assertTrue(restoreTl.steps[1].isSuperseded)
        assertEquals(EventChangeKind.RESTORED, restoreTl.steps[2].changeKind)
        assertFalse(restoreTl.steps[2].isSuperseded)
    }

    @Test
    fun `scenario 8, 9 and 14 - conflict detection, hidden notification, purged evidence, past deadline phrasing`() {
        val ctx = BriefingSessionContext(
            sessionId = "s-edge",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:00:00+08:00"),
            endAtMillis = ms("2026-12-16T09:00:00+08:00"),
            messages = listOf(
                BriefingSourceMessage("mc1", "s-edge", "c1", "教务群", "GROUP", "WECHAT", "助教A", "今日14:00在A302开会", "FULL", ms("2026-12-16T01:00:00+08:00")),
                BriefingSourceMessage("mc2", "s-edge", "c1", "教务群", "GROUP", "WECHAT", "助教B", "今日16:00在B201开会，大家到底以哪个为准", "FULL", ms("2026-12-16T01:04:00+08:00")),
                BriefingSourceMessage("mh1", "s-edge", "c2", "快递柜", "PRIVATE", "QQ", "快递员", "", "MISSING", ms("2026-12-16T03:00:00+08:00")),
                BriefingSourceMessage("me1", "s-edge", "c3", "安全群", "GROUP", "WECHAT", "主管", "请在06:00前完成值班确认", "FULL", ms("2026-12-16T02:00:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    "ev-conflict", "s-edge", "c1", "教务群", "GROUP", "下午会议时间地点", "UPDATED",
                    "MEDIUM", "TIME_BOUND", null, null, 20, 2, "YES",
                    "两位助教发送了不同时间和教室，待确认", ms("2026-12-16T01:04:00+08:00"), false, null, listOf("mc1", "mc2")
                ),
                BriefingSourceEvent(
                    "ev-hidden", "s-edge", "c2", "快递柜", "PRIVATE", "隐藏内容消息", "OPEN",
                    "LOW", "CAN_WAIT", null, null, null, 1, "UNKNOWN",
                    "通知内容不可见", ms("2026-12-16T03:00:00+08:00"), false, null, listOf("mh1", "purged-m2", "purged-m3")
                ),
                BriefingSourceEvent(
                    "ev-expired", "s-edge", "c3", "安全群", "GROUP", "早间值班确认", "OPEN",
                    "HIGH", "TIME_BOUND", "2026-12-16T06:00:00+08:00", null, 5, 1, "YES",
                    "需确认早班到岗", ms("2026-12-16T02:00:00+08:00"), false, null, listOf("me1")
                )
            ),
            totalEventLinkedEvidenceCount = mapOf("ev-hidden" to 3)
        )

        val content = LocalBriefingGenerator.generate(
            ctx = ctx,
            issueNumber = 32,
            zoneId = shanghai,
            referenceNowMillis = ms("2026-12-16T09:00:00+08:00")
        )
        // Conflict: expanded by default, never struck through, uncertainty logged
        val conflictTl = content.timelines.first { it.eventId == "ev-conflict" }
        assertTrue(conflictTl.hasConflict)
        assertTrue(conflictTl.isExpandedByDefault)
        assertTrue(conflictTl.steps.none { it.isSuperseded })

        // Hidden & purged evidence: transparent counts + honest uncertainty
        val allArticles = content.leadArticles + content.sections.flatMap { it.articles }
        val hiddenArt = allArticles.first { "ev-hidden" in it.eventIds }
        assertEquals(3, hiddenArt.totalRelatedMessageCount)
        assertEquals(0, hiddenArt.viewableEvidenceCount)
        assertEquals(2, hiddenArt.purgedEvidenceCount)
        assertTrue(hiddenArt.uncertainties.any { it.contains("折叠或隐藏") })
        assertTrue(hiddenArt.uncertainties.any { it.contains("已不可见") })

        // Past deadline at rest end (06:00 < 09:00): never accuses user of not finishing
        val expiredArt = allArticles.first { "ev-expired" in it.eventIds }
        assertTrue(expiredArt.deadlinePassedUnconfirmed)
        assertTrue(expiredArt.nextAction?.contains("已过") == true)
        assertTrue(expiredArt.nextAction?.contains("待确认") == true)
        assertFalse(expiredArt.nextAction?.contains("你未完成") == true)
        val expiredTodo = content.todos.first { it.eventId == "ev-expired" }
        assertTrue(expiredTodo.deadlinePassedUnconfirmed)
        assertEquals("截止已过", expiredTodo.urgencyTag)
    }

    @Test
    fun `scenario 10, 11, 12, 13 - quiet edition, gap honest notice, midnight night sleep, and 20min nap`() {
        val gapZero = BriefingSessionContext(
            sessionId = "s-gap",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-15T22:45:00+08:00"),
            endAtMillis = ms("2026-12-16T07:12:00+08:00"),
            coverageGaps = listOf(BriefingSourceGap("g1", ms("2026-12-16T03:00:00+08:00"), ms("2026-12-16T03:10:00+08:00"), "服务被系统杀后台 (session=s-gap)", "HIGH"))
        )
        val gapContent = LocalBriefingGenerator.generate(gapZero, issueNumber = 33, zoneId = shanghai)
        assertFalse(gapContent.isQuietEdition)
        assertFalse(gapContent.headline.contains("一切平静"))
        assertEquals(8 * 3600_000L + 27 * 60_000L, gapContent.guardNote.restDurationMillis)
        assertTrue(gapContent.guardNote.summarySentence.contains("8小时27分"))
        assertFalse(gapContent.guardNote.coverageGapSummaries.first().contains("session=s-gap"))

        val napStart = ms("2026-12-16T12:35:00+08:00")
        val napEnd = ms("2026-12-16T12:55:00+08:00")
        assertEquals("午间小憩版", BriefingEditionResolver.resolveEditionLabel(RestMode.NAP, napEnd, shanghai))
        assertEquals("中午好", BriefingEditionResolver.resolveGreeting(napEnd, shanghai))
        val napZero = BriefingSessionContext("s-nap", RestMode.NAP, GuardMode.SHADOW, napStart, endAtMillis = napEnd)
        val napContent = LocalBriefingGenerator.generate(napZero, issueNumber = 34, zoneId = shanghai)
        assertTrue(napContent.isQuietEdition)
        assertEquals("本期一切平静", napContent.headline)
        assertFalse(napContent.introduction.contains("早上好"))
        assertTrue(napContent.guardNote.summarySentence.contains("20分钟"))
    }

    @Test
    fun `scenario 15 and 16 - P2 follow-up matches same conversation with new progress, rejects cross-group same nickname`() {
        val followUpReport = BriefingFollowUpLink(
            followUpId = "fu-1",
            sourceEventId = "ev-old-report",
            sourceSessionId = "session-026",
            priorIssueNumber = 26,
            title = "实验报告提交安排",
            conversationId = "wechat:class-1",
            conversationLabel = "软件工程一班群",
            lastEvaluatedAtMillis = ms("2026-12-16T07:42:00+08:00")
        )
        val ctx = BriefingSessionContext(
            sessionId = "session-027",
            restMode = RestMode.NAP,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T13:00:00+08:00"),
            endAtMillis = ms("2026-12-16T14:00:00+08:00"),
            activeFollowUps = listOf(followUpReport),
            messages = listOf(
                // Genuine update inside same conversationId with same topic & sender
                BriefingSourceMessage("m-fu-1", "session-027", "wechat:class-1", "软件工程一班群", "GROUP", "WECHAT", "张敏", "实验报告提交时间再次调整至20:00", "FULL", ms("2026-12-16T13:20:00+08:00")),
                // Cross-app/cross-group message from identical sender nickname "张敏" in DIFFERENT conversationId -> MUST NOT match fu-1!
                BriefingSourceMessage("m-cross", "session-027", "qq:hobby-club", "摄影社团群", "GROUP", "QQ", "张敏", "周末外拍活动讨论", "FULL", ms("2026-12-16T13:25:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    "ev-new-report", "session-027", "wechat:class-1", "软件工程一班群", "GROUP",
                    "实验报告提交期限再次调整", "UPDATED", "HIGH", "TIME_BOUND",
                    "2026-12-16T20:00:00+08:00", null, 30, 1, "YES",
                    "提交时间再次调整至20:00", ms("2026-12-16T13:20:00+08:00"), false, null, listOf("m-fu-1")
                ),
                BriefingSourceEvent(
                    "ev-hobby", "session-027", "qq:hobby-club", "摄影社团群", "GROUP",
                    "周末外拍讨论", "OPEN", "MEDIUM", "CAN_WAIT",
                    null, null, null, 1, "NO",
                    "同昵称张敏在QQ社团群发起讨论", ms("2026-12-16T13:25:00+08:00"), false, null, listOf("m-cross")
                )
            )
        )

        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 27, zoneId = shanghai)
        val allArticles = content.leadArticles + content.sections.flatMap { it.articles }
        val followUpArt = allArticles.first { "ev-new-report" in it.eventIds }
        assertTrue(followUpArt.isFollowUpArticle)
        assertEquals("fu-1", followUpArt.followUpId)
        assertEquals(26, followUpArt.priorIssueNumber)
        assertEquals("session-026", followUpArt.priorSessionId)
        assertTrue(followUpArt.paragraphs.first().contains("第026期"))

        val crossGroupArt = allArticles.first { "ev-hobby" in it.eventIds }
        assertFalse(crossGroupArt.isFollowUpArticle)
        assertNull(crossGroupArt.followUpId)

        // No new update after lastEvaluatedAtMillis -> zero duplicate follow-up tag
        val staleFollowUp = followUpReport.copy(lastEvaluatedAtMillis = ms("2026-12-16T15:00:00+08:00"))
        val staleContent = LocalBriefingGenerator.generate(ctx.copy(activeFollowUps = listOf(staleFollowUp)), issueNumber = 28, zoneId = shanghai)
        val staleArt = (staleContent.leadArticles + staleContent.sections.flatMap { it.articles }).first { "ev-new-report" in it.eventIds }
        assertFalse(staleArt.isFollowUpArticle)
    }

    @Test
    fun `scenario 17 - validator rejects internal leakage or forged IDs and falls back cleanly on AI errors`() = runTest {
        val ctx = BriefingSessionContext(
            sessionId = "s-ai",
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:00:00+08:00"),
            endAtMillis = ms("2026-12-16T07:30:00+08:00"),
            messages = listOf(
                BriefingSourceMessage("m1", "s-ai", "c1", "项目群", "GROUP", "WECHAT", "王总", "今天10点上线评审", "FULL", ms("2026-12-16T01:00:00+08:00"))
            ),
            events = listOf(
                BriefingSourceEvent(
                    "ev1", "s-ai", "c1", "项目群", "GROUP", "早间上线评审", "OPEN", "HIGH",
                    "TIME_BOUND", "2026-12-16T10:00:00+08:00", null, 30, 1, "YES",
                    "请参加10点上线评审", ms("2026-12-16T01:00:00+08:00"), false, null, listOf("m1")
                )
            )
        )

        // Mock AI provider outputting forbidden internal enum triggers fallback
        val leakingProvider = object : BriefingEditorialProvider {
            override suspend fun composeEditorial(ctx: BriefingSessionContext, localBaseline: BriefingContent): BriefingAiResult =
                BriefingAiResult.Success(
                    draft = BriefingAiDraft(
                        schemaVersion = 1,
                        sessionId = "s-ai",
                        headline = "上线评审通知",
                        introduction = "请查看以下评审安排。",
                        leadArticles = listOf(
                            BriefingAiArticleDraft(
                                title = "早间上线评审",
                                category = "工作要闻",
                                paragraphs = listOf("事件命中 SCHEDULE_WAKE 需立即处理。"),
                                eventIds = listOf("ev1"),
                                evidenceIds = listOf("m1")
                            )
                        ),
                        closingNote = "祝好"
                    ),
                    modelUsed = "mock-leak"
                )
        }
        val fallbackOutcome = BriefingEditorialEngine(leakingProvider).compose(ctx, issueNumber = 1, allowAiEditorial = true, zoneId = shanghai)
        assertEquals(BriefingGenerationSource.LOCAL_FALLBACK, fallbackOutcome.source)
        assertEquals(BriefingGenerationState.LOCAL_FALLBACK, fallbackOutcome.state)
        assertEquals(1, fallbackOutcome.content.todos.size)

        // Mock valid AI provider succeeds and validator binds overviewMetrics cleanly
        val cleanProvider = object : BriefingEditorialProvider {
            override suspend fun composeEditorial(ctx: BriefingSessionContext, localBaseline: BriefingContent): BriefingAiResult =
                BriefingAiResult.Success(
                    draft = BriefingAiDraft(
                        schemaVersion = 1,
                        sessionId = "s-ai",
                        headline = "上午十点项目上线评审",
                        introduction = "早上好。夜间收到项目群一条上线评审确认。",
                        leadArticles = listOf(
                            BriefingAiArticleDraft(
                                title = "上午十点项目上线评审",
                                category = "工作要闻",
                                leadText = "项目群确定今早 10:00 进行上线评审。",
                                nextAction = "请于 12月16日 10:00 前做好准备。",
                                paragraphs = listOf("王总于 01:00 在项目群通知今早 10:00 进行上线评审，需提前准备相关资料。"),
                                eventIds = listOf("ev1"),
                                evidenceIds = listOf("m1")
                            )
                        ),
                        closingNote = "祝工作顺利。"
                    ),
                    modelUsed = "mock-clean"
                )
        }
        val aiOutcome = BriefingEditorialEngine(cleanProvider).compose(ctx, issueNumber = 1, allowAiEditorial = true, zoneId = shanghai)
        assertEquals(BriefingGenerationSource.AI, aiOutcome.source)
        assertEquals(1, aiOutcome.content.overviewMetrics?.articleCount)
        assertNotNull(aiOutcome.content.urgentAlert)
    }

    @Test
    fun `scenario 18 - multiple rests same day resolve latest by restEndAtMillis and hideQuietIssues filter works`() = runTest {
        val dao = FakeBriefingDao()
        val repo = BriefingRepository(database = null, briefingDao = dao, eventDao = null, cipher = TestPlainCipher())

        val night = BriefingPreviewFixtures.fullNightIssue().copy(
            sessionId = "s-1",
            issueNumber = 10,
            restEndAtMillis = ms("2026-12-16T07:42:00+08:00"),
            updatedAtMillis = ms("2026-12-16T19:59:00+08:00") // Edited MUCH later than afternoon nap!
        )
        val quietNap = BriefingPreviewFixtures.quietIssue().copy(
            sessionId = "s-2",
            issueNumber = 11,
            restMode = RestMode.NAP,
            editionLabel = "午间小憩版",
            restEndAtMillis = ms("2026-12-16T13:30:00+08:00"),
            updatedAtMillis = ms("2026-12-16T13:31:00+08:00")
        )
        val eveningNap = BriefingPreviewFixtures.napIssue().copy(
            sessionId = "s-3",
            issueNumber = 12,
            restMode = RestMode.NAP,
            editionLabel = "傍晚休息版",
            restEndAtMillis = ms("2026-12-16T18:40:00+08:00"),
            updatedAtMillis = ms("2026-12-16T18:41:00+08:00")
        )

        repo.saveIssue(night)
        repo.saveIssue(quietNap)
        repo.saveIssue(eveningNap)

        // Default issue MUST pick s-3 by restEndAtMillis (18:40), NOT s-1 even though s-1 was updated later at 19:59
        val defaultIssue = repo.getDefaultIssue("2026-12-16")
        assertNotNull(defaultIssue)
        assertEquals("s-3", defaultIssue!!.sessionId)

        val all = repo.getAllIssues()
        val visibleNonQuiet = repo.filterIssues(all, query = "", hideQuietIssues = true)
        assertEquals(2, visibleNonQuiet.size)
        assertFalse(visibleNonQuiet.any { it.sessionId == "s-2" })
    }
}
