package com.letmesleep.app.feature.diagnostics

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import com.letmesleep.app.domain.model.OverallHealth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DiagnosticsScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var health by remember { mutableStateOf(container.permissionDiagnostics.inspect()) }
    val testAlarmState by container.testAlarmController.state.collectAsState()
    val isPlayingSound by container.alarmSoundPlayer.isPlaying.collectAsState()
    val samplingActive by container.listenerConnectionTracker.samplingActive.collectAsState()
    val samples by container.listenerConnectionTracker.samples.collectAsState()
    val lastCapturedAt by container.listenerConnectionTracker.lastCapturedAtMillis.collectAsState()

    val postNotificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        health = container.permissionDiagnostics.inspect()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                health = container.permissionDiagnostics.inspect()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "我要睡觉 · 系统诊断 (T0)",
                style = MaterialTheme.typography.headlineSmall
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "当前阶段不自动开启勿扰；仅真实检测权限与响铃链路。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "总体健康状态: ${health.overallHealth.name}",
                            style = MaterialTheme.typography.titleMedium
                        )
                        TextButton(onClick = { health = container.permissionDiagnostics.inspect() }) {
                            Text("刷新")
                        }
                    }
                    Text(
                        text = if (health.canStartRealGuard) {
                            "真实值守前置能力已就绪"
                        } else {
                            "能力未完全就绪，仅允许影子模式（Shadow Mode）"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (health.canStartRealGuard) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                    if (lastCapturedAt != null) {
                        Text(
                            text = "最近捕获通知: ${timeFormat.format(Date(lastCapturedAt!!))}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Text(
                            text = "最近捕获通知: 暂无",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("权限与系统能力", style = MaterialTheme.typography.titleMedium)

                    PermissionRow(
                        label = "通知访问 (NLS)",
                        statusText = when (health.notificationListenerState) {
                            ListenerConnectionState.CONNECTED -> "已授权且已连接"
                            ListenerConnectionState.GRANTED_DISCONNECTED -> "已授权但服务未连接"
                            ListenerConnectionState.NOT_GRANTED -> "未授权"
                        },
                        ok = health.notificationListenerState == ListenerConnectionState.CONNECTED,
                        actionLabel = if (health.notificationListenerState == ListenerConnectionState.GRANTED_DISCONNECTED) "重连/设置" else "去授权",
                        onAction = {
                            if (health.notificationListenerState == ListenerConnectionState.GRANTED_DISCONNECTED) {
                                container.permissionDiagnostics.requestRebindNotificationListener()
                            }
                            context.startActivity(container.permissionDiagnostics.notificationListenerSettingsIntent())
                        }
                    )

                    PermissionRow(
                        label = "发送通知 (POST_NOTIFICATIONS)",
                        statusText = capabilityLabel(health.postNotifications),
                        ok = health.postNotifications == CapabilityStatus.GRANTED,
                        actionLabel = "去授权",
                        onAction = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                postNotificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                context.startActivity(container.permissionDiagnostics.appDetailsIntent())
                            }
                        }
                    )

                    PermissionRow(
                        label = "精确闹钟 (SCHEDULE_EXACT_ALARM)",
                        statusText = capabilityLabel(health.exactAlarm),
                        ok = health.exactAlarm == CapabilityStatus.GRANTED,
                        actionLabel = "去设置",
                        onAction = {
                            context.startActivity(container.permissionDiagnostics.exactAlarmSettingsIntent())
                        }
                    )

                    PermissionRow(
                        label = "全屏提醒 (Full-Screen Intent)",
                        statusText = capabilityLabel(health.fullScreenIntent),
                        ok = health.fullScreenIntent == CapabilityStatus.GRANTED ||
                            health.fullScreenIntent == CapabilityStatus.NOT_APPLICABLE,
                        actionLabel = "去设置",
                        onAction = {
                            context.startActivity(container.permissionDiagnostics.fullScreenIntentSettingsIntent())
                        }
                    )

                    PermissionRow(
                        label = "勿扰策略访问 (DND)",
                        statusText = capabilityLabel(health.dndPolicyAccess),
                        ok = health.dndPolicyAccess == CapabilityStatus.GRANTED,
                        actionLabel = "去授权",
                        onAction = {
                            context.startActivity(container.permissionDiagnostics.dndPolicySettingsIntent())
                        }
                    )

                    PermissionRow(
                        label = "闹钟通知渠道",
                        statusText = health.alarmChannelDetail,
                        ok = health.alarmChannelReady,
                        actionLabel = "渠道设置",
                        onAction = {
                            context.startActivity(container.permissionDiagnostics.alarmChannelSettingsIntent())
                        }
                    )

                    PermissionRow(
                        label = "应用自有 DND 规则",
                        statusText = when (health.appOwnedDndRule) {
                            AppDndRuleStatus.ENABLED -> "已启用"
                            AppDndRuleStatus.DISABLED -> "未启用（T0不自动静音）"
                            AppDndRuleStatus.UNAVAILABLE -> "不可用"
                            AppDndRuleStatus.ERROR -> "异常"
                        },
                        ok = true,
                        actionLabel = null,
                        onAction = {}
                    )

                    PermissionRow(
                        label = "AI 服务状态",
                        statusText = when (health.aiProviderStatus) {
                            AiProviderStatus.CONNECTED -> "已连接"
                            AiProviderStatus.NOT_CONFIGURED -> "未配置（T2接入）"
                            AiProviderStatus.ERROR -> "连接异常"
                        },
                        ok = health.aiProviderStatus == AiProviderStatus.CONNECTED,
                        actionLabel = null,
                        onAction = {}
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("真实测试闹钟与铃声预览", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = testAlarmState.lastStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { container.testAlarmController.scheduleTestAlarm(10) }) {
                            Text("10秒后测试闹钟")
                        }
                        OutlinedButton(onClick = {
                            container.testAlarmController.cancelTestAlarm()
                            container.alarmSoundPlayer.stopAlarmSound()
                        }) {
                            Text("取消/停止")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            if (isPlayingSound) {
                                container.alarmSoundPlayer.stopAlarmSound()
                            } else {
                                container.alarmSoundPlayer.startAlarmSound()
                            }
                        }) {
                            Text(if (isPlayingSound) "停止铃声预览" else "预览闹钟铃声")
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("用户主动通知采样测试", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "开启后仅在内存中保留最近20条通知标题与可见性，支持一键清空。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = samplingActive,
                            onCheckedChange = { container.listenerConnectionTracker.setSamplingActive(it) }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { container.listenerConnectionTracker.clearSamples() }) {
                            Text("一键清空采样 (${samples.size})")
                        }
                    }
                }
            }
        }

        items(samples, key = { it.id }) { item ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "[${item.appLabel}] ${item.title} (${item.visibilityLabel})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = item.textPreview,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = timeFormat.format(Date(item.postedAtMillis)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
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
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = if (ok) "正常" else "需处理",
                tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            Column {
                Text(text = label, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (actionLabel != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel)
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
