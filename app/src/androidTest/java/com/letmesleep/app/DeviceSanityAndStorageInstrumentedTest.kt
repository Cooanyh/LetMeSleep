package com.letmesleep.app

import android.app.Notification
import androidx.core.app.NotificationCompat
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.letmesleep.app.data.alarm.AlarmChannels
import com.letmesleep.app.data.db.ConversationEntity
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.db.MessageEntity
import com.letmesleep.app.data.db.OutboxOperationEntity
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.db.SenderAliasEntity
import com.letmesleep.app.data.security.LocalCipher
import com.letmesleep.app.data.settings.AppSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Strictly silent on-device verification tests (no alarm audio, no notifications posted, no DND changes).
 */
@RunWith(AndroidJUnit4::class)
class DeviceSanityAndStorageInstrumentedTest {

    @Test
    fun appSettingsDefaultsAndKeystoreCipherWorkOnDevice() {
        val defaults = AppSettings()
        assertTrue(defaults.captureOnlyDuringRest)

        val cipher = LocalCipher(keyAlias = "letmesleep_android_test_key_v1")
        val enc = cipher.encryptResult("明早07:30提交实验报告").getOrThrow()
        assertTrue(enc.isNotBlank())
        assertEquals("明早07:30提交实验报告", cipher.decryptResult(enc).getOrThrow())

        val broken = cipher.decryptResult("invalid_ciphertext_blob")
        assertTrue(broken.isFailure)
    }

    @Test
    fun roomRetentionTransactionCleansDegradedSessionsAndOrphansSafely() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LetMeSleepDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val now = 1_000_000_000L
            val cutoff = 500_000_000L

            db.restSessionDao().upsert(
                RestSessionEntity("s-old-degraded", "NIGHT", "REAL", 100L, 200L, null, "DEGRADED", "{}", "DEGRADED")
            )
            db.restSessionDao().upsert(
                RestSessionEntity("s-active", "NIGHT", "SHADOW", now - 1_000L, now + 10_000L, null, "ACTIVE", "{}", "HEALTHY")
            )
            db.notificationDao().insertConversationIfAbsent(
                ConversationEntity("c-orphan", "WECHAT", "k-orphan", "GROUP", "旧群聊", "INFERRED")
            )
            db.notificationDao().insertConversationIfAbsent(
                ConversationEntity("c-kept", "WECHAT", "k-kept", "GROUP", "当前群聊", "INFERRED")
            )
            db.notificationDao().insertSenderAliasIfAbsent(
                SenderAliasEntity("sa-orphan", "c-orphan", "sk1", "旧联系人", "INFERRED", false)
            )
            db.notificationDao().insertMessage(
                MessageEntity("m-kept", "s-active", "r1", "c-kept", null, "老师", "enc", "FULL", now - 500L, "fp1")
            )
            db.coverageGapDao().insert(
                CoverageGapEntity("g-old", "s-old-degraded", 100L, 200L, "old gap", "MEDIUM")
            )
            db.wakePlanDao().upsertOutbox(
                OutboxOperationEntity("ob-old-done", "SCHEDULE", "p1", "DONE", 1, null, 100L)
            )
            db.wakePlanDao().upsertOutbox(
                OutboxOperationEntity("ob-pending", "SCHEDULE", "p2", "PENDING", 0, null, 100L)
            )

            db.withTransaction {
                db.notificationDao().deleteMessagesOlderThan(cutoff)
                db.restSessionDao().deleteOlderThan(cutoff)
                db.coverageGapDao().deleteOlderThan(cutoff)
                db.wakePlanDao().deleteCompletedOutbox(cutoff)
                db.notificationDao().deleteOrphanSenders()
                db.notificationDao().deleteOrphanConversations()
            }

            assertNull(db.restSessionDao().getById("s-old-degraded"))
            assertNotNull(db.restSessionDao().getById("s-active"))
            assertNull(db.notificationDao().getConversationById("c-orphan"))
            assertNotNull(db.notificationDao().getConversationById("c-kept"))
            assertTrue(db.coverageGapDao().getForSessionSync("s-old-degraded").isEmpty())
            assertEquals(listOf("ob-pending"), db.wakePlanDao().getPendingOutbox().map { it.id })
            assertEquals(1, db.notificationDao().observeConversations().first().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun lockscreenPrivacyBuilderMasksNotificationWithoutPostingOrRinging() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previous = AlarmChannels.isLockscreenContentHidden(context)
        try {
            AlarmChannels.setLockscreenContentHidden(context, true)
            val builder = NotificationCompat.Builder(context, AlarmChannels.CHANNEL_URGENT_ALARM)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
            val notification = AlarmChannels.applyAlarmLockscreenPrivacy(
                context = context,
                builder = builder,
                isTest = false,
                displayTitle = "高三一班通知群",
                reason = "明早七点前提交表格"
            ).build()

            assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
            assertNotNull(notification.publicVersion)
        } finally {
            AlarmChannels.setLockscreenContentHidden(context, previous)
        }
    }
}
