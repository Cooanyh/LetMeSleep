package com.letmesleep.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface RestSessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: RestSessionEntity)

    @Query("SELECT * FROM rest_sessions WHERE state IN ('STARTING', 'ACTIVE', 'DEGRADED', 'RECOVERING') ORDER BY startAtMillis DESC LIMIT 1")
    fun observeActiveSession(): Flow<RestSessionEntity?>

    @Query("SELECT * FROM rest_sessions WHERE state IN ('STARTING', 'ACTIVE', 'DEGRADED', 'RECOVERING') ORDER BY startAtMillis DESC LIMIT 1")
    suspend fun getActiveSession(): RestSessionEntity?

    @Query("SELECT * FROM rest_sessions WHERE state IN ('STARTING', 'ACTIVE', 'DEGRADED', 'RECOVERING', 'ENDING') ORDER BY startAtMillis DESC LIMIT 1")
    suspend fun getNonTerminalSession(): RestSessionEntity?

    @Query("UPDATE rest_sessions SET plannedEndAtMillis = :newEndMillis WHERE id = :sessionId AND state = 'ACTIVE'")
    suspend fun updatePlannedEndIfActive(sessionId: String, newEndMillis: Long): Int

    @Query("SELECT * FROM rest_sessions ORDER BY startAtMillis DESC LIMIT 1")
    fun observeLatestSession(): Flow<RestSessionEntity?>

    @Query("SELECT * FROM rest_sessions ORDER BY startAtMillis DESC LIMIT :limit")
    fun observeRecentSessions(limit: Int = 10): Flow<List<RestSessionEntity>>

    @Query("SELECT * FROM rest_sessions WHERE id = :id")
    suspend fun getById(id: String): RestSessionEntity?

    @Query("SELECT * FROM rest_sessions WHERE startAtMillis >= :sinceMillis ORDER BY startAtMillis DESC")
    suspend fun getSessionsSince(sinceMillis: Long): List<RestSessionEntity>

    @Query("SELECT * FROM rest_sessions WHERE actualEndAtMillis IS NOT NULL ORDER BY actualEndAtMillis DESC LIMIT 1")
    suspend fun getLastEndedSession(): RestSessionEntity?

    @Query("SELECT * FROM rest_sessions WHERE state IN ('COMPLETED', 'DEGRADED', 'FAILED') ORDER BY startAtMillis DESC LIMIT :limit")
    suspend fun getRecentEndedSessions(limit: Int = 20): List<RestSessionEntity>

    @Query("DELETE FROM rest_sessions WHERE startAtMillis < :cutoffMillis AND state IN ('COMPLETED', 'FAILED', 'DEGRADED', 'RECOVERING')")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM rest_sessions")
    suspend fun deleteAll()

    @Query(
        """
        UPDATE rest_sessions SET aiRequestCount = aiRequestCount + 1
        WHERE id = :sessionId AND aiRequestCount < :maxCalls
        """
    )
    suspend fun tryReserveAiCallBudget(sessionId: String, maxCalls: Int): Int

    @Query(
        """
        UPDATE rest_sessions SET
            aiRequestCount = aiRequestCount + :requests,
            aiSuccessCount = aiSuccessCount + :successes,
            aiFailureCount = aiFailureCount + :failures,
            aiTimeoutCount = aiTimeoutCount + :timeouts,
            aiRetryCount = aiRetryCount + :retries,
            aiFallbackCount = aiFallbackCount + :fallbacks,
            aiPromptTokens = CASE WHEN :promptTokens IS NULL THEN aiPromptTokens ELSE COALESCE(aiPromptTokens, 0) + :promptTokens END,
            aiCompletionTokens = CASE WHEN :completionTokens IS NULL THEN aiCompletionTokens ELSE COALESCE(aiCompletionTokens, 0) + :completionTokens END,
            aiTotalTokens = CASE WHEN :totalTokens IS NULL THEN aiTotalTokens ELSE COALESCE(aiTotalTokens, 0) + :totalTokens END
        WHERE id = :sessionId
        """
    )
    suspend fun recordAiCallOutcome(
        sessionId: String,
        requests: Int,
        successes: Int,
        failures: Int,
        timeouts: Int,
        retries: Int,
        fallbacks: Int,
        promptTokens: Int?,
        completionTokens: Int?,
        totalTokens: Int?
    )
}

@Dao
interface NotificationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: NotificationRecordEntity)

    @Query("SELECT * FROM notification_records ORDER BY postedAtMillis DESC LIMIT 200")
    fun observeRecentRecords(): Flow<List<NotificationRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertConversationIfAbsent(conversation: ConversationEntity): Long

    @Query("SELECT * FROM conversations WHERE app = :app AND conversationKey = :key LIMIT 1")
    suspend fun findConversation(app: String, key: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE app = :app AND displayName = :displayName AND identityConfidence = 'CONFIRMED' LIMIT 1")
    suspend fun findConfirmedConversationByLabel(app: String, displayName: String): ConversationEntity?

    @Query("UPDATE conversations SET type = :type, identityConfidence = :confidence WHERE id = :conversationId")
    suspend fun updateConversationType(conversationId: String, type: String, confidence: String)

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversationById(id: String): ConversationEntity?

    @Query("SELECT * FROM conversations ORDER BY app, displayName")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations")
    suspend fun getAllConversationsSync(): List<ConversationEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSenderAliasIfAbsent(alias: SenderAliasEntity): Long

    @Query("SELECT * FROM sender_aliases WHERE conversationId = :conversationId AND senderKey = :senderKey LIMIT 1")
    suspend fun findSenderAlias(conversationId: String, senderKey: String): SenderAliasEntity?

    @Query("SELECT * FROM sender_aliases WHERE id = :id LIMIT 1")
    suspend fun getSenderAliasById(id: String): SenderAliasEntity?

    @Query("SELECT * FROM sender_aliases")
    fun observeSenderAliases(): Flow<List<SenderAliasEntity>>

    @Query("UPDATE sender_aliases SET userConfirmed = 1, identityConfidence = 'CONFIRMED' WHERE id = :senderId")
    suspend fun confirmSenderAlias(senderId: String)

    @Query("SELECT EXISTS(SELECT 1 FROM messages WHERE fingerprint = :fingerprint AND receivedAtMillis >= :sinceMillis)")
    suspend fun existsRecentFingerprint(fingerprint: String, sinceMillis: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity)

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun getMessageById(id: String): MessageEntity?

    @Query("SELECT * FROM messages ORDER BY receivedAtMillis DESC LIMIT 200")
    fun observeRecentMessages(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY receivedAtMillis DESC")
    fun observeMessagesForSession(sessionId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE sessionId = :sessionId ORDER BY receivedAtMillis ASC")
    suspend fun getMessagesForSessionSync(sessionId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY receivedAtMillis DESC LIMIT 10")
    suspend fun getRecentMessagesForConversation(conversationId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND receivedAtMillis >= :sinceMillis ORDER BY receivedAtMillis DESC LIMIT 10")
    suspend fun getRecentMessagesForConversationSince(conversationId: String, sinceMillis: Long): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND receivedAtMillis >= :sinceMillis ORDER BY receivedAtMillis DESC LIMIT :limit")
    suspend fun getMessagesForConversationSince(conversationId: String, sinceMillis: Long, limit: Int = 50): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id IN (:ids)")
    suspend fun getMessagesByIds(ids: List<String>): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE receivedAtMillis >= :sinceMillis ORDER BY receivedAtMillis DESC LIMIT :limit")
    suspend fun getMessagesSince(sinceMillis: Long, limit: Int = 200): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE receivedAtMillis >= :sinceMillis")
    suspend fun countMessagesSince(sinceMillis: Long): Int

    @Query("DELETE FROM messages WHERE receivedAtMillis < :cutoffMillis")
    suspend fun deleteMessagesOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM notification_records WHERE postedAtMillis < :cutoffMillis")
    suspend fun deleteRecordsOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM sender_aliases WHERE id NOT IN (SELECT DISTINCT senderId FROM messages WHERE senderId IS NOT NULL) AND id NOT IN (SELECT DISTINCT scopeId FROM source_policies WHERE scopeType IN ('CONVERSATION_SENDER', 'CONFIRMED_CONTACT'))")
    suspend fun deleteOrphanSenders()

    @Query("DELETE FROM conversations WHERE id NOT IN (SELECT DISTINCT conversationId FROM messages) AND id NOT IN (SELECT DISTINCT conversationId FROM events) AND id NOT IN (SELECT DISTINCT conversationId FROM persistent_followups) AND id NOT IN (SELECT DISTINCT scopeId FROM source_policies WHERE scopeType = 'CONVERSATION')")
    suspend fun deleteOrphanConversations()

    @Transaction
    suspend fun clearAllNotificationData() {
        deleteAllMessages()
        deleteAllRecords()
        deleteAllSenders()
        deleteAllConversations()
    }

    @Query("DELETE FROM messages")
    suspend fun deleteAllMessages()

    @Query("DELETE FROM notification_records")
    suspend fun deleteAllRecords()

    @Query("DELETE FROM sender_aliases")
    suspend fun deleteAllSenders()

    @Query("DELETE FROM conversations")
    suspend fun deleteAllConversations()
}

@Dao
interface SourcePolicyDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(policy: SourcePolicyEntity)

    @Query("SELECT * FROM source_policies ORDER BY scopeType, scopeId")
    fun observeAll(): Flow<List<SourcePolicyEntity>>

    @Query("SELECT * FROM source_policies WHERE enabled = 1")
    suspend fun getAllEnabled(): List<SourcePolicyEntity>

    @Query("UPDATE source_policies SET enabled = :enabled, updatedAtMillis = :updatedAtMillis WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, updatedAtMillis: Long)

    @Query("DELETE FROM source_policies WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM source_policies")
    suspend fun deleteAll()
}

@Dao
interface EventDao {
    @Upsert
    suspend fun upsertEvent(event: EventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvidence(evidence: EventEvidenceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDecisionLog(log: DecisionLogEntity)

    @Query("SELECT * FROM events WHERE conversationId = :conversationId AND status IN ('OPEN', 'UPDATED') ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun findActiveEventForConversation(conversationId: String): EventEntity?

    @Query("SELECT * FROM events WHERE sessionId = :sessionId AND conversationId = :conversationId AND status IN ('OPEN', 'UPDATED') ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun findActiveEventForSessionConversation(sessionId: String, conversationId: String): EventEntity?

    @Query("SELECT * FROM events WHERE sessionId = :sessionId AND conversationId = :conversationId AND status IN ('OPEN', 'UPDATED') ORDER BY updatedAtMillis DESC LIMIT 10")
    suspend fun findActiveEventsForSessionConversation(sessionId: String, conversationId: String): List<EventEntity>

    @Query("SELECT * FROM events WHERE id = :id")
    suspend fun getEventById(id: String): EventEntity?

    @Query("UPDATE events SET status = :status, updatedAtMillis = :updatedAtMillis WHERE id = :eventId")
    suspend fun updateEventStatus(eventId: String, status: String, updatedAtMillis: Long)

    @Query("SELECT * FROM event_evidences WHERE eventId IN (:eventIds)")
    suspend fun getEvidencesForEvents(eventIds: List<String>): List<EventEvidenceEntity>

    @Query("SELECT m.* FROM messages m INNER JOIN event_evidences ee ON m.id = ee.messageId WHERE ee.eventId = :eventId ORDER BY m.receivedAtMillis ASC")
    suspend fun getEvidenceMessagesForEvent(eventId: String): List<MessageEntity>

    @Query("SELECT * FROM events WHERE sessionId = :sessionId ORDER BY updatedAtMillis DESC")
    fun observeEventsForSession(sessionId: String): Flow<List<EventEntity>>

    @Query("SELECT * FROM events WHERE sessionId = :sessionId ORDER BY updatedAtMillis DESC")
    suspend fun getEventsForSessionSync(sessionId: String): List<EventEntity>

    @Query("SELECT * FROM events WHERE updatedAtMillis >= :sinceMillis ORDER BY updatedAtMillis DESC LIMIT :limit")
    suspend fun getEventsSince(sinceMillis: Long, limit: Int = 200): List<EventEntity>

    @Query("SELECT * FROM events ORDER BY updatedAtMillis DESC LIMIT 100")
    fun observeRecentEvents(): Flow<List<EventEntity>>

    @Query("SELECT * FROM decision_logs ORDER BY createdAtMillis DESC LIMIT 100")
    fun observeRecentDecisions(): Flow<List<DecisionLogEntity>>

    @Query("SELECT * FROM decision_logs WHERE sessionId = :sessionId ORDER BY createdAtMillis DESC")
    fun observeDecisionsForSession(sessionId: String): Flow<List<DecisionLogEntity>>

    @Query("SELECT * FROM decision_logs WHERE sessionId = :sessionId ORDER BY createdAtMillis ASC")
    suspend fun getDecisionsForSessionSync(sessionId: String): List<DecisionLogEntity>

    @Query("SELECT * FROM decision_logs WHERE createdAtMillis >= :sinceMillis ORDER BY createdAtMillis DESC")
    suspend fun getDecisionsSince(sinceMillis: Long): List<DecisionLogEntity>

    @Query("DELETE FROM decision_logs WHERE createdAtMillis < :cutoffMillis")
    suspend fun deleteDecisionsOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM events WHERE updatedAtMillis < :cutoffMillis")
    suspend fun deleteEventsOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM decision_logs")
    suspend fun deleteAllDecisions()

    @Query("DELETE FROM event_evidences")
    suspend fun deleteAllEvidences()

    @Query("DELETE FROM events")
    suspend fun deleteAllEvents()
}

@Dao
interface WakePlanDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlan(plan: WakePlanEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOutbox(op: OutboxOperationEntity)

    @Query("SELECT * FROM wake_plans WHERE id = :id")
    suspend fun getPlanById(id: String): WakePlanEntity?

    @Query("SELECT * FROM wake_plans WHERE eventId = :eventId AND state IN ('PENDING', 'SCHEDULED', 'FIRING')")
    suspend fun getActivePlansForEvent(eventId: String): List<WakePlanEntity>

    @Query("SELECT * FROM wake_plans WHERE sessionId = :sessionId AND state IN ('PENDING', 'SCHEDULED')")
    suspend fun getActivePlansForSession(sessionId: String): List<WakePlanEntity>

    @Query("SELECT * FROM wake_plans WHERE sessionId = :sessionId AND state = 'FIRING'")
    suspend fun getFiringPlansForSession(sessionId: String): List<WakePlanEntity>

    @Query("UPDATE wake_plans SET state = 'FIRING' WHERE id = :planId AND revision = :expectedRevision AND state = 'SCHEDULED'")
    suspend fun claimPlanForFiring(planId: String, expectedRevision: Int): Int

    @Query("UPDATE wake_plans SET state = 'SCHEDULED' WHERE id = :planId AND revision = :expectedRevision AND state = 'PENDING'")
    suspend fun markPlanScheduledIfPending(planId: String, expectedRevision: Int): Int

    @Query("UPDATE wake_plans SET state = 'FAILED' WHERE id = :planId AND revision = :expectedRevision AND state = 'PENDING'")
    suspend fun markPlanFailedIfPending(planId: String, expectedRevision: Int): Int

    @Query("UPDATE wake_plans SET state = 'CANCELLED' WHERE id = :planId AND state IN ('PENDING', 'SCHEDULED', 'FIRING')")
    suspend fun markPlanCancelledIfActive(planId: String): Int

    @Query("UPDATE wake_plans SET state = 'EXPIRED' WHERE id = :planId AND state IN ('PENDING', 'SCHEDULED', 'FIRING')")
    suspend fun markPlanExpiredIfActive(planId: String): Int

    @Query("SELECT EXISTS(SELECT 1 FROM outbox_operations WHERE state = 'PENDING' AND operation = :operation AND (payload = :planId OR payload LIKE :planPrefix))")
    suspend fun hasPendingOutboxForPlan(planId: String, operation: String, planPrefix: String): Boolean

    @Query("SELECT COUNT(*) FROM outbox_operations WHERE state = 'PENDING'")
    fun observePendingOutboxCount(): Flow<Int>

    @Query("SELECT * FROM wake_plans WHERE state IN ('PENDING', 'SCHEDULED') ORDER BY targetAtMillis ASC")
    fun observeActivePlans(): Flow<List<WakePlanEntity>>

    @Query("SELECT * FROM wake_plans WHERE sessionId = :sessionId ORDER BY targetAtMillis ASC")
    fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>>

    @Query("SELECT * FROM wake_plans WHERE sessionId = :sessionId ORDER BY targetAtMillis ASC")
    suspend fun getPlansForSessionSync(sessionId: String): List<WakePlanEntity>

    @Query("SELECT * FROM outbox_operations WHERE state = 'PENDING' ORDER BY createdAtMillis ASC")
    suspend fun getPendingOutbox(): List<OutboxOperationEntity>

    @Query("DELETE FROM wake_plans WHERE targetAtMillis < :cutoffMillis AND state IN ('ACKNOWLEDGED', 'CANCELLED', 'EXPIRED', 'FAILED')")
    suspend fun deleteExpiredOrTerminalPlans(cutoffMillis: Long)

    @Query("DELETE FROM outbox_operations WHERE createdAtMillis < :cutoffMillis AND state IN ('DONE', 'FAILED')")
    suspend fun deleteCompletedOutbox(cutoffMillis: Long)

    @Query("DELETE FROM wake_plans")
    suspend fun deleteAllPlans()

    @Query("DELETE FROM outbox_operations")
    suspend fun deleteAllOutbox()
}

@Dao
interface CoverageGapDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(gap: CoverageGapEntity)

    @Query("SELECT * FROM coverage_gaps ORDER BY startAtMillis DESC LIMIT 50")
    fun observeRecent(): Flow<List<CoverageGapEntity>>

    @Query("SELECT * FROM coverage_gaps WHERE endAtMillis IS NULL ORDER BY startAtMillis DESC LIMIT 50")
    fun observeUnresolved(): Flow<List<CoverageGapEntity>>

    @Query("SELECT * FROM coverage_gaps WHERE sessionId = :sessionId ORDER BY startAtMillis DESC")
    fun observeForSession(sessionId: String): Flow<List<CoverageGapEntity>>

    @Query("SELECT * FROM coverage_gaps WHERE sessionId = :sessionId ORDER BY startAtMillis ASC")
    suspend fun getForSessionSync(sessionId: String): List<CoverageGapEntity>

    @Query("SELECT COUNT(*) FROM coverage_gaps WHERE startAtMillis >= :sinceMillis")
    suspend fun countGapsSince(sinceMillis: Long): Int

    @Query("UPDATE coverage_gaps SET endAtMillis = :endAtMillis WHERE endAtMillis IS NULL")
    suspend fun closeOpenGaps(endAtMillis: Long)

    @Query("DELETE FROM coverage_gaps WHERE startAtMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM coverage_gaps")
    suspend fun deleteAll()
}

@Dao
interface AnalysisTaskDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(task: AnalysisTaskEntity): Long

    @Query("SELECT * FROM analysis_tasks WHERE messageId = :messageId LIMIT 1")
    suspend fun getByMessageId(messageId: String): AnalysisTaskEntity?

    @Query("SELECT * FROM analysis_tasks WHERE state IN ('PENDING', 'RUNNING') ORDER BY priority DESC, createdAtMillis ASC, messageId ASC LIMIT :limit")
    suspend fun getRecoverableTasks(limit: Int = 500): List<AnalysisTaskEntity>

    @Query("SELECT * FROM analysis_tasks WHERE state = 'PENDING' AND (nextRetryAtMillis IS NULL OR nextRetryAtMillis <= :nowMillis) ORDER BY priority DESC, createdAtMillis ASC, messageId ASC LIMIT :limit")
    suspend fun getDuePendingTasks(nowMillis: Long, limit: Int = 128): List<AnalysisTaskEntity>

    @Query("SELECT MIN(nextRetryAtMillis) FROM analysis_tasks WHERE state = 'PENDING' AND nextRetryAtMillis IS NOT NULL")
    suspend fun getNextRetryTimeMillis(): Long?

    @Query("SELECT COUNT(*) FROM analysis_tasks WHERE state = 'PENDING'")
    suspend fun countPendingTasks(): Int

    @Query("UPDATE analysis_tasks SET state = 'RUNNING', updatedAtMillis = :nowMillis WHERE messageId = :messageId AND state = 'PENDING' AND (nextRetryAtMillis IS NULL OR nextRetryAtMillis <= :nowMillis)")
    suspend fun claimPendingTask(messageId: String, nowMillis: Long): Int

    @Query("SELECT * FROM analysis_tasks WHERE state = 'PENDING' AND conversationId = :conversationId ORDER BY createdAtMillis ASC, messageId ASC")
    suspend fun getPendingForConversation(conversationId: String): List<AnalysisTaskEntity>

    @Query("SELECT * FROM analysis_tasks WHERE ((:sessionId IS NULL AND sessionId IS NULL) OR sessionId = :sessionId) AND conversationId = :conversationId AND state = 'PENDING' ORDER BY createdAtMillis ASC, messageId ASC")
    suspend fun getPendingForSessionConversation(sessionId: String?, conversationId: String): List<AnalysisTaskEntity>

    @Query("UPDATE analysis_tasks SET state = :state, attempts = :attempts, lastError = :lastError, updatedAtMillis = :updatedAtMillis WHERE messageId = :messageId")
    suspend fun updateStatus(
        messageId: String,
        state: String,
        attempts: Int,
        lastError: String?,
        updatedAtMillis: Long
    )

    @Query("UPDATE analysis_tasks SET state = :state, attempts = :attempts, lastError = :lastError, nextRetryAtMillis = :nextRetryAtMillis, mergedIntoMessageId = :mergedIntoMessageId, updatedAtMillis = :updatedAtMillis WHERE messageId = :messageId")
    suspend fun updateTaskState(
        messageId: String,
        state: String,
        attempts: Int,
        lastError: String?,
        nextRetryAtMillis: Long?,
        mergedIntoMessageId: String?,
        updatedAtMillis: Long
    )

    @Query("UPDATE analysis_tasks SET state = 'EXPIRED', lastError = :reason, nextRetryAtMillis = NULL, updatedAtMillis = :updatedAtMillis WHERE sessionId = :sessionId AND state IN ('PENDING', 'RUNNING')")
    suspend fun expireTasksForSession(sessionId: String, reason: String, updatedAtMillis: Long)

    @Query("SELECT COUNT(*) FROM analysis_tasks WHERE sessionId = :sessionId AND state IN ('PENDING', 'RUNNING')")
    fun observePendingCountForSession(sessionId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM analysis_tasks WHERE sessionId = :sessionId AND state IN ('PENDING', 'RUNNING', 'FAILED', 'EXPIRED')")
    suspend fun countIncompleteTasksForSession(sessionId: String): Int

    @Query("SELECT COUNT(*) FROM analysis_tasks WHERE sessionId = :sessionId AND state = 'FAILED'")
    fun observeFailedCountForSession(sessionId: String): Flow<Int>

    @Query("DELETE FROM analysis_tasks WHERE updatedAtMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM analysis_tasks")
    suspend fun deleteAll()
}

@Dao
interface PersistentFollowUpDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PersistentFollowUpEntity)

    @Query("SELECT * FROM persistent_followups ORDER BY CASE WHEN status = 'ACTIVE' THEN 0 ELSE 1 END, COALESCE(deadlineAtMillis, 9223372036854775807) ASC, updatedAtMillis DESC")
    fun observeAll(): Flow<List<PersistentFollowUpEntity>>

    @Query("SELECT * FROM persistent_followups WHERE status = 'ACTIVE' ORDER BY COALESCE(deadlineAtMillis, 9223372036854775807) ASC")
    fun observeActive(): Flow<List<PersistentFollowUpEntity>>

    @Query("SELECT * FROM persistent_followups WHERE status = 'ACTIVE' ORDER BY COALESCE(deadlineAtMillis, 9223372036854775807) ASC")
    suspend fun getActive(): List<PersistentFollowUpEntity>

    @Query("SELECT * FROM persistent_followups WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PersistentFollowUpEntity?

    @Query("SELECT * FROM persistent_followups WHERE sourceEventId = :eventId LIMIT 1")
    suspend fun getBySourceEventId(eventId: String): PersistentFollowUpEntity?

    @Query("UPDATE persistent_followups SET status = :status, updatedAtMillis = :updatedAtMillis WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAtMillis: Long)

    @Query("UPDATE persistent_followups SET deadlineAtIso = :deadlineAtIso, deadlineAtMillis = :deadlineAtMillis, updatedAtMillis = :updatedAtMillis WHERE id = :id")
    suspend fun updateDeadline(id: String, deadlineAtIso: String?, deadlineAtMillis: Long?, updatedAtMillis: Long)

    @Query("UPDATE persistent_followups SET status = 'EXPIRED', updatedAtMillis = :updatedAtMillis WHERE status = 'ACTIVE' AND deadlineAtMillis IS NOT NULL AND deadlineAtMillis < :nowMillis")
    suspend fun expirePastDeadlines(nowMillis: Long, updatedAtMillis: Long)

    @Query("DELETE FROM persistent_followups WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM persistent_followups WHERE updatedAtMillis < :cutoffMillis AND status IN ('COMPLETED', 'CANCELLED', 'EXPIRED')")
    suspend fun deleteTerminalOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM persistent_followups")
    suspend fun deleteAll()
}

@Dao
interface AlarmExecutionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: AlarmExecutionRecordEntity)

    @Query("SELECT * FROM alarm_execution_records WHERE planId = :planId AND revision = :revision ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun getLatestForPlan(planId: String, revision: Int): AlarmExecutionRecordEntity?

    @Query("SELECT * FROM alarm_execution_records WHERE planId = :planId ORDER BY updatedAtMillis DESC LIMIT 1")
    suspend fun getLatestByPlanId(planId: String): AlarmExecutionRecordEntity?

    @Query("SELECT * FROM alarm_execution_records WHERE sessionId = :sessionId ORDER BY createdAtMillis DESC")
    fun observeForSession(sessionId: String): Flow<List<AlarmExecutionRecordEntity>>

    @Query("SELECT * FROM alarm_execution_records WHERE sessionId = :sessionId ORDER BY createdAtMillis ASC")
    suspend fun getForSessionSync(sessionId: String): List<AlarmExecutionRecordEntity>

    @Query("SELECT * FROM alarm_execution_records ORDER BY createdAtMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<AlarmExecutionRecordEntity>>

    @Query("SELECT * FROM alarm_execution_records ORDER BY createdAtMillis DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<AlarmExecutionRecordEntity>

    @Query("DELETE FROM alarm_execution_records WHERE updatedAtMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM alarm_execution_records WHERE id NOT IN (SELECT id FROM alarm_execution_records ORDER BY createdAtMillis DESC LIMIT :keepLimit)")
    suspend fun trimToLimit(keepLimit: Int = 200)

    @Query("DELETE FROM alarm_execution_records")
    suspend fun deleteAll()
}

@Dao
interface BriefingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIssue(issue: BriefingIssueEntity)

    @Query("SELECT * FROM briefing_issues WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getIssueBySessionId(sessionId: String): BriefingIssueEntity?

    @Query("SELECT * FROM briefing_issues WHERE sessionId = :sessionId LIMIT 1")
    fun observeIssueBySessionId(sessionId: String): Flow<BriefingIssueEntity?>

    @Query("SELECT * FROM briefing_issues ORDER BY restEndAtMillis DESC")
    fun observeAllIssues(): Flow<List<BriefingIssueEntity>>

    @Query("SELECT * FROM briefing_issues ORDER BY restEndAtMillis DESC")
    suspend fun getAllIssuesSync(): List<BriefingIssueEntity>

    @Query("SELECT * FROM briefing_issues ORDER BY restEndAtMillis DESC LIMIT 1")
    fun observeLatestIssue(): Flow<BriefingIssueEntity?>

    @Query("SELECT * FROM briefing_issues ORDER BY restEndAtMillis DESC LIMIT 1")
    suspend fun getLatestIssueSync(): BriefingIssueEntity?

    @Query("SELECT * FROM briefing_issues WHERE publicationDateIso = :dateIso ORDER BY restEndAtMillis DESC LIMIT 1")
    suspend fun getLatestIssueForDate(dateIso: String): BriefingIssueEntity?

    @Query("SELECT * FROM briefing_issues WHERE autoPresentedAtMillis IS NULL ORDER BY restEndAtMillis DESC LIMIT 1")
    suspend fun getLatestUnpresentedIssue(): BriefingIssueEntity?

    @Query("SELECT MAX(issueNumber) FROM briefing_issues")
    suspend fun getMaxIssueNumber(): Int?

    @Query("UPDATE briefing_issues SET isBookmarked = :bookmarked, updatedAtMillis = :updatedAtMillis WHERE sessionId = :sessionId")
    suspend fun updateIssueBookmarked(sessionId: String, bookmarked: Boolean, updatedAtMillis: Long)

    @Query("UPDATE briefing_issues SET isRead = :isRead, updatedAtMillis = :updatedAtMillis WHERE sessionId = :sessionId")
    suspend fun updateIssueRead(sessionId: String, isRead: Boolean, updatedAtMillis: Long)

    @Query("UPDATE briefing_issues SET autoPresentedAtMillis = :presentedAtMillis WHERE sessionId = :sessionId AND autoPresentedAtMillis IS NULL")
    suspend fun markAutoPresented(sessionId: String, presentedAtMillis: Long)

    @Query("UPDATE briefing_issues SET scrollAnchorIndex = :anchorIndex WHERE sessionId = :sessionId")
    suspend fun updateScrollAnchor(sessionId: String, anchorIndex: Int)

    @Query("DELETE FROM briefing_issues WHERE sessionId = :sessionId")
    suspend fun deleteIssueBySessionId(sessionId: String)

    @Query("DELETE FROM briefing_issues WHERE restEndAtMillis < :cutoffMillis")
    suspend fun deleteIssuesOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM briefing_issues")
    suspend fun deleteAllIssues()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: BriefingBookmarkEntity)

    @Query("SELECT * FROM briefing_bookmarks WHERE sessionId = :sessionId")
    fun observeBookmarksForSession(sessionId: String): Flow<List<BriefingBookmarkEntity>>

    @Query("SELECT * FROM briefing_bookmarks WHERE isBookmarked = 1 ORDER BY updatedAtMillis DESC")
    fun observeAllBookmarkedArticles(): Flow<List<BriefingBookmarkEntity>>

    @Query("SELECT * FROM briefing_bookmarks WHERE id = :id LIMIT 1")
    suspend fun getBookmarkById(id: String): BriefingBookmarkEntity?

    @Query("DELETE FROM briefing_bookmarks WHERE sessionId = :sessionId")
    suspend fun deleteBookmarksForSession(sessionId: String)

    @Query("DELETE FROM briefing_bookmarks WHERE updatedAtMillis < :cutoffMillis AND isBookmarked = 0")
    suspend fun deleteBookmarksOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM briefing_bookmarks")
    suspend fun deleteAllBookmarks()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: BriefingGenerationTaskEntity)

    @Query("SELECT * FROM briefing_generation_tasks WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getTaskBySessionId(sessionId: String): BriefingGenerationTaskEntity?

    @Query("SELECT * FROM briefing_generation_tasks WHERE state IN ('QUEUED', 'LOCAL_DONE', 'AI_RUNNING') ORDER BY createdAtMillis ASC")
    suspend fun getRecoverableTasks(): List<BriefingGenerationTaskEntity>

    @Query("DELETE FROM briefing_generation_tasks WHERE sessionId = :sessionId")
    suspend fun deleteTaskBySessionId(sessionId: String)

    @Query("DELETE FROM briefing_generation_tasks WHERE updatedAtMillis < :cutoffMillis")
    suspend fun deleteTasksOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM briefing_generation_tasks")
    suspend fun deleteAllTasks()
}
