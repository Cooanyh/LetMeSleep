package com.letmesleep.app.feature.ringing

import android.app.NotificationManager
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.theme.IosPalette
import com.letmesleep.app.ui.theme.LetMeSleepTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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

        fun stopAndDismiss() {
            app.container.alarmSoundPlayer.stopAlarmSound()
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(2001)
            nm?.cancel(2002)
            finish()
        }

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

            val infinite = rememberInfiniteTransition(label = "ring_breath")
            val haloAlpha by infinite.animateFloat(
                initialValue = 0.12f,
                targetValue = 0.30f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "halo_alpha"
            )
            val ripplePhase by infinite.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(2400, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "ripple_phase"
            )
            val badgeScale by infinite.animateFloat(
                initialValue = 1.0f,
                targetValue = 1.05f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "badge_scale"
            )

            LetMeSleepTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(IosPalette.ObsidianBase)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width * 0.5f, size.height * 0.28f)
                        val maxRadius = size.width * 0.72f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    IosPalette.Red.copy(alpha = haloAlpha),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = maxRadius
                            ),
                            center = center,
                            radius = maxRadius
                        )
                        // 3 staggered concentric soundwave ripples
                        for (i in 0 until 3) {
                            val p = (ripplePhase + i / 3f) % 1f
                            val radius = (size.width * 0.18f) + p * (size.width * 0.44f)
                            val alpha = (1f - p) * 0.28f
                            drawCircle(
                                color = IosPalette.Red.copy(alpha = alpha),
                                radius = radius,
                                center = center,
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 28.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CompactStatusBadge(
                            text = if (isTest) "T0 测试闹钟" else "安全唤醒提醒",
                            icon = Icons.Default.NotificationsActive,
                            color = IosPalette.Red,
                            modifier = Modifier.graphicsLayer {
                                scaleX = badgeScale
                                scaleY = badgeScale
                            }
                        )

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = clockFmt.format(Date(nowMillis)),
                                style = MaterialTheme.typography.displayLarge.copy(
                                    fontSize = 72.sp,
                                    lineHeight = 76.sp,
                                    letterSpacing = (-2.0).sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = IosPalette.LabelPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineSmall,
                                color = IosPalette.IceBlue
                            )
                        }

                        IosGroupedSection {
                            IosSettingsRow(
                                title = "唤醒原因",
                                subtitle = reason
                            )
                            if (latestSafeMillis > 0L) {
                                IosInsetDivider(startPaddingDp = 16)
                                IosSettingsRow(
                                    icon = Icons.Default.Schedule,
                                    iconTint = IosPalette.Amber,
                                    title = "最晚安全时间",
                                    valueText = "${timeFmt.format(Date(latestSafeMillis))} ($repeatCount/$MAX_SNOOZE_COUNT)"
                                )
                            }
                            if (snoozeMessage.isNotEmpty()) {
                                IosInsetDivider(startPaddingDp = 16)
                                IosSettingsRow(
                                    title = snoozeMessage,
                                    valueColor = IosPalette.Red
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SlideToStopBar(
                                onSlideComplete = {
                                    scope.launch {
                                        if (planId != null) {
                                            val plan = app.container.database.wakePlanDao().getPlanById(planId)
                                            if (plan != null) {
                                                app.container.database.wakePlanDao().upsertPlan(plan.copy(state = "ACKNOWLEDGED"))
                                                if (plan.planType == "SESSION_END") {
                                                    app.container.restSessionManager.endActiveSession()
                                                }
                                            }
                                        }
                                        stopAndDismiss()
                                    }
                                }
                            )

                            if (!isTest && planId != null) {
                                val nextSnoozeLabel = clockFmt.format(
                                    Date(minOf(nowMillis + 5 * 60_000L, latestSafeMillis))
                                )
                                Button(
                                    enabled = canSnooze,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = IosPalette.GlassElevated,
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
                                    Text(
                                        text = if (canSnooze) {
                                            "稍后提醒 (+5分钟 · $nextSnoozeLabel)"
                                        } else {
                                            "不可再延迟（已达上限或最晚时间）"
                                        }
                                    )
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

@Composable
private fun SlideToStopBar(
    onSlideComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thumbSizeDp = 54.dp
    val paddingDp = 5.dp

    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }

    val animatedOffset by animateFloatAsState(
        targetValue = dragOffsetPx,
        animationSpec = if (isDragging) snap() else spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "slide_thumb_offset"
    )
    val chevronTransition = rememberInfiniteTransition(label = "slide_chevrons")
    val chevronPhase by chevronTransition.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "chevron_wave"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        IosPalette.Red.copy(alpha = 0.28f),
                        IosPalette.Red.copy(alpha = 0.16f)
                    )
                )
            )
            .border(0.75.dp, IosPalette.Red.copy(alpha = 0.48f), RoundedCornerShape(32.dp))
            .padding(paddingDp)
    ) {
        val maxDragPx = with(density) { (maxWidth - thumbSizeDp).toPx().coerceAtLeast(1f) }
        val progress = (animatedOffset / maxDragPx).coerceIn(0f, 1f)

        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = if (completed) "已停止" else "向右滑动停止闹钟",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White.copy(alpha = (1f - progress * 1.2f).coerceIn(0.2f, 1f))
            )
            if (!completed) {
                for (i in 0 until 3) {
                    val dist = kotlin.math.abs(((chevronPhase - i + 3f) % 3f) - 0.5f)
                    val waveAlpha = (1f - dist).coerceIn(0.25f, 1f) * (1f - progress * 1.3f).coerceIn(0f, 1f)
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = waveAlpha),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(animatedOffset.roundToInt(), 0) }
                .size(thumbSizeDp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(IosPalette.Red, Color(0xFFFF6B76))
                    )
                )
                .border(0.75.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                .pointerInput(maxDragPx) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            if (!completed) isDragging = true
                        },
                        onDragEnd = {
                            isDragging = false
                            if (!completed) {
                                if (dragOffsetPx >= maxDragPx * 0.82f) {
                                    completed = true
                                    dragOffsetPx = maxDragPx
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSlideComplete()
                                } else {
                                    dragOffsetPx = 0f
                                }
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            if (!completed) dragOffsetPx = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            if (!completed) {
                                dragOffsetPx = (dragOffsetPx + dragAmount).coerceIn(0f, maxDragPx)
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "滑动停止",
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}
