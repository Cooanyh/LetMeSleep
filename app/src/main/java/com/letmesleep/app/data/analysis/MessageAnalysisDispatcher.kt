package com.letmesleep.app.data.analysis

import com.letmesleep.app.domain.policy.PolicyStrategy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

data class AnalysisTriage(
    val messageId: String,
    val conversationId: String,
    val strategy: PolicyStrategy,
    val payload: Any? = null
) {
    val isFastLocalPath: Boolean
        get() = strategy == PolicyStrategy.ALWAYS_WAKE || strategy == PolicyStrategy.NEVER_WAKE
}

interface AnalysisPipelineExecutor {
    suspend fun triageMessage(messageId: String): AnalysisTriage?
    suspend fun executeFastPath(triage: AnalysisTriage)
    suspend fun executeAiAnalysis(triage: AnalysisTriage)
}

/**
 * Decouples notification ingestion from slow AI network calls:
 * - Fast local rules (ALWAYS_WAKE / NEVER_WAKE) execute immediately without entering the AI semaphore.
 * - AI-backed rules serialize within the same conversation while allowing bounded concurrency across conversations.
 */
class MessageAnalysisDispatcher(
    private val executor: AnalysisPipelineExecutor,
    private val maxConcurrentAiCalls: Int = 3,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val aiSemaphore = Semaphore(maxConcurrentAiCalls.coerceAtLeast(1))
    private val conversationMutexes = ConcurrentHashMap<String, Mutex>()

    fun enqueue(messageId: String) {
        scope.launch {
            val triage = runCatching { executor.triageMessage(messageId) }.getOrNull() ?: return@launch
            if (triage.isFastLocalPath) {
                runCatching { executor.executeFastPath(triage) }
                return@launch
            }
            val convMutex = conversationMutexes.computeIfAbsent(triage.conversationId) { Mutex() }
            convMutex.withLock {
                aiSemaphore.withPermit {
                    runCatching { executor.executeAiAnalysis(triage) }
                }
            }
        }
    }
}
