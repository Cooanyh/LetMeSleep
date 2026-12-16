package com.letmesleep.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "letmesleep_prefs")

data class AppSettings(
    val listenWeChat: Boolean = true,
    val listenQq: Boolean = true,
    val listenOther: Boolean = false,
    val aiBaseUrl: String = "",
    val aiModel: String = "gpt-4o-mini",
    val aiApiKeyEncrypted: String = "",
    val aiTimeoutSeconds: Int = 20,
    val aiCloudConsentGranted: Boolean = false,
    val aiConsentBaseUrl: String = "",
    val nightPrepMinutes: Int = 15,
    val nightBufferMinutes: Int = 15,
    val napPrepMinutes: Int = 5,
    val napBufferMinutes: Int = 10,
    val attentionWindowMinutes: Int = 60,
    val rawRetentionDays: Int = 7,
    val summaryRetentionDays: Int = 30,
    val userProfileEncryptedJson: String = "",
    val nightWakeHour: Int = 7,
    val nightWakeMinute: Int = 30,
    val nightManualEnd: Boolean = false,
    val napDurationMinutes: Int = 30,
    val lastRestMode: String = "NIGHT",
    val lastGuardMode: String = "SHADOW",
    val lockscreenAlarmVerifiedAtMillis: Long = 0L,
    val dndAlarmVerifiedAtMillis: Long = 0L,
    val verificationCapabilityFingerprint: String = "",
    val watchIntentText: String = "",
    val watchIntentOneTime: Boolean = true,
    val savedWatchIntents: List<String> = emptyList(),
    val guardSensitivityPreset: String = "BALANCED",
    val redactSensitiveBeforeAi: Boolean = true,
    val privacyLevel: String = "STANDARD", // STANDARD | STRICT | LOCAL_ONLY
    val captureOnlyDuringRest: Boolean = true,
    val hideContentOnLockscreen: Boolean = false,
    val aiBlockedConversationIds: Set<String> = emptySet(),
    val maxAiCallsPerSession: Int = 30,
    val aiInputPricePerMillion: Double? = null,
    val aiOutputPricePerMillion: Double? = null,
    val aiPriceCurrency: String = "CNY",
    val dndCallAllowMode: String = "ANYONE",
    val dndAllowRepeatCallers: Boolean = true,
    val briefingThemeMode: String = "FOLLOW_SYSTEM", // FOLLOW_SYSTEM | DAY_PAPER | NIGHT_INK
    val briefingReadingMode: String = "STANDARD", // QUICK | STANDARD | DEEP
    val aiBriefingCloudConsentGranted: Boolean = false,
    val lastBriefingIssueNumber: Int = 0
)

class AppSettingsRepository(private val context: Context) {

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val storedBaseUrl = prefs[KEY_AI_BASE_URL] ?: ""
        val storedConsent = prefs[KEY_AI_CONSENT] ?: false
        val storedConsentUrl = prefs[KEY_AI_CONSENT_BASE_URL] ?: ""
        val effectiveConsent = storedConsent && (
            storedConsentUrl.isBlank() ||
                normalizeConsentBaseUrl(storedBaseUrl) == storedConsentUrl
            )
        AppSettings(
            listenWeChat = prefs[KEY_LISTEN_WECHAT] ?: true,
            listenQq = prefs[KEY_LISTEN_QQ] ?: true,
            listenOther = prefs[KEY_LISTEN_OTHER] ?: false,
            aiBaseUrl = storedBaseUrl,
            aiModel = prefs[KEY_AI_MODEL] ?: "gpt-4o-mini",
            aiApiKeyEncrypted = prefs[KEY_AI_API_KEY_ENC] ?: "",
            aiTimeoutSeconds = prefs[KEY_AI_TIMEOUT] ?: 20,
            aiCloudConsentGranted = effectiveConsent,
            aiConsentBaseUrl = storedConsentUrl,
            nightPrepMinutes = prefs[KEY_NIGHT_PREP] ?: 15,
            nightBufferMinutes = prefs[KEY_NIGHT_BUFFER] ?: 15,
            napPrepMinutes = prefs[KEY_NAP_PREP] ?: 5,
            napBufferMinutes = prefs[KEY_NAP_BUFFER] ?: 10,
            attentionWindowMinutes = prefs[KEY_ATTENTION_WINDOW] ?: 60,
            rawRetentionDays = prefs[KEY_RAW_RETENTION_DAYS] ?: 7,
            summaryRetentionDays = prefs[KEY_SUMMARY_RETENTION_DAYS] ?: 30,
            userProfileEncryptedJson = prefs[KEY_USER_PROFILE_ENC] ?: "",
            nightWakeHour = (prefs[KEY_NIGHT_WAKE_HOUR] ?: 7).coerceIn(0, 23),
            nightWakeMinute = (prefs[KEY_NIGHT_WAKE_MINUTE] ?: 30).coerceIn(0, 59),
            nightManualEnd = prefs[KEY_NIGHT_MANUAL_END] ?: false,
            napDurationMinutes = (prefs[KEY_NAP_DURATION_MIN] ?: 30).coerceIn(1, 360),
            lastRestMode = prefs[KEY_LAST_REST_MODE] ?: "NIGHT",
            lastGuardMode = prefs[KEY_LAST_GUARD_MODE] ?: "SHADOW",
            lockscreenAlarmVerifiedAtMillis = prefs[KEY_LOCKSCREEN_ALARM_VERIFIED_AT] ?: 0L,
            dndAlarmVerifiedAtMillis = prefs[KEY_DND_ALARM_VERIFIED_AT] ?: 0L,
            verificationCapabilityFingerprint = prefs[KEY_VERIFICATION_FINGERPRINT] ?: "",
            watchIntentText = prefs[KEY_WATCH_INTENT] ?: "",
            watchIntentOneTime = prefs[KEY_WATCH_INTENT_ONE_TIME] ?: true,
            savedWatchIntents = (prefs[KEY_SAVED_WATCH_INTENTS] ?: emptySet()).toList().sorted(),
            guardSensitivityPreset = prefs[KEY_GUARD_SENSITIVITY] ?: "BALANCED",
            redactSensitiveBeforeAi = prefs[KEY_REDACT_BEFORE_AI] ?: true,
            privacyLevel = prefs[KEY_PRIVACY_LEVEL] ?: "STANDARD",
            captureOnlyDuringRest = prefs[KEY_CAPTURE_ONLY_DURING_REST] ?: true,
            hideContentOnLockscreen = prefs[KEY_HIDE_ON_LOCKSCREEN] ?: false,
            aiBlockedConversationIds = prefs[KEY_AI_BLOCKED_CONV_IDS] ?: emptySet(),
            maxAiCallsPerSession = (prefs[KEY_MAX_AI_CALLS_PER_SESSION] ?: 30).coerceIn(1, 200),
            aiInputPricePerMillion = prefs[KEY_AI_INPUT_PRICE_PER_M]?.takeIf { it >= 0.0 },
            aiOutputPricePerMillion = prefs[KEY_AI_OUTPUT_PRICE_PER_M]?.takeIf { it >= 0.0 },
            aiPriceCurrency = prefs[KEY_AI_PRICE_CURRENCY] ?: "CNY",
            dndCallAllowMode = prefs[KEY_DND_CALL_ALLOW_MODE] ?: "ANYONE",
            dndAllowRepeatCallers = prefs[KEY_DND_ALLOW_REPEAT_CALLERS] ?: true,
            briefingThemeMode = prefs[KEY_BRIEFING_THEME_MODE] ?: "FOLLOW_SYSTEM",
            briefingReadingMode = prefs[KEY_BRIEFING_READING_MODE] ?: "STANDARD",
            aiBriefingCloudConsentGranted = prefs[KEY_AI_BRIEFING_CLOUD_CONSENT] ?: false,
            lastBriefingIssueNumber = (prefs[KEY_LAST_BRIEFING_ISSUE_NUMBER] ?: 0).coerceAtLeast(0)
        )
    }

    suspend fun setSourceEnabled(wechat: Boolean? = null, qq: Boolean? = null, other: Boolean? = null) {
        context.dataStore.edit { prefs ->
            wechat?.let { prefs[KEY_LISTEN_WECHAT] = it }
            qq?.let { prefs[KEY_LISTEN_QQ] = it }
            other?.let { prefs[KEY_LISTEN_OTHER] = it }
        }
    }

    suspend fun updateAiConfig(
        baseUrl: String,
        model: String,
        apiKeyEncrypted: String?,
        timeoutSeconds: Int,
        consentGranted: Boolean,
        consentConfirmedForBaseUrl: String? = null
    ) {
        context.dataStore.edit { prefs ->
            val normalizedTarget = normalizeConsentBaseUrl(baseUrl)
            val prevConsentUrl = prefs[KEY_AI_CONSENT_BASE_URL] ?: ""
            val urlChangedWithoutReconsent = prevConsentUrl.isNotBlank() &&
                normalizedTarget != prevConsentUrl &&
                normalizeConsentBaseUrl(consentConfirmedForBaseUrl.orEmpty()) != normalizedTarget
            val finalConsent = if (urlChangedWithoutReconsent) false else consentGranted

            prefs[KEY_AI_BASE_URL] = baseUrl.trim()
            prefs[KEY_AI_MODEL] = model.trim()
            if (apiKeyEncrypted != null) {
                prefs[KEY_AI_API_KEY_ENC] = apiKeyEncrypted
            }
            prefs[KEY_AI_TIMEOUT] = timeoutSeconds.coerceIn(5, 60)
            prefs[KEY_AI_CONSENT] = finalConsent
            if (finalConsent && normalizedTarget.isNotBlank()) {
                prefs[KEY_AI_CONSENT_BASE_URL] = normalizedTarget
            } else {
                prefs.remove(KEY_AI_CONSENT_BASE_URL)
            }
        }
    }

    suspend fun updateBuffers(
        nightPrep: Int,
        nightBuffer: Int,
        napPrep: Int,
        napBuffer: Int,
        attentionWindow: Int
    ) {
        context.dataStore.edit { prefs ->
            prefs[KEY_NIGHT_PREP] = nightPrep.coerceIn(0, 120)
            prefs[KEY_NIGHT_BUFFER] = nightBuffer.coerceIn(0, 120)
            prefs[KEY_NAP_PREP] = napPrep.coerceIn(0, 60)
            prefs[KEY_NAP_BUFFER] = napBuffer.coerceIn(0, 60)
            prefs[KEY_ATTENTION_WINDOW] = attentionWindow.coerceIn(10, 240)
        }
    }

    suspend fun updateRetention(rawDays: Int, summaryDays: Int) {
        context.dataStore.edit { prefs ->
            prefs[KEY_RAW_RETENTION_DAYS] = rawDays.coerceIn(1, 30)
            prefs[KEY_SUMMARY_RETENTION_DAYS] = summaryDays.coerceIn(1, 90)
        }
    }

    suspend fun updateUserProfile(encryptedJson: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_USER_PROFILE_ENC] = encryptedJson
        }
    }

    suspend fun updateRestPreferences(
        nightWakeHour: Int? = null,
        nightWakeMinute: Int? = null,
        nightManualEnd: Boolean? = null,
        napDurationMinutes: Int? = null,
        lastRestMode: String? = null,
        lastGuardMode: String? = null
    ) {
        context.dataStore.edit { prefs ->
            nightWakeHour?.let { prefs[KEY_NIGHT_WAKE_HOUR] = it.coerceIn(0, 23) }
            nightWakeMinute?.let { prefs[KEY_NIGHT_WAKE_MINUTE] = it.coerceIn(0, 59) }
            nightManualEnd?.let { prefs[KEY_NIGHT_MANUAL_END] = it }
            napDurationMinutes?.let { prefs[KEY_NAP_DURATION_MIN] = it.coerceIn(1, 360) }
            lastRestMode?.let { prefs[KEY_LAST_REST_MODE] = it }
            lastGuardMode?.let { prefs[KEY_LAST_GUARD_MODE] = it }
        }
    }

    suspend fun updateWatchIntent(text: String, oneTime: Boolean? = null) {
        context.dataStore.edit { prefs ->
            prefs[KEY_WATCH_INTENT] = text.trim()
            oneTime?.let { prefs[KEY_WATCH_INTENT_ONE_TIME] = it }
        }
    }

    suspend fun clearWatchIntentIfOneTime() {
        context.dataStore.edit { prefs ->
            val oneTime = prefs[KEY_WATCH_INTENT_ONE_TIME] ?: true
            if (oneTime) {
                prefs[KEY_WATCH_INTENT] = ""
            }
        }
    }

    suspend fun saveWatchIntentPreset(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        context.dataStore.edit { prefs ->
            val existing = prefs[KEY_SAVED_WATCH_INTENTS]?.toMutableSet() ?: mutableSetOf()
            existing.add(clean)
            if (existing.size > 8) {
                val trimmed = existing.toList().takeLast(8).toSet()
                prefs[KEY_SAVED_WATCH_INTENTS] = trimmed
            } else {
                prefs[KEY_SAVED_WATCH_INTENTS] = existing
            }
        }
    }

    suspend fun removeWatchIntentPreset(text: String) {
        context.dataStore.edit { prefs ->
            val existing = prefs[KEY_SAVED_WATCH_INTENTS]?.toMutableSet() ?: mutableSetOf()
            existing.remove(text)
            prefs[KEY_SAVED_WATCH_INTENTS] = existing
        }
    }

    suspend fun updateGuardSensitivity(preset: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_GUARD_SENSITIVITY] = preset
        }
    }

    suspend fun updatePrivacyControls(
        redactBeforeAi: Boolean? = null,
        captureOnlyDuringRest: Boolean? = null,
        hideOnLockscreen: Boolean? = null,
        privacyLevel: String? = null
    ) {
        context.dataStore.edit { prefs ->
            redactBeforeAi?.let { prefs[KEY_REDACT_BEFORE_AI] = it }
            captureOnlyDuringRest?.let { prefs[KEY_CAPTURE_ONLY_DURING_REST] = it }
            hideOnLockscreen?.let { prefs[KEY_HIDE_ON_LOCKSCREEN] = it }
            privacyLevel?.let { prefs[KEY_PRIVACY_LEVEL] = it }
        }
        hideOnLockscreen?.let {
            com.letmesleep.app.data.alarm.AlarmChannels.setLockscreenContentHidden(context, it)
        }
    }

    suspend fun updateMaxAiCallsPerSession(maxCalls: Int) {
        context.dataStore.edit { prefs ->
            prefs[KEY_MAX_AI_CALLS_PER_SESSION] = maxCalls.coerceIn(1, 200)
        }
    }

    suspend fun updateAiPricing(
        inputPricePerMillion: Double?,
        outputPricePerMillion: Double?,
        currency: String = "CNY"
    ) {
        context.dataStore.edit { prefs ->
            if (inputPricePerMillion != null && inputPricePerMillion >= 0.0) {
                prefs[KEY_AI_INPUT_PRICE_PER_M] = inputPricePerMillion
            } else {
                prefs.remove(KEY_AI_INPUT_PRICE_PER_M)
            }
            if (outputPricePerMillion != null && outputPricePerMillion >= 0.0) {
                prefs[KEY_AI_OUTPUT_PRICE_PER_M] = outputPricePerMillion
            } else {
                prefs.remove(KEY_AI_OUTPUT_PRICE_PER_M)
            }
            prefs[KEY_AI_PRICE_CURRENCY] = currency.ifBlank { "CNY" }.take(8)
        }
    }

    suspend fun setConversationCloudAiAllowed(conversationId: String, allowed: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[KEY_AI_BLOCKED_CONV_IDS]?.toMutableSet() ?: mutableSetOf()
            if (allowed) {
                current.remove(conversationId)
            } else {
                current.add(conversationId)
            }
            prefs[KEY_AI_BLOCKED_CONV_IDS] = current
        }
    }

    suspend fun markAlarmVerified(
        lockscreen: Boolean = false,
        dnd: Boolean = false,
        capabilityFingerprint: String = ""
    ) {
        val now = System.currentTimeMillis()
        context.dataStore.edit { prefs ->
            if (lockscreen) prefs[KEY_LOCKSCREEN_ALARM_VERIFIED_AT] = now
            if (dnd) prefs[KEY_DND_ALARM_VERIFIED_AT] = now
            if (capabilityFingerprint.isNotBlank()) {
                prefs[KEY_VERIFICATION_FINGERPRINT] = capabilityFingerprint
            }
        }
    }

    suspend fun updateDndCallPolicy(allowMode: String? = null, allowRepeatCallers: Boolean? = null) {
        context.dataStore.edit { prefs ->
            allowMode?.let { prefs[KEY_DND_CALL_ALLOW_MODE] = it }
            allowRepeatCallers?.let { prefs[KEY_DND_ALLOW_REPEAT_CALLERS] = it }
        }
    }

    suspend fun invalidateAlarmVerifications() {
        context.dataStore.edit { prefs ->
            prefs[KEY_LOCKSCREEN_ALARM_VERIFIED_AT] = 0L
            prefs[KEY_DND_ALARM_VERIFIED_AT] = 0L
            prefs[KEY_VERIFICATION_FINGERPRINT] = ""
        }
    }

    suspend fun updateBriefingThemeMode(mode: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BRIEFING_THEME_MODE] = mode
        }
    }

    suspend fun updateBriefingReadingMode(mode: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BRIEFING_READING_MODE] = mode
        }
    }

    suspend fun updateAiBriefingCloudConsent(granted: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_AI_BRIEFING_CLOUD_CONSENT] = granted
        }
    }

    suspend fun allocateNextIssueNumber(dbMaxIssueNumber: Int): Int {
        var allocated = 1
        context.dataStore.edit { prefs ->
            val currentFloor = prefs[KEY_LAST_BRIEFING_ISSUE_NUMBER] ?: 0
            allocated = maxOf(currentFloor, dbMaxIssueNumber) + 1
            prefs[KEY_LAST_BRIEFING_ISSUE_NUMBER] = allocated
        }
        return allocated
    }

    companion object {
        private val KEY_LISTEN_WECHAT = booleanPreferencesKey("listen_wechat")
        private val KEY_LISTEN_QQ = booleanPreferencesKey("listen_qq")
        private val KEY_LISTEN_OTHER = booleanPreferencesKey("listen_other")
        private val KEY_AI_BASE_URL = stringPreferencesKey("ai_base_url")
        private val KEY_AI_MODEL = stringPreferencesKey("ai_model")
        private val KEY_AI_API_KEY_ENC = stringPreferencesKey("ai_api_key_enc")
        private val KEY_AI_TIMEOUT = intPreferencesKey("ai_timeout_sec")
        private val KEY_AI_CONSENT = booleanPreferencesKey("ai_consent")
        private val KEY_AI_CONSENT_BASE_URL = stringPreferencesKey("ai_consent_base_url")
        private val KEY_NIGHT_PREP = intPreferencesKey("night_prep_min")
        private val KEY_NIGHT_BUFFER = intPreferencesKey("night_buffer_min")
        private val KEY_NAP_PREP = intPreferencesKey("nap_prep_min")
        private val KEY_NAP_BUFFER = intPreferencesKey("nap_buffer_min")
        private val KEY_ATTENTION_WINDOW = intPreferencesKey("attention_window_min")
        private val KEY_RAW_RETENTION_DAYS = intPreferencesKey("raw_retention_days")
        private val KEY_SUMMARY_RETENTION_DAYS = intPreferencesKey("summary_retention_days")
        private val KEY_USER_PROFILE_ENC = stringPreferencesKey("user_profile_enc_json")
        private val KEY_NIGHT_WAKE_HOUR = intPreferencesKey("night_wake_hour")
        private val KEY_NIGHT_WAKE_MINUTE = intPreferencesKey("night_wake_minute")
        private val KEY_NIGHT_MANUAL_END = booleanPreferencesKey("night_manual_end")
        private val KEY_NAP_DURATION_MIN = intPreferencesKey("nap_duration_min")
        private val KEY_LAST_REST_MODE = stringPreferencesKey("last_rest_mode")
        private val KEY_LAST_GUARD_MODE = stringPreferencesKey("last_guard_mode")
        private val KEY_LOCKSCREEN_ALARM_VERIFIED_AT = longPreferencesKey("lockscreen_alarm_verified_at")
        private val KEY_DND_ALARM_VERIFIED_AT = longPreferencesKey("dnd_alarm_verified_at")
        private val KEY_VERIFICATION_FINGERPRINT = stringPreferencesKey("verification_capability_fingerprint")
        private val KEY_WATCH_INTENT = stringPreferencesKey("watch_intent_text")
        private val KEY_WATCH_INTENT_ONE_TIME = booleanPreferencesKey("watch_intent_one_time")
        private val KEY_SAVED_WATCH_INTENTS = stringSetPreferencesKey("saved_watch_intents")
        private val KEY_GUARD_SENSITIVITY = stringPreferencesKey("guard_sensitivity_preset")
        private val KEY_REDACT_BEFORE_AI = booleanPreferencesKey("redact_before_ai")
        private val KEY_PRIVACY_LEVEL = stringPreferencesKey("privacy_level")
        private val KEY_CAPTURE_ONLY_DURING_REST = booleanPreferencesKey("capture_only_during_rest")
        private val KEY_HIDE_ON_LOCKSCREEN = booleanPreferencesKey("hide_on_lockscreen")
        private val KEY_AI_BLOCKED_CONV_IDS = stringSetPreferencesKey("ai_blocked_conv_ids")
        private val KEY_MAX_AI_CALLS_PER_SESSION = intPreferencesKey("max_ai_calls_per_session")
        private val KEY_AI_INPUT_PRICE_PER_M = doublePreferencesKey("ai_input_price_per_million")
        private val KEY_AI_OUTPUT_PRICE_PER_M = doublePreferencesKey("ai_output_price_per_million")
        private val KEY_AI_PRICE_CURRENCY = stringPreferencesKey("ai_price_currency")
        private val KEY_DND_CALL_ALLOW_MODE = stringPreferencesKey("dnd_call_allow_mode")
        private val KEY_DND_ALLOW_REPEAT_CALLERS = booleanPreferencesKey("dnd_allow_repeat_callers")
        private val KEY_BRIEFING_THEME_MODE = stringPreferencesKey("briefing_theme_mode")
        private val KEY_BRIEFING_READING_MODE = stringPreferencesKey("briefing_reading_mode")
        private val KEY_AI_BRIEFING_CLOUD_CONSENT = booleanPreferencesKey("ai_briefing_cloud_consent")
        private val KEY_LAST_BRIEFING_ISSUE_NUMBER = intPreferencesKey("last_briefing_issue_number")

        fun normalizeConsentBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "https://$trimmed"
            }
            return withScheme.removeSuffix("/chat/completions").removeSuffix("/models").trimEnd('/')
        }
    }
}
