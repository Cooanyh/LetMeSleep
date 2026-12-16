package com.letmesleep.app.data.feedback

import android.content.Context
import com.letmesleep.app.domain.policy.PolicyStrategy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class WakeFeedbackType {
    CORRECT_WAKE,
    FALSE_WAKE,
    MISSED_WAKE
}

@Serializable
enum class FeedbackReasonCode(val label: String) {
    NOT_FOR_ME("与我无关"),
    ALREADY_HANDLED("已经处理"),
    WRONG_TIME("时间判断错误"),
    COULD_WAKE_LATER("可以晚一点叫醒"),
    NORMAL_GROUP_NOTICE("普通群通知"),
    ROUTINE_CLASS_REMINDER("常规课前叮嘱"),
    DUPLICATE_MESSAGE("重复消息"),
    PREFER_AFTER_WAKE("希望醒来后处理"),
    SHOULD_HAVE_REMINDED("应该提醒但没有提醒"),
    OTHER("其他原因")
}

@Serializable
data class WakeFeedbackRecord(
    val eventId: String,
    val conversationId: String,
    val feedbackType: WakeFeedbackType,
    val createdAtMillis: Long,
    val reasonCode: FeedbackReasonCode? = null,
    val reasonNote: String = "",
    val eventTitle: String = ""
)

@Serializable
enum class SuggestionDecisionState {
    ACCEPTED,
    REJECTED,
    REVERTED
}

@Serializable
data class FeedbackSuggestionActionLog(
    val suggestionId: String,
    val conversationId: String,
    val state: SuggestionDecisionState,
    val suggestedStrategy: String,
    val previousPolicyId: String? = null,
    val previousStrategy: String? = null,
    val previousEnabled: Boolean? = null,
    val appliedPolicyId: String? = null,
    val updatedAtMillis: Long
)

class GuardFeedbackRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _records = MutableStateFlow(loadRecords())
    val records: StateFlow<List<WakeFeedbackRecord>> = _records.asStateFlow()

    private val _suggestionLogs = MutableStateFlow(loadSuggestionLogs())
    val suggestionLogs: StateFlow<List<FeedbackSuggestionActionLog>> = _suggestionLogs.asStateFlow()

    @Synchronized
    fun recordFeedback(
        eventId: String,
        conversationId: String,
        type: WakeFeedbackType,
        reasonCode: FeedbackReasonCode? = null,
        reasonNote: String = "",
        eventTitle: String = ""
    ) {
        val updated = (_records.value.filterNot { it.eventId == eventId } + WakeFeedbackRecord(
            eventId = eventId,
            conversationId = conversationId,
            feedbackType = type,
            createdAtMillis = System.currentTimeMillis(),
            reasonCode = reasonCode,
            reasonNote = reasonNote.trim().take(120),
            eventTitle = eventTitle.trim().take(60)
        )).takeLast(MAX_RECORDS)
        _records.value = updated
        prefs.edit().putString(KEY_RECORDS, json.encodeToString(updated)).apply()
    }

    @Synchronized
    fun recordSuggestionAction(log: FeedbackSuggestionActionLog) {
        val updated = (_suggestionLogs.value.filterNot { it.suggestionId == log.suggestionId } + log).takeLast(100)
        _suggestionLogs.value = updated
        prefs.edit().putString(KEY_SUGGESTION_LOGS, json.encodeToString(updated)).apply()
    }

    @Synchronized
    fun purgeOlderThan(cutoffMillis: Long) {
        val keptRecords = _records.value.filter { it.createdAtMillis >= cutoffMillis }
        val keptLogs = _suggestionLogs.value.filter { it.updatedAtMillis >= cutoffMillis }
        if (keptRecords.size != _records.value.size || keptLogs.size != _suggestionLogs.value.size) {
            _records.value = keptRecords
            _suggestionLogs.value = keptLogs
            prefs.edit()
                .putString(KEY_RECORDS, json.encodeToString(keptRecords))
                .putString(KEY_SUGGESTION_LOGS, json.encodeToString(keptLogs))
                .apply()
        }
    }

    @Synchronized
    fun clearAll() {
        _records.value = emptyList()
        _suggestionLogs.value = emptyList()
        prefs.edit()
            .remove(KEY_RECORDS)
            .remove(KEY_SUGGESTION_LOGS)
            .apply()
    }

    private fun loadRecords(): List<WakeFeedbackRecord> {
        val raw = prefs.getString(KEY_RECORDS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<WakeFeedbackRecord>>(raw) }.getOrDefault(emptyList())
    }

    private fun loadSuggestionLogs(): List<FeedbackSuggestionActionLog> {
        val raw = prefs.getString(KEY_SUGGESTION_LOGS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<FeedbackSuggestionActionLog>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "letmesleep_feedback_store"
        private const val KEY_RECORDS = "wake_feedback_records"
        private const val KEY_SUGGESTION_LOGS = "feedback_suggestion_logs"
        private const val MAX_RECORDS = 300
    }
}
