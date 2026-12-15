package com.letmesleep.app.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAlarm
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.letmesleep.app.AppContainer
import com.letmesleep.app.R
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.NocturnePrimaryButton
import com.letmesleep.app.ui.components.NocturneQuickChip
import com.letmesleep.app.ui.components.NocturneStaggerItem
import com.letmesleep.app.ui.components.PrecisionSleepDial
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val policies by remember(container) { container.database.sourcePolicyDao().observeAll() }.collectAsState(initial = emptyList())
    val activeSession by remember(container) { container.database.restSessionDao().observeActiveSession() }.collectAsState(initial = null)
    val activePlans by remember(container) { container.database.wakePlanDao().observeActivePlans() }.collectAsState(initial = emptyList())
    val sessionId = activeSession?.id
    val sessionMessages by remember(container, sessionId) {
        sessionId?.let { container.database.notificationDao().observeMessagesForSession(it) }
            ?: kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val dndRuleStatus by container.dndController.ruleStatus.collectAsState()
    val aiStatus by container.aiProvider.status.collectAsState()
    val nlsConnected by container.listenerConnectionTracker.isConnected.collectAsState()

    var health by remember { mutableStateOf(SystemHealthSnapshot.placeholder()) }

    LaunchedEffect(activeSession, dndRuleStatus, aiStatus, nlsConnected) {
        health = withContext(Dispatchers.IO) {
            container.permissionDiagnostics.inspect(dndRuleStatus, aiStatus)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    health = withContext(Dispatchers.IO) {
                        container.permissionDiagnostics.inspect(dndRuleStatus, aiStatus)
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var prefsHydrated by remember { mutableStateOf(false) }
    var selectedMode by remember { mutableStateOf(RestMode.NIGHT) }
    var selectedGuard by remember { mutableStateOf(GuardMode.SHADOW) }
    var nightWakeHour by remember { mutableIntStateOf(7) }
    var nightWakeMinute by remember { mutableIntStateOf(30) }
    var nightManualEnd by remember { mutableStateOf(false) }
    var napDurationMin by remember { mutableIntStateOf(30) }

    LaunchedEffect(settings) {
        if (!prefsHydrated) {
            selectedMode = runCatching { RestMode.valueOf(settings.lastRestMode) }.getOrDefault(RestMode.NIGHT)
            selectedGuard = runCatching { GuardMode.valueOf(settings.lastGuardMode) }.getOrDefault(GuardMode.SHADOW)
            nightWakeHour = settings.nightWakeHour
            nightWakeMinute = settings.nightWakeMinute
            nightManualEnd = settings.nightManualEnd
            napDurationMin = settings.napDurationMinutes
            prefsHydrated = true
        }
    }

    var showTimeSheet by remember { mutableStateOf(false) }
    var showNapSheet by remember { mutableStateOf(false) }
    var showWatchSheet by remember { mutableStateOf(false) }
    var showConfirmSheet by remember { mutableStateOf(false) }
    var actionFeedback by remember { mutableStateOf("") }

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeSession?.id) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(if (activeSession != null) 1000L else 30_000L)
        }
    }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val clockFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    fun persistPrefs() {
        scope.launch {
            container.settingsRepository.updateRestPreferences(
                nightWakeHour = nightWakeHour,
                nightWakeMinute = nightWakeMinute,
                nightManualEnd = nightManualEnd,
                napDurationMinutes = napDurationMin,
                lastRestMode = selectedMode.name,
                lastGuardMode = selectedGuard.name
            )
        }
    }

    if (showTimeSheet) {
        val pickerState = rememberTimePickerState(
            initialHour = nightWakeHour,
            initialMinute = nightWakeMinute,
            is24Hour = true
        )
        ModalBottomSheet(
            onDismissRequest = { showTimeSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("设定起床时间", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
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
                            persistPrefs()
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
                            persistPrefs()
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

    if (showConfirmSheet) {
        val enabledPolicies = policies.filter { it.enabled }
        val alwaysWakeCount = enabledPolicies.count { it.strategy == PolicyStrategy.ALWAYS_WAKE.name }
        val aiSmartCount = enabledPolicies.count {
            it.strategy in setOf(PolicyStrategy.SMART.name, PolicyStrategy.HIGH_ATTENTION.name, PolicyStrategy.LOW_ATTENTION.name)
        }
        val silenceCount = enabledPolicies.count { it.strategy == PolicyStrategy.NEVER_WAKE.name }
        val sensitivityLabel = when (settings.guardSensitivityPreset) {
            "CATCH_UP" -> "补觉模式（高门槛降噪）"
            "ON_CALL" -> "待命模式（低门槛保守介入）"
            else -> "均衡模式"
        }
        val plannedLabel = when (selectedMode) {
            RestMode.NIGHT -> if (nightManualEnd) "自然醒（最长保护12小时）" else "%02d:%02d".format(nightWakeHour, nightWakeMinute)
            RestMode.NAP -> "${napDurationMin} 分钟后"
        }
        ModalBottomSheet(
            onDismissRequest = { showConfirmSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "今晚由我为你值守 · 睡前确认",
                    style = MaterialTheme.typography.titleMedium,
                    color = IosPalette.LabelPrimary
                )
                IosGroupedSection {
                    IosSettingsRow(
                        title = "休息与值守",
                        valueText = "${UiFormatters.formatRestMode(selectedMode.name)} · ${UiFormatters.formatGuardMode(selectedGuard.name)}"
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(title = "预计起床", valueText = plannedLabel)
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(title = "灵敏度预设", valueText = sensitivityLabel, valueColor = IosPalette.IceBlue)
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "通知监听 / AI 服务",
                        valueText = "${if (health.notificationListenerState == ListenerConnectionState.CONNECTED) "监听正常" else "监听未连接"} · ${if (aiStatus == AiProviderStatus.CONNECTED) "AI已连接" else "本地兜底"}",
                        valueColor = if (health.notificationListenerState == ListenerConnectionState.CONNECTED) IosPalette.Green else IosPalette.Amber
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "规则覆盖",
                        valueText = "${alwaysWakeCount}必醒 · ${aiSmartCount}智能 · ${silenceCount}静默"
                    )
                    if (settings.watchIntentText.isNotBlank()) {
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(
                            title = "等待特定消息",
                            subtitle = settings.watchIntentText,
                            valueColor = IosPalette.Amber
                        )
                    }
                }
                Button(
                    onClick = {
                        showConfirmSheet = false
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
                                onSuccess = {
                                    "已启动${UiFormatters.formatRestMode(it.mode)}（${UiFormatters.formatGuardMode(it.guardMode)}）"
                                },
                                onFailure = { "启动失败: ${it.message}" }
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text(if (selectedGuard == GuardMode.REAL) "确认开始真实值守" else "确认开始影子值守")
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }

    if (showWatchSheet) {
        var watchDraft by remember(settings.watchIntentText) { mutableStateOf(settings.watchIntentText) }
        ModalBottomSheet(
            onDismissRequest = { showWatchSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("等待特定消息（可选）", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                Text(
                    "输入睡前最挂念的一件事，AI 和本地兜底都会优先关注并及时叫醒你。",
                    style = MaterialTheme.typography.bodySmall,
                    color = IosPalette.LabelSecondary
                )
                OutlinedTextField(
                    value = watchDraft,
                    onValueChange = { watchDraft = it },
                    label = { Text("例如：等老师通知明天是否到校") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                container.settingsRepository.updateWatchIntent("")
                                showWatchSheet = false
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("清空", color = IosPalette.LabelSecondary) }
                    Button(
                        onClick = {
                            scope.launch {
                                container.settingsRepository.updateWatchIntent(watchDraft)
                                showWatchSheet = false
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("保存") }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showNapSheet) {
        var customText by remember { mutableStateOf(napDurationMin.toString()) }
        ModalBottomSheet(
            onDismissRequest = { showNapSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("选择小憩时长", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(15, 20, 30).forEach { mins ->
                        Button(
                            onClick = {
                                napDurationMin = mins
                                showNapSheet = false
                                persistPrefs()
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
                                persistPrefs()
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
                        persistPrefs()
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

    val currentHour = remember(nowMillis) {
        Calendar.getInstance().apply { timeInMillis = nowMillis }.get(Calendar.HOUR_OF_DAY)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            NocturneStaggerItem(index = 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FloatingBrandAvatar(active = activeSession != null)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (activeSession != null) {
                                    "${UiFormatters.formatRestMode(activeSession!!.mode)}值守中"
                                } else {
                                    UiFormatters.greetingForHour(currentHour)
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                color = IosPalette.LabelPrimary
                            )
                            Text(
                                text = if (activeSession != null) "正在为你过滤干扰并评估紧急事件" else "你负责休息，我负责留意世界",
                                style = MaterialTheme.typography.bodySmall,
                                color = IosPalette.LabelSecondary
                            )
                        }
                    }
                    CompactStatusBadge(
                        text = if (health.canStartRealGuard) "系统就绪" else "需授权(${health.blockingReasons.size})",
                        icon = if (health.canStartRealGuard) Icons.Default.CheckCircle else Icons.Default.Warning,
                        color = if (health.canStartRealGuard) IosPalette.Green else IosPalette.Amber,
                        onClick = onOpenDiagnostics
                    )
                }
            }
        }

        if (activeSession == null && (!health.canStartRealGuard || aiStatus != AiProviderStatus.CONNECTED)) {
            item {
                NocturneGlassCard(cornerRadiusDp = 16) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!health.canStartRealGuard) {
                            CompactStatusBadge(
                                text = "1. 完成系统授权",
                                icon = Icons.Default.Shield,
                                color = IosPalette.Amber,
                                onClick = onOpenDiagnostics,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (aiStatus != AiProviderStatus.CONNECTED) {
                            CompactStatusBadge(
                                text = "2. 连接 AI 服务",
                                icon = Icons.Default.AutoAwesome,
                                color = IosPalette.IceBlue,
                                onClick = onOpenSettings,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        item {
            AnimatedContent(
                targetState = activeSession,
                transitionSpec = {
                    (fadeIn(tween(260)) + slideInVertically(spring(0.85f, 380f)) { it / 20 })
                        .togetherWith(fadeOut(tween(160)))
                },
                label = "session_state_switch"
            ) { session ->
                if (session != null) {
                    val isReal = session.guardMode == GuardMode.REAL.name
                    val endLabel = session.plannedEndAtMillis?.let { clockFmt.format(Date(it)) } ?: "自然醒"
                    val modeTitle = UiFormatters.formatRestMode(session.mode)
                    val guardLabel = UiFormatters.formatGuardMode(session.guardMode)
                    val plannedEnd = session.plannedEndAtMillis
                    val realProgress = if (plannedEnd != null && plannedEnd > session.startAtMillis) {
                        ((nowMillis - session.startAtMillis).toFloat() / (plannedEnd - session.startAtMillis).toFloat())
                            .coerceIn(0.05f, 1f)
                    } else {
                        1f
                    }
                    val elapsedClock = UiFormatters.formatElapsedClock(nowMillis - session.startAtMillis)

                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            PrecisionSleepDial(
                                progress = realProgress,
                                primaryLabel = endLabel,
                                secondaryLabel = "$modeTitle · $guardLabel",
                                badgeText = "已守护 $elapsedClock",
                                accentColor = if (isReal) IosPalette.Green else IosPalette.IceBlue,
                                interactive = false,
                                breathing = true
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SessionMetricCard(
                                label = "已守护",
                                value = UiFormatters.formatDurationChinese(nowMillis - session.startAtMillis),
                                accent = IosPalette.IceBlue,
                                modifier = Modifier.weight(1f)
                            )
                            SessionMetricCard(
                                label = "捕获消息",
                                value = "${sessionMessages.size} 条",
                                accent = IosPalette.AccentBlue,
                                modifier = Modifier.weight(1f)
                            )
                            SessionMetricCard(
                                label = "待唤醒",
                                value = "${activePlans.size} 个",
                                accent = if (activePlans.isNotEmpty()) IosPalette.Amber else IosPalette.Green,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (session.plannedEndAtMillis != null) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val res = container.restSessionManager.extendActiveSession(10)
                                        actionFeedback = res.fold(
                                            onSuccess = {
                                                val nextEnd = it.plannedEndAtMillis?.let { ms -> clockFmt.format(Date(ms)) } ?: ""
                                                "已延长 10 分钟，新结束时间 $nextEnd"
                                            },
                                            onFailure = { "延长失败: ${it.message}" }
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(0.75.dp, IosPalette.IceBlue.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AddAlarm,
                                    contentDescription = null,
                                    tint = IosPalette.IceBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "  延长休息 10 分钟",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = IosPalette.IceBlue
                                )
                            }
                        }

                        IosGroupedSection(header = "值守详情") {
                            IosSettingsRow(
                                icon = Icons.Default.Bedtime,
                                iconTint = IosPalette.AccentBlue,
                                title = "开始时间",
                                valueText = clockFmt.format(Date(session.startAtMillis))
                            )
                            IosInsetDivider()
                            IosSettingsRow(
                                icon = Icons.Default.Shield,
                                iconTint = if (isReal) IosPalette.Green else IosPalette.LabelTertiary,
                                title = "应用自有勿扰规则",
                                valueText = UiFormatters.formatDndRuleStatus(dndRuleStatus.name),
                                valueColor = if (isReal) IosPalette.Green else IosPalette.LabelSecondary
                            )
                            IosInsetDivider()
                            IosSettingsRow(
                                icon = Icons.Default.Alarm,
                                iconTint = IosPalette.Amber,
                                title = "会话状态",
                                valueText = UiFormatters.formatSessionState(session.state),
                                valueColor = if (session.state == "DEGRADED") IosPalette.Red else IosPalette.Green
                            )
                        }

                        NocturnePrimaryButton(
                            text = "结束休息并生成简报",
                            accentColor = IosPalette.Red,
                            secondaryColor = Color(0xFFD9385A),
                            onClick = {
                                scope.launch {
                                    container.restSessionManager.endActiveSession()
                                    onOpenBriefing()
                                }
                            }
                        )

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
                        if (nightManualEnd) "点击设定固定起床时间" else "拖动刻度或点击微调"
                    } else {
                        "拖动表盘或点击自选时长"
                    }

                    val dialBadge = if (selectedMode == RestMode.NIGHT) {
                        if (nightManualEnd) {
                            "最长安全保护 12小时"
                        } else {
                            val targetMillis = nextOccurrenceMillis(nightWakeHour, nightWakeMinute)
                            "预计睡 ${UiFormatters.formatDurationChinese(targetMillis - nowMillis)}"
                        }
                    } else {
                        val wakeAt = nowMillis + napDurationMin * 60_000L
                        "预计 ${clockFmt.format(Date(wakeAt))} 唤醒"
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        IosSegmentedControl(
                            options = listOf("夜间睡眠", "短时小憩"),
                            selectedIndex = if (selectedMode == RestMode.NIGHT) 0 else 1,
                            onSelect = { idx ->
                                selectedMode = if (idx == 0) RestMode.NIGHT else RestMode.NAP
                                persistPrefs()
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
                                badgeText = dialBadge,
                                cardinalLabels = if (selectedMode == RestMode.NIGHT) {
                                    listOf("12", "3", "6", "9")
                                } else {
                                    listOf("90", "20", "45", "70")
                                },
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
                                },
                                onDragFinished = { persistPrefs() }
                            )
                        }

                        if (selectedMode == RestMode.NIGHT) {
                            val nightPresets = listOf(
                                Triple("06:30", 6, 30),
                                Triple("07:00", 7, 0),
                                Triple("07:30", 7, 30),
                                Triple("08:00", 8, 0)
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) {
                                items(nightPresets) { (label, h, m) ->
                                    val isSelected = !nightManualEnd && nightWakeHour == h && nightWakeMinute == m
                                    NocturneQuickChip(
                                        label = label,
                                        selected = isSelected,
                                        onClick = {
                                            nightManualEnd = false
                                            nightWakeHour = h
                                            nightWakeMinute = m
                                            persistPrefs()
                                        }
                                    )
                                }
                                item {
                                    NocturneQuickChip(
                                        label = "自然醒",
                                        selected = nightManualEnd,
                                        accentColor = IosPalette.AuroraViolet,
                                        onClick = {
                                            nightManualEnd = true
                                            persistPrefs()
                                        }
                                    )
                                }
                            }
                        } else {
                            val napPresets = listOf(15, 20, 30, 45, 60, 90)
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp)
                            ) {
                                items(napPresets) { mins ->
                                    NocturneQuickChip(
                                        label = "${mins}分钟",
                                        selected = napDurationMin == mins,
                                        accentColor = IosPalette.IceBlue,
                                        onClick = {
                                            napDurationMin = mins
                                            persistPrefs()
                                        }
                                    )
                                }
                            }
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
                                subtitle = if (health.canStartRealGuard) "关闭则以影子模式仅记录模拟决策" else "权限未就绪，请先完成系统授权",
                                trailing = {
                                    Switch(
                                        checked = selectedGuard == GuardMode.REAL,
                                        enabled = health.canStartRealGuard,
                                        onCheckedChange = { checked ->
                                            selectedGuard = if (checked) GuardMode.REAL else GuardMode.SHADOW
                                            persistPrefs()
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
                            IosInsetDivider()
                            IosSettingsRow(
                                icon = Icons.Default.AutoAwesome,
                                iconTint = if (settings.watchIntentText.isNotBlank()) IosPalette.Amber else IosPalette.LabelTertiary,
                                title = "等待特定消息",
                                subtitle = settings.watchIntentText.ifBlank { "可选：输入睡前挂念的通知或事项" },
                                valueText = if (settings.watchIntentText.isNotBlank()) "已设置" else "未设置",
                                valueColor = if (settings.watchIntentText.isNotBlank()) IosPalette.Amber else IosPalette.LabelSecondary,
                                showChevron = true,
                                onClick = { showWatchSheet = true }
                            )
                            IosInsetDivider()
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("值守灵敏度模式", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val presets = listOf(
                                        "BALANCED" to "均衡",
                                        "CATCH_UP" to "补觉(少打扰)",
                                        "ON_CALL" to "待命(高敏感)"
                                    )
                                    items(presets) { (key, label) ->
                                        NocturneQuickChip(
                                            label = label,
                                            selected = settings.guardSensitivityPreset == key,
                                            accentColor = IosPalette.IceBlue,
                                            onClick = {
                                                scope.launch { container.settingsRepository.updateGuardSensitivity(key) }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        val isRealSelected = selectedGuard == GuardMode.REAL
                        NocturnePrimaryButton(
                            text = if (isRealSelected) "开始真实值守" else "开始影子值守",
                            icon = if (isRealSelected) Icons.Default.Shield else Icons.Default.Bedtime,
                            accentColor = if (isRealSelected) IosPalette.EmeraldGuard else IosPalette.AccentBlue,
                            secondaryColor = if (isRealSelected) IosPalette.IceBlue else IosPalette.AuroraIndigo,
                            onClick = { showConfirmSheet = true }
                        )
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

@Composable
private fun FloatingBrandAvatar(active: Boolean) {
    val floatYState = if (active) {
        val floatTransition = rememberInfiniteTransition(label = "cat_float")
        floatTransition.animateFloat(
            initialValue = -2.5f,
            targetValue = 2.5f,
            animationSpec = infiniteRepeatable(
                animation = tween(2600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "cat_float_y"
        )
    } else {
        null
    }
    Image(
        painter = painterResource(id = R.drawable.brand_cat_moon),
        contentDescription = "我要睡觉品牌图标",
        modifier = Modifier
            .size(44.dp)
            .graphicsLayer {
                if (floatYState != null) {
                    translationY = floatYState.value.dp.toPx()
                }
            }
            .clip(RoundedCornerShape(12.dp))
            .border(
                0.75.dp,
                IosPalette.MoonlightGold.copy(alpha = 0.45f),
                RoundedCornerShape(12.dp)
            )
    )
}

@Composable
private fun SessionMetricCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    NocturneGlassCard(
        cornerRadiusDp = 16,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = IosPalette.LabelSecondary
            )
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
