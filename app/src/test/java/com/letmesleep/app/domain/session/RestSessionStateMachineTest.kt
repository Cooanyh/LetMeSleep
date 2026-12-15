package com.letmesleep.app.domain.session

import com.letmesleep.app.domain.policy.RestMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestSessionStateMachineTest {
    private val sm = RestSessionStateMachine()

    @Test
    fun `rejects starting second session when one is active`() {
        val outcome = sm.evaluateStart(
            currentActiveState = SessionState.ACTIVE,
            request = SessionStartRequest(
                mode = RestMode.NAP,
                requestedGuardMode = GuardMode.SHADOW,
                canStartRealGuard = false,
                plannedEndAtMillis = null,
                maxSafetyCapMillis = 1000L
            )
        )
        assertTrue(outcome is SessionStartOutcome.Rejected)
    }

    @Test
    fun `rejects real guard when capabilities are not ready`() {
        val outcome = sm.evaluateStart(
            currentActiveState = null,
            request = SessionStartRequest(
                mode = RestMode.NIGHT,
                requestedGuardMode = GuardMode.REAL,
                canStartRealGuard = false,
                plannedEndAtMillis = 5000L,
                maxSafetyCapMillis = 10000L
            )
        )
        assertTrue(outcome is SessionStartOutcome.Rejected)
    }

    @Test
    fun `allows shadow session when capabilities are not ready`() {
        val outcome = sm.evaluateStart(
            currentActiveState = null,
            request = SessionStartRequest(
                mode = RestMode.NAP,
                requestedGuardMode = GuardMode.SHADOW,
                canStartRealGuard = false,
                plannedEndAtMillis = 5000L,
                maxSafetyCapMillis = 10000L
            )
        )
        assertTrue(outcome is SessionStartOutcome.Ready)
    }

    @Test
    fun `validates legal and illegal state transitions`() {
        assertTrue(sm.validateTransition(SessionState.IDLE, SessionState.STARTING))
        assertTrue(sm.validateTransition(SessionState.ACTIVE, SessionState.DEGRADED))
        assertFalse(sm.validateTransition(SessionState.IDLE, SessionState.COMPLETED))
    }
}
