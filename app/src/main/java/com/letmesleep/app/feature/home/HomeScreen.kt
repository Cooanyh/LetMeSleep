package com.letmesleep.app.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAlarm
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.letmesleep.app.AppContainer
import com.letmesleep.app.R
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.session.PreSleepCheckItem
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.DndCallAllowMode
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.ui.components.AppleActiveGuardCard
import com.letmesleep.app.ui.components.AppleHealthSleepCard
import com.letmesleep.app.ui.components.IosCard
import com.letmesleep.app.ui.components.IosDurationWheelPickerSheet
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosLargeNavBar
import com.letmesleep.app.ui.components.IosPrimaryButton
import com.letmesleep.app.ui.components.IosSecondaryButton
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosSheetHeader
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.components.IosSwitch
import com.letmesleep.app.ui.components.IosTimeWheelPickerSheet
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenDiagnostics: () -> Unit,
    onOpenBriefing: (String?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val settingsState by container.settingsRepository.settings.collectAsState(initial = null)
    val settings = settingsState ?: AppSettings()
    val activeSession by remember(container) {
        container.database.restSessionDao().observeActiveSession()
    }.collectAsState(initial = null)
    val sessionId = activeSession?.id
    val sessionMessages by remember(container, sessionId) {
        sessionId?.let { container.database.notificationDao().observeMessagesForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val sessionEvents by remember(container, sessionId) {
        sessionId?.let { container.database.eventDao().observeEventsForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val sessionDecisions by remember(container, sessionId) {
        sessionId?.let { container.database.eventDao().observeDecisionsForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val sessionPlans by remember(container, sessionId) {
        sessionId?.let { container.database.wakePlanDao().observePlansForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val sessionGaps by remember(container, sessionId) {
        sessionId?.let { container.database.coverageGapDao().observeForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val conversations by remember(container) {
        container.database.notificationDao().observeConversations()
    }.collectAsState(initial = emptyList())
    val allFollowUps by remember(container) {
        container.database.persistentFollowUpDao().observeAll()
    }.collectAsState(initial = emptyList())
    val activeFollowUps = remember(allFollowUps) {
        allFollowUps.filter { it.status == "ACTIVE" }
    }
    val queueState by container.messageAnalysisDispatcher.queueState.collectAsState()
    val lastCapturedAtMillis by container.listenerConnectionTracker.lastCapturedAtMillis.collectAsState()
    val dndRuleStatus by container.dndController.ruleStatus.collectAsState()
    val aiStatus by container.aiProvider.status.collectAsState()
    val nlsConnected by container.listenerConnectionTracker.isConnected.collectAsState()

    var health by remember { mutableStateOf(SystemHealthSnapshot.placeholder()) }
    LaunchedEffect(activeSession, dndRuleStatus, aiStatus, nlsConnected, settings) {
        health = withContext(Dispatchers.IO) {
            container.permissionDiagnostics.inspectAndSyncVerification(
                settingsRepository = container.settingsRepository,
                settings = settings,
                appOwnedDndRuleStatus = dndRuleStatus,
                aiProviderStatus = aiStatus
            )
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch {
                    val freshSettings = withContext(Dispatchers.IO) {
                        container.settingsRepository.settings.first()
                    }
                    health = withContext(Dispatchers.IO) {
                        container.permissionDiagnostics.inspectAndSyncVerification(
                            settingsRepository = container.settingsRepository,
                            settings = freshSettings,
                            appOwnedDndRuleStatus = container.dndController.ruleStatus.value,
                            aiProviderStatus = container.aiProvider.status.value
                        )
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

    LaunchedEffect(settingsState) {
        val loaded = settingsState ?: return@LaunchedEffect
        if (!prefsHydrated) {
            selectedMode = runCatching { RestMode.valueOf(loaded.lastRestMode) }.getOrDefault(RestMode.NIGHT)
            selectedGuard = runCatching { GuardMode.valueOf(loaded.lastGuardMode) }.getOrDefault(GuardMode.SHADOW)
            nightWakeHour = loaded.nightWakeHour
            nightWakeMinute = loaded.nightWakeMinute
            nightManualEnd = loaded.nightManualEnd
            napDurationMin = loaded.napDurationMinutes.coerceIn(5, 90)
            prefsHydrated = true
        }
    }

    var showTimeWheel by remember { mutableStateOf(false) }
    var showNapWheel by remember { mutableStateOf(false) }
    var showPreSleepSheet by remember { mutableStateOf(false) }
    var showConfirmSheet by remember { mutableStateOf(false) }
    var showLiveDetailSheet by remember { mutableStateOf(false) }
    var showSensitivityMenu by remember { mutableStateOf(false) }
    var showConfirmEndDialog by remember { mutableStateOf(false) }
    var confirmedPreSleepItems by remember { mutableStateOf<List<PreSleepCheckItem>>(emptyList()) }
    var actionFeedback by remember { mutableStateOf("") }
    var actionFeedbackIsError by remember { mutableStateOf(false) }

    var nowTickMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowTickMillis = System.currentTimeMillis()
            delay(15_000L)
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

    if (showTimeWheel) {
        IosTimeWheelPickerSheet(
            title = "设定起床时间",
            initialHour = nightWakeHour,
            initialMinute = nightWakeMinute,
            showNaturalWakeOption = true,
            onSelectNaturalWake = {
                nightManualEnd = true
                showTimeWheel = false
                persistPrefs()
            },
            onConfirm = { h, m ->
                nightWakeHour = h
                nightWakeMinute = m
                nightManualEnd = false
                showTimeWheel = false
                persistPrefs()
            },
            onDismiss = { showTimeWheel = false }
        )
    }

    if (showNapWheel) {
        IosDurationWheelPickerSheet(
            title = "选择小憩时长",
            initialMinutes = napDurationMin,
            onConfirm = { mins ->
                napDurationMin = mins
                showNapWheel = false
                persistPrefs()
            },
            onDismiss = { showNapWheel = false }
        )
    }

    if (showPreSleepSheet) {
        val previewPlannedEnd = when (selectedMode) {
            RestMode.NIGHT -> if (nightManualEnd) null else nextOccurrenceMillis(nightWakeHour, nightWakeMinute)
            RestMode.NAP -> System.currentTimeMillis() + napDurationMin * 60_000L
        }
        UnifiedPreSleepSheet(
            container = container,
            settings = settings,
            plannedEndAtMillis = previewPlannedEnd,
            selectedMode = selectedMode,
            allFollowUps = allFollowUps,
            initialSelectedIds = confirmedPreSleepItems.map { it.itemId }.toSet(),
            onConfirmSelection = { chosen ->
                confirmedPreSleepItems = chosen
                showPreSleepSheet = false
            },
            onDismiss = { showPreSleepSheet = false }
        )
    }

    if (showConfirmSheet) {
        val plannedLabel = when (selectedMode) {
            RestMode.NIGHT -> if (nightManualEnd) "自然醒（12h保护）" else "%02d:%02d".format(nightWakeHour, nightWakeMinute)
            RestMode.NAP -> "${napDurationMin} 分钟后"
        }
        val sensitivityShort = when (settings.guardSensitivityPreset) {
            "CATCH_UP" -> "补觉"
            "ON_CALL" -> "待命"
            else -> "均衡"
        }
        ModalBottomSheet(
            onDismissRequest = { showConfirmSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.elevatedBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                IosSheetHeader(
                    title = "确认开始值守",
                    onCancel = { showConfirmSheet = false }
                )
                val effectiveGuard = if (health.canStartRealGuard) selectedGuard else GuardMode.SHADOW
                IosGroupedSection {
                    IosSettingsRow(
                        title = "休息与唤醒",
                        valueText = "${UiFormatters.formatRestMode(selectedMode.name)} · $plannedLabel"
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "模式与灵敏度",
                        valueText = "${UiFormatters.formatGuardMode(effectiveGuard.name)} · $sensitivityShort",
                        valueColor = if (effectiveGuard == GuardMode.REAL) colors.green else colors.orange
                    )
                    if (effectiveGuard == GuardMode.REAL) {
                        IosInsetDivider(startPaddingDp = 16)
                        val callMode = DndCallAllowMode.fromName(settings.dndCallAllowMode)
                        IosSettingsRow(
                            title = "勿扰来电放行",
                            valueText = callMode.label,
                            valueColor = if (callMode == DndCallAllowMode.NONE) colors.orange else colors.green
                        )
                    }
                    if (settings.watchIntentText.isNotBlank() || confirmedPreSleepItems.isNotEmpty()) {
                        IosInsetDivider(startPaddingDp = 16)
                        val note = buildList {
                            if (settings.watchIntentText.isNotBlank()) add("已交代特定消息")
                            if (confirmedPreSleepItems.isNotEmpty()) add("带入 ${confirmedPreSleepItems.size} 项检查")
                        }.joinToString(" · ")
                        IosSettingsRow(
                            title = "睡前附加",
                            valueText = note,
                            valueColor = colors.accentBlue
                        )
                    }
                }
                IosPrimaryButton(
                    text = if (effectiveGuard == GuardMode.REAL) "立即开始真实值守" else "开始影子模式试运行",
                    color = if (effectiveGuard == GuardMode.REAL) colors.green else colors.accentBlue,
                    onClick = {
                        showConfirmSheet = false
                        val pendingConfirmed = confirmedPreSleepItems
                        scope.launch {
                            val plannedEnd = when (selectedMode) {
                                RestMode.NIGHT -> if (nightManualEnd) null else nextOccurrenceMillis(nightWakeHour, nightWakeMinute)
                                RestMode.NAP -> System.currentTimeMillis() + napDurationMin * 60_000L
                            }
                            val res = container.restSessionManager.startSession(
                                mode = selectedMode,
                                requestedGuardMode = effectiveGuard,
                                plannedEndAtMillis = plannedEnd
                            )
                            res.onSuccess { startedSession ->
                                if (pendingConfirmed.isNotEmpty()) {
                                    val wakeCfg = if (selectedMode == RestMode.NIGHT) {
                                        WakeCalculationConfig(settings.nightPrepMinutes, settings.nightBufferMinutes, settings.attentionWindowMinutes)
                                    } else {
                                        WakeCalculationConfig(settings.napPrepMinutes, settings.napBufferMinutes, settings.attentionWindowMinutes)
                                    }
                                    container.preSleepCheckRepository.applyConfirmedItemsToSession(
                                        session = startedSession,
                                        confirmedItems = pendingConfirmed,
                                        wakeConfig = wakeCfg,
                                        restSessionManager = container.restSessionManager
                                    )
                                    confirmedPreSleepItems = emptyList()
                                }
                            }
                            actionFeedbackIsError = res.isFailure
                            actionFeedback = res.fold(
                                onSuccess = { "" },
                                onFailure = { "启动失败: ${it.message}" }
                            )
                        }
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showLiveDetailSheet && activeSession != null) {
        val sess = activeSession!!
        val convAppMap = remember(conversations) { conversations.associate { it.id to it.app } }
        val wechatCount = remember(sessionMessages, convAppMap) {
            sessionMessages.count { convAppMap[it.conversationId] == "WECHAT" }
        }
        val qqCount = remember(sessionMessages, convAppMap) {
            sessionMessages.count { convAppMap[it.conversationId] == "QQ" }
        }
        val activeEventCount = remember(sessionEvents) {
            sessionEvents.count { it.status in setOf("OPEN", "UPDATED") }
        }
        val analyzedCount = remember(sessionDecisions) {
            sessionDecisions.map { it.eventId }.distinct().size
        }
        val fallbackCount = remember(sessionDecisions, sess.aiFallbackCount) {
            maxOf(sess.aiFallbackCount, sessionDecisions.count { it.validationStatus.contains("FALLBACK") })
        }
        val activeSessionPlans = remember(sessionPlans) {
            sessionPlans.filter { it.state in setOf("PENDING", "SCHEDULED") }
        }
        val isReal = sess.guardMode == GuardMode.REAL.name

        ModalBottomSheet(
            onDismissRequest = { showLiveDetailSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.elevatedBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                IosSheetHeader(
                    title = "值守实况详情",
                    cancelText = "关闭",
                    onCancel = { showLiveDetailSheet = false }
                )

                IosGroupedSection(
                    footer = if (wechatCount == 0 || qqCount == 0) "提示：0 条记录时仍需确认对应应用系统通知已开启。" else null
                ) {
                    IosSettingsRow(
                        title = "通知监听",
                        valueText = if (nlsConnected) "已连接" else "未连接",
                        valueColor = if (nlsConnected) colors.green else colors.red
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "消息捕获",
                        valueText = "微信 $wechatCount · QQ $qqCount · 共 ${sessionMessages.size}",
                        subtitle = lastCapturedAtMillis?.let { "最近捕获 ${timeFmt.format(Date(it))}" }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "AI 与分析队列",
                        valueText = when {
                            queueState.queueSaturated -> "积压排队中"
                            aiStatus == AiProviderStatus.CONNECTED -> "已连接"
                            aiStatus == AiProviderStatus.NOT_CONFIGURED -> "本地兜底"
                            else -> "异常降级"
                        },
                        subtitle = "已分析 $analyzedCount 事件 · 待处理 ${queueState.pendingCount + queueState.runningCount} · 降级 ${queueState.failedCount + fallbackCount}"
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "应用自有勿扰",
                        valueText = UiFormatters.formatDndRuleStatus(dndRuleStatus.name),
                        valueColor = if (isReal) colors.green else colors.labelSecondary
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "会话状态",
                        valueText = UiFormatters.formatSessionState(sess.state),
                        valueColor = if (sess.state == "DEGRADED") colors.red else colors.green
                    )
                    if (!sess.watchIntentSnapshot.isNullOrBlank()) {
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(
                            title = "睡前交代",
                            subtitle = sess.watchIntentSnapshot,
                            valueText = if (sess.watchIntentOneTime) "仅本次" else "常驻"
                        )
                    }
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "采集缺口",
                        valueText = if (sessionGaps.isEmpty()) "无缺口" else "${sessionGaps.size} 条缺口",
                        valueColor = if (sessionGaps.isEmpty()) colors.green else colors.orange
                    )
                }

                if (activeSessionPlans.isNotEmpty()) {
                    IosGroupedSection(header = "待唤醒计划") {
                        activeSessionPlans.forEachIndexed { idx, plan ->
                            if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = plan.title,
                                subtitle = plan.reason,
                                valueText = timeFmt.format(Date(plan.targetAtMillis)),
                                valueColor = colors.accentBlue
                            )
                        }
                    }
                } else {
                    IosGroupedSection {
                        IosSettingsRow(
                            title = "待唤醒计划",
                            valueText = "暂无（持续留意 $activeEventCount 项）"
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
        IosLargeNavBar(
                title = when (activeSession?.state) {
                    "DEGRADED" -> "值守已降级"
                    "RECOVERING" -> "值守恢复中"
                    null -> "睡眠"
                    else -> "守护中"
                },
                leading = {
                    Image(
                        painter = painterResource(id = R.drawable.brand_cat_moon),
                        contentDescription = "我要睡觉",
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                    )
                },
                trailing = {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.secondaryGroupedBackground)
                            .clickable(onClick = onOpenDiagnostics),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (health.canStartRealGuard) Icons.Default.GppGood else Icons.Default.GppMaybe,
                            contentDescription = "系统诊断",
                            tint = if (health.canStartRealGuard) colors.green else colors.orange,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )
        }

        if (activeSession == null && !health.canStartRealGuard) {
            item {
                IosGroupedSection {
                    IosSettingsRow(
                        icon = Icons.Default.Shield,
                        iconTint = colors.orange,
                        title = if (health.permissionsReady) "真机响铃待核验" else "系统权限未完备",
                        valueText = if (health.permissionsReady) "去核验" else "差 ${health.blockingReasons.size} 项",
                        valueColor = colors.orange,
                        showChevron = true,
                        onClick = onOpenDiagnostics
                    )
                }
            }
        }

        item {
            AnimatedContent(
                targetState = activeSession,
                transitionSpec = {
                    (fadeIn() + slideInVertically { it / 24 }).togetherWith(fadeOut())
                },
                label = "home_session_switch"
            ) { session ->
                if (session != null) {
                    ActiveGuardBody(
                        session = session,
                        conversations = conversations,
                        sessionMessages = sessionMessages,
                        sessionEvents = sessionEvents,
                        sessionPlans = sessionPlans,
                        nlsConnected = nlsConnected,
                        onOpenLiveDetail = { showLiveDetailSheet = true },
                        onOpenDiagnostics = onOpenDiagnostics,
                        onExtend10Min = {
                            scope.launch {
                                val res = container.restSessionManager.extendActiveSession(10)
                                actionFeedbackIsError = res.isFailure
                                actionFeedback = res.fold(
                                    onSuccess = {
                                        val nextEnd = it.plannedEndAtMillis?.let { ms -> clockFmt.format(Date(ms)) } ?: ""
                                        "已延后至 $nextEnd"
                                    },
                                    onFailure = { "延后失败: ${it.message}" }
                                )
                            }
                        },
                        onEndSession = { showConfirmEndDialog = true }
                    )
                } else {
                    val isNight = selectedMode == RestMode.NIGHT
                    val wakeLabel = if (isNight) {
                        if (nightManualEnd) "自然醒" else "%02d:%02d".format(nightWakeHour, nightWakeMinute)
                    } else {
                        "${napDurationMin} 分钟"
                    }
                    val durationBadge = if (isNight) {
                        if (nightManualEnd) {
                            "12h 安全守护"
                        } else {
                            val targetMillis = nextOccurrenceMillis(nightWakeHour, nightWakeMinute)
                            "睡 ${UiFormatters.formatDurationChinese(targetMillis - nowTickMillis)}"
                        }
                    } else {
                        val wakeAt = nowTickMillis + napDurationMin * 60_000L
                        "预计 ${clockFmt.format(Date(wakeAt))} 唤醒"
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        IosSegmentedControl(
                            options = listOf("夜间睡眠", "短时小憩"),
                            selectedIndex = if (isNight) 0 else 1,
                            onSelect = { idx ->
                                selectedMode = if (idx == 0) RestMode.NIGHT else RestMode.NAP
                                persistPrefs()
                            }
                        )

                        AppleHealthSleepCard(
                            isNightMode = isNight,
                            bedtimeClock = clockFmt.format(Date(nowTickMillis)),
                            wakePrimaryLabel = wakeLabel,
                            durationBadge = durationBadge,
                            isNaturalWake = nightManualEnd,
                            nightWakeHour = nightWakeHour,
                            nightWakeMinute = nightWakeMinute,
                            napDurationMin = napDurationMin,
                            onTapTimeReadout = {
                                if (isNight) showTimeWheel = true else showNapWheel = true
                            },
                            onDragNightMinutes = { from4Am ->
                                nightManualEnd = false
                                val totalMins = (4 * 60 + from4Am) % (24 * 60)
                                nightWakeHour = totalMins / 60
                                nightWakeMinute = totalMins % 60
                            },
                            onSelectNightPreset = { h, m, natural ->
                                nightWakeHour = h
                                nightWakeMinute = m
                                nightManualEnd = natural
                                persistPrefs()
                            },
                            onDragNapMinutes = { mins ->
                                napDurationMin = mins
                            },
                            onSelectNapPreset = { mins ->
                                napDurationMin = mins
                                persistPrefs()
                            },
                            onDragFinished = { persistPrefs() }
                        )

                        val sensitivityText = when (settings.guardSensitivityPreset) {
                            "CATCH_UP" -> "补觉"
                            "ON_CALL" -> "待命"
                            else -> "均衡"
                        }
                        val preSleepSummary = buildList {
                            if (settings.watchIntentText.isNotBlank()) add("已交代")
                            if (confirmedPreSleepItems.isNotEmpty()) add("带入 ${confirmedPreSleepItems.size} 项")
                            else if (activeFollowUps.isNotEmpty()) add("${activeFollowUps.size} 项待核")
                        }.joinToString(" · ").ifBlank { "可选" }

                        val effectiveGuard = if (health.canStartRealGuard) selectedGuard else GuardMode.SHADOW
                        val isRealSelected = effectiveGuard == GuardMode.REAL
                        IosGroupedSection(
                            footer = if (!health.canStartRealGuard) "系统权限/核验未完成前仅开放影子模式，不自动开启勿扰与响铃。" else null
                        ) {
                            IosSettingsRow(
                                icon = Icons.Default.Shield,
                                iconTint = if (isRealSelected) colors.green else colors.labelSecondary,
                                title = "真实值守",
                                titleTooltip = "开启：接管应用勿扰静音普通消息并允许紧急响铃（来电默认放行，可在「设置 → 勿扰来电放行」自定义）；关闭：影子模式仅本地模拟记录。",
                                trailing = {
                                    IosSwitch(
                                        checked = isRealSelected,
                                        enabled = health.canStartRealGuard,
                                        onCheckedChange = { checked ->
                                            selectedGuard = if (checked) GuardMode.REAL else GuardMode.SHADOW
                                            persistPrefs()
                                        }
                                    )
                                }
                            )
                            IosInsetDivider()
                            Box {
                                IosSettingsRow(
                                    icon = Icons.Default.Tune,
                                    iconTint = colors.sleepIndigo,
                                    title = "唤醒灵敏度",
                                    titleTooltip = "均衡：默认标准；补觉：提高唤醒门槛少打扰；待命：低门槛保守提醒。",
                                    valueText = "$sensitivityText ▾",
                                    valueColor = colors.accentBlue,
                                    onClick = { showSensitivityMenu = true }
                                )
                                DropdownMenu(
                                    expanded = showSensitivityMenu,
                                    onDismissRequest = { showSensitivityMenu = false },
                                    containerColor = colors.elevatedBackground
                                ) {
                                    listOf(
                                        "BALANCED" to "均衡（推荐）",
                                        "CATCH_UP" to "补觉（减少打扰）",
                                        "ON_CALL" to "待命（高敏感保守）"
                                    ).forEach { (key, label) ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = label,
                                                    color = if (settings.guardSensitivityPreset == key) colors.accentBlue else colors.labelPrimary
                                                )
                                            },
                                            onClick = {
                                                showSensitivityMenu = false
                                                scope.launch { container.settingsRepository.updateGuardSensitivity(key) }
                                            }
                                        )
                                    }
                                }
                            }
                            IosInsetDivider()
                            IosSettingsRow(
                                icon = Icons.Default.NotificationsActive,
                                iconTint = colors.orange,
                                title = "睡前交代与检查",
                                titleTooltip = "记录今晚最挂念的等待事项，或检查近期未处理消息并带入本次值守。",
                                valueText = preSleepSummary,
                                valueColor = if (preSleepSummary == "可选") colors.labelSecondary else colors.accentBlue,
                                showChevron = true,
                                onClick = { showPreSleepSheet = true }
                            )
                        }

                        IosPrimaryButton(
                            text = if (isRealSelected) {
                                if (isNight) "开始夜间值守" else "开始小憩值守"
                            } else {
                                "开始影子试运行"
                            },
                            icon = if (isRealSelected) Icons.Default.Shield else Icons.Default.Bedtime,
                            color = if (isRealSelected) colors.green else colors.accentBlue,
                            onClick = { showConfirmSheet = true }
                        )
                    }
                }
            }
        }

        if (actionFeedback.isNotEmpty()) {
            item {
                IosStatusPill(
                    text = actionFeedback,
                    color = if (actionFeedbackIsError) colors.red else colors.accentBlue,
                    icon = if (actionFeedbackIsError) Icons.Default.GppMaybe else Icons.Default.CheckCircle
                )
            }
        }
    }

    if (showConfirmEndDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmEndDialog = false },
            containerColor = colors.elevatedBackground,
            title = { Text("确认结束本次休息？", color = colors.labelPrimary) },
            text = {
                Text(
                    "将停止本轮监听值守、取消剩余定时唤醒闹钟并退出应用勿扰，随后生成本期「枕边报」。",
                    color = colors.labelSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmEndDialog = false
                        scope.launch {
                            val endedId = container.restSessionManager.endActiveSessionAndReturnId().getOrNull()
                            onOpenBriefing(endedId)
                        }
                    }
                ) {
                    Text("确认结束", color = colors.red)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmEndDialog = false }) {
                    Text("继续休息", color = colors.accentBlue)
                }
            }
        )
    }
}

@Composable
private fun ActiveGuardBody(
    session: RestSessionEntity,
    conversations: List<com.letmesleep.app.data.db.ConversationEntity>,
    sessionMessages: List<com.letmesleep.app.data.db.MessageEntity>,
    sessionEvents: List<com.letmesleep.app.data.db.EventEntity>,
    sessionPlans: List<com.letmesleep.app.data.db.WakePlanEntity>,
    nlsConnected: Boolean,
    onOpenLiveDetail: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onExtend10Min: () -> Unit,
    onEndSession: () -> Unit
) {
    val colors = IosTheme.colors
    var nowMillis by remember(session.id) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session.id) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val clockFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val isReal = session.guardMode == GuardMode.REAL.name
    val endLabel = remember(session.plannedEndAtMillis) {
        session.plannedEndAtMillis?.let { clockFmt.format(Date(it)) } ?: "自然醒"
    }
    val startLabel = remember(session.startAtMillis) {
        clockFmt.format(Date(session.startAtMillis))
    }
    val plannedEnd = session.plannedEndAtMillis
    val progress = if (plannedEnd != null && plannedEnd > session.startAtMillis) {
        ((nowMillis - session.startAtMillis).toFloat() / (plannedEnd - session.startAtMillis).toFloat())
            .coerceIn(0.05f, 1f)
    } else {
        1f
    }

    val convAppMap = remember(conversations) { conversations.associate { it.id to it.app } }
    val wechatCount = remember(sessionMessages, convAppMap) {
        sessionMessages.count { convAppMap[it.conversationId] == "WECHAT" }
    }
    val qqCount = remember(sessionMessages, convAppMap) {
        sessionMessages.count { convAppMap[it.conversationId] == "QQ" }
    }
    val activeEventCount = remember(sessionEvents) {
        sessionEvents.count { it.status in setOf("OPEN", "UPDATED") }
    }
    val pendingPlanCount = remember(sessionPlans) {
        sessionPlans.count { it.state in setOf("PENDING", "SCHEDULED") }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (session.state == "DEGRADED" || session.state == "RECOVERING") {
            IosGroupedSection {
                IosSettingsRow(
                    icon = Icons.Default.GppMaybe,
                    iconTint = if (session.state == "DEGRADED") colors.red else colors.orange,
                    title = if (session.state == "DEGRADED") "守护已降级（部分能力不可用）" else "正在尝试恢复值守能力",
                    subtitle = "监听或调度权限出现异常，点击打开诊断检查权限",
                    valueText = "诊断",
                    valueColor = if (session.state == "DEGRADED") colors.red else colors.orange,
                    showChevron = true,
                    onClick = onOpenDiagnostics
                )
            }
        }

        AppleActiveGuardCard(
            modeLabel = UiFormatters.formatRestMode(session.mode),
            guardLabel = UiFormatters.formatGuardMode(session.guardMode),
            isReal = isReal,
            sessionState = session.state,
            startClock = startLabel,
            targetEndClock = endLabel,
            elapsedClock = UiFormatters.formatElapsedClock(nowMillis - session.startAtMillis),
            progress = progress
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CompactMetricCell(
                label = "已捕获",
                value = "${sessionMessages.size}",
                accent = colors.accentBlue,
                modifier = Modifier.weight(1f)
            )
            CompactMetricCell(
                label = "关注中",
                value = "$activeEventCount",
                accent = if (activeEventCount > 0) colors.orange else colors.green,
                modifier = Modifier.weight(1f)
            )
            CompactMetricCell(
                label = "待唤醒",
                value = "$pendingPlanCount",
                accent = if (pendingPlanCount > 0) colors.red else colors.labelSecondary,
                modifier = Modifier.weight(1f)
            )
        }

        IosGroupedSection {
            IosSettingsRow(
                icon = Icons.Default.NotificationsActive,
                iconTint = if (nlsConnected) colors.green else colors.red,
                title = "值守实况",
                valueText = "${if (nlsConnected) "监听正常" else "监听断开"} · 微$wechatCount / Q$qqCount",
                valueColor = if (nlsConnected) colors.labelSecondary else colors.red,
                showChevron = true,
                onClick = onOpenLiveDetail
            )
        }

        if (session.plannedEndAtMillis != null) {
            IosSecondaryButton(
                text = "延后唤醒 10 分钟",
                icon = Icons.Default.AddAlarm,
                onClick = onExtend10Min
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        IosPrimaryButton(
            text = "结束休息并查看简报",
            icon = Icons.Default.Alarm,
            color = colors.red,
            onClick = onEndSession
        )
    }
}

@Composable
private fun CompactMetricCell(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val colors = IosTheme.colors
    IosCard(modifier = modifier, cornerRadiusDp = 14) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.labelSecondary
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
