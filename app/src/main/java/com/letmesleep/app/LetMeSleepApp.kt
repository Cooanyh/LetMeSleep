package com.letmesleep.app

import android.app.Application
import android.util.Log
import com.letmesleep.app.domain.model.ListenerConnectionState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LetMeSleepApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recovery = Mutex()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch { recoverMonitoring("process") }
        appScope.launch {
            val initialSettings = container.settingsRepository.settings.first()
            com.letmesleep.app.data.alarm.AlarmChannels.setLockscreenContentHidden(
                this@LetMeSleepApp,
                initialSettings.hideContentOnLockscreen
            )
            container.aiProvider.refreshConfiguredStatus(initialSettings)
            runCatching { container.dataRetentionManager.purgeExpiredData() }
            while (isActive) {
                delay(RETENTION_CHECK_INTERVAL_MILLIS)
                runCatching { container.dataRetentionManager.purgeExpiredData() }
            }
        }
    }

    // A system broadcast can cold-start the process. Serialize the two recovery paths.
    suspend fun recoverMonitoring(source: String) = recovery.withLock {
        val diagnostics = container.permissionDiagnostics
        val before = diagnostics.inspectNotificationListener()
        val requested = before == ListenerConnectionState.GRANTED_DISCONNECTED &&
            diagnostics.requestRebindNotificationListener()
        if (requested) {
            withTimeoutOrNull(2_000L) { container.listenerConnectionTracker.isConnected.first { it } }
        }
        val after = diagnostics.inspectNotificationListener()
        if (after == ListenerConnectionState.CONNECTED) {
            runCatching { container.database.coverageGapDao().closeOpenGaps(System.currentTimeMillis()) }
        }
        container.restSessionManager.reconcileOnStartupOrSystemChange()
        container.messageAnalysisDispatcher.recoverPendingTasks()
        container.briefingGenerationManager.recoverPendingOrMissingIssues()
        Log.i("GuardRecovery", "source=$source before=$before requested=$requested after=$after")
    }

    fun onMonitoringDisconnected() {
        appScope.launch {
            try {
                val degraded = container.restSessionManager.handleListenerDisconnected()
                if (!degraded) {
                    container.notificationIngestor.recordListenerGap("通知监听服务断开，期间通知可能漏采", "HIGH")
                }
            } finally {
                if (container.permissionDiagnostics.inspectNotificationListener() == ListenerConnectionState.GRANTED_DISCONNECTED) {
                    val requested = container.permissionDiagnostics.requestRebindNotificationListener()
                    Log.i("GuardRecovery", "source=disconnect requested=$requested")
                }
            }
        }
    }

    companion object {
        private const val RETENTION_CHECK_INTERVAL_MILLIS = 6L * 60L * 60L * 1000L
    }
}
