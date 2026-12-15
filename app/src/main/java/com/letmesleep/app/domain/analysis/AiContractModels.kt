package com.letmesleep.app.domain.analysis

import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import kotlinx.serialization.Serializable

@Serializable
enum class TriState {
    YES,
    NO,
    UNKNOWN
}

@Serializable
enum class EventRisk {
    CRITICAL,
    HIGH,
    MEDIUM,
    LOW,
    UNKNOWN
}

@Serializable
enum class EventUrgency {
    IMMEDIATE,
    TIME_BOUND,
    CAN_WAIT,
    UNKNOWN
}

@Serializable
enum class EventStatus {
    OPEN,
    UPDATED,
    RESOLVED,
    CANCELLED,
    UNKNOWN
}

@Serializable
data class EstimatedDurationMinutes(
    val min: Int,
    val max: Int
)

@Serializable
data class AiDecisionResponse(
    val schemaVersion: String,
    val requestId: String,
    val sessionId: String,
    val eventId: String,
    val eventRevision: Int,
    val requiresUser: TriState,
    val risk: EventRisk,
    val urgency: EventUrgency,
    val eventStatus: EventStatus,
    val completionDeadlineAt: String? = null,
    val interventionDeadlineAt: String? = null,
    val estimatedDurationMinutes: EstimatedDurationMinutes? = null,
    val preparationRequired: TriState,
    val confidence: Double,
    val evidenceIds: List<String>,
    val deadlineEvidenceIds: List<String>,
    val resolutionEvidenceIds: List<String>,
    val reason: String,
    val uncertainty: List<String>
)

data class ContextMessageSnippet(
    val messageId: String,
    val senderLabel: String,
    val content: String,
    val receivedAtIso: String
)

data class EventAnalysisRequest(
    val requestId: String,
    val sessionId: String,
    val eventId: String,
    val eventRevision: Int,
    val currentTimeIso: String,
    val zoneId: String,
    val restMode: RestMode,
    val plannedEndTimeIso: String?,
    val appliedStrategy: PolicyStrategy,
    val conversationLabel: String,
    val messages: List<ContextMessageSnippet>
)

sealed interface AiCallResult {
    data class Success(val response: AiDecisionResponse, val modelUsed: String) : AiCallResult
    data class Failure(val reason: String, val isTimeoutOrRateLimit: Boolean = false) : AiCallResult
}

interface AiProvider {
    suspend fun analyze(request: EventAnalysisRequest): AiCallResult
    suspend fun testConnection(): Result<String>
}
