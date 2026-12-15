package com.letmesleep.app.data.analysis

import com.letmesleep.app.domain.policy.PolicyStrategy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
}
