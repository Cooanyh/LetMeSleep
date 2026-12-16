package com.letmesleep.app.data.analysis

import com.letmesleep.app.data.db.AnalysisTaskDao
import com.letmesleep.app.data.db.AnalysisTaskEntity
import com.letmesleep.app.data.db.CoverageGapDao
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.domain.policy.PolicyStrategy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class AnalysisTriage(
    val messageId: String,
    val conversationId: String,
    val strategy: PolicyStrategy,
    val payload: Any? = null,
    val isGroupChat: Boolean = false,
    val sessionId: String? = null,
    val bypassGroupDebounce: Boolean = false,
    val mergedMessageIds: List<String> = emptyList()
) {
    val isFastLocalPath: Boolean
        get() = strategy == PolicyStrategy.ALWAYS_WAKE || strategy == PolicyStrategy.NEVER_WAKE
}

data class AnalysisQueueSnapshot(
    val pendingCount: Int = 0,
    val runningCount: Int = 0,
    val failedCount: Int = 0,
    val backlogCount: Int = 0,
    val queueSaturated: Boolean = false,
    val lastError: String? = null
)

interface AnalysisPipelineExecutor {
    suspend fun triageMessage(messageId: String): AnalysisTriage?
    suspend fun executeFastPath(triage: AnalysisTriage)
    suspend fun executeAiAnalysis(triage: AnalysisTriage)
}

/**
 * Decouples notification ingestion from slow AI network calls:
 * - Room (AnalysisTaskDao) is the durable source of truth; in-memory queue only bounds concurrency.
 * - Fast local rules (ALWAYS_WAKE / NEVER_WAKE) bypass capacity/AI semaphore/debounce immediately.
 * - Completing tasks automatically drain remaining DB-backed PENDING tasks without requiring restart.
 * - Atomic task claiming prevents duplicate execution across concurrent recovery/drain paths.
 * - Group aggregation uses deterministic total order (createdAtMillis, messageId), bounded max wait,
 *   same-session/same-conversation scope, and never marks merged messages SKIPPED until batch succeeds.
 */
class MessageAnalysisDispatcher(
    private val executor: AnalysisPipelineExecutor,
    private val maxConcurrentAiCalls: Int = 3,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val analysisTaskDao: AnalysisTaskDao? = null,
    private val restSessionDao: RestSessionDao? = null,
    private val coverageGapDao: CoverageGapDao? = null,
    private val groupDebounceMillis: Long = 0L,
    private val maxGroupWaitMillis: Long = 10_000L,
    private val maxQueueCapacity: Int = 128,
    private val retryDelaysMillis: List<Long> = listOf(2_000L, 5_000L, 15_000L),
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    private val aiSemaphore = Semaphore(maxConcurrentAiCalls.coerceAtLeast(1))
    private val conversationMutexes = ConcurrentHashMap<String, Mutex>()
    private val inFlightMessageIds = ConcurrentHashMap.newKeySet<String>()
    private val fastPathInFlightIds = ConcurrentHashMap.newKeySet<String>()
    private val activeWorkerJobs = ConcurrentHashMap<String, Job>()
    private val saturationGapLoggedSessions = ConcurrentHashMap.newKeySet<String>()

    private val drainMutex = Mutex()
    private val recoveryMutex = Mutex()
    private var retryDrainJob: Job? = null
    private var scheduledRetryAtMillis: Long = Long.MAX_VALUE

    private val fastProbeChannel = Channel<String>(capacity = Channel.UNLIMITED)

    private val _queueState = MutableStateFlow(AnalysisQueueSnapshot())
    val queueState: StateFlow<AnalysisQueueSnapshot> = _queueState.asStateFlow()

    init {
        scope.launch {
            for (msgId in fastProbeChannel) {
                if (msgId in inFlightMessageIds || msgId in fastPathInFlightIds) continue
                runCatching {
                    val triage = executor.triageMessage(msgId)
                    if (triage != null && triage.isFastLocalPath) {
                        executeFastLaneBypass(msgId, triage)
                    }
                }
            }
        }
    }

    fun enqueue(messageId: String) {
        if (messageId in inFlightMessageIds || messageId in fastPathInFlightIds) return
        if (inFlightMessageIds.size >= maxQueueCapacity) {
            onQueueSaturated(messageId)
            return
        }
        if (!inFlightMessageIds.add(messageId)) return
        if (inFlightMessageIds.size > maxQueueCapacity) {
            inFlightMessageIds.remove(messageId)
            onQueueSaturated(messageId)
            return
        }

        _queueState.update { it.copy(pendingCount = it.pendingCount + 1) }
        val job = scope.launch {
            launchTaskWorker(messageId)
        }
        activeWorkerJobs[messageId] = job
        job.invokeOnCompletion { activeWorkerJobs.remove(messageId, job) }
    }

    private fun onQueueSaturated(messageId: String) {
        _queueState.update { it.copy(queueSaturated = true) }
        // Probe on dedicated single fast-lane worker so ALWAYS_WAKE/NEVER_WAKE is never starved by full AI queue
        fastProbeChannel.trySend(messageId)
        scope.launch {
            refreshBacklogSnapshot(logGapIfNeeded = true)
        }
    }

    private suspend fun executeFastLaneBypass(messageId: String, triage: AnalysisTriage) {
        if (!fastPathInFlightIds.add(messageId)) return
        val now = clockMillis()
        try {
            val existing = analysisTaskDao?.getByMessageId(messageId)
            if (existing != null && existing.state in TERMINAL_STATES) return
            if (analysisTaskDao != null && existing != null) {
                val claimed = analysisTaskDao.claimPendingTask(messageId, now)
                if (claimed == 0) return
            }
            _queueState.update { it.copy(runningCount = it.runningCount + 1) }
            try {
                executor.executeFastPath(triage)
                analysisTaskDao?.updateTaskState(
                    messageId = messageId,
                    state = STATE_COMPLETED,
                    attempts = existing?.attempts ?: 0,
                    lastError = null,
                    nextRetryAtMillis = null,
                    mergedIntoMessageId = null,
                    updatedAtMillis = clockMillis()
                )
            } finally {
                _queueState.update { it.copy(runningCount = (it.runningCount - 1).coerceAtLeast(0)) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Throwable) {
            val safeErr = err.javaClass.simpleName
            val attempts = (analysisTaskDao?.getByMessageId(messageId)?.attempts ?: 0) + 1
            val terminal = attempts >= MAX_ATTEMPTS
            analysisTaskDao?.updateTaskState(
                messageId = messageId,
                state = if (terminal) STATE_FAILED else STATE_PENDING,
                attempts = attempts,
                lastError = safeErr,
                nextRetryAtMillis = if (terminal) null else clockMillis() + backoffDelayForAttempt(attempts),
                mergedIntoMessageId = null,
                updatedAtMillis = clockMillis()
            )
            _queueState.update { it.copy(failedCount = it.failedCount + 1, lastError = safeErr) }
        } finally {
            fastPathInFlightIds.remove(messageId)
            scheduleDrain()
        }
    }

    private suspend fun launchTaskWorker(messageId: String) {
        var markedRunning = false
        val claimedSiblings = mutableListOf<AnalysisTaskEntity>()
        try {
            val now = clockMillis()
            val existingTask = analysisTaskDao?.getByMessageId(messageId)
            if (existingTask != null) {
                if (existingTask.state in TERMINAL_STATES) {
                    return
                }
                val retryAt = existingTask.nextRetryAtMillis
                if (retryAt != null && retryAt > now) {
                    scheduleRetryDrain(retryAt)
                    return
                }
                if (restSessionDao != null) {
                    val activeSession = restSessionDao.getActiveSession()
                    val sessionEnded = activeSession == null ||
                        existingTask.sessionId == null ||
                        existingTask.sessionId != activeSession.id
                    if (sessionEnded) {
                        analysisTaskDao?.updateTaskState(
                            messageId = messageId,
                            state = STATE_EXPIRED,
                            attempts = existingTask.attempts,
                            lastError = "会话已结束，不补发分析",
                            nextRetryAtMillis = null,
                            mergedIntoMessageId = null,
                            updatedAtMillis = now
                        )
                        return
                    }
                }
            }

            val triage = executor.triageMessage(messageId)
            if (triage == null) {
                if (analysisTaskDao != null && existingTask != null) {
                    analysisTaskDao.updateTaskState(
                        messageId = messageId,
                        state = STATE_SKIPPED,
                        attempts = existingTask.attempts,
                        lastError = null,
                        nextRetryAtMillis = null,
                        mergedIntoMessageId = null,
                        updatedAtMillis = clockMillis()
                    )
                }
                return
            }

            if (triage.isFastLocalPath) {
                if (analysisTaskDao != null && existingTask != null) {
                    if (analysisTaskDao.claimPendingTask(messageId, clockMillis()) == 0) return
                }
                markedRunning = true
                _queueState.update {
                    it.copy(
                        pendingCount = (it.pendingCount - 1).coerceAtLeast(0),
                        runningCount = it.runningCount + 1
                    )
                }
                executor.executeFastPath(triage)
                analysisTaskDao?.updateTaskState(
                    messageId = messageId,
                    state = STATE_COMPLETED,
                    attempts = existingTask?.attempts ?: 0,
                    lastError = null,
                    nextRetryAtMillis = null,
                    mergedIntoMessageId = null,
                    updatedAtMillis = clockMillis()
                )
                return
            }

            val shouldDebounce = triage.isGroupChat && groupDebounceMillis > 0L && !triage.bypassGroupDebounce
            if (shouldDebounce) {
                delay(groupDebounceMillis)
            }

            val convMutex = conversationMutexes.computeIfAbsent(triage.conversationId) { Mutex() }
            convMutex.withLock {
                val lockNow = clockMillis()
                val batchIds = mutableListOf(messageId)

                if (analysisTaskDao != null) {
                    val latestSelf = analysisTaskDao.getByMessageId(messageId)
                    if (latestSelf != null) {
                        if (latestSelf.state in TERMINAL_STATES) return@withLock
                        if (shouldDebounce) {
                            val eligible = analysisTaskDao
                                .getPendingForSessionConversation(triage.sessionId, triage.conversationId)
                                .filter {
                                    it.state == STATE_PENDING &&
                                        it.priority == 0 &&
                                        (it.nextRetryAtMillis == null || it.nextRetryAtMillis <= lockNow)
                                }
                                .sortedWith(compareBy<AnalysisTaskEntity>({ it.createdAtMillis }, { it.messageId }))

                            if (eligible.none { it.messageId == messageId }) {
                                // Already claimed or expired while waiting
                                return@withLock
                            }

                            val oldest = eligible.first()
                            val leader = eligible.last()
                            val maxWaitExceeded = (lockNow - oldest.createdAtMillis) >= maxGroupWaitMillis

                            if (leader.messageId != messageId &&
                                !maxWaitExceeded &&
                                leader.messageId in inFlightMessageIds
                            ) {
                                // Yield to deterministic newer leader; keep self PENDING in DB as safety net
                                return@withLock
                            }

                            // Current message is the batch leader: claim self + up to MAX_GROUP_BATCH_SIZE siblings
                            val candidates = eligible.take(MAX_GROUP_BATCH_SIZE)
                            val selfClaimed = analysisTaskDao.claimPendingTask(messageId, lockNow)
                            if (selfClaimed == 0) return@withLock

                            for (cand in candidates) {
                                if (cand.messageId == messageId) continue
                                if (analysisTaskDao.claimPendingTask(cand.messageId, lockNow) == 1) {
                                    claimedSiblings.add(cand)
                                    batchIds.add(cand.messageId)
                                }
                            }
                        } else {
                            if (analysisTaskDao.claimPendingTask(messageId, lockNow) == 0) return@withLock
                        }
                    }
                }

                aiSemaphore.withPermit {
                    markedRunning = true
                    _queueState.update {
                        it.copy(
                            pendingCount = (it.pendingCount - 1).coerceAtLeast(0),
                            runningCount = it.runningCount + 1
                        )
                    }
                    val freshBase = executor.triageMessage(messageId) ?: triage
                    val freshTriage = freshBase.copy(mergedMessageIds = batchIds.distinct())
                    executor.executeAiAnalysis(freshTriage)

                    val doneAt = clockMillis()
                    val selfAttempts = analysisTaskDao?.getByMessageId(messageId)?.attempts ?: existingTask?.attempts ?: 0
                    analysisTaskDao?.updateTaskState(
                        messageId = messageId,
                        state = STATE_COMPLETED,
                        attempts = selfAttempts,
                        lastError = null,
                        nextRetryAtMillis = null,
                        mergedIntoMessageId = null,
                        updatedAtMillis = doneAt
                    )
                    for (sibling in claimedSiblings) {
                        analysisTaskDao?.updateTaskState(
                            messageId = sibling.messageId,
                            state = STATE_SKIPPED,
                            attempts = sibling.attempts,
                            lastError = "同群短时聚合已由 ${messageId.take(8)} 合并分析",
                            nextRetryAtMillis = null,
                            mergedIntoMessageId = messageId,
                            updatedAtMillis = doneAt
                        )
                    }
                    claimedSiblings.clear()
                }
            }
            if (conversationMutexes.size > 64 && !convMutex.isLocked) {
                conversationMutexes.remove(triage.conversationId, convMutex)
            }
        } catch (cancelled: CancellationException) {
            // Revert claimed siblings back to PENDING on cancellation so no message is dropped
            val now = clockMillis()
            for (sibling in claimedSiblings) {
                runCatching {
                    analysisTaskDao?.updateTaskState(
                        messageId = sibling.messageId,
                        state = STATE_PENDING,
                        attempts = sibling.attempts,
                        lastError = null,
                        nextRetryAtMillis = null,
                        mergedIntoMessageId = null,
                        updatedAtMillis = now
                    )
                }
            }
            throw cancelled
        } catch (conflict: StaleAnalysisConflictException) {
            val now = clockMillis()
            for (sibling in claimedSiblings) {
                runCatching {
                    analysisTaskDao?.updateTaskState(
                        messageId = sibling.messageId,
                        state = STATE_PENDING,
                        attempts = sibling.attempts,
                        lastError = null,
                        nextRetryAtMillis = null,
                        mergedIntoMessageId = null,
                        updatedAtMillis = now
                    )
                }
            }
            val currentAttempts = (analysisTaskDao?.getByMessageId(messageId)?.attempts ?: 0) + 1
            val exhausted = currentAttempts > MAX_STALE_CONFLICT_RETRIES
            val nextRetryAt = if (exhausted) null else now + 250L
            analysisTaskDao?.updateTaskState(
                messageId = messageId,
                state = if (exhausted) STATE_FAILED else STATE_PENDING,
                attempts = currentAttempts,
                lastError = conflict.message ?: "STALE_DISCARDED",
                nextRetryAtMillis = nextRetryAt,
                mergedIntoMessageId = null,
                updatedAtMillis = now
            )
            if (exhausted) {
                val activeSession = restSessionDao?.getActiveSession()
                coverageGapDao?.insert(
                    CoverageGapEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = activeSession?.id,
                        startAtMillis = now,
                        endAtMillis = now,
                        cause = "事件并发版本冲突重试已达上限，部分消息未完成分析",
                        severity = "MEDIUM"
                    )
                )
            } else if (nextRetryAt != null) {
                scheduleRetryDrain(nextRetryAt)
            }
        } catch (error: Throwable) {
            val now = clockMillis()
            // Never permanently skip merged siblings when batch fails
            for (sibling in claimedSiblings) {
                runCatching {
                    analysisTaskDao?.updateTaskState(
                        messageId = sibling.messageId,
                        state = STATE_PENDING,
                        attempts = sibling.attempts,
                        lastError = null,
                        nextRetryAtMillis = null,
                        mergedIntoMessageId = null,
                        updatedAtMillis = now
                    )
                }
            }
            val safeError = error.javaClass.simpleName
            val currentAttempts = (analysisTaskDao?.getByMessageId(messageId)?.attempts ?: 0) + 1
            val terminalFail = currentAttempts >= MAX_ATTEMPTS
            val nextRetryAt = if (terminalFail) null else now + backoffDelayForAttempt(currentAttempts)
            analysisTaskDao?.updateTaskState(
                messageId = messageId,
                state = if (terminalFail) STATE_FAILED else STATE_PENDING,
                attempts = currentAttempts,
                lastError = safeError,
                nextRetryAtMillis = nextRetryAt,
                mergedIntoMessageId = null,
                updatedAtMillis = now
            )
            _queueState.update {
                it.copy(
                    failedCount = it.failedCount + 1,
                    lastError = safeError
                )
            }
            if (terminalFail) {
                val activeSession = restSessionDao?.getActiveSession()
                coverageGapDao?.insert(
                    CoverageGapEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = activeSession?.id,
                        startAtMillis = now,
                        endAtMillis = now,
                        cause = "消息分析任务失败已达上限 ($safeError)",
                        severity = "MEDIUM"
                    )
                )
            } else if (nextRetryAt != null) {
                scheduleRetryDrain(nextRetryAt)
            }
            runCatching { android.util.Log.w(TAG, "Analysis failed for task: $safeError (attempt=$currentAttempts)") }
        } finally {
            inFlightMessageIds.remove(messageId)
            _queueState.update {
                if (markedRunning) {
                    it.copy(runningCount = (it.runningCount - 1).coerceAtLeast(0))
                } else {
                    it.copy(pendingCount = (it.pendingCount - 1).coerceAtLeast(0))
                }
            }
            scheduleDrain()
        }
    }

    private fun scheduleDrain() {
        if (analysisTaskDao == null) return
        scope.launch {
            drainPendingTasks()
        }
    }

    private fun scheduleRetryDrain(retryAtMillis: Long) {
        if (analysisTaskDao == null) return
        synchronized(this) {
            if (retryDrainJob?.isActive == true && scheduledRetryAtMillis <= retryAtMillis) {
                return
            }
            retryDrainJob?.cancel()
            scheduledRetryAtMillis = retryAtMillis
            retryDrainJob = scope.launch {
                val waitMs = (retryAtMillis - clockMillis()).coerceAtLeast(10L)
                delay(waitMs)
                synchronized(this@MessageAnalysisDispatcher) {
                    scheduledRetryAtMillis = Long.MAX_VALUE
                }
                drainPendingTasks()
            }
        }
    }

    suspend fun drainPendingTasks(nowMillis: Long = clockMillis()) = drainMutex.withLock {
        val dao = analysisTaskDao ?: return@withLock
        val activeSession = restSessionDao?.getActiveSession()

        val available = (maxQueueCapacity - inFlightMessageIds.size).coerceAtLeast(0)
        if (available > 0) {
            val dueTasks = dao.getDuePendingTasks(nowMillis, available)
            for (task in dueTasks) {
                val expiredByAge = nowMillis - task.createdAtMillis > TASK_MAX_AGE_MILLIS
                val sessionEnded = restSessionDao != null &&
                    (activeSession == null || task.sessionId == null || task.sessionId != activeSession.id)
                when {
                    expiredByAge || sessionEnded -> {
                        dao.updateTaskState(
                            messageId = task.messageId,
                            state = STATE_EXPIRED,
                            attempts = task.attempts,
                            lastError = if (sessionEnded) "会话已结束，不补发分析" else "任务超龄已过期",
                            nextRetryAtMillis = null,
                            mergedIntoMessageId = null,
                            updatedAtMillis = nowMillis
                        )
                    }
                    task.attempts >= MAX_ATTEMPTS -> {
                        dao.updateTaskState(
                            messageId = task.messageId,
                            state = STATE_FAILED,
                            attempts = task.attempts,
                            lastError = task.lastError ?: "超过最大重试次数",
                            nextRetryAtMillis = null,
                            mergedIntoMessageId = null,
                            updatedAtMillis = nowMillis
                        )
                    }
                    else -> {
                        enqueue(task.messageId)
                    }
                }
            }
        }

        val nextRetry = dao.getNextRetryTimeMillis()
        if (nextRetry != null) {
            scheduleRetryDrain(nextRetry)
        }
        refreshBacklogSnapshot(logGapIfNeeded = false)
    }

    suspend fun recoverPendingTasks(nowMillis: Long = clockMillis()) = recoveryMutex.withLock {
        val dao = analysisTaskDao ?: return@withLock
        val activeSession = restSessionDao?.getActiveSession()

        val tasks = dao.getRecoverableTasks(limit = maxOf(maxQueueCapacity * 8, 1000))
        for (task in tasks) {
            // Never disrupt tasks actively running in the current process
            if (task.messageId in inFlightMessageIds || task.messageId in fastPathInFlightIds) {
                continue
            }
            val expiredByAge = nowMillis - task.createdAtMillis > TASK_MAX_AGE_MILLIS
            val sessionEnded = restSessionDao != null &&
                (activeSession == null || task.sessionId == null || task.sessionId != activeSession.id)
            when {
                expiredByAge || sessionEnded -> {
                    dao.updateTaskState(
                        messageId = task.messageId,
                        state = STATE_EXPIRED,
                        attempts = task.attempts,
                        lastError = if (sessionEnded) "会话已结束，不补发分析" else "任务超龄已过期",
                        nextRetryAtMillis = null,
                        mergedIntoMessageId = null,
                        updatedAtMillis = nowMillis
                    )
                }
                task.attempts >= MAX_ATTEMPTS -> {
                    dao.updateTaskState(
                        messageId = task.messageId,
                        state = STATE_FAILED,
                        attempts = task.attempts,
                        lastError = task.lastError ?: "超过最大重试次数",
                        nextRetryAtMillis = null,
                        mergedIntoMessageId = null,
                        updatedAtMillis = nowMillis
                    )
                }
                task.state == STATE_RUNNING -> {
                    // Reset orphaned RUNNING task from a previous dead process
                    dao.updateTaskState(
                        messageId = task.messageId,
                        state = STATE_PENDING,
                        attempts = task.attempts,
                        lastError = task.lastError,
                        nextRetryAtMillis = null,
                        mergedIntoMessageId = null,
                        updatedAtMillis = nowMillis
                    )
                }
            }
        }
        drainPendingTasks(nowMillis)
    }

    suspend fun expireTasksForSession(sessionId: String) {
        val dao = analysisTaskDao ?: return
        dao.expireTasksForSession(sessionId, "休息会话已结束，终止未执行任务", clockMillis())
        refreshBacklogSnapshot(logGapIfNeeded = false)
    }

    suspend fun cancelAndClearPending() {
        synchronized(this) {
            retryDrainJob?.cancel()
            retryDrainJob = null
            scheduledRetryAtMillis = Long.MAX_VALUE
        }
        activeWorkerJobs.values.toList().forEach { it.cancel() }
        activeWorkerJobs.clear()
        inFlightMessageIds.clear()
        fastPathInFlightIds.clear()
        saturationGapLoggedSessions.clear()
        analysisTaskDao?.deleteAll()
        _queueState.value = AnalysisQueueSnapshot()
    }

    private suspend fun refreshBacklogSnapshot(logGapIfNeeded: Boolean) {
        val dao = analysisTaskDao ?: return
        val pendingDb = runCatching { dao.countPendingTasks() }.getOrDefault(0)
        val saturated = pendingDb > maxQueueCapacity || inFlightMessageIds.size >= maxQueueCapacity
        _queueState.update {
            it.copy(
                backlogCount = pendingDb,
                queueSaturated = saturated
            )
        }
        if (logGapIfNeeded && saturated) {
            val activeSession = restSessionDao?.getActiveSession()
            val gapKey = activeSession?.id ?: "__global__"
            if (saturationGapLoggedSessions.add(gapKey)) {
                coverageGapDao?.insert(
                    CoverageGapEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = activeSession?.id,
                        startAtMillis = clockMillis(),
                        endAtMillis = null,
                        cause = "分析队列达到并发上限（内存容量 $maxQueueCapacity），超限任务已持久化排队 ($pendingDb 条待处理)",
                        severity = "MEDIUM"
                    )
                )
            }
        }
    }

    private fun backoffDelayForAttempt(attempt: Int): Long {
        val idx = (attempt - 1).coerceIn(0, retryDelaysMillis.lastIndex.coerceAtLeast(0))
        return retryDelaysMillis.getOrElse(idx) { 5_000L }
    }

    companion object {
        private const val TAG = "AnalysisDispatcher"
        private const val MAX_ATTEMPTS = 3
        private const val MAX_STALE_CONFLICT_RETRIES = 2
        private const val MAX_GROUP_BATCH_SIZE = 20
        private const val TASK_MAX_AGE_MILLIS = 30 * 60 * 1000L
        const val STATE_PENDING = "PENDING"
        const val STATE_RUNNING = "RUNNING"
        const val STATE_COMPLETED = "COMPLETED"
        const val STATE_FAILED = "FAILED"
        const val STATE_SKIPPED = "SKIPPED"
        const val STATE_EXPIRED = "EXPIRED"
        private val TERMINAL_STATES = setOf(STATE_COMPLETED, STATE_FAILED, STATE_SKIPPED, STATE_EXPIRED)
    }
}
