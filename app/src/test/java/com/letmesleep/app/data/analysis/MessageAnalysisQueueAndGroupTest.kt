package com.letmesleep.app.data.analysis

import com.letmesleep.app.data.db.AnalysisTaskDao
import com.letmesleep.app.data.db.AnalysisTaskEntity
import com.letmesleep.app.data.db.CoverageGapDao
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.RestSessionDao
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.ContextWindowBuilder
import com.letmesleep.app.domain.policy.PolicyStrategy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MessageAnalysisQueueAndGroupTest {

    private class InMemoryAnalysisTaskDao : AnalysisTaskDao {
        val tasks = ConcurrentHashMap<String, AnalysisTaskEntity>()

        override suspend fun insertIfAbsent(task: AnalysisTaskEntity): Long {
            val prev = tasks.putIfAbsent(task.messageId, task)
            return if (prev == null) 1L else -1L
        }

        override suspend fun getByMessageId(messageId: String): AnalysisTaskEntity? = tasks[messageId]

        override suspend fun getRecoverableTasks(limit: Int): List<AnalysisTaskEntity> =
            tasks.values.filter { it.state in setOf("PENDING", "RUNNING") }
                .sortedWith(compareByDescending<AnalysisTaskEntity> { it.priority }.thenBy { it.createdAtMillis }.thenBy { it.messageId })
                .take(limit)

        override suspend fun getDuePendingTasks(nowMillis: Long, limit: Int): List<AnalysisTaskEntity> =
            tasks.values.filter { it.state == "PENDING" && (it.nextRetryAtMillis == null || it.nextRetryAtMillis!! <= nowMillis) }
                .sortedWith(compareByDescending<AnalysisTaskEntity> { it.priority }.thenBy { it.createdAtMillis }.thenBy { it.messageId })
                .take(limit)

        override suspend fun getNextRetryTimeMillis(): Long? =
            tasks.values.filter { it.state == "PENDING" && it.nextRetryAtMillis != null }
                .minOfOrNull { it.nextRetryAtMillis!! }

        override suspend fun countPendingTasks(): Int =
            tasks.values.count { it.state == "PENDING" }

        override suspend fun claimPendingTask(messageId: String, nowMillis: Long): Int = synchronized(tasks) {
            val t = tasks[messageId] ?: return@synchronized 0
            if (t.state == "PENDING" && (t.nextRetryAtMillis == null || t.nextRetryAtMillis!! <= nowMillis)) {
                tasks[messageId] = t.copy(state = "RUNNING", updatedAtMillis = nowMillis)
                return@synchronized 1
            }
            0
        }

        override suspend fun getPendingForConversation(conversationId: String): List<AnalysisTaskEntity> =
            tasks.values.filter { it.conversationId == conversationId && it.state == "PENDING" }
                .sortedWith(compareBy<AnalysisTaskEntity> { it.createdAtMillis }.thenBy { it.messageId })

        override suspend fun getPendingForSessionConversation(sessionId: String?, conversationId: String): List<AnalysisTaskEntity> =
            tasks.values.filter { it.sessionId == sessionId && it.conversationId == conversationId && it.state == "PENDING" }
                .sortedWith(compareBy<AnalysisTaskEntity> { it.createdAtMillis }.thenBy { it.messageId })

        override suspend fun updateStatus(messageId: String, state: String, attempts: Int, lastError: String?, updatedAtMillis: Long) {
            tasks[messageId]?.let { tasks[messageId] = it.copy(state = state, attempts = attempts, lastError = lastError, updatedAtMillis = updatedAtMillis) }
        }

        override suspend fun updateTaskState(messageId: String, state: String, attempts: Int, lastError: String?, nextRetryAtMillis: Long?, mergedIntoMessageId: String?, updatedAtMillis: Long) {
            tasks[messageId]?.let {
                tasks[messageId] = it.copy(
                    state = state,
                    attempts = attempts,
                    lastError = lastError,
                    nextRetryAtMillis = nextRetryAtMillis,
                    mergedIntoMessageId = mergedIntoMessageId,
                    updatedAtMillis = updatedAtMillis
                )
            }
        }

        override suspend fun expireTasksForSession(sessionId: String, reason: String, updatedAtMillis: Long) {
            tasks.keys.toList().forEach { key ->
                tasks.computeIfPresent(key) { _, t ->
                    if (t.sessionId == sessionId && t.state in setOf("PENDING", "RUNNING")) {
                        t.copy(state = "EXPIRED", lastError = reason, nextRetryAtMillis = null, updatedAtMillis = updatedAtMillis)
                    } else t
                }
            }
        }

        override fun observePendingCountForSession(sessionId: String): Flow<Int> = flowOf(0)
        override fun observeFailedCountForSession(sessionId: String): Flow<Int> = flowOf(0)
        override suspend fun countIncompleteTasksForSession(sessionId: String): Int =
            tasks.values.count { it.sessionId == sessionId && it.state in setOf("PENDING", "RUNNING", "FAILED", "EXPIRED") }
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { tasks.clear() }
    }

    private class FakeSessionDao(var active: RestSessionEntity? = RestSessionEntity("s1", "NIGHT", "REAL", 1000L, 900_000L, null, "ACTIVE", "{}", "HEALTHY")) : RestSessionDao {
        override suspend fun upsert(session: RestSessionEntity) { active = session }
        override fun observeActiveSession(): Flow<RestSessionEntity?> = flowOf(active)
        override suspend fun getActiveSession(): RestSessionEntity? =
            active?.takeIf { it.state in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING") }
        override suspend fun getNonTerminalSession(): RestSessionEntity? =
            active?.takeIf { it.state in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING", "ENDING") }
        override suspend fun updatePlannedEndIfActive(sessionId: String, newEndMillis: Long): Int = 0
        override fun observeLatestSession(): Flow<RestSessionEntity?> = flowOf(active)
        override fun observeRecentSessions(limit: Int): Flow<List<RestSessionEntity>> = flowOf(listOfNotNull(active))
        override suspend fun getById(id: String): RestSessionEntity? = active?.takeIf { it.id == id }
        override suspend fun getSessionsSince(sinceMillis: Long): List<RestSessionEntity> = listOfNotNull(active)
        override suspend fun getLastEndedSession(): RestSessionEntity? = null
        override suspend fun getRecentEndedSessions(limit: Int): List<RestSessionEntity> = emptyList()
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { active = null }
        override suspend fun tryReserveAiCallBudget(sessionId: String, maxCalls: Int): Int =
            active?.let { if (it.id == sessionId && it.aiRequestCount < maxCalls) { active = it.copy(aiRequestCount = it.aiRequestCount + 1); 1 } else 0 } ?: 0
        override suspend fun recordAiCallOutcome(sessionId: String, requests: Int, successes: Int, failures: Int, timeouts: Int, retries: Int, fallbacks: Int, promptTokens: Int?, completionTokens: Int?, totalTokens: Int?) = Unit
    }

    private class FakeGapDao : CoverageGapDao {
        val gaps = Collections.synchronizedList(mutableListOf<CoverageGapEntity>())
        override suspend fun insert(gap: CoverageGapEntity) { gaps.add(gap) }
        override fun observeRecent(): Flow<List<CoverageGapEntity>> = flowOf(gaps)
        override fun observeUnresolved(): Flow<List<CoverageGapEntity>> =
            flowOf(gaps.filter { it.endAtMillis == null })
        override fun observeForSession(sessionId: String): Flow<List<CoverageGapEntity>> = flowOf(gaps)
        override suspend fun getForSessionSync(sessionId: String): List<CoverageGapEntity> = gaps.toList()
        override suspend fun countGapsSince(sinceMillis: Long): Int = gaps.size
        override suspend fun closeOpenGaps(endAtMillis: Long) = Unit
        override suspend fun deleteOlderThan(cutoffMillis: Long) = Unit
        override suspend fun deleteAll() { gaps.clear() }
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, condition: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            delay(15)
        }
        throw AssertionError("Condition timed out after ${timeoutMs}ms")
    }

    @Test
    fun `129 messages across bounded capacity drain completely without restart`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val gapDao = FakeGapDao()
            val executed = Collections.synchronizedSet(mutableSetOf<String>())
            val now = AtomicLong(10_000L)

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String) =
                    AnalysisTriage(messageId, "conv-${messageId.hashCode() % 10}", PolicyStrategy.SMART, sessionId = "s1")
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    delay(2)
                    executed.add(triage.messageId)
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 4,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao,
                coverageGapDao = gapDao,
                maxQueueCapacity = 32,
                clockMillis = { now.get() }
            )

            for (i in 1..129) {
                val id = "m-$i"
                taskDao.insertIfAbsent(AnalysisTaskEntity(id, "s1", "conv-${i % 10}", "PENDING", 0, 0, null, 10_000L + i, 10_000L + i))
                dispatcher.enqueue(id)
            }

            waitUntil { taskDao.tasks.values.all { it.state == "COMPLETED" } }
            assertEquals(129, executed.size)
            assertTrue("Backlog saturation gap should be recorded", gapDao.gaps.isNotEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `500 messages across many and single conversations all reach terminal state`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val executedCount = AtomicInteger(0)
            val now = AtomicLong(10_000L)

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String): AnalysisTriage {
                    val idx = messageId.removePrefix("m-").toInt()
                    val conv = if (idx <= 250) "conv-single" else "conv-${idx % 40}"
                    return AnalysisTriage(messageId, conv, PolicyStrategy.SMART, sessionId = "s1")
                }
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    executedCount.incrementAndGet()
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 6,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao,
                maxQueueCapacity = 64,
                clockMillis = { now.get() }
            )

            for (i in 1..500) {
                val id = "m-$i"
                val conv = if (i <= 250) "conv-single" else "conv-${i % 40}"
                taskDao.insertIfAbsent(AnalysisTaskEntity(id, "s1", conv, "PENDING", 0, 0, null, 10_000L + i, 10_000L + i))
                dispatcher.enqueue(id)
            }

            waitUntil(8_000L) { taskDao.tasks.values.all { it.state == "COMPLETED" } }
            assertEquals(500, executedCount.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `AI unavailable retries with bounded backoff and eventually marks FAILED without infinite loop`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val gapDao = FakeGapDao()
            val attempts = AtomicInteger(0)

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String) =
                    AnalysisTriage(messageId, "c1", PolicyStrategy.SMART, sessionId = "s1")
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    attempts.incrementAndGet()
                    throw IllegalStateException("AI_UNAVAILABLE")
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 1,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao,
                coverageGapDao = gapDao,
                retryDelaysMillis = listOf(20L, 20L, 20L)
            )

            taskDao.insertIfAbsent(AnalysisTaskEntity("m-retry", "s1", "c1", "PENDING", 0, 0, null, System.currentTimeMillis(), System.currentTimeMillis()))
            dispatcher.enqueue("m-retry")

            waitUntil { taskDao.tasks["m-retry"]?.state == "FAILED" }
            delay(80)
            assertEquals(3, attempts.get())
            assertEquals(3, taskDao.tasks["m-retry"]?.attempts)
            assertEquals(1, gapDao.gaps.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `process death resets orphaned RUNNING task while recovery does not disrupt actively running task`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val now = System.currentTimeMillis()
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-orphan", "s1", "c-orphan", "RUNNING", 0, 0, null, now, now))
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-live", "s1", "c-live", "PENDING", 0, 0, null, now, now))

            val liveEntered = CompletableDeferred<Unit>()
            val releaseLive = CompletableDeferred<Unit>()
            val orphanCount = AtomicInteger(0)

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String) =
                    AnalysisTriage(messageId, "c-$messageId", PolicyStrategy.SMART, sessionId = "s1")
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    if (triage.messageId == "m-live") {
                        liveEntered.complete(Unit)
                        releaseLive.await()
                    } else if (triage.messageId == "m-orphan") {
                        orphanCount.incrementAndGet()
                    }
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 2,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao
            )

            dispatcher.enqueue("m-live")
            liveEntered.await()

            // Concurrent recovery + new incoming message during recovery must be idempotent and leave m-live untouched
            scope.launch { dispatcher.recoverPendingTasks(now + 100L) }
            scope.launch { dispatcher.recoverPendingTasks(now + 100L) }
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-new", "s1", "c-new", "PENDING", 0, 0, null, now + 120L, now + 120L))
            dispatcher.enqueue("m-new")

            waitUntil { taskDao.tasks["m-orphan"]?.state == "COMPLETED" && taskDao.tasks["m-new"]?.state == "COMPLETED" }
            assertEquals("m-live must still be RUNNING while in flight", "RUNNING", taskDao.tasks["m-live"]?.state)
            assertEquals(1, orphanCount.get())

            releaseLive.complete(Unit)
            waitUntil { taskDao.tasks["m-live"]?.state == "COMPLETED" }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `urgent ALWAYS_WAKE message executes immediately even when AI queue is saturated`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val blockAi = CompletableDeferred<Unit>()
            val fastRan = CompletableDeferred<Unit>()
            val now = System.currentTimeMillis()

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String): AnalysisTriage {
                    val strategy = if (messageId == "m-urgent") PolicyStrategy.ALWAYS_WAKE else PolicyStrategy.SMART
                    return AnalysisTriage(messageId, "c-$messageId", strategy, sessionId = "s1")
                }
                override suspend fun executeFastPath(triage: AnalysisTriage) {
                    if (triage.messageId == "m-urgent") fastRan.complete(Unit)
                }
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    blockAi.await()
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 2,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao,
                maxQueueCapacity = 3
            )

            for (i in 1..4) {
                val id = "m-ai-$i"
                taskDao.insertIfAbsent(AnalysisTaskEntity(id, "s1", "c-$id", "PENDING", 0, 0, null, now + i, now + i))
                dispatcher.enqueue(id)
            }
            // Queue is saturated (capacity=3); urgent message arrives
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-urgent", "s1", "c-family", "PENDING", 1, 0, null, now + 10, now + 10))
            dispatcher.enqueue("m-urgent")

            fastRan.await()
            assertTrue(fastRan.isCompleted)
            assertTrue(dispatcher.queueState.value.queueSaturated)

            blockAi.complete(Unit)
            waitUntil { taskDao.tasks.values.all { it.state == "COMPLETED" } }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `ending session and clearing data expire or clear pending tasks cleanly`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val now = System.currentTimeMillis()
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-s1", "s1", "c1", "PENDING", 0, 0, null, now, now))

            val dispatcher = MessageAnalysisDispatcher(
                executor = object : AnalysisPipelineExecutor {
                    override suspend fun triageMessage(messageId: String) = AnalysisTriage(messageId, "c1", PolicyStrategy.SMART, sessionId = "s1")
                    override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                    override suspend fun executeAiAnalysis(triage: AnalysisTriage) = Unit
                },
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao
            )

            dispatcher.expireTasksForSession("s1")
            assertEquals("EXPIRED", taskDao.tasks["m-s1"]?.state)

            taskDao.insertIfAbsent(AnalysisTaskEntity("m-s2", "s1", "c1", "PENDING", 0, 0, null, now, now))
            dispatcher.cancelAndClearPending()
            assertTrue(taskDao.tasks.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `P0-3 same-millisecond group messages deterministically pick one leader and preserve all evidence IDs`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val now = System.currentTimeMillis()
            val analyzedBatches = Collections.synchronizedList(mutableListOf<List<String>>())

            taskDao.insertIfAbsent(AnalysisTaskEntity("m-a", "s1", "group-1", "PENDING", 0, 0, null, now, now))
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-b", "s1", "group-1", "PENDING", 0, 0, null, now, now))

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String) =
                    AnalysisTriage(messageId, "group-1", PolicyStrategy.SMART, isGroupChat = true, sessionId = "s1")
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    analyzedBatches.add(triage.mergedMessageIds)
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 2,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao,
                groupDebounceMillis = 40L,
                maxGroupWaitMillis = 500L
            )

            dispatcher.enqueue("m-a")
            dispatcher.enqueue("m-b")

            waitUntil { taskDao.tasks.values.all { it.state in setOf("COMPLETED", "SKIPPED") } }
            assertEquals(1, analyzedBatches.size)
            assertEquals(setOf("m-a", "m-b"), analyzedBatches.first().toSet())
            assertEquals("COMPLETED", taskDao.tasks["m-b"]?.state)
            assertEquals("SKIPPED", taskDao.tasks["m-a"]?.state)
            assertEquals("m-b", taskDao.tasks["m-a"]?.mergedIntoMessageId)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `P0-3 cross-session messages never merge together and continuous spam flushes at maxGroupWaitMillis`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val now = AtomicLong(10_000L)
            val analyzedLeaders = Collections.synchronizedList(mutableListOf<String>())

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String): AnalysisTriage {
                    val sId = taskDao.tasks[messageId]?.sessionId ?: "s1"
                    return AnalysisTriage(messageId, "group-1", PolicyStrategy.SMART, isGroupChat = true, sessionId = sId)
                }
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    analyzedLeaders.add(triage.messageId)
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 2,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao,
                groupDebounceMillis = 40L,
                maxGroupWaitMillis = 100L,
                clockMillis = { now.get() }
            )

            // Old message in s-old vs new message in s1
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-old-session", "s-old", "group-1", "PENDING", 0, 0, null, 10_000L, 10_000L))
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-s1-1", "s1", "group-1", "PENDING", 0, 0, null, 10_000L, 10_000L))
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-s1-2", "s1", "group-1", "PENDING", 0, 0, null, 10_020L, 10_020L))

            dispatcher.enqueue("m-old-session")
            dispatcher.enqueue("m-s1-1")
            dispatcher.enqueue("m-s1-2")

            // Advance virtual clock beyond maxGroupWaitMillis while spam arrives
            delay(25)
            now.set(10_200L)

            waitUntil { taskDao.tasks["m-s1-1"]?.state in setOf("COMPLETED", "SKIPPED") && taskDao.tasks["m-s1-2"]?.state in setOf("COMPLETED", "SKIPPED") }
            assertEquals("EXPIRED", taskDao.tasks["m-old-session"]?.state)
            assertFalse(analyzedLeaders.contains("m-old-session"))
            assertTrue(analyzedLeaders.isNotEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `P0-3 merge failure reverts sibling tasks to PENDING rather than leaving them permanently skipped`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val now = System.currentTimeMillis()
            val calls = AtomicInteger(0)

            taskDao.insertIfAbsent(AnalysisTaskEntity("m-1", "s1", "group-fail", "PENDING", 0, 0, null, now, now))
            taskDao.insertIfAbsent(AnalysisTaskEntity("m-2", "s1", "group-fail", "PENDING", 0, 0, null, now + 1, now + 1))

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String) =
                    AnalysisTriage(messageId, "group-fail", PolicyStrategy.SMART, isGroupChat = true, sessionId = "s1")
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    if (calls.incrementAndGet() == 1) throw RuntimeException("transient failure")
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 1,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao,
                groupDebounceMillis = 30L,
                retryDelaysMillis = listOf(30L, 30L)
            )

            dispatcher.enqueue("m-1")
            dispatcher.enqueue("m-2")

            waitUntil { taskDao.tasks.values.all { it.state in setOf("COMPLETED", "SKIPPED") } }
            assertTrue("Should retry and succeed cleanly", calls.get() >= 2)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `P0-3 urgent group message bypasses group debounce immediately`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val taskDao = InMemoryAnalysisTaskDao()
            val sessionDao = FakeSessionDao()
            val urgentRan = CompletableDeferred<Unit>()
            val now = System.currentTimeMillis()

            taskDao.insertIfAbsent(AnalysisTaskEntity("m-urgent-grp", "s1", "group-1", "PENDING", 0, 0, null, now, now))

            val executor = object : AnalysisPipelineExecutor {
                override suspend fun triageMessage(messageId: String) =
                    AnalysisTriage(messageId, "group-1", PolicyStrategy.SMART, isGroupChat = true, sessionId = "s1", bypassGroupDebounce = true)
                override suspend fun executeFastPath(triage: AnalysisTriage) = Unit
                override suspend fun executeAiAnalysis(triage: AnalysisTriage) {
                    urgentRan.complete(Unit)
                }
            }

            val dispatcher = MessageAnalysisDispatcher(
                executor = executor,
                maxConcurrentAiCalls = 1,
                scope = scope,
                analysisTaskDao = taskDao,
                restSessionDao = sessionDao,
                groupDebounceMillis = 5_000L // Long debounce must be bypassed
            )

            val t0 = System.currentTimeMillis()
            dispatcher.enqueue("m-urgent-grp")
            urgentRan.await()
            val elapsed = System.currentTimeMillis() - t0
            assertTrue("Urgent group message bypassed 5s debounce (elapsed=${elapsed}ms)", elapsed < 1_000L)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `P0-3 ContextWindowBuilder preserves early active-event evidence despite 30 spam messages`() {
        val earlyAnchor = ContextMessageSnippet("m-early", "老师", "明早七点半交实验报告", "2026-12-16T00:01:00+08:00")
        val spam = (1..30).map { idx ->
            ContextMessageSnippet("m-spam-$idx", "同学$idx", "收到收到", "2026-12-16T01:%02d:00+08:00".format(idx))
        }
        val latest = ContextMessageSnippet("m-latest", "同学31", "好的谢谢老师", "2026-12-16T02:00:00+08:00")

        val window = ContextWindowBuilder.build(
            pinnedEvidenceMessages = listOf(earlyAnchor),
            batchMessages = listOf(latest),
            recentMessages = listOf(earlyAnchor) + spam + latest,
            maxMessages = 10,
            maxTotalChars = 1500
        )

        assertTrue(window.size <= 10)
        assertTrue("Early anchor message must not be evicted by spam", window.any { it.messageId == "m-early" })
        assertEquals("m-latest", window.last().messageId)
    }
}
