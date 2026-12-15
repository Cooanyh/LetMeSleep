package com.letmesleep.app.data.alarm

import com.letmesleep.app.data.db.WakePlanEntity

sealed interface ScheduleResult {
    data object Success : ScheduleResult
    data class Failure(val reason: String) : ScheduleResult
}

interface WakeScheduler {
    suspend fun schedule(plan: WakePlanEntity): ScheduleResult
    suspend fun cancel(planId: String, alarmIdentity: String): ScheduleResult
}
