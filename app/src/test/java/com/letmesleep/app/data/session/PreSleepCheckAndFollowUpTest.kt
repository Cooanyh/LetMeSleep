package com.letmesleep.app.data.session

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
import com.letmesleep.app.data.db.PersistentFollowUpDao
import com.letmesleep.app.data.db.PersistentFollowUpEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.db.SenderAliasEntity
import com.letmesleep.app.data.db.WakePlanDao
import com.letmesleep.app.data.db.WakePlanEntity
import com.letmesleep.app.data.dnd.DndController
import com.letmesleep.app.data.dnd.DndResult
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.AppDndRuleStatus
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.OffsetDateTime
import java.time.ZoneOffset

class PreSleepCheckAndFollowUpTest {

    private val plainCipher = object : TextCipher {
        override fun encrypt(plainText: String): String = plainText
        override fun decrypt(cipherText: String): String = cipherText
    }

    private class FakeNotifDao : NotificationDao {
        val convs = linkedMapOf<String, ConversationEntity>()
        val msgs = linkedMapOf<String, MessageEntity>()
        override suspend fun insertRecord(record: NotificationRecordEntity) = Unit
        override fun observeRecentRecords(): Flow<List<NotificationRecordEntity>> = flowOf(emptyList())
        override suspend fun insertConversationIfAbsent(conversation: ConversationEntity) = 1L
        override suspend fun findConversation(app: String, key: String) = null
        override suspend fun findConfirmedConversationByLabel(app: String, displayName: String) = null
        override suspend fun updateConversationType(conversationId: String, type: String, confidence: String) = Unit
        override suspend fun getConversationById(id: String) = convs[id]
        override fun observeConversations(): Flow<List<ConversationEntity>> = flowOf(convs.values.toList())
        override suspend fun getAllConversationsSync(): List<ConversationEntity> = convs.values.toList()
        override suspend fun insertSenderAliasIfAbsent(alias: SenderAliasEntity) = 1L
        override suspend fun findSenderAlias(conversationId: String, senderKey: String) = null
        override suspend fun getSenderAliasById(id: String) = null
        override fun observeSenderAliases(): Flow<List<SenderAliasEntity>> = flowOf(emptyList())
        override suspend fun confirmSenderAlias(senderId: String) = Unit
        override suspend fun existsRecentFingerprint(fingerprint: String, sinceMillis: Long) = false
        override suspend fun insertMessage(message: MessageEntity) { msgs[message.id] = message }
        override suspend fun getMessageById(id: String) = msgs[id]
        override fun observeRecentMessages(): Flow<List<MessageEntity>> = flowOf(msgs.values.toList())
        override fun observeMessagesForSession(sessionId: String): Flow<List<MessageEntity>> = flowOf(emptyList())
        override suspend fun getMessagesForSessionSync(sessionId: String): List<MessageEntity> = emptyList()
        override suspend fun getRecentMessagesForConversation(conversationId: String) = emptyList<MessageEntity>()
        override suspend fun getRecentMessagesForConversationSince(conversationId: String, sinceMillis: Long) = emptyList<MessageEntity>()
        override suspend fun getMessagesForConversationSince(conversationId: String, sinceMillis: Long, limit: Int) = emptyList<MessageEntity>()
        override suspend fun getMessagesByIds(ids: List<String>) = ids.mapNotNull { msgs[it] }
        override suspend fun getMessagesSince(sinceMillis: Long, limit: Int) =
            msgs.values.filter { it.receivedAtMillis >= sinceMillis }.take(limit)
        override suspend fun countMessagesSince(sinceMillis: Long) = msgs.size
        override suspend fun deleteMessagesOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteRecordsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAllMessages() { msgs.clear() }
        override suspend fun deleteAllRecords() = Unit
        override suspend fun deleteAllSenders() = Unit
        override suspend fun deleteOrphanSenders() = Unit
        override suspend fun deleteOrphanConversations() = Unit
        override suspend fun deleteAllConversations() { convs.clear() }
    }

    private class FakeEventDao(
        private val messageLookup: (String) -> MessageEntity? = { null }
    ) : EventDao {
        val events = linkedMapOf<String, EventEntity>()
        val evidences = mutableListOf<EventEvidenceEntity>()
        override suspend fun upsertEvent(event: EventEntity) { events[event.id] = event }
        override suspend fun insertEvidence(evidence: EventEvidenceEntity) { evidences.add(evidence) }
        override suspend fun insertDecisionLog(log: DecisionLogEntity) = Unit
        override suspend fun findActiveEventForConversation(conversationId: String) = null
        override suspend fun findActiveEventForSessionConversation(sessionId: String, conversationId: String) = null
        override suspend fun findActiveEventsForSessionConversation(sessionId: String, conversationId: String) = emptyList<EventEntity>()
        override suspend fun getEventById(id: String) = events[id]
        override suspend fun updateEventStatus(eventId: String, status: String, updatedAtMillis: Long) = Unit
        override suspend fun getEvidencesForEvents(eventIds: List<String>) = evidences.filter { it.eventId in eventIds }
        override suspend fun getEvidenceMessagesForEvent(eventId: String) =
            evidences.filter { it.eventId == eventId }.mapNotNull { messageLookup(it.messageId) }
        override fun observeEventsForSession(sessionId: String): Flow<List<EventEntity>> = flowOf(emptyList())
        override suspend fun getEventsForSessionSync(sessionId: String) = emptyList<EventEntity>()
        override suspend fun getEventsSince(sinceMillis: Long, limit: Int) = events.values.filter { it.updatedAtMillis >= sinceMillis }
        override fun observeRecentEvents(): Flow<List<EventEntity>> = flowOf(emptyList())
        override fun observeRecentDecisions(): Flow<List<DecisionLogEntity>> = flowOf(emptyList())
        override fun observeDecisionsForSession(sessionId: String): Flow<List<DecisionLogEntity>> = flowOf(emptyList())
        override suspend fun getDecisionsForSessionSync(sessionId: String) = emptyList<DecisionLogEntity>()
        override suspend fun getDecisionsSince(sinceMillis: Long) = emptyList<DecisionLogEntity>()
        override suspend fun deleteDecisionsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteEventsOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAllDecisions() = Unit
        override suspend fun deleteAllEvidences() = Unit
        override suspend fun deleteAllEvents() = Unit
    }

    private class FakeSessionDao : RestSessionDao {
        var lastEnded: RestSessionEntity? = null
        var active: RestSessionEntity? = null
        override suspend fun upsert(session: RestSessionEntity) { active = session }
        override fun observeActiveSession(): Flow<RestSessionEntity?> = flowOf(active)
        override suspend fun getActiveSession() = active
        override suspend fun getNonTerminalSession() = active
        override suspend fun updatePlannedEndIfActive(sessionId: String, newEndMillis: Long) = 0
        override fun observeLatestSession(): Flow<RestSessionEntity?> = flowOf(active)
        override fun observeRecentSessions(limit: Int): Flow<List<RestSessionEntity>> = flowOf(emptyList())
        override suspend fun getById(id: String) = active?.takeIf { it.id == id }
        override suspend fun getSessionsSince(sinceMillis: Long) = emptyList<RestSessionEntity>()
        override suspend fun getLastEndedSession() = lastEnded
        override suspend fun getRecentEndedSessions(limit: Int) = listOfNotNull(lastEnded)
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() = Unit
        override suspend fun tryReserveAiCallBudget(sessionId: String, maxCalls: Int): Int = 1
        override suspend fun recordAiCallOutcome(sessionId: String, requests: Int, successes: Int, failures: Int, timeouts: Int, retries: Int, fallbacks: Int, promptTokens: Int?, completionTokens: Int?, totalTokens: Int?) = Unit
    }

    private class FakeFollowUpDao : PersistentFollowUpDao {
        val items = linkedMapOf<String, PersistentFollowUpEntity>()
        override suspend fun upsert(item: PersistentFollowUpEntity) { items[item.id] = item }
        override fun observeAll(): Flow<List<PersistentFollowUpEntity>> = flowOf(items.values.toList())
        override fun observeActive(): Flow<List<PersistentFollowUpEntity>> = flowOf(items.values.filter { it.status == "ACTIVE" })
        override suspend fun getActive() = items.values.filter { it.status == "ACTIVE" }
        override suspend fun getById(id: String) = items[id]
        override suspend fun getBySourceEventId(eventId: String) = items.values.firstOrNull { it.sourceEventId == eventId }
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

    private class FakeWakeDao : WakePlanDao {
        val plans = linkedMapOf<String, WakePlanEntity>()
        val outbox = linkedMapOf<String, OutboxOperationEntity>()
        override suspend fun upsertPlan(plan: WakePlanEntity) { plans[plan.id] = plan }
        override suspend fun upsertOutbox(op: OutboxOperationEntity) { outbox[op.id] = op }
        override suspend fun getPlanById(id: String) = plans[id]
        override suspend fun getActivePlansForEvent(eventId: String) = plans.values.filter { it.eventId == eventId && it.state in setOf("PENDING", "SCHEDULED") }
        override suspend fun getActivePlansForSession(sessionId: String) = plans.values.filter { it.sessionId == sessionId && it.state in setOf("PENDING", "SCHEDULED") }
        override suspend fun getFiringPlansForSession(sessionId: String) = emptyList<WakePlanEntity>()
        override suspend fun claimPlanForFiring(planId: String, expectedRevision: Int) = 0
        override suspend fun markPlanScheduledIfPending(planId: String, expectedRevision: Int) = 0
        override suspend fun markPlanFailedIfPending(planId: String, expectedRevision: Int) = 0
        override suspend fun markPlanCancelledIfActive(planId: String) = 0
        override suspend fun markPlanExpiredIfActive(planId: String) = 0
        override suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String) = false
        override fun observePendingOutboxCount(): Flow<Int> = flowOf(0)
        override fun observeActivePlans(): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
        override fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>> = flowOf(plans.values.toList())
        override suspend fun getPlansForSessionSync(sessionId: String) = plans.values.filter { it.sessionId == sessionId }
        override suspend fun getPendingOutbox() = outbox.values.filter { it.state == "PENDING" }
        override suspend fun deleteExpiredOrTerminalPlans(cutoffMillis: Long) = Unit
        override suspend fun deleteCompletedOutbox(cutoffMillis: Long) = Unit
        override suspend fun deleteAllPlans() { plans.clear() }
        override suspend fun deleteAllOutbox() { outbox.clear() }
    }

    @Test
    fun `bedtime check surfaces captureOnlyDuringRest note and never creates alarms before confirmation`() = runTest {
        val now = OffsetDateTime.parse("2026-12-16T23:00:00+08:00")
        val notifDao = FakeNotifDao()
        val eventDao = FakeEventDao { mid -> notifDao.msgs[mid] }
        val sessionDao = FakeSessionDao()
        val followUpDao = FakeFollowUpDao()
        val repo = PreSleepCheckRepository(
            notificationDao = notifDao,
            eventDao = eventDao,
            restSessionDao = sessionDao,
            followUpDao = followUpDao,
            cipher = plainCipher,
            clock = Clock.fixed(now.toInstant(), ZoneOffset.ofHours(8))
        )

        val report = repo.runCheck(
            window = PreSleepCheckWindow.LAST_3_HOURS,
            plannedEndAtMillis = now.plusHours(8).toInstant().toEpochMilli(),
            wakeConfig = WakeCalculationConfig(15, 15),
            settings = AppSettings(captureOnlyDuringRest = true)
        )
        assertNotNull(report.captureAvailabilityNote)
        assertTrue(report.items.isEmpty())
    }

    @Test
    fun `bedtime check detects unlinked deadline message, promotes to persistent follow-up, and deduplicates wake plans`() = runTest {
        val now = OffsetDateTime.parse("2026-12-16T23:00:00+08:00")
        val plannedWake = OffsetDateTime.parse("2026-12-17T08:00:00+08:00")
        val notifDao = FakeNotifDao()
        val eventDao = FakeEventDao { mid -> notifDao.msgs[mid] }
        val sessionDao = FakeSessionDao()
        val followUpDao = FakeFollowUpDao()
        val wakeDao = FakeWakeDao()
        var scheduleCalls = 0

        notifDao.convs["c1"] = ConversationEntity("c1", "WECHAT", "g1", "GROUP", "实习通知群", "INFERRED")
        notifDao.msgs["m1"] = MessageEntity("m1", null, "r1", "c1", null, "指导老师", "明早七点前提交实习表", "FULL", now.minusMinutes(30).toInstant().toEpochMilli(), "fp1")

        val repo = PreSleepCheckRepository(
            notificationDao = notifDao,
            eventDao = eventDao,
            restSessionDao = sessionDao,
            followUpDao = followUpDao,
            cipher = plainCipher,
            clock = Clock.fixed(now.toInstant(), ZoneOffset.ofHours(8))
        )

        val report = repo.runCheck(
            window = PreSleepCheckWindow.LAST_1_HOUR,
            plannedEndAtMillis = plannedWake.toInstant().toEpochMilli(),
            wakeConfig = WakeCalculationConfig(15, 15),
            settings = AppSettings(captureOnlyDuringRest = false)
        )
        assertEquals(1, report.items.size)
        val item = report.items.first()
        assertTrue(item.conflictsWithRest)
        assertTrue(wakeDao.plans.isEmpty()) // Must NOT schedule before user confirms!

        val followUp = repo.promoteToFollowUp(item)
        assertEquals("ACTIVE", followUp.status)

        val report2 = repo.runCheck(
            window = PreSleepCheckWindow.LAST_1_HOUR,
            plannedEndAtMillis = plannedWake.toInstant().toEpochMilli(),
            wakeConfig = WakeCalculationConfig(15, 15),
            settings = AppSettings(captureOnlyDuringRest = false)
        )
        val fuItem = report2.items.first { it.followUpId == followUp.id }

        val activeSession = RestSessionEntity("s-rest", "NIGHT", "REAL", now.toInstant().toEpochMilli(), plannedWake.toInstant().toEpochMilli(), null, "ACTIVE", "{}", "HEALTHY")
        sessionDao.active = activeSession
        val outbox = OutboxProcessor(wakeDao, object : WakeScheduler {
            override suspend fun schedule(plan: WakePlanEntity): ScheduleResult {
                scheduleCalls++
                return ScheduleResult.Success
            }
            override suspend fun cancel(planId: String, alarmIdentity: String) = ScheduleResult.Success
        })
        val manager = RestSessionManager(
            restSessionDao = sessionDao,
            wakePlanDao = wakeDao,
            eventDao = eventDao,
            coverageGapDao = object : CoverageGapDao {
                override suspend fun insert(gap: CoverageGapEntity) = Unit
                override fun observeRecent(): Flow<List<CoverageGapEntity>> = flowOf(emptyList())
                override fun observeUnresolved(): Flow<List<CoverageGapEntity>> = flowOf(emptyList())
                override fun observeForSession(sessionId: String): Flow<List<CoverageGapEntity>> = flowOf(emptyList())
                override suspend fun getForSessionSync(sessionId: String): List<CoverageGapEntity> = emptyList()
                override suspend fun countGapsSince(sinceMillis: Long) = 0
                override suspend fun closeOpenGaps(endAtMillis: Long) = Unit
                override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
                override suspend fun deleteAll() = Unit
            },
            outboxProcessor = outbox,
            dndController = object : DndController {
                override val ruleStatus: StateFlow<AppDndRuleStatus> = MutableStateFlow(AppDndRuleStatus.DISABLED)
                override suspend fun enableOwnRule(sessionId: String) = DndResult.Success("ok")
                override suspend fun disableOwnRule() = DndResult.Success("ok")
                override fun inspectStatus() = AppDndRuleStatus.DISABLED
            }
        )

        // Applying twice must NOT create duplicate alarms
        repo.applyConfirmedItemsToSession(activeSession, listOf(fuItem), WakeCalculationConfig(15, 15), manager)
        repo.applyConfirmedItemsToSession(activeSession, listOf(fuItem), WakeCalculationConfig(15, 15), manager)
        assertEquals(1, wakeDao.plans.size)
        assertEquals(1, scheduleCalls)
        assertNotNull(followUpDao.getById(followUp.id)?.lastEvaluationNote)
    }

    @Test
    fun `expired follow-ups are archived automatically without deletion`() = runTest {
        val now = OffsetDateTime.parse("2026-12-16T23:00:00+08:00")
        val followUpDao = FakeFollowUpDao()
        followUpDao.upsert(
            PersistentFollowUpEntity(
                id = "fu-expired",
                sourceEventId = "ev-1",
                sourceSessionId = "s-old",
                conversationId = "c1",
                conversationLabel = "群",
                title = "过期任务",
                summary = "昨日截止",
                risk = "MEDIUM",
                deadlineAtIso = now.minusHours(2).toString(),
                deadlineAtMillis = now.minusHours(2).toInstant().toEpochMilli(),
                estimatedMaxMinutes = 10,
                status = "ACTIVE",
                lastEvaluatedSessionId = null,
                lastEvaluationNote = null,
                createdAtMillis = now.minusDays(1).toInstant().toEpochMilli(),
                updatedAtMillis = now.minusDays(1).toInstant().toEpochMilli()
            )
        )
        val repo = PreSleepCheckRepository(
            notificationDao = FakeNotifDao(),
            eventDao = FakeEventDao(),
            restSessionDao = FakeSessionDao(),
            followUpDao = followUpDao,
            cipher = plainCipher,
            clock = Clock.fixed(now.toInstant(), ZoneOffset.ofHours(8))
        )
        repo.runCheck(PreSleepCheckWindow.TODAY, null, WakeCalculationConfig(15, 15), AppSettings())
        assertEquals("EXPIRED", followUpDao.getById("fu-expired")?.status)
    }

    @Test
    fun `PER-08 and UIH-08 promoteToFollowUp deduplicates with sourceSessionId and markItemHandled excludes message permanently`() = runTest {
        val now = OffsetDateTime.parse("2026-12-16T22:30:00+08:00")
        val notifDao = FakeNotifDao().apply {
            convs["c1"] = ConversationEntity("c1", "WECHAT", "k1", "GROUP", "项目群", "CONFIRMED")
            msgs["m-msg1"] = MessageEntity(
                id = "m-msg1",
                sessionId = "s-prev",
                notificationRecordId = "r1",
                conversationId = "c1",
                senderId = null,
                senderLabel = "王经理",
                contentEncrypted = "明早 08:30 前提交周报",
                visibility = "FULL",
                receivedAtMillis = now.minusMinutes(10).toInstant().toEpochMilli(),
                fingerprint = "fp-1"
            )
            msgs["m-msg2"] = MessageEntity(
                id = "m-msg2",
                sessionId = "s-prev",
                notificationRecordId = "r2",
                conversationId = "c1",
                senderId = null,
                senderLabel = "李同事",
                contentEncrypted = "明早 09:00 前把合同发给我审批",
                visibility = "FULL",
                receivedAtMillis = now.minusMinutes(5).toInstant().toEpochMilli(),
                fingerprint = "fp-2"
            )
        }
        val eventDao = FakeEventDao { mid -> notifDao.msgs[mid] }
        val followUpDao = FakeFollowUpDao()
        val repo = PreSleepCheckRepository(
            notificationDao = notifDao,
            eventDao = eventDao,
            restSessionDao = FakeSessionDao(),
            followUpDao = followUpDao,
            cipher = plainCipher,
            clock = Clock.fixed(now.toInstant(), ZoneOffset.ofHours(8))
        )

        val initialReport = repo.runCheck(PreSleepCheckWindow.TODAY, null, WakeCalculationConfig(15, 15), AppSettings())
        val msgItem = initialReport.items.firstOrNull { it.sourceType == PreSleepItemSource.MESSAGE }
        assertNotNull(msgItem)

        // Promoting same MESSAGE item twice deduplicates and backfills sourceSessionId
        val fu1 = repo.promoteToFollowUp(msgItem!!)
        val fu2 = repo.promoteToFollowUp(msgItem)
        assertEquals(fu1.id, fu2.id)
        assertEquals("s-prev", fu1.sourceSessionId)
        assertEquals(1, followUpDao.items.size)

        // Re-running check does not duplicate MESSAGE alongside the active follow-up
        val secondReport = repo.runCheck(PreSleepCheckWindow.TODAY, null, WakeCalculationConfig(15, 15), AppSettings())
        assertTrue(secondReport.items.any { it.followUpId == fu1.id })
        assertFalse(secondReport.items.any { it.sourceType == PreSleepItemSource.MESSAGE })

        // Now mark a fresh unlinked message handled via UIH-08 and confirm subsequent runCheck excludes it
        followUpDao.items.clear()
        val thirdReport = repo.runCheck(PreSleepCheckWindow.TODAY, null, WakeCalculationConfig(15, 15), AppSettings())
        val itemToHandle = thirdReport.items.first { it.sourceType == PreSleepItemSource.MESSAGE }
        repo.markItemHandled(itemToHandle)
        assertTrue(eventDao.events.values.any { it.id.startsWith("presleep-handled:") && it.status == "RESOLVED" })

        val fourthReport = repo.runCheck(PreSleepCheckWindow.TODAY, null, WakeCalculationConfig(15, 15), AppSettings())
        assertFalse(fourthReport.items.any { it.itemId == itemToHandle.itemId })
    }
}
