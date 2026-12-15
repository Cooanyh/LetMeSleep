package com.letmesleep.app.feature.diagnostics

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.letmesleep.app.AppContainer
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.AppDndRuleStatus
import com.letmesleep.app.domain.model.CapabilityStatus
import com.letmesleep.app.domain.model.ListenerConnectionState
import com.letmesleep.app.ui.components.GlassCard
import com.letmesleep.app.ui.components.PillTone
import com.letmesleep.app.ui.components.StatusPill
import com.letmesleep.app.ui.theme.LetMeSleepPalette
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
    val lifecycleOwner = LocalLifecycleOwner.current
    val dndStatus by container.dndController.ruleStatus.collectAsState()
    val aiStatus by container.aiProvider.status.collectAsState()
    var health by remember { mutableStateOf(container.permissionDiagnostics.inspect(dndStatus, aiStatus)) }
    val testAlarmState by container.testAlarmController.state.collectAsState()
    val isPlayingSound by container.alarmSoundPlayer.isPlaying.collectAsState()
    val samplingActive by container.listenerConnectionTracker.samplingActive.collectAsState()
    val samples by container.listenerConnectionTracker.samples.collectAsState()
    val lastCapturedAt by container.listenerConnectionTracker.lastCapturedAtMillis.collectAsState()

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        health = container.permissionDiagnostics.inspect(dndStatus, aiStatus)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                health = container.permissionDiagnostics.inspect(dndStatus, aiStatus)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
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
                            tint = LetMeSleepPalette.TextPrimary
                        )
                    }
                    Column {
                        Text("系统能力诊断", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = "真实检测权限与响铃链路，不自动静音",
                            style = MaterialTheme.typography.bodySmall,
                            color = LetMeSleepPalette.TextSecondary
                        )
                    }
                }
                IconButton(onClick = { health = container.permissionDiagnostics.inspect(dndStatus, aiStatus) }) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新", tint = LetMeSleepPalette.MoonlightGold)
                }
            }
        }

        item {
            GlassCard(
                borderColor = if (health.canStartRealGuard) {
                    LetMeSleepPalette.HealthyEmerald.copy(alpha = 0.45f)
                } else {
                    LetMeSleepPalette.WarningAmber.copy(alpha = 0.45f)
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        text = "总体健康: ${health.overallHealth.name}",
                        icon = if (health.canStartRealGuard) Icons.Default.CheckCircle else Icons.Default.Warning,
                        tone = if (health.canStartRealGuard) PillTone.HEALTHY else PillTone.WARNING
                    )
                    Text(
                        text = lastCapturedAt?.let { "最近捕获 ${timeFormat.format(Date(it))}" } ?: "尚无捕获",
                        style = MaterialTheme.typography.labelSmall,
                        color = LetMeSleepPalette.TextMuted
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (health.canStartRealGuard) {
                        "全部真实值守前置能力已就绪，可安全开启夜间/小憩真实值守。"
                    } else {
                        "部分系统能力未授权，当前仅允许使用影子模式（Shadow Mode）。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = LetMeSleepPalette.TextPrimary
                )
            }
        }

        item {
            GlassCard {
                Text("权限与系统通道清单", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))

                PermissionRow(
                    label = "通知访问 (NLS)",
                    statusText = when (health.notificationListenerState) {
                        ListenerConnectionState.CONNECTED -> "已授权且已连接"
                        ListenerConnectionState.GRANTED_DISCONNECTED -> "已授权但服务未连接"
                        ListenerConnectionState.NOT_GRANTED -> "未授权"
                    },
                    ok = health.notificationListenerState == ListenerConnectionState.CONNECTED,
                    actionLabel = if (health.notificationListenerState == ListenerConnectionState.GRANTED_DISCONNECTED) "重连" else "授权",
                    onAction = {
                        if (health.notificationListenerState == ListenerConnectionState.GRANTED_DISCONNECTED) {
                            container.permissionDiagnostics.requestRebindNotificationListener()
                        }
                        context.startActivity(container.permissionDiagnostics.notificationListenerSettingsIntent())
                    }
                )
                ChecklistDivider()

                PermissionRow(
                    label = "发送通知 (POST_NOTIFICATIONS)",
                    statusText = capabilityLabel(health.postNotifications),
                    ok = health.postNotifications == CapabilityStatus.GRANTED,
                    actionLabel = "授权",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            context.startActivity(container.permissionDiagnostics.appDetailsIntent())
                        }
                    }
                )
                ChecklistDivider()

                PermissionRow(
                    label = "精确闹钟 (SCHEDULE_EXACT_ALARM)",
                    statusText = capabilityLabel(health.exactAlarm),
                    ok = health.exactAlarm == CapabilityStatus.GRANTED,
                    actionLabel = "设置",
                    onAction = { context.startActivity(container.permissionDiagnostics.exactAlarmSettingsIntent()) }
                )
                ChecklistDivider()

                PermissionRow(
                    label = "全屏提醒 (Full-Screen Intent)",
                    statusText = capabilityLabel(health.fullScreenIntent),
                    ok = health.fullScreenIntent == CapabilityStatus.GRANTED ||
                        health.fullScreenIntent == CapabilityStatus.NOT_APPLICABLE,
                    actionLabel = "设置",
                    onAction = { context.startActivity(container.permissionDiagnostics.fullScreenIntentSettingsIntent()) }
                )
                ChecklistDivider()

                PermissionRow(
                    label = "勿扰策略访问 (DND)",
                    statusText = capabilityLabel(health.dndPolicyAccess),
                    ok = health.dndPolicyAccess == CapabilityStatus.GRANTED,
                    actionLabel = "授权",
                    onAction = { context.startActivity(container.permissionDiagnostics.dndPolicySettingsIntent()) }
                )
                ChecklistDivider()

                PermissionRow(
                    label = "闹钟通知渠道",
                    statusText = health.alarmChannelDetail,
                    ok = health.alarmChannelReady,
                    actionLabel = "渠道",
                    onAction = { context.startActivity(container.permissionDiagnostics.alarmChannelSettingsIntent()) }
                )
                ChecklistDivider()

                PermissionRow(
                    label = "应用自有 DND 规则",
                    statusText = when (health.appOwnedDndRule) {
                        AppDndRuleStatus.ENABLED -> "已启用"
                        AppDndRuleStatus.DISABLED -> "未启用（待机中）"
                        AppDndRuleStatus.UNAVAILABLE -> "不可用"
                        AppDndRuleStatus.ERROR -> "异常"
                    },
                    ok = health.appOwnedDndRule != AppDndRuleStatus.ERROR,
                    actionLabel = null,
                    onAction = {}
                )
                ChecklistDivider()

                PermissionRow(
                    label = "AI 服务状态",
                    statusText = when (health.aiProviderStatus) {
                        AiProviderStatus.CONNECTED -> "已连接"
                        AiProviderStatus.NOT_CONFIGURED -> "未配置（可在设置页填写）"
                        AiProviderStatus.ERROR -> "连接异常"
                    },
                    ok = health.aiProviderStatus == AiProviderStatus.CONNECTED,
                    actionLabel = null,
                    onAction = {}
                )
            }
        }

        item {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Alarm, contentDescription = null, tint = LetMeSleepPalette.MoonlightGold)
                    Text("真实测试闹钟与铃声探针", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = testAlarmState.lastStatusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = LetMeSleepPalette.TextSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { container.testAlarmController.scheduleTestAlarm(10) },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LetMeSleepPalette.MoonlightGold,
                            contentColor = Color(0xFF1A1407)
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("10秒后测试闹钟")
                    }
                    OutlinedButton(
                        onClick = {
                            container.testAlarmController.cancelTestAlarm()
                            container.alarmSoundPlayer.stopAlarmSound()
                        },
                        shape = RoundedCornerShape(50)
                    ) {
                        Text("取消/停止")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        if (isPlayingSound) {
                            container.alarmSoundPlayer.stopAlarmSound()
                        } else {
                            container.alarmSoundPlayer.startAlarmSound()
                        }
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(if (isPlayingSound) "停止铃声预览" else "预览闹钟铃声 (USAGE_ALARM)")
                }
            }
        }

        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("主动通知采样测试", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "仅内存保留最近20条，用于验证微信/QQ字段可见性",
                            style = MaterialTheme.typography.bodySmall,
                            color = LetMeSleepPalette.TextSecondary
                        )
                    }
                    Switch(
                        checked = samplingActive,
                        onCheckedChange = { container.listenerConnectionTracker.setSamplingActive(it) }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { container.listenerConnectionTracker.clearSamples() },
                    shape = RoundedCornerShape(50)
                ) {
                    Text("一键清空采样 (${samples.size})")
                }
            }
        }

        items(samples, key = { it.id }) { item ->
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "[${item.appLabel}] ${item.title}",
                        style = MaterialTheme.typography.titleSmall,
                        color = LetMeSleepPalette.TextPrimary
                    )
                    StatusPill(
                        text = item.visibilityLabel,
                        icon = Icons.Default.CheckCircle,
                        tone = if (item.visibilityLabel == "FULL") PillTone.HEALTHY else PillTone.WARNING
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(item.textPreview, style = MaterialTheme.typography.bodySmall, color = LetMeSleepPalette.TextSecondary)
                Text(timeFormat.format(Date(item.postedAtMillis)), style = MaterialTheme.typography.labelSmall, color = LetMeSleepPalette.TextMuted)
            }
        }
    }
}

@Composable
private fun ChecklistDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 8.dp),
        color = LetMeSleepPalette.HairlineBorder.copy(alpha = 0.6f)
    )
}

@Composable
private fun PermissionRow(
    label: String,
    statusText: String,
    ok: Boolean,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = if (ok) "正常" else "需处理",
                tint = if (ok) LetMeSleepPalette.HealthyEmerald else LetMeSleepPalette.WarningAmber,
                modifier = Modifier.size(18.dp)
            )
            Column {
                Text(text = label, style = MaterialTheme.typography.bodyMedium, color = LetMeSleepPalette.TextPrimary)
                Text(text = statusText, style = MaterialTheme.typography.bodySmall, color = LetMeSleepPalette.TextSecondary)
            }
        }
        if (actionLabel != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, color = LetMeSleepPalette.MoonlightGold)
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
