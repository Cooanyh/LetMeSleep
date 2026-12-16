package com.letmesleep.app.domain.briefing

import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode

data class BriefingSourceMessage(
    val messageId: String,
    val sessionId: String,
    val conversationId: String,
    val conversationLabel: String,
    val conversationType: String, // GROUP | PRIVATE | UNKNOWN
    val sourceApp: String, // WECHAT | QQ | OTHER
    val senderLabel: String,
    val content: String,
    val visibility: String, // FULL | PARTIAL | MISSING
    val receivedAtMillis: Long
)

data class BriefingSourceEvent(
    val eventId: String,
    val sessionId: String,
    val conversationId: String,
    val conversationLabel: String,
    val conversationType: String,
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
    val matchedWatchIntent: Boolean,
    val watchIntentEvidence: String?,
    val evidenceMessageIds: List<String>
)

data class BriefingSourceDecision(
    val decisionId: String,
    val eventId: String,
    val eventRevision: Int,
    val outcome: String,
    val action: String,
    val reason: String,
    val validationStatus: String,
    val targetWakeAtMillis: Long?,
    val createdAtMillis: Long
)

data class BriefingSourceWakePlan(
    val planId: String,
    val eventId: String?,
    val planType: String,
    val state: String,
    val targetAtMillis: Long,
    val title: String
)

data class BriefingSourceAlarmExecution(
    val planId: String,
    val planType: String,
    val status: String,
    val targetAtMillis: Long,
    val audioStartedAtMillis: Long?,
    val userStoppedAtMillis: Long?
)

data class BriefingSourceGap(
    val gapId: String,
    val startAtMillis: Long,
    val endAtMillis: Long?,
    val cause: String,
    val severity: String
)

data class BriefingFollowUpLink(
    val followUpId: String,
    val sourceEventId: String,
    val sourceSessionId: String,
    val priorIssueNumber: Int? = null,
    val title: String,
    val conversationId: String,
    val conversationLabel: String,
    val lastEvaluatedAtMillis: Long
)

data class BriefingSessionContext(
    val sessionId: String,
    val restMode: RestMode,
    val guardMode: GuardMode,
    val startAtMillis: Long,
    val plannedEndAtMillis: Long? = null,
    val endAtMillis: Long,
    val userNickname: String = "",
    val watchIntent: String = "",
    val messages: List<BriefingSourceMessage> = emptyList(),
    val events: List<BriefingSourceEvent> = emptyList(),
    val decisions: List<BriefingSourceDecision> = emptyList(),
    val wakePlans: List<BriefingSourceWakePlan> = emptyList(),
    val alarmExecutions: List<BriefingSourceAlarmExecution> = emptyList(),
    val coverageGaps: List<BriefingSourceGap> = emptyList(),
    val activeFollowUps: List<BriefingFollowUpLink> = emptyList(),
    val totalEventLinkedEvidenceCount: Map<String, Int> = emptyMap(),
    val aiFallbackCount: Int = 0,
    val incompleteAnalysisCount: Int = 0,
    val blockedConversationIds: Set<String> = emptySet(),
    val privacyLevel: String = "STANDARD",
    val redactBeforeAi: Boolean = true
) {
    val allowedEventIds: Set<String>
        get() = events.filter { it.sessionId == sessionId }.map { it.eventId }.toSet()

    val allowedMessageIds: Set<String>
        get() = messages.filter { it.sessionId == sessionId }.map { it.messageId }.toSet()

    val cloudAllowedMessageIds: Set<String>
        get() = messages
            .filter { it.sessionId == sessionId && it.conversationId !in blockedConversationIds }
            .map { it.messageId }
            .toSet()

    val cloudAllowedEventIds: Set<String>
        get() = events
            .filter { it.sessionId == sessionId && it.conversationId !in blockedConversationIds }
            .map { it.eventId }
            .toSet()
}
