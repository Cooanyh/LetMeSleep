package com.letmesleep.app.feature.ringing

import android.app.NotificationManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.theme.IosPalette
import com.letmesleep.app.ui.theme.LetMeSleepTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val app = applicationContext as LetMeSleepApp
        val planId = intent.getStringExtra(EXTRA_PLAN_ID)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "唤醒闹钟"
        val reason = intent.getStringExtra(EXTRA_REASON) ?: "到达计划唤醒时间"
        val latestSafeMillis = intent.getLongExtra(EXTRA_LATEST_SAFE_MILLIS, -1L)
        val repeatCount = intent.getIntExtra(EXTRA_REPEAT_COUNT, 0)
        val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)

        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val clockFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val canSnooze = !isTest &&
            planId != null &&
            repeatCount < MAX_SNOOZE_COUNT &&
            latestSafeMillis > System.currentTimeMillis() + 60_000L

        setContent {
            val scope = rememberCoroutineScope()
            var snoozeMessage by remember { mutableStateOf("") }
            var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

            LaunchedEffect(Unit) {
                while (true) {
                    nowMillis = System.currentTimeMillis()
                    delay(1000L)
                }
            }

            LetMeSleepTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(IosPalette.Black)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 28.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CompactStatusBadge(
                            text = if (isTest) "T0 测试闹钟" else "安全唤醒提醒",
                            icon = Icons.Default.NotificationsActive,
                            color = IosPalette.Red
                        )

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = clockFmt.format(Date(nowMillis)),
                                style = MaterialTheme.typography.displayLarge,
                                color = IosPalette.LabelPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineSmall,
                                color = IosPalette.AccentBlue
                            )
                        }

                        IosGroupedSection {
                            IosSettingsRow(
                                title = "唤醒原因",
                                subtitle = reason
                            )
                            if (latestSafeMillis > 0L) {
                                IosSettingsRow(
                                    icon = Icons.Default.Schedule,
                                    iconTint = IosPalette.Amber,
                                    title = "最晚安全时间",
                                    valueText = "${timeFmt.format(Date(latestSafeMillis))} ($repeatCount/$MAX_SNOOZE_COUNT)"
                                )
                            }
                            if (snoozeMessage.isNotEmpty()) {
                                IosSettingsRow(
                                    title = snoozeMessage,
                                    valueColor = IosPalette.Red
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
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
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = IosPalette.Red),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                            ) {
                                Text("停止并确认", style = MaterialTheme.typography.labelLarge)
                            }

                            if (!isTest && planId != null) {
                                Button(
                                    enabled = canSnooze,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = IosPalette.ElevatedSurface,
                                        contentColor = IosPalette.LabelPrimary
                                    ),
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
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                ) {
                                    Text(if (canSnooze) "稍后提醒（不超过最晚安全时间）" else "不可再延迟（已达上限或最晚时间）")
                                }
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
