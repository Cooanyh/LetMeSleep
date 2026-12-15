package com.letmesleep.app.data.notification

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.domain.model.MessagingStyleLine
import com.letmesleep.app.domain.model.NotificationSampleItem
import com.letmesleep.app.domain.model.NotificationSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LetMeSleepNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val app: LetMeSleepApp?
        get() = applicationContext as? LetMeSleepApp

    override fun onListenerConnected() {
        super.onListenerConnected()
        app?.container?.listenerConnectionTracker?.setConnected(true)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        val container = app?.container ?: return
        container.listenerConnectionTracker.setConnected(false)
        serviceScope.launch {
            container.notificationIngestor.recordListenerGap(
                cause = "NotificationListenerService 连接断开，期间通知可能漏采",
                severity = "HIGH"
            )
            container.restSessionManager.markSessionDegraded("通知监听服务断开，已解除本应用勿扰规则")
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        if (statusBarNotification.packageName == packageName) return

        val container = app?.container ?: return
        val snapshot = extractSnapshot(statusBarNotification)

        // Lightweight enqueue; never perform network or heavy DB work on binder callback
        container.notificationIngestor.enqueue(snapshot)

        if (container.listenerConnectionTracker.samplingActive.value) {
            val title = snapshot.title?.trim().orEmpty()
            val text = (snapshot.bigText ?: snapshot.text)?.trim().orEmpty()
            val visibility = when {
                title.isNotEmpty() && text.isNotEmpty() -> "FULL"
                title.isNotEmpty() || text.isNotEmpty() -> "PARTIAL"
                else -> "MISSING"
            }
            val appLabel = when (snapshot.packageName) {
                "com.tencent.mm" -> "微信"
                "com.tencent.mobileqq", "com.tencent.tim" -> "QQ"
                else -> snapshot.packageName
            }
            container.listenerConnectionTracker.addSampleIfSampling(
                NotificationSampleItem(
                    id = "${snapshot.notificationKey}_${snapshot.postedAtMillis}",
                    packageName = snapshot.packageName,
                    appLabel = appLabel,
                    title = title.ifEmpty { "未知标题" },
                    textPreview = text.ifEmpty { "(正文不可见或被折叠)" },
                    postedAtMillis = snapshot.postedAtMillis,
                    visibilityLabel = visibility
                )
            )
        }
    }

    private fun extractSnapshot(sbn: StatusBarNotification): NotificationSnapshot {
        val notification = sbn.notification
        val extras = notification?.extras

        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val convTitle = extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
        val isGroup = extras?.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ?: false

        val styleLines = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            @Suppress("DEPRECATION")
            val rawMessages = extras?.getParcelableArray(Notification.EXTRA_MESSAGES)
            rawMessages?.mapNotNull { item ->
                val bundle = item as? android.os.Bundle ?: return@mapNotNull null
                val msgText = bundle.getCharSequence("text")?.toString() ?: return@mapNotNull null
                val senderName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val person = androidx.core.os.BundleCompat.getParcelable(
                        bundle,
                        "sender_person",
                        android.app.Person::class.java
                    )
                    person?.name?.toString()
                } else {
                    bundle.getCharSequence("sender")?.toString()
                }
                val ts = bundle.getLong("time", sbn.postTime)
                MessagingStyleLine(sender = senderName, text = msgText, timestampMillis = ts)
            }.orEmpty()
        } else {
            emptyList()
        }

        val flags = notification?.flags ?: 0
        val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0
        val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0

        return NotificationSnapshot(
            packageName = sbn.packageName,
            notificationKey = sbn.key,
            postedAtMillis = sbn.postTime,
            title = title,
            text = text,
            subText = subText,
            bigText = bigText,
            conversationTitle = convTitle,
            isGroupConversation = isGroup,
            messagingStyleMessages = styleLines,
            category = notification?.category,
            isOngoing = isOngoing,
            isGroupSummary = isGroupSummary
        )
    }
}
