package com.letmesleep.app.data.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TestAlarmState(
    val isScheduled: Boolean = false,
    val scheduledAtMillis: Long? = null,
    val lastStatusMessage: String = "尚未测试",
    val hasLockscreenTestProof: Boolean = false,
    val hasDndProbeTestProof: Boolean = false
)

class TestAlarmController(private val context: Context) {
    private val _state = MutableStateFlow(TestAlarmState())
    val state: StateFlow<TestAlarmState> = _state.asStateFlow()

    fun scheduleTestAlarm(delaySeconds: Int = 10): Result<Long> {
        AlarmChannels.ensureChannels(context)
        val alarmManager = context.getSystemService(AlarmManager::class.java)
            ?: return Result.failure(IllegalStateException("AlarmManager 不可用"))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            _state.value = _state.value.copy(
                isScheduled = false,
                scheduledAtMillis = null,
                lastStatusMessage = "无法调度精确闹钟：未授予 SCHEDULE_EXACT_ALARM 权限"
            )
            return Result.failure(SecurityException("Exact alarm permission denied"))
        }

        val triggerAt = System.currentTimeMillis() + delaySeconds * 1000L
        val pendingIntent = buildTestPendingIntent()
        return runCatching {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAt, alarmDetailsIntent(context)),
                pendingIntent
            )
            AlarmDispatchService.prepareIfNear(context, triggerAt)
            _state.value = _state.value.copy(
                isScheduled = true,
                scheduledAtMillis = triggerAt,
                lastStatusMessage = "已设置 ${delaySeconds}s 后测试闹钟（setAlarmClock）",
                hasLockscreenTestProof = true
            )
            triggerAt
        }.onFailure { err ->
            _state.value = _state.value.copy(
                isScheduled = false,
                scheduledAtMillis = null,
                lastStatusMessage = "设置测试闹钟失败：${err.message ?: err.javaClass.simpleName}"
            )
        }
    }

    fun cancelTestAlarm() {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val pi = buildTestPendingIntent()
        alarmManager?.cancel(pi)
        pi.cancel()
        AlarmDispatchService.cancelPrepareIfRunning(context)
        _state.value = _state.value.copy(
            isScheduled = false,
            scheduledAtMillis = null,
            lastStatusMessage = "已取消测试闹钟"
        )
    }

    fun markFired() {
        _state.value = _state.value.copy(
            isScheduled = false,
            scheduledAtMillis = null,
            lastStatusMessage = "测试闹钟已触发",
            hasLockscreenTestProof = true
        )
    }

    fun markSoundPreviewPlayed() {
        _state.value = _state.value.copy(hasLockscreenTestProof = true)
    }

    fun markDndProbeScheduled() {
        _state.value = _state.value.copy(
            hasLockscreenTestProof = true,
            hasDndProbeTestProof = true
        )
    }

    private fun buildTestPendingIntent(): PendingIntent {
        val intent = Intent(context, AlarmDispatchService::class.java).apply {
            action = AlarmTriggerReceiver.ACTION_TRIGGER_TEST_ALARM
            data = Uri.parse("letmesleep://alarm/test")
        }
        return PendingIntent.getForegroundService(
            context,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
