package com.letmesleep.app.data.analysis

import androidx.room.withTransaction
import com.letmesleep.app.data.db.ConversationEntity
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.EventDao
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.EventEvidenceEntity
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.db.MessageEntity
import com.letmesleep.app.data.db.NotificationDao
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.db.SourcePolicyDao
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.analysis.ActiveEventSummary
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.ContextWindowBuilder
import com.letmesleep.app.domain.analysis.EventAnalysisRequest
import com.letmesleep.app.domain.analysis.EventAggregationEngine
import com.letmesleep.app.domain.analysis.EventMatcher
import com.letmesleep.app.domain.analysis.EventRisk
import com.letmesleep.app.domain.analysis.EventStatus
import com.letmesleep.app.domain.analysis.EventUrgency
import com.letmesleep.app.domain.analysis.PriorEventSnapshot
import com.letmesleep.app.domain.analysis.ScheduleContextBuilder
import com.letmesleep.app.domain.analysis.TriState
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.domain.security.SensitiveTextRedactor
import kotlinx.serialization.json.Json
import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.SourceApp
import com.letmesleep.app.domain.policy.MessageSource
import com.letmesleep.app.domain.policy.PolicyModeScope
import com.letmesleep.app.domain.policy.PolicyResolver
import com.letmesleep.app.domain.policy.PolicyScopeType
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.ResolvedPolicy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.policy.SourcePolicyRule
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

data class PreparedMessageAnalysis(
    val activeSession: RestSessionEntity,
    val triggerMsg: MessageEntity,
    val conv: ConversationEntity,
    val mode: RestMode,
    val settings: AppSettings,
    val resolvedPolicy: ResolvedPolicy
)

private data class PreAnalysisSnapshot(
    val sessionId: String,
    val conversationId: String,
    val triggerMessageId: String,
    val guardMode: String,
    val candidateRevisions: Map<String, Int>,
    val allowedEventIds: Set<String>
)

private data class CommitResult(
    val shouldTriggerWake: Boolean,
    val eventId: String,
    val revision: Int,
    val title: String,
    val reason: String,
    val action: WakeAction,
    val targetMillis: Long?,
    val latestSafeMillis: Long?,
    val staleConflict: Boolean = false
)

class StaleAnalysisConflictException(message: String) : IllegalStateException(message)

class MessageAnalysisPipeline(
    private val notificationDao: NotificationDao,
    private val restSessionDao: RestSessionDao,
    private val sourcePolicyDao: SourcePolicyDao,
    private val eventDao: EventDao,
    private val settingsRepository: AppSettingsRepository? = null,
    private val cipher: TextCipher,
    private val policyResolver: PolicyResolver,
    private val aggregationEngine: EventAggregationEngine,
    private val database: LetMeSleepDatabase? = null,
    private val settingsProvider: (suspend () -> AppSettings)? = null,
    private val onWakeActionReady: (suspend (
        sessionId: String,
        guardMode: String,
        eventId: String,
        revision: Int,
        action: WakeAction,
        targetWakeAtMillis: Long?,
        latestSafeWakeAtMillis: Long?,
        title: String,
        reason: String
    ) -> Unit)? = null
) : AnalysisPipelineExecutor {
    suspend fun processNewMessage(messageId: String) {
        val prepared = prepareTriage(messageId) ?: return
        executePrepared(prepared)
    }

    override suspend fun triageMessage(messageId: String): AnalysisTriage? {
        val prepared = prepareTriage(messageId) ?: return null
        val triggerPlain = cipher.decrypt(prepared.triggerMsg.contentEncrypted).orEmpty()
        val lower = triggerPlain.lowercase()
        val hasUrgentSignal = URGENT_BYPASS_KEYWORDS.any { lower.contains(it) } ||
            prepared.resolvedPolicy.strategy == PolicyStrategy.HIGH_ATTENTION ||
            (prepared.settings.watchIntentText.isNotBlank() &&
                prepared.settings.watchIntentText
                    .split('、', ',', '，', ';', '；', '\n', ' ')
                    .map { it.trim().lowercase() }
                    .filter { it.length >= 2 }
                    .any { lower.contains(it) })
        return AnalysisTriage(
            messageId = messageId,
            conversationId = prepared.conv.id,
            strategy = prepared.resolvedPolicy.strategy,
            payload = prepared,
            isGroupChat = prepared.conv.type == "GROUP",
            sessionId = prepared.activeSession.id,
            bypassGroupDebounce = hasUrgentSignal
        )
    }

    override suspend fun executeFastPath(triage: AnalysisTriage) {
        val prepared = triage.payload as? PreparedMessageAnalysis ?: return
        executePrepared(prepared, triage.mergedMessageIds)
    }

    override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
        val prepared = triage.payload as? PreparedMessageAnalysis ?: return
        val outcome = executePreparedInternal(prepared, triage.mergedMessageIds, throwOnStaleConflict = true)
        if (outcome == ExecutionStatus.STALE_CONFLICT) {
            throw StaleAnalysisConflictException("并发事件版本冲突，触发有界重分析")
        }
    }

    suspend fun prepareTriage(messageId: String): PreparedMessageAnalysis? {
        val activeSession = restSessionDao.getActiveSession() ?: return null
        val triggerMsg = notificationDao.getMessageById(messageId) ?: return null
        if (triggerMsg.sessionId == null || triggerMsg.sessionId != activeSession.id) return null
        val conv = notificationDao.getConversationById(triggerMsg.conversationId) ?: return null
        val sender = triggerMsg.senderId?.let { notificationDao.getSenderAliasById(it) }

        val mode = runCatching { RestMode.valueOf(activeSession.mode) }.getOrDefault(RestMode.NIGHT)
        val settings = settingsProvider?.invoke()
            ?: settingsRepository?.settings?.first()
            ?: AppSettings()
        val rules = sourcePolicyDao.getAllEnabled().mapNotNull { entity ->
            runCatching {
                SourcePolicyRule(
                    id = entity.id,
                    scopeType = PolicyScopeType.valueOf(entity.scopeType),
                    scopeId = entity.scopeId,
                    mode = PolicyModeScope.valueOf(entity.mode),
                    strategy = PolicyStrategy.valueOf(entity.strategy),
                    enabled = entity.enabled
                )
            }.getOrNull()
        }

        val resolvedPolicy = policyResolver.resolve(
            source = MessageSource(
                app = runCatching { SourceApp.valueOf(conv.app) }.getOrDefault(SourceApp.OTHER),
                conversationId = conv.id,
                senderId = sender?.id,
                senderConfidence = runCatching {
                    IdentityConfidence.valueOf(sender?.identityConfidence ?: "UNKNOWN")
                }.getOrDefault(IdentityConfidence.UNKNOWN),
                senderUserConfirmed = sender?.userConfirmed ?: false
            ),
            mode = mode,
            rules = rules
        )
        return PreparedMessageAnalysis(
            activeSession = activeSession,
            triggerMsg = triggerMsg,
            conv = conv,
            mode = mode,
            settings = settings,
            resolvedPolicy = resolvedPolicy
        )
    }

    private enum class ExecutionStatus {
        DONE,
        STALE_CONFLICT
    }

    suspend fun executePrepared(
        prepared: PreparedMessageAnalysis,
        mergedMessageIds: List<String> = emptyList()
    ) {
        executePreparedInternal(prepared, mergedMessageIds, throwOnStaleConflict = false)
    }

    private suspend fun executePreparedInternal(
        prepared: PreparedMessageAnalysis,
        mergedMessageIds: List<String>,
        throwOnStaleConflict: Boolean
    ): ExecutionStatus {
        val activeSession = prepared.activeSession
        val triggerMsg = prepared.triggerMsg
        val messageId = triggerMsg.id
        val batchMessageIds = (mergedMessageIds + messageId).distinct()
        val conv = prepared.conv
        val mode = prepared.mode
        val settings = prepared.settings
        val resolvedPolicy = prepared.resolvedPolicy

        val activeEventsInDb = eventDao.findActiveEventsForSessionConversation(activeSession.id, conv.id)
        val activeEventSummaries = activeEventsInDb.map { ev ->
            ActiveEventSummary(
                eventId = ev.id,
                title = ev.title,
                status = ev.status,
                risk = ev.risk,
                completionDeadlineAt = ev.completionDeadlineAtIso,
                reason = ev.reason
            )
        }
        val candidateEventId = UUID.randomUUID().toString()
        val candidateRevision = 1
        val snapshot = PreAnalysisSnapshot(
            sessionId = activeSession.id,
            conversationId = conv.id,
            triggerMessageId = messageId,
            guardMode = activeSession.guardMode,
            candidateRevisions = activeEventsInDb.associate { it.id to it.revision },
            allowedEventIds = activeEventsInDb.map { it.id }.toSet()
        )

        val zone = ZoneId.systemDefault()
        fun toSnippet(msg: MessageEntity): ContextMessageSnippet {
            val plain = cipher.decrypt(msg.contentEncrypted) ?: ""
            return ContextMessageSnippet(
                messageId = msg.id,
                senderLabel = msg.senderLabel,
                content = plain,
                receivedAtIso = OffsetDateTime.ofInstant(Instant.ofEpochMilli(msg.receivedAtMillis), zone).toString()
            )
        }

        val pinnedEntities = activeEventsInDb
            .flatMap { ev -> eventDao.getEvidenceMessagesForEvent(ev.id).take(2) }
            .distinctBy { it.id }
            .sortedWith(compareBy<MessageEntity>({ it.receivedAtMillis }, { it.id }))
        val batchEntities = (notificationDao.getMessagesByIds(batchMessageIds) + triggerMsg)
            .distinctBy { it.id }
            .sortedWith(compareBy<MessageEntity>({ it.receivedAtMillis }, { it.id }))
        val recentEntities = notificationDao.getMessagesForConversationSince(conv.id, activeSession.startAtMillis, limit = 50)
            .sortedWith(compareBy<MessageEntity>({ it.receivedAtMillis }, { it.id }))

        val snippets = ContextWindowBuilder.build(
            pinnedEvidenceMessages = pinnedEntities.map(::toSnippet),
            batchMessages = batchEntities.map(::toSnippet),
            recentMessages = recentEntities.map(::toSnippet)
        )
        val triggerPlain = snippets.lastOrNull { it.messageId == messageId }?.content.orEmpty()
        val preMatchedId = EventMatcher.resolveTargetEventId(
            aiMatchedEventId = null,
            messageContent = triggerPlain,
            activeEvents = activeEventSummaries,
            isFallback = true
        )
        val priorRisk = activeEventsInDb.firstOrNull { it.id == preMatchedId }
            ?.let { runCatching { EventRisk.valueOf(it.risk) }.getOrNull() }

        val userProfile = settings.userProfileEncryptedJson
            .takeIf { it.isNotBlank() }
            ?.let { enc -> cipher.decrypt(enc) }
            ?.let { raw -> runCatching { Json.decodeFromString<UserProfileContext>(raw) }.getOrNull() }
            ?: UserProfileContext()

        val nowDt = OffsetDateTime.now(zone)
        val relevantScheduleSummary = ScheduleContextBuilder.buildMinimalSummary(
            profile = userProfile,
            now = nowDt,
            redactSensitive = settings.redactSensitiveBeforeAi || settings.privacyLevel == "STRICT"
        )

        val requestId = UUID.randomUUID().toString()
        val request = EventAnalysisRequest(
            requestId = requestId,
            sessionId = activeSession.id,
            eventId = candidateEventId,
            eventRevision = candidateRevision,
            currentTimeIso = nowDt.toString(),
            zoneId = zone.id,
            restMode = mode,
            plannedEndTimeIso = activeSession.plannedEndAtMillis?.let {
                OffsetDateTime.ofInstant(Instant.ofEpochMilli(it), zone).toString()
            },
            appliedStrategy = resolvedPolicy.strategy,
            conversationLabel = conv.displayName,
            messages = snippets,
            userProfile = userProfile,
            activeEvents = activeEventSummaries,
            isPrivateChat = conv.type == "PRIVATE",
            watchIntent = activeSession.watchIntentSnapshot ?: settings.watchIntentText,
            allowCloudAi = settings.privacyLevel != "LOCAL_ONLY" && conv.id !in settings.aiBlockedConversationIds,
            sensitivityPreset = settings.guardSensitivityPreset,
            relevantScheduleSummary = relevantScheduleSummary,
            batchMessageIds = batchMessageIds.toSet()
        )

        // Never double-deduct wash-up prep time: use configured W as single prep, plus commuteMinutes when travel needed.
        val commuteMin = if (userProfile.enableScheduleInAi) userProfile.commuteMinutes.coerceIn(0, 120) else 0
        val wakeConfig = if (mode == RestMode.NIGHT) {
            WakeCalculationConfig(
                preparationMinutes = settings.nightPrepMinutes,
                safetyBufferMinutes = settings.nightBufferMinutes,
                attentionWindowMinutes = settings.attentionWindowMinutes,
                commuteMinutes = commuteMin
            )
        } else {
            WakeCalculationConfig(
                preparationMinutes = settings.napPrepMinutes,
                safetyBufferMinutes = settings.napBufferMinutes,
                attentionWindowMinutes = settings.attentionWindowMinutes,
                commuteMinutes = commuteMin
            )
        }

        val willCallCloudAi = request.allowCloudAi &&
            resolvedPolicy.strategy !in setOf(PolicyStrategy.ALWAYS_WAKE, PolicyStrategy.NEVER_WAKE)
        val reservedBudget = if (willCallCloudAi) {
            restSessionDao.tryReserveAiCallBudget(snapshot.sessionId, settings.maxAiCallsPerSession) > 0
        } else {
            false
        }
        val budgetExceeded = willCallCloudAi && !reservedBudget
        val priorSnapshots = activeEventsInDb.associate { ev ->
            ev.id to PriorEventSnapshot(
                eventId = ev.id,
                status = runCatching { EventStatus.valueOf(ev.status) }.getOrDefault(EventStatus.OPEN),
                risk = runCatching { EventRisk.valueOf(ev.risk) }.getOrDefault(EventRisk.UNKNOWN),
                urgency = runCatching { EventUrgency.valueOf(ev.urgency) }.getOrDefault(EventUrgency.UNKNOWN),
                requiresUser = runCatching { TriState.valueOf(ev.requiresUser) }.getOrDefault(TriState.UNKNOWN),
                completionDeadlineAtIso = ev.completionDeadlineAtIso,
                interventionDeadlineAtIso = ev.interventionDeadlineAtIso,
                estimatedMaxMinutes = ev.estimatedMaxMinutes,
                reason = ev.reason
            )
        }

        val outcome = aggregationEngine.evaluate(
            request = request,
            currentRevisionProvider = { candidateRevision },
            priorRisk = priorRisk,
            reliableNormalWakeAt = activeSession.plannedEndAtMillis?.let { Instant.ofEpochMilli(it) },
            wakeConfig = wakeConfig,
            budgetExceeded = budgetExceeded,
            priorEvents = priorSnapshots
        )

        if (outcome.aiRequestAttempted || outcome.validationStatus.contains("FALLBACK")) {
            val isFallback = outcome.validationStatus.contains("FALLBACK") || outcome.validationStatus.startsWith("INVALID")
            val additionalRequests = if (outcome.aiRequestAttempted && !reservedBudget) 1 else 0
            restSessionDao.recordAiCallOutcome(
                sessionId = snapshot.sessionId,
                requests = additionalRequests,
                successes = if (outcome.aiSucceeded) 1 else 0,
                failures = if (outcome.aiRequestAttempted && !outcome.aiSucceeded) 1 else 0,
                timeouts = if (outcome.aiTimeoutOrRateLimit) 1 else 0,
                retries = outcome.aiRetryCount,
                fallbacks = if (isFallback) 1 else 0,
                promptTokens = outcome.tokenUsage?.promptTokens,
                completionTokens = outcome.tokenUsage?.completionTokens,
                totalTokens = outcome.tokenUsage?.totalTokens
            )
        }

        val d = outcome.decision
        val matchedEventId = outcome.matchedTargetEventId ?: EventMatcher.resolveTargetEventId(
            aiMatchedEventId = d.matchedEventId,
            messageContent = triggerPlain,
            activeEvents = activeEventSummaries,
            isFallback = outcome.validationStatus != "VALID"
        )

        val commitBlock: suspend () -> CommitResult? = {
            val liveSession = restSessionDao.getById(snapshot.sessionId)
            val liveMsg = notificationDao.getMessageById(snapshot.triggerMessageId)
            if (liveSession == null ||
                liveSession.state !in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING") ||
                liveMsg == null ||
                liveMsg.sessionId != liveSession.id
            ) {
                null
            } else if (!outcome.accepted || outcome.validationStatus == "STALE_DISCARDED") {
                eventDao.insertDecisionLog(
                    DecisionLogEntity(
                        id = UUID.randomUUID().toString(),
                        requestId = requestId,
                        sessionId = liveSession.id,
                        eventId = matchedEventId ?: candidateEventId,
                        eventRevision = snapshot.candidateRevisions[matchedEventId] ?: 1,
                        model = outcome.modelUsed,
                        outcome = "STALE_DISCARDED",
                        reason = "AI 响应已过期被丢弃",
                        validationStatus = "STALE_DISCARDED",
                        action = "NONE",
                        targetWakeAtMillis = null,
                        createdAtMillis = System.currentTimeMillis(),
                        promptTokens = outcome.tokenUsage?.promptTokens,
                        completionTokens = outcome.tokenUsage?.completionTokens,
                        totalTokens = outcome.tokenUsage?.totalTokens
                    )
                )
                CommitResult(
                    shouldTriggerWake = false,
                    eventId = matchedEventId ?: candidateEventId,
                    revision = snapshot.candidateRevisions[matchedEventId] ?: 1,
                    title = "",
                    reason = "",
                    action = WakeAction.IGNORE_TO_SUMMARY,
                    targetMillis = null,
                    latestSafeMillis = null,
                    staleConflict = true
                )
            } else {
                // Re-resolve latest policy in case user changed rule to NEVER_WAKE while AI was in flight
                val latestRules = sourcePolicyDao.getAllEnabled().mapNotNull { entity ->
                    runCatching {
                        SourcePolicyRule(
                            id = entity.id,
                            scopeType = PolicyScopeType.valueOf(entity.scopeType),
                            scopeId = entity.scopeId,
                            mode = PolicyModeScope.valueOf(entity.mode),
                            strategy = PolicyStrategy.valueOf(entity.strategy),
                            enabled = entity.enabled
                        )
                    }.getOrNull()
                }
                val sender = liveMsg.senderId?.let { notificationDao.getSenderAliasById(it) }
                val latestPolicy = policyResolver.resolve(
                    source = MessageSource(
                        app = runCatching { SourceApp.valueOf(conv.app) }.getOrDefault(SourceApp.OTHER),
                        conversationId = conv.id,
                        senderId = sender?.id,
                        senderConfidence = runCatching {
                            IdentityConfidence.valueOf(sender?.identityConfidence ?: "UNKNOWN")
                        }.getOrDefault(IdentityConfidence.UNKNOWN),
                        senderUserConfirmed = sender?.userConfirmed ?: false
                    ),
                    mode = mode,
                    rules = latestRules
                )

                val matchedEntity = if (matchedEventId != null) {
                    if (matchedEventId !in snapshot.allowedEventIds) {
                        null
                    } else {
                        val liveEvent = eventDao.getEventById(matchedEventId)
                        // Never resurrect deleted events, never overwrite closed/cancelled/newer-revision events
                        if (liveEvent == null ||
                            liveEvent.sessionId != snapshot.sessionId ||
                            liveEvent.conversationId != snapshot.conversationId ||
                            liveEvent.status in setOf("CANCELLED", "RESOLVED") ||
                            liveEvent.revision != snapshot.candidateRevisions[matchedEventId]
                        ) {
                            eventDao.insertDecisionLog(
                                DecisionLogEntity(
                                    id = UUID.randomUUID().toString(),
                                    requestId = requestId,
                                    sessionId = liveSession.id,
                                    eventId = matchedEventId,
                                    eventRevision = liveEvent?.revision ?: (snapshot.candidateRevisions[matchedEventId] ?: 1),
                                    model = outcome.modelUsed,
                                    outcome = "STALE_DISCARDED",
                                    reason = "目标事件已删除、关闭或版本已更新，丢弃过期 AI 响应",
                                    validationStatus = "STALE_DISCARDED",
                                    action = "NONE",
                                    targetWakeAtMillis = null,
                                    createdAtMillis = System.currentTimeMillis(),
                                    promptTokens = outcome.tokenUsage?.promptTokens,
                                    completionTokens = outcome.tokenUsage?.completionTokens,
                                    totalTokens = outcome.tokenUsage?.totalTokens
                                )
                            )
                            null
                        } else {
                            liveEvent
                        }
                    }
                } else {
                    null
                }

                // If matchedEventId was non-null but invalidated above, signal stale conflict
                if (matchedEventId != null && matchedEntity == null) {
                    CommitResult(
                        shouldTriggerWake = false,
                        eventId = matchedEventId,
                        revision = snapshot.candidateRevisions[matchedEventId] ?: 1,
                        title = "",
                        reason = "",
                        action = WakeAction.IGNORE_TO_SUMMARY,
                        targetMillis = null,
                        latestSafeMillis = null,
                        staleConflict = true
                    )
                } else {
                    val forcedSilence = latestPolicy.strategy == PolicyStrategy.NEVER_WAKE
                    val forcedAlwaysWake = latestPolicy.strategy == PolicyStrategy.ALWAYS_WAKE
                    val preserveMatchedPrior = !forcedSilence && !forcedAlwaysWake && outcome.preserveExistingPlan && matchedEntity != null
                    val finalEventId = matchedEntity?.id ?: candidateEventId
                    val finalRevision = when {
                        preserveMatchedPrior -> matchedEntity!!.revision
                        else -> (matchedEntity?.revision ?: 0) + 1
                    }
                    val rawTitle = if (preserveMatchedPrior) {
                        matchedEntity!!.title
                    } else {
                        d.eventTitle?.trim()?.takeIf { it.isNotEmpty() }
                            ?.let { "${conv.displayName} · $it" }
                            ?: matchedEntity?.title
                            ?: "${conv.displayName} · ${triggerMsg.senderLabel}"
                    }
                    val sanitizedTitle = SensitiveTextRedactor.redact(rawTitle)
                    val sanitizedReason = SensitiveTextRedactor.redact(
                        if (preserveMatchedPrior) {
                            "${matchedEntity!!.reason} | ${d.reason}".take(380)
                        } else {
                            d.reason
                        }
                    )
                    val sanitizedEvidence = if (preserveMatchedPrior) {
                        matchedEntity!!.watchIntentEvidence
                    } else {
                        d.watchIntentEvidence?.let { SensitiveTextRedactor.redact(it) }
                    }

                    val effectiveWake = if (forcedSilence) null else outcome.wakeResult
                    val effectiveAction = effectiveWake?.action ?: WakeAction.IGNORE_TO_SUMMARY
                    val targetMillis = effectiveWake?.targetWakeAt?.toEpochMilli()
                    val latestSafeMillis = effectiveWake?.latestSafeWakeAt?.toEpochMilli()

                    eventDao.upsertEvent(
                        if (preserveMatchedPrior) {
                            matchedEntity!!.copy(
                                status = if (matchedEntity.status == "OPEN") "UPDATED" else matchedEntity.status,
                                reason = sanitizedReason,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        } else {
                            EventEntity(
                                id = finalEventId,
                                sessionId = liveSession.id,
                                conversationId = conv.id,
                                title = sanitizedTitle,
                                status = if (forcedSilence && matchedEntity != null) "CANCELLED" else d.eventStatus.name,
                                risk = if (forcedSilence) "LOW" else d.risk.name,
                                urgency = if (forcedSilence) "CAN_WAIT" else d.urgency.name,
                                completionDeadlineAtIso = if (forcedSilence) null else d.completionDeadlineAt,
                                interventionDeadlineAtIso = if (forcedSilence) null else d.interventionDeadlineAt,
                                estimatedMaxMinutes = if (forcedSilence) null else d.estimatedDurationMinutes?.max,
                                revision = finalRevision,
                                requiresUser = if (forcedSilence) "NO" else d.requiresUser.name,
                                reason = if (forcedSilence) "等待期间规则已切换为硬静默，仅入摘要" else sanitizedReason,
                                updatedAtMillis = System.currentTimeMillis(),
                                matchedWatchIntent = d.matchedWatchIntent,
                                watchIntentEvidence = sanitizedEvidence
                            )
                        }
                    )
                    val validSnippetIds = snippets.map { it.messageId }.toSet()
                    val allEvidenceToPersist = (
                        batchMessageIds +
                            d.evidenceIds.filter { it in validSnippetIds } +
                            d.deadlineEvidenceIds.filter { it in validSnippetIds } +
                            d.resolutionEvidenceIds.filter { it in validSnippetIds }
                        ).distinct()
                    val deadlineIdSet = d.deadlineEvidenceIds.toSet()
                    val resolutionIdSet = d.resolutionEvidenceIds.toSet()
                    allEvidenceToPersist.forEach { evMsgId ->
                        val relationType = when {
                            evMsgId in resolutionIdSet -> "RESOLUTION"
                            evMsgId in deadlineIdSet -> "DEADLINE"
                            matchedEntity == null && evMsgId == batchMessageIds.lastOrNull() -> "PRIMARY"
                            else -> "CONTEXT"
                        }
                        eventDao.insertEvidence(
                            EventEvidenceEntity(
                                eventId = finalEventId,
                                messageId = evMsgId,
                                relationType = relationType
                            )
                        )
                    }
                    eventDao.insertDecisionLog(
                        DecisionLogEntity(
                            id = UUID.randomUUID().toString(),
                            requestId = requestId,
                            sessionId = liveSession.id,
                            eventId = finalEventId,
                            eventRevision = finalRevision,
                            model = outcome.modelUsed,
                            outcome = effectiveAction.name,
                            reason = SensitiveTextRedactor.redact("${d.reason} | ${effectiveWake?.explanation.orEmpty()} | 策略:${latestPolicy.trace.lastOrNull().orEmpty()}"),
                            validationStatus = outcome.validationStatus,
                            action = if (liveSession.guardMode == "SHADOW") "SHADOW_${effectiveAction.name}" else effectiveAction.name,
                            targetWakeAtMillis = targetMillis,
                            createdAtMillis = System.currentTimeMillis(),
                            promptTokens = outcome.tokenUsage?.promptTokens,
                            completionTokens = outcome.tokenUsage?.completionTokens,
                            totalTokens = outcome.tokenUsage?.totalTokens,
                            latencyMillis = outcome.aiLatencyMillis,
                            retryCount = outcome.aiRetryCount,
                            isTimeout = outcome.aiIsTimeout,
                            isRateLimited429 = outcome.aiIsRateLimited429,
                            isStructuredFailure = outcome.aiStructuredFailure
                        )
                    )
                    CommitResult(
                        shouldTriggerWake = (forcedSilence && matchedEntity != null) ||
                            (!forcedSilence && !preserveMatchedPrior && effectiveWake != null),
                        eventId = finalEventId,
                        revision = finalRevision,
                        title = sanitizedTitle,
                        reason = sanitizedReason,
                        action = effectiveAction,
                        targetMillis = targetMillis,
                        latestSafeMillis = latestSafeMillis
                    )
                }
            }
        }

        val committed = if (database != null) {
            database.withTransaction { commitBlock() }
        } else {
            commitBlock()
        }

        if (committed != null && committed.staleConflict) {
            return if (throwOnStaleConflict) ExecutionStatus.STALE_CONFLICT else ExecutionStatus.DONE
        }

        if (committed != null && committed.shouldTriggerWake) {
            onWakeActionReady?.invoke(
                snapshot.sessionId,
                snapshot.guardMode,
                committed.eventId,
                committed.revision,
                committed.action,
                committed.targetMillis,
                committed.latestSafeMillis,
                committed.title,
                committed.reason
            )
        }
        return ExecutionStatus.DONE
    }

    companion object {
        private val URGENT_BYPASS_KEYWORDS = listOf(
            "紧急", "救命", "立刻", "马上", "出事", "着火", "医院", "报警",
            "快接电话", "服务器挂", "告警", "急事", "emergency", "urgent"
        )
    }
}
