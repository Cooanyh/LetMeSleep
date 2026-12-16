package com.letmesleep.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RestSessionEntity::class,
        NotificationRecordEntity::class,
        ConversationEntity::class,
        SenderAliasEntity::class,
        MessageEntity::class,
        SourcePolicyEntity::class,
        EventEntity::class,
        EventEvidenceEntity::class,
        DecisionLogEntity::class,
        WakePlanEntity::class,
        OutboxOperationEntity::class,
        CoverageGapEntity::class,
        AnalysisTaskEntity::class,
        AlarmExecutionRecordEntity::class,
        PersistentFollowUpEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class LetMeSleepDatabase : RoomDatabase() {
    abstract fun restSessionDao(): RestSessionDao
    abstract fun notificationDao(): NotificationDao
    abstract fun sourcePolicyDao(): SourcePolicyDao
    abstract fun eventDao(): EventDao
    abstract fun wakePlanDao(): WakePlanDao
    abstract fun coverageGapDao(): CoverageGapDao
    abstract fun analysisTaskDao(): AnalysisTaskDao
    abstract fun alarmExecutionDao(): AlarmExecutionDao
    abstract fun persistentFollowUpDao(): PersistentFollowUpDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN watchIntentSnapshot TEXT")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN watchIntentOneTime INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN aiRequestCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN aiSuccessCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN aiFailureCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN aiTimeoutCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN aiRetryCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN aiFallbackCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN aiPromptTokens INTEGER")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN aiCompletionTokens INTEGER")
                db.execSQL("ALTER TABLE rest_sessions ADD COLUMN aiTotalTokens INTEGER")

                db.execSQL("ALTER TABLE events ADD COLUMN matchedWatchIntent INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE events ADD COLUMN watchIntentEvidence TEXT")

                db.execSQL("ALTER TABLE decision_logs ADD COLUMN promptTokens INTEGER")
                db.execSQL("ALTER TABLE decision_logs ADD COLUMN completionTokens INTEGER")
                db.execSQL("ALTER TABLE decision_logs ADD COLUMN totalTokens INTEGER")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS analysis_tasks (
                        messageId TEXT NOT NULL PRIMARY KEY,
                        sessionId TEXT,
                        conversationId TEXT NOT NULL,
                        state TEXT NOT NULL,
                        priority INTEGER NOT NULL,
                        attempts INTEGER NOT NULL DEFAULT 0,
                        lastError TEXT,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_analysis_tasks_state_createdAtMillis ON analysis_tasks(state, createdAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_analysis_tasks_conversationId_state ON analysis_tasks(conversationId, state)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS alarm_execution_records (
                        id TEXT NOT NULL PRIMARY KEY,
                        sessionId TEXT,
                        planId TEXT NOT NULL,
                        revision INTEGER NOT NULL,
                        planType TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        targetAtMillis INTEGER NOT NULL,
                        scheduleSuccess INTEGER,
                        callbackArrivedAtMillis INTEGER,
                        foregroundServiceStartedAtMillis INTEGER,
                        audioStartedAtMillis INTEGER,
                        audioFailureReason TEXT,
                        screenStateAtTrigger TEXT NOT NULL DEFAULT 'UNKNOWN',
                        ringingActivityShownAtMillis INTEGER,
                        userStoppedAtMillis INTEGER,
                        actualDelayMillis INTEGER,
                        status TEXT NOT NULL,
                        terminationReason TEXT,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_alarm_execution_records_sessionId_createdAtMillis ON alarm_execution_records(sessionId, createdAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_alarm_execution_records_planId_revision ON alarm_execution_records(planId, revision)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_alarm_execution_records_updatedAtMillis ON alarm_execution_records(updatedAtMillis)")

                db.execSQL("CREATE INDEX IF NOT EXISTS index_rest_sessions_state_startAtMillis ON rest_sessions(state, startAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_records_postedAtMillis ON notification_records(postedAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_conversations_app_displayName_identityConfidence ON conversations(app, displayName, identityConfidence)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_receivedAtMillis ON messages(receivedAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_sessionId_receivedAtMillis ON messages(sessionId, receivedAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_messages_fingerprint_receivedAtMillis ON messages(fingerprint, receivedAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_events_sessionId_conversationId_status_updatedAtMillis ON events(sessionId, conversationId, status, updatedAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_events_conversationId_status_updatedAtMillis ON events(conversationId, status, updatedAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_events_sessionId_updatedAtMillis ON events(sessionId, updatedAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_events_updatedAtMillis ON events(updatedAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_decision_logs_sessionId_createdAtMillis ON decision_logs(sessionId, createdAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_decision_logs_createdAtMillis ON decision_logs(createdAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wake_plans_state_targetAtMillis ON wake_plans(state, targetAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_wake_plans_sessionId_targetAtMillis ON wake_plans(sessionId, targetAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_coverage_gaps_sessionId_startAtMillis ON coverage_gaps(sessionId, startAtMillis)")
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // P0-2 / P0-3: Analysis task retry scheduling & group merge tracking
                db.execSQL("ALTER TABLE analysis_tasks ADD COLUMN nextRetryAtMillis INTEGER")
                db.execSQL("ALTER TABLE analysis_tasks ADD COLUMN mergedIntoMessageId TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_analysis_tasks_state_nextRetryAtMillis_priority_createdAtMillis ON analysis_tasks(state, nextRetryAtMillis, priority, createdAtMillis)")

                // P0-4: Alarm execution timestamp separation & unique (planId, revision)
                db.execSQL("ALTER TABLE alarm_execution_records ADD COLUMN scheduledAtMillis INTEGER")
                db.execSQL("ALTER TABLE alarm_execution_records ADD COLUMN audioRequestedAtMillis INTEGER")
                db.execSQL("ALTER TABLE alarm_execution_records ADD COLUMN observableAudioStarted INTEGER")
                db.execSQL(
                    """
                    DELETE FROM alarm_execution_records
                    WHERE EXISTS (
                        SELECT 1 FROM alarm_execution_records AS newer
                        WHERE newer.planId = alarm_execution_records.planId
                          AND newer.revision = alarm_execution_records.revision
                          AND (
                              newer.updatedAtMillis > alarm_execution_records.updatedAtMillis
                              OR (newer.updatedAtMillis = alarm_execution_records.updatedAtMillis AND newer.rowid > alarm_execution_records.rowid)
                          )
                    )
                    """.trimIndent()
                )
                db.execSQL("DROP INDEX IF EXISTS index_alarm_execution_records_planId_revision")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_alarm_execution_records_planId_revision ON alarm_execution_records(planId, revision)")

                // P2-3: AI quality & latency metrics on decision logs
                db.execSQL("ALTER TABLE decision_logs ADD COLUMN latencyMillis INTEGER")
                db.execSQL("ALTER TABLE decision_logs ADD COLUMN retryCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE decision_logs ADD COLUMN isTimeout INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE decision_logs ADD COLUMN isRateLimited429 INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE decision_logs ADD COLUMN isStructuredFailure INTEGER NOT NULL DEFAULT 0")

                // P1-2: Cross-session persistent follow-up items
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS persistent_followups (
                        id TEXT NOT NULL PRIMARY KEY,
                        sourceEventId TEXT,
                        sourceSessionId TEXT,
                        conversationId TEXT NOT NULL,
                        conversationLabel TEXT NOT NULL,
                        title TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        risk TEXT NOT NULL,
                        deadlineAtIso TEXT,
                        deadlineAtMillis INTEGER,
                        estimatedMaxMinutes INTEGER,
                        status TEXT NOT NULL,
                        lastEvaluatedSessionId TEXT,
                        lastEvaluationNote TEXT,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_persistent_followups_status_deadlineAtMillis ON persistent_followups(status, deadlineAtMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_persistent_followups_sourceEventId ON persistent_followups(sourceEventId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_persistent_followups_conversationId_status ON persistent_followups(conversationId, status)")
            }
        }

        fun build(context: Context): LetMeSleepDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                LetMeSleepDatabase::class.java,
                "letmesleep.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
        }
    }
}
