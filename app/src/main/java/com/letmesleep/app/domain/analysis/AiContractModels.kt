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
    val preparationRequired: TriState = TriState.UNKNOWN,
    val confidence: Double = 0.5,
    val evidenceIds: List<String> = emptyList(),
    val deadlineEvidenceIds: List<String> = emptyList(),
    val resolutionEvidenceIds: List<String> = emptyList(),
    val reason: String,
    val uncertainty: List<String> = emptyList()
)

@Serializable
data class UserProfileContext(
    val aliases: String = "",
    val groups: String = "",
    val roles: String = "",
    val locations: String = "",
    val extraContext: String = ""
) {
    fun isEmpty(): Boolean =
        aliases.isBlank() && groups.isBlank() && roles.isBlank() && locations.isBlank() && extraContext.isBlank()

    fun keywords(): List<String> = listOf(aliases, groups, roles, locations)
        .flatMap { it.split('、', ',', '，', ';', '；', '\n', ' ') }
        .map { it.trim() }
        .filter { it.length >= 2 }
        .distinct()
}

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
    val messages: List<ContextMessageSnippet>,
    val userProfile: UserProfileContext = UserProfileContext()
)

sealed interface AiCallResult {
    data class Success(val response: AiDecisionResponse, val modelUsed: String) : AiCallResult
    data class Failure(val reason: String, val isTimeoutOrRateLimit: Boolean = false) : AiCallResult
}

interface AiProvider {
    suspend fun analyze(request: EventAnalysisRequest): AiCallResult
    suspend fun testConnection(): Result<String>
}
