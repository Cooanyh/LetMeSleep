package com.letmesleep.app.data.alarm

data class RingingRequest(
    val token: String,
    val notificationId: Int,
    val planId: String?,
    val planType: String?,
    val title: String,
    val reason: String,
    val latestSafeMillis: Long,
    val repeatCount: Int,
    val isTest: Boolean,
    val revision: Int
)

sealed interface EnqueueRingingOutcome {
    data object IgnoredStopped : EnqueueRingingOutcome
    data class StartNow(val request: RingingRequest, val pendingCount: Int) : EnqueueRingingOutcome
    data class AlreadyActive(val active: RingingRequest, val pendingCount: Int) : EnqueueRingingOutcome
    data class QueuedBehindActive(val active: RingingRequest, val queued: RingingRequest, val pendingCount: Int) : EnqueueRingingOutcome
}

sealed interface CompleteRingingOutcome {
    data object NoOp : CompleteRingingOutcome
    data class RemovedPending(val active: RingingRequest, val pendingCount: Int) : CompleteRingingOutcome
    data class AdvanceToNext(val next: RingingRequest, val pendingCount: Int) : CompleteRingingOutcome
    data object AllStopped : CompleteRingingOutcome
}

/**
 * Coordinates overlapping alarm triggers in FIFO order so an earlier FIRING plan is never
 * silently dropped or postponed when another event's alarm arrives concurrently.
 */
class AlarmRingingQueue {
    @Volatile
    var active: RingingRequest? = null
        private set

    @Volatile
    var lastStoppedToken: String? = null
        private set

    private val pending = ArrayDeque<RingingRequest>()

    @Synchronized
    fun pendingCount(): Int = pending.size

    @Synchronized
    fun enqueueOrActivate(request: RingingRequest): EnqueueRingingOutcome {
        if (AlarmRingingService.shouldIgnoreStart(request.token, lastStoppedToken, request.isTest)) {
            return EnqueueRingingOutcome.IgnoredStopped
        }
        val current = active
        if (current == null) {
            active = request
            if (lastStoppedToken == request.token) {
                lastStoppedToken = null
            }
            return EnqueueRingingOutcome.StartNow(request, pending.size)
        }
        if (isSamePlanOrToken(current, request)) {
            return EnqueueRingingOutcome.AlreadyActive(current, pending.size)
        }
        if (pending.any { isSamePlanOrToken(it, request) }) {
            return EnqueueRingingOutcome.AlreadyActive(current, pending.size)
        }
        pending.addLast(request)
        return EnqueueRingingOutcome.QueuedBehindActive(current, request, pending.size)
    }

    @Synchronized
    fun completeAndAdvance(expectedPlanId: String? = null, expectedToken: String? = null): CompleteRingingOutcome {
        val current = active ?: return CompleteRingingOutcome.NoOp
        val matchesActive = when {
            expectedToken != null -> current.token == expectedToken
            expectedPlanId != null -> current.planId == expectedPlanId
            else -> true
        }
        if (!matchesActive) {
            val removed = pending.removeAll { item ->
                (expectedToken != null && item.token == expectedToken) ||
                    (expectedPlanId != null && item.planId == expectedPlanId)
            }
            return if (removed) {
                CompleteRingingOutcome.RemovedPending(current, pending.size)
            } else {
                CompleteRingingOutcome.NoOp
            }
        }

        lastStoppedToken = current.token
        val next = pending.removeFirstOrNull()
        active = next
        return if (next != null) {
            CompleteRingingOutcome.AdvanceToNext(next, pending.size)
        } else {
            CompleteRingingOutcome.AllStopped
        }
    }

    @Synchronized
    fun stopAll(): List<RingingRequest> {
        val stopped = buildList {
            active?.let { add(it) }
            addAll(pending)
        }
        active?.let { lastStoppedToken = it.token }
        active = null
        pending.clear()
        return stopped
    }

    @Synchronized
    fun markStoppedToken(token: String?) {
        if (token != null) {
            lastStoppedToken = token
        }
    }

    private fun isSamePlanOrToken(a: RingingRequest, b: RingingRequest): Boolean {
        if (a.token == b.token) return true
        return a.planId != null && b.planId != null &&
            a.planId == b.planId && a.revision == b.revision && a.repeatCount == b.repeatCount
    }
}
