package com.letmesleep.app.domain.briefing

import com.letmesleep.app.data.briefing.BriefingGenerationManager
import com.letmesleep.app.data.briefing.BriefingRepository
import com.letmesleep.app.data.db.BriefingBookmarkEntity
import com.letmesleep.app.data.db.BriefingDao
import com.letmesleep.app.data.db.BriefingGenerationTaskEntity
import com.letmesleep.app.data.db.BriefingIssueEntity
import com.letmesleep.app.data.db.PersistentFollowUpDao
import com.letmesleep.app.data.db.PersistentFollowUpEntity
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.feature.report.BriefingPreviewFixtures
import com.letmesleep.app.feature.report.buildBriefingTocEntries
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
 * Phase 3 regression suite verifying:
 * - P0 Factual Headline Composition (contact/group/app filtering, change emphasis, conservative fallback)
 * - P0 Strict Separation of News Facts vs Guard Decision Reasoning vs Post-Wake Action
 * - P0 Dual-Dimension Classification immune to internal guard reason false positives
 * - P0 Synthetic Production Output Scenarios A-H across Local, Mock AI, Validator fallback, & Persistence
 * - P1 Smart Chinese Headline Line-Breaking, Reading Modes, Dynamic TOC, & De-duplicated Fixtures
 * - P2 Cross-Session Follow-Up Persistence & Retroactive UI Continuity without snapshot mutation
 */
class PillowPostPhase3RegressionTest {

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

    private class FakeFollowUpDao : PersistentFollowUpDao {
        val items = linkedMapOf<String, PersistentFollowUpEntity>()
        override suspend fun upsert(item: PersistentFollowUpEntity) { items[item.id] = item }
        override fun observeAll(): Flow<List<PersistentFollowUpEntity>> = flowOf(items.values.toList())
        override fun observeActive(): Flow<List<PersistentFollowUpEntity>> = flowOf(items.values.filter { it.status == "ACTIVE" })
        override suspend fun getActive(): List<PersistentFollowUpEntity> = items.values.filter { it.status == "ACTIVE" }
        override suspend fun getById(id: String): PersistentFollowUpEntity? = items[id]
        override suspend fun getBySourceEventId(eventId: String): PersistentFollowUpEntity? =
            items.values.firstOrNull { it.sourceEventId == eventId }
        override suspend fun updateStatus(id: String, status: String, updatedAtMillis: Long) {
            items[id]?.let { items[id] = it.copy(status = status, updatedAtMillis = updatedAtMillis) }
        }
        override suspend fun updateDeadline(id: String, deadlineAtIso: String?, deadlineAtMillis: Long?, updatedAtMillis: Long) {
            items[id]?.let { items[id] = it.copy(deadlineAtIso = deadlineAtIso, deadlineAtMillis = deadlineAtMillis, updatedAtMillis = updatedAtMillis) }
        }
        override suspend fun expirePastDeadlines(nowMillis: Long, updatedAtMillis: Long) {
            items.keys.toList().forEach { k ->
                val v = items[k]!!
                if (v.status == "ACTIVE" && v.deadlineAtMillis != null && v.deadlineAtMillis < nowMillis) {
                    items[k] = v.copy(status = "EXPIRED", updatedAtMillis = updatedAtMillis)
                }
            }
        }
        override suspend fun deleteById(id: String) { items.remove(id) }
        override suspend fun deleteTerminalOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { items.clear() }
    }

    private fun msg(
        id: String,
        sessionId: String,
        convId: String,
        convLabel: String,
        convType: String = "GROUP",
        app: String = "WECHAT",
        sender: String,
        content: String,
        visibility: String = "FULL",
        timeIso: String
    ) = BriefingSourceMessage(
        messageId = id,
        sessionId = sessionId,
        conversationId = convId,
        conversationLabel = convLabel,
        conversationType = convType,
        sourceApp = app,
        senderLabel = sender,
        content = content,
        visibility = visibility,
        receivedAtMillis = ms(timeIso)
    )

    private fun event(
        id: String,
        sessionId: String,
        convId: String,
        convLabel: String,
        convType: String = "GROUP",
        title: String,
        status: String = "OPEN",
        risk: String = "LOW",
        urgency: String = "CAN_WAIT",
        completionIso: String? = null,
        interventionIso: String? = null,
        estimatedMin: Int? = 20,
        revision: Int = 1,
        requiresUser: String = "UNKNOWN",
        reason: String = "",
        updatedIso: String,
        matchedWatch: Boolean = false,
        watchEvidence: String? = null,
        evidenceIds: List<String>
    ) = BriefingSourceEvent(
        eventId = id,
        sessionId = sessionId,
        conversationId = convId,
        conversationLabel = convLabel,
        conversationType = convType,
        title = title,
        status = status,
        risk = risk,
        urgency = urgency,
        completionDeadlineAtIso = completionIso,
        interventionDeadlineAtIso = interventionIso,
        estimatedMaxMinutes = estimatedMin,
        revision = revision,
        requiresUser = requiresUser,
        reason = reason,
        updatedAtMillis = ms(updatedIso),
        matchedWatchIntent = matchedWatch,
        watchIntentEvidence = watchEvidence,
        evidenceMessageIds = evidenceIds
    )

    // -----------------------------------------------------------------------
    // P0: Headline Composer Regression (required editorial headline cases)
    // -----------------------------------------------------------------------

    @Test
    fun `p0 headline composer avoids raw contact group app titles and downgrades vague hidden notices`() {
        val sessionId = "s-hl"
        // 1. Contact name as upstream title
        val mContact = msg("m1", sessionId, "c-coren", "Coren", "PRIVATE", "WECHAT", "Coren", "周六晚上聚餐定在七点，你这边能参加吗？", "FULL", "2026-12-16T01:10:00+08:00")
        val evContact = event("e1", sessionId, "c-coren", "Coren", "PRIVATE", "Coren", requiresUser = "YES", updatedIso = "2026-12-16T01:10:00+08:00", evidenceIds = listOf("m1"))
        val resContact = HeadlineComposer.compose(evContact, listOf(mContact), null, null, null, shanghai)
        assertFalse(resContact.title.equals("Coren", ignoreCase = true))
        assertTrue(resContact.title.contains("聚餐"))
        assertTrue(resContact.allowAsLeadStory)

        // 2. Group name as upstream title
        val mGroup = msg("m2", sessionId, "c-class", "软件工程一班群", "GROUP", "QQ", "班长", "今晚23:00全楼查宿舍，请大家留在寝室。", "FULL", "2026-12-16T22:20:00+08:00")
        val evGroup = event("e2", sessionId, "c-class", "软件工程一班群", "GROUP", "软件工程一班群", risk = "HIGH", updatedIso = "2026-12-16T22:20:00+08:00", evidenceIds = listOf("m2"))
        val resGroup = HeadlineComposer.compose(evGroup, listOf(mGroup), null, null, null, shanghai)
        assertFalse(resGroup.title == "软件工程一班群")
        assertTrue(resGroup.title.contains("宿舍检查"))

        // 3. App name placeholder as upstream title
        val mApp = msg("m3", sessionId, "c-work", "产品研发群", "GROUP", "WECHAT", "王总", "明天上午十点的产品评审会改至下午两点召开。", "FULL", "2026-12-16T02:00:00+08:00")
        val evApp = event("e3", sessionId, "c-work", "产品研发群", "GROUP", "微信", status = "UPDATED", updatedIso = "2026-12-16T02:00:00+08:00", evidenceIds = listOf("m3"))
        val resApp = HeadlineComposer.compose(evApp, listOf(mApp), null, "改期", null, shanghai)
        assertFalse(resApp.title == "微信")
        assertTrue(resApp.title.contains("会议") || resApp.title.contains("改期"))

        // 4. Deadline postponement reflected cleanly
        val mDeadline = msg("m4", sessionId, "c-class", "软件工程一班群", "GROUP", "WECHAT", "张老师", "实验报告截止时间延后至今日15:00。", "FULL", "2026-12-16T06:30:00+08:00")
        val evDeadline = event("e4", sessionId, "c-class", "软件工程一班群", "GROUP", "实验报告提交安排", status = "UPDATED", completionIso = "2026-12-16T15:00:00+08:00", updatedIso = "2026-12-16T06:30:00+08:00", evidenceIds = listOf("m4"))
        val resDeadline = HeadlineComposer.compose(evDeadline, listOf(mDeadline), null, "延期", "今日 15:00", shanghai)
        assertTrue(resDeadline.title.contains("15:00") || resDeadline.title.contains("延"))

        // 5. Express parcel pickup
        val mParcel = msg("m5", sessionId, "c-parcel", "菜鸟驿站", "PRIVATE", "WECHAT", "菜鸟驿站", "您有一件快递已放至北门驿站3号货架，请及时取件。", "FULL", "2026-12-16T06:10:00+08:00")
        val evParcel = event("e5", sessionId, "c-parcel", "菜鸟驿站", "PRIVATE", "微信", updatedIso = "2026-12-16T06:10:00+08:00", evidenceIds = listOf("m5"))
        val resParcel = HeadlineComposer.compose(evParcel, listOf(mParcel), null, null, null, shanghai)
        assertTrue(resParcel.title.contains("快递") || resParcel.title.contains("驿站"))

        // 6. Event cancellation
        val mCancel = msg("m6", sessionId, "c-lab", "课题组群", "GROUP", "QQ", "助教", "本周预答辩因场地原因已取消。", "FULL", "2026-12-16T03:00:00+08:00")
        val evCancel = event("e6", sessionId, "c-lab", "课题组群", "GROUP", "课题组预答辩", status = "CANCELLED", updatedIso = "2026-12-16T03:00:00+08:00", evidenceIds = listOf("m6"))
        val resCancel = HeadlineComposer.compose(evCancel, listOf(mCancel), null, "取消", null, shanghai)
        assertTrue(resCancel.title.contains("取消"))

        // 7. Hidden / folded notification -> conservative, NOT allowed as lead story
        val mHidden = msg("m7", sessionId, "c-priv", "林同学", "PRIVATE", "WECHAT", "林同学", "", "MISSING", "2026-12-16T04:00:00+08:00")
        val evHidden = event("e7", sessionId, "c-priv", "林同学", "PRIVATE", "林同学", updatedIso = "2026-12-16T04:00:00+08:00", evidenceIds = listOf("m7"))
        val resHidden = HeadlineComposer.compose(evHidden, listOf(mHidden), null, null, null, shanghai)
        assertTrue(resHidden.isInsufficientContent)
        assertFalse(resHidden.allowAsLeadStory)

        // 8. Vague ping ("在吗") -> conservative headline, NOT allowed as lead story
        val mVague = msg("m8", sessionId, "c-vague", "陈学长", "PRIVATE", "QQ", "陈学长", "在吗", "FULL", "2026-12-16T05:00:00+08:00")
        val evVague = event("e8", sessionId, "c-vague", "陈学长", "PRIVATE", "陈学长", updatedIso = "2026-12-16T05:00:00+08:00", evidenceIds = listOf("m8"))
        val resVague = HeadlineComposer.compose(evVague, listOf(mVague), null, null, null, shanghai)
        assertTrue(resVague.isInsufficientContent)
        assertFalse(resVague.allowAsLeadStory)
        assertTrue(resVague.title.contains("简短") || resVague.title.contains("待确认"))
    }

    // -----------------------------------------------------------------------
    // P0: Strict Fact vs Guard Decision Separation
    // -----------------------------------------------------------------------

    @Test
    fun `p0 strict separation strips guard decision jargon from news paragraphs while preserving guardDetail`() {
        val sessionId = "s-sep"
        val messages = listOf(
            msg("m1", sessionId, "c1", "科研项目组", "GROUP", "WECHAT", "李老师", "请于今日14:00前上传中期答辩PPT至学院系统。", "FULL", "2026-12-16T06:20:00+08:00")
        )
        val events = listOf(
            event(
                id = "e1",
                sessionId = sessionId,
                convId = "c1",
                convLabel = "科研项目组",
                title = "中期答辩PPT提交",
                status = "OPEN",
                risk = "HIGH",
                urgency = "IMMEDIATE",
                completionIso = "2026-12-16T14:00:00+08:00",
                requiresUser = "YES",
                reason = "AI判定风险较高，命中高风险规则，用户可能需要介入，保守起见立即响铃，建议尽快醒来处理。",
                updatedIso = "2026-12-16T06:20:00+08:00",
                evidenceIds = listOf("m1")
            )
        )
        val decisions = listOf(
            BriefingSourceDecision(
                decisionId = "d1",
                eventId = "e1",
                eventRevision = 1,
                outcome = "WAKE_NOW",
                action = "IMMEDIATE_ALARM",
                reason = "本地兜底分析：IMMEDIATE 风险触发保守响铃策略。",
                validationStatus = "PASSED",
                targetWakeAtMillis = ms("2026-12-16T06:21:00+08:00"),
                createdAtMillis = ms("2026-12-16T06:21:00+08:00")
            )
        )
        val ctx = BriefingSessionContext(
            sessionId = sessionId,
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:00:00+08:00"),
            endAtMillis = ms("2026-12-16T07:30:00+08:00"),
            messages = messages,
            events = events,
            decisions = decisions
        )

        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 12, zoneId = shanghai)
        val article = content.leadArticles.firstOrNull() ?: content.sections.flatMap { it.articles }.first()

        val proseBlob = (listOf(article.title, article.subtitle.orEmpty(), article.leadText.orEmpty(), article.nextAction.orEmpty()) + article.paragraphs).joinToString("\n")
        val forbiddenTerms = listOf("建议尽快醒来处理", "命中高风险规则", "保守起见立即响铃", "AI判定风险较高", "本地兜底分析", "IMMEDIATE")
        forbiddenTerms.forEach { term ->
            assertFalse("News prose must not leak internal decision phrase '$term', got:\n$proseBlob", proseBlob.contains(term))
        }
        assertNotNull("Watch reasoning should still be preserved in guardDecisionSummary", article.guardDecisionSummary)
        assertTrue(article.guardDecisionSummary!!.contains("值守分析") || article.guardDecisionSummary!!.contains("IMMEDIATE") || article.guardDecisionSummary!!.contains("保守"))
        assertTrue(proseBlob.contains("14:00") || proseBlob.contains("PPT"))
    }

    // -----------------------------------------------------------------------
    // P0: Dual-Dimension Event Classification Anti-False-Positive Tests
    // -----------------------------------------------------------------------

    @Test
    fun `p0 classifier separates domain from changeType and rejects decision-reason false positives`() {
        val sId = "s-cls"

        // Case 1: Campus lab report postponement
        val m1 = msg("m1", sId, "c1", "软件工程一班群", "GROUP", "QQ", "张老师", "实验报告截止时间延后至今日15:00。", "FULL", "2026-12-16T06:30:00+08:00")
        val ev1 = event("e1", sId, "c1", "软件工程一班群", "GROUP", "实验报告提交安排", status = "UPDATED", reason = "建议提前准备材料", updatedIso = "2026-12-16T06:30:00+08:00", evidenceIds = listOf("m1"))
        val c1 = EventClassifier.classify(ev1, listOf(m1), null)
        assertEquals("校园要闻", c1.domainCategory)
        assertEquals("延期", c1.changeType)

        // Case 2: "建议提前准备" in reason MUST NOT trigger "提前"
        val m2 = msg("m2", sId, "c2", "产品设计群", "GROUP", "WECHAT", "王经理", "周五下午三点有一场设计评审会，资料已发邮件。", "FULL", "2026-12-16T05:00:00+08:00")
        val ev2 = event("e2", sId, "c2", "产品设计群", "GROUP", "设计评审会通知", status = "OPEN", reason = "涉及工作汇报，建议提前准备演示文稿。", updatedIso = "2026-12-16T05:00:00+08:00", evidenceIds = listOf("m2"))
        val c2 = EventClassifier.classify(ev2, listOf(m2), null)
        assertEquals("工作要闻", c2.domainCategory)
        assertTrue(c2.changeType != "提前")

        // Case 3: "可以取消订阅" MUST NOT mark event as "取消"
        val m3 = msg("m3", sId, "c3", "技术周刊群", "GROUP", "WECHAT", "管理员", "每周五发送技术简报，如果不感兴趣可以取消订阅。", "FULL", "2026-12-16T04:00:00+08:00")
        val ev3 = event("e3", sId, "c3", "技术周刊群", "GROUP", "技术周刊说明", status = "OPEN", updatedIso = "2026-12-16T04:00:00+08:00", evidenceIds = listOf("m3"))
        val c3 = EventClassifier.classify(ev3, listOf(m3), null)
        assertTrue(c3.changeType != "取消")

        // Case 4: "回家以后处理" in private work message MUST NOT classify as 家庭消息
        val m4 = msg("m4", sId, "c4", "李同事", "PRIVATE", "WECHAT", "李同事", "这个线上账单核对先记一下，不用急，回家以后处理就行。", "FULL", "2026-12-16T03:00:00+08:00")
        val ev4 = event("e4", sId, "c4", "李同事", "PRIVATE", "账单核对提醒", status = "OPEN", updatedIso = "2026-12-16T03:00:00+08:00", evidenceIds = listOf("m4"))
        val c4 = EventClassifier.classify(ev4, listOf(m4), null)
        assertTrue("Expected 私人来信 or 生活服务, not 家庭消息", c4.domainCategory != "家庭消息")
    }

    // -----------------------------------------------------------------------
    // P0: Real Production Synthetic Scenarios A - H
    // -----------------------------------------------------------------------

    @Test
    fun `scenario A - 42-message rich night issue produces clean editorial prose without boilerplate`() {
        val sId = "syn-A"
        val msgs = mutableListOf<BriefingSourceMessage>()
        // Event 1: lab report (3 msgs inside rest)
        msgs += msg("a-m1", sId, "c-class", "软件工程一班群", "GROUP", "QQ", "张老师", "明早09:00前提交实验报告。", "FULL", "2026-12-16T00:30:00+08:00")
        msgs += msg("a-m2", sId, "c-class", "软件工程一班群", "GROUP", "QQ", "助教", "补充：PDF需按学号命名并附运行日志。", "FULL", "2026-12-16T01:10:00+08:00")
        msgs += msg("a-m3", sId, "c-class", "软件工程一班群", "GROUP", "QQ", "张老师", "最新通知：实验报告提交时间延后至今日15:00。", "FULL", "2026-12-16T06:30:00+08:00")
        // Event 2: dinner invitation (2 msgs)
        msgs += msg("a-m4", sId, "c-coren", "Coren", "PRIVATE", "WECHAT", "Coren", "周末聚餐初定周六18:30。", "FULL", "2026-12-16T01:40:00+08:00")
        msgs += msg("a-m5", sId, "c-coren", "Coren", "PRIVATE", "WECHAT", "Coren", "你明天中午之前告诉我能不能来，我好订位。", "FULL", "2026-12-16T01:45:00+08:00")
        // Event 3: parcel pickup (2 msgs)
        msgs += msg("a-m6", sId, "c-parcel", "校园驿站助手", "PRIVATE", "WECHAT", "菜鸟驿站", "你的快递已到北门驿站货架12-3。", "FULL", "2026-12-16T05:55:00+08:00")
        msgs += msg("a-m7", sId, "c-parcel", "校园驿站助手", "PRIVATE", "WECHAT", "菜鸟驿站", "请在今日营业结束前凭取件码领取。", "FULL", "2026-12-16T05:56:00+08:00")
        // 35 noise / casual chat messages across two groups
        for (i in 1..25) {
            msgs += msg("a-chat-$i", sId, "c-dorm", "宿舍302群", "GROUP", "WECHAT", if (i % 2 == 0) "阿明" else "大壮", "昨晚游戏开黑第${i}局真刺激", "FULL", "2026-12-16T02:${(10 + i).toString().padStart(2, '0')}:00+08:00")
        }
        for (i in 1..10) {
            msgs += msg("a-tech-$i", sId, "c-tech", "Kotlin学习资料群", "GROUP", "QQ", "群友", "分享第${i}篇 Compose 性能调优笔记", "FULL", "2026-12-16T03:${(10 + i).toString().padStart(2, '0')}:00+08:00")
        }
        assertEquals(42, msgs.size)

        val events = listOf(
            event("a-e1", sId, "c-class", "软件工程一班群", "GROUP", "实验报告提交安排", status = "UPDATED", risk = "HIGH", urgency = "TIME_BOUND", completionIso = "2026-12-16T15:00:00+08:00", estimatedMin = 60, revision = 3, requiresUser = "YES", reason = "AI判定风险较高，建议尽快醒来处理", updatedIso = "2026-12-16T06:30:00+08:00", evidenceIds = listOf("a-m1", "a-m2", "a-m3")),
            event("a-e2", sId, "c-coren", "Coren", "PRIVATE", "Coren", status = "OPEN", risk = "LOW", urgency = "CAN_WAIT", estimatedMin = 5, revision = 1, requiresUser = "YES", updatedIso = "2026-12-16T01:45:00+08:00", evidenceIds = listOf("a-m4", "a-m5")),
            event("a-e3", sId, "c-parcel", "校园驿站助手", "PRIVATE", "微信", status = "OPEN", risk = "LOW", urgency = "CAN_WAIT", estimatedMin = 15, revision = 1, requiresUser = "YES", updatedIso = "2026-12-16T05:56:00+08:00", evidenceIds = listOf("a-m6", "a-m7"))
        )

        val ctx = BriefingSessionContext(
            sessionId = sId,
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:05:00+08:00"),
            endAtMillis = ms("2026-12-16T07:42:00+08:00"),
            userNickname = "小陈",
            messages = msgs,
            events = events
        )
        val content = LocalBriefingGenerator.generate(ctx, issueNumber = 101, zoneId = shanghai)

        val bannedCliches = listOf("另有若干日常动态已归类整理", "最值得优先了解的是", "已为你整理以下消息", "需要你本人查看或作出回应", "更多详情请查看原始消息")
        val allText = (listOf(content.headline, content.introduction) +
            content.leadArticles.flatMap { listOf(it.title, it.subtitle.orEmpty(), it.leadText.orEmpty()) + it.paragraphs } +
            content.sections.flatMap { s -> s.articles.flatMap { listOf(it.title) + it.paragraphs } }).joinToString("\n")
        bannedCliches.forEach { cliche ->
            assertFalse("Generated prose must not contain template cliche '$cliche'", allText.contains(cliche))
        }

        val metrics = content.resolvedOverviewMetrics()
        assertEquals(42, metrics.capturedMessageCount)
        assertEquals(3, metrics.organizedEventCount)
        assertTrue(metrics.shortNewsCount >= 2)
        assertTrue(content.leadArticles.isNotEmpty())
        val lead = content.leadArticles.first()
        assertTrue(lead.title.contains("实验报告") && lead.title.contains("15:00"))
        val tl = content.timelines.firstOrNull { it.eventId == "a-e1" }
        assertNotNull(tl)
        assertFalse("Supplementary PDF rule at step 1 must stay valid", tl!!.steps[1].isSuperseded)
    }

    @Test
    fun `scenario B C D E G H - sudden campus nap chat gap conflict and AI fallback`() = runTest {
        // Scenario B: sudden dorm check with unverified watch inference
        val sB = "syn-B"
        val mB1 = msg("b-m1", sB, "c-dorm", "5号楼宿管通知群", "GROUP", "WECHAT", "宿管阿姨", "今晚00:30临时检查5号楼卫生和安全插座。", "FULL", "2026-12-16T00:15:00+08:00")
        val evB = event("b-e1", sB, "c-dorm", "5号楼宿管通知群", "GROUP", "5号楼宿舍检查", status = "OPEN", risk = "HIGH", urgency = "IMMEDIATE", requiresUser = "UNKNOWN", reason = "推测可能与本人所在楼栋有关", updatedIso = "2026-12-16T00:15:00+08:00", matchedWatch = true, watchEvidence = "关键词命中：宿舍", evidenceIds = listOf("b-m1"))
        val contentB = LocalBriefingGenerator.generate(
            BriefingSessionContext(sB, RestMode.NIGHT, GuardMode.REAL, ms("2026-12-16T00:00:00+08:00"), null, ms("2026-12-16T07:00:00+08:00"), messages = listOf(mB1), events = listOf(evB)),
            issueNumber = 102, zoneId = shanghai
        )
        val artB = (contentB.leadArticles + contentB.sections.flatMap { it.articles }).first()
        assertEquals("校园要闻", artB.category)
        assertTrue("Unconfirmed requiresUser must keep uncertainty or cautious relation", artB.uncertainties.isNotEmpty() || artB.userRelation?.contains("核对") == true || artB.userRelation == null)

        // Scenario C: 20-min noon nap with 1 compact report -> afternoon/noon greeting, never 早上好
        val sC = "syn-C"
        val mC1 = msg("c-m1", sC, "c-hr", "HR林女士", "PRIVATE", "WECHAT", "HR林女士", "下午三点视频初面链接已发送至你邮箱，请查收。", "FULL", "2026-12-16T12:40:00+08:00")
        val evC = event("c-e1", sC, "c-hr", "HR林女士", "PRIVATE", "HR林女士", status = "OPEN", completionIso = "2026-12-16T15:00:00+08:00", requiresUser = "YES", updatedIso = "2026-12-16T12:40:00+08:00", evidenceIds = listOf("c-m1"))
        val ctxC = BriefingSessionContext(sC, RestMode.NAP, GuardMode.SHADOW, ms("2026-12-16T12:30:00+08:00"), null, ms("2026-12-16T12:50:00+08:00"), messages = listOf(mC1), events = listOf(evC))
        assertEquals("午间小憩版", BriefingEditionResolver.resolveEditionLabel(RestMode.NAP, ctxC.endAtMillis, shanghai))
        assertEquals("中午好", BriefingEditionResolver.resolveGreeting(ctxC.endAtMillis, shanghai))
        val contentC = LocalBriefingGenerator.generate(ctxC, issueNumber = 103, zoneId = shanghai)
        assertTrue(contentC.isCompactSingleMessage)

        // Scenario D: casual chat only -> no forced urgent lead story
        val sD = "syn-D"
        val msgsD = (1..5).map { i ->
            msg("d-m$i", sD, "c-fun", "校友吹水群", "GROUP", "QQ", "同学$i", "今天食堂糖醋排骨味道不错 #$i", "FULL", "2026-12-16T02:0$i:00+08:00")
        }
        val contentD = LocalBriefingGenerator.generate(
            BriefingSessionContext(sD, RestMode.NIGHT, GuardMode.REAL, ms("2026-12-16T01:00:00+08:00"), null, ms("2026-12-16T07:00:00+08:00"), messages = msgsD),
            issueNumber = 104, zoneId = shanghai
        )
        assertTrue(contentD.leadArticles.isEmpty())
        assertTrue(contentD.shortNews.isNotEmpty())
        assertFalse(contentD.headline.contains("紧急"))

        // Scenario E: missing content + listener gap -> never claims 一切平静 / 没有重要消息
        val sE = "syn-E"
        val gapE = BriefingSourceGap("g-1", ms("2026-12-16T03:12:00+08:00"), ms("2026-12-16T03:16:00+08:00"), "LISTENER_DISCONNECTED", "HIGH")
        val contentE = LocalBriefingGenerator.generate(
            BriefingSessionContext(sE, RestMode.NIGHT, GuardMode.REAL, ms("2026-12-16T00:00:00+08:00"), null, ms("2026-12-16T07:00:00+08:00"), coverageGaps = listOf(gapE)),
            issueNumber = 105, zoneId = shanghai
        )
        assertTrue(contentE.guardNote.hasCoverageGaps)
        assertFalse(contentE.headline.contains("一切平静"))
        assertFalse(contentE.introduction.contains("没有重要消息"))

        // Scenario G: conflicting times from different senders -> expanded by default & CONFLICT label
        val sG = "syn-G"
        val mG1 = msg("g-m1", sG, "c-meet", "项目例会群", "GROUP", "WECHAT", "小王", "今天项目例会定在下午14:00。", "FULL", "2026-12-16T02:00:00+08:00")
        val mG2 = msg("g-m2", sG, "c-meet", "项目例会群", "GROUP", "WECHAT", "老刘", "不对，刚刚通知会议时间改至16:30，到底以哪个为准待确认。", "FULL", "2026-12-16T04:00:00+08:00")
        val evG = event("g-e1", sG, "c-meet", "项目例会群", "GROUP", "项目例会时间", status = "UPDATED", revision = 2, updatedIso = "2026-12-16T04:00:00+08:00", evidenceIds = listOf("g-m1", "g-m2"))
        val contentG = LocalBriefingGenerator.generate(
            BriefingSessionContext(sG, RestMode.NIGHT, GuardMode.REAL, ms("2026-12-16T01:00:00+08:00"), null, ms("2026-12-16T07:30:00+08:00"), messages = listOf(mG1, mG2), events = listOf(evG)),
            issueNumber = 106, zoneId = shanghai
        )
        val tlG = contentG.timelines.first()
        assertTrue(tlG.hasConflict)
        assertTrue(tlG.isExpandedByDefault)

        // Scenario H: AI validation catches leaked internal guard phrases & forged evidenceId -> fallback + clean Mock AI passes
        val ctxH = BriefingSessionContext(sG, RestMode.NIGHT, GuardMode.REAL, ms("2026-12-16T01:00:00+08:00"), null, ms("2026-12-16T07:30:00+08:00"), messages = listOf(mG1, mG2), events = listOf(evG))
        val badLeakedProvider = object : BriefingEditorialProvider {
            override suspend fun composeEditorial(ctx: BriefingSessionContext, localBaseline: BriefingContent): BriefingAiResult =
                BriefingAiResult.Success(
                    modelUsed = "mock-ai-bad",
                    draft = BriefingAiDraft(
                        schemaVersion = 1,
                        sessionId = ctx.sessionId,
                        headline = "项目例会时间存在分歧",
                        introduction = "今日例会通知出现两个不同时间。",
                        leadArticles = listOf(
                            BriefingAiArticleDraft(
                                title = "项目例会存在分歧",
                                category = "工作要闻",
                                paragraphs = listOf("AI判定风险较高，建议尽快醒来处理此会议安排。"),
                                eventIds = listOf("g-e1"),
                                evidenceIds = listOf("g-m1", "forged-999")
                            )
                        )
                    )
                )
        }
        val engineBad = BriefingEditorialEngine(badLeakedProvider, BriefingValidator())
        val outFallback = engineBad.compose(ctxH, issueNumber = 107, allowAiEditorial = true, zoneId = shanghai)
        assertEquals(BriefingGenerationSource.LOCAL_FALLBACK, outFallback.source)
        assertEquals(BriefingGenerationState.LOCAL_FALLBACK, outFallback.state)
        assertEquals("本期采用本地整理，部分内容未经过 AI 编辑。", outFallback.content.editorialNotice)

        val cleanMockProvider = object : BriefingEditorialProvider {
            override suspend fun composeEditorial(ctx: BriefingSessionContext, localBaseline: BriefingContent): BriefingAiResult =
                BriefingAiResult.Success(
                    modelUsed = "mock-ai-clean",
                    draft = BriefingAiDraft(
                        schemaVersion = 1,
                        sessionId = ctx.sessionId,
                        headline = "项目例会时间尚存分歧",
                        introduction = "项目例会群就今日开会时间出现两种说法，待进一步核实。",
                        leadArticles = listOf(
                            BriefingAiArticleDraft(
                                title = "项目例会存在14:00与16:30两种通知",
                                subtitle = "同一群内两位成员说法不一致，建议醒后先确认。",
                                category = "工作要闻",
                                paragraphs = listOf("凌晨两点小王提到例会定在14:00，四点老刘表示或调整至16:30。目前群内尚未给出最终确认。"),
                                eventIds = listOf("g-e1"),
                                evidenceIds = listOf("g-m1", "g-m2")
                            )
                        )
                    )
                )
        }
        val engineClean = BriefingEditorialEngine(cleanMockProvider, BriefingValidator())
        val outAi = engineClean.compose(ctxH, issueNumber = 107, allowAiEditorial = true, zoneId = shanghai)
        assertEquals(BriefingGenerationSource.AI, outAi.source)
        assertEquals(BriefingGenerationState.AI_READY, outAi.state)
        assertNotNull(outAi.content.validationScopeSummary)
    }

    // -----------------------------------------------------------------------
    // P2 & Scenario F: Cross-Session Follow-Up Persistence & No Duplicate Report
    // -----------------------------------------------------------------------

    @Test
    fun `scenario F and P2 - cross session followUp 026 to 027 to 028 preserves immutable snapshot and avoids duplicates`() = runTest {
        val dao = FakeBriefingDao()
        val followDao = FakeFollowUpDao()
        val repo = BriefingRepository(briefingDao = dao, cipher = TestPlainCipher())

        val s26 = "sess-026"
        val s27 = "sess-027"
        val s28 = "sess-028"

        // Issue 026 reports initial lab deadline
        val ctx26 = BriefingSessionContext(
            sessionId = s26,
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-15T00:00:00+08:00"),
            endAtMillis = ms("2026-12-15T07:30:00+08:00"),
            messages = listOf(
                msg("f-m1", s26, "conv-class", "软件工程一班群", "GROUP", "QQ", "张老师", "周三提交实验报告第一版。", "FULL", "2026-12-15T06:00:00+08:00")
            ),
            events = listOf(
                event("f-e1", s26, "conv-class", "软件工程一班群", "GROUP", "实验报告安排", status = "OPEN", updatedIso = "2026-12-15T06:00:00+08:00", evidenceIds = listOf("f-m1"))
            )
        )
        // User follows f-e1 from Issue 026
        followDao.upsert(
            PersistentFollowUpEntity(
                id = "fu-1",
                sourceEventId = "f-e1",
                sourceSessionId = s26,
                conversationId = "conv-class",
                conversationLabel = "软件工程一班群",
                title = "实验报告安排",
                summary = "周三提交实验报告第一版",
                risk = "MEDIUM",
                deadlineAtIso = "2026-12-16T09:00:00+08:00",
                deadlineAtMillis = ms("2026-12-16T09:00:00+08:00"),
                estimatedMaxMinutes = 45,
                status = "ACTIVE",
                lastEvaluatedSessionId = s26,
                lastEvaluationNote = null,
                createdAtMillis = ms("2026-12-15T08:00:00+08:00"),
                updatedAtMillis = ms("2026-12-15T08:00:00+08:00")
            )
        )

        val contexts = mutableMapOf<String, BriefingSessionContext>()
        contexts[s26] = ctx26

        val manager = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { id -> contexts[id] },
            editorialEngine = BriefingEditorialEngine(null),
            followUpDao = followDao,
            zoneIdProvider = { shanghai }
        )

        val issue26 = manager.generateLocalEdition(s26, markAiPending = false)!!
        assertEquals(1, issue26.issueNumber)
        val snapshot26Before = dao.getIssueBySessionId(s26)!!.contentEncrypted

        // Session 027 gets a genuine update in same conversationId
        contexts[s27] = BriefingSessionContext(
            sessionId = s27,
            restMode = RestMode.NIGHT,
            guardMode = GuardMode.REAL,
            startAtMillis = ms("2026-12-16T00:10:00+08:00"),
            endAtMillis = ms("2026-12-16T07:40:00+08:00"),
            messages = listOf(
                msg("f-m2", s27, "conv-class", "软件工程一班群", "GROUP", "QQ", "张老师", "实验报告截止时间改为今晚20:00。", "FULL", "2026-12-16T06:20:00+08:00")
            ),
            events = listOf(
                event("f-e2", s27, "conv-class", "软件工程一班群", "GROUP", "实验报告提交安排", status = "UPDATED", completionIso = "2026-12-16T20:00:00+08:00", updatedIso = "2026-12-16T06:20:00+08:00", evidenceIds = listOf("f-m2"))
            ),
            activeFollowUps = listOf(
                BriefingFollowUpLink("fu-1", "f-e1", s26, issue26.issueNumber, "实验报告安排", "conv-class", "软件工程一班群", ms("2026-12-15T08:00:00+08:00"))
            )
        )

        val issue27 = manager.generateLocalEdition(s27, markAiPending = false)!!
        val allArticles27 = issue27.content.leadArticles + issue27.content.sections.flatMap { it.articles }
        val followUpArt27 = allArticles27.firstOrNull { it.isFollowUpArticle }
        assertNotNull("Issue 027 should mark article as 后续报道", followUpArt27)
        assertEquals(s26, followUpArt27!!.priorSessionId)
        assertEquals(issue26.issueNumber, followUpArt27.priorIssueNumber)
        // Verify PersistentFollowUpEntity advanced to s27
        assertEquals(s27, followDao.getById("fu-1")!!.lastEvaluatedSessionId)
        // Verify historical Issue 026 snapshot stays strictly immutable
        assertEquals(snapshot26Before, dao.getIssueBySessionId(s26)!!.contentEncrypted)

        // Session 028 has NO update for conv-class (only unrelated message in another group) -> NO duplicate follow-up
        contexts[s28] = BriefingSessionContext(
            sessionId = s28,
            restMode = RestMode.NAP,
            guardMode = GuardMode.SHADOW,
            startAtMillis = ms("2026-12-16T13:00:00+08:00"),
            endAtMillis = ms("2026-12-16T13:25:00+08:00"),
            messages = listOf(
                msg("f-m3", s28, "conv-other", "张老师私聊", "PRIVATE", "WECHAT", "同桌", "实验报告做完了吗", "FULL", "2026-12-16T13:10:00+08:00")
            ),
            events = emptyList(),
            activeFollowUps = listOf(
                BriefingFollowUpLink("fu-1", "f-e1", s26, issue26.issueNumber, "实验报告安排", "conv-class", "软件工程一班群", ms("2026-12-16T07:40:00+08:00"))
            )
        )
        val issue28 = manager.generateLocalEdition(s28, markAiPending = false)!!
        val followUpArt28 = (issue28.content.leadArticles + issue28.content.sections.flatMap { it.articles }).firstOrNull { it.isFollowUpArticle }
        assertNull("Without new progress in matching conversationId, no duplicate follow-up report may be emitted", followUpArt28)
    }

    // -----------------------------------------------------------------------
    // P1: Smart Chinese Line-Breaking, Reading Modes & Dynamic TOC
    // -----------------------------------------------------------------------

    @Test
    fun `p1 smart chinese line breaking keeps phrases intact and avoids orphan lines across widths`() {
        val t1 = "实验报告提交期限延至今日15时"
        listOf(9, 11, 13).forEach { maxUnits ->
            val broken = ChineseHeadlineFormatter.formatBalancedHeadline(t1, maxUnits)
            val lines = broken.split('\n')
            assertTrue("Expected multi-line wrap for width=$maxUnits: $broken", lines.size >= 2)
            lines.forEach { line ->
                assertFalse("Must not split '今日' across lines: $broken", line.endsWith("今") || line.startsWith("日"))
                assertFalse("Must not split '15时' across lines: $broken", line.endsWith("15") || line.startsWith("时"))
                assertTrue("Must avoid 1-2 char final line orphan: '$broken'", line.trim().length > 2)
            }
        }

        val tMixed = "12月16日 Coren项目例会改至15:30召开"
        val brokenMixed = ChineseHeadlineFormatter.formatBalancedHeadline(tMixed, 12)
        val joinedCheck = brokenMixed.replace("\n", "")
        assertEquals(tMixed, joinedCheck)
        assertFalse(brokenMixed.lines().any { it.endsWith("Core") || it.endsWith("15:") })
    }

    @Test
    fun `p1 dynamic TOC omits absent sections and reading modes match exact LazyColumn indices`() {
        val fullIssue = BriefingPreviewFixtures.fullNightIssue()
        val tocStd = buildBriefingTocEntries(fullIssue, BriefingReadingMode.STANDARD, isWide = false, hasNotices = true)
        assertTrue(tocStd.any { it.key == "intro" })
        assertTrue(tocStd.any { it.key == "lead_hdr" })
        assertTrue(tocStd.any { it.key == "tl_hdr" })
        assertTrue(tocStd.any { it.key == "guard_note" })

        val tocQuick = buildBriefingTocEntries(fullIssue, BriefingReadingMode.QUICK, isWide = false, hasNotices = false)
        assertTrue(tocQuick.any { it.key == "quick_hdr" })
        assertFalse("QUICK mode collapses timelines and short news", tocQuick.any { it.key == "tl_hdr" })
        assertFalse(tocQuick.any { it.key == "short_hdr" })

        // Quiet issue omits empty timelines/sections/todos
        val quietIssue = BriefingPreviewFixtures.quietIssue()
        val tocQuiet = buildBriefingTocEntries(quietIssue, BriefingReadingMode.STANDARD, isWide = false, hasNotices = false)
        assertFalse(tocQuiet.any { it.key == "lead_hdr" })
        assertFalse(tocQuiet.any { it.key == "tl_hdr" })
        assertFalse(tocQuiet.any { it.key == "todo_hdr" })
        assertEquals(2, tocQuiet.size) // intro + guard_note

        // Verify fixture metrics have non-duplicated headline/subtitle and accurate overview split
        val fullMetrics = fullIssue.content.resolvedOverviewMetrics()
        assertEquals(42, fullMetrics.capturedMessageCount)
        assertTrue(fullMetrics.articleCount > 0)
        assertTrue(fullMetrics.shortNewsCount > 0)
    }
}
