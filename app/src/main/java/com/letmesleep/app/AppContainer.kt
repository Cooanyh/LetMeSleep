package com.letmesleep.app

import android.content.Context
import com.letmesleep.app.data.ai.OpenAiBriefingEditorialProvider
import com.letmesleep.app.data.ai.OpenAiCompatibleAiProvider
import com.letmesleep.app.data.alarm.AlarmChannels
import com.letmesleep.app.data.alarm.AlarmExecutionTracker
import com.letmesleep.app.data.alarm.AlarmRingingService
import com.letmesleep.app.data.alarm.AlarmSoundPlayer
import com.letmesleep.app.data.alarm.OutboxProcessor
import com.letmesleep.app.data.alarm.TestAlarmController
import com.letmesleep.app.data.alarm.WakeSchedulerImpl
import com.letmesleep.app.data.analysis.MessageAnalysisDispatcher
import com.letmesleep.app.data.analysis.MessageAnalysisPipeline
import com.letmesleep.app.data.briefing.BriefingGenerationManager
import com.letmesleep.app.data.briefing.BriefingInputBuilder
import com.letmesleep.app.data.briefing.BriefingRepository
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.diagnostics.ListenerConnectionTracker
import com.letmesleep.app.data.diagnostics.PermissionDiagnostics
import com.letmesleep.app.data.dnd.AppOwnedDndController
import com.letmesleep.app.data.feedback.GuardFeedbackRepository
import com.letmesleep.app.data.notification.NotificationIngestor
import com.letmesleep.app.data.notification.NotificationIngestorImpl
import com.letmesleep.app.data.security.DataRetentionManager
import com.letmesleep.app.data.security.LocalCipher
import com.letmesleep.app.data.session.PreSleepCheckRepository
import com.letmesleep.app.data.session.RestSessionManager
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.analysis.EventAggregationEngine
import com.letmesleep.app.domain.briefing.BriefingEditorialEngine
import com.letmesleep.app.domain.policy.PolicyResolver
import com.letmesleep.app.domain.scheduling.WakeTimeCalculator

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: LetMeSleepDatabase = LetMeSleepDatabase.build(appContext)
    val cipher = LocalCipher()
    val settingsRepository = AppSettingsRepository(appContext)
    val feedbackRepository = GuardFeedbackRepository(appContext)
    val listenerConnectionTracker = ListenerConnectionTracker()
    val permissionDiagnostics = PermissionDiagnostics(appContext, listenerConnectionTracker)
    val alarmSoundPlayer = AlarmSoundPlayer(appContext)
    val testAlarmController = TestAlarmController(appContext)

    val dndController = AppOwnedDndController(appContext, settingsRepository)
    val wakeScheduler = WakeSchedulerImpl(appContext)
    val alarmExecutionTracker = AlarmExecutionTracker(database.alarmExecutionDao(), database)
    val outboxProcessor = OutboxProcessor(database.wakePlanDao(), wakeScheduler, alarmExecutionTracker)

    val restSessionManager: RestSessionManager = RestSessionManager(
        restSessionDao = database.restSessionDao(),
        wakePlanDao = database.wakePlanDao(),
        eventDao = database.eventDao(),
        coverageGapDao = database.coverageGapDao(),
        outboxProcessor = outboxProcessor,
        dndController = dndController,
        diagnostics = permissionDiagnostics,
        alarmSoundPlayer = alarmSoundPlayer,
        settingsRepository = settingsRepository,
        alarmExecutionTracker = alarmExecutionTracker,
        onSessionEnded = { endedSessionId ->
            messageAnalysisDispatcher.expireTasksForSession(endedSessionId)
            briefingGenerationManager.onSessionCompleted(endedSessionId, triggerAsyncAi = true)
            runCatching { dataRetentionManager.purgeExpiredData() }
        },
        onStopRingingPlan = { planId ->
            if (planId == null) {
                AlarmRingingService.stop(appContext)
            } else {
                AlarmRingingService.completePlan(appContext, planId, null)
            }
        }
    )

    val policyResolver = PolicyResolver()
    val wakeTimeCalculator = WakeTimeCalculator()
    val aiProvider = OpenAiCompatibleAiProvider(settingsRepository, cipher)
    val briefingEditorialProvider = OpenAiBriefingEditorialProvider(settingsRepository, cipher)
    val briefingEditorialEngine = BriefingEditorialEngine(briefingEditorialProvider)
    val briefingInputBuilder = BriefingInputBuilder(database, settingsRepository, cipher)
    val briefingRepository = BriefingRepository(
        database = database,
        briefingDao = database.briefingDao(),
        cipher = cipher
    )
    val briefingGenerationManager = BriefingGenerationManager(
        database = database,
        briefingDao = database.briefingDao(),
        briefingRepository = briefingRepository,
        inputBuilder = briefingInputBuilder,
        editorialEngine = briefingEditorialEngine,
        settingsRepository = settingsRepository,
        onBackgroundIssueReady = { issue ->
            if (!MainActivity.isForeground) {
                AlarmChannels.postBriefingReadyNotification(
                    context = appContext,
                    sessionId = issue.sessionId,
                    editionLabel = issue.editionLabel
                )
            }
        }
    )
    val aggregationEngine = EventAggregationEngine(
        aiProvider = aiProvider,
        wakeTimeCalculator = wakeTimeCalculator
    )
    val preSleepCheckRepository = PreSleepCheckRepository(
        notificationDao = database.notificationDao(),
        eventDao = database.eventDao(),
        restSessionDao = database.restSessionDao(),
        followUpDao = database.persistentFollowUpDao(),
        cipher = cipher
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
        database = database,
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
        maxConcurrentAiCalls = 3,
        analysisTaskDao = database.analysisTaskDao(),
        restSessionDao = database.restSessionDao(),
        coverageGapDao = database.coverageGapDao(),
        groupDebounceMillis = 3_000L
    )

    val notificationIngestor: NotificationIngestor = NotificationIngestorImpl(
        selfPackageName = appContext.packageName,
        notificationDao = database.notificationDao(),
        restSessionDao = database.restSessionDao(),
        coverageGapDao = database.coverageGapDao(),
        settingsRepository = settingsRepository,
        listenerTracker = listenerConnectionTracker,
        cipher = cipher,
        analysisTaskDao = database.analysisTaskDao(),
        database = database,
        onMessagePersisted = { messageId ->
            messageAnalysisDispatcher.enqueue(messageId)
        },
        onClearPendingTasks = {
            messageAnalysisDispatcher.cancelAndClearPending()
        }
    )

    val dataRetentionManager = DataRetentionManager(
        database = database,
        settingsRepository = settingsRepository,
        feedbackRepository = feedbackRepository,
        restSessionManager = restSessionManager,
        notificationIngestor = notificationIngestor,
        briefingRepository = briefingRepository,
        dndController = dndController
    )

    init {
        AlarmChannels.ensureChannels(appContext)
    }
}
