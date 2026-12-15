package com.letmesleep.app.feature.ringing

import android.app.NotificationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.ui.theme.LetMeSleepTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext as LetMeSleepApp
        val planId = intent.getStringExtra(EXTRA_PLAN_ID)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "唤醒闹钟"
        val reason = intent.getStringExtra(EXTRA_REASON) ?: "到达计划唤醒时间"
        val latestSafeMillis = intent.getLongExtra(EXTRA_LATEST_SAFE_MILLIS, -1L)
        val repeatCount = intent.getIntExtra(EXTRA_REPEAT_COUNT, 0)
        val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)

        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val canSnooze = !isTest &&
            planId != null &&
            repeatCount < MAX_SNOOZE_COUNT &&
            latestSafeMillis > System.currentTimeMillis() + 60_000L

        setContent {
            val scope = rememberCoroutineScope()
            var snoozeMessage by remember { mutableStateOf("") }

            LetMeSleepTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (latestSafeMillis > 0L) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "最晚安全时间: ${timeFmt.format(Date(latestSafeMillis))} (已重复 $repeatCount/$MAX_SNOOZE_COUNT)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (snoozeMessage.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(snoozeMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        Spacer(modifier = Modifier.height(32.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    app.container.alarmSoundPlayer.stopAlarmSound()
                                    if (planId != null) {
                                        val plan = app.container.database.wakePlanDao().getPlanById(planId)
                                        if (plan != null) {
                                            app.container.database.wakePlanDao().upsertPlan(plan.copy(state = "ACKNOWLEDGED"))
                                        }
                                    }
                                    val nm = getSystemService(NotificationManager::class.java)
                                    nm?.cancel(2001)
                                    nm?.cancel(2002)
                                    finish()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Text("停止并确认")
                        }
                        if (!isTest && planId != null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedButton(
                                enabled = canSnooze,
                                onClick = {
                                    scope.launch {
                                        val now = System.currentTimeMillis()
                                        val requestedSnooze = now + 5 * 60_000L
                                        val clampedSnooze = minOf(requestedSnooze, latestSafeMillis)
                                        if (clampedSnooze <= now + 30_000L) {
                                            snoozeMessage = "已接近最晚安全时间，禁止继续稍后提醒"
                                            return@launch
                                        }
                                        app.container.alarmSoundPlayer.stopAlarmSound()
                                        val plan = app.container.database.wakePlanDao().getPlanById(planId)
                                        if (plan != null) {
                                            app.container.outboxProcessor.enqueueSchedule(
                                                plan.copy(
                                                    targetAtMillis = clampedSnooze,
                                                    repeatCount = plan.repeatCount + 1
                                                )
                                            )
                                            app.container.outboxProcessor.flushPending()
                                        }
                                        val nm = getSystemService(NotificationManager::class.java)
                                        nm?.cancel(2002)
                                        finish()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (canSnooze) "稍后提醒（不超过最晚安全时间）" else "不可再延迟（已达上限或最晚时间）")
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_SNOOZE_COUNT = 2
        const val EXTRA_PLAN_ID = "extra_plan_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_REASON = "extra_reason"
        const val EXTRA_LATEST_SAFE_MILLIS = "extra_latest_safe_millis"
        const val EXTRA_REPEAT_COUNT = "extra_repeat_count"
        const val EXTRA_IS_TEST = "extra_is_test"
    }
}
