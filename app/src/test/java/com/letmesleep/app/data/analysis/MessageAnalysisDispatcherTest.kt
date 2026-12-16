package com.letmesleep.app.data.analysis

import com.letmesleep.app.data.db.AnalysisTaskDao
import com.letmesleep.app.data.db.AnalysisTaskEntity
import com.letmesleep.app.data.db.CoverageGapDao
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.domain.policy.PolicyStrategy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

class MessageAnalysisDispatcherTest {

    @Test
    fun `fast ALWAYS_WAKE path is not blocked by slow AI queue`(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val slowAiStarted = CompletableDeferred<Unit>()
            val releaseSlowAi = CompletableDeferred<Unit>()
            val fastExecuted = CompletableDeferred<Unit>()

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String): AnalysisTriage {
                    return if (messageId.startsWith("fast")) {
                        AnalysisTriage(messageId, "conv-family", PolicyStrategy.ALWAYS_WAKE)
                    } else {
                        AnalysisTriage(messageId, "conv-chat-$messageId", PolicyStrategy.SMART)
                    }
                }

                override suspend fun executeFastPath(triage: AnalysisTriage) {
                    fastExecuted.complete(Unit)
                }

                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    slowAiStarted.complete(Unit)
                    releaseSlowAi.await()
                }
            }

            val dispatcher = MessageAnalysisDispatcher(executor, maxConcurrentAiCalls = 1, scope = scope)
            dispatcher.enqueue("slow-1")
            slowAiStarted.await()

            dispatcher.enqueue("fast-1")
            // Fast path must complete while slow AI call is still blocked
            fastExecuted.await()
            assertTrue(fastExecuted.isCompleted)

            releaseSlowAi.complete(Unit)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `same conversation serializes while different conversations run concurrently up to limit`(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val sameConvOrder = Collections.synchronizedList(mutableListOf<String>())
            val currentConcurrent = AtomicInteger(0)
            val maxObservedConcurrent = AtomicInteger(0)
            val allDone = CompletableDeferred<Unit>()
            val completedCount = AtomicInteger(0)

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String): AnalysisTriage {
                    val convId = if (messageId.startsWith("c1-")) "conv-1" else "conv-$messageId"
                    return AnalysisTriage(messageId, convId, PolicyStrategy.SMART)
                }

                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit

                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    val active = currentConcurrent.incrementAndGet()
                    maxObservedConcurrent.updateAndGet { prev -> maxOf(prev, active) }
                    if (triage.conversationId == "conv-1") {
                        sameConvOrder.add("start:${triage.messageId}")
                        delay(40)
                        sameConvOrder.add("end:${triage.messageId}")
                    } else {
                        delay(50)
                    }
                    currentConcurrent.decrementAndGet()
                    if (completedCount.incrementAndGet() == 4) {
                        allDone.complete(Unit)
                    }
                }
            }

            val dispatcher = MessageAnalysisDispatcher(executor, maxConcurrentAiCalls = 2, scope = scope)
            dispatcher.enqueue("c1-a")
            dispatcher.enqueue("c1-b")
            dispatcher.enqueue("c2")
            dispatcher.enqueue("c3")

            allDone.await()
            assertTrue("Expected bounded concurrency <= 2, got ${maxObservedConcurrent.get()}", maxObservedConcurrent.get() <= 2)
            assertEquals(4, sameConvOrder.size)
            assertTrue(sameConvOrder[1].startsWith("end:"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `recoverPendingTasks restores active session tasks and expires ended session tasks`(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val tasks = linkedMapOf(
                "m-active" to AnalysisTaskEntity("m-active", "s-active", "c1", "PENDING", 0, 0, null, 9_000L, 9_000L),
                "m-ended" to AnalysisTaskEntity("m-ended", "s-old", "c1", "PENDING", 0, 0, null, 9_000L, 9_000L)
            )
            val taskDao = object : AnalysisTaskDao {
                override suspend fun insertIfAbsent(task: AnalysisTaskEntity): Long = 1L
                override suspend fun getByMessageId(messageId: String) = tasks[messageId]
                override suspend fun getRecoverableTasks(limit: Int) = tasks.values.filter { it.state in setOf("PENDING", "RUNNING") }
                override suspend fun getDuePendingTasks(nowMillis: Long, limit: Int) =
                    tasks.values.filter { it.state == "PENDING" && (it.nextRetryAtMillis == null || it.nextRetryAtMillis!! <= nowMillis) }
                        .sortedWith(compareByDescending<AnalysisTaskEntity> { it.priority }.thenBy { it.createdAtMillis }.thenBy { it.messageId })
                        .take(limit)
                override suspend fun getNextRetryTimeMillis() =
                    tasks.values.filter { it.state == "PENDING" && it.nextRetryAtMillis != null }.minOfOrNull { it.nextRetryAtMillis!! }
                override suspend fun countPendingTasks() = tasks.values.count { it.state == "PENDING" }
                override suspend fun claimPendingTask(messageId: String, nowMillis: Long): Int {
                    val t = tasks[messageId] ?: return 0
                    if (t.state == "PENDING" && (t.nextRetryAtMillis == null || t.nextRetryAtMillis!! <= nowMillis)) {
                        tasks[messageId] = t.copy(state = "RUNNING", updatedAtMillis = nowMillis)
                        return 1
                    }
                    return 0
                }
                override suspend fun getPendingForConversation(conversationId: String) = emptyList<AnalysisTaskEntity>()
                override suspend fun getPendingForSessionConversation(sessionId: String?, conversationId: String) = emptyList<AnalysisTaskEntity>()
                override suspend fun updateStatus(messageId: String, state: String, attempts: Int, lastError: String?, updatedAtMillis: Long) {
                    tasks[messageId]?.let { tasks[messageId] = it.copy(state = state, attempts = attempts, lastError = lastError, updatedAtMillis = updatedAtMillis) }
                }
                override suspend fun updateTaskState(messageId: String, state: String, attempts: Int, lastError: String?, nextRetryAtMillis: Long?, mergedIntoMessageId: String?, updatedAtMillis: Long) {
                    tasks[messageId]?.let { tasks[messageId] = it.copy(state = state, attempts = attempts, lastError = lastError, nextRetryAtMillis = nextRetryAtMillis, mergedIntoMessageId = mergedIntoMessageId, updatedAtMillis = updatedAtMillis) }
                }
                override suspend fun expireTasksForSession(sessionId: String, reason: String, updatedAtMillis: Long) = Unit
                override fun observePendingCountForSession(sessionId: String): Flow<Int> = flowOf(0)
                override fun observeFailedCountForSession(sessionId: String): Flow<Int> = flowOf(0)
                override suspend fun countIncompleteTasksForSession(sessionId: String): Int = 0
                override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
                override suspend fun deleteAll() = Unit
            }
            val sessionDao = object : RestSessionDao {
                val active = RestSessionEntity("s-active", "NIGHT", "REAL", 1_000L, 100_000L, null, "ACTIVE", "{}", "HEALTHY")
                override suspend fun upsert(session: RestSessionEntity) = Unit
                override fun observeActiveSession(): Flow<RestSessionEntity?> = flowOf(active)
                override suspend fun getActiveSession(): RestSessionEntity? = active
                override suspend fun getNonTerminalSession(): RestSessionEntity? = active
                override suspend fun updatePlannedEndIfActive(sessionId: String, newEndMillis: Long): Int = 0
                override fun observeLatestSession(): Flow<RestSessionEntity?> = flowOf(active)
                override fun observeRecentSessions(limit: Int): Flow<List<RestSessionEntity>> = flowOf(listOf(active))
                override suspend fun getById(id: String) = if (id == "s-active") active else null
                override suspend fun getSessionsSince(sinceMillis: Long) = listOf(active)
                override suspend fun getLastEndedSession(): RestSessionEntity? = null
                override suspend fun getRecentEndedSessions(limit: Int): List<RestSessionEntity> = emptyList()
                override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
                override suspend fun deleteAll() = Unit
                override suspend fun tryReserveAiCallBudget(sessionId: String, maxCalls: Int): Int = 1
                override suspend fun recordAiCallOutcome(sessionId: String, requests: Int, successes: Int, failures: Int, timeouts: Int, retries: Int, fallbacks: Int, promptTokens: Int?, completionTokens: Int?, totalTokens: Int?) = Unit
            }
            val activeRan = CompletableDeferred<Unit>()
            val executed = Collections.synchronizedList(mutableListOf<String>())
            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String) = AnalysisTriage(messageId, "c1", PolicyStrategy.SMART)
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    executed.add(triage.messageId)
                    if (triage.messageId == "m-active") activeRan.complete(Unit)
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 1,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao
            )
            dispatcher.recoverPendingTasks(nowMillis = 10_000L)
            activeRan.await()
            delay(50)

            assertEquals(listOf("m-active"), executed)
            assertEquals(MessageAnalysisDispatcher.STATE_COMPLETED, tasks["m-active"]?.state)
            assertEquals(MessageAnalysisDispatcher.STATE_EXPIRED, tasks["m-ended"]?.state)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `repeated failures mark task FAILED and record coverage gap instead of swallowing`(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val tasks = linkedMapOf(
                "m-fail" to AnalysisTaskEntity("m-fail", "s1", "c1", "PENDING", 0, 2, null, 1_000L, 1_000L)
            )
            val taskDao = object : AnalysisTaskDao {
                override suspend fun insertIfAbsent(task: AnalysisTaskEntity): Long = 1L
                override suspend fun getByMessageId(messageId: String) = tasks[messageId]
                override suspend fun getRecoverableTasks(limit: Int) = emptyList<AnalysisTaskEntity>()
                override suspend fun getDuePendingTasks(nowMillis: Long, limit: Int) = emptyList<AnalysisTaskEntity>()
                override suspend fun getNextRetryTimeMillis(): Long? = null
                override suspend fun countPendingTasks(): Int = 0
                override suspend fun claimPendingTask(messageId: String, nowMillis: Long): Int {
                    val t = tasks[messageId] ?: return 0
                    if (t.state == "PENDING") {
                        tasks[messageId] = t.copy(state = "RUNNING", updatedAtMillis = nowMillis)
                        return 1
                    }
                    return 0
                }
                override suspend fun getPendingForConversation(conversationId: String) = emptyList<AnalysisTaskEntity>()
                override suspend fun getPendingForSessionConversation(sessionId: String?, conversationId: String) = emptyList<AnalysisTaskEntity>()
                override suspend fun updateStatus(messageId: String, state: String, attempts: Int, lastError: String?, updatedAtMillis: Long) {
                    tasks[messageId]?.let { tasks[messageId] = it.copy(state = state, attempts = attempts, lastError = lastError, updatedAtMillis = updatedAtMillis) }
                }
                override suspend fun updateTaskState(messageId: String, state: String, attempts: Int, lastError: String?, nextRetryAtMillis: Long?, mergedIntoMessageId: String?, updatedAtMillis: Long) {
                    tasks[messageId]?.let { tasks[messageId] = it.copy(state = state, attempts = attempts, lastError = lastError, nextRetryAtMillis = nextRetryAtMillis, mergedIntoMessageId = mergedIntoMessageId, updatedAtMillis = updatedAtMillis) }
                }
                override suspend fun expireTasksForSession(sessionId: String, reason: String, updatedAtMillis: Long) = Unit
                override fun observePendingCountForSession(sessionId: String): Flow<Int> = flowOf(0)
                override fun observeFailedCountForSession(sessionId: String): Flow<Int> = flowOf(0)
                override suspend fun countIncompleteTasksForSession(sessionId: String): Int = 0
                override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
                override suspend fun deleteAll() = Unit
            }
            val gaps = Collections.synchronizedList(mutableListOf<CoverageGapEntity>())
            val gapDao = object : CoverageGapDao {
                override suspend fun insert(gap: CoverageGapEntity) { gaps.add(gap) }
                override fun observeRecent(): Flow<List<CoverageGapEntity>> = flowOf(gaps)
                override fun observeUnresolved(): Flow<List<CoverageGapEntity>> =
                    flowOf(gaps.filter { it.endAtMillis == null })
                override fun observeForSession(sessionId: String): Flow<List<CoverageGapEntity>> = flowOf(gaps)
                override suspend fun getForSessionSync(sessionId: String): List<CoverageGapEntity> = gaps.toList()
                override suspend fun countGapsSince(sinceMillis: Long) = gaps.size
                override suspend fun closeOpenGaps(endAtMillis: Long) = Unit
                override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
                override suspend fun deleteAll() = Unit
            }
            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String) = AnalysisTriage(messageId, "c1", PolicyStrategy.SMART)
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage): Unit = error("boom")
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 1,
                scope = scope,
                analysisTaskDao = taskDao,
                coverageGapDao = gapDao
            )
            dispatcher.enqueue("m-fail")
            delay(100)

            assertEquals(MessageAnalysisDispatcher.STATE_FAILED, tasks["m-fail"]?.state)
            assertEquals(3, tasks["m-fail"]?.attempts)
            assertEquals(1, gaps.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `recoverPendingTasks expires legacy null-sessionId tasks when session is missing or mismatch`(): Unit = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val tasks = Collections.synchronizedMap(linkedMapOf<String, AnalysisTaskEntity>())
            tasks["m-null-session"] = AnalysisTaskEntity(
                messageId = "m-null-session",
                sessionId = null,
                conversationId = "c1",
                state = MessageAnalysisDispatcher.STATE_PENDING,
                attempts = 0,
                priority = 2,
                lastError = null,
                createdAtMillis = 10_000L,
                updatedAtMillis = 10_000L
            )
            val taskDao = object : AnalysisTaskDao {
                override suspend fun insertIfAbsent(task: AnalysisTaskEntity): Long = 1L
                override suspend fun getByMessageId(messageId: String) = tasks[messageId]
                override suspend fun getRecoverableTasks(limit: Int) = tasks.values.filter { it.state == MessageAnalysisDispatcher.STATE_PENDING }
                override suspend fun getDuePendingTasks(nowMillis: Long, limit: Int) = emptyList<AnalysisTaskEntity>()
                override suspend fun getNextRetryTimeMillis(): Long? = null
                override suspend fun countPendingTasks(): Int = tasks.values.count { it.state == MessageAnalysisDispatcher.STATE_PENDING }
                override suspend fun claimPendingTask(messageId: String, nowMillis: Long): Int = 0
                override suspend fun getPendingForConversation(conversationId: String) = emptyList<AnalysisTaskEntity>()
                override suspend fun getPendingForSessionConversation(sessionId: String?, conversationId: String) = emptyList<AnalysisTaskEntity>()
                override suspend fun updateStatus(messageId: String, state: String, attempts: Int, lastError: String?, updatedAtMillis: Long) {
                    tasks[messageId]?.let { tasks[messageId] = it.copy(state = state, attempts = attempts, lastError = lastError, updatedAtMillis = updatedAtMillis) }
                }
                override suspend fun updateTaskState(messageId: String, state: String, attempts: Int, lastError: String?, nextRetryAtMillis: Long?, mergedIntoMessageId: String?, updatedAtMillis: Long) {
                    tasks[messageId]?.let { tasks[messageId] = it.copy(state = state, attempts = attempts, lastError = lastError, nextRetryAtMillis = nextRetryAtMillis, mergedIntoMessageId = mergedIntoMessageId, updatedAtMillis = updatedAtMillis) }
                }
                override suspend fun expireTasksForSession(sessionId: String, reason: String, updatedAtMillis: Long) = Unit
                override fun observePendingCountForSession(sessionId: String): Flow<Int> = flowOf(0)
                override fun observeFailedCountForSession(sessionId: String): Flow<Int> = flowOf(0)
                override suspend fun countIncompleteTasksForSession(sessionId: String): Int = 0
                override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
                override suspend fun deleteAll() = Unit
            }
            val sessionDao = object : RestSessionDao {
                override suspend fun upsert(session: RestSessionEntity) = Unit
                override fun observeActiveSession(): Flow<RestSessionEntity?> = flowOf(null)
                override suspend fun getActiveSession(): RestSessionEntity? =
                    RestSessionEntity("s-active", "NIGHT", "SHADOW", 1_000L, 90_000L, null, "ACTIVE", "{}", "HEALTHY")
                override suspend fun getNonTerminalSession(): RestSessionEntity? = getActiveSession()
                override suspend fun updatePlannedEndIfActive(sessionId: String, newEndMillis: Long) = 0
                override fun observeLatestSession(): Flow<RestSessionEntity?> = flowOf(null)
                override fun observeRecentSessions(limit: Int): Flow<List<RestSessionEntity>> = flowOf(emptyList())
                override suspend fun getById(id: String): RestSessionEntity? = null
                override suspend fun getSessionsSince(sinceMillis: Long): List<RestSessionEntity> = emptyList()
                override suspend fun getLastEndedSession(): RestSessionEntity? = null
                override suspend fun getRecentEndedSessions(limit: Int): List<RestSessionEntity> = emptyList()
                override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
                override suspend fun deleteAll() = Unit
                override suspend fun tryReserveAiCallBudget(sessionId: String, maxCalls: Int): Int = 1
                override suspend fun recordAiCallOutcome(sessionId: String, requests: Int, successes: Int, failures: Int, timeouts: Int, retries: Int, fallbacks: Int, promptTokens: Int?, completionTokens: Int?, totalTokens: Int?) = Unit
            }
            val dispatcher = MessageAnalysisDispatcher(
                executor = object : AnalysisPipelineExecutor {
                    override suspend fun triageMessage(messageId: String) = AnalysisTriage(messageId, "c1", PolicyStrategy.SMART)
                    override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                    override suspend fun executeAiAnalysis(triage: AnalysisTriage) = Unit
                },
                maxConcurrentAiCalls = 1,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao,
                clockMillis = { 20_000L }
            )
            dispatcher.recoverPendingTasks()
            assertEquals(MessageAnalysisDispatcher.STATE_EXPIRED, tasks["m-null-session"]?.state)
        } finally {
            scope.cancel()
        }
    }
}
