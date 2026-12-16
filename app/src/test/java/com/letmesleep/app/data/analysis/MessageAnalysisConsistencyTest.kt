package com.letmesleep.app.data.analysis

import com.letmesleep.app.data.alarm.OutboxProcessor
import com.letmesleep.app.data.alarm.ScheduleResult
import com.letmesleep.app.data.alarm.WakeScheduler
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
import com.letmesleep.app.data.db.OutboxOperationEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.db.SenderAliasEntity
import com.letmesleep.app.data.db.SourcePolicyDao
import com.letmesleep.app.data.db.SourcePolicyEntity
import com.letmesleep.app.data.db.WakePlanDao
import com.letmesleep.app.data.db.WakePlanEntity
import com.letmesleep.app.data.dnd.DndController
import com.letmesleep.app.data.dnd.DndResult
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.session.RestSessionManager
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.analysis.AiCallResult
import com.letmesleep.app.domain.analysis.AiDecisionResponse
import com.letmesleep.app.domain.analysis.AiProvider
import com.letmesleep.app.domain.analysis.EventAnalysisRequest
import com.letmesleep.app.domain.analysis.EventAggregationEngine
import com.letmesleep.app.domain.analysis.EventRisk
import com.letmesleep.app.domain.analysis.EventStatus
import com.letmesleep.app.domain.analysis.EventUrgency
import com.letmesleep.app.domain.analysis.TriState
import com.letmesleep.app.domain.model.AppDndRuleStatus
import com.letmesleep.app.domain.policy.PolicyResolver
import com.letmesleep.app.domain.scheduling.WakeAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneOffset

class MessageAnalysisConsistencyTest {

    private class PlainCipher : TextCipher {
        override fun encrypt(plainText: String): String = plainText
        override fun decrypt(cipherText: String): String? = cipherText
    }

    private class InMemoryNotificationDao : NotificationDao {
        val conversations = linkedMapOf<String, ConversationEntity>()
        val messages = linkedMapOf<String, MessageEntity>()
        override suspend fun insertRecord(record: NotificationRecordEntity) = Unit
        override fun observeRecentRecords(): Flow<List<NotificationRecordEntity>> = flowOf(emptyList())
        override suspend fun insertConversationIfAbsent(conversation: ConversationEntity): Long {
            conversations.putIfAbsent(conversation.id, conversation)
            return 1L
        }
        override suspend fun findConversation(app: String, key: String) = conversations.values.firstOrNull { it.app == app && it.conversationKey == key }
        override suspend fun findConfirmedConversationByLabel(app: String, displayName: String) = null
        override suspend fun updateConversationType(conversationId: String, type: String, confidence: String) = Unit
        override suspend fun getConversationById(id: String) = conversations[id]
        override fun observeConversations(): Flow<List<ConversationEntity>> = flowOf(conversations.values.toList())
        override suspend fun getAllConversationsSync(): List<ConversationEntity> = conversations.values.toList()
        override suspend fun insertSenderAliasIfAbsent(alias: SenderAliasEntity) = 1L
        override suspend fun findSenderAlias(conversationId: String, senderKey: String) = null
        override suspend fun getSenderAliasById(id: String) = null
        override fun observeSenderAliases(): Flow<List<SenderAliasEntity>> = flowOf(emptyList())
        override suspend fun confirmSenderAlias(senderId: String) = Unit
        override suspend fun existsRecentFingerprint(fingerprint: String, sinceMillis: Long) = false
        override suspend fun insertMessage(message: MessageEntity) { messages[message.id] = message }
        override suspend fun getMessageById(id: String) = messages[id]
        override fun observeRecentMessages(): Flow<List<MessageEntity>> = flowOf(messages.values.toList())
        override fun observeMessagesForSession(sessionId: String): Flow<List<MessageEntity>> = flowOf(messages.values.filter { it.sessionId == sessionId })
        override suspend fun getMessagesForSessionSync(sessionId: String): List<MessageEntity> = messages.values.filter { it.sessionId == sessionId }
        override suspend fun getRecentMessagesForConversation(conversationId: String) = messages.values.filter { it.conversationId == conversationId }
        override suspend fun getRecentMessagesForConversationSince(conversationId: String, sinceMillis: Long) =
            messages.values.filter { it.conversationId == conversationId && it.receivedAtMillis >= sinceMillis }
        override suspend fun getMessagesForConversationSince(conversationId: String, sinceMillis: Long, limit: Int) =
            messages.values.filter { it.conversationId == conversationId && it.receivedAtMillis >= sinceMillis }.take(limit)
        override suspend fun getMessagesByIds(ids: List<String>) = ids.mapNotNull { messages[it] }
        override suspend fun getMessagesSince(sinceMillis: Long, limit: Int) =
            messages.values.filter { it.receivedAtMillis >= sinceMillis }.take(limit)
        override suspend fun countMessagesSince(sinceMillis: Long) = messages.size
        override suspend fun deleteMessagesOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteRecordsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAllMessages() { messages.clear() }
        override suspend fun deleteAllRecords() = Unit
        override suspend fun deleteAllSenders() = Unit
        override suspend fun deleteOrphanSenders() = Unit
        override suspend fun deleteOrphanConversations() = Unit
        override suspend fun deleteAllConversations() { conversations.clear() }
    }

    private class InMemoryRestSessionDao(var session: RestSessionEntity?) : RestSessionDao {
        override suspend fun upsert(session: RestSessionEntity) { this.session = session }
        override fun observeActiveSession(): Flow<RestSessionEntity?> = flowOf(session)
        override suspend fun getActiveSession(): RestSessionEntity? =
            session?.takeIf { it.state in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING") }
        override suspend fun getNonTerminalSession(): RestSessionEntity? =
            session?.takeIf { it.state in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING", "ENDING") }
        override suspend fun updatePlannedEndIfActive(sessionId: String, newEndMillis: Long): Int {
            val s = session ?: return 0
            if (s.id == sessionId && s.state == "ACTIVE") {
                session = s.copy(plannedEndAtMillis = newEndMillis)
                return 1
            }
            return 0
        }
        override fun observeLatestSession(): Flow<RestSessionEntity?> = flowOf(session)
        override fun observeRecentSessions(limit: Int): Flow<List<RestSessionEntity>> = flowOf(listOfNotNull(session))
        override suspend fun getById(id: String): RestSessionEntity? = session?.takeIf { it.id == id }
        override suspend fun getSessionsSince(sinceMillis: Long): List<RestSessionEntity> = listOfNotNull(session)
        override suspend fun getLastEndedSession(): RestSessionEntity? = null
        override suspend fun getRecentEndedSessions(limit: Int): List<RestSessionEntity> = emptyList()
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { session = null }
        override suspend fun tryReserveAiCallBudget(sessionId: String, maxCalls: Int): Int {
            val s = session ?: return 0
            if (s.id != sessionId || s.aiRequestCount >= maxCalls) return 0
            session = s.copy(aiRequestCount = s.aiRequestCount + 1)
            return 1
        }
        override suspend fun recordAiCallOutcome(sessionId: String, requests: Int, successes: Int, failures: Int, timeouts: Int, retries: Int, fallbacks: Int, promptTokens: Int?, completionTokens: Int?, totalTokens: Int?) {
            val s = session ?: return
            if (s.id == sessionId) {
                session = s.copy(aiRequestCount = s.aiRequestCount + requests)
            }
        }
    }

    private class InMemorySourcePolicyDao : SourcePolicyDao {
        val rules = linkedMapOf<String, SourcePolicyEntity>()
        override suspend fun upsert(policy: SourcePolicyEntity) { rules[policy.id] = policy }
        override fun observeAll(): Flow<List<SourcePolicyEntity>> = flowOf(rules.values.toList())
        override suspend fun getAllEnabled(): List<SourcePolicyEntity> = rules.values.filter { it.enabled }
        override suspend fun setEnabled(id: String, enabled: Boolean, updatedAtMillis: Long) = Unit
        override suspend fun deleteById(id: String) { rules.remove(id) }
        override suspend fun deleteAll() { rules.clear() }
    }

    private class InMemoryEventDao : EventDao {
        val events = linkedMapOf<String, EventEntity>()
        val evidences = mutableListOf<EventEvidenceEntity>()
        val logs = mutableListOf<DecisionLogEntity>()
        override suspend fun upsertEvent(event: EventEntity) { events[event.id] = event }
        override suspend fun insertEvidence(evidence: EventEvidenceEntity) { evidences.add(evidence) }
        override suspend fun insertDecisionLog(log: DecisionLogEntity) { logs.add(log) }
        override suspend fun findActiveEventForConversation(conversationId: String) = events.values.lastOrNull { it.conversationId == conversationId && it.status in setOf("OPEN", "UPDATED") }
        override suspend fun findActiveEventForSessionConversation(sessionId: String, conversationId: String) =
            events.values.lastOrNull { it.sessionId == sessionId && it.conversationId == conversationId && it.status in setOf("OPEN", "UPDATED") }
        override suspend fun findActiveEventsForSessionConversation(sessionId: String, conversationId: String) =
            events.values.filter { it.sessionId == sessionId && it.conversationId == conversationId && it.status in setOf("OPEN", "UPDATED") }
        override suspend fun getEventById(id: String) = events[id]
        override suspend fun updateEventStatus(eventId: String, status: String, updatedAtMillis: Long) = Unit
        override suspend fun getEvidencesForEvents(eventIds: List<String>) = evidences.filter { it.eventId in eventIds }
        override suspend fun getEvidenceMessagesForEvent(eventId: String) = emptyList<MessageEntity>()
        override fun observeEventsForSession(sessionId: String): Flow<List<EventEntity>> = flowOf(events.values.toList())
        override suspend fun getEventsForSessionSync(sessionId: String): List<EventEntity> = events.values.filter { it.sessionId == sessionId }
        override suspend fun getEventsSince(sinceMillis: Long, limit: Int): List<EventEntity> = events.values.filter { it.updatedAtMillis >= sinceMillis }.take(limit)
        override fun observeRecentEvents(): Flow<List<EventEntity>> = flowOf(events.values.toList())
        override fun observeRecentDecisions(): Flow<List<DecisionLogEntity>> = flowOf(logs)
        override fun observeDecisionsForSession(sessionId: String): Flow<List<DecisionLogEntity>> = flowOf(logs)
        override suspend fun getDecisionsForSessionSync(sessionId: String): List<DecisionLogEntity> = logs.filter { it.sessionId == sessionId }
        override suspend fun getDecisionsSince(sinceMillis: Long) = logs
        override suspend fun deleteDecisionsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteEventsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAllDecisions() { logs.clear() }
        override suspend fun deleteAllEvidences() { evidences.clear() }
        override suspend fun deleteAllEvents() { events.clear() }
    }

    private fun baseSession(guardMode: String = "REAL") = RestSessionEntity(
        id = "s1",
        mode = "NIGHT",
        guardMode = guardMode,
        startAtMillis = 1_000L,
        plannedEndAtMillis = System.currentTimeMillis() + 8 * 3600_000L,
        actualEndAtMillis = null,
        state = "ACTIVE",
        policySnapshotJson = "{}",
        health = "HEALTHY"
    )

    private fun seedMessage(
        notifDao: InMemoryNotificationDao,
        msgId: String,
        content: String,
        receivedAt: Long = 2_000L
    ) {
        notifDao.conversations["conv-1"] = ConversationEntity("conv-1", "WECHAT", "group-1", "GROUP", "课程群", "INFERRED")
        notifDao.messages[msgId] = MessageEntity(
            id = msgId,
            sessionId = "s1",
            notificationRecordId = "rec-$msgId",
            conversationId = "conv-1",
            senderId = null,
            senderLabel = "老师",
            contentEncrypted = content,
            visibility = "FULL",
            receivedAtMillis = receivedAt,
            fingerprint = "fp-$msgId"
        )
    }

    @Test
    fun `ending session before AI returns discards result and never triggers wake`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession())
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()
        seedMessage(notifDao, "m1", "紧急开会")
        var wakeTriggered = false

        val aiProvider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                sessionDao.session = sessionDao.session?.copy(state = "COMPLETED")
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = TriState.YES,
                        risk = EventRisk.HIGH,
                        urgency = EventUrgency.IMMEDIATE,
                        eventStatus = EventStatus.OPEN,
                        evidenceIds = listOf("m1"),
                        reason = "紧急"
                    ),
                    "fake"
                )
            }
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(aiProvider),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) },
            onWakeActionReady = { _, _, _, _, _, _, _, _, _ -> wakeTriggered = true }
        )

        pipeline.processNewMessage("m1")
        assertTrue(eventDao.events.isEmpty())
        assertFalse(wakeTriggered)
    }

    @Test
    fun `clearing messages before AI returns aborts without creating events or alarms`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession())
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()
        seedMessage(notifDao, "m1", "立即处理")
        var wakeTriggered = false

        val aiProvider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                notifDao.deleteAllMessages()
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = TriState.YES,
                        risk = EventRisk.HIGH,
                        urgency = EventUrgency.IMMEDIATE,
                        eventStatus = EventStatus.OPEN,
                        evidenceIds = listOf("m1"),
                        reason = "立即"
                    ),
                    "fake"
                )
            }
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(aiProvider),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) },
            onWakeActionReady = { _, _, _, _, _, _, _, _, _ -> wakeTriggered = true }
        )

        pipeline.processNewMessage("m1")
        assertTrue(eventDao.events.isEmpty())
        assertFalse(wakeTriggered)
    }

    @Test
    fun `rescheduling same event twice increments revision and keeps latest deadline`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession())
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()
        val wakeRevisions = mutableListOf<Int>()

        val deadline1 = OffsetDateTime.now(ZoneOffset.UTC).plusHours(2).toString()
        val deadline2 = OffsetDateTime.now(ZoneOffset.UTC).plusHours(4).toString()

        val aiProvider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                val existingId = request.activeEvents.firstOrNull()?.eventId
                val dl = if (existingId == null) deadline1 else deadline2
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = TriState.YES,
                        risk = EventRisk.HIGH,
                        urgency = EventUrgency.TIME_BOUND,
                        eventStatus = if (existingId == null) EventStatus.OPEN else EventStatus.UPDATED,
                        completionDeadlineAt = dl,
                        evidenceIds = listOf(request.messages.last().messageId),
                        deadlineEvidenceIds = listOf(request.messages.last().messageId),
                        reason = "实验报告截止更新",
                        matchedEventId = existingId,
                        eventTitle = "实验报告"
                    ),
                    "fake"
                )
            }
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(aiProvider),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) },
            onWakeActionReady = { _, _, _, rev, _, _, _, _, _ -> wakeRevisions.add(rev) }
        )

        seedMessage(notifDao, "m1", "实验报告2小时后交", 2_000L)
        pipeline.processNewMessage("m1")
        seedMessage(notifDao, "m2", "实验报告改期到4小时后交", 3_000L)
        pipeline.processNewMessage("m2")

        assertEquals(1, eventDao.events.size)
        val ev = eventDao.events.values.first()
        assertEquals(2, ev.revision)
        assertEquals(deadline2, ev.completionDeadlineAtIso)
        assertEquals(listOf(1, 2), wakeRevisions)
    }

    @Test
    fun `three distinct matters in same group chat are tracked separately and cancelling A preserves B`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession())
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()

        val aiProvider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                val content = request.messages.last().content
                val (title, status, matchId) = when {
                    content.contains("取消") -> Triple("作业A", EventStatus.CANCELLED, request.activeEvents.firstOrNull { it.title.contains("作业A") }?.eventId)
                    content.contains("B") -> Triple("实验B", EventStatus.OPEN, null)
                    content.contains("C") -> Triple("点名C", EventStatus.OPEN, null)
                    else -> Triple("作业A", EventStatus.OPEN, null)
                }
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = if (status == EventStatus.CANCELLED) TriState.NO else TriState.YES,
                        risk = EventRisk.MEDIUM,
                        urgency = EventUrgency.TIME_BOUND,
                        eventStatus = status,
                        evidenceIds = listOf(request.messages.last().messageId),
                        resolutionEvidenceIds = if (status == EventStatus.CANCELLED) listOf(request.messages.last().messageId) else emptyList(),
                        reason = title,
                        matchedEventId = matchId,
                        eventTitle = title
                    ),
                    "fake"
                )
            }
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(aiProvider),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) }
        )

        seedMessage(notifDao, "mA", "作业A明早交", 1_000L)
        pipeline.processNewMessage("mA")
        seedMessage(notifDao, "mB", "实验B明早做", 2_000L)
        pipeline.processNewMessage("mB")
        seedMessage(notifDao, "mC", "点名C明早查", 3_000L)
        pipeline.processNewMessage("mC")

        assertEquals(3, eventDao.events.size)

        seedMessage(notifDao, "mA-cancel", "作业A取消了", 4_000L)
        pipeline.processNewMessage("mA-cancel")

        val evA = eventDao.events.values.first { it.title.contains("作业A") }
        val evB = eventDao.events.values.first { it.title.contains("实验B") }
        val evC = eventDao.events.values.first { it.title.contains("点名C") }
        assertEquals("CANCELLED", evA.status)
        assertEquals("OPEN", evB.status)
        assertEquals("OPEN", evC.status)
    }

    @Test
    fun `stale AI response arriving after newer revision is discarded`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession())
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()
        eventDao.events["ev-1"] = EventEntity(
            id = "ev-1",
            sessionId = "s1",
            conversationId = "conv-1",
            title = "课程群 · 作业",
            status = "OPEN",
            risk = "HIGH",
            urgency = "TIME_BOUND",
            completionDeadlineAtIso = null,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = null,
            revision = 1,
            requiresUser = "YES",
            reason = "原通知",
            updatedAtMillis = 1_000L
        )
        seedMessage(notifDao, "m1", "作业延期", 2_000L)

        val aiProvider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                // Simulate newer update already bumping revision to 2 in DB while AI was in flight
                eventDao.events["ev-1"] = eventDao.events["ev-1"]!!.copy(revision = 2, reason = "最新通知")
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = TriState.NO,
                        risk = EventRisk.LOW,
                        urgency = EventUrgency.CAN_WAIT,
                        eventStatus = EventStatus.OPEN,
                        evidenceIds = listOf("m1"),
                        reason = "旧响应",
                        matchedEventId = "ev-1"
                    ),
                    "fake"
                )
            }
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(aiProvider),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) }
        )

        pipeline.processNewMessage("m1")
        assertEquals(2, eventDao.events["ev-1"]?.revision)
        assertEquals("最新通知", eventDao.events["ev-1"]?.reason)
        assertEquals("STALE_DISCARDED", eventDao.logs.last().validationStatus)
    }

    @Test
    fun `hallucinated matchedEventId is rejected by DecisionValidator`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession())
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()
        seedMessage(notifDao, "m1", "普通消息", 2_000L)

        val aiProvider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = TriState.YES,
                        risk = EventRisk.HIGH,
                        urgency = EventUrgency.IMMEDIATE,
                        eventStatus = EventStatus.OPEN,
                        evidenceIds = listOf("m1"),
                        reason = "编造ID",
                        matchedEventId = "non-existent-event-id"
                    ),
                    "fake"
                )
            }
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(aiProvider),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) }
        )

        pipeline.processNewMessage("m1")
        assertEquals("INVALID_CROSS_FIELD", eventDao.logs.last().validationStatus)
    }

    @Test
    fun `policy changed to NEVER_WAKE mid-flight silences wake action`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession())
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()
        seedMessage(notifDao, "m1", "立刻看下群消息", 2_000L)
        var wakeTriggered = false

        val aiProvider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                policyDao.rules["p-mute"] = SourcePolicyEntity(
                    id = "p-mute",
                    scopeType = "CONVERSATION",
                    scopeId = "conv-1",
                    mode = "ALL",
                    strategy = "NEVER_WAKE",
                    enabled = true,
                    updatedAtMillis = 5_000L
                )
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = TriState.YES,
                        risk = EventRisk.CRITICAL,
                        urgency = EventUrgency.IMMEDIATE,
                        eventStatus = EventStatus.OPEN,
                        evidenceIds = listOf("m1"),
                        reason = "紧急"
                    ),
                    "fake"
                )
            }
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(aiProvider),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) },
            onWakeActionReady = { _, _, _, _, _, _, _, _, _ -> wakeTriggered = true }
        )

        pipeline.processNewMessage("m1")
        assertFalse(wakeTriggered)
        assertEquals("NO", eventDao.events.values.first().requiresUser)
    }

    @Test
    fun `ambiguous cancel does not cancel high risk event`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession(guardMode = "SHADOW"))
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()
        eventDao.events["ev-high"] = EventEntity(
            id = "ev-high",
            sessionId = "s1",
            conversationId = "conv-1",
            title = "课程群 · 紧急值班",
            status = "OPEN",
            risk = "HIGH",
            urgency = "IMMEDIATE",
            completionDeadlineAtIso = null,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = null,
            revision = 1,
            requiresUser = "YES",
            reason = "需要紧急处理",
            updatedAtMillis = 1_000L
        )
        seedMessage(notifDao, "m1", "好像不用了，别人搞定了", 2_000L)

        val aiProvider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = TriState.NO,
                        risk = EventRisk.LOW,
                        urgency = EventUrgency.CAN_WAIT,
                        eventStatus = EventStatus.CANCELLED,
                        confidence = 0.8,
                        evidenceIds = listOf("m1"),
                        resolutionEvidenceIds = listOf("m1"),
                        uncertainty = listOf("他人转述，未本人确认"),
                        reason = "他人称好像不用了",
                        matchedEventId = "ev-high"
                    ),
                    "fake"
                )
            }
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(aiProvider),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) }
        )

        pipeline.processNewMessage("m1")
        assertEquals("UPDATED", eventDao.events["ev-high"]?.status)
        assertTrue(eventDao.logs.last().action.startsWith("SHADOW_"))
    }

    private class LocalWakePlanDao : WakePlanDao {
        val plans = linkedMapOf<String, WakePlanEntity>()
        val outbox = linkedMapOf<String, OutboxOperationEntity>()
        override suspend fun upsertPlan(plan: WakePlanEntity) { plans[plan.id] = plan }
        override suspend fun upsertOutbox(op: OutboxOperationEntity) { outbox[op.id] = op }
        override suspend fun getPlanById(id: String) = plans[id]
        override suspend fun getActivePlansForEvent(eventId: String) =
            plans.values.filter { it.eventId == eventId && it.state in setOf("PENDING", "SCHEDULED", "FIRING") }
        override suspend fun getActivePlansForSession(sessionId: String) =
            plans.values.filter { it.sessionId == sessionId && it.state in setOf("PENDING", "SCHEDULED") }
        override suspend fun getFiringPlansForSession(sessionId: String) =
            plans.values.filter { it.sessionId == sessionId && it.state == "FIRING" }
        override suspend fun claimPlanForFiring(planId: String, expectedRevision: Int) = 0
        override suspend fun markPlanScheduledIfPending(planId: String, expectedRevision: Int): Int {
            val p = plans[planId] ?: return 0
            if (p.revision == expectedRevision && p.state == "PENDING") { plans[planId] = p.copy(state = "SCHEDULED"); return 1 }
            return 0
        }
        override suspend fun markPlanFailedIfPending(planId: String, expectedRevision: Int): Int {
            val p = plans[planId] ?: return 0
            if (p.revision == expectedRevision && p.state == "PENDING") { plans[planId] = p.copy(state = "FAILED"); return 1 }
            return 0
        }
        override suspend fun markPlanCancelledIfActive(planId: String): Int {
            val p = plans[planId] ?: return 0
            if (p.state in setOf("PENDING", "SCHEDULED", "FIRING")) { plans[planId] = p.copy(state = "CANCELLED"); return 1 }
            return 0
        }
        override suspend fun markPlanExpiredIfActive(planId: String): Int {
            val p = plans[planId] ?: return 0
            if (p.state in setOf("PENDING", "SCHEDULED", "FIRING")) { plans[planId] = p.copy(state = "EXPIRED"); return 1 }
            return 0
        }
        override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String) = false
        override fun observePendingOutboxCount() = flowOf(0)
        override fun observeActivePlans() = flowOf(plans.values.toList())
        override fun observePlansForSession(sessionId: String) = flowOf(plans.values.toList())
        override suspend fun getPlansForSessionSync(sessionId: String) = plans.values.toList()
        override suspend fun getPendingOutbox() = outbox.values.filter { it.state == "PENDING" }
        override suspend fun deleteExpiredOrTerminalPlans(cutoffMillis: Long) = Unit
        override suspend fun deleteCompletedOutbox(cutoffMillis: Long) = Unit
        override suspend fun deleteAllPlans() { plans.clear() }
        override suspend fun deleteAllOutbox() { outbox.clear() }
    }

    private class LocalCoverageGapDao : CoverageGapDao {
        override suspend fun insert(gap: CoverageGapEntity) = Unit
        override fun observeRecent() = flowOf(emptyList<CoverageGapEntity>())
        override fun observeUnresolved() = flowOf(emptyList<CoverageGapEntity>())
        override fun observeForSession(sessionId: String) = flowOf(emptyList<CoverageGapEntity>())
        override suspend fun getForSessionSync(sessionId: String) = emptyList<CoverageGapEntity>()
        override suspend fun countGapsSince(sinceMillis: Long) = 0
        override suspend fun closeOpenGaps(endAtMillis: Long) = Unit
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() = Unit
    }

    private class LocalNoopDndController : DndController {
        private val statusFlow = MutableStateFlow(AppDndRuleStatus.DISABLED)
        override val ruleStatus: StateFlow<AppDndRuleStatus> = statusFlow
        override suspend fun enableOwnRule(sessionId: String) = DndResult.Success("rule-$sessionId")
        override suspend fun disableOwnRule() = DndResult.Success("rule-disabled")
        override fun inspectStatus() = statusFlow.value
    }

    @Test
    fun `ambiguous cancel in REAL mode preserves high-risk event deadline and scheduled WakePlan`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession(guardMode = "REAL"))
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()
        val wakePlanDao = LocalWakePlanDao()
        val deadlineIso = OffsetDateTime.now(ZoneOffset.UTC).plusHours(5).toString()
        val wakeTarget = System.currentTimeMillis() + 4 * 3600_000L

        eventDao.events["ev-high"] = EventEntity(
            id = "ev-high",
            sessionId = "s1",
            conversationId = "conv-1",
            title = "课程群 · 紧急值班",
            status = "OPEN",
            risk = "HIGH",
            urgency = "TIME_BOUND",
            completionDeadlineAtIso = deadlineIso,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = 30,
            revision = 1,
            requiresUser = "YES",
            reason = "需要提前起床处理值班",
            updatedAtMillis = 1_000L
        )
        wakePlanDao.plans["wp-1"] = WakePlanEntity(
            id = "wp-1",
            sessionId = "s1",
            eventId = "ev-high",
            planType = "EVENT_WAKE",
            revision = 1,
            targetAtMillis = wakeTarget,
            latestSafeWakeAtMillis = wakeTarget,
            state = "SCHEDULED",
            alarmIdentity = "letmesleep://alarm/plan/wp-1",
            title = "课程群 · 紧急值班",
            reason = "需要提前起床处理值班"
        )
        seedMessage(notifDao, "m1", "好像不用了，别人搞定了", 2_000L)

        var cancelCalled = false
        val outboxProcessor = OutboxProcessor(
            wakePlanDao = wakePlanDao,
            wakeScheduler = object : WakeScheduler {
                override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
                override suspend fun cancel(planId: String, alarmIdentity: String): ScheduleResult {
                    cancelCalled = true
                    return ScheduleResult.Success
                }
            }
        )
        val dndController = LocalNoopDndController()
        val sessionManager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakePlanDao,
            eventDao = eventDao,
            coverageGapDao = LocalCoverageGapDao(),
            outboxProcessor = outboxProcessor,
            dndController = dndController
        )

        val aiProvider = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest): AiCallResult {
                return AiCallResult.Success(
                    AiDecisionResponse(
                        schemaVersion = "1.0",
                        requestId = request.requestId,
                        sessionId = request.sessionId,
                        eventId = request.eventId,
                        eventRevision = request.eventRevision,
                        requiresUser = TriState.NO,
                        risk = EventRisk.LOW,
                        urgency = EventUrgency.CAN_WAIT,
                        eventStatus = EventStatus.CANCELLED,
                        completionDeadlineAt = null,
                        confidence = 0.85,
                        evidenceIds = listOf("m1"),
                        resolutionEvidenceIds = listOf("m1"),
                        uncertainty = listOf("他人转述，未本人确认"),
                        reason = "他人称好像不用了",
                        matchedEventId = "ev-high"
                    ),
                    "fake"
                )
            }
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(aiProvider),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) },
            onWakeActionReady = { sId, gMode, eId, rev, act, target, latest, title, reason ->
                sessionManager.handleWakeAction(sId, gMode, eId, rev, act, target, latest, title, reason)
            }
        )

        pipeline.processNewMessage("m1")
        val updatedEvent = eventDao.events["ev-high"]!!
        assertEquals("UPDATED", updatedEvent.status)
        assertEquals("HIGH", updatedEvent.risk)
        assertEquals("TIME_BOUND", updatedEvent.urgency)
        assertEquals(deadlineIso, updatedEvent.completionDeadlineAtIso)
        assertEquals(1, updatedEvent.revision)
        assertFalse(cancelCalled)
        assertEquals("SCHEDULED", wakePlanDao.plans["wp-1"]?.state)
        assertEquals(wakeTarget, wakePlanDao.plans["wp-1"]?.targetAtMillis)
    }

    @Test
    fun `AI failure fallback matching existing high-risk event preserves deadline and scheduled WakePlan`() = runTest {
        val notifDao = InMemoryNotificationDao()
        val sessionDao = InMemoryRestSessionDao(baseSession(guardMode = "REAL"))
        val policyDao = InMemorySourcePolicyDao()
        val eventDao = InMemoryEventDao()
        val wakePlanDao = LocalWakePlanDao()
        val deadlineIso = OffsetDateTime.now(ZoneOffset.UTC).plusHours(5).toString()
        val wakeTarget = System.currentTimeMillis() + 4 * 3600_000L

        eventDao.events["ev-high"] = EventEntity(
            id = "ev-high",
            sessionId = "s1",
            conversationId = "conv-1",
            title = "课程群 · 表格提交",
            status = "OPEN",
            risk = "HIGH",
            urgency = "TIME_BOUND",
            completionDeadlineAtIso = deadlineIso,
            interventionDeadlineAtIso = null,
            estimatedMaxMinutes = 20,
            revision = 1,
            requiresUser = "YES",
            reason = "明早提交表格",
            updatedAtMillis = 1_000L
        )
        wakePlanDao.plans["wp-1"] = WakePlanEntity(
            id = "wp-1",
            sessionId = "s1",
            eventId = "ev-high",
            planType = "EVENT_WAKE",
            revision = 1,
            targetAtMillis = wakeTarget,
            latestSafeWakeAtMillis = wakeTarget,
            state = "SCHEDULED",
            alarmIdentity = "letmesleep://alarm/plan/wp-1",
            title = "课程群 · 表格提交",
            reason = "明早提交表格"
        )
        seedMessage(notifDao, "m2", "表格提交说明已改期，稍后发新链接", 2_000L)

        var cancelCalled = false
        val outboxProcessor = OutboxProcessor(
            wakePlanDao = wakePlanDao,
            wakeScheduler = object : WakeScheduler {
                override suspend fun schedule(plan: WakePlanEntity) = ScheduleResult.Success
                override suspend fun cancel(planId: String, alarmIdentity: String): ScheduleResult {
                    cancelCalled = true
                    return ScheduleResult.Success
                }
            }
        )
        val dndController = LocalNoopDndController()
        val sessionManager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakePlanDao,
            eventDao = eventDao,
            coverageGapDao = LocalCoverageGapDao(),
            outboxProcessor = outboxProcessor,
            dndController = dndController
        )

        val failingAi = object : AiProvider {
            override suspend fun analyze(request: EventAnalysisRequest) = AiCallResult.Failure("HTTP 504 timeout", isTimeoutOrRateLimit = true)
            override suspend fun testConnection() = Result.success("ok")
        }

        val pipeline = MessageAnalysisPipeline(
            notificationDao = notifDao,
            restSessionDao = sessionDao,
            sourcePolicyDao = policyDao,
            eventDao = eventDao,
            cipher = PlainCipher(),
            policyResolver = PolicyResolver(),
            aggregationEngine = EventAggregationEngine(failingAi),
            settingsProvider = { AppSettings(aiCloudConsentGranted = true) },
            onWakeActionReady = { sId, gMode, eId, rev, act, target, latest, title, reason ->
                sessionManager.handleWakeAction(sId, gMode, eId, rev, act, target, latest, title, reason)
            }
        )

        pipeline.processNewMessage("m2")
        val updatedEvent = eventDao.events["ev-high"]!!
        assertEquals("UPDATED", updatedEvent.status)
        assertEquals("HIGH", updatedEvent.risk)
        assertEquals("TIME_BOUND", updatedEvent.urgency)
        assertEquals(deadlineIso, updatedEvent.completionDeadlineAtIso)
        assertEquals(1, updatedEvent.revision)
        assertFalse(cancelCalled)
        assertEquals("SCHEDULED", wakePlanDao.plans["wp-1"]?.state)
    }
}
