package com.letmesleep.app.data.analysis

import com.letmesleep.app.data.db.AnalysisTaskDao
import com.letmesleep.app.data.db.CoverageGapDao
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.domain.policy.PolicyStrategy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
    val isGroupChat: Boolean = false
) {
    val isFastLocalPath: Boolean
        get() = strategy == PolicyStrategy.ALWAYS_WAKE || strategy == PolicyStrategy.NEVER_WAKE
}

data class AnalysisQueueSnapshot(
    val pendingCount: Int = 0,
    val runningCount: Int = 0,
    val failedCount: Int = 0,
    val lastError: String? = null
)

interface AnalysisPipelineExecutor {
    suspend fun triageMessage(messageId: String): AnalysisTriage?
    suspend fun executeFastPath(triage: AnalysisTriage)
    suspend fun executeAiAnalysis(triage: AnalysisTriage)
}

/**
 * Decouples notification ingestion from slow AI network calls:
 * - Fast local rules (ALWAYS_WAKE / NEVER_WAKE) execute immediately without entering the AI semaphore or debounce.
 * - AI-backed rules serialize within the same conversation while allowing bounded concurrency across conversations.
 * - Persists task state via AnalysisTaskDao for process-death recovery and enforces bounded capacity.
 */
class MessageAnalysisDispatcher(
    private val executor: AnalysisPipelineExecutor,
    private val maxConcurrentAiCalls: Int = 3,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val analysisTaskDao: AnalysisTaskDao? = null,
    private val restSessionDao: RestSessionDao? = null,
    private val coverageGapDao: CoverageGapDao? = null,
    private val groupDebounceMillis: Long = 0L,
    private val maxQueueCapacity: Int = 128
) {
    private val aiSemaphore = Semaphore(maxConcurrentAiCalls.coerceAtLeast(1))
    private val conversationMutexes = ConcurrentHashMap<String, Mutex>()
    private val inFlightMessageIds = ConcurrentHashMap.newKeySet<String>()

    private val _queueState = MutableStateFlow(AnalysisQueueSnapshot())
    val queueState: StateFlow<AnalysisQueueSnapshot> = _queueState.asStateFlow()

    fun enqueue(messageId: String) {
        if (!inFlightMessageIds.add(messageId)) return
        if (inFlightMessageIds.size > maxQueueCapacity) {
            inFlightMessageIds.remove(messageId)
            return
        }
        _queueState.update { it.copy(pendingCount = it.pendingCount + 1) }

        scope.launch {
            var markedRunning = false
            try {
                val existingTask = analysisTaskDao?.getByMessageId(messageId)
                if (existingTask != null && existingTask.state in TERMINAL_STATES) {
                    return@launch
                }

                val triage = executor.triageMessage(messageId)
                if (triage == null) {
                    analysisTaskDao?.updateStatus(
                        messageId = messageId,
                        state = STATE_SKIPPED,
                        attempts = existingTask?.attempts ?: 0,
                        lastError = null,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    return@launch
                }

                if (triage.isFastLocalPath) {
                    markedRunning = true
                    _queueState.update {
                        it.copy(
                            pendingCount = (it.pendingCount - 1).coerceAtLeast(0),
                            runningCount = it.runningCount + 1
                        )
                    }
                    analysisTaskDao?.updateStatus(
                        messageId = messageId,
                        state = STATE_RUNNING,
                        attempts = existingTask?.attempts ?: 0,
                        lastError = null,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    executor.executeFastPath(triage)
                    analysisTaskDao?.updateStatus(
                        messageId = messageId,
                        state = STATE_COMPLETED,
                        attempts = existingTask?.attempts ?: 0,
                        lastError = null,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    return@launch
                }

                if (triage.isGroupChat && groupDebounceMillis > 0L) {
                    delay(groupDebounceMillis)
                    val pendingForConv = analysisTaskDao?.getPendingForConversation(triage.conversationId).orEmpty()
                    val newerExists = pendingForConv.any {
                        it.messageId != messageId &&
                            it.createdAtMillis >= (existingTask?.createdAtMillis ?: 0L)
                    }
                    if (newerExists) {
                        analysisTaskDao?.updateStatus(
                            messageId = messageId,
                            state = STATE_SKIPPED,
                            attempts = existingTask?.attempts ?: 0,
                            lastError = "同群短时聚合已由新消息合并",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        return@launch
                    }
                }

                val convMutex = conversationMutexes.computeIfAbsent(triage.conversationId) { Mutex() }
                convMutex.withLock {
                    aiSemaphore.withPermit {
                        markedRunning = true
                        _queueState.update {
                            it.copy(
                                pendingCount = (it.pendingCount - 1).coerceAtLeast(0),
                                runningCount = it.runningCount + 1
                            )
                        }
                        val latestTask = analysisTaskDao?.getByMessageId(messageId)
                        if (latestTask != null && latestTask.state in TERMINAL_STATES) {
                            return@withPermit
                        }
                        analysisTaskDao?.updateStatus(
                            messageId = messageId,
                            state = STATE_RUNNING,
                            attempts = latestTask?.attempts ?: 0,
                            lastError = null,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        // Re-triage inside conversation lock so state/events reflect prior messages in same chat
                        val freshTriage = executor.triageMessage(messageId) ?: triage
                        executor.executeAiAnalysis(freshTriage)
                        analysisTaskDao?.updateStatus(
                            messageId = messageId,
                            state = STATE_COMPLETED,
                            attempts = latestTask?.attempts ?: 0,
                            lastError = null,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    }
                }
                if (conversationMutexes.size > 64 && !convMutex.isLocked) {
                    conversationMutexes.remove(triage.conversationId, convMutex)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val safeError = error.javaClass.simpleName
                val currentAttempts = (analysisTaskDao?.getByMessageId(messageId)?.attempts ?: 0) + 1
                val terminalFail = currentAttempts >= MAX_ATTEMPTS
                analysisTaskDao?.updateStatus(
                    messageId = messageId,
                    state = if (terminalFail) STATE_FAILED else STATE_PENDING,
                    attempts = currentAttempts,
                    lastError = safeError,
                    updatedAtMillis = System.currentTimeMillis()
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
                            startAtMillis = System.currentTimeMillis(),
                            endAtMillis = System.currentTimeMillis(),
                            cause = "消息分析任务失败已达上限 ($safeError)",
                            severity = "MEDIUM"
                        )
                    )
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
            }
        }
    }

    suspend fun recoverPendingTasks(nowMillis: Long = System.currentTimeMillis()) {
        val dao = analysisTaskDao ?: return
        val tasks = dao.getRecoverableTasks(maxQueueCapacity)
        if (tasks.isEmpty()) return
        val activeSession = restSessionDao?.getActiveSession()

        for (task in tasks) {
            val expiredByAge = nowMillis - task.createdAtMillis > TASK_MAX_AGE_MILLIS
            val sessionEnded = activeSession == null || (task.sessionId != null && task.sessionId != activeSession.id)
            when {
                expiredByAge || sessionEnded -> {
                    dao.updateStatus(
                        messageId = task.messageId,
                        state = STATE_EXPIRED,
                        attempts = task.attempts,
                        lastError = if (sessionEnded) "会话已结束，不补发分析" else "任务超龄已过期",
                        updatedAtMillis = nowMillis
                    )
                }
                task.attempts >= MAX_ATTEMPTS -> {
                    dao.updateStatus(
                        messageId = task.messageId,
                        state = STATE_FAILED,
                        attempts = task.attempts,
                        lastError = task.lastError ?: "超过最大重试次数",
                        updatedAtMillis = nowMillis
                    )
                }
                else -> {
                    dao.updateStatus(
                        messageId = task.messageId,
                        state = STATE_PENDING,
                        attempts = task.attempts,
                        lastError = task.lastError,
                        updatedAtMillis = nowMillis
                    )
                    enqueue(task.messageId)
                }
            }
        }
    }

    companion object {
        private const val TAG = "AnalysisDispatcher"
        private const val MAX_ATTEMPTS = 3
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
