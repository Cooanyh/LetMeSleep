package com.letmesleep.app

import android.content.Context
import com.letmesleep.app.data.alarm.AlarmChannels
import com.letmesleep.app.data.alarm.AlarmSoundPlayer
import com.letmesleep.app.data.alarm.TestAlarmController
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.diagnostics.ListenerConnectionTracker
import com.letmesleep.app.data.diagnostics.PermissionDiagnostics
import com.letmesleep.app.data.notification.NotificationIngestor
import com.letmesleep.app.data.notification.NotificationIngestorImpl
import com.letmesleep.app.data.security.LocalCipher
import com.letmesleep.app.data.settings.AppSettingsRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: LetMeSleepDatabase = LetMeSleepDatabase.build(appContext)
    val cipher = LocalCipher()
    val settingsRepository = AppSettingsRepository(appContext)
    val listenerConnectionTracker = ListenerConnectionTracker()
    val permissionDiagnostics = PermissionDiagnostics(appContext, listenerConnectionTracker)
    val alarmSoundPlayer = AlarmSoundPlayer(appContext)
    val testAlarmController = TestAlarmController(appContext)

    val notificationIngestor: NotificationIngestor = NotificationIngestorImpl(
        selfPackageName = appContext.packageName,
        notificationDao = database.notificationDao(),
        restSessionDao = database.restSessionDao(),
        coverageGapDao = database.coverageGapDao(),
        settingsRepository = settingsRepository,
        listenerTracker = listenerConnectionTracker,
        cipher = cipher
    )

    init {
        AlarmChannels.ensureChannels(appContext)
    }
}
