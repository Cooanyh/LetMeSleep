package com.letmesleep.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "rest_sessions",
    indices = [Index(value = ["state", "startAtMillis"])]
)
data class RestSessionEntity(
    @PrimaryKey val id: String,
    val mode: String, // NIGHT | NAP
    val guardMode: String, // REAL | SHADOW
    val startAtMillis: Long,
    val plannedEndAtMillis: Long?,
    val actualEndAtMillis: Long?,
    val state: String, // IDLE | STARTING | ACTIVE | ENDING | COMPLETED | DEGRADED | FAILED | RECOVERING
    val policySnapshotJson: String,
    val health: String, // HEALTHY | DEGRADED | UNKNOWN
    val watchIntentSnapshot: String? = null,
    val watchIntentOneTime: Boolean = false,
    val aiRequestCount: Int = 0,
    val aiSuccessCount: Int = 0,
    val aiFailureCount: Int = 0,
    val aiTimeoutCount: Int = 0,
    val aiRetryCount: Int = 0,
    val aiFallbackCount: Int = 0,
    val aiPromptTokens: Int? = null,
    val aiCompletionTokens: Int? = null,
    val aiTotalTokens: Int? = null
)

@Entity(
    tableName = "notification_records",
    indices = [
        Index(value = ["notificationKey", "postedAtMillis"]),
        Index(value = ["packageName", "postedAtMillis"]),
        Index(value = ["postedAtMillis"])
    ]
)
data class NotificationRecordEntity(
    @PrimaryKey val id: String,
    val packageName: String,
    val notificationKey: String,
    val postedAtMillis: Long,
    val visibility: String, // FULL | PARTIAL | MISSING
    val parserVersion: String
)

@Entity(
    tableName = "conversations",
    indices = [
        Index(value = ["app", "conversationKey"], unique = true),
        Index(value = ["app", "displayName", "identityConfidence"])
    ]
)
data class ConversationEntity(
    @PrimaryKey val id: String,
    val app: String, // WECHAT | QQ | OTHER
    val conversationKey: String,
    val type: String, // GROUP | PRIVATE | UNKNOWN
    val displayName: String,
    val identityConfidence: String // CONFIRMED | INFERRED | UNKNOWN
)

@Entity(
    tableName = "sender_aliases",
    indices = [Index(value = ["conversationId", "senderKey"], unique = true)]
)
data class SenderAliasEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val senderKey: String,
    val displayName: String,
    val identityConfidence: String, // CONFIRMED | INFERRED | UNKNOWN
    val userConfirmed: Boolean
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["conversationId", "receivedAtMillis"]),
        Index(value = ["fingerprint"]),
        Index(value = ["sessionId"]),
        Index(value = ["receivedAtMillis"]),
        Index(value = ["sessionId", "receivedAtMillis"]),
        Index(value = ["fingerprint", "receivedAtMillis"])
    ]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String?,
    val notificationRecordId: String,
    val conversationId: String,
    val senderId: String?,
    val senderLabel: String,
    val contentEncrypted: String,
    val visibility: String, // FULL | PARTIAL | MISSING
    val receivedAtMillis: Long,
    val fingerprint: String
)

@Entity(
    tableName = "source_policies",
    indices = [Index(value = ["scopeType", "scopeId", "mode"], unique = true)]
)
data class SourcePolicyEntity(
    @PrimaryKey val id: String,
    val scopeType: String, // GLOBAL | APP | CONVERSATION | CONFIRMED_CONTACT | CONVERSATION_SENDER
    val scopeId: String,
    val mode: String, // ALL | NIGHT | NAP
    val strategy: String, // ALWAYS_WAKE | HIGH_ATTENTION | SMART | LOW_ATTENTION | NEVER_WAKE
    val enabled: Boolean,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "events",
    indices = [
        Index(value = ["sessionId", "status"]),
        Index(value = ["sessionId", "conversationId", "status", "updatedAtMillis"]),
        Index(value = ["conversationId", "status", "updatedAtMillis"]),
        Index(value = ["sessionId", "updatedAtMillis"]),
        Index(value = ["updatedAtMillis"])
    ]
)
data class EventEntity(
    @PrimaryKey val id: String,
    val sessionId: String?,
    val conversationId: String,
    val title: String,
    val status: String, // OPEN | UPDATED | RESOLVED | CANCELLED | UNKNOWN
    val risk: String, // CRITICAL | HIGH | MEDIUM | LOW | UNKNOWN
    val urgency: String, // IMMEDIATE | TIME_BOUND | CAN_WAIT | UNKNOWN
    val completionDeadlineAtIso: String?,
    val interventionDeadlineAtIso: String?,
    val estimatedMaxMinutes: Int?,
    val revision: Int,
    val requiresUser: String, // YES | NO | UNKNOWN
    val reason: String,
    val updatedAtMillis: Long,
    val matchedWatchIntent: Boolean = false,
    val watchIntentEvidence: String? = null
)

@Entity(
    tableName = "event_evidences",
    primaryKeys = ["eventId", "messageId"],
    foreignKeys = [
        ForeignKey(
            entity = EventEntity::class,
            parentColumns = ["id"],
            childColumns = ["eventId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["messageId"])]
)
data class EventEvidenceEntity(
    val eventId: String,
    val messageId: String,
    val relationType: String // PRIMARY | DEADLINE | RESOLUTION | CONTEXT
)

@Entity(
    tableName = "decision_logs",
    indices = [
        Index(value = ["eventId", "createdAtMillis"]),
        Index(value = ["sessionId", "createdAtMillis"]),
        Index(value = ["createdAtMillis"])
    ]
)
data class DecisionLogEntity(
    @PrimaryKey val id: String,
    val requestId: String,
    val sessionId: String?,
    val eventId: String,
    val eventRevision: Int,
    val model: String,
    val outcome: String, // WAKE_IMMEDIATE | SCHEDULE_WAKE | DEFER_TO_SESSION_END | IGNORE_TO_SUMMARY | FALLBACK_CONSERVATIVE | STALE_DISCARDED
    val reason: String,
    val validationStatus: String, // VALID | INVALID_SCHEMA | INVALID_CROSS_FIELD | FALLBACK
    val action: String,
    val targetWakeAtMillis: Long?,
    val createdAtMillis: Long,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val totalTokens: Int? = null,
    val latencyMillis: Long? = null,
    val retryCount: Int = 0,
    val isTimeout: Boolean = false,
    val isRateLimited429: Boolean = false,
    val isStructuredFailure: Boolean = false
)

@Entity(
    tableName = "wake_plans",
    indices = [
        Index(value = ["sessionId", "state"]),
        Index(value = ["eventId"]),
        Index(value = ["state", "targetAtMillis"]),
        Index(value = ["sessionId", "targetAtMillis"])
    ]
)
data class WakePlanEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val eventId: String?,
    val planType: String, // EVENT_WAKE | SESSION_END
    val revision: Int,
    val targetAtMillis: Long,
    val latestSafeWakeAtMillis: Long?,
    val state: String, // PENDING | SCHEDULED | FIRING | ACKNOWLEDGED | CANCELLED | EXPIRED | FAILED
    val alarmIdentity: String,
    val title: String,
    val reason: String,
    val repeatCount: Int = 0
)

@Entity(
    tableName = "outbox_operations",
    indices = [Index(value = ["state", "createdAtMillis"])]
)
data class OutboxOperationEntity(
    @PrimaryKey val id: String,
    val operation: String, // SCHEDULE | CANCEL
    val payload: String,
    val state: String, // PENDING | DONE | FAILED
    val attempts: Int,
    val lastError: String?,
    val createdAtMillis: Long
)

@Entity(
    tableName = "coverage_gaps",
    indices = [
        Index(value = ["startAtMillis"]),
        Index(value = ["sessionId", "startAtMillis"])
    ]
)
data class CoverageGapEntity(
    @PrimaryKey val id: String,
    val sessionId: String?,
    val startAtMillis: Long,
    val endAtMillis: Long?,
    val cause: String,
    val severity: String // HIGH | MEDIUM | LOW
)

@Entity(
    tableName = "analysis_tasks",
    indices = [
        Index(value = ["state", "createdAtMillis"]),
        Index(value = ["conversationId", "state"]),
        Index(value = ["state", "nextRetryAtMillis", "priority", "createdAtMillis"])
    ]
)
data class AnalysisTaskEntity(
    @PrimaryKey val messageId: String,
    val sessionId: String?,
    val conversationId: String,
    val state: String, // PENDING | RUNNING | COMPLETED | FAILED | SKIPPED | EXPIRED
    val priority: Int, // 0=normal, 1=urgent fast path
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val nextRetryAtMillis: Long? = null,
    val mergedIntoMessageId: String? = null
)

@Entity(
    tableName = "alarm_execution_records",
    indices = [
        Index(value = ["sessionId", "createdAtMillis"]),
        Index(value = ["planId", "revision"], unique = true),
        Index(value = ["updatedAtMillis"])
    ]
)
data class AlarmExecutionRecordEntity(
    @PrimaryKey val id: String,
    val sessionId: String?,
    val planId: String,
    val revision: Int,
    val planType: String, // EVENT_WAKE | SESSION_END | TEST_ALARM
    val createdAtMillis: Long,
    val targetAtMillis: Long,
    val scheduleSuccess: Boolean? = null,
    val callbackArrivedAtMillis: Long? = null,
    val foregroundServiceStartedAtMillis: Long? = null,
    val audioStartedAtMillis: Long? = null,
    val audioFailureReason: String? = null,
    val screenStateAtTrigger: String = "UNKNOWN", // UNKNOWN | INTERACTIVE | NON_INTERACTIVE
    val ringingActivityShownAtMillis: Long? = null,
    val userStoppedAtMillis: Long? = null,
    val actualDelayMillis: Long? = null,
    val status: String, // REGISTERED | SYSTEM_TRIGGERED | AUDIO_PLAYED | USER_ACKNOWLEDGED | CANCELLED | EXPIRED | FAILED | IGNORED_STALE
    val terminationReason: String? = null,
    val updatedAtMillis: Long,
    val scheduledAtMillis: Long? = null,
    val audioRequestedAtMillis: Long? = null,
    val observableAudioStarted: Boolean? = null
)

@Entity(
    tableName = "persistent_followups",
    indices = [
        Index(value = ["status", "deadlineAtMillis"]),
        Index(value = ["sourceEventId"]),
        Index(value = ["conversationId", "status"])
    ]
)
data class PersistentFollowUpEntity(
    @PrimaryKey val id: String,
    val sourceEventId: String?,
    val sourceSessionId: String?,
    val conversationId: String,
    val conversationLabel: String,
    val title: String,
    val summary: String,
    val risk: String,
    val deadlineAtIso: String?,
    val deadlineAtMillis: Long?,
    val estimatedMaxMinutes: Int?,
    val status: String, // ACTIVE | COMPLETED | CANCELLED | EXPIRED
    val lastEvaluatedSessionId: String?,
    val lastEvaluationNote: String?,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "briefing_issues",
    indices = [
        Index(value = ["issueNumber"], unique = true),
        Index(value = ["publicationDateIso", "restEndAtMillis"]),
        Index(value = ["yearMonth", "restEndAtMillis"]),
        Index(value = ["restEndAtMillis"]),
        Index(value = ["isBookmarked", "restEndAtMillis"])
    ]
)
data class BriefingIssueEntity(
    @PrimaryKey val sessionId: String,
    val issueNumber: Int,
    val publicationDateIso: String, // yyyy-MM-dd
    val yearMonth: String, // yyyy-MM
    val restMode: String, // NIGHT | NAP
    val editionLabel: String,
    val greetingText: String,
    val restStartAtMillis: Long,
    val restEndAtMillis: Long,
    val generatedAtMillis: Long,
    val generationState: String, // PENDING | LOCAL_READY | AI_GENERATING | AI_READY | LOCAL_FALLBACK | FAILED
    val generationSource: String, // LOCAL | AI | LOCAL_FALLBACK
    val contentEncrypted: String,
    val isBookmarked: Boolean = false,
    val isRead: Boolean = false,
    val autoPresentedAtMillis: Long? = null,
    val scrollAnchorIndex: Int = 0,
    val generationRevision: Int = 1,
    val lastError: String? = null,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "briefing_bookmarks",
    indices = [
        Index(value = ["sessionId"]),
        Index(value = ["isBookmarked", "updatedAtMillis"])
    ]
)
data class BriefingBookmarkEntity(
    @PrimaryKey val id: String, // "$sessionId:$articleId"
    val sessionId: String,
    val articleId: String,
    val articleTitleEncrypted: String,
    val category: String,
    val isBookmarked: Boolean = false,
    val isRead: Boolean = false,
    val isHandled: Boolean = false,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "briefing_generation_tasks",
    indices = [
        Index(value = ["state", "updatedAtMillis"])
    ]
)
data class BriefingGenerationTaskEntity(
    @PrimaryKey val sessionId: String,
    val state: String, // QUEUED | LOCAL_DONE | AI_RUNNING | COMPLETED | FAILED | DELETED
    val generationRevision: Int = 1,
    val allowAiRetry: Boolean = true,
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)
