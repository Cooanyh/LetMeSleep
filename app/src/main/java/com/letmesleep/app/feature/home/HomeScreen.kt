package com.letmesleep.app.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.letmesleep.app.AppContainer
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.PrecisionSleepDial
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenDiagnostics: () -> Unit,
    onOpenBriefing: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val activeSession by container.database.restSessionDao().observeActiveSession().collectAsState(initial = null)
    val activePlans by container.database.wakePlanDao().observeActivePlans().collectAsState(initial = emptyList())
    val dndRuleStatus by container.dndController.ruleStatus.collectAsState()
    val aiStatus by container.aiProvider.status.collectAsState()
    val nlsConnected by container.listenerConnectionTracker.isConnected.collectAsState()

    var health by remember { mutableStateOf(container.permissionDiagnostics.inspect(dndRuleStatus, aiStatus)) }

    LaunchedEffect(activeSession, dndRuleStatus, aiStatus, nlsConnected) {
        health = container.permissionDiagnostics.inspect(dndRuleStatus, aiStatus)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                health = container.permissionDiagnostics.inspect(dndRuleStatus, aiStatus)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var selectedMode by remember { mutableStateOf(RestMode.NIGHT) }
    var selectedGuard by remember { mutableStateOf(GuardMode.SHADOW) }
    var nightWakeHour by remember { mutableIntStateOf(7) }
    var nightWakeMinute by remember { mutableIntStateOf(30) }
    var nightManualEnd by remember { mutableStateOf(false) }

    var napDurationMin by remember { mutableIntStateOf(30) }
    var showTimeSheet by remember { mutableStateOf(false) }
    var showNapSheet by remember { mutableStateOf(false) }
    var actionFeedback by remember { mutableStateOf("") }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeSession?.id) {
        while (activeSession != null) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val clockFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    if (showTimeSheet) {
        val pickerState = rememberTimePickerState(
            initialHour = nightWakeHour,
            initialMinute = nightWakeMinute,
            is24Hour = true
        )
        ModalBottomSheet(
            onDismissRequest = { showTimeSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.GroupedSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("设定起床时间", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(16.dp))
                TimePicker(state = pickerState)
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        onClick = {
                            nightManualEnd = true
                            showTimeSheet = false
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("改为自然醒", color = IosPalette.LabelSecondary)
                    }
                    Button(
                        onClick = {
                            nightWakeHour = pickerState.hour
                            nightWakeMinute = pickerState.minute
                            nightManualEnd = false
                            showTimeSheet = false
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("确定")
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }

    if (showNapSheet) {
        var customText by remember { mutableStateOf(napDurationMin.toString()) }
        ModalBottomSheet(
            onDismissRequest = { showNapSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.GroupedSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("选择小憩时长", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15, 20, 30).forEach { mins ->
                        Button(
                            onClick = {
                                napDurationMin = mins
                                showNapSheet = false
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (napDurationMin == mins) IosPalette.AccentBlue else IosPalette.ElevatedSurface
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("${mins} 分钟")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(45, 60, 90).forEach { mins ->
                        Button(
                            onClick = {
                                napDurationMin = mins
                                showNapSheet = false
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (napDurationMin == mins) IosPalette.AccentBlue else IosPalette.ElevatedSurface
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("${mins} 分钟")
                        }
                    }
                }
                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it.filter(Char::isDigit) },
                    label = { Text("自定义时长（分钟，1-360）") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Button(
                    onClick = {
                        napDurationMin = (customText.toIntOrNull() ?: napDurationMin).coerceIn(1, 360)
                        showNapSheet = false
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("确定")
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("我要睡觉", style = MaterialTheme.typography.headlineMedium, color = IosPalette.LabelPrimary)
                    Text("你负责休息，我负责留意世界", style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
                }
                CompactStatusBadge(
                    text = if (health.canStartRealGuard) "系统就绪" else "需授权(${health.blockingReasons.size})",
                    icon = if (health.canStartRealGuard) Icons.Default.CheckCircle else Icons.Default.Warning,
                    color = if (health.canStartRealGuard) IosPalette.Green else IosPalette.Amber,
                    onClick = onOpenDiagnostics
                )
            }
        }

        if (!health.canStartRealGuard || aiStatus != AiProviderStatus.CONNECTED) {
            item {
                IosGroupedSection(header = "快速配置指引") {
                    IosSettingsRow(
                        icon = Icons.Default.Shield,
                        iconTint = if (health.canStartRealGuard) IosPalette.Green else IosPalette.Amber,
                        title = "1. 系统能力与测试闹钟",
                        valueText = if (health.canStartRealGuard) "已就绪" else "去授权",
                        valueColor = if (health.canStartRealGuard) IosPalette.Green else IosPalette.AccentBlue,
                        showChevron = true,
                        onClick = onOpenDiagnostics
                    )
                    IosInsetDivider()
                    IosSettingsRow(
                        icon = Icons.Default.AutoAwesome,
                        iconTint = if (aiStatus == AiProviderStatus.CONNECTED) IosPalette.Green else IosPalette.AccentBlue,
                        title = "2. 配置 AI 与个人背景",
                        valueText = if (aiStatus == AiProviderStatus.CONNECTED) "已连接" else "去设置",
                        valueColor = if (aiStatus == AiProviderStatus.CONNECTED) IosPalette.Green else IosPalette.AccentBlue,
                        showChevron = true,
                        onClick = onOpenSettings
                    )
                }
            }
        }

        item {
            AnimatedContent(
                targetState = activeSession,
                transitionSpec = {
                    (fadeIn(tween(240)) + slideInVertically(spring(0.85f, 380f)) { it / 20 })
                        .togetherWith(fadeOut(tween(160)))
                },
                label = "session_state_switch"
            ) { session ->
                if (session != null) {
                    val isReal = session.guardMode == GuardMode.REAL.name
                    val endLabel = session.plannedEndAtMillis?.let { clockFmt.format(Date(it)) } ?: "自然醒"
                    val modeTitle = if (session.mode == RestMode.NIGHT.name) "夜间值守中" else "小憩值守中"
                    val plannedEnd = session.plannedEndAtMillis
                    val realProgress = if (plannedEnd != null && plannedEnd > session.startAtMillis) {
                        ((nowMillis - session.startAtMillis).toFloat() / (plannedEnd - session.startAtMillis).toFloat())
                            .coerceIn(0.05f, 1f)
                    } else {
                        1f
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            PrecisionSleepDial(
                                progress = realProgress,
                                primaryLabel = endLabel,
                                secondaryLabel = "$modeTitle · ${if (isReal) "真实值守" else "影子模式"}",
                                accentColor = if (isReal) IosPalette.Green else IosPalette.IceBlue,
                                interactive = false,
                                breathing = true
                            )
                        }

                        IosGroupedSection(header = "会话状态") {
                            IosSettingsRow(
                                icon = Icons.Default.Bedtime,
                                iconTint = IosPalette.AccentBlue,
                                title = "开始时间",
                                valueText = clockFmt.format(Date(session.startAtMillis))
                            )
                            IosInsetDivider()
                            IosSettingsRow(
                                icon = Icons.Default.Alarm,
                                iconTint = IosPalette.Amber,
                                title = "待执行唤醒计划",
                                valueText = "${activePlans.size} 个"
                            )
                            IosInsetDivider()
                            IosSettingsRow(
                                icon = Icons.Default.Shield,
                                iconTint = if (isReal) IosPalette.Green else IosPalette.LabelTertiary,
                                title = "应用自有勿扰规则",
                                valueText = dndRuleStatus.name
                            )
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    container.restSessionManager.endActiveSession()
                                    onOpenBriefing()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IosPalette.Red),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            Text("结束休息并生成简报", style = MaterialTheme.typography.labelLarge)
                        }

                        if (activePlans.isNotEmpty()) {
                            IosGroupedSection(header = "待唤醒计划") {
                                activePlans.forEachIndexed { idx, plan ->
                                    if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                                    IosSettingsRow(
                                        title = plan.title,
                                        subtitle = plan.reason,
                                        valueText = timeFmt.format(Date(plan.targetAtMillis)),
                                        valueColor = IosPalette.AccentBlue
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val dialProgress = if (selectedMode == RestMode.NIGHT) {
                        if (nightManualEnd) 1f else ((nightWakeHour * 60 + nightWakeMinute) % (12 * 60)) / (12f * 60f)
                    } else {
                        (napDurationMin.coerceIn(5, 90) / 90f)
                    }

                    val dialPrimary = if (selectedMode == RestMode.NIGHT) {
                        if (nightManualEnd) "自然醒" else "%02d:%02d".format(nightWakeHour, nightWakeMinute)
                    } else {
                        "${napDurationMin} 分钟"
                    }

                    val dialSecondary = if (selectedMode == RestMode.NIGHT) {
                        if (nightManualEnd) "点击设定起床时间" else "拖动刻度或点击微调"
                    } else {
                        "拖动表盘或点击自选时长"
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        IosSegmentedControl(
                            options = listOf("夜间睡眠", "短时小憩"),
                            selectedIndex = if (selectedMode == RestMode.NIGHT) 0 else 1,
                            onSelect = { idx ->
                                selectedMode = if (idx == 0) RestMode.NIGHT else RestMode.NAP
                            }
                        )

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            PrecisionSleepDial(
                                progress = dialProgress,
                                primaryLabel = dialPrimary,
                                secondaryLabel = dialSecondary,
                                tickCount = if (selectedMode == RestMode.NIGHT) 48 else 36,
                                accentColor = if (selectedMode == RestMode.NIGHT) IosPalette.AccentBlue else IosPalette.IceBlue,
                                interactive = true,
                                breathing = false,
                                onTapCenter = {
                                    if (selectedMode == RestMode.NIGHT) showTimeSheet = true else showNapSheet = true
                                },
                                onDragProgress = { p ->
                                    if (selectedMode == RestMode.NIGHT) {
                                        nightManualEnd = false
                                        val total15MinSteps = (p * 48).roundToInt().coerceIn(0, 47)
                                        val minsFromMidnight = total15MinSteps * 15
                                        nightWakeHour = (minsFromMidnight / 60) % 12
                                        if (nightWakeHour < 4) nightWakeHour += 12
                                        nightWakeMinute = minsFromMidnight % 60
                                    } else {
                                        val step5 = (p * 18).roundToInt().coerceIn(1, 18)
                                        napDurationMin = step5 * 5
                                    }
                                }
                            )
                        }

                        IosGroupedSection(
                            header = "值守配置",
                            footer = if (!health.canStartRealGuard) {
                                "真实值守需要通知访问、精确闹钟与勿扰策略权限；未就绪前仅开放影子模式，不自动静音。"
                            } else {
                                null
                            }
                        ) {
                            IosSettingsRow(
                                icon = if (selectedMode == RestMode.NIGHT) Icons.Default.Bedtime else Icons.Default.WbTwilight,
                                iconTint = IosPalette.AccentBlue,
                                title = if (selectedMode == RestMode.NIGHT) "结束方式" else "小憩时长",
                                valueText = dialPrimary,
                                showChevron = true,
                                onClick = {
                                    if (selectedMode == RestMode.NIGHT) showTimeSheet = true else showNapSheet = true
                                }
                            )
                            IosInsetDivider()
                            IosSettingsRow(
                                icon = if (selectedGuard == GuardMode.REAL) Icons.Default.Shield else Icons.Default.Visibility,
                                iconTint = if (selectedGuard == GuardMode.REAL) IosPalette.Green else IosPalette.Amber,
                                title = "真实值守 (DND + 响铃)",
                                subtitle = if (health.canStartRealGuard) "关闭则以影子模式仅记录模拟决策" else "权限未就绪，请先完成上方第1步授权",
                                trailing = {
                                    Switch(
                                        checked = selectedGuard == GuardMode.REAL,
                                        enabled = health.canStartRealGuard,
                                        onCheckedChange = { checked ->
                                            selectedGuard = if (checked) GuardMode.REAL else GuardMode.SHADOW
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = IosPalette.Green
                                        )
                                    )
                                }
                            )
                            IosInsetDivider()
                            IosSettingsRow(
                                icon = if (health.canStartRealGuard) Icons.Default.CheckCircle else Icons.Default.Lock,
                                iconTint = if (health.canStartRealGuard) IosPalette.Green else IosPalette.Amber,
                                title = "系统能力与权限诊断",
                                valueText = if (health.canStartRealGuard) "已就绪" else "还差 ${health.blockingReasons.size} 项",
                                valueColor = if (health.canStartRealGuard) IosPalette.Green else IosPalette.Amber,
                                showChevron = true,
                                onClick = onOpenDiagnostics
                            )
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    val plannedEnd = when (selectedMode) {
                                        RestMode.NIGHT -> if (nightManualEnd) null else nextOccurrenceMillis(nightWakeHour, nightWakeMinute)
                                        RestMode.NAP -> System.currentTimeMillis() + napDurationMin * 60_000L
                                    }
                                    val res = container.restSessionManager.startSession(
                                        mode = selectedMode,
                                        requestedGuardMode = selectedGuard,
                                        plannedEndAtMillis = plannedEnd
                                    )
                                    actionFeedback = res.fold(
                                        onSuccess = { "已启动${if (it.mode == "NIGHT") "夜间" else "小憩"}（${it.guardMode}）会话" },
                                        onFailure = { "启动失败: ${it.message}" }
                                    )
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IosPalette.AccentBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                        ) {
                            Text(
                                text = if (selectedGuard == GuardMode.REAL) "开始真实值守" else "开始影子值守",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }

        if (actionFeedback.isNotEmpty()) {
            item {
                CompactStatusBadge(
                    text = actionFeedback,
                    icon = Icons.Default.NotificationsActive,
                    color = IosPalette.IceBlue
                )
            }
        }
    }
}

private fun nextOccurrenceMillis(hour: Int, minute: Int): Long {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    if (!target.after(now)) {
        target.add(Calendar.DAY_OF_YEAR, 1)
    }
    return target.timeInMillis
}
