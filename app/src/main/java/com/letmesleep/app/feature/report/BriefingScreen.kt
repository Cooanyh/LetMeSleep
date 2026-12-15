package com.letmesleep.app.feature.report

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.ui.components.AnimatedIntCounter
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.NocturneQuickChip
import com.letmesleep.app.ui.components.NocturneStaggerItem
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class EvidencePreviewItem(
    val senderLabel: String,
    val content: String,
    val timeLabel: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefingScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val recentSessions by container.database.restSessionDao().observeRecentSessions(10).collectAsState(initial = emptyList())
    val allEvents by container.database.eventDao().observeRecentEvents().collectAsState(initial = emptyList())
    val allDecisions by container.database.eventDao().observeRecentDecisions().collectAsState(initial = emptyList())
    val allGaps by container.database.coverageGapDao().observeRecent().collectAsState(initial = emptyList())

    var selectedSessionId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(recentSessions) {
        if (selectedSessionId == null || recentSessions.none { it.id == selectedSessionId }) {
            selectedSessionId = recentSessions.firstOrNull()?.id
        }
    }

    val activeDisplaySession = remember(recentSessions, selectedSessionId) {
        recentSessions.firstOrNull { it.id == selectedSessionId } ?: recentSessions.firstOrNull()
    }

    val events = remember(activeDisplaySession?.id, allEvents) {
        val sid = activeDisplaySession?.id
        if (sid == null) allEvents else allEvents.filter { it.sessionId == sid }
    }
    val decisions = remember(activeDisplaySession?.id, allDecisions) {
        val sid = activeDisplaySession?.id
        if (sid == null) allDecisions else allDecisions.filter { it.sessionId == sid }
    }
    val gaps = remember(activeDisplaySession?.id, allGaps) {
        val sid = activeDisplaySession?.id
        if (sid == null) allGaps else allGaps.filter { it.sessionId == sid }
    }

    var selectedEvent by remember { mutableStateOf<EventEntity?>(null) }
    var evidenceItems by remember { mutableStateOf<List<EvidencePreviewItem>>(emptyList()) }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val shortChipFmt = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(selectedEvent?.id) {
        val ev = selectedEvent
        if (ev == null) {
            evidenceItems = emptyList()
        } else {
            val msgs = container.database.eventDao().getEvidenceMessagesForEvent(ev.id)
            evidenceItems = msgs.map { m ->
                EvidencePreviewItem(
                    senderLabel = m.senderLabel,
                    content = container.cipher.decrypt(m.contentEncrypted) ?: "(无法解密)",
                    timeLabel = timeFmt.format(Date(m.receivedAtMillis))
                )
            }
        }
    }

    if (selectedEvent != null) {
        val ev = selectedEvent!!
        ModalBottomSheet(
            onDismissRequest = { selectedEvent = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(ev.title, style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                Text(
                    text = "${UiFormatters.formatRiskLabel(ev.risk)} · ${UiFormatters.formatUrgencyLabel(ev.urgency)} · ${UiFormatters.formatRequiresUser(ev.requiresUser)} · 第${ev.revision}版",
                    style = MaterialTheme.typography.labelMedium,
                    color = IosPalette.IceBlue
                )
                ev.completionDeadlineAtIso?.let {
                    Text("完成截止: $it", style = MaterialTheme.typography.bodySmall, color = IosPalette.Amber)
                }
                Text("分析依据: ${ev.reason}", style = MaterialTheme.typography.bodyMedium, color = IosPalette.LabelSecondary)

                IosGroupedSection(header = "原始证据消息 (${evidenceItems.size})") {
                    if (evidenceItems.isEmpty()) {
                        IosSettingsRow(title = "暂无关联原始消息")
                    } else {
                        evidenceItems.forEachIndexed { idx, item ->
                            if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = item.senderLabel,
                                subtitle = item.content,
                                valueText = item.timeLabel
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                Text("简报", style = MaterialTheme.typography.headlineMedium, color = IosPalette.LabelPrimary)
                Text("休息总结、唤醒依据与安全覆盖状态", style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
            }
        }

        if (recentSessions.size > 1) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(recentSessions, key = { it.id }) { session ->
                        val modeStr = if (session.mode == "NIGHT") "夜间" else "小憩"
                        val label = "$modeStr · ${shortChipFmt.format(Date(session.startAtMillis))}"
                        NocturneQuickChip(
                            label = label,
                            selected = activeDisplaySession?.id == session.id,
                            onClick = { selectedSessionId = session.id }
                        )
                    }
                }
            }
        }

        item {
            AnimatedContent(
                targetState = activeDisplaySession,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "briefing_hero_switch"
            ) { session ->
                NocturneGlassCard(cornerRadiusDp = 20) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (session == null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CompactStatusBadge(
                                    text = "尚无记录",
                                    icon = Icons.Default.NightsStay,
                                    color = IosPalette.IceBlue
                                )
                                Text(
                                    text = "在首页开启一次休息后即可查看总结",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IosPalette.LabelSecondary
                                )
                            }
                        } else {
                            val endMs = session.actualEndAtMillis ?: System.currentTimeMillis()
                            val durationText = UiFormatters.formatDurationChinese(endMs - session.startAtMillis)
                            val isHealthy = session.state != "DEGRADED" && session.state != "FAILED"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "${UiFormatters.formatRestMode(session.mode)} · ${UiFormatters.formatGuardMode(session.guardMode)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = IosPalette.LabelPrimary
                                    )
                                    Text(
                                        text = "时长 $durationText · 开始 ${timeFmt.format(Date(session.startAtMillis))}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IosPalette.LabelSecondary
                                    )
                                }
                                CompactStatusBadge(
                                    text = UiFormatters.formatSessionState(session.state),
                                    icon = if (isHealthy) Icons.Default.CheckCircle else Icons.Default.Error,
                                    color = if (isHealthy) IosPalette.Green else IosPalette.Red
                                )
                            }
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = IosPalette.Separator)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            SummaryCounter("分析事件", events.size, IosPalette.AccentBlue)
                            SummaryCounter("唤醒决策", decisions.size, IosPalette.IceBlue)
                            SummaryCounter("覆盖缺口", gaps.size, if (gaps.isEmpty()) IosPalette.Green else IosPalette.Red)
                        }
                    }
                }
            }
        }

        if (activeDisplaySession != null && events.isEmpty() && gaps.isEmpty()) {
            item {
                NocturneGlassCard(cornerRadiusDp = 18) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CompactStatusBadge(
                            text = "安稳无扰",
                            icon = Icons.Default.CheckCircle,
                            color = IosPalette.Green
                        )
                        Text(
                            text = "本次休息期间未发现需要本人紧急介入的事件，也无值守覆盖缺口。",
                            style = MaterialTheme.typography.bodySmall,
                            color = IosPalette.LabelSecondary
                        )
                    }
                }
            }
        }

        if (gaps.isNotEmpty()) {
            item {
                IosGroupedSection(header = "未覆盖与异常降级 (${gaps.size})") {
                    gaps.take(5).forEachIndexed { idx, gap ->
                        if (idx > 0) IosInsetDivider()
                        IosSettingsRow(
                            icon = Icons.Default.Error,
                            iconTint = IosPalette.Red,
                            title = gap.cause,
                            subtitle = timeFmt.format(Date(gap.startAtMillis)),
                            valueText = UiFormatters.formatRiskLabel(gap.severity),
                            valueColor = IosPalette.Red
                        )
                    }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "事件与待处理事项 (${events.size})",
                footer = if (events.isNotEmpty()) "点击任意事件可查看关联的原始证据消息" else null
            ) {
                if (events.isEmpty()) {
                    IosSettingsRow(title = "暂无事件记录")
                } else {
                    events.forEachIndexed { idx, ev ->
                        if (idx > 0) IosInsetDivider()
                        IosSettingsRow(
                            icon = Icons.Default.Schedule,
                            iconTint = when (ev.risk) {
                                "CRITICAL", "HIGH" -> IosPalette.Red
                                "MEDIUM" -> IosPalette.Amber
                                else -> IosPalette.LabelTertiary
                            },
                            title = "${ev.title} (第${ev.revision}版)",
                            subtitle = "${ev.reason}${ev.completionDeadlineAtIso?.let { " · 截止 $it" }.orEmpty()}",
                            valueText = UiFormatters.formatRiskLabel(ev.risk),
                            valueColor = when (ev.risk) {
                                "CRITICAL", "HIGH" -> IosPalette.Red
                                "MEDIUM" -> IosPalette.Amber
                                else -> IosPalette.LabelSecondary
                            },
                            showChevron = true,
                            onClick = { selectedEvent = ev }
                        )
                    }
                }
            }
        }

        item {
            IosGroupedSection(header = "唤醒与决策时间线 (${decisions.size})") {
                if (decisions.isEmpty()) {
                    IosSettingsRow(title = "暂无决策记录")
                } else {
                    decisions.take(15).forEachIndexed { idx, log ->
                        if (idx > 0) IosInsetDivider()
                        IosSettingsRow(
                            icon = Icons.Default.Alarm,
                            iconTint = if (log.validationStatus == "VALID") IosPalette.AccentBlue else IosPalette.Amber,
                            title = "${UiFormatters.formatWakeAction(log.action)} · 第${log.eventRevision}版",
                            subtitle = "${log.reason} (${log.model} · ${UiFormatters.formatValidationStatus(log.validationStatus)})",
                            valueText = timeFmt.format(Date(log.createdAtMillis))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCounter(label: String, value: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedIntCounter(targetValue = value, style = MaterialTheme.typography.headlineMedium, color = color)
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
    }
}
