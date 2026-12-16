package com.letmesleep.app.data.security

import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.settings.AppSettingsRepository
import kotlinx.coroutines.flow.first

class DataRetentionManager(
    private val database: LetMeSleepDatabase,
    private val settingsRepository: AppSettingsRepository
) {
    suspend fun purgeExpiredData(nowMillis: Long = System.currentTimeMillis()) {
        val settings = settingsRepository.settings.first()
        val rawCutoff = nowMillis - settings.rawRetentionDays * DAY_MILLIS
        val summaryCutoff = nowMillis - settings.summaryRetentionDays * DAY_MILLIS

        database.notificationDao().deleteMessagesOlderThan(rawCutoff)
        database.notificationDao().deleteRecordsOlderThan(rawCutoff)
        database.analysisTaskDao().deleteOlderThan(rawCutoff)
        database.eventDao().deleteDecisionsOlderThan(summaryCutoff)
        database.eventDao().deleteEventsOlderThan(summaryCutoff)
        database.restSessionDao().deleteOlderThan(summaryCutoff)
        database.alarmExecutionDao().deleteOlderThan(summaryCutoff)
        database.alarmExecutionDao().trimToLimit(MAX_ALARM_EXECUTION_RECORDS)
    }

    companion object {
        private const val DAY_MILLIS = 24L * 60L * 60L * 1000L
        private const val MAX_ALARM_EXECUTION_RECORDS = 200
    }
}
