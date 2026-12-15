package com.letmesleep.app.domain.session

import com.letmesleep.app.domain.policy.RestMode

enum class SessionState {
    IDLE,
    STARTING,
    ACTIVE,
    ENDING,
    COMPLETED,
    DEGRADED,
    FAILED,
    RECOVERING
}

enum class GuardMode {
    REAL,
    SHADOW
}

data class SessionStartRequest(
    val mode: RestMode,
    val requestedGuardMode: GuardMode,
    val canStartRealGuard: Boolean,
    val plannedEndAtMillis: Long?,
    val maxSafetyCapMillis: Long
)

sealed interface SessionStartOutcome {
    data class Ready(
        val effectiveGuardMode: GuardMode,
        val forcedShadowReason: String?
    ) : SessionStartOutcome

    data class Rejected(val reason: String) : SessionStartOutcome
}

class RestSessionStateMachine {

    fun validateTransition(from: SessionState, to: SessionState): Boolean {
        return when (from) {
            SessionState.IDLE -> to == SessionState.STARTING
            SessionState.STARTING -> to in setOf(SessionState.ACTIVE, SessionState.FAILED, SessionState.DEGRADED)
            SessionState.ACTIVE -> to in setOf(SessionState.ENDING, SessionState.DEGRADED, SessionState.FAILED)
            SessionState.DEGRADED -> to in setOf(SessionState.RECOVERING, SessionState.ENDING, SessionState.FAILED)
            SessionState.RECOVERING -> to in setOf(SessionState.ACTIVE, SessionState.DEGRADED, SessionState.ENDING, SessionState.FAILED)
            SessionState.ENDING -> to in setOf(SessionState.COMPLETED, SessionState.FAILED)
            SessionState.COMPLETED, SessionState.FAILED -> to == SessionState.STARTING || to == SessionState.IDLE
        }
    }

    fun evaluateStart(
        currentActiveState: SessionState?,
        request: SessionStartRequest
    ): SessionStartOutcome {
        if (currentActiveState != null &&
            currentActiveState in setOf(SessionState.STARTING, SessionState.ACTIVE, SessionState.DEGRADED, SessionState.RECOVERING)
        ) {
            return SessionStartOutcome.Rejected("已有进行中的休息会话（状态=$currentActiveState），请先结束当前会话。")
        }

        return if (request.requestedGuardMode == GuardMode.REAL && !request.canStartRealGuard) {
            SessionStartOutcome.Rejected("系统权限或响铃链路未完全就绪，禁止开启真实值守；请使用影子模式（Shadow Mode）。")
        } else {
            SessionStartOutcome.Ready(
                effectiveGuardMode = request.requestedGuardMode,
                forcedShadowReason = null
            )
        }
    }
}
