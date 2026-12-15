package com.letmesleep.app.feature.home

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.ui.components.AmbientRestOrb
import com.letmesleep.app.ui.components.GlassCard
import com.letmesleep.app.ui.components.PillTone
import com.letmesleep.app.ui.components.SegmentedPillSelector
import com.letmesleep.app.ui.components.StatusPill
import com.letmesleep.app.ui.theme.LetMeSleepPalette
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
    val clockFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    val isNightActive = if (activeSession != null) activeSession!!.mode == RestMode.NIGHT.name else selectedMode == RestMode.NIGHT
    val activeAccent = if (isNightActive) LetMeSleepPalette.MoonlightGold else LetMeSleepPalette.DawnTeal

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "我要睡觉",
                        style = MaterialTheme.typography.headlineSmall,
                        color = LetMeSleepPalette.TextPrimary
                    )
                    Text(
                        text = "你负责休息，我负责留意世界",
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextSecondary
                    )
                }
                StatusPill(
                    text = if (health.canStartRealGuard) "系统健康" else "诊断权限",
                    icon = if (health.canStartRealGuard) Icons.Default.CheckCircle else Icons.Default.Warning,
                    tone = if (health.canStartRealGuard) PillTone.HEALTHY else PillTone.WARNING,
                    onClick = onOpenDiagnostics
                )
            }
        }

        if (activeSession != null) {
            val session = activeSession!!
            val isReal = session.guardMode == GuardMode.REAL.name
            val primaryDisplay = session.plannedEndAtMillis?.let { clockFmt.format(Date(it)) } ?: "手动结束"
            val secondaryDisplay = if (session.plannedEndAtMillis != null) {
                "${if (session.mode == "NIGHT") "夜间睡眠" else "短时小憩"} · 预计结束时间"
            } else {
                "夜间值守中 · 已设安全上限"
            }

            item {
                GlassCard(borderColor = activeAccent.copy(alpha = 0.45f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = if (isReal) "真实值守中" else "影子模式值守中",
                            icon = if (isReal) Icons.Default.Shield else Icons.Default.Visibility,
                            tone = if (isReal) PillTone.HEALTHY else PillTone.INFO
                        )
                        StatusPill(
                            text = session.state,
                            icon = Icons.Default.NightsStay,
                            tone = PillTone.NEUTRAL
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    AmbientRestOrb(
                        isNight = session.mode == RestMode.NIGHT.name,
                        isActive = true,
                        primaryText = primaryDisplay,
                        secondaryText = secondaryDisplay
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        MetricTile(label = "开始时间", value = clockFmt.format(Date(session.startAtMillis)))
                        MetricTile(label = "待响闹钟", value = "${activePlans.size} 个")
                        MetricTile(label = "自有勿扰", value = dndRuleStatus.name)
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Button(
                        onClick = {
                            scope.launch {
                                container.restSessionManager.endActiveSession()
                                actionFeedback = "会话已结束，已撤销待执行闹钟与本应用勿扰规则。"
                            }
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LetMeSleepPalette.CoralError,
                            contentColor = Color(0xFF1F0606)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text("结束休息并生成简报", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        } else {
            val effectiveNapMin = customNapInput.toIntOrNull()?.coerceIn(1, 360) ?: napDurationMin
            val heroPrimary = when {
                selectedMode == RestMode.NIGHT && !nightManualEnd -> "%02d:%02d".format(nightWakeHour, nightWakeMinute)
                selectedMode == RestMode.NIGHT && nightManualEnd -> "自然醒"
                else -> "${effectiveNapMin} 分钟"
            }
            val heroSecondary = when {
                selectedMode == RestMode.NIGHT && !nightManualEnd -> "计划起床时间 · 夜间深度值守"
                selectedMode == RestMode.NIGHT && nightManualEnd -> "手动结束 · 含最长安全保护"
                else -> "短时小憩 · 独立阈值与缓冲"
            }

            item {
                GlassCard(borderColor = activeAccent.copy(alpha = 0.3f)) {
                    SegmentedPillSelector(
                        options = listOf("夜间睡眠", "短时小憩"),
                        selectedIndex = if (selectedMode == RestMode.NIGHT) 0 else 1,
                        accentColor = activeAccent,
                        onSelect = { idx ->
                            selectedMode = if (idx == 0) RestMode.NIGHT else RestMode.NAP
                        }
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    AmbientRestOrb(
                        isNight = selectedMode == RestMode.NIGHT,
                        isActive = false,
                        primaryText = heroPrimary,
                        secondaryText = heroSecondary
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    if (selectedMode == RestMode.NIGHT) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = !nightManualEnd,
                                onClick = { nightManualEnd = false },
                                label = { Text("指定起床") },
                                modifier = Modifier.weight(1f),
                                colors = chipColors(activeAccent)
                            )
                            FilterChip(
                                selected = nightManualEnd,
                                onClick = { nightManualEnd = true },
                                label = { Text("自然醒(含上限)") },
                                modifier = Modifier.weight(1f),
                                colors = chipColors(activeAccent)
                            )
                        }

                        if (!nightManualEnd) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(6 to 30, 7 to 0, 7 to 30, 8 to 0).forEach { (h, m) ->
                                    val chosen = nightWakeHour == h && nightWakeMinute == m
                                    FilterChip(
                                        selected = chosen,
                                        onClick = {
                                            nightWakeHour = h
                                            nightWakeMinute = m
                                        },
                                        label = { Text("%02d:%02d".format(h, m)) },
                                        modifier = Modifier.weight(1f),
                                        colors = chipColors(activeAccent)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { nightWakeHour = (nightWakeHour + 1) % 24 },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text("+1 小时")
                                }
                                OutlinedButton(
                                    onClick = { nightWakeMinute = (nightWakeMinute + 15) % 60 },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text("+15 分钟")
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(15, 20, 30, 45).forEach { mins ->
                                FilterChip(
                                    selected = napDurationMin == mins && customNapInput.isBlank(),
                                    onClick = {
                                        napDurationMin = mins
                                        customNapInput = ""
                                    },
                                    label = { Text("${mins}m") },
                                    modifier = Modifier.weight(1f),
                                    colors = chipColors(activeAccent)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(60, 90).forEach { mins ->
                                FilterChip(
                                    selected = napDurationMin == mins && customNapInput.isBlank(),
                                    onClick = {
                                        napDurationMin = mins
                                        customNapInput = ""
                                    },
                                    label = { Text("${mins}m") },
                                    modifier = Modifier.weight(1f),
                                    colors = chipColors(activeAccent)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedTextField(
                            value = customNapInput,
                            onValueChange = { customNapInput = it.filter(Char::isDigit) },
                            label = { Text("自定义小憩时长（分钟，可选）") },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "值守模式",
                        style = MaterialTheme.typography.labelMedium,
                        color = LetMeSleepPalette.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedGuard == GuardMode.SHADOW,
                            onClick = { selectedGuard = GuardMode.SHADOW },
                            leadingIcon = {
                                Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("影子模式") },
                            modifier = Modifier.weight(1f),
                            colors = chipColors(activeAccent)
                        )
                        FilterChip(
                            selected = selectedGuard == GuardMode.REAL,
                            enabled = health.canStartRealGuard,
                            onClick = { selectedGuard = GuardMode.REAL },
                            leadingIcon = {
                                Icon(
                                    if (health.canStartRealGuard) Icons.Default.Shield else Icons.Default.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("真实值守") },
                            modifier = Modifier.weight(1f),
                            colors = chipColors(activeAccent)
                        )
                    }

                    if (!health.canStartRealGuard) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = LetMeSleepPalette.WarningAmberSoft,
                            border = BorderStroke(1.dp, LetMeSleepPalette.WarningAmber.copy(alpha = 0.35f)),
                            onClick = onOpenDiagnostics
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = "真实值守未就绪",
                                    tint = LetMeSleepPalette.WarningAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "未满足真实值守权限，当前仅开放影子模式。点此进入诊断授权 →",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LetMeSleepPalette.WarningAmber
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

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
                                    onSuccess = { "已启动 ${if (it.mode == "NIGHT") "夜间睡眠" else "小憩"} (${it.guardMode}) 会话" },
                                    onFailure = { "启动失败: ${it.message}" }
                                )
                            }
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = activeAccent,
                            contentColor = Color(0xFF0A0F1A)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Text(
                            text = if (selectedGuard == GuardMode.REAL) "开启真实值守" else "开启影子值守",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        if (actionFeedback.isNotEmpty()) {
            item {
                StatusPill(
                    text = actionFeedback,
                    icon = Icons.Default.NotificationsActive,
                    tone = PillTone.INFO
                )
            }
        }

        if (activePlans.isNotEmpty()) {
            item {
                Text(
                    text = "待执行唤醒计划 (${activePlans.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = LetMeSleepPalette.TextPrimary
                )
            }
            items(activePlans, key = { it.id }) { plan ->
                GlassCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.Alarm,
                                contentDescription = null,
                                tint = activeAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = plan.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = LetMeSleepPalette.TextPrimary
                            )
                        }
                        Text(
                            text = timeFmt.format(Date(plan.targetAtMillis)),
                            style = MaterialTheme.typography.labelLarge,
                            color = activeAccent
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = plan.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${plan.planType} · rev=${plan.revision} · ${plan.state}",
                        style = MaterialTheme.typography.labelSmall,
                        color = LetMeSleepPalette.TextMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = LetMeSleepPalette.TextPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = LetMeSleepPalette.TextMuted
        )
    }
}

@Composable
private fun chipColors(accent: Color) = FilterChipDefaults.filterChipColors(
    selectedContainerColor = accent.copy(alpha = 0.22f),
    selectedLabelColor = accent,
    selectedLeadingIconColor = accent,
    containerColor = LetMeSleepPalette.DeepSky.copy(alpha = 0.6f),
    labelColor = LetMeSleepPalette.TextSecondary
)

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
