package com.letmesleep.app.feature.diagnostics

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.alarm.AlarmChannels
import com.letmesleep.app.data.alarm.AlarmRingingService
import com.letmesleep.app.data.diagnostics.DiagnosticReportExporter
import com.letmesleep.app.data.dnd.DndResult
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.CapabilityStatus
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.ui.components.AnimatedIntCounter
import com.letmesleep.app.ui.components.IosActionRow
import com.letmesleep.app.ui.components.IosCard
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosPrimaryButton
import com.letmesleep.app.ui.components.IosSecondaryButton
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.components.IosSubpageScaffold
import com.letmesleep.app.ui.components.IosSwitch
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DiagnosticsScreen(
    container: AppContainer,
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = IosTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val dndStatus by container.dndController.ruleStatus.collectAsState()
    val activeSession by container.database.restSessionDao().observeActiveSession().collectAsState(initial = null)
    val aiStatus by container.aiProvider.status.collectAsState()
    val nlsConnected by container.listenerConnectionTracker.isConnected.collectAsState()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    var dndProbeNote by remember { mutableStateOf("") }
    var notificationPermissionAsked by rememberSaveable { mutableStateOf(false) }
    var health by remember { mutableStateOf(SystemHealthSnapshot.placeholder()) }

    fun refreshHealthAsync() {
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

    LaunchedEffect(dndStatus, aiStatus, nlsConnected, settings) {
        refreshHealthAsync()
    }

    val testAlarmState by container.testAlarmController.state.collectAsState()
    val isPlayingSound by container.alarmSoundPlayer.isPlaying.collectAsState()
    val samplingActive by container.listenerConnectionTracker.samplingActive.collectAsState()
    val samples by container.listenerConnectionTracker.samples.collectAsState()
    val lastCapturedAt by container.listenerConnectionTracker.lastCapturedAtMillis.collectAsState()

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        refreshHealthAsync()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshHealthAsync()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            container.listenerConnectionTracker.setSamplingActive(false)
        }
    }

    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    val nlsOk = health.notificationListenerState == ListenerConnectionState.CONNECTED
    val postOk = health.postNotifications == CapabilityStatus.GRANTED
    val exactOk = health.exactAlarm == CapabilityStatus.GRANTED
    val fsiOk = health.fullScreenIntent == CapabilityStatus.GRANTED ||
        health.fullScreenIntent == CapabilityStatus.NOT_APPLICABLE
    val dndOk = health.dndPolicyAccess == CapabilityStatus.GRANTED
    val bypassDndBlocked = health.alarmChannelReady && !health.alarmChannelBypassDnd
    val channelOk = health.alarmChannelReady && health.alarmChannelBypassDnd

    val readyCount = listOf(nlsOk, postOk, exactOk, fsiOk, dndOk, channelOk).count { it }
    val readinessProgress by animateFloatAsState(
        targetValue = readyCount / 6f,
        animationSpec = tween(420),
        label = "readiness_progress"
    )

    IosSubpageScaffold(
        title = "权限与响铃诊断",
        onBack = onBack,
        trailing = {
            IconButton(onClick = { refreshHealthAsync() }) {
                Icon(Icons.Default.Refresh, contentDescription = "刷新", tint = colors.accentBlue)
            }
        },
        modifier = modifier
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                IosCard(cornerRadiusDp = 16) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (health.canStartRealGuard) "真实值守已就绪 (" else "系统就绪度 (",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.labelPrimary
                                    )
                                    AnimatedIntCounter(
                                        targetValue = readyCount,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (health.canStartRealGuard) colors.green else colors.orange
                                    )
                                    Text(
                                        text = "/6)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.labelPrimary
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = lastCapturedAt?.let { "最近捕获 ${timeFormat.format(Date(it))}" } ?: "尚无通知捕获记录",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.labelSecondary
                                )
                            }
                            IosStatusPill(
                                text = UiFormatters.formatHealthLabel(health.overallHealth.name),
                                color = if (health.canStartRealGuard) colors.green else colors.orange,
                                icon = if (health.canStartRealGuard) Icons.Default.CheckCircle else Icons.Default.Warning
                            )
                        }
                        LinearProgressIndicator(
                            progress = { readinessProgress },
                            color = if (health.canStartRealGuard) colors.green else colors.orange,
                            trackColor = colors.tertiaryGroupedBackground,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                        )
                    }
                }
            }

            item {
                IosGroupedSection(header = "系统权限通道") {
                    IosSettingsRow(
                        icon = Icons.Default.NotificationsActive,
                        iconTint = if (nlsOk) colors.green else colors.orange,
                        title = "通知访问 (NLS)",
                        valueText = when (health.notificationListenerState) {
                            ListenerConnectionState.CONNECTED -> "已连接"
                            ListenerConnectionState.GRANTED_DISCONNECTED -> "待重连"
                            ListenerConnectionState.NOT_GRANTED -> "去开启"
                        },
                        valueColor = if (nlsOk) colors.green else colors.orange,
                        showChevron = true,
                        onClick = {
                            if (health.notificationListenerState == ListenerConnectionState.GRANTED_DISCONNECTED) {
                                container.permissionDiagnostics.requestRebindNotificationListener()
                            }
                            context.startActivity(container.permissionDiagnostics.notificationListenerSettingsIntent())
                        }
                    )
                    IosInsetDivider()

                    IosSettingsRow(
                        icon = Icons.Default.Notifications,
                        iconTint = if (postOk) colors.green else colors.orange,
                        title = "发送通知",
                        valueText = capabilityShort(health.postNotifications),
                        valueColor = if (postOk) colors.green else colors.orange,
                        showChevron = true,
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                val activity = context as? Activity
                                val shouldShowRationale = activity?.let {
                                    ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.POST_NOTIFICATIONS)
                                } ?: false
                                if (!postOk && notificationPermissionAsked && !shouldShowRationale) {
                                    dndProbeNote = "系统不再弹出授权提示，请在应用设置中开启「允许通知」"
                                    context.startActivity(container.permissionDiagnostics.appDetailsIntent())
                                } else {
                                    notificationPermissionAsked = true
                                    postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            } else {
                                context.startActivity(container.permissionDiagnostics.appDetailsIntent())
                            }
                        }
                    )
                    IosInsetDivider()

                    IosSettingsRow(
                        icon = Icons.Default.Alarm,
                        iconTint = if (exactOk) colors.green else colors.orange,
                        title = "精确闹钟",
                        valueText = capabilityShort(health.exactAlarm),
                        valueColor = if (exactOk) colors.green else colors.orange,
                        showChevron = true,
                        onClick = {
                            context.startActivity(container.permissionDiagnostics.exactAlarmSettingsIntent())
                        }
                    )
                    IosInsetDivider()

                    IosSettingsRow(
                        icon = Icons.Default.Fullscreen,
                        iconTint = if (fsiOk) colors.green else colors.orange,
                        title = "全屏提醒",
                        valueText = capabilityShort(health.fullScreenIntent),
                        valueColor = if (fsiOk) colors.green else colors.orange,
                        showChevron = true,
                        onClick = {
                            context.startActivity(container.permissionDiagnostics.fullScreenIntentSettingsIntent())
                        }
                    )
                    IosInsetDivider()

                    IosSettingsRow(
                        icon = Icons.Default.DoNotDisturbOn,
                        iconTint = if (dndOk) colors.green else colors.orange,
                        title = "勿扰策略访问",
                        valueText = capabilityShort(health.dndPolicyAccess),
                        valueColor = if (dndOk) colors.green else colors.orange,
                        showChevron = true,
                        onClick = {
                            context.startActivity(container.permissionDiagnostics.dndPolicySettingsIntent())
                        }
                    )
                    IosInsetDivider()

                    IosSettingsRow(
                        icon = Icons.Default.Shield,
                        iconTint = if (channelOk) colors.green else colors.orange,
                        title = "闹钟通知渠道",
                        subtitle = if (bypassDndBlocked) "${health.alarmChannelDetail}（点击尝试一键绕过勿扰）" else health.alarmChannelDetail,
                        valueText = if (channelOk) "可穿透勿扰" else if (bypassDndBlocked) "一键开启" else "去设置",
                        valueColor = if (channelOk) colors.green else colors.orange,
                        showChevron = true,
                        onClick = {
                            if (bypassDndBlocked) {
                                if (!dndOk) {
                                    context.startActivity(container.permissionDiagnostics.dndPolicySettingsIntent())
                                } else {
                                    scope.launch {
                                        val (ok, msg) = withContext(Dispatchers.IO) {
                                            AlarmChannels.requestEnableBypassDnd(context)
                                        }
                                        dndProbeNote = msg
                                        refreshHealthAsync()
                                        if (!ok) {
                                            context.startActivity(container.permissionDiagnostics.alarmChannelSettingsIntent())
                                        }
                                    }
                                }
                            } else {
                                context.startActivity(container.permissionDiagnostics.alarmChannelSettingsIntent())
                            }
                        }
                    )
                    IosInsetDivider()

                    IosSettingsRow(
                        icon = Icons.Default.Fullscreen,
                        iconTint = colors.accentBlue,
                        title = "锁屏显示与后台权限",
                        titleTooltip = "国产系统（如 OriginOS / MIUI / ColorOS）需在应用详情开启允许后台高耗电、自启动、锁屏显示与后台弹出界面。",
                        showChevron = true,
                        onClick = { context.startActivity(container.permissionDiagnostics.appDetailsIntent()) }
                    )
                    IosInsetDivider()

                    IosSettingsRow(
                        icon = Icons.Default.DoNotDisturbOn,
                        iconTint = colors.labelSecondary,
                        title = "应用自有 DND 规则",
                        valueText = UiFormatters.formatDndRuleStatus(health.appOwnedDndRule.name)
                    )
                    IosInsetDivider()

                    IosSettingsRow(
                        icon = Icons.Default.AutoAwesome,
                        iconTint = colors.accentBlue,
                        title = "AI 服务状态",
                        valueText = when (health.aiProviderStatus) {
                            AiProviderStatus.CONNECTED -> "已连接"
                            AiProviderStatus.NOT_CONFIGURED -> "未配置"
                            AiProviderStatus.ERROR -> "异常"
                        }
                    )
                }
            }

            item {
                IosGroupedSection(
                    header = "真机响铃与勿扰测试",
                    footer = listOfNotNull(
                        testAlarmState.lastStatusMessage.takeIf { it.isNotBlank() },
                        dndProbeNote.takeIf { it.isNotBlank() }
                    ).joinToString("\n").ifBlank { null }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IosPrimaryButton(
                                text = "10秒测试闹钟",
                                onClick = { container.testAlarmController.scheduleTestAlarm(10) },
                                modifier = Modifier.weight(1f)
                            )
                            IosSecondaryButton(
                                text = "停止 / 退测试勿扰",
                                textColor = colors.red,
                                onClick = {
                                    container.testAlarmController.cancelTestAlarm()
                                    AlarmRingingService.stop(context)
                                    container.alarmSoundPlayer.stopAlarmSound()
                                    context.getSystemService(NotificationManager::class.java)?.cancel(2001)
                                    scope.launch {
                                        val res = container.dndController.disableProbeRule()
                                        dndProbeNote = when (res) {
                                            is DndResult.Success -> "已停止测试闹钟并退出测试勿扰（不影响正式值守）"
                                            is DndResult.Failure -> "已停止测试闹钟，但退出测试勿扰失败: ${res.reason}"
                                        }
                                        refreshHealthAsync()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        val hasActiveRealSession = activeSession?.guardMode == GuardMode.REAL.name
                        IosPrimaryButton(
                            text = if (hasActiveRealSession) {
                                "真实值守中已禁用勿扰探针测试"
                            } else {
                                "真实勿扰下 10 秒响铃测试"
                            },
                            enabled = dndOk && !hasActiveRealSession,
                            color = colors.orange,
                            onClick = {
                                scope.launch {
                                    when (val res = container.dndController.enableProbeRule()) {
                                        is DndResult.Success -> {
                                            val scheduleRes = container.testAlarmController.scheduleTestAlarm(10)
                                            if (scheduleRes.isSuccess) {
                                                container.testAlarmController.markDndProbeScheduled()
                                                dndProbeNote = "已开启独立测试勿扰并调度 10 秒闹钟，请立即锁屏测试"
                                            } else {
                                                val rollback = container.dndController.disableProbeRule()
                                                val err = scheduleRes.exceptionOrNull()?.message ?: "调度失败"
                                                dndProbeNote = if (rollback is DndResult.Success) {
                                                    "测试闹钟调度失败（$err），已自动退出测试勿扰"
                                                } else {
                                                    "测试闹钟调度失败（$err），且退出测试勿扰失败"
                                                }
                                            }
                                        }
                                        is DndResult.Failure -> {
                                            dndProbeNote = res.reason
                                        }
                                    }
                                    refreshHealthAsync()
                                }
                            }
                        )
                    }
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        icon = Icons.Default.CheckCircle,
                        iconTint = if (health.lockscreenAlarmVerified) colors.green else colors.labelTertiary,
                        title = "锁屏响铃核验",
                        subtitle = when {
                            health.lockscreenAlarmVerified && settings.lockscreenAlarmVerifiedAtMillis > 0L ->
                                "已确认于 ${timeFormat.format(Date(settings.lockscreenAlarmVerifiedAtMillis))}"
                            settings.lockscreenAlarmVerifiedAtMillis > 0L -> "权限变化，需重新核验"
                            else -> "锁屏测试响铃后点击确认"
                        },
                        trailing = {
                            TextButton(onClick = {
                                if (!testAlarmState.hasLockscreenTestProof && !isPlayingSound) {
                                    dndProbeNote = "请先触发「10秒测试闹钟」或「预览闹钟铃声」后再确认已听到"
                                    return@TextButton
                                }
                                scope.launch {
                                    container.settingsRepository.markAlarmVerified(
                                        lockscreen = true,
                                        capabilityFingerprint = health.capabilityFingerprint
                                    )
                                }
                            }) {
                                Text("已听到", color = colors.accentBlue)
                            }
                        }
                    )
                    IosInsetDivider()
                    IosSettingsRow(
                        icon = Icons.Default.DoNotDisturbOn,
                        iconTint = if (health.dndAlarmVerified) colors.green else colors.labelTertiary,
                        title = "勿扰下响铃核验",
                        subtitle = when {
                            health.dndAlarmVerified && settings.dndAlarmVerifiedAtMillis > 0L ->
                                "已确认于 ${timeFormat.format(Date(settings.dndAlarmVerifiedAtMillis))}"
                            settings.dndAlarmVerifiedAtMillis > 0L -> "权限变化，需重新核验"
                            else -> "开启勿扰测试后确认听到"
                        },
                        trailing = {
                            TextButton(onClick = {
                                if (!testAlarmState.hasDndProbeTestProof) {
                                    dndProbeNote = "请先运行「真实勿扰下 10 秒响铃测试」后再确认已听到"
                                    return@TextButton
                                }
                                scope.launch {
                                    container.settingsRepository.markAlarmVerified(
                                        dnd = true,
                                        capabilityFingerprint = health.capabilityFingerprint
                                    )
                                }
                            }) {
                                Text("已听到", color = colors.accentBlue)
                            }
                        }
                    )
                    IosInsetDivider()
                    IosSettingsRow(
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        iconTint = colors.napTeal,
                        title = if (isPlayingSound) "停止铃声预览" else "预览闹钟铃声",
                        valueText = if (isPlayingSound) "播放中" else null,
                        showChevron = true,
                        onClick = {
                            if (isPlayingSound) {
                                container.alarmSoundPlayer.stopAlarmSound()
                            } else {
                                container.testAlarmController.markSoundPreviewPlayed()
                                container.alarmSoundPlayer.startAlarmSound()
                            }
                        }
                    )
                }
            }

            item {
                IosGroupedSection(
                    header = "通知采样与日志",
                    headerTooltip = "采样仅在页面内内存中保留最近 20 条脱敏截断预览，关闭或退出诊断页自动清空，不持久化或上传。"
                ) {
                    IosSettingsRow(
                        title = "开启采样测试",
                        trailing = {
                            IosSwitch(
                                checked = samplingActive,
                                onCheckedChange = { container.listenerConnectionTracker.setSamplingActive(it) }
                            )
                        }
                    )
                    if (samples.isNotEmpty()) {
                        IosInsetDivider(startPaddingDp = 16)
                        IosActionRow(
                            text = "清空采样 (${samples.size})",
                            textColor = colors.red,
                            onClick = { container.listenerConnectionTracker.clearSamples() }
                        )
                    }
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        icon = Icons.Default.Refresh,
                        iconTint = colors.accentBlue,
                        title = "导出脱敏故障诊断报告",
                        subtitle = "仅含权限状态、闹钟流水与缺口，不含正文或密钥",
                        showChevron = true,
                        onClick = {
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    val executions = container.database.alarmExecutionDao().getRecent(30)
                                    val gaps = container.database.coverageGapDao().observeRecent().first()
                                    val report = DiagnosticReportExporter.buildReport(
                                        health = health,
                                        executions = executions,
                                        gaps = gaps
                                    )
                                    DiagnosticReportExporter.exportToLocalFile(context, report)
                                }
                                dndProbeNote = result.fold(
                                    onSuccess = { file -> "已导出至本地：${file.name}" },
                                    onFailure = { err -> "导出失败：${err.javaClass.simpleName}" }
                                )
                            }
                        }
                    )
                }
            }

            if (samples.isNotEmpty()) {
                item {
                    IosGroupedSection(header = "采样结果 (${samples.size})") {
                        samples.forEachIndexed { idx, item ->
                            if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = "[${item.appLabel}] ${item.title}",
                                subtitle = item.textPreview,
                                valueText = "${item.visibilityLabel} · ${timeFormat.format(Date(item.postedAtMillis))}"
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun capabilityShort(status: CapabilityStatus): String = when (status) {
    CapabilityStatus.GRANTED -> "已开启"
    CapabilityStatus.DENIED -> "去开启"
    CapabilityStatus.NOT_APPLICABLE -> "无需"
    CapabilityStatus.ERROR -> "异常"
}
