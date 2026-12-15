package com.letmesleep.app.data.notification

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.domain.model.NotificationSampleItem

class LetMeSleepNotificationListenerService : NotificationListenerService() {

    private val app: LetMeSleepApp?
        get() = applicationContext as? LetMeSleepApp

    override fun onListenerConnected() {
        super.onListenerConnected()
        app?.container?.listenerConnectionTracker?.setConnected(true)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        app?.container?.listenerConnectionTracker?.setConnected(false)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        if (statusBarNotification.packageName == packageName) return

        val container = app?.container ?: return
        container.listenerConnectionTracker.recordCapturedAt(statusBarNotification.postTime)

        if (container.listenerConnectionTracker.samplingActive.value) {
            val extras = statusBarNotification.notification?.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            val visibility = when {
                title.isNotEmpty() && text.isNotEmpty() -> "FULL"
                title.isNotEmpty() || text.isNotEmpty() -> "PARTIAL"
                else -> "MISSING"
            }
            val appLabel = when (statusBarNotification.packageName) {
                "com.tencent.mm" -> "微信"
                "com.tencent.mobileqq", "com.tencent.tim" -> "QQ"
                else -> statusBarNotification.packageName
            }
            container.listenerConnectionTracker.addSampleIfSampling(
                NotificationSampleItem(
                    id = "${statusBarNotification.key}_${statusBarNotification.postTime}",
                    packageName = statusBarNotification.packageName,
                    appLabel = appLabel,
                    title = title.ifEmpty { "未知标题" },
                    textPreview = text.ifEmpty { "(正文不可见或被折叠)" },
                    postedAtMillis = statusBarNotification.postTime,
                    visibilityLabel = visibility
                )
            )
        }
    }
}
