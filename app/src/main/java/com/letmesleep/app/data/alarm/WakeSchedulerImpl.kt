package com.letmesleep.app.data.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

class WakeSchedulerImpl(private val context: Context) : WakeScheduler {

    override suspend fun schedule(plan: com.letmesleep.app.data.db.WakePlanEntity): ScheduleResult {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
            ?: return ScheduleResult.Failure("AlarmManager 不可用")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            return ScheduleResult.Failure("缺少精确闹钟权限 (SCHEDULE_EXACT_ALARM)")
        }

        val pi = buildPlanPendingIntent(plan.id, plan.alarmIdentity)
        return runCatching {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(plan.targetAtMillis, alarmDetailsIntent(context)),
                pi
            )
            AlarmDispatchService.prepareIfNear(context, plan.targetAtMillis)
            ScheduleResult.Success
        }.getOrElse { err ->
            ScheduleResult.Failure("调度闹钟失败: ${err.message ?: err.javaClass.simpleName}")
        }
    }

    override suspend fun cancel(planId: String, alarmIdentity: String): ScheduleResult {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
            ?: return ScheduleResult.Failure("AlarmManager 不可用")
        return runCatching {
            val pi = buildPlanPendingIntent(planId, alarmIdentity)
            alarmManager.cancel(pi)
            pi.cancel()
            AlarmDispatchService.cancelPrepareIfRunning(context)
            ScheduleResult.Success
        }.getOrElse { err ->
            ScheduleResult.Failure("取消闹钟失败: ${err.message ?: err.javaClass.simpleName}")
        }
    }

    private fun buildPlanPendingIntent(planId: String, alarmIdentity: String): PendingIntent {
        val intent = Intent(context, AlarmDispatchService::class.java).apply {
            action = AlarmTriggerReceiver.ACTION_TRIGGER_WAKE_PLAN
            data = Uri.parse(alarmIdentity)
            putExtra(AlarmTriggerReceiver.EXTRA_PLAN_ID, planId)
        }
        return PendingIntent.getForegroundService(
            context,
            planId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
