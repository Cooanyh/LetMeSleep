package com.letmesleep.app.data.analysis

import com.letmesleep.app.data.db.ConversationEntity
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.EventDao
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.EventEvidenceEntity
import com.letmesleep.app.data.db.MessageEntity
import com.letmesleep.app.data.db.NotificationDao
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.db.SourcePolicyDao
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.EventAnalysisRequest
import com.letmesleep.app.domain.analysis.EventAggregationEngine
import com.letmesleep.app.domain.analysis.EventRisk
import com.letmesleep.app.domain.analysis.UserProfileContext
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

class MessageAnalysisPipeline(
    private val notificationDao: NotificationDao,
    private val restSessionDao: RestSessionDao,
    private val sourcePolicyDao: SourcePolicyDao,
    private val eventDao: EventDao,
    private val settingsRepository: AppSettingsRepository,
    private val cipher: TextCipher,
    private val policyResolver: PolicyResolver,
    private val aggregationEngine: EventAggregationEngine,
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
        return AnalysisTriage(
            messageId = messageId,
            conversationId = prepared.conv.id,
            strategy = prepared.resolvedPolicy.strategy,
            payload = prepared
        )
    }

    override suspend fun executeFastPath(triage: AnalysisTriage) {
        val prepared = triage.payload as? PreparedMessageAnalysis ?: return
        executePrepared(prepared)
    }

    override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
        val prepared = triage.payload as? PreparedMessageAnalysis ?: return
        executePrepared(prepared)
    }

    suspend fun prepareTriage(messageId: String): PreparedMessageAnalysis? {
        val activeSession = restSessionDao.getActiveSession() ?: return null
        val triggerMsg = notificationDao.getMessageById(messageId) ?: return null
        val conv = notificationDao.getConversationById(triggerMsg.conversationId) ?: return null
        val sender = triggerMsg.senderId?.let { notificationDao.getSenderAliasById(it) }

        val mode = runCatching { RestMode.valueOf(activeSession.mode) }.getOrDefault(RestMode.NIGHT)
        val settings = settingsRepository.settings.first()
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

    suspend fun executePrepared(prepared: PreparedMessageAnalysis) {
        val activeSession = prepared.activeSession
        val triggerMsg = prepared.triggerMsg
        val messageId = triggerMsg.id
        val conv = prepared.conv
        val mode = prepared.mode
        val settings = prepared.settings
        val resolvedPolicy = prepared.resolvedPolicy

        val existingEvent = eventDao.findActiveEventForSessionConversation(activeSession.id, conv.id)
        val eventId = existingEvent?.id ?: UUID.randomUUID().toString()
        val newRevision = (existingEvent?.revision ?: 0) + 1
        val nowMillis = System.currentTimeMillis()
        val priorRisk = existingEvent?.let { runCatching { EventRisk.valueOf(it.risk) }.getOrNull() }

        // Save/bump event revision before async AI call so stale responses can be detected
        eventDao.upsertEvent(
            EventEntity(
                id = eventId,
                sessionId = activeSession.id,
                conversationId = conv.id,
                title = existingEvent?.title ?: "${conv.displayName} 事件",
                status = existingEvent?.status ?: "OPEN",
                risk = existingEvent?.risk ?: "UNKNOWN",
                urgency = existingEvent?.urgency ?: "UNKNOWN",
                completionDeadlineAtIso = existingEvent?.completionDeadlineAtIso,
                interventionDeadlineAtIso = existingEvent?.interventionDeadlineAtIso,
                estimatedMaxMinutes = existingEvent?.estimatedMaxMinutes,
                revision = newRevision,
                requiresUser = existingEvent?.requiresUser ?: "UNKNOWN",
                reason = existingEvent?.reason ?: "等待分析",
                updatedAtMillis = nowMillis
            )
        )
        eventDao.insertEvidence(
            EventEvidenceEntity(
                eventId = eventId,
                messageId = messageId,
                relationType = if (existingEvent == null) "PRIMARY" else "CONTEXT"
            )
        )

        val convMessages = notificationDao.getRecentMessagesForConversationSince(conv.id, activeSession.startAtMillis)
            .sortedBy { it.receivedAtMillis }
        val zone = ZoneId.systemDefault()
        val snippets = convMessages.map { msg ->
            val plain = cipher.decrypt(msg.contentEncrypted) ?: ""
            ContextMessageSnippet(
                messageId = msg.id,
                senderLabel = msg.senderLabel,
                content = plain,
                receivedAtIso = OffsetDateTime.ofInstant(Instant.ofEpochMilli(msg.receivedAtMillis), zone).toString()
            )
        }

        val userProfile = settings.userProfileEncryptedJson
            .takeIf { it.isNotBlank() }
            ?.let { enc -> cipher.decrypt(enc) }
            ?.let { raw -> runCatching { Json.decodeFromString<UserProfileContext>(raw) }.getOrNull() }
            ?: UserProfileContext()

        val requestId = UUID.randomUUID().toString()
        val request = EventAnalysisRequest(
            requestId = requestId,
            sessionId = activeSession.id,
            eventId = eventId,
            eventRevision = newRevision,
            currentTimeIso = OffsetDateTime.now(zone).toString(),
            zoneId = zone.id,
            restMode = mode,
            plannedEndTimeIso = activeSession.plannedEndAtMillis?.let {
                OffsetDateTime.ofInstant(Instant.ofEpochMilli(it), zone).toString()
            },
            appliedStrategy = resolvedPolicy.strategy,
            conversationLabel = conv.displayName,
            messages = snippets,
            userProfile = userProfile
        )

        val wakeConfig = if (mode == RestMode.NIGHT) {
            WakeCalculationConfig(
                preparationMinutes = settings.nightPrepMinutes,
                safetyBufferMinutes = settings.nightBufferMinutes,
                attentionWindowMinutes = settings.attentionWindowMinutes
            )
        } else {
            WakeCalculationConfig(
                preparationMinutes = settings.napPrepMinutes,
                safetyBufferMinutes = settings.napBufferMinutes,
                attentionWindowMinutes = settings.attentionWindowMinutes
            )
        }

        val outcome = aggregationEngine.evaluate(
            request = request,
            currentRevisionProvider = {
                // Synchronous snapshot not ideal inside suspend lambda; re-read from DB via runBlocking or check after
                newRevision
            },
            priorRisk = priorRisk,
            reliableNormalWakeAt = activeSession.plannedEndAtMillis?.let { Instant.ofEpochMilli(it) },
            wakeConfig = wakeConfig
        )

        // Re-check latest revision in DB to guarantee stale AI responses never overwrite newer events
        val latestEventInDb = eventDao.getEventById(eventId)
        if (latestEventInDb != null && latestEventInDb.revision != newRevision) {
            eventDao.insertDecisionLog(
                DecisionLogEntity(
                    id = UUID.randomUUID().toString(),
                    requestId = requestId,
                    sessionId = activeSession.id,
                    eventId = eventId,
                    eventRevision = newRevision,
                    model = outcome.modelUsed,
                    outcome = "STALE_DISCARDED",
                    reason = "数据库事件版本已更新至 rev=${latestEventInDb.revision}，丢弃 rev=$newRevision 结果",
                    validationStatus = "STALE_DISCARDED",
                    action = "NONE",
                    targetWakeAtMillis = null,
                    createdAtMillis = System.currentTimeMillis()
                )
            )
            return
        }

        val d = outcome.decision
        eventDao.upsertEvent(
            EventEntity(
                id = eventId,
                sessionId = activeSession.id,
                conversationId = conv.id,
                title = "${conv.displayName} · ${triggerMsg.senderLabel}",
                status = d.eventStatus.name,
                risk = d.risk.name,
                urgency = d.urgency.name,
                completionDeadlineAtIso = d.completionDeadlineAt,
                interventionDeadlineAtIso = d.interventionDeadlineAt,
                estimatedMaxMinutes = d.estimatedDurationMinutes?.max,
                revision = newRevision,
                requiresUser = d.requiresUser.name,
                reason = d.reason,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        for (msg in convMessages) {
            eventDao.insertEvidence(
                EventEvidenceEntity(
                    eventId = eventId,
                    messageId = msg.id,
                    relationType = if (msg.id == messageId) "PRIMARY" else "CONTEXT"
                )
            )
        }

        val wake = outcome.wakeResult
        val targetMillis = wake?.targetWakeAt?.toEpochMilli()
        val latestSafeMillis = wake?.latestSafeWakeAt?.toEpochMilli()
        eventDao.insertDecisionLog(
            DecisionLogEntity(
                id = UUID.randomUUID().toString(),
                requestId = requestId,
                sessionId = activeSession.id,
                eventId = eventId,
                eventRevision = newRevision,
                model = outcome.modelUsed,
                outcome = wake?.action?.name ?: "IGNORE_TO_SUMMARY",
                reason = "${d.reason} | ${wake?.explanation.orEmpty()} | 策略:${resolvedPolicy.trace.lastOrNull().orEmpty()}",
                validationStatus = outcome.validationStatus,
                action = if (activeSession.guardMode == "SHADOW") "SHADOW_${wake?.action?.name ?: "NONE"}" else (wake?.action?.name ?: "NONE"),
                targetWakeAtMillis = targetMillis,
                createdAtMillis = System.currentTimeMillis()
            )
        )

        if (wake != null) {
            onWakeActionReady?.invoke(
                activeSession.id,
                activeSession.guardMode,
                eventId,
                newRevision,
                wake.action,
                targetMillis,
                latestSafeMillis,
                "${conv.displayName} · ${triggerMsg.senderLabel}",
                d.reason
            )
        }
    }
}
