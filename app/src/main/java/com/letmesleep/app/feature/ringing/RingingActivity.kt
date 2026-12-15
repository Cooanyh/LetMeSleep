package com.letmesleep.app.feature.ringing

import android.app.NotificationManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.ui.components.GlassCard
import com.letmesleep.app.ui.components.PillTone
import com.letmesleep.app.ui.components.StatusPill
import com.letmesleep.app.ui.components.TwilightBackground
import com.letmesleep.app.ui.theme.LetMeSleepPalette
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

            val infinite = rememberInfiniteTransition(label = "alarm_ring")
            val pulse by infinite.animateFloat(
                initialValue = 0.78f,
                targetValue = 1.15f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "ring_pulse"
            )

            LetMeSleepTheme {
                TwilightBackground(accentColor = LetMeSleepPalette.CoralError) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        StatusPill(
                            text = if (isTest) "T0 测试闹钟" else "安全唤醒提醒",
                            icon = Icons.Default.NotificationsActive,
                            tone = PillTone.ERROR
                        )

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier.size(150.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawCircle(
                                        color = LetMeSleepPalette.CoralError.copy(alpha = 0.22f),
                                        radius = (size.minDimension * 0.44f) * pulse
                                    )
                                    drawCircle(
                                        color = LetMeSleepPalette.MoonlightGold.copy(alpha = 0.65f),
                                        radius = (size.minDimension * 0.34f) * pulse,
                                        style = Stroke(width = 2.5.dp.toPx())
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.NotificationsActive,
                                    contentDescription = "响铃中",
                                    tint = LetMeSleepPalette.MoonlightGold,
                                    modifier = Modifier.size(44.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = clockFmt.format(Date(nowMillis)),
                                style = MaterialTheme.typography.displaySmall,
                                color = LetMeSleepPalette.TextPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineSmall,
                                color = LetMeSleepPalette.MoonlightGold
                            )
                        }

                        GlassCard(borderColor = LetMeSleepPalette.CoralError.copy(alpha = 0.35f)) {
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.bodyLarge,
                                color = LetMeSleepPalette.TextPrimary
                            )
                            if (latestSafeMillis > 0L) {
                                Spacer(modifier = Modifier.height(10.dp))
                                StatusPill(
                                    text = "最晚安全时间 ${timeFmt.format(Date(latestSafeMillis))} · 重复 $repeatCount/$MAX_SNOOZE_COUNT",
                                    icon = Icons.Default.Schedule,
                                    tone = PillTone.WARNING
                                )
                            }
                            if (snoozeMessage.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = snoozeMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LetMeSleepPalette.CoralError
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
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LetMeSleepPalette.CoralError,
                                    contentColor = Color(0xFF1F0606)
                                )
                            ) {
                                Text("停止并确认", style = MaterialTheme.typography.labelLarge)
                            }

                            if (!isTest && planId != null) {
                                OutlinedButton(
                                    enabled = canSnooze,
                                    shape = RoundedCornerShape(50),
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
                                        .height(48.dp)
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
