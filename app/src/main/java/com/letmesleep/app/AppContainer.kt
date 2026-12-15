package com.letmesleep.app

import android.content.Context
import com.letmesleep.app.data.alarm.AlarmChannels
import com.letmesleep.app.data.alarm.AlarmSoundPlayer
import com.letmesleep.app.data.alarm.TestAlarmController
import com.letmesleep.app.data.diagnostics.ListenerConnectionTracker
import com.letmesleep.app.data.diagnostics.PermissionDiagnostics

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val listenerConnectionTracker = ListenerConnectionTracker()
    val permissionDiagnostics = PermissionDiagnostics(appContext, listenerConnectionTracker)
    val alarmSoundPlayer = AlarmSoundPlayer(appContext)
    val testAlarmController = TestAlarmController(appContext)

    init {
        AlarmChannels.ensureChannels(appContext)
    }
}
