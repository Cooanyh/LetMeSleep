package com.letmesleep.app.data.security

import androidx.room.withTransaction
import com.letmesleep.app.data.briefing.BriefingRepository
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.dnd.DndController
import com.letmesleep.app.data.feedback.GuardFeedbackRepository
import com.letmesleep.app.data.notification.NotificationIngestor
import com.letmesleep.app.data.session.RestSessionManager
import com.letmesleep.app.data.settings.AppSettingsRepository
import kotlinx.coroutines.flow.first

class DataRetentionManager(
    private val database: LetMeSleepDatabase,
    private val settingsRepository: AppSettingsRepository,
    private val feedbackRepository: GuardFeedbackRepository? = null,
    private val restSessionManager: RestSessionManager? = null,
    private val notificationIngestor: NotificationIngestor? = null,
    private val briefingRepository: BriefingRepository? = null,
    private val dndController: DndController? = null
) {
    suspend fun purgeExpiredData(nowMillis: Long = System.currentTimeMillis()) {
        val settings = settingsRepository.settings.first()
        val rawCutoff = nowMillis - settings.rawRetentionDays * DAY_MILLIS
        val summaryCutoff = nowMillis - settings.summaryRetentionDays * DAY_MILLIS

        database.withTransaction {
            database.notificationDao().deleteMessagesOlderThan(rawCutoff)
            database.notificationDao().deleteRecordsOlderThan(rawCutoff)
            database.analysisTaskDao().deleteOlderThan(rawCutoff)
            database.eventDao().deleteDecisionsOlderThan(summaryCutoff)
            database.eventDao().deleteEventsOlderThan(summaryCutoff)
            database.restSessionDao().deleteOlderThan(summaryCutoff)
            database.alarmExecutionDao().deleteOlderThan(summaryCutoff)
            database.alarmExecutionDao().trimToLimit(MAX_ALARM_EXECUTION_RECORDS)
            database.wakePlanDao().deleteExpiredOrTerminalPlans(summaryCutoff)
            database.wakePlanDao().deleteCompletedOutbox(summaryCutoff)
            database.coverageGapDao().deleteOlderThan(summaryCutoff)
            database.persistentFollowUpDao().deleteTerminalOlderThan(summaryCutoff)
            database.briefingDao().deleteIssuesOlderThan(summaryCutoff)
            database.briefingDao().deleteBookmarksOlderThan(summaryCutoff)
            database.briefingDao().deleteTasksOlderThan(summaryCutoff)
            database.notificationDao().deleteOrphanSenders()
            database.notificationDao().deleteOrphanConversations()
        }
        feedbackRepository?.purgeOlderThan(summaryCutoff)
    }

    /**
     * Stops any active rest session/alarms/DND and permanently wipes all local business data
     * (messages, sessions, events, wake plans, outbox, alarm records, briefings, and feedback).
     * App preferences, AI connection settings, and source rules are intentionally preserved.
     */
    suspend fun clearAllBusinessData(includeFollowUps: Boolean = true): Result<Unit> = runCatching {
        restSessionManager?.endActiveSessionAndReturnId()?.getOrThrow()
        dndController?.disableProbeRule()
        notificationIngestor?.clearAllCapturedData()
        database.withTransaction {
            database.eventDao().deleteAllDecisions()
            database.eventDao().deleteAllEvidences()
            database.eventDao().deleteAllEvents()
            database.wakePlanDao().deleteAllPlans()
            database.wakePlanDao().deleteAllOutbox()
            database.alarmExecutionDao().deleteAll()
            database.restSessionDao().deleteAll()
            if (includeFollowUps) {
                database.persistentFollowUpDao().deleteAll()
            }
            if (briefingRepository == null) {
                database.briefingDao().deleteAllBookmarks()
                database.briefingDao().deleteAllTasks()
                database.briefingDao().deleteAllIssues()
            }
        }
        briefingRepository?.clearAllBriefingData()
        feedbackRepository?.clearAll()
    }

    companion object {
        private const val DAY_MILLIS = 24L * 60L * 60L * 1000L
        private const val MAX_ALARM_EXECUTION_RECORDS = 200
    }
}
