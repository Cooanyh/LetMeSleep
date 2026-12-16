package com.letmesleep.app.domain.analysis

import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

object FlexibleStringListSerializer : KSerializer<List<String>> {
    private val delegate = ListSerializer(String.serializer())
    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: List<String>) {
        delegate.serialize(encoder, value)
    }

    override fun deserialize(decoder: Decoder): List<String> {
        val jsonDecoder = decoder as? JsonDecoder ?: return delegate.deserialize(decoder)
        return when (val element = jsonDecoder.decodeJsonElement()) {
            is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.content?.takeIf { s -> s.isNotBlank() } }
            is JsonPrimitive -> element.content.trim().takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
            is JsonNull -> emptyList()
            else -> emptyList()
        }
    }
}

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
    @Serializable(with = FlexibleStringListSerializer::class)
    val evidenceIds: List<String> = emptyList(),
    @Serializable(with = FlexibleStringListSerializer::class)
    val deadlineEvidenceIds: List<String> = emptyList(),
    @Serializable(with = FlexibleStringListSerializer::class)
    val resolutionEvidenceIds: List<String> = emptyList(),
    val reason: String,
    @Serializable(with = FlexibleStringListSerializer::class)
    val uncertainty: List<String> = emptyList(),
    val matchedEventId: String? = null,
    val eventTitle: String? = null,
    val matchedWatchIntent: Boolean = false,
    val watchIntentEvidence: String? = null
)

@Serializable
data class ActiveEventSummary(
    val eventId: String,
    val title: String,
    val status: String,
    val risk: String,
    val completionDeadlineAt: String? = null,
    val reason: String
)

@Serializable
data class ScheduleSlot(
    val id: String = "",
    val dayOfWeek: Int = 1, // 1=Monday .. 7=Sunday, 0=Every day
    val startTime: String = "08:00",
    val endTime: String = "09:40",
    val label: String = "",
    val enabled: Boolean = true
)

@Serializable
data class SpecialDateException(
    val id: String = "",
    val dateIso: String = "", // yyyy-MM-dd
    val isDayOff: Boolean = true,
    val note: String = ""
)

@Serializable
data class UserProfileContext(
    val aliases: String = "",
    val groups: String = "",
    val roles: String = "",
    val locations: String = "",
    val extraContext: String = "",
    val enableScheduleInAi: Boolean = true,
    val workdays: List<Int> = listOf(1, 2, 3, 4, 5),
    val normalWakeTime: String = "07:30",
    val morningPrepMinutes: Int = 15,
    val commuteMinutes: Int = 15,
    val weeklySchedule: List<ScheduleSlot> = emptyList(),
    val specialExceptions: List<SpecialDateException> = emptyList()
) {
    fun isEmpty(): Boolean =
        aliases.isBlank() && groups.isBlank() && roles.isBlank() && locations.isBlank() &&
            extraContext.isBlank() && weeklySchedule.isEmpty() && specialExceptions.isEmpty()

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
    val userProfile: UserProfileContext = UserProfileContext(),
    val activeEvents: List<ActiveEventSummary> = emptyList(),
    val isPrivateChat: Boolean = false,
    val watchIntent: String = "",
    val allowCloudAi: Boolean = true,
    val sensitivityPreset: String = "BALANCED",
    val relevantScheduleSummary: String? = null,
    val batchMessageIds: Set<String> = emptySet()
)

data class AiTokenUsage(
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int
)

sealed interface AiCallResult {
    data class Success(
        val response: AiDecisionResponse,
        val modelUsed: String,
        val tokenUsage: AiTokenUsage? = null,
        val retryCount: Int = 0
    ) : AiCallResult

    data class Failure(
        val reason: String,
        val isTimeoutOrRateLimit: Boolean = false,
        val retryCount: Int = 0
    ) : AiCallResult
}

interface AiProvider {
    suspend fun analyze(request: EventAnalysisRequest): AiCallResult
    suspend fun testConnection(): Result<String>
}
