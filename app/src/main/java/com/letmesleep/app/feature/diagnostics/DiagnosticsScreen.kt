package com.letmesleep.app.feature.diagnostics

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import com.letmesleep.app.data.alarm.AlarmRingingService
import com.letmesleep.app.data.diagnostics.DiagnosticReportExporter
import kotlinx.coroutines.flow.first
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.alarm.AlarmChannels
import com.letmesleep.app.data.dnd.DndResult
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.CapabilityStatus
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.domain.model.SystemHealthSnapshot
import com.letmesleep.app.ui.components.AnimatedIntCounter
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.Dispatchers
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val dndStatus by container.dndController.ruleStatus.collectAsState()
    val aiStatus by container.aiProvider.status.collectAsState()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    var dndProbeNote by remember { mutableStateOf("") }
    var health by remember { mutableStateOf(SystemHealthSnapshot.placeholder()) }

    fun refreshHealthAsync() {
        scope.launch {
            health = withContext(Dispatchers.IO) {
                container.permissionDiagnostics.inspectAndSyncVerification(
                    settingsRepository = container.settingsRepository,
                    settings = settings,
                    appOwnedDndRuleStatus = dndStatus,
                    aiProviderStatus = aiStatus
                )
            }
        }
    }

    LaunchedEffect(dndStatus, aiStatus, settings) {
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
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = IosPalette.AccentBlue
                        )
                    }
                    Text("系统诊断", style = MaterialTheme.typography.headlineSmall, color = IosPalette.LabelPrimary)
                }
                IconButton(onClick = { refreshHealthAsync() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新", tint = IosPalette.AccentBlue)
                }
            }
        }

        item {
            NocturneGlassCard(cornerRadiusDp = 18) {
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
                                    text = if (health.canStartRealGuard) "真实值守已就绪 (" else "核心能力就绪度 (",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = IosPalette.LabelPrimary
                                )
                                AnimatedIntCounter(
                                    targetValue = readyCount,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (health.canStartRealGuard) IosPalette.Green else IosPalette.Amber
                                )
                                Text(
                                    text = "/6)",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = IosPalette.LabelPrimary
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = lastCapturedAt?.let { "最近捕获 ${timeFormat.format(Date(it))}" } ?: "尚无通知捕获记录",
                                style = MaterialTheme.typography.bodySmall,
                                color = IosPalette.LabelSecondary
                            )
                        }
                        CompactStatusBadge(
                            text = UiFormatters.formatHealthLabel(health.overallHealth.name),
                            icon = if (health.canStartRealGuard) Icons.Default.CheckCircle else Icons.Default.Warning,
                            color = if (health.canStartRealGuard) IosPalette.Green else IosPalette.Amber
                        )
                    }
                    LinearProgressIndicator(
                        progress = { readinessProgress },
                        color = if (health.canStartRealGuard) IosPalette.Green else IosPalette.Amber,
                        trackColor = IosPalette.ElevatedSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }
            }
        }

        item {
            IosGroupedSection(header = "权限与系统通道") {
                IosSettingsRow(
                    icon = Icons.Default.NotificationsActive,
                    iconTint = if (nlsOk) IosPalette.Green else IosPalette.Amber,
                    title = "通知访问 (NLS)",
                    subtitle = when (health.notificationListenerState) {
                        ListenerConnectionState.CONNECTED -> "已授权且服务已连接"
                        ListenerConnectionState.GRANTED_DISCONNECTED -> "已授权但服务未连接"
                        ListenerConnectionState.NOT_GRANTED -> "未授权"
                    },
                    trailing = {
                        TextButton(onClick = {
                            if (health.notificationListenerState == ListenerConnectionState.GRANTED_DISCONNECTED) {
                                container.permissionDiagnostics.requestRebindNotificationListener()
                            }
                            context.startActivity(container.permissionDiagnostics.notificationListenerSettingsIntent())
                        }) {
                            Text(if (nlsOk) "查看" else "去授权", color = IosPalette.AccentBlue)
                        }
                    }
                )
                IosInsetDivider()

                IosSettingsRow(
                    icon = Icons.Default.Notifications,
                    iconTint = if (postOk) IosPalette.Green else IosPalette.Amber,
                    title = "发送通知",
                    subtitle = capabilityLabel(health.postNotifications),
                    trailing = {
                        TextButton(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                context.startActivity(container.permissionDiagnostics.appDetailsIntent())
                            }
                        }) {
                            Text(if (postOk) "查看" else "去授权", color = IosPalette.AccentBlue)
                        }
                    }
                )
                IosInsetDivider()

                IosSettingsRow(
                    icon = Icons.Default.Alarm,
                    iconTint = if (exactOk) IosPalette.Green else IosPalette.Amber,
                    title = "精确闹钟",
                    subtitle = capabilityLabel(health.exactAlarm),
                    trailing = {
                        TextButton(onClick = {
                            context.startActivity(container.permissionDiagnostics.exactAlarmSettingsIntent())
                        }) {
                            Text(if (exactOk) "查看" else "去设置", color = IosPalette.AccentBlue)
                        }
                    }
                )
                IosInsetDivider()

                IosSettingsRow(
                    icon = Icons.Default.Fullscreen,
                    iconTint = if (fsiOk) IosPalette.Green else IosPalette.Amber,
                    title = "全屏提醒",
                    subtitle = capabilityLabel(health.fullScreenIntent),
                    trailing = {
                        TextButton(onClick = {
                            context.startActivity(container.permissionDiagnostics.fullScreenIntentSettingsIntent())
                        }) {
                            Text("设置", color = IosPalette.AccentBlue)
                        }
                    }
                )
                IosInsetDivider()

                IosSettingsRow(
                    icon = Icons.Default.DoNotDisturbOn,
                    iconTint = if (dndOk) IosPalette.Green else IosPalette.Amber,
                    title = "勿扰策略访问",
                    subtitle = capabilityLabel(health.dndPolicyAccess),
                    trailing = {
                        TextButton(onClick = {
                            context.startActivity(container.permissionDiagnostics.dndPolicySettingsIntent())
                        }) {
                            Text(if (dndOk) "查看" else "去授权", color = IosPalette.AccentBlue)
                        }
                    }
                )
                IosInsetDivider()

                IosSettingsRow(
                    icon = Icons.Default.Shield,
                    iconTint = if (channelOk) IosPalette.Green else IosPalette.Amber,
                    title = "闹钟通知渠道",
                    subtitle = if (bypassDndBlocked) {
                        "${health.alarmChannelDetail}。点击右侧「一键开启」自动申请绕过勿扰。"
                    } else {
                        health.alarmChannelDetail
                    },
                    showChevron = !bypassDndBlocked,
                    trailing = if (bypassDndBlocked) {
                        {
                            TextButton(onClick = {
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
                            }) {
                                Text(if (dndOk) "一键开启" else "先授勿扰", color = IosPalette.AccentBlue)
                            }
                        }
                    } else null,
                    onClick = { context.startActivity(container.permissionDiagnostics.alarmChannelSettingsIntent()) }
                )
                IosInsetDivider()

                IosSettingsRow(
                    icon = Icons.Default.Fullscreen,
                    iconTint = IosPalette.IceBlue,
                    title = "锁屏显示 / 后台弹出界面",
                    subtitle = "国产 ROM 需在系统应用权限中开启，否则锁屏时可能仅响铃不弹窗",
                    showChevron = true,
                    onClick = { context.startActivity(container.permissionDiagnostics.appDetailsIntent()) }
                )
                IosInsetDivider()

                IosSettingsRow(
                    icon = Icons.Default.DoNotDisturbOn,
                    iconTint = IosPalette.LabelTertiary,
                    title = "应用自有 DND 规则",
                    valueText = UiFormatters.formatDndRuleStatus(health.appOwnedDndRule.name)
                )
                IosInsetDivider()

                IosSettingsRow(
                    icon = Icons.Default.AutoAwesome,
                    iconTint = IosPalette.AccentBlue,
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
                header = "真实闹钟与铃声探针",
                footer = testAlarmState.lastStatusMessage
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { container.testAlarmController.scheduleTestAlarm(10) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IosPalette.AccentBlue),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("10秒后测试闹钟")
                    }
                    Button(
                        onClick = {
                            container.testAlarmController.cancelTestAlarm()
                            AlarmRingingService.stop(context)
                            container.alarmSoundPlayer.stopAlarmSound()
                            context.getSystemService(NotificationManager::class.java)?.cancel(2001)
                            scope.launch {
                                container.dndController.disableOwnRule()
                                dndProbeNote = "已停止测试闹钟并关闭测试勿扰规则"
                                refreshHealthAsync()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IosPalette.ElevatedSurface)
                    ) {
                        Text("停止/取消")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        enabled = dndOk,
                        onClick = {
                            scope.launch {
                                when (val res = container.dndController.enableOwnRule("probe-test")) {
                                    is DndResult.Success -> {
                                        container.testAlarmController.scheduleTestAlarm(10)
                                        dndProbeNote = "已开启自有勿扰并调度 10 秒闹钟，请立即锁屏测试声音与亮屏（点「停止/取消」自动退勿扰）"
                                    }
                                    is DndResult.Failure -> {
                                        dndProbeNote = res.reason
                                    }
                                }
                                refreshHealthAsync()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IosPalette.Amber),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("真实勿扰下10秒响铃测试")
                    }
                }
                if (dndProbeNote.isNotEmpty()) {
                    Text(
                        text = dndProbeNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = IosPalette.IceBlue,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    icon = Icons.Default.CheckCircle,
                    iconTint = if (health.lockscreenAlarmVerified) IosPalette.Green else IosPalette.LabelTertiary,
                    title = "锁屏响铃人工核验",
                    subtitle = when {
                        health.lockscreenAlarmVerified && settings.lockscreenAlarmVerifiedAtMillis > 0L ->
                            "已确认于 ${timeFormat.format(Date(settings.lockscreenAlarmVerifiedAtMillis))}"
                        settings.lockscreenAlarmVerifiedAtMillis > 0L ->
                            "权限或渠道已变化，原核验已失效，请重新验证"
                        else -> "尚未核验：请锁屏等待闹钟响铃后点击确认"
                    },
                    trailing = {
                        TextButton(onClick = {
                            scope.launch {
                                container.settingsRepository.markAlarmVerified(
                                    lockscreen = true,
                                    capabilityFingerprint = health.capabilityFingerprint
                                )
                            }
                        }) {
                            Text("已听到", color = IosPalette.AccentBlue)
                        }
                    }
                )
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    icon = Icons.Default.DoNotDisturbOn,
                    iconTint = if (health.dndAlarmVerified) IosPalette.Green else IosPalette.LabelTertiary,
                    title = "勿扰下响铃人工核验",
                    subtitle = when {
                        health.dndAlarmVerified && settings.dndAlarmVerifiedAtMillis > 0L ->
                            "已确认于 ${timeFormat.format(Date(settings.dndAlarmVerifiedAtMillis))}"
                        settings.dndAlarmVerifiedAtMillis > 0L ->
                            "权限或渠道已变化，原核验已失效，请重新验证"
                        else -> "尚未核验：请开启勿扰测试后确认听到铃声"
                    },
                    trailing = {
                        TextButton(onClick = {
                            scope.launch {
                                container.settingsRepository.markAlarmVerified(
                                    dnd = true,
                                    capabilityFingerprint = health.capabilityFingerprint
                                )
                            }
                        }) {
                            Text("已听到", color = IosPalette.AccentBlue)
                        }
                    }
                )
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    iconTint = IosPalette.IceBlue,
                    title = if (isPlayingSound) "停止铃声预览" else "预览闹钟铃声 (USAGE_ALARM)",
                    showChevron = true,
                    onClick = {
                        if (isPlayingSound) {
                            container.alarmSoundPlayer.stopAlarmSound()
                        } else {
                            container.alarmSoundPlayer.startAlarmSound()
                        }
                    }
                )
            }
        }

        item {
            IosGroupedSection(
                header = "主动通知采样测试",
                footer = "仅内存保留最近20条通知标题与可见性"
            ) {
                IosSettingsRow(
                    title = "开启采样测试",
                    trailing = {
                        Switch(
                            checked = samplingActive,
                            onCheckedChange = { container.listenerConnectionTracker.setSamplingActive(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = IosPalette.Green
                            )
                        )
                    }
                )
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    title = "一键清空采样 (${samples.size})",
                    valueColor = IosPalette.Red,
                    onClick = { container.listenerConnectionTracker.clearSamples() }
                )
            }
        }

        if (samples.isNotEmpty()) {
            item {
                IosGroupedSection(header = "采样结果") {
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
        item {
            IosGroupedSection(
                header = "系统后台与 OEM 限制（需人工确认）",
                footer = "Android 公开 API 无法准确读取 vivo/OriginOS 的「允许后台高耗电」「自启动」「关联启动」和「锁屏显示/后台弹出界面」状态。系统强行停止（Force Stop）后应用无法自动恢复。"
            ) {
                IosSettingsRow(
                    icon = Icons.Default.Warning,
                    iconTint = IosPalette.Amber,
                    title = "打开应用信息页检查后台与自启动",
                    subtitle = "建议开启：允许后台高耗电、自启动、锁屏显示、后台弹出界面",
                    showChevron = true,
                    onClick = { context.startActivity(container.permissionDiagnostics.appDetailsIntent()) }
                )
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    icon = Icons.Default.Refresh,
                    iconTint = IosPalette.IceBlue,
                    title = "生成脱敏故障诊断报告（仅本地保存）",
                    subtitle = dndProbeNote.ifBlank { "导出权限状态、闹钟执行记录与采集缺口，不含正文/联系人/密钥" },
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
                                onSuccess = { file -> "已本地导出脱敏报告：${file.name}" },
                                onFailure = { err -> "导出失败：${err.javaClass.simpleName}" }
                            )
                        }
                    }
                )
            }
        }
    }
}

private fun capabilityLabel(status: CapabilityStatus): String = when (status) {
    CapabilityStatus.GRANTED -> "可用 / 已授权"
    CapabilityStatus.DENIED -> "未授权 / 不可用"
    CapabilityStatus.NOT_APPLICABLE -> "当前系统版本不适用"
    CapabilityStatus.ERROR -> "检测异常"
}
