package com.letmesleep.app

import android.content.Context
import com.letmesleep.app.data.ai.OpenAiCompatibleAiProvider
import com.letmesleep.app.data.alarm.AlarmChannels
import com.letmesleep.app.data.alarm.AlarmSoundPlayer
import com.letmesleep.app.data.alarm.OutboxProcessor
import com.letmesleep.app.data.alarm.TestAlarmController
import com.letmesleep.app.data.alarm.WakeSchedulerImpl
import com.letmesleep.app.data.analysis.MessageAnalysisDispatcher
import com.letmesleep.app.data.analysis.MessageAnalysisPipeline
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.diagnostics.ListenerConnectionTracker
import com.letmesleep.app.data.diagnostics.PermissionDiagnostics
import com.letmesleep.app.data.dnd.AppOwnedDndController
import com.letmesleep.app.data.feedback.GuardFeedbackRepository
import com.letmesleep.app.data.notification.NotificationIngestor
import com.letmesleep.app.data.notification.NotificationIngestorImpl
import com.letmesleep.app.data.security.DataRetentionManager
import com.letmesleep.app.data.security.LocalCipher
import com.letmesleep.app.data.session.RestSessionManager
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.analysis.EventAggregationEngine
import com.letmesleep.app.domain.policy.PolicyResolver
import com.letmesleep.app.domain.scheduling.WakeTimeCalculator

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: LetMeSleepDatabase = LetMeSleepDatabase.build(appContext)
    val cipher = LocalCipher()
    val settingsRepository = AppSettingsRepository(appContext)
    val feedbackRepository = GuardFeedbackRepository(appContext)
    val dataRetentionManager = DataRetentionManager(database, settingsRepository)
    val listenerConnectionTracker = ListenerConnectionTracker()
    val permissionDiagnostics = PermissionDiagnostics(appContext, listenerConnectionTracker)
    val alarmSoundPlayer = AlarmSoundPlayer(appContext)
    val testAlarmController = TestAlarmController(appContext)

    val dndController = AppOwnedDndController(appContext)
    val wakeScheduler = WakeSchedulerImpl(appContext)
    val outboxProcessor = OutboxProcessor(database.wakePlanDao(), wakeScheduler)

    val restSessionManager = RestSessionManager(
        restSessionDao = database.restSessionDao(),
        wakePlanDao = database.wakePlanDao(),
        eventDao = database.eventDao(),
        coverageGapDao = database.coverageGapDao(),
        outboxProcessor = outboxProcessor,
        dndController = dndController,
        diagnostics = permissionDiagnostics,
        alarmSoundPlayer = alarmSoundPlayer
    )

    val policyResolver = PolicyResolver()
    val wakeTimeCalculator = WakeTimeCalculator()
    val aiProvider = OpenAiCompatibleAiProvider(settingsRepository, cipher)
    val aggregationEngine = EventAggregationEngine(
        aiProvider = aiProvider,
        wakeTimeCalculator = wakeTimeCalculator
    )

    val messageAnalysisPipeline = MessageAnalysisPipeline(
        notificationDao = database.notificationDao(),
        restSessionDao = database.restSessionDao(),
        sourcePolicyDao = database.sourcePolicyDao(),
        eventDao = database.eventDao(),
        settingsRepository = settingsRepository,
        cipher = cipher,
        policyResolver = policyResolver,
        aggregationEngine = aggregationEngine,
        onWakeActionReady = { sessionId, guardMode, eventId, revision, action, targetMillis, latestSafeMillis, title, reason ->
            restSessionManager.handleWakeAction(
                sessionId = sessionId,
                guardMode = guardMode,
                eventId = eventId,
                revision = revision,
                action = action,
                targetWakeAtMillis = targetMillis,
                latestSafeWakeAtMillis = latestSafeMillis,
                title = title,
                reason = reason
            )
        }
    )

    val messageAnalysisDispatcher = MessageAnalysisDispatcher(
        executor = messageAnalysisPipeline,
        maxConcurrentAiCalls = 3
    )

    val notificationIngestor: NotificationIngestor = NotificationIngestorImpl(
        selfPackageName = appContext.packageName,
        notificationDao = database.notificationDao(),
        restSessionDao = database.restSessionDao(),
        coverageGapDao = database.coverageGapDao(),
        settingsRepository = settingsRepository,
        listenerTracker = listenerConnectionTracker,
        cipher = cipher,
        onMessagePersisted = { messageId ->
            messageAnalysisDispatcher.enqueue(messageId)
        }
    )

    init {
        AlarmChannels.ensureChannels(appContext)
    }
}
