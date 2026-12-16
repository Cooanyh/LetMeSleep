package com.letmesleep.app.data.diagnostics

import android.content.Context
import android.os.Build
import com.letmesleep.app.data.db.AlarmExecutionRecordEntity
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class SanitizedDiagnosticReport(
    val generatedAtMillis: Long,
    val deviceManufacturer: String,
    val deviceModel: String,
    val sdkInt: Int,
    val readinessState: String,
    val notificationListenerState: String,
    val postNotifications: String,
    val exactAlarm: String,
    val fullScreenIntent: String,
    val dndPolicyAccess: String,
    val appOwnedDndRule: String,
    val alarmChannelReady: Boolean,
    val alarmChannelBypassDnd: Boolean,
    val lockscreenAlarmVerified: Boolean,
    val dndAlarmVerified: Boolean,
    val missingCapabilities: List<String>,
    val verificationMissingReasons: List<String>,
    val recentAlarmExecutions: List<SanitizedAlarmExecutionItem>,
    val recentCoverageGaps: List<SanitizedCoverageGapItem>
)

@Serializable
data class SanitizedAlarmExecutionItem(
    val planIdPrefix: String,
    val revision: Int,
    val planType: String,
    val status: String,
    val scheduleSuccess: Boolean?,
    val targetAtMillis: Long,
    val callbackArrivedAtMillis: Long?,
    val foregroundServiceStartedAtMillis: Long?,
    val audioStartedAtMillis: Long?,
    val ringingActivityShownAtMillis: Long?,
    val userStoppedAtMillis: Long?,
    val actualDelayMillis: Long?,
    val screenStateAtTrigger: String,
    val audioFailureReason: String?,
    val terminationReason: String?
)

@Serializable
data class SanitizedCoverageGapItem(
    val startAtMillis: Long,
    val endAtMillis: Long?,
    val severity: String,
    val cause: String
)

object DiagnosticReportExporter {
    private val json = Json { prettyPrint = true }

    fun buildReport(
        health: SystemHealthSnapshot,
        executions: List<AlarmExecutionRecordEntity>,
        gaps: List<CoverageGapEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): SanitizedDiagnosticReport {
        return SanitizedDiagnosticReport(
            generatedAtMillis = nowMillis,
            deviceManufacturer = Build.MANUFACTURER ?: "unknown",
            deviceModel = Build.MODEL ?: "unknown",
            sdkInt = Build.VERSION.SDK_INT,
            readinessState = health.readinessState.name,
            notificationListenerState = health.notificationListenerState.name,
            postNotifications = health.postNotifications.name,
            exactAlarm = health.exactAlarm.name,
            fullScreenIntent = health.fullScreenIntent.name,
            dndPolicyAccess = health.dndPolicyAccess.name,
            appOwnedDndRule = health.appOwnedDndRule.name,
            alarmChannelReady = health.alarmChannelReady,
            alarmChannelBypassDnd = health.alarmChannelBypassDnd,
            lockscreenAlarmVerified = health.lockscreenAlarmVerified,
            dndAlarmVerified = health.dndAlarmVerified,
            missingCapabilities = health.missingCapabilities,
            verificationMissingReasons = health.verificationMissingReasons,
            recentAlarmExecutions = executions.take(30).map { rec ->
                SanitizedAlarmExecutionItem(
                    planIdPrefix = rec.planId.take(8),
                    revision = rec.revision,
                    planType = rec.planType,
                    status = rec.status,
                    scheduleSuccess = rec.scheduleSuccess,
                    targetAtMillis = rec.targetAtMillis,
                    callbackArrivedAtMillis = rec.callbackArrivedAtMillis,
                    foregroundServiceStartedAtMillis = rec.foregroundServiceStartedAtMillis,
                    audioStartedAtMillis = rec.audioStartedAtMillis,
                    ringingActivityShownAtMillis = rec.ringingActivityShownAtMillis,
                    userStoppedAtMillis = rec.userStoppedAtMillis,
                    actualDelayMillis = rec.actualDelayMillis,
                    screenStateAtTrigger = rec.screenStateAtTrigger,
                    audioFailureReason = rec.audioFailureReason,
                    terminationReason = rec.terminationReason
                )
            },
            recentCoverageGaps = gaps.take(20).map { gap ->
                SanitizedCoverageGapItem(
                    startAtMillis = gap.startAtMillis,
                    endAtMillis = gap.endAtMillis,
                    severity = gap.severity,
                    cause = gap.cause
                )
            }
        )
    }

    fun exportToLocalFile(
        context: Context,
        report: SanitizedDiagnosticReport
    ): Result<File> = runCatching {
        val dir = File(context.filesDir, "diagnostics").apply { mkdirs() }
        val file = File(dir, "diagnostic_report_${report.generatedAtMillis}.json")
        file.writeText(json.encodeToString(report))
        file
    }
}
