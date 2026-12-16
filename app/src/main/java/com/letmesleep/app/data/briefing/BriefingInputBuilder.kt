package com.letmesleep.app.data.briefing

import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.security.TextCipher
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.domain.briefing.BriefingFollowUpLink
import com.letmesleep.app.domain.briefing.BriefingSessionContext
import com.letmesleep.app.domain.briefing.BriefingSourceAlarmExecution
import com.letmesleep.app.domain.briefing.BriefingSourceDecision
import com.letmesleep.app.domain.briefing.BriefingSourceEvent
import com.letmesleep.app.domain.briefing.BriefingSourceGap
import com.letmesleep.app.domain.briefing.BriefingSourceMessage
import com.letmesleep.app.domain.briefing.BriefingSourceWakePlan
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class BriefingInputBuilder(
    private val database: LetMeSleepDatabase,
    private val settingsRepository: AppSettingsRepository,
    private val cipher: TextCipher
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun buildForSession(sessionId: String): BriefingSessionContext? = withContext(Dispatchers.IO) {
        val session = database.restSessionDao().getById(sessionId) ?: return@withContext null
        val settings = settingsRepository.settings.first()
        val conversations = database.notificationDao().getAllConversationsSync().associateBy { it.id }

        // Strictly scoped to target sessionId — never query global recent 100 messages
        val messages = database.notificationDao().getMessagesForSessionSync(sessionId)
        val events = database.eventDao().getEventsForSessionSync(sessionId)
        val decisions = database.eventDao().getDecisionsForSessionSync(sessionId)
        val plans = database.wakePlanDao().getPlansForSessionSync(sessionId)
        val executions = database.alarmExecutionDao().getForSessionSync(sessionId)
        val gaps = database.coverageGapDao().getForSessionSync(sessionId)

        val eventIds = events.map { it.id }
        val evidencesByEvent = if (eventIds.isNotEmpty()) {
            database.eventDao().getEvidencesForEvents(eventIds)
                .groupBy({ it.eventId }, { it.messageId })
        } else {
            emptyMap()
        }

        val sessionMessageIdSet = messages.map { it.id }.toSet()
        val totalLinkedCountByEvent = evidencesByEvent.mapValues { (_, list) -> list.distinct().size }
        val sourceMessages = messages.map { m ->
            val conv = conversations[m.conversationId]
            val decrypted = cipher.decrypt(m.contentEncrypted) ?: ""
            BriefingSourceMessage(
                messageId = m.id,
                sessionId = sessionId,
                conversationId = m.conversationId,
                conversationLabel = conv?.displayName ?: "会话",
                conversationType = conv?.type ?: "UNKNOWN",
                sourceApp = conv?.app ?: "OTHER",
                senderLabel = m.senderLabel,
                content = decrypted,
                visibility = m.visibility,
                receivedAtMillis = m.receivedAtMillis
            )
        }

        val sourceEvents = events.map { ev ->
            val conv = conversations[ev.conversationId]
            val linkedIds = evidencesByEvent[ev.id].orEmpty()
                .filter { it in sessionMessageIdSet }
            BriefingSourceEvent(
                eventId = ev.id,
                sessionId = sessionId,
                conversationId = ev.conversationId,
                conversationLabel = conv?.displayName ?: "会话",
                conversationType = conv?.type ?: "UNKNOWN",
                title = ev.title,
                status = ev.status,
                risk = ev.risk,
                urgency = ev.urgency,
                completionDeadlineAtIso = ev.completionDeadlineAtIso,
                interventionDeadlineAtIso = ev.interventionDeadlineAtIso,
                estimatedMaxMinutes = ev.estimatedMaxMinutes,
                revision = ev.revision,
                requiresUser = ev.requiresUser,
                reason = ev.reason,
                updatedAtMillis = ev.updatedAtMillis,
                matchedWatchIntent = ev.matchedWatchIntent,
                watchIntentEvidence = ev.watchIntentEvidence,
                evidenceMessageIds = linkedIds
            )
        }

        val sourceDecisions = decisions.map { dec ->
            BriefingSourceDecision(
                decisionId = dec.id,
                eventId = dec.eventId,
                eventRevision = dec.eventRevision,
                outcome = dec.outcome,
                action = dec.action,
                reason = dec.reason,
                validationStatus = dec.validationStatus,
                targetWakeAtMillis = dec.targetWakeAtMillis,
                createdAtMillis = dec.createdAtMillis
            )
        }

        val sourcePlans = plans.map { p ->
            BriefingSourceWakePlan(
                planId = p.id,
                eventId = p.eventId,
                planType = p.planType,
                state = p.state,
                targetAtMillis = p.targetAtMillis,
                title = p.title
            )
        }

        val sourceExecutions = executions.map { ex ->
            BriefingSourceAlarmExecution(
                planId = ex.planId,
                planType = ex.planType,
                status = ex.status,
                targetAtMillis = ex.targetAtMillis,
                audioStartedAtMillis = ex.audioStartedAtMillis,
                userStoppedAtMillis = ex.userStoppedAtMillis
            )
        }

        val sourceGaps = gaps.map { g ->
            BriefingSourceGap(
                gapId = g.id,
                startAtMillis = g.startAtMillis,
                endAtMillis = g.endAtMillis,
                cause = g.cause,
                severity = g.severity
            )
        }

        val nickname = extractUserNickname(settings)
        val fallbackCount = maxOf(
            session.aiFallbackCount,
            decisions.count { it.validationStatus.contains("FALLBACK") || it.validationStatus.startsWith("INVALID") }
        )
        val incompleteCount = database.analysisTaskDao().countIncompleteTasksForSession(sessionId)

        val activeFollowUps = database.persistentFollowUpDao().getActive()
            .filter { fu ->
                fu.sourceSessionId != sessionId &&
                    fu.conversationId != "manual-followup" &&
                    fu.conversationId.isNotBlank()
            }
            .map { fu ->
                val priorIssueNum = fu.sourceSessionId?.let { srcSid ->
                    database.briefingDao().getIssueBySessionId(srcSid)?.issueNumber
                }
                BriefingFollowUpLink(
                    followUpId = fu.id,
                    sourceEventId = fu.sourceEventId.orEmpty(),
                    sourceSessionId = fu.sourceSessionId.orEmpty(),
                    priorIssueNumber = priorIssueNum,
                    title = fu.title,
                    conversationId = fu.conversationId,
                    conversationLabel = fu.conversationLabel,
                    lastEvaluatedAtMillis = maxOf(fu.updatedAtMillis, fu.createdAtMillis)
                )
            }

        BriefingSessionContext(
            sessionId = sessionId,
            restMode = runCatching { RestMode.valueOf(session.mode) }.getOrDefault(RestMode.NIGHT),
            guardMode = runCatching { GuardMode.valueOf(session.guardMode) }.getOrDefault(GuardMode.SHADOW),
            startAtMillis = session.startAtMillis,
            plannedEndAtMillis = session.plannedEndAtMillis,
            endAtMillis = session.actualEndAtMillis ?: System.currentTimeMillis(),
            userNickname = nickname,
            watchIntent = session.watchIntentSnapshot.orEmpty(),
            messages = sourceMessages,
            events = sourceEvents,
            decisions = sourceDecisions,
            wakePlans = sourcePlans,
            alarmExecutions = sourceExecutions,
            coverageGaps = sourceGaps,
            activeFollowUps = activeFollowUps,
            totalEventLinkedEvidenceCount = totalLinkedCountByEvent,
            aiFallbackCount = fallbackCount,
            incompleteAnalysisCount = incompleteCount,
            blockedConversationIds = settings.aiBlockedConversationIds,
            privacyLevel = settings.privacyLevel,
            redactBeforeAi = settings.redactSensitiveBeforeAi
        )
    }

    private fun extractUserNickname(settings: AppSettings): String {
        if (settings.userProfileEncryptedJson.isBlank()) return ""
        val raw = cipher.decrypt(settings.userProfileEncryptedJson) ?: return ""
        val profile = runCatching { json.decodeFromString<UserProfileContext>(raw) }.getOrNull() ?: return ""
        return profile.aliases
            .split('、', ',', '，', ';', '；', '\n', ' ')
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
    }
}
