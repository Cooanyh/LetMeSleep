package com.letmesleep.app.domain.analysis

import com.letmesleep.app.data.analysis.AnalysisQueueSnapshot
import com.letmesleep.app.data.db.AlarmExecutionRecordEntity
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.feedback.WakeFeedbackRecord
import com.letmesleep.app.data.feedback.WakeFeedbackType

data class GuardHealthReport(
    val sessionId: String,
    val totalGuardDurationMillis: Long,
    val capturedMessageCount: Int,
    val analysisSuccessCount: Int,
    val analysisFailureCount: Int,
    val aiModelCallCount: Int,
    val localFallbackCount: Int,
    val knownGapCount: Int,
    val taskBacklogCount: Int,
    val effectiveWakeCount: Int,
    val avgAlarmDelayMillis: Long?,
    val maxAlarmDelayMillis: Long?,
    val confirmedFalseWakeCount: Int,
    val confirmedMissedWakeCount: Int,
    val unmatchedWatchIntent: Boolean,
    val pendingFollowUpCount: Int,
    val zeroGapsDisclaimer: String,
    val alarmAudioDisclaimer: String
)

/**
 * Builds an honest, transparent guard health report for a rest session.
 * Never equates 0 coverage gaps with 0 missed notifications, and never equates
 * AlarmManager/API success with the user actually hearing the alarm.
 */
object GuardHealthReportBuilder {

    fun build(
        session: RestSessionEntity,
        capturedMessageCount: Int,
        events: List<EventEntity>,
        decisions: List<DecisionLogEntity>,
        gaps: List<CoverageGapEntity>,
        alarmExecutions: List<AlarmExecutionRecordEntity>,
        queueSnapshot: AnalysisQueueSnapshot,
        feedbackRecords: List<WakeFeedbackRecord>,
        pendingFollowUpCount: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): GuardHealthReport {
        val endMs = session.actualEndAtMillis ?: nowMillis
        val durationMs = (endMs - session.startAtMillis).coerceAtLeast(0L)

        val validDecisions = decisions.filter { it.validationStatus != "STALE_DISCARDED" }
        val analysisSuccess = maxOf(
            session.aiSuccessCount,
            validDecisions.count { it.validationStatus == "VALID" }
        )
        val fallbackCount = maxOf(
            session.aiFallbackCount,
            validDecisions.count { it.validationStatus.contains("FALLBACK") || it.validationStatus.startsWith("INVALID") }
        )
        val analysisFailure = maxOf(session.aiFailureCount, queueSnapshot.failedCount)

        // Effective wakes are ONLY alarms that reached AUDIO_PLAYED or USER_ACKNOWLEDGED
        val effectiveWakes = alarmExecutions.count {
            it.status in setOf("AUDIO_PLAYED", "USER_ACKNOWLEDGED")
        }
        val delays = alarmExecutions.mapNotNull { it.actualDelayMillis }
        val avgDelay = if (delays.isNotEmpty()) delays.sum() / delays.size else null
        val maxDelay = delays.maxOrNull()

        val sessionEventIds = events.map { it.id }.toSet()
        val sessionFeedback = feedbackRecords.filter { it.eventId in sessionEventIds }
        val falseWakes = sessionFeedback.count { it.feedbackType == WakeFeedbackType.FALSE_WAKE }
        val missedWakes = sessionFeedback.count { it.feedbackType == WakeFeedbackType.MISSED_WAKE }

        val hasWatchIntent = !session.watchIntentSnapshot.isNullOrBlank()
        val watchMatched = events.any { it.matchedWatchIntent }
        val unmatchedWatchIntent = hasWatchIntent && !watchMatched

        return GuardHealthReport(
            sessionId = session.id,
            totalGuardDurationMillis = durationMs,
            capturedMessageCount = capturedMessageCount,
            analysisSuccessCount = analysisSuccess,
            analysisFailureCount = analysisFailure,
            aiModelCallCount = session.aiRequestCount,
            localFallbackCount = fallbackCount,
            knownGapCount = gaps.size,
            taskBacklogCount = queueSnapshot.backlogCount + queueSnapshot.pendingCount,
            effectiveWakeCount = effectiveWakes,
            avgAlarmDelayMillis = avgDelay,
            maxAlarmDelayMillis = maxDelay,
            confirmedFalseWakeCount = falseWakes,
            confirmedMissedWakeCount = missedWakes,
            unmatchedWatchIntent = unmatchedWatchIntent,
            pendingFollowUpCount = pendingFollowUpCount,
            zeroGapsDisclaimer = "已知缺口为 0 仅表示本应用未检测到断连或队列溢出，不代表微信/QQ 通知链路绝对零漏报（折叠、隐藏或未发通知的系统限制依然存在）。",
            alarmAudioDisclaimer = "仅记录真实观测到播放或用户确认停止的闹钟；调用系统接口成功不等同于用户确实听到铃声。"
        )
    }
}
