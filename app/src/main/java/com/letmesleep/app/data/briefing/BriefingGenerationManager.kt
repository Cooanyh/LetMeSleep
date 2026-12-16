package com.letmesleep.app.data.briefing

import androidx.room.withTransaction
import com.letmesleep.app.data.db.BriefingDao
import com.letmesleep.app.data.db.BriefingGenerationTaskEntity
import com.letmesleep.app.data.db.LetMeSleepDatabase
import com.letmesleep.app.data.db.PersistentFollowUpDao
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.briefing.BriefingEditionResolver
import com.letmesleep.app.domain.briefing.BriefingEditorialEngine
import com.letmesleep.app.domain.briefing.BriefingGenerationSource
import com.letmesleep.app.domain.briefing.BriefingGenerationState
import com.letmesleep.app.domain.briefing.BriefingIssue
import com.letmesleep.app.domain.briefing.BriefingSessionContext
import com.letmesleep.app.domain.briefing.LocalBriefingGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates idempotent local + AI newspaper generation, crash/restart recovery,
 * monotonic issue numbering, and deletion protection against late AI completions.
 */
class BriefingGenerationManager(
    private val database: LetMeSleepDatabase? = null,
    private val briefingDao: BriefingDao,
    private val briefingRepository: BriefingRepository,
    private val inputBuilder: BriefingInputBuilder? = null,
    private val contextProvider: (suspend (String) -> BriefingSessionContext?)? = null,
    private val editorialEngine: BriefingEditorialEngine,
    private val settingsRepository: AppSettingsRepository? = null,
    private val settingsProvider: (suspend () -> AppSettings)? = null,
    private val restSessionDao: RestSessionDao? = database?.restSessionDao(),
    private val followUpDao: PersistentFollowUpDao? = database?.persistentFollowUpDao(),
    private val issueNumberAllocator: (suspend () -> Int)? = null,
    private val onBackgroundIssueReady: (suspend (BriefingIssue) -> Unit)? = null,
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val issueNumberMutex = Mutex()

    private suspend fun <T> runTx(block: suspend () -> T): T {
        return if (database != null) {
            database.withTransaction { block() }
        } else {
            block()
        }
    }

    private suspend fun loadContext(sessionId: String): BriefingSessionContext? {
        return contextProvider?.invoke(sessionId) ?: inputBuilder?.buildForSession(sessionId)
    }

    private suspend fun loadSettings(): AppSettings {
        return settingsProvider?.invoke() ?: settingsRepository?.settings?.first() ?: AppSettings()
    }

    private suspend fun <T> withSessionLock(sessionId: String, block: suspend () -> T): T =
        briefingRepository.withSessionLock(sessionId, block)

    /**
     * Called synchronously/immediately when a rest session ends.
     * 1. Guarantees a local edition is generated and persisted immediately (idempotent per sessionId).
     * 2. Optionally launches async AI editorial upgrade without blocking session end.
     */
    suspend fun onSessionCompleted(
        sessionId: String,
        triggerAsyncAi: Boolean = true
    ): BriefingIssue? {
        val localIssue = generateLocalEdition(sessionId, markAiPending = triggerAsyncAi && canUseBriefingCloudAi())
            ?: return null

        if (triggerAsyncAi && canUseBriefingCloudAi()) {
            scope.launch {
                val upgraded = upgradeIssueWithAi(sessionId, expectedRevision = localIssue.generationRevision)
                if (upgraded != null) {
                    onBackgroundIssueReady?.invoke(upgraded)
                }
            }
        } else {
            onBackgroundIssueReady?.invoke(localIssue)
        }
        return localIssue
    }

    /**
     * Generates or returns the existing local edition for [sessionId].
     * Safe to invoke multiple times for the same sessionId.
     */
    suspend fun generateLocalEdition(
        sessionId: String,
        markAiPending: Boolean = false
    ): BriefingIssue? = withSessionLock(sessionId) {
        val existingTask = briefingDao.getTaskBySessionId(sessionId)
        if (existingTask?.state == BriefingRepository.TASK_STATE_DELETED) {
            return@withSessionLock null
        }

        if (briefingRepository.hasUndecryptableIssue(sessionId)) {
            briefingDao.upsertTask(
                BriefingGenerationTaskEntity(
                    sessionId = sessionId,
                    state = "FAILED",
                    generationRevision = existingTask?.generationRevision ?: 1,
                    allowAiRetry = false,
                    attempts = (existingTask?.attempts ?: 0) + 1,
                    lastError = "本地密钥已失效或简报密文损坏，请删除该期刊后重新生成",
                    createdAtMillis = existingTask?.createdAtMillis ?: System.currentTimeMillis(),
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            return@withSessionLock null
        }

        val existingIssue = briefingRepository.getIssue(sessionId)
        if (existingIssue != null) {
            return@withSessionLock existingIssue
        }

        val ctx = loadContext(sessionId) ?: return@withSessionLock null
        val zone = zoneIdProvider()
        val now = System.currentTimeMillis()
        val issueNum = allocateUniqueIssueNumber()
        val aiEligible = markAiPending && hasCloudEligibleContent(ctx)

        val localContent = LocalBriefingGenerator.generate(
            ctx = ctx,
            issueNumber = issueNum,
            zoneId = zone
        )

        val initialState = if (aiEligible) {
            BriefingGenerationState.AI_GENERATING
        } else {
            BriefingGenerationState.LOCAL_READY
        }

        val issue = BriefingIssue(
            sessionId = sessionId,
            issueNumber = issueNum,
            publicationDateIso = BriefingEditionResolver.formatPublicationDateIso(ctx.endAtMillis, zone),
            yearMonth = BriefingEditionResolver.formatYearMonth(ctx.endAtMillis, zone),
            restMode = ctx.restMode,
            editionLabel = BriefingEditionResolver.resolveEditionLabel(ctx.restMode, ctx.endAtMillis, zone),
            greetingText = BriefingEditionResolver.resolveGreeting(ctx.endAtMillis, zone),
            restStartAtMillis = ctx.startAtMillis,
            restEndAtMillis = ctx.endAtMillis,
            generatedAtMillis = now,
            generationState = initialState,
            generationSource = BriefingGenerationSource.LOCAL,
            content = localContent,
            isBookmarked = false,
            isRead = false,
            autoPresentedAtMillis = null,
            scrollAnchorIndex = 0,
            generationRevision = 1,
            updatedAtMillis = now
        )

        runTx {
            val latestTask = briefingDao.getTaskBySessionId(sessionId)
            if (latestTask?.state == BriefingRepository.TASK_STATE_DELETED) {
                return@runTx
            }
            briefingDao.upsertTask(
                BriefingGenerationTaskEntity(
                    sessionId = sessionId,
                    state = if (aiEligible) BriefingRepository.TASK_STATE_LOCAL_DONE else BriefingRepository.TASK_STATE_COMPLETED,
                    generationRevision = 1,
                    allowAiRetry = aiEligible,
                    attempts = latestTask?.attempts ?: 0,
                    lastError = null,
                    createdAtMillis = latestTask?.createdAtMillis ?: now,
                    updatedAtMillis = now
                )
            )
            briefingRepository.saveIssue(issue)
        }
        val persisted = briefingRepository.getIssue(sessionId)
        if (persisted != null) {
            recordFollowUpProgress(persisted)
        }
        persisted
    }

    /**
     * Explicit user-initiated AI regeneration for an existing issue (bumps revision).
     */
    suspend fun regenerateIssueWithAi(sessionId: String): BriefingIssue? {
        if (briefingRepository.getIssue(sessionId) == null) {
            generateLocalEdition(sessionId, markAiPending = true) ?: return null
        }

        val nextRev = withSessionLock(sessionId) {
            val task = briefingDao.getTaskBySessionId(sessionId)
            val currentIssue = briefingRepository.getIssue(sessionId) ?: return@withSessionLock null
            if (task?.state == BriefingRepository.TASK_STATE_DELETED) return@withSessionLock null

            val rev = currentIssue.generationRevision + 1
            val now = System.currentTimeMillis()
            val generatingIssue = currentIssue.copy(
                generationState = BriefingGenerationState.AI_GENERATING,
                generationRevision = rev,
                lastError = null,
                updatedAtMillis = now
            )
            runTx {
                briefingDao.upsertTask(
                    BriefingGenerationTaskEntity(
                        sessionId = sessionId,
                        state = BriefingRepository.TASK_STATE_AI_RUNNING,
                        generationRevision = rev,
                        allowAiRetry = true,
                        attempts = (task?.attempts ?: 0) + 1,
                        lastError = null,
                        createdAtMillis = task?.createdAtMillis ?: now,
                        updatedAtMillis = now
                    )
                )
                briefingRepository.saveIssue(generatingIssue)
            }
            rev
        } ?: return null
        return upgradeIssueWithAi(sessionId, expectedRevision = nextRev)
    }

    suspend fun upgradeIssueWithAi(
        sessionId: String,
        expectedRevision: Int
    ): BriefingIssue? {
        val currentIssue = briefingRepository.getIssue(sessionId) ?: return null
        val currentTask = briefingDao.getTaskBySessionId(sessionId)
        if (currentTask?.state == BriefingRepository.TASK_STATE_DELETED) return null
        if (currentIssue.generationRevision != expectedRevision) return null

        val ctx = loadContext(sessionId) ?: return null
        val allowAi = canUseBriefingCloudAi()
        val zone = zoneIdProvider()

        val outcome = editorialEngine.compose(
            ctx = ctx,
            issueNumber = currentIssue.issueNumber,
            allowAiEditorial = allowAi,
            zoneId = zone
        )

        return withSessionLock(sessionId) {
            val latestTask = briefingDao.getTaskBySessionId(sessionId)
            val latestIssue = briefingRepository.getIssue(sessionId)
            // Never resurrect a deleted issue, and never overwrite a newer user regeneration
            if (latestTask?.state == BriefingRepository.TASK_STATE_DELETED ||
                latestIssue == null ||
                latestIssue.generationRevision != expectedRevision
            ) {
                return@withSessionLock null
            }

            val now = System.currentTimeMillis()
            val updatedIssue = latestIssue.copy(
                generationState = outcome.state,
                generationSource = outcome.source,
                content = outcome.content,
                lastError = outcome.errorMessage,
                updatedAtMillis = now
            )

            runTx {
                briefingDao.upsertTask(
                    BriefingGenerationTaskEntity(
                        sessionId = sessionId,
                        state = BriefingRepository.TASK_STATE_COMPLETED,
                        generationRevision = expectedRevision,
                        allowAiRetry = outcome.source != BriefingGenerationSource.AI,
                        attempts = (latestTask?.attempts ?: 0) + 1,
                        lastError = outcome.errorMessage,
                        createdAtMillis = latestTask?.createdAtMillis ?: now,
                        updatedAtMillis = now
                    )
                )
                briefingRepository.saveIssue(updatedIssue)
            }
            recordFollowUpProgress(updatedIssue)

            // Record briefing AI usage into session counters without affecting active rest sessions
            if (outcome.tokenUsage != null || outcome.source == BriefingGenerationSource.AI || outcome.source == BriefingGenerationSource.LOCAL_FALLBACK) {
                val isAi = outcome.source == BriefingGenerationSource.AI
                val isFallback = outcome.source == BriefingGenerationSource.LOCAL_FALLBACK
                if (isAi || isFallback) {
                    restSessionDao?.recordAiCallOutcome(
                        sessionId = sessionId,
                        requests = 1,
                        successes = if (isAi) 1 else 0,
                        failures = if (isFallback) 1 else 0,
                        timeouts = 0,
                        retries = 0,
                        fallbacks = if (isFallback) 1 else 0,
                        promptTokens = outcome.tokenUsage?.promptTokens,
                        completionTokens = outcome.tokenUsage?.completionTokens,
                        totalTokens = outcome.tokenUsage?.totalTokens
                    )
                }
            }
            updatedIssue
        }
    }

    /**
     * Recovers unfinished briefing tasks after process restart and creates local-only
     * compatibility editions for historical ended sessions without auto-uploading to cloud AI.
     */
    suspend fun recoverPendingOrMissingIssues() {
        val recoverable = briefingDao.getRecoverableTasks()
        for (task in recoverable) {
            val issue = briefingRepository.getIssue(task.sessionId)
                ?: generateLocalEdition(task.sessionId, markAiPending = task.allowAiRetry)
            if (issue != null && task.allowAiRetry && canUseBriefingCloudAi()) {
                upgradeIssueWithAi(task.sessionId, expectedRevision = issue.generationRevision)
            } else if (issue != null && issue.generationState == BriefingGenerationState.AI_GENERATING) {
                // Ensure stuck AI_GENERATING transitions cleanly to LOCAL_READY under lock + DELETED check
                withSessionLock(task.sessionId) {
                    runTx {
                        val latestTask = briefingDao.getTaskBySessionId(task.sessionId)
                        val latestIssue = briefingRepository.getIssue(task.sessionId)
                        if (latestTask?.state != BriefingRepository.TASK_STATE_DELETED &&
                            latestIssue != null &&
                            latestIssue.generationState == BriefingGenerationState.AI_GENERATING
                        ) {
                            briefingRepository.saveIssue(
                                latestIssue.copy(
                                    generationState = BriefingGenerationState.LOCAL_READY,
                                    generationSource = BriefingGenerationSource.LOCAL,
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                            )
                            briefingDao.upsertTask(
                                latestTask?.copy(
                                    state = BriefingRepository.TASK_STATE_COMPLETED,
                                    updatedAtMillis = System.currentTimeMillis()
                                ) ?: task.copy(
                                    state = BriefingRepository.TASK_STATE_COMPLETED,
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
            }
        }

        // Local-only compatibility migration for older ended sessions (never auto-uploads to cloud)
        val recentEnded = restSessionDao?.getRecentEndedSessions(limit = 20).orEmpty()
        for (sess in recentEnded.sortedBy { it.actualEndAtMillis ?: it.startAtMillis }) {
            if (sess.actualEndAtMillis == null && sess.state !in setOf("COMPLETED", "FAILED")) continue
            val task = briefingDao.getTaskBySessionId(sess.id)
            if (task?.state == BriefingRepository.TASK_STATE_DELETED) continue
            if (briefingRepository.getIssue(sess.id) == null) {
                generateLocalEdition(sess.id, markAiPending = false)
            }
        }
    }

    private suspend fun canUseBriefingCloudAi(): Boolean {
        val settings: AppSettings = loadSettings()
        return settings.privacyLevel != "LOCAL_ONLY" &&
            settings.aiCloudConsentGranted &&
            settings.aiBriefingCloudConsentGranted &&
            settings.aiBaseUrl.isNotBlank() &&
            settings.aiModel.isNotBlank() &&
            settings.aiApiKeyEncrypted.isNotBlank()
    }

    private fun hasCloudEligibleContent(ctx: BriefingSessionContext): Boolean {
        return ctx.cloudAllowedMessageIds.isNotEmpty() || ctx.cloudAllowedEventIds.isNotEmpty()
    }

    private suspend fun allocateUniqueIssueNumber(): Int = issueNumberMutex.withLock {
        if (issueNumberAllocator != null) {
            return@withLock issueNumberAllocator.invoke()
        }
        val dbMax = briefingDao.getMaxIssueNumber() ?: 0
        settingsRepository?.allocateNextIssueNumber(dbMax) ?: (dbMax + 1)
    }

    /**
     * Marks any active PersistentFollowUpEntity matched in this newly published issue
     * so future issues only surface subsequent genuinely new updates, and prior issues
     * know a follow-up report has already been issued.
     */
    private suspend fun recordFollowUpProgress(issue: BriefingIssue) {
        val dao = followUpDao ?: return
        val followUpIds = (issue.content.leadArticles + issue.content.sections.flatMap { it.articles })
            .mapNotNull { it.followUpId }
            .distinct()
        if (followUpIds.isEmpty()) return

        val evalMillis = maxOf(issue.restEndAtMillis, issue.generatedAtMillis)
        val issueLabel = BriefingEditionResolver.formatShortIssueNumber(issue.issueNumber)
        for (fuId in followUpIds) {
            val existing = dao.getById(fuId) ?: continue
            if (existing.status != "ACTIVE") continue
            if (existing.lastEvaluatedSessionId == issue.sessionId) continue
            dao.upsert(
                existing.copy(
                    lastEvaluatedSessionId = issue.sessionId,
                    lastEvaluationNote = "已于$issueLabel 生成后续报道",
                    updatedAtMillis = maxOf(existing.updatedAtMillis, evalMillis)
                )
            )
        }
    }
}
