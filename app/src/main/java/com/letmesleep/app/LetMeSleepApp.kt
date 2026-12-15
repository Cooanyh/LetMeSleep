package com.letmesleep.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class LetMeSleepApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            container.aiProvider.refreshConfiguredStatus(container.settingsRepository.settings.first())
            container.dataRetentionManager.purgeExpiredData()
            container.restSessionManager.reconcileOnStartupOrSystemChange()
        }
    }
}
