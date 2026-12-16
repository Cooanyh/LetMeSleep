package com.letmesleep.app.feature.ringing

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.letmesleep.app.LetMeSleepApp
import com.letmesleep.app.MainActivity
import com.letmesleep.app.data.alarm.AlarmRingingService
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.theme.LetMeSleepTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val LockscreenBlack = Color(0xFF000000)
private val IosDarkOrange = Color(0xFFFF9F0A)
private val MistGray = Color(0xFF98989F)
private val SubtleMist = Color(0xFF636366)
private val GlassCard = Color(0xFF1C1C1E).copy(alpha = 0.88f)
private val HairlineBorder = Color(0xFF545458).copy(alpha = 0.55f)

internal data class RingingPayload(
    val alarmToken: String?,
    val planId: String?,
    val planType: String?,
    val revision: Int,
    val title: String,
    val reason: String,
    val latestSafeMillis: Long,
    val repeatCount: Int,
    val isTest: Boolean,
    val pendingCount: Int = 0
) {
    val isEventWake: Boolean get() = !isTest && planType == "EVENT_WAKE"
}

class RingingActivity : ComponentActivity() {
    private var payloadState by mutableStateOf<RingingPayload?>(null)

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
        val initialPayload = parseRingingPayload(intent)
        payloadState = initialPayload
        recordShownIfNeeded(app, initialPayload)

        val dateFmt = SimpleDateFormat("M月d日 EEEE", Locale.CHINA)
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        val clockFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

        fun openBriefingIfUnlocked(endedSessionId: String?) {
            if (endedSessionId.isNullOrBlank()) return
            val km = getSystemService(KeyguardManager::class.java)
            // Respect system lockscreen: never expose private newspaper over locked screen
            if (km?.isKeyguardLocked == true) return
            val openIntent = Intent(this@RingingActivity, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_BRIEFING_SESSION_ID, endedSessionId)
            }
            runCatching { startActivity(openIntent) }
        }

        fun stopAndDismiss(
            endedSessionId: String? = null,
            completedPlanId: String? = null,
            completedToken: String? = null,
            wasTest: Boolean = false
        ) {
            val advancing = completedPlanId != null &&
                endedSessionId == null &&
                AlarmRingingService.hasPendingAlarms()
            if (completedPlanId != null && endedSessionId == null) {
                AlarmRingingService.completePlan(this@RingingActivity, completedPlanId, completedToken)
            } else {
                AlarmRingingService.stop(this@RingingActivity)
                app.container.alarmSoundPlayer.stopAlarmSound()
            }
            if (wasTest) {
                CoroutineScope(Dispatchers.IO).launch {
                    app.container.dndController.disableProbeRule()
                }
            }
            if (!advancing) {
                val nm = getSystemService(NotificationManager::class.java)
                nm?.cancel(2001)
                nm?.cancel(2002)
                openBriefingIfUnlocked(endedSessionId)
                finish()
            }
        }

        setContent {
            val payload = payloadState ?: return@setContent
            val scope = rememberCoroutineScope()
            val appSettings by app.container.settingsRepository.settings.collectAsState(initial = AppSettings())
            val stateKey = payload.alarmToken ?: "${payload.planId}:${payload.revision}:${payload.repeatCount}:${payload.isTest}"
            var revealLockscreenDetail by remember(stateKey) { mutableStateOf(false) }
            var snoozeMessage by remember(stateKey) { mutableStateOf("") }
            var actionInProgress by remember(stateKey) { mutableStateOf(false) }
            var snoozeTickMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

            LaunchedEffect(Unit) {
                while (true) {
                    snoozeTickMillis = System.currentTimeMillis()
                    delay(30_000L)
                }
            }

            val canSnooze = !payload.isTest &&
                payload.planId != null &&
                payload.repeatCount < MAX_SNOOZE_COUNT &&
                payload.latestSafeMillis > snoozeTickMillis + 60_000L

            val infinite = rememberInfiniteTransition(label = "ring_glow")
            val glowAlpha by infinite.animateFloat(
                initialValue = 0.08f,
                targetValue = 0.18f,
                animationSpec = infiniteRepeatable(
                    animation = tween(2200, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "glow_alpha"
            )

            LetMeSleepTheme(darkTheme = true) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(LockscreenBlack)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val clockCenter = Offset(size.width * 0.5f, size.height * 0.23f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    IosDarkOrange.copy(alpha = glowAlpha),
                                    Color.Transparent
                                ),
                                center = clockCenter,
                                radius = size.width * 0.85f
                            ),
                            center = clockCenter,
                            radius = size.width * 0.85f
                        )
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = maxHeight)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 24.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                        Spacer(modifier = Modifier.height(14.dp))
                        IosStatusPill(
                            text = if (payload.isTest) "测试闹钟" else "安全唤醒",
                            color = IosDarkOrange,
                            icon = Icons.Default.NotificationsActive
                        )

                        Spacer(modifier = Modifier.height(28.dp))
                        val hideContent = !payload.isTest && appSettings.hideContentOnLockscreen && !revealLockscreenDetail
                        RingingClockHeader(clockFmt = clockFmt, dateFmt = dateFmt)
                        Spacer(modifier = Modifier.height(28.dp))

                        Text(
                            text = if (hideContent) "安全唤醒" else payload.title,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(GlassCard)
                                .border(0.5.dp, HairlineBorder, RoundedCornerShape(16.dp))
                                .padding(horizontal = 18.dp, vertical = 16.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = if (hideContent) "已开启锁屏隐私保护，解锁后查看详情" else payload.reason,
                                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                                    color = Color.White.copy(alpha = 0.92f)
                                )
                                if (hideContent) {
                                    TextButton(onClick = {
                                        val km = getSystemService(KeyguardManager::class.java)
                                        if (km?.isKeyguardLocked == true) {
                                            km.requestDismissKeyguard(
                                                this@RingingActivity,
                                                object : KeyguardManager.KeyguardDismissCallback() {
                                                    override fun onDismissSucceeded() {
                                                        runOnUiThread {
                                                            revealLockscreenDetail = true
                                                        }
                                                    }
                                                }
                                            )
                                        } else {
                                            revealLockscreenDetail = true
                                        }
                                    }) {
                                        Text("解锁后查看详情", color = IosDarkOrange)
                                    }
                                }
                                if (payload.latestSafeMillis > 0L) {
                                    HorizontalDivider(thickness = 0.5.dp, color = HairlineBorder)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.Schedule,
                                                contentDescription = null,
                                                tint = IosDarkOrange,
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
                                            text = "${timeFmt.format(Date(payload.latestSafeMillis))} · 可延 ${(MAX_SNOOZE_COUNT - payload.repeatCount).coerceAtLeast(0)} 次",
                                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                            color = IosDarkOrange
                                        )
                                    }
                                }
                                if (payload.pendingCount > 0) {
                                    Text(
                                        text = "另有 ${payload.pendingCount} 个重叠唤醒提醒待处理，停止当前后将自动继续提醒",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IosDarkOrange
                                    )
                                }
                                if (snoozeMessage.isNotEmpty()) {
                                    Text(
                                        text = snoozeMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFFF453A)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val performStopAlarmAction = {
                                if (!actionInProgress) {
                                    actionInProgress = true
                                    val active = payloadState ?: payload
                                    scope.launch {
                                        var endedSessionId: String? = null
                                        val activePlanId = active.planId
                                        if (activePlanId != null) {
                                            val plan = app.container.database.wakePlanDao().getPlanById(activePlanId)
                                            if (plan != null) {
                                                app.container.database.wakePlanDao().upsertPlan(plan.copy(state = "ACKNOWLEDGED"))
                                                app.container.alarmExecutionTracker.recordUserStopped(plan.id, plan.revision)
                                                if (plan.planType == "SESSION_END") {
                                                    endedSessionId = app.container.restSessionManager.endActiveSessionAndReturnId().getOrNull()
                                                }
                                            }
                                        }
                                        stopAndDismiss(
                                            endedSessionId = endedSessionId,
                                            completedPlanId = activePlanId,
                                            completedToken = active.alarmToken,
                                            wasTest = active.isTest
                                        )
                                    }
                                }
                            }
                            key(stateKey) {
                                SlideToStopBar(
                                    promptLabel = if (payload.isEventWake) "滑动停止响铃（继续休息）" else "滑动停止闹钟",
                                    onSlideComplete = performStopAlarmAction,
                                    modifier = Modifier.semantics {
                                        customActions = listOf(
                                            CustomAccessibilityAction(label = "停止响铃") {
                                                performStopAlarmAction()
                                                true
                                            }
                                        )
                                    }
                                )
                            }

                            TextButton(
                                enabled = !actionInProgress,
                                onClick = performStopAlarmAction,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text(
                                    text = if (payload.isEventWake) "点此直接停止响铃" else "点此直接停止闹钟",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SubtleMist
                                )
                            }

                            if (payload.isEventWake && payload.planId != null) {
                                OutlinedButton(
                                    enabled = !actionInProgress,
                                    shape = RoundedCornerShape(14.dp),
                                    onClick = {
                                        val active = payloadState ?: payload
                                        val activePlanId = active.planId ?: return@OutlinedButton
                                        actionInProgress = true
                                        scope.launch {
                                            val plan = app.container.database.wakePlanDao().getPlanById(activePlanId)
                                            if (plan != null) {
                                                app.container.database.wakePlanDao().upsertPlan(plan.copy(state = "ACKNOWLEDGED"))
                                                app.container.alarmExecutionTracker.recordUserStopped(plan.id, plan.revision)
                                            }
                                            val endedSessionId = app.container.restSessionManager.endActiveSessionAndReturnId().getOrNull()
                                            stopAndDismiss(
                                                endedSessionId = endedSessionId,
                                                completedPlanId = null,
                                                completedToken = null,
                                                wasTest = false
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text("结束本次休息并查看枕边报", color = IosDarkOrange)
                                }
                            }

                            if (!payload.isTest && payload.planId != null) {
                                val nextSnoozeLabel = clockFmt.format(
                                    Date(minOf(snoozeTickMillis + 5 * 60_000L, payload.latestSafeMillis))
                                )
                                Button(
                                    enabled = canSnooze && !actionInProgress,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF2C2C2E),
                                        contentColor = Color.White,
                                        disabledContainerColor = Color(0xFF1C1C1E),
                                        disabledContentColor = SubtleMist
                                    ),
                                    onClick = {
                                        val active = payloadState ?: payload
                                        val activePlanId = active.planId ?: return@Button
                                        actionInProgress = true
                                        scope.launch {
                                            val now = System.currentTimeMillis()
                                            val requestedSnooze = now + 5 * 60_000L
                                            val clampedSnooze = minOf(requestedSnooze, active.latestSafeMillis)
                                            if (clampedSnooze <= now + 30_000L) {
                                                snoozeMessage = "已接近最晚安全时间，禁止继续稍后提醒"
                                                actionInProgress = false
                                                return@launch
                                            }
                                            val snoozeResult = app.container.outboxProcessor.scheduleSnooze(
                                                planId = activePlanId,
                                                snoozeTargetMillis = clampedSnooze
                                            )
                                            if (snoozeResult.isSuccess) {
                                                stopAndDismiss(
                                                    endedSessionId = null,
                                                    completedPlanId = activePlanId,
                                                    completedToken = active.alarmToken,
                                                    wasTest = false
                                                )
                                            } else {
                                                val err = snoozeResult.exceptionOrNull()?.message ?: "调度失败"
                                                snoozeMessage = "稍后提醒调度失败（$err），当前闹钟保持响铃，请直接停止或结束休息"
                                                actionInProgress = false
                                            }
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
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val app = applicationContext as? LetMeSleepApp
        val token = intent.getStringExtra(EXTRA_ALARM_TOKEN)
        val isStopped = token != null && token == AlarmRingingService.lastStoppedToken
        if (app == null || (!AlarmRingingService.isRinging && !app.container.alarmSoundPlayer.isPlaying.value)) {
            finish()
            return
        }
        if (isStopped) {
            if (payloadState == null) {
                finish()
            }
            return
        }
        setIntent(intent)
        val updated = parseRingingPayload(intent)
        payloadState = updated
        configureLockscreenTurnScreenOn()
        recordShownIfNeeded(app, updated)
    }

    private fun recordShownIfNeeded(app: LetMeSleepApp, payload: RingingPayload) {
        val planId = payload.planId ?: return
        CoroutineScope(Dispatchers.IO).launch {
            app.container.alarmExecutionTracker.recordRingingActivityShown(planId, payload.revision)
        }
    }

    internal fun parseRingingPayload(intent: Intent): RingingPayload = RingingPayload(
        alarmToken = intent.getStringExtra(EXTRA_ALARM_TOKEN),
        planId = intent.getStringExtra(EXTRA_PLAN_ID),
        planType = intent.getStringExtra(EXTRA_PLAN_TYPE),
        revision = intent.getIntExtra(EXTRA_REVISION, 0),
        title = intent.getStringExtra(EXTRA_TITLE) ?: "唤醒闹钟",
        reason = intent.getStringExtra(EXTRA_REASON) ?: "到达计划唤醒时间",
        latestSafeMillis = intent.getLongExtra(EXTRA_LATEST_SAFE_MILLIS, -1L),
        repeatCount = intent.getIntExtra(EXTRA_REPEAT_COUNT, 0),
        isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false),
        pendingCount = intent.getIntExtra(EXTRA_PENDING_COUNT, 0)
    )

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
        const val EXTRA_PLAN_TYPE = "extra_plan_type"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_REASON = "extra_reason"
        const val EXTRA_LATEST_SAFE_MILLIS = "extra_latest_safe_millis"
        const val EXTRA_REPEAT_COUNT = "extra_repeat_count"
        const val EXTRA_IS_TEST = "extra_is_test"
        const val EXTRA_REVISION = "extra_revision"
        const val EXTRA_ALARM_TOKEN = "extra_alarm_token"
        const val EXTRA_PENDING_COUNT = "extra_pending_count"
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
            fontSize = 84.sp,
            lineHeight = 88.sp,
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
    modifier: Modifier = Modifier,
    promptLabel: String = "滑动停止闹钟"
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thumbSizeDp = 56.dp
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
            .height(66.dp)
            .clip(RoundedCornerShape(33.dp))
            .background(Color(0xFF1C1C1E))
            .border(0.5.dp, HairlineBorder, RoundedCornerShape(33.dp))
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
                    .clip(RoundedCornerShape(28.dp))
                    .background(IosDarkOrange.copy(alpha = 0.25f))
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 64.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (completed) "已停止" else promptLabel,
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
                tint = LockscreenBlack,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}
