package com.letmesleep.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
        CoverageGapEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class LetMeSleepDatabase : RoomDatabase() {
    abstract fun restSessionDao(): RestSessionDao
    abstract fun notificationDao(): NotificationDao
    abstract fun sourcePolicyDao(): SourcePolicyDao
    abstract fun eventDao(): EventDao
    abstract fun wakePlanDao(): WakePlanDao
    abstract fun coverageGapDao(): CoverageGapDao

    companion object {
        fun build(context: Context): LetMeSleepDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                LetMeSleepDatabase::class.java,
                "letmesleep.db"
            ).build()
        }
    }
}
