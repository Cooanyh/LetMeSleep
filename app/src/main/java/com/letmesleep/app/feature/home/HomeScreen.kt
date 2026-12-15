package com.letmesleep.app.feature.home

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    container: AppContainer,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val activeSession by container.database.restSessionDao().observeActiveSession().collectAsState(initial = null)
    val activePlans by container.database.wakePlanDao().observeActivePlans().collectAsState(initial = emptyList())
    val dndRuleStatus by container.dndController.ruleStatus.collectAsState()
    val aiStatus by container.aiProvider.status.collectAsState()

    val health = remember(activeSession, dndRuleStatus, aiStatus) {
        container.permissionDiagnostics.inspect(dndRuleStatus, aiStatus)
    }

    var selectedMode by remember { mutableStateOf(RestMode.NIGHT) }
    var selectedGuard by remember { mutableStateOf(GuardMode.SHADOW) }
    var nightWakeHour by remember { mutableIntStateOf(7) }
    var nightWakeMinute by remember { mutableIntStateOf(30) }
    var nightManualEnd by remember { mutableStateOf(false) }

    var napDurationMin by remember { mutableIntStateOf(30) }
    var customNapInput by remember { mutableStateOf("") }
    var actionFeedback by remember { mutableStateOf("") }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("我要睡觉 · 值守控制台", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = "你负责休息，我负责留意世界",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onOpenDiagnostics) {
                    Text("系统诊断")
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "系统健康: ${health.overallHealth.name} | 真实值守: ${if (health.canStartRealGuard) "可用" else "受限(仅影子模式)"}",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (health.canStartRealGuard) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                    if (health.blockingReasons.isNotEmpty()) {
                        Text(
                            text = "未就绪项: ${health.blockingReasons.joinToString("；")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "待执行唤醒计划: ${activePlans.size} | 自有勿扰规则: ${dndRuleStatus.name}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (activeSession != null) {
            val session = activeSession!!
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "当前进行中: ${if (session.mode == "NIGHT") "夜间睡眠" else "小憩"} (${session.guardMode})",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text("状态: ${session.state} | 开始于: ${timeFmt.format(Date(session.startAtMillis))}")
                        Text(
                            text = if (session.plannedEndAtMillis != null) {
                                "计划结束: ${timeFmt.format(Date(session.plannedEndAtMillis))}"
                            } else {
                                "手动结束（已设最长安全保护时限）"
                            }
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    container.restSessionManager.endActiveSession()
                                    actionFeedback = "会话已结束，已撤销待执行闹钟与本应用勿扰规则。"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("结束休息并生成简报")
                        }
                    }
                }
            }
        } else {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("开启新休息会话", style = MaterialTheme.typography.titleMedium)

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = selectedMode == RestMode.NIGHT,
                                onClick = { selectedMode = RestMode.NIGHT },
                                label = { Text("夜间睡眠") }
                            )
                            FilterChip(
                                selected = selectedMode == RestMode.NAP,
                                onClick = { selectedMode = RestMode.NAP },
                                label = { Text("短时小憩") }
                            )
                        }

                        if (selectedMode == RestMode.NIGHT) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !nightManualEnd,
                                    onClick = { nightManualEnd = false },
                                    label = { Text("指定起床时间") }
                                )
                                FilterChip(
                                    selected = nightManualEnd,
                                    onClick = { nightManualEnd = true },
                                    label = { Text("手动结束(含保护上限)") }
                                )
                            }
                            if (!nightManualEnd) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("预计起床: %02d:%02d".format(nightWakeHour, nightWakeMinute))
                                    OutlinedButton(onClick = { nightWakeHour = (nightWakeHour + 1) % 24 }) { Text("+1h") }
                                    OutlinedButton(onClick = { nightWakeMinute = (nightWakeMinute + 15) % 60 }) { Text("+15m") }
                                }
                            }
                        } else {
                            Text("小憩时长（分钟）", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(15, 20, 30, 45, 60, 90).take(4).forEach { mins ->
                                    FilterChip(
                                        selected = napDurationMin == mins && customNapInput.isBlank(),
                                        onClick = {
                                            napDurationMin = mins
                                            customNapInput = ""
                                        },
                                        label = { Text("${mins}m") }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(60, 90).forEach { mins ->
                                    FilterChip(
                                        selected = napDurationMin == mins && customNapInput.isBlank(),
                                        onClick = {
                                            napDurationMin = mins
                                            customNapInput = ""
                                        },
                                        label = { Text("${mins}m") }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = customNapInput,
                                onValueChange = { customNapInput = it.filter(Char::isDigit) },
                                label = { Text("自定义小憩时长（分钟，可选）") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }

                        Text("运行模式", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = selectedGuard == GuardMode.SHADOW,
                                onClick = { selectedGuard = GuardMode.SHADOW },
                                label = { Text("影子模式 (仅记录模拟决策)") }
                            )
                            FilterChip(
                                selected = selectedGuard == GuardMode.REAL,
                                enabled = health.canStartRealGuard,
                                onClick = { selectedGuard = GuardMode.REAL },
                                label = { Text("真实值守 (DND+真实响铃)") }
                            )
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    val plannedEnd = when (selectedMode) {
                                        RestMode.NIGHT -> {
                                            if (nightManualEnd) null else nextOccurrenceMillis(nightWakeHour, nightWakeMinute)
                                        }
                                        RestMode.NAP -> {
                                            val mins = (customNapInput.toIntOrNull() ?: napDurationMin).coerceIn(1, 360)
                                            System.currentTimeMillis() + mins * 60_000L
                                        }
                                    }
                                    val res = container.restSessionManager.startSession(
                                        mode = selectedMode,
                                        requestedGuardMode = selectedGuard,
                                        plannedEndAtMillis = plannedEnd
                                    )
                                    actionFeedback = res.fold(
                                        onSuccess = { "已启动 ${it.mode} (${it.guardMode}) 会话" },
                                        onFailure = { "启动失败: ${it.message}" }
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("开始休息")
                        }
                    }
                }
            }
        }

        if (actionFeedback.isNotEmpty()) {
            item {
                Text(actionFeedback, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        if (activePlans.isNotEmpty()) {
            item {
                Text("已调度唤醒计划 (${activePlans.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(activePlans, key = { it.id }) { plan ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("${plan.title} · ${timeFmt.format(Date(plan.targetAtMillis))}", style = MaterialTheme.typography.titleSmall)
                        Text("${plan.planType} | rev=${plan.revision} | 状态=${plan.state}", style = MaterialTheme.typography.bodySmall)
                        Text(plan.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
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
