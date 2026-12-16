package com.letmesleep.app.domain.analysis

import com.letmesleep.app.data.analysis.AnalysisPipelineExecutor
import com.letmesleep.app.data.analysis.AnalysisTriage
import com.letmesleep.app.data.analysis.MessageAnalysisDispatcher
import com.letmesleep.app.data.analysis.MessageAnalysisPipeline
import com.letmesleep.app.data.analysis.StaleAnalysisConflictException
import com.letmesleep.app.data.db.AnalysisTaskDao
import com.letmesleep.app.data.db.AnalysisTaskEntity
import com.letmesleep.app.data.db.ConversationEntity
import com.letmesleep.app.data.db.CoverageGapDao
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.EventDao
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.EventEvidenceEntity
import com.letmesleep.app.data.db.MessageEntity
import com.letmesleep.app.data.db.NotificationDao
import com.letmesleep.app.data.db.NotificationRecordEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.db.SenderAliasEntity
import com.letmesleep.app.data.db.SourcePolicyDao
import com.letmesleep.app.data.db.SourcePolicyEntity
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.policy.PolicyResolver
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.domain.scheduling.WakeTimeCalculator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class Batch4PipelineAndContextRegressionTest {

    @Test
    fun `ContextWindowBuilder sorts chronologically and reserves pinned anchor slots`() {
        val pinned = listOf(
            ContextMessageSnippet("p1", "班长", "第一条重要通知：明天早八考试", "2026-12-16T00:05:00+08:00")
        )
        // Batch is out-of-order and bigger than maxMessages = 4
        val batch = (1..6).reversed().map { idx ->
            ContextMessageSnippet("b$idx", "同学", "群聊刷屏消息 $idx", "2026-12-16T01:0${idx}:00+08:00")
        }
        val window = ContextWindowBuilder.build(
            pinnedEvidenceMessages = pinned,
            batchMessages = batch,
            recentMessages = emptyList(),
            maxMessages = 4,
            maxTotalChars = 3_000
        )

        assertEquals(4, window.size)
        assertTrue("Pinned message must be preserved even when batch exceeds maxMessages", window.any { it.messageId == "p1" })
        // Verify strict chronological order (oldest first)
        val times = window.map { OffsetDateTime.parse(it.receivedAtIso).toInstant().toEpochMilli() }
        assertEquals(times.sorted(), times)
    }

    @Test
    fun `LocalFallbackAnalyzer uses batch messages and does not re-trigger on stale historical urgent message`() {
        val analyzer = LocalFallbackAnalyzer()
        val req = EventAnalysisRequest(
            requestId = "req-1",
            sessionId = "s-1",
            eventId = "e-1",
            eventRevision = 1,
            currentTimeIso = "2026-12-16T02:00:00+08:00",
            zoneId = "Asia/Shanghai",
            restMode = RestMode.NIGHT,
            plannedEndTimeIso = "2026-12-16T08:00:00+08:00",
            appliedStrategy = PolicyStrategy.SMART,
            conversationLabel = "测试群",
            messages = listOf(
                ContextMessageSnippet("m-old", "运维", "旧消息：服务器告警，立刻处理", "2026-12-16T01:00:00+08:00"),
                ContextMessageSnippet("m-new", "同学", "大家早点睡，晚安", "2026-12-16T02:00:00+08:00")
            ),
            userProfile = UserProfileContext(aliases = "小明"),
            watchIntent = "等服务器通知",
            batchMessageIds = setOf("m-new")
        )
        val res = analyzer.analyze(req, "offline")
        assertEquals(EventRisk.LOW, res.risk)
        assertEquals(EventUrgency.CAN_WAIT, res.urgency)
    }

    @Test
    fun `EventAggregationEngine NEVER_WAKE matches active event to cancel and ALWAYS_WAKE wakes despite cancel word`() = runTest {
        val now = OffsetDateTime.parse("2026-12-16T02:00:00+08:00")
        val wakeCalc = WakeTimeCalculator(Clock.fixed(now.toInstant(), ZoneOffset.ofHours(8)))
        val engine = EventAggregationEngine(
            aiProvider = object : AiProvider {
                override suspend fun analyze(request: EventAnalysisRequest) = AiCallResult.Failure("unused")
                override suspend fun testConnection() = Result.success("ok")
            },
            wakeTimeCalculator = wakeCalc
        )
        val activeEv = ActiveEventSummary(
            eventId = "ev-lab",
            title = "实验室集合",
            status = "OPEN",
            risk = "HIGH",
            completionDeadlineAt = "2026-12-16T07:00:00+08:00",
            reason = "实验室明早集合"
        )
        val neverOut = engine.evaluate(
            request = EventAnalysisRequest(
                requestId = "r1",
                sessionId = "s1",
                eventId = "new-1",
                eventRevision = 1,
                currentTimeIso = now.toString(),
                zoneId = "Asia/Shanghai",
                restMode = RestMode.NIGHT,
                plannedEndTimeIso = "2026-12-16T08:00:00+08:00",
                appliedStrategy = PolicyStrategy.NEVER_WAKE,
                conversationLabel = "实验室群",
                messages = listOf(ContextMessageSnippet("m1", "班长", "实验室集合已改期", now.toString())),
                activeEvents = listOf(activeEv)
            ),
            currentRevisionProvider = { 1 },
            priorRisk = EventRisk.HIGH,
            reliableNormalWakeAt = now.plusHours(6).toInstant(),
            wakeConfig = WakeCalculationConfig(15, 15)
        )
        assertEquals("ev-lab", neverOut.matchedTargetEventId)
        assertEquals(EventStatus.CANCELLED, neverOut.decision.eventStatus)
        assertEquals(WakeAction.IGNORE_TO_SUMMARY, neverOut.wakeResult?.action)

        val alwaysOut = engine.evaluate(
            request = EventAnalysisRequest(
                requestId = "r2",
                sessionId = "s1",
                eventId = "new-2",
                eventRevision = 1,
                currentTimeIso = now.toString(),
                zoneId = "Asia/Shanghai",
                restMode = RestMode.NIGHT,
                plannedEndTimeIso = "2026-12-16T08:00:00+08:00",
                appliedStrategy = PolicyStrategy.ALWAYS_WAKE,
                conversationLabel = "家人",
                messages = listOf(ContextMessageSnippet("m2", "妈妈", "实验室的事情算了取消吧，先接电话", now.toString())),
                activeEvents = listOf(activeEv)
            ),
            currentRevisionProvider = { 1 },
            priorRisk = EventRisk.HIGH,
            reliableNormalWakeAt = now.plusHours(6).toInstant(),
            wakeConfig = WakeCalculationConfig(15, 15)
        )
        assertEquals(WakeAction.WAKE_IMMEDIATE, alwaysOut.wakeResult?.action)
        assertEquals(TriState.YES, alwaysOut.decision.requiresUser)
    }

    @Test
    fun `dispatcher retries bounded stale conflicts and records CoverageGap when exhausted`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val nowMs = System.currentTimeMillis()
            val tasks = Collections.synchronizedMap(linkedMapOf<String, AnalysisTaskEntity>())
            tasks["m-stale"] = AnalysisTaskEntity(
                messageId = "m-stale",
                sessionId = "s1",
                conversationId = "c1",
                state = MessageAnalysisDispatcher.STATE_PENDING,
                attempts = 0,
                priority = 0,
                createdAtMillis = nowMs,
                updatedAtMillis = nowMs
            )
            val taskDao = object : AnalysisTaskDao {
                override suspend fun insertIfAbsent(task: AnalysisTaskEntity) = 1L
                override suspend fun getByMessageId(messageId: String) = tasks[messageId]
                override suspend fun getRecoverableTasks(limit: Int) = emptyList<AnalysisTaskEntity>()
                override suspend fun getDuePendingTasks(nowMillis: Long, limit: Int) =
                    tasks.values.filter { it.state == MessageAnalysisDispatcher.STATE_PENDING && (it.nextRetryAtMillis == null || it.nextRetryAtMillis <= nowMillis) }
                override suspend fun getNextRetryTimeMillis() = tasks.values.filter { it.state == MessageAnalysisDispatcher.STATE_PENDING }.mapNotNull { it.nextRetryAtMillis }.minOrNull()
                override suspend fun countPendingTasks() = tasks.values.count { it.state == MessageAnalysisDispatcher.STATE_PENDING }
                override suspend fun claimPendingTask(messageId: String, nowMillis: Long): Int {
                    val t = tasks[messageId] ?: return 0
                    if (t.state == MessageAnalysisDispatcher.STATE_PENDING) {
                        tasks[messageId] = t.copy(state = MessageAnalysisDispatcher.STATE_RUNNING, updatedAtMillis = nowMillis)
                        return 1
                    }
                    return 0
                }
                override suspend fun getPendingForConversation(conversationId: String) =
                    tasks.values.filter { it.conversationId == conversationId && it.state == MessageAnalysisDispatcher.STATE_PENDING }
                override suspend fun getPendingForSessionConversation(sessionId: String?, conversationId: String) = getPendingForConversation(conversationId)
                override suspend fun updateStatus(messageId: String, state: String, attempts: Int, lastError: String?, updatedAtMillis: Long) = Unit
                override suspend fun updateTaskState(messageId: String, state: String, attempts: Int, lastError: String?, nextRetryAtMillis: Long?, mergedIntoMessageId: String?, updatedAtMillis: Long) {
                    tasks[messageId]?.let { tasks[messageId] = it.copy(state = state, attempts = attempts, lastError = lastError, nextRetryAtMillis = nextRetryAtMillis, mergedIntoMessageId = mergedIntoMessageId, updatedAtMillis = updatedAtMillis) }
                }
                override suspend fun expireTasksForSession(sessionId: String, reason: String, updatedAtMillis: Long) = Unit
                override fun observePendingCountForSession(sessionId: String): Flow<Int> = flowOf(0)
                override fun observeFailedCountForSession(sessionId: String): Flow<Int> = flowOf(0)
                override suspend fun countIncompleteTasksForSession(sessionId: String): Int = 0
                override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
                override suspend fun deleteAll() = Unit
            }
            val gaps = Collections.synchronizedList(mutableListOf<CoverageGapEntity>())
            val gapDao = object : CoverageGapDao {
                override suspend fun insert(gap: CoverageGapEntity) { gaps.add(gap) }
                override fun observeRecent() = flowOf(gaps.toList())
                override fun observeUnresolved() = flowOf(gaps.toList())
                override fun observeForSession(sessionId: String) = flowOf(gaps.toList())
                override suspend fun getForSessionSync(sessionId: String) = gaps.toList()
                override suspend fun countGapsSince(sinceMillis: Long) = gaps.size
                override suspend fun closeOpenGaps(endAtMillis: Long) = Unit
                override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
                override suspend fun deleteAll() { gaps.clear() }
            }
            val aiCalls = AtomicInteger(0)
            val dispatcher = MessageAnalysisDispatcher(
                executor = object : AnalysisPipelineExecutor {
                    override suspend fun triageMessage(messageId: String) = AnalysisTriage(messageId, "c1", PolicyStrategy.SMART, sessionId = "s1")
                    override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                    override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                        aiCalls.incrementAndGet()
                        throw StaleAnalysisConflictException("conflict")
                    }
                },
                maxConcurrentAiCalls = 1,
                scope = scope,
                analysisTaskDao = taskDao,
                coverageGapDao = gapDao
            )
            dispatcher.enqueue("m-stale")
            val deadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline && tasks["m-stale"]?.state != MessageAnalysisDispatcher.STATE_FAILED) {
                delay(30)
            }
            assertEquals(MessageAnalysisDispatcher.STATE_FAILED, tasks["m-stale"]?.state)
            assertEquals(3, aiCalls.get())
            assertEquals(1, gaps.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `pipeline atomically enforces maxAiCallsPerSession across concurrent calls and saves DEADLINE evidence`() = runBlocking {
        val sessionState = Collections.synchronizedList(
            mutableListOf(RestSessionEntity("s1", "NIGHT", "SHADOW", 1_000L, 90_000L, null, "ACTIVE", "{}", "HEALTHY"))
        )
        val notifDao = object : NotificationDao {
            val msgs = linkedMapOf(
                "m1" to MessageEntity("m1", "s1", "r1", "c1", null, "班长", "明早7点前交作业", "FULL", 2_000L, "fp1"),
                "m2" to MessageEntity("m2", "s1", "r2", "c1", null, "老师", "请在明天8点前提交", "FULL", 3_000L, "fp2"),
                "m3" to MessageEntity("m3", "s1", "r3", "c1", null, "助教", "顺便带好表格", "FULL", 4_000L, "fp3")
            )
            val conv = ConversationEntity("c1", "WECHAT", "k1", "GROUP", "课程群", "INFERRED")
            override suspend fun insertRecord(record: NotificationRecordEntity) = Unit
            override fun observeRecentRecords() = flowOf(emptyList<NotificationRecordEntity>())
            override suspend fun insertConversationIfAbsent(conversation: ConversationEntity) = 1L
            override suspend fun findConversation(app: String, key: String) = conv
            override suspend fun findConfirmedConversationByLabel(app: String, displayName: String) = null
            override suspend fun updateConversationType(conversationId: String, type: String, confidence: String) = Unit
            override suspend fun getConversationById(id: String) = conv
            override fun observeConversations() = flowOf(listOf(conv))
            override suspend fun getAllConversationsSync() = listOf(conv)
            override suspend fun insertSenderAliasIfAbsent(alias: SenderAliasEntity) = 1L
            override suspend fun findSenderAlias(conversationId: String, senderKey: String) = null
            override suspend fun getSenderAliasById(id: String) = null
            override fun observeSenderAliases() = flowOf(emptyList<SenderAliasEntity>())
            override suspend fun confirmSenderAlias(senderId: String) = Unit
            override suspend fun existsRecentFingerprint(fingerprint: String, sinceMillis: Long) = false
            override suspend fun insertMessage(message: MessageEntity) = Unit
            override suspend fun getMessageById(id: String) = msgs[id]
            override fun observeRecentMessages() = flowOf(msgs.values.toList())
            override fun observeMessagesForSession(sessionId: String) = flowOf(msgs.values.toList())
            override suspend fun getMessagesForSessionSync(sessionId: String) = msgs.values.toList()
            override suspend fun getRecentMessagesForConversation(conversationId: String) = msgs.values.toList()
            override suspend fun getRecentMessagesForConversationSince(conversationId: String, sinceMillis: Long) = msgs.values.toList()
            override suspend fun getMessagesForConversationSince(conversationId: String, sinceMillis: Long, limit: Int) = emptyList<MessageEntity>()
            override suspend fun getMessagesByIds(ids: List<String>) = ids.mapNotNull { msgs[it] }
            override suspend fun getMessagesSince(sinceMillis: Long, limit: Int) = msgs.values.toList()
            override suspend fun countMessagesSince(sinceMillis: Long) = msgs.size
            override suspend fun deleteMessagesOlderThan(cutoffMillis: Long) = Unit
            override suspend fun deleteRecordsOlderThan(cutoffMillis: Long) = Unit
            override suspend fun deleteAllMessages() = Unit
            override suspend fun deleteAllRecords() = Unit
            override suspend fun deleteAllSenders() = Unit
            override suspend fun deleteOrphanSenders() = Unit
            override suspend fun deleteOrphanConversations() = Unit
            override suspend fun deleteAllConversations() = Unit
        }
        val sessionDao = object : RestSessionDao {
            override suspend fun upsert(session: RestSessionEntity) = Unit
            override fun observeActiveSession() = flowOf(sessionState[0])
            override suspend fun getActiveSession() = sessionState[0]
            override suspend fun getNonTerminalSession() = sessionState[0]
            override suspend fun updatePlannedEndIfActive(sessionId: String, newEndMillis: Long) = 0
            override fun observeLatestSession() = flowOf(sessionState[0])
            override fun observeRecentSessions(limit: Int) = flowOf(listOf(sessionState[0]))
            override suspend fun getById(id: String) = sessionState[0]
            override suspend fun getSessionsSince(sinceMillis: Long) = listOf(sessionState[0])
            override suspend fun getLastEndedSession(): RestSessionEntity? = null
            override suspend fun getRecentEndedSessions(limit: Int) = emptyList<RestSessionEntity>()
            override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
            override suspend fun deleteAll() = Unit
            override suspend fun tryReserveAiCallBudget(sessionId: String, maxCalls: Int): Int =
                synchronized(sessionState) {
                    val cur = sessionState[0]
                    if (cur.aiRequestCount < maxCalls) {
                        sessionState[0] = cur.copy(aiRequestCount = cur.aiRequestCount + 1)
                        1
                    } else 0
                }
            override suspend fun recordAiCallOutcome(sessionId: String, requests: Int, successes: Int, failures: Int, timeouts: Int, retries: Int, fallbacks: Int, promptTokens: Int?, completionTokens: Int?, totalTokens: Int?) = Unit
        }
        val evidences = Collections.synchronizedList(mutableListOf<EventEvidenceEntity>())
        val eventDao = object : EventDao {
            val events = Collections.synchronizedMap(linkedMapOf<String, EventEntity>())
            override suspend fun upsertEvent(event: EventEntity) { events[event.id] = event }
            override suspend fun insertEvidence(evidence: EventEvidenceEntity) { evidences.add(evidence) }
            override suspend fun insertDecisionLog(log: DecisionLogEntity) = Unit
            override suspend fun findActiveEventForConversation(conversationId: String): EventEntity? = null
            override suspend fun findActiveEventForSessionConversation(sessionId: String, conversationId: String): EventEntity? = null
            override suspend fun findActiveEventsForSessionConversation(sessionId: String, conversationId: String) = emptyList<EventEntity>()
            override suspend fun getEventById(id: String) = events[id]
            override suspend fun updateEventStatus(eventId: String, status: String, updatedAtMillis: Long) = Unit
            override suspend fun getEvidencesForEvents(eventIds: List<String>) = evidences.toList()
            override suspend fun getEvidenceMessagesForEvent(eventId: String) = emptyList<MessageEntity>()
            override fun observeEventsForSession(sessionId: String) = flowOf(events.values.toList())
            override suspend fun getEventsForSessionSync(sessionId: String) = events.values.toList()
            override suspend fun getEventsSince(sinceMillis: Long, limit: Int) = events.values.toList()
            override fun observeRecentEvents() = flowOf(events.values.toList())
            override fun observeRecentDecisions() = flowOf(emptyList<DecisionLogEntity>())
            override fun observeDecisionsForSession(sessionId: String) = flowOf(emptyList<DecisionLogEntity>())
            override suspend fun getDecisionsForSessionSync(sessionId: String) = emptyList<DecisionLogEntity>()
            override suspend fun getDecisionsSince(sinceMillis: Long) = emptyList<DecisionLogEntity>()
            override suspend fun deleteDecisionsOlderThan(cutoffMillis: Long) = Unit
            override suspend fun deleteEventsOlderThan(cutoffMillis: Long) = Unit
            override suspend fun deleteAllDecisions() = Unit
            override suspend fun deleteAllEvidences() = Unit
            override suspend fun deleteAllEvents() = Unit
        }
        val providerCalls = AtomicInteger(0)
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = object : SourcePolicyDao {
                override suspend fun upsert(policy: SourcePolicyEntity) = Unit
                override fun observeAll() = flowOf(emptyList<SourcePolicyEntity>())
                override suspend fun getAllEnabled() = emptyList<SourcePolicyEntity>()
                override suspend fun setEnabled(id: String, enabled: Boolean, updatedAtMillis: Long) = Unit
                override suspend fun deleteById(id: String) = Unit
                override suspend fun deleteAll() = Unit
            },
            eventDao = eventDao,
            cipher = object : TextCipher {
                override fun encrypt(plainText: String) = plainText
                override fun decrypt(cipherText: String) = cipherText
            },
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(object : AiProvider {
                override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                    val idx = providerCalls.incrementAndGet()
                    if (idx == 1) {
                        firstEntered.complete(Unit)
                        releaseFirst.await()
                    }
                    val targetId = request.messages.last().messageId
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
                            completionDeadlineAt = "2026-12-16T07:00:00+08:00",
                            evidenceIds = listOf(targetId),
                            deadlineEvidenceIds = listOf(targetId),
                            reason = "要求提交作业"
                        ),
                        "mock-gpt"
                    )
                }
                override suspend fun testConnection() = Result.success("ok")
            }),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true, maxAiCallsPerSession = 2) }
        )

        val d1 = async(Dispatchers.Default) { pipeline.processNewMessage("m1") }
        firstEntered.await()
        val d2 = async(Dispatchers.Default) { pipeline.processNewMessage("m2") }
        val d3 = async(Dispatchers.Default) { pipeline.processNewMessage("m3") }
        delay(50)
        releaseFirst.complete(Unit)
        awaitAll(d1, d2, d3)

        assertEquals(2, providerCalls.get())
        assertEquals(2, sessionState[0].aiRequestCount)
        assertTrue(evidences.any { it.relationType == "DEADLINE" })
    }
}
