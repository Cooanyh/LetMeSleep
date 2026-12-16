package com.letmesleep.app.data.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmRingingQueueTest {

    private fun req(planId: String, rev: Int = 1, nonce: String = planId): RingingRequest = RingingRequest(
        token = AlarmRingingService.buildToken(planId, rev, isTest = false, repeatCount = 0, triggerNonce = nonce),
        notificationId = 2002,
        planId = planId,
        planType = "EVENT_WAKE",
        title = "Title-$planId",
        reason = "Reason-$planId",
        latestSafeMillis = 900_000L,
        repeatCount = 0,
        isTest = false,
        revision = rev
    )

    @Test
    fun `overlapping trigger keeps earlier alarm active and queues later one FIFO`() {
        val queue = AlarmRingingQueue()
        val first = req("p1")
        val second = req("p2")

        val o1 = queue.enqueueOrActivate(first)
        assertTrue(o1 is EnqueueRingingOutcome.StartNow)
        assertEquals("p1", queue.active?.planId)

        val o2 = queue.enqueueOrActivate(second)
        assertTrue(o2 is EnqueueRingingOutcome.QueuedBehindActive)
        val queuedOutcome = o2 as EnqueueRingingOutcome.QueuedBehindActive
        assertEquals("p1", queuedOutcome.active.planId)
        assertEquals("p2", queuedOutcome.queued.planId)
        assertEquals(1, queuedOutcome.pendingCount)

        val c1 = queue.completeAndAdvance(expectedPlanId = "p1", expectedToken = first.token)
        assertTrue(c1 is CompleteRingingOutcome.AdvanceToNext)
        assertEquals("p2", (c1 as CompleteRingingOutcome.AdvanceToNext).next.planId)
        assertEquals("p2", queue.active?.planId)

        val c2 = queue.completeAndAdvance(expectedPlanId = "p2", expectedToken = second.token)
        assertTrue(c2 is CompleteRingingOutcome.AllStopped)
        assertNull(queue.active)
    }

    @Test
    fun `cancelling queued plan removes it without interrupting active alarm`() {
        val queue = AlarmRingingQueue()
        val first = req("p1")
        val second = req("p2")

        queue.enqueueOrActivate(first)
        queue.enqueueOrActivate(second)

        val outcome = queue.completeAndAdvance(expectedPlanId = "p2")
        assertTrue(outcome is CompleteRingingOutcome.RemovedPending)
        assertEquals("p1", (outcome as CompleteRingingOutcome.RemovedPending).active.planId)
        assertEquals(0, outcome.pendingCount)
        assertEquals("p1", queue.active?.planId)
    }

    @Test
    fun `stopAll clears active and pending and records lastStoppedToken`() {
        val queue = AlarmRingingQueue()
        val first = req("p1")
        val second = req("p2")
        queue.enqueueOrActivate(first)
        queue.enqueueOrActivate(second)

        val stopped = queue.stopAll()
        assertEquals(listOf("p1", "p2"), stopped.map { it.planId })
        assertNull(queue.active)
        assertEquals(0, queue.pendingCount())
        assertEquals(first.token, queue.lastStoppedToken)
    }
}
