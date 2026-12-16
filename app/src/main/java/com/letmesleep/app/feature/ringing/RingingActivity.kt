package com.letmesleep.app.feature.ringing

import android.app.NotificationManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.data.alarm.AlarmRingingService
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.theme.LetMeSleepTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val NocturneVoid = Color(0xFF07090E)
private val WarmAmber = Color(0xFFF5A623)
private val SoftAmber = Color(0xFFFFB340)
private val MistGray = Color(0xFF9AA4B8)
private val SubtleMist = Color(0xFF6B758A)
private val GlassSurface = Color.White.copy(alpha = 0.06f)
private val GlassBorder = Color.White.copy(alpha = 0.10f)

class RingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val app = applicationContext as? LetMeSleepApp
        val token = intent.getStringExtra(EXTRA_ALARM_TOKEN)
        if (app == null ||
            (!AlarmRingingService.isRinging && !app.container.alarmSoundPlayer.isPlaying.value) ||
            (token != null && token == AlarmRingingService.lastStoppedToken)
        ) {
            finish()
            return
        }
        configureLockscreenTurnScreenOn()
        val planId = intent.getStringExtra(EXTRA_PLAN_ID)
        val revision = intent.getIntExtra(EXTRA_REVISION, 0)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "唤醒闹钟"
        val reason = intent.getStringExtra(EXTRA_REASON) ?: "到达计划唤醒时间"
        val latestSafeMillis = intent.getLongExtra(EXTRA_LATEST_SAFE_MILLIS, -1L)
        val repeatCount = intent.getIntExtra(EXTRA_REPEAT_COUNT, 0)
        val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)
        if (planId != null) {
            CoroutineScope(Dispatchers.IO).launch {
                app.container.alarmExecutionTracker.recordRingingActivityShown(planId, revision)
            }
        }

        val dateFmt = SimpleDateFormat("M月d日 EEEE", Locale.CHINA)
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val clockFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val canSnooze = !isTest &&
            planId != null &&
            repeatCount < MAX_SNOOZE_COUNT &&
            latestSafeMillis > System.currentTimeMillis() + 60_000L

        fun stopAndDismiss() {
            AlarmRingingService.stop(this@RingingActivity)
            app.container.alarmSoundPlayer.stopAlarmSound()
            val nm = getSystemService(NotificationManager::class.java)
            nm?.cancel(2001)
            nm?.cancel(2002)
            finish()
        }

        setContent {
            val scope = rememberCoroutineScope()
            val appSettings by app.container.settingsRepository.settings.collectAsState(initial = AppSettings())
            var revealLockscreenDetail by remember { mutableStateOf(false) }
            var snoozeMessage by remember { mutableStateOf("") }
            var snoozeTickMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

            LaunchedEffect(Unit) {
                while (true) {
                    snoozeTickMillis = System.currentTimeMillis()
                    delay(30_000L)
                }
            }

            val infinite = rememberInfiniteTransition(label = "ambient_breath")
            val glowAlpha by infinite.animateFloat(
                initialValue = 0.10f,
                targetValue = 0.22f,
                animationSpec = infiniteRepeatable(
                    animation = tween(2400, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "glow_alpha"
            )
            val badgeScale by infinite.animateFloat(
                initialValue = 1.0f,
                targetValue = 1.03f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1800, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "badge_scale"
            )

            LetMeSleepTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NocturneVoid)
                ) {
                    // Subtle soft ambient glow behind upper clock area (no disconnected circles)
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val clockCenter = Offset(size.width * 0.5f, size.height * 0.24f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    WarmAmber.copy(alpha = glowAlpha),
                                    Color(0xFF1A2238).copy(alpha = glowAlpha * 0.6f),
                                    Color.Transparent
                                ),
                                center = clockCenter,
                                radius = size.width * 0.85f
                            ),
                            center = clockCenter,
                            radius = size.width * 0.85f
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(modifier = Modifier.height(16.dp))
                        CompactStatusBadge(
                            text = if (isTest) "T0 测试闹钟" else "安全唤醒提醒",
                            icon = Icons.Default.NotificationsActive,
                            color = SoftAmber,
                            modifier = Modifier.graphicsLayer {
                                scaleX = badgeScale
                                scaleY = badgeScale
                            }
                        )

                        Spacer(modifier = Modifier.height(32.dp))

                        RingingClockHeader(clockFmt = clockFmt, dateFmt = dateFmt)

                        Spacer(modifier = Modifier.height(32.dp))

                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(GlassSurface)
                                .border(0.5.dp, GlassBorder, RoundedCornerShape(20.dp))
                                .padding(horizontal = 20.dp, vertical = 18.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val hideContent = !isTest && appSettings.hideContentOnLockscreen && !revealLockscreenDetail
                                Text(
                                    text = "唤醒原因",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SubtleMist
                                )
                                Text(
                                    text = if (hideContent) "已开启锁屏隐私保护，隐藏消息全文" else reason,
                                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                                    color = Color.White.copy(alpha = 0.92f)
                                )
                                if (hideContent) {
                                    TextButton(onClick = { revealLockscreenDetail = true }) {
                                        Text("查看详情", color = SoftAmber)
                                    }
                                }
                                if (latestSafeMillis > 0L) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = GlassBorder
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.Schedule,
                                                contentDescription = null,
                                                tint = SoftAmber,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "最晚安全时间",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MistGray
                                            )
                                        }
                                        Text(
                                            text = "${timeFmt.format(Date(latestSafeMillis))} · ${MAX_SNOOZE_COUNT - repeatCount}次可延",
                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            color = SoftAmber
                                        )
                                    }
                                }
                                if (snoozeMessage.isNotEmpty()) {
                                    Text(
                                        text = snoozeMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFFF6B6B)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SlideToStopBar(
                                onSlideComplete = {
                                    scope.launch {
                                        if (planId != null) {
                                            val plan = app.container.database.wakePlanDao().getPlanById(planId)
                                            if (plan != null) {
                                                app.container.database.wakePlanDao().upsertPlan(plan.copy(state = "ACKNOWLEDGED"))
                                                app.container.alarmExecutionTracker.recordUserStopped(plan.id, plan.revision)
                                                app.container.restSessionManager.endActiveSession()
                                            }
                                        }
                                        stopAndDismiss()
                                    }
                                }
                            )

                            if (!isTest && planId != null) {
                                val nextSnoozeLabel = clockFmt.format(
                                    Date(minOf(snoozeTickMillis + 5 * 60_000L, latestSafeMillis))
                                )
                                Button(
                                    enabled = canSnooze,
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White.copy(alpha = 0.08f),
                                        contentColor = Color.White,
                                        disabledContainerColor = Color.White.copy(alpha = 0.04f),
                                        disabledContentColor = SubtleMist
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
                                            AlarmRingingService.stop(this@RingingActivity)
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
                                        .height(52.dp)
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val app = applicationContext as? LetMeSleepApp
        val token = intent.getStringExtra(EXTRA_ALARM_TOKEN)
        if (app == null ||
            (!AlarmRingingService.isRinging && !app.container.alarmSoundPlayer.isPlaying.value) ||
            (token != null && token == AlarmRingingService.lastStoppedToken)
        ) {
            finish()
            return
        }
        setIntent(intent)
        configureLockscreenTurnScreenOn()
    }

    @Suppress("DEPRECATION")
    private fun configureLockscreenTurnScreenOn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        private const val MAX_SNOOZE_COUNT = 2
        const val EXTRA_PLAN_ID = "extra_plan_id"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_REASON = "extra_reason"
        const val EXTRA_LATEST_SAFE_MILLIS = "extra_latest_safe_millis"
        const val EXTRA_REPEAT_COUNT = "extra_repeat_count"
        const val EXTRA_IS_TEST = "extra_is_test"
        const val EXTRA_REVISION = "extra_revision"
        const val EXTRA_ALARM_TOKEN = "extra_alarm_token"
    }
}

@Composable
private fun RingingClockHeader(
    clockFmt: SimpleDateFormat,
    dateFmt: SimpleDateFormat
) {
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }
    Text(
        text = clockFmt.format(Date(nowMillis)),
        style = MaterialTheme.typography.displayLarge.copy(
            fontSize = 86.sp,
            lineHeight = 90.sp,
            letterSpacing = (-3.0).sp,
            fontWeight = FontWeight.Light,
            fontFeatureSettings = "tnum"
        ),
        color = Color.White,
        textAlign = TextAlign.Center
    )
    Spacer(modifier = Modifier.height(6.dp))
    Text(
        text = dateFmt.format(Date(nowMillis)),
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
        color = MistGray,
        textAlign = TextAlign.Center
    )
}

@Composable
private fun SlideToStopBar(
    onSlideComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thumbSizeDp = 58.dp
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
            animation = tween(1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "chevron_wave"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(RoundedCornerShape(34.dp))
            .background(Color.White.copy(alpha = 0.09f))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(34.dp))
            .padding(paddingDp)
    ) {
        val maxDragPx = with(density) { (maxWidth - thumbSizeDp).toPx().coerceAtLeast(1f) }
        val progress = (animatedOffset / maxDragPx).coerceIn(0f, 1f)

        if (progress > 0.02f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(
                        fraction = ((animatedOffset + with(density) { thumbSizeDp.toPx() }) /
                            with(density) { maxWidth.toPx() }).coerceIn(0f, 1f)
                    )
                    .height(thumbSizeDp)
                    .align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(29.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                WarmAmber.copy(alpha = 0.28f),
                                WarmAmber.copy(alpha = 0.08f)
                            )
                        )
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 66.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (completed) "已停止" else "滑动停止闹钟",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
                color = Color.White.copy(alpha = (1f - progress * 1.4f).coerceIn(0.20f, 0.90f))
            )
            if (!completed) {
                Spacer(modifier = Modifier.width(6.dp))
                for (i in 0 until 3) {
                    val dist = kotlin.math.abs(((chevronPhase - i + 3f) % 3f) - 0.5f)
                    val waveAlpha = (1f - dist).coerceIn(0.20f, 0.85f) * (1f - progress * 1.4f).coerceIn(0f, 1f)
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
                .align(Alignment.CenterStart)
                .offset { IntOffset(animatedOffset.roundToInt(), 0) }
                .size(thumbSizeDp)
                .clip(CircleShape)
                .background(Color.White)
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
                tint = NocturneVoid,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}
