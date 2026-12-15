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

    @Query("SELECT * FROM rest_sessions ORDER BY startAtMillis DESC LIMIT 1")
    fun observeLatestSession(): Flow<RestSessionEntity?>

    @Query("SELECT * FROM rest_sessions ORDER BY startAtMillis DESC LIMIT :limit")
    fun observeRecentSessions(limit: Int = 10): Flow<List<RestSessionEntity>>

    @Query("SELECT * FROM rest_sessions WHERE id = :id")
    suspend fun getById(id: String): RestSessionEntity?

    @Query("SELECT * FROM rest_sessions WHERE startAtMillis >= :sinceMillis ORDER BY startAtMillis DESC")
    suspend fun getSessionsSince(sinceMillis: Long): List<RestSessionEntity>

    @Query("DELETE FROM rest_sessions WHERE startAtMillis < :cutoffMillis AND state IN ('COMPLETED', 'FAILED')")
    suspend fun deleteOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM rest_sessions")
    suspend fun deleteAll()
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

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY receivedAtMillis DESC LIMIT 10")
    suspend fun getRecentMessagesForConversation(conversationId: String): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId AND receivedAtMillis >= :sinceMillis ORDER BY receivedAtMillis DESC LIMIT 10")
    suspend fun getRecentMessagesForConversationSince(conversationId: String, sinceMillis: Long): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM messages WHERE receivedAtMillis >= :sinceMillis")
    suspend fun countMessagesSince(sinceMillis: Long): Int

    @Query("DELETE FROM messages WHERE receivedAtMillis < :cutoffMillis")
    suspend fun deleteMessagesOlderThan(cutoffMillis: Long)

    @Query("DELETE FROM notification_records WHERE postedAtMillis < :cutoffMillis")
    suspend fun deleteRecordsOlderThan(cutoffMillis: Long)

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

    @Insert(onConflict = OnConflictStrategy.IGNORE)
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

    @Query("SELECT m.* FROM messages m INNER JOIN event_evidences ee ON m.id = ee.messageId WHERE ee.eventId = :eventId ORDER BY m.receivedAtMillis ASC")
    suspend fun getEvidenceMessagesForEvent(eventId: String): List<MessageEntity>

    @Query("SELECT * FROM events WHERE sessionId = :sessionId ORDER BY updatedAtMillis DESC")
    fun observeEventsForSession(sessionId: String): Flow<List<EventEntity>>

    @Query("SELECT * FROM events ORDER BY updatedAtMillis DESC LIMIT 100")
    fun observeRecentEvents(): Flow<List<EventEntity>>

    @Query("SELECT * FROM decision_logs ORDER BY createdAtMillis DESC LIMIT 100")
    fun observeRecentDecisions(): Flow<List<DecisionLogEntity>>

    @Query("SELECT * FROM decision_logs WHERE sessionId = :sessionId ORDER BY createdAtMillis DESC")
    fun observeDecisionsForSession(sessionId: String): Flow<List<DecisionLogEntity>>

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

    @Query("SELECT * FROM wake_plans WHERE eventId = :eventId AND state IN ('PENDING', 'SCHEDULED')")
    suspend fun getActivePlansForEvent(eventId: String): List<WakePlanEntity>

    @Query("SELECT * FROM wake_plans WHERE sessionId = :sessionId AND state IN ('PENDING', 'SCHEDULED')")
    suspend fun getActivePlansForSession(sessionId: String): List<WakePlanEntity>

    @Query("SELECT * FROM wake_plans WHERE state IN ('PENDING', 'SCHEDULED') ORDER BY targetAtMillis ASC")
    fun observeActivePlans(): Flow<List<WakePlanEntity>>

    @Query("SELECT * FROM wake_plans WHERE sessionId = :sessionId ORDER BY targetAtMillis ASC")
    fun observePlansForSession(sessionId: String): Flow<List<WakePlanEntity>>

    @Query("SELECT * FROM outbox_operations WHERE state = 'PENDING' ORDER BY createdAtMillis ASC")
    suspend fun getPendingOutbox(): List<OutboxOperationEntity>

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

    @Query("SELECT * FROM coverage_gaps WHERE sessionId = :sessionId ORDER BY startAtMillis DESC")
    fun observeForSession(sessionId: String): Flow<List<CoverageGapEntity>>

    @Query("SELECT COUNT(*) FROM coverage_gaps WHERE startAtMillis >= :sinceMillis")
    suspend fun countGapsSince(sinceMillis: Long): Int

    @Query("UPDATE coverage_gaps SET endAtMillis = :endAtMillis WHERE endAtMillis IS NULL")
    suspend fun closeOpenGaps(endAtMillis: Long)

    @Query("DELETE FROM coverage_gaps")
    suspend fun deleteAll()
}
