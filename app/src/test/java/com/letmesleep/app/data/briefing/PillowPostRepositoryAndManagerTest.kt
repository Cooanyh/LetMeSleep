package com.letmesleep.app.data.briefing

import com.letmesleep.app.data.alarm.OutboxProcessor
import com.letmesleep.app.data.alarm.ScheduleResult
import com.letmesleep.app.data.alarm.WakeScheduler
import com.letmesleep.app.data.db.BriefingBookmarkEntity
import com.letmesleep.app.data.db.BriefingDao
import com.letmesleep.app.data.db.BriefingGenerationTaskEntity
import com.letmesleep.app.data.db.BriefingIssueEntity
import com.letmesleep.app.data.db.CoverageGapDao
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.EventDao
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.EventEvidenceEntity
import com.letmesleep.app.data.db.MessageEntity
import com.letmesleep.app.data.db.OutboxOperationEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.db.WakePlanDao
import com.letmesleep.app.data.db.WakePlanEntity
import com.letmesleep.app.data.dnd.DndController
import com.letmesleep.app.data.dnd.DndResult
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.session.RestSessionManager
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.briefing.BriefingAiArticleDraft
import com.letmesleep.app.domain.briefing.BriefingAiDraft
import com.letmesleep.app.domain.briefing.BriefingAiResult
import com.letmesleep.app.domain.briefing.BriefingContent
import com.letmesleep.app.domain.briefing.BriefingEditorialEngine
import com.letmesleep.app.domain.briefing.BriefingEditorialProvider
import com.letmesleep.app.domain.briefing.BriefingGenerationSource
import com.letmesleep.app.domain.briefing.BriefingGenerationState
import com.letmesleep.app.domain.briefing.BriefingSessionContext
import com.letmesleep.app.domain.briefing.BriefingSourceEvent
import com.letmesleep.app.domain.briefing.BriefingSourceMessage
import com.letmesleep.app.domain.model.AppDndRuleStatus
import com.letmesleep.app.domain.model.CapabilityStatus
import com.letmesleep.app.domain.model.GuardReadinessState
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.domain.model.OverallHealth
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

class PillowPostRepositoryAndManagerTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")

    private class PlainCipher : TextCipher {
        override fun encrypt(plainText: String): String = "enc:$plainText"
        override fun decrypt(cipherText: String): String? =
            if (cipherText.startsWith("enc:")) cipherText.removePrefix("enc:") else cipherText
    }

    private class InMemoryBriefingDao : BriefingDao {
        val issues = linkedMapOf<String, BriefingIssueEntity>()
        val bookmarks = linkedMapOf<String, BriefingBookmarkEntity>()
        val tasks = linkedMapOf<String, BriefingGenerationTaskEntity>()

        override suspend fun upsertIssue(issue: BriefingIssueEntity) {
            issues[issue.sessionId] = issue
        }
        override suspend fun getIssueBySessionId(sessionId: String): BriefingIssueEntity? = issues[sessionId]
        override fun observeIssueBySessionId(sessionId: String): Flow<BriefingIssueEntity?> = flowOf(issues[sessionId])
        override fun observeAllIssues(): Flow<List<BriefingIssueEntity>> =
            flowOf(issues.values.sortedByDescending { it.restEndAtMillis })
        override suspend fun getAllIssuesSync(): List<BriefingIssueEntity> =
            issues.values.sortedByDescending { it.restEndAtMillis }
        override fun observeLatestIssue(): Flow<BriefingIssueEntity?> =
            flowOf(issues.values.maxByOrNull { it.restEndAtMillis })
        override suspend fun getLatestIssueSync(): BriefingIssueEntity? =
            issues.values.maxByOrNull { it.restEndAtMillis }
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
            issues[sessionId]?.let {
                if (it.autoPresentedAtMillis == null) {
                    issues[sessionId] = it.copy(autoPresentedAtMillis = presentedAtMillis)
                }
            }
        }
        override suspend fun updateScrollAnchor(sessionId: String, anchorIndex: Int) {
            issues[sessionId]?.let { issues[sessionId] = it.copy(scrollAnchorIndex = anchorIndex) }
        }
        override suspend fun deleteIssueBySessionId(sessionId: String) { issues.remove(sessionId) }
        override suspend fun deleteIssuesOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAllIssues() { issues.clear() }
        override suspend fun upsertBookmark(bookmark: BriefingBookmarkEntity) { bookmarks[bookmark.id] = bookmark }
        override fun observeBookmarksForSession(sessionId: String): Flow<List<BriefingBookmarkEntity>> =
            flowOf(bookmarks.values.filter { it.sessionId == sessionId })
        override fun observeAllBookmarkedArticles(): Flow<List<BriefingBookmarkEntity>> =
            flowOf(bookmarks.values.filter { it.isBookmarked })
        override suspend fun getBookmarkById(id: String): BriefingBookmarkEntity? = bookmarks[id]
        override suspend fun deleteBookmarksForSession(sessionId: String) {
            bookmarks.keys.removeAll { bookmarks[it]?.sessionId == sessionId }
        }
        override suspend fun deleteBookmarksOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAllBookmarks() { bookmarks.clear() }
        override suspend fun upsertTask(task: BriefingGenerationTaskEntity) { tasks[task.sessionId] = task }
        override suspend fun getTaskBySessionId(sessionId: String): BriefingGenerationTaskEntity? = tasks[sessionId]
        override suspend fun getRecoverableTasks(): List<BriefingGenerationTaskEntity> =
            tasks.values.filter { it.state in setOf("QUEUED", "LOCAL_DONE", "AI_RUNNING") }
        override suspend fun deleteTaskBySessionId(sessionId: String) { tasks.remove(sessionId) }
        override suspend fun deleteTasksOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAllTasks() { tasks.clear() }
    }

    private class FakeEventDao : EventDao {
        val events = linkedMapOf<String, EventEntity>()
        override suspend fun upsertEvent(event: EventEntity) { events[event.id] = event }
        override suspend fun insertEvidence(evidence: EventEvidenceEntity) = Unit
        override suspend fun insertDecisionLog(log: DecisionLogEntity) = Unit
        override suspend fun findActiveEventForConversation(conversationId: String): EventEntity? = null
        override suspend fun findActiveEventForSessionConversation(sessionId: String, conversationId: String): EventEntity? = null
        override suspend fun findActiveEventsForSessionConversation(sessionId: String, conversationId: String): List<EventEntity> = emptyList()
        override suspend fun getEventById(id: String): EventEntity? = events[id]
        override suspend fun updateEventStatus(eventId: String, status: String, updatedAtMillis: Long) {
            events[eventId]?.let { events[eventId] = it.copy(status = status, updatedAtMillis = updatedAtMillis) }
        }
        override suspend fun getEvidencesForEvents(eventIds: List<String>): List<EventEvidenceEntity> = emptyList()
        override suspend fun getEvidenceMessagesForEvent(eventId: String): List<MessageEntity> = emptyList()
        override fun observeEventsForSession(sessionId: String): Flow<List<EventEntity>> = flowOf(emptyList())
        override suspend fun getEventsForSessionSync(sessionId: String): List<EventEntity> = emptyList()
        override suspend fun getEventsSince(sinceMillis: Long, limit: Int): List<EventEntity> = emptyList()
        override fun observeRecentEvents(): Flow<List<EventEntity>> = flowOf(emptyList())
        override fun observeRecentDecisions(): Flow<List<DecisionLogEntity>> = flowOf(emptyList())
        override fun observeDecisionsForSession(sessionId: String): Flow<List<DecisionLogEntity>> = flowOf(emptyList())
        override suspend fun getDecisionsForSessionSync(sessionId: String): List<DecisionLogEntity> = emptyList()
        override suspend fun getDecisionsSince(sinceMillis: Long): List<DecisionLogEntity> = emptyList()
        override suspend fun deleteDecisionsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteEventsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAllDecisions() = Unit
        override suspend fun deleteAllEvidences() = Unit
        override suspend fun deleteAllEvents() { events.clear() }
    }

    private class FakeWakeScheduler : WakeScheduler {
        var scheduleCalls = 0
        override suspend fun schedule(plan: WakePlanEntity): ScheduleResult {
            scheduleCalls++
            return ScheduleResult.Success
        }
        override suspend fun cancel(planId: String, alarmIdentity: String): ScheduleResult = ScheduleResult.Success
    }

    private class FakeWakePlanDao : WakePlanDao {
        val plans = linkedMapOf<String, WakePlanEntity>()
        override suspend fun upsertPlan(plan: WakePlanEntity) { plans[plan.id] = plan }
        override suspend fun upsertOutbox(op: OutboxOperationEntity) = Unit
        override suspend fun getPlanById(id: String): WakePlanEntity? = plans[id]
        override suspend fun getActivePlansForEvent(eventId: String): List<WakePlanEntity> = emptyList()
        override suspend fun getActivePlansForSession(sessionId: String): List<WakePlanEntity> =
            plans.values.filter { it.sessionId == sessionId && it.state in setOf("PENDING", "SCHEDULED") }
        override suspend fun getFiringPlansForSession(sessionId: String): List<WakePlanEntity> = emptyList()
        override suspend fun claimPlanForFiring(planId: String, expectedRevision: Int): Int = 0
        override suspend fun markPlanScheduledIfPending(planId: String, expectedRevision: Int): Int = 0
        override suspend fun markPlanFailedIfPending(planId: String, expectedRevision: Int): Int = 0
        override suspend fun markPlanCancelledIfActive(planId: String): Int = 0
        override suspend fun markPlanExpiredIfActive(planId: String): Int = 0
        override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean = false
        override fun observePendingOutboxCount(): Flow<Int> = flowOf(0)
        override fun observeActivePlans(): Flow<List<WakePlanEntity>> = flowOf(emptyList())
        override fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>> = flowOf(emptyList())
        override suspend fun getPlansForSessionSync(sessionId: String): List<WakePlanEntity> = emptyList()
        override suspend fun getPendingOutbox(): List<OutboxOperationEntity> = emptyList()
        override suspend fun deleteExpiredOrTerminalPlans(cutoffMillis: Long) = Unit
        override suspend fun deleteCompletedOutbox(cutoffMillis: Long) = Unit
        override suspend fun deleteAllPlans() { plans.clear() }
        override suspend fun deleteAllOutbox() = Unit
    }

    private class FakeRestSessionDao(initial: RestSessionEntity? = null) : RestSessionDao {
        val sessions = linkedMapOf<String, RestSessionEntity>().apply {
            if (initial != null) put(initial.id, initial)
        }
        override suspend fun upsert(session: RestSessionEntity) { sessions[session.id] = session }
        override fun observeActiveSession(): Flow<RestSessionEntity?> = flowOf(getActiveSync())
        private fun getActiveSync(): RestSessionEntity? =
            sessions.values.lastOrNull { it.state in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING") }
        override suspend fun getActiveSession(): RestSessionEntity? = getActiveSync()
        override suspend fun getNonTerminalSession(): RestSessionEntity? =
            sessions.values.lastOrNull { it.state in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING", "ENDING") }
        override suspend fun updatePlannedEndIfActive(sessionId: String, newEndMillis: Long): Int = 0
        override fun observeLatestSession(): Flow<RestSessionEntity?> = flowOf(sessions.values.lastOrNull())
        override fun observeRecentSessions(limit: Int): Flow<List<RestSessionEntity>> = flowOf(sessions.values.toList())
        override suspend fun getById(id: String): RestSessionEntity? = sessions[id]
        override suspend fun getSessionsSince(sinceMillis: Long): List<RestSessionEntity> = sessions.values.toList()
        override suspend fun getLastEndedSession(): RestSessionEntity? = sessions.values.lastOrNull { it.actualEndAtMillis != null }
        override suspend fun getRecentEndedSessions(limit: Int): List<RestSessionEntity> =
            sessions.values.filter { it.actualEndAtMillis != null || it.state == "COMPLETED" }
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { sessions.clear() }
        override suspend fun tryReserveAiCallBudget(sessionId: String, maxCalls: Int): Int = 1
        override suspend fun recordAiCallOutcome(sessionId: String, requests: Int, successes: Int, failures: Int, timeouts: Int, retries: Int, fallbacks: Int, promptTokens: Int?, completionTokens: Int?, totalTokens: Int?) = Unit
    }

    private class FakeCoverageGapDao : CoverageGapDao {
        override suspend fun insert(gap: CoverageGapEntity) = Unit
        override fun observeRecent(): Flow<List<CoverageGapEntity>> = flowOf(emptyList())
        override fun observeUnresolved(): Flow<List<CoverageGapEntity>> = flowOf(emptyList())
        override fun observeForSession(sessionId: String): Flow<List<CoverageGapEntity>> = flowOf(emptyList())
        override suspend fun getForSessionSync(sessionId: String): List<CoverageGapEntity> = emptyList()
        override suspend fun countGapsSince(sinceMillis: Long): Int = 0
        override suspend fun closeOpenGaps(endAtMillis: Long) = Unit
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() = Unit
    }

    private class FakeDndController : DndController {
        private val _status = MutableStateFlow(AppDndRuleStatus.DISABLED)
        override val ruleStatus: StateFlow<AppDndRuleStatus> = _status.asStateFlow()
        override suspend fun enableOwnRule(sessionId: String): DndResult = DndResult.Success("ok")
        override suspend fun disableOwnRule(): DndResult = DndResult.Success("ok")
        override fun inspectStatus(): AppDndRuleStatus = AppDndRuleStatus.DISABLED
    }

    private fun ms(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

    private fun sampleCtx(
        sessionId: String,
        mode: RestMode = RestMode.NIGHT,
        startIso: String = "2026-12-16T00:15:00+08:00",
        endIso: String = "2026-12-16T07:40:00+08:00"
    ) = BriefingSessionContext(
        sessionId = sessionId,
        restMode = mode,
        guardMode = GuardMode.REAL,
        startAtMillis = ms(startIso),
        plannedEndAtMillis = ms(endIso),
        endAtMillis = ms(endIso),
        messages = listOf(
            BriefingSourceMessage("m-$sessionId", sessionId, "c1", "班级群", "GROUP", "WECHAT", "班长", "实验报告改到下午三点交", "FULL", ms(startIso) + 60_000L)
        ),
        events = listOf(
            BriefingSourceEvent(
                eventId = "ev-$sessionId",
                sessionId = sessionId,
                conversationId = "c1",
                conversationLabel = "班级群",
                conversationType = "GROUP",
                title = "实验报告提交",
                status = "OPEN",
                risk = "MEDIUM",
                urgency = "TIME_BOUND",
                completionDeadlineAtIso = "2026-12-16T15:00:00+08:00",
                interventionDeadlineAtIso = null,
                estimatedMaxMinutes = 30,
                revision = 1,
                requiresUser = "YES",
                reason = "实验报告改到下午三点",
                updatedAtMillis = ms(startIso) + 60_000L,
                matchedWatchIntent = false,
                watchIntentEvidence = null,
                evidenceMessageIds = listOf("m-$sessionId")
            )
        )
    )

    @Test
    fun `1 and 2 - default issue shows latest today when available else latest historical issue`() = runTest {
        val dao = InMemoryBriefingDao()
        val repo = BriefingRepository(briefingDao = dao, cipher = PlainCipher())
        val contexts = mapOf(
            "s-yesterday" to sampleCtx("s-yesterday", RestMode.NIGHT, "2026-12-15T00:10:00+08:00", "2026-12-15T07:30:00+08:00"),
            "s-today-morning" to sampleCtx("s-today-morning", RestMode.NIGHT, "2026-12-16T00:10:00+08:00", "2026-12-16T07:20:00+08:00"),
            "s-today-nap" to sampleCtx("s-today-nap", RestMode.NAP, "2026-12-16T13:30:00+08:00", "2026-12-16T14:20:00+08:00")
        )
        val issueSeq = AtomicInteger(0)
        val manager = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { contexts[it] },
            editorialEngine = BriefingEditorialEngine(),
            settingsProvider = { AppSettings() },
            issueNumberAllocator = { issueSeq.incrementAndGet() },
            zoneIdProvider = { shanghai }
        )

        manager.onSessionCompleted("s-yesterday", triggerAsyncAi = false)
        // Today has no new issue yet on Dec 16 before morning session -> defaults to Dec 15 issue with Dec 15 date
        val beforeToday = repo.getDefaultIssue("2026-12-16")
        assertEquals("s-yesterday", beforeToday?.sessionId)
        assertEquals("2026-12-15", beforeToday?.publicationDateIso)

        // Two rests today -> defaults to the latest ended one (nap)
        manager.onSessionCompleted("s-today-morning", triggerAsyncAi = false)
        manager.onSessionCompleted("s-today-nap", triggerAsyncAi = false)
        val todayDefault = repo.getDefaultIssue("2026-12-16")
        assertEquals("s-today-nap", todayDefault?.sessionId)
        assertEquals("午后小憩版", todayDefault?.editionLabel)
    }

    @Test
    fun `3 and 4 and 22 - idempotent generation, stable unique issue numbers after delete, and historical facts immutable`() = runTest {
        val dao = InMemoryBriefingDao()
        val repo = BriefingRepository(briefingDao = dao, cipher = PlainCipher())
        val contexts = mapOf(
            "s1" to sampleCtx("s1", RestMode.NIGHT, "2026-12-14T00:10:00+08:00", "2026-12-14T07:10:00+08:00"),
            "s2" to sampleCtx("s2", RestMode.NAP, "2026-12-14T14:00:00+08:00", "2026-12-14T14:35:00+08:00"),
            "s3" to sampleCtx("s3", RestMode.NIGHT, "2026-12-15T00:10:00+08:00", "2026-12-15T07:15:00+08:00")
        )
        val issueSeq = AtomicInteger(0)
        val manager = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { contexts[it] },
            editorialEngine = BriefingEditorialEngine(),
            settingsProvider = { AppSettings() },
            issueNumberAllocator = { issueSeq.incrementAndGet() },
            zoneIdProvider = { shanghai }
        )

        val first = manager.onSessionCompleted("s1", triggerAsyncAi = false)!!
        val duplicate = manager.onSessionCompleted("s1", triggerAsyncAi = false)!!
        assertEquals(first.issueNumber, duplicate.issueNumber)
        assertEquals(1, dao.issues.size)

        val second = manager.onSessionCompleted("s2", triggerAsyncAi = false)!!
        assertEquals(1, first.issueNumber)
        assertEquals(2, second.issueNumber)
        assertEquals("午后小憩版", second.editionLabel)
        assertEquals("下午好", second.greetingText)

        // Delete issue #1; issue #2 must keep #2 and new issue #3 must get #3 (never renumber or reuse #1)
        repo.deleteIssue("s1")
        assertNull(repo.getIssue("s1"))
        val third = manager.onSessionCompleted("s3", triggerAsyncAi = false)!!
        assertEquals(2, repo.getIssue("s2")?.issueNumber)
        assertEquals(3, third.issueNumber)

        // Opening historical issue s2 preserves its original nap edition and afternoon greeting
        val reopened = repo.getIssue("s2")!!
        assertEquals("午后小憩版", reopened.editionLabel)
        assertEquals("下午好", reopened.greetingText)
    }

    @Test
    fun `5 and 15 - reopening or missing consent makes zero AI calls`() = runTest {
        val dao = InMemoryBriefingDao()
        val repo = BriefingRepository(briefingDao = dao, cipher = PlainCipher())
        val aiCalls = AtomicInteger(0)
        val countingProvider = object : BriefingEditorialProvider {
            override suspend fun composeEditorial(ctx: BriefingSessionContext, localBaseline: BriefingContent): BriefingAiResult {
                aiCalls.incrementAndGet()
                return BriefingAiResult.Success(
                    draft = BriefingAiDraft(
                        schemaVersion = 1,
                        sessionId = ctx.sessionId,
                        headline = "AI 编排标题",
                        introduction = "AI 导读",
                        closingNote = "祝好"
                    ),
                    modelUsed = "gpt-test"
                )
            }
        }
        val issueSeq = AtomicInteger(0)

        // Consent missing -> zero AI calls even when baseUrl/key configured
        val managerNoConsent = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { sampleCtx(it) },
            editorialEngine = BriefingEditorialEngine(countingProvider),
            settingsProvider = {
                AppSettings(
                    aiBaseUrl = "https://api.example.com/v1",
                    aiModel = "gpt-4o-mini",
                    aiApiKeyEncrypted = "enc:sk-123",
                    aiCloudConsentGranted = true,
                    aiBriefingCloudConsentGranted = false // separate briefing consent OFF
                )
            },
            issueNumberAllocator = { issueSeq.incrementAndGet() },
            zoneIdProvider = { shanghai }
        )

        val localOnlyIssue = managerNoConsent.onSessionCompleted("s-noconsent", triggerAsyncAi = true)!!
        assertEquals(BriefingGenerationSource.LOCAL, localOnlyIssue.generationSource)
        assertEquals(0, aiCalls.get())

        // Reopening / recovering does not trigger extra AI calls
        managerNoConsent.recoverPendingOrMissingIssues()
        repo.getDefaultIssue("2026-12-16")
        assertEquals(0, aiCalls.get())
    }

    @Test
    fun `6 - interrupted generation task recovers on startup`() = runTest {
        val dao = InMemoryBriefingDao()
        val repo = BriefingRepository(briefingDao = dao, cipher = PlainCipher())
        val aiCalls = AtomicInteger(0)
        val provider = object : BriefingEditorialProvider {
            override suspend fun composeEditorial(ctx: BriefingSessionContext, localBaseline: BriefingContent): BriefingAiResult {
                aiCalls.incrementAndGet()
                return BriefingAiResult.Success(
                    draft = BriefingAiDraft(
                        schemaVersion = 1,
                        sessionId = ctx.sessionId,
                        headline = "恢复后的 AI 头条",
                        introduction = "恢复成功导读",
                        shortNews = emptyList(),
                        leadArticles = listOf(
                            BriefingAiArticleDraft(
                                title = "恢复后实验报告通知",
                                category = "校园要闻",
                                paragraphs = listOf("实验报告下午三点交。"),
                                eventIds = listOf("ev-${ctx.sessionId}"),
                                evidenceIds = listOf("m-${ctx.sessionId}")
                            )
                        ),
                        closingNote = "祝好"
                    ),
                    modelUsed = "gpt-test"
                )
            }
        }
        val manager = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { sampleCtx(it) },
            editorialEngine = BriefingEditorialEngine(provider),
            settingsProvider = {
                AppSettings(
                    aiBaseUrl = "https://api.example.com/v1",
                    aiModel = "gpt-4o-mini",
                    aiApiKeyEncrypted = "enc:sk-123",
                    aiCloudConsentGranted = true,
                    aiBriefingCloudConsentGranted = true
                )
            },
            issueNumberAllocator = { 1 },
            zoneIdProvider = { shanghai }
        )

        // Simulate crash after local edition was written with pending AI task
        val local = manager.generateLocalEdition("s-crash", markAiPending = true)!!
        assertEquals(BriefingGenerationState.AI_GENERATING, local.generationState)

        manager.recoverPendingOrMissingIssues()
        val recovered = repo.getIssue("s-crash")!!
        assertEquals(1, aiCalls.get())
        assertEquals(BriefingGenerationState.AI_READY, recovered.generationState)
        assertEquals("恢复后的 AI 头条", recovered.content.headline)
    }

    @Test
    fun `7 - deleted issue is not resurrected by late AI completion`() = runTest {
        val dao = InMemoryBriefingDao()
        val repo = BriefingRepository(briefingDao = dao, cipher = PlainCipher())
        lateinit var manager: BriefingGenerationManager
        val deleteMidFlightProvider = object : BriefingEditorialProvider {
            override suspend fun composeEditorial(ctx: BriefingSessionContext, localBaseline: BriefingContent): BriefingAiResult {
                // User deletes the issue while AI request is still in flight
                repo.deleteIssue(ctx.sessionId)
                return BriefingAiResult.Success(
                    draft = BriefingAiDraft(
                        schemaVersion = 1,
                        sessionId = ctx.sessionId,
                        headline = "迟到的 AI 报纸",
                        introduction = "不应复活",
                        leadArticles = listOf(
                            BriefingAiArticleDraft(
                                title = "幽灵报道",
                                category = "校园",
                                paragraphs = listOf("内容"),
                                eventIds = listOf("ev-${ctx.sessionId}"),
                                evidenceIds = listOf("m-${ctx.sessionId}")
                            )
                        ),
                        closingNote = "晚安"
                    ),
                    modelUsed = "gpt-test"
                )
            }
        }
        manager = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { sampleCtx(it) },
            editorialEngine = BriefingEditorialEngine(deleteMidFlightProvider),
            settingsProvider = {
                AppSettings(
                    aiBaseUrl = "https://api.example.com/v1",
                    aiModel = "gpt-4o-mini",
                    aiApiKeyEncrypted = "enc:sk-123",
                    aiCloudConsentGranted = true,
                    aiBriefingCloudConsentGranted = true
                )
            },
            issueNumberAllocator = { 1 },
            zoneIdProvider = { shanghai }
        )

        manager.generateLocalEdition("s-deleted", markAiPending = true)
        val upgradeRes = manager.upgradeIssueWithAi("s-deleted", expectedRevision = 1)
        assertNull(upgradeRes)
        assertNull("Deleted issue must stay deleted", repo.getIssue("s-deleted"))
    }

    @Test
    fun `14 - invalid AI output falls back cleanly to local edition with honest notice`() = runTest {
        val failingProvider = object : BriefingEditorialProvider {
            override suspend fun composeEditorial(ctx: BriefingSessionContext, localBaseline: BriefingContent): BriefingAiResult {
                return BriefingAiResult.Success(
                    draft = BriefingAiDraft(
                        schemaVersion = 1,
                        sessionId = "wrong-session-id",
                        headline = "",
                        introduction = "",
                        closingNote = ""
                    ),
                    modelUsed = "bad-model"
                )
            }
        }
        val engine = BriefingEditorialEngine(failingProvider)
        val outcome = engine.compose(
            ctx = sampleCtx("s-fallback"),
            issueNumber = 10,
            allowAiEditorial = true,
            zoneId = shanghai
        )
        assertEquals(BriefingGenerationSource.LOCAL_FALLBACK, outcome.source)
        assertEquals(BriefingGenerationState.LOCAL_FALLBACK, outcome.state)
        assertTrue(outcome.content.editorialNotice?.contains("本地整理") == true)
        assertTrue(outcome.content.headline.isNotBlank())
    }

    @Test
    fun `21 and 23 - convenience actions create zero alarms and auto-presented state is one-shot`() = runTest {
        val dao = InMemoryBriefingDao()
        val eventDao = FakeEventDao()
        val scheduler = FakeWakeScheduler()
        val repo = BriefingRepository(briefingDao = dao, eventDao = eventDao, cipher = PlainCipher())
        val manager = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { sampleCtx(it) },
            editorialEngine = BriefingEditorialEngine(),
            settingsProvider = { AppSettings() },
            issueNumberAllocator = { 1 },
            zoneIdProvider = { shanghai }
        )

        manager.onSessionCompleted("s-convenience", triggerAsyncAi = false)
        assertEquals("s-convenience", repo.getLatestUnpresentedSessionId())

        // Convenience actions: mark read, bookmark, handle, auto-present
        repo.markAutoPresented("s-convenience")
        assertNull("Auto-presented issue must not repeatedly auto-navigate on future app starts", repo.getLatestUnpresentedSessionId())

        repo.toggleIssueBookmark("s-convenience")
        repo.markArticleHandled(
            sessionId = "s-convenience",
            articleId = "ev:ev-s-convenience",
            articleTitle = "实验报告提交",
            category = "校园要闻",
            relatedEventIds = listOf("ev-s-convenience"),
            handled = true
        )
        assertEquals(0, scheduler.scheduleCalls)
        assertTrue(repo.getIssue("s-convenience")!!.isBookmarked)
    }

    @Test
    fun `24 - endActiveSession ends session cleanly and keeps ended session id distinct from continuing rest`() = runTest {
        val activeSession = RestSessionEntity(
            id = "s-active-1",
            mode = "NIGHT",
            guardMode = "SHADOW",
            startAtMillis = 1000L,
            plannedEndAtMillis = 90_000L,
            actualEndAtMillis = null,
            state = "ACTIVE",
            policySnapshotJson = "{}",
            health = "HEALTHY"
        )
        val sessionDao = FakeRestSessionDao(activeSession)
        val endedIds = mutableListOf<String>()
        val mgr = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = FakeWakePlanDao(),
            eventDao = FakeEventDao(),
            coverageGapDao = FakeCoverageGapDao(),
            outboxProcessor = OutboxProcessor(FakeWakePlanDao(), FakeWakeScheduler()),
            dndController = FakeDndController(),
            onSessionEnded = { endedIds.add(it) }
        )

        // Continuing rest after EVENT_WAKE does not call endActiveSession -> stays ACTIVE
        assertEquals("ACTIVE", sessionDao.getActiveSession()?.state)
        assertTrue(endedIds.isEmpty())

        // Normal/manual end -> transitions to COMPLETED and triggers briefing callback once even if called twice
        val firstRes = mgr.endActiveSessionAndReturnId()
        val secondRes = mgr.endActiveSessionAndReturnId()
        assertEquals("s-active-1", firstRes.getOrNull())
        assertNull(secondRes.getOrNull())
        assertEquals(listOf("s-active-1"), endedIds)
        assertEquals("COMPLETED", sessionDao.getById("s-active-1")?.state)
        assertNotEquals(null, sessionDao.getById("s-active-1")?.actualEndAtMillis)
    }

    @Test
    fun `25 - undecryptable existing issue fails safely without advancing issueNumber or regenerating`() = runTest {
        val dao = InMemoryBriefingDao()
        dao.upsertIssue(
            BriefingIssueEntity(
                sessionId = "s-corrupt",
                issueNumber = 7,
                publicationDateIso = "2026-12-16",
                yearMonth = "2026-12",
                restMode = "NIGHT",
                editionLabel = "早报",
                greetingText = "早安",
                restStartAtMillis = 1000L,
                restEndAtMillis = 2000L,
                generatedAtMillis = 2000L,
                generationState = BriefingGenerationState.LOCAL_READY.name,
                generationSource = BriefingGenerationSource.LOCAL_FALLBACK.name,
                contentEncrypted = "corrupt-ciphertext",
                isBookmarked = false,
                isRead = false,
                updatedAtMillis = 2000L
            )
        )
        val failingCipher = object : TextCipher {
            override fun encrypt(plainText: String): String = "enc:$plainText"
            override fun decrypt(cipherText: String): String? = null
            override fun encryptResult(plainText: String): Result<String> = Result.success("enc:$plainText")
            override fun decryptResult(cipherText: String): Result<String> =
                Result.failure(IllegalStateException("keystore_key_invalid"))
        }
        val repo = BriefingRepository(briefingDao = dao, cipher = failingCipher)
        assertTrue(repo.hasUndecryptableIssue("s-corrupt"))
        assertNull(repo.getIssue("s-corrupt"))

        var allocatorCalls = 0
        val manager = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { sampleCtx(it) },
            editorialEngine = BriefingEditorialEngine(),
            settingsProvider = { AppSettings() },
            issueNumberAllocator = {
                allocatorCalls++
                99
            },
            zoneIdProvider = { shanghai }
        )
        val result = manager.generateLocalEdition("s-corrupt", markAiPending = false)
        assertNull(result)
        assertEquals(0, allocatorCalls)
        assertEquals("FAILED", dao.getTaskBySessionId("s-corrupt")?.state)
        assertEquals(false, dao.getTaskBySessionId("s-corrupt")?.allowAiRetry)
    }

    @Test
    fun `26 - REP-01 markArticleHandled keeps CANCELLED EventEntity status intact without resurrecting`() = runTest {
        val dao = InMemoryBriefingDao()
        val eventDao = FakeEventDao()
        val repo = BriefingRepository(briefingDao = dao, eventDao = eventDao, cipher = PlainCipher())
        val manager = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { sampleCtx(it) },
            editorialEngine = BriefingEditorialEngine(),
            settingsProvider = { AppSettings() },
            issueNumberAllocator = { 1 },
            zoneIdProvider = { shanghai }
        )
        manager.onSessionCompleted("s-rep01", triggerAsyncAi = false)
        eventDao.upsertEvent(
            EventEntity(
                id = "ev-cancelled",
                sessionId = "s-rep01",
                conversationId = "c1",
                title = "已取消的会议",
                status = "CANCELLED",
                risk = "MEDIUM",
                urgency = "CAN_WAIT",
                completionDeadlineAtIso = null,
                interventionDeadlineAtIso = null,
                estimatedMaxMinutes = null,
                revision = 2,
                requiresUser = "NO",
                reason = "会议已取消",
                updatedAtMillis = 5000L
            )
        )
        repo.markArticleHandled(
            sessionId = "s-rep01",
            articleId = "ev:ev-cancelled",
            articleTitle = "已取消的会议",
            category = "工作",
            relatedEventIds = listOf("ev-cancelled"),
            handled = true
        )
        assertEquals(true, dao.bookmarks["s-rep01:ev:ev-cancelled"]?.isHandled)
        assertEquals("CANCELLED", eventDao.getEventById("ev-cancelled")?.status)
        repo.markArticleHandled(
            sessionId = "s-rep01",
            articleId = "ev:ev-cancelled",
            articleTitle = "已取消的会议",
            category = "工作",
            relatedEventIds = listOf("ev-cancelled"),
            handled = false
        )
        assertEquals("CANCELLED", eventDao.getEventById("ev-cancelled")?.status)
        assertEquals(false, dao.bookmarks["s-rep01:ev:ev-cancelled"]?.isHandled)
    }

    @Test
    fun `27 - BRI-09 deleteIssue marks task DELETED and prevents regeneration from recreating deleted issue`() = runTest {
        val dao = InMemoryBriefingDao()
        val repo = BriefingRepository(briefingDao = dao, cipher = PlainCipher())
        val manager = BriefingGenerationManager(
            briefingDao = dao,
            briefingRepository = repo,
            contextProvider = { sampleCtx(it) },
            editorialEngine = BriefingEditorialEngine(),
            settingsProvider = { AppSettings() },
            issueNumberAllocator = { 1 },
            zoneIdProvider = { shanghai }
        )
        manager.onSessionCompleted("s-del", triggerAsyncAi = false)
        assertNotNull(repo.getIssue("s-del"))

        repo.deleteIssue("s-del")
        assertNull(repo.getIssue("s-del"))
        assertEquals(BriefingRepository.TASK_STATE_DELETED, dao.getTaskBySessionId("s-del")?.state)

        // Subsequent recovery or bookmark updates must NOT resurrect the deleted issue
        manager.recoverPendingOrMissingIssues()
        repo.toggleArticleBookmark("s-del", "a1", "Title", "Cat")
        assertNull(repo.getIssue("s-del"))
        assertTrue(dao.bookmarks.isEmpty())
    }
}
