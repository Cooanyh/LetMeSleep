package com.letmesleep.app.data.feedback

import android.content.Context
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
data class WakeFeedbackRecord(
    val eventId: String,
    val conversationId: String,
    val feedbackType: WakeFeedbackType,
    val createdAtMillis: Long
)

class GuardFeedbackRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _records = MutableStateFlow(loadRecords())
    val records: StateFlow<List<WakeFeedbackRecord>> = _records.asStateFlow()

    @Synchronized
    fun recordFeedback(eventId: String, conversationId: String, type: WakeFeedbackType) {
        val updated = (_records.value.filterNot { it.eventId == eventId } + WakeFeedbackRecord(
            eventId = eventId,
            conversationId = conversationId,
            feedbackType = type,
            createdAtMillis = System.currentTimeMillis()
        )).takeLast(MAX_RECORDS)
        _records.value = updated
        prefs.edit().putString(KEY_RECORDS, json.encodeToString(updated)).apply()
    }

    private fun loadRecords(): List<WakeFeedbackRecord> {
        val raw = prefs.getString(KEY_RECORDS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<WakeFeedbackRecord>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS_NAME = "letmesleep_feedback_store"
        private const val KEY_RECORDS = "wake_feedback_records"
        private const val MAX_RECORDS = 300
    }
}
