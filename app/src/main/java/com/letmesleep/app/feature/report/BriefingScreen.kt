package com.letmesleep.app.feature.report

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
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
    val latestSession by container.database.restSessionDao().observeLatestSession().collectAsState(initial = null)
    val allEvents by container.database.eventDao().observeRecentEvents().collectAsState(initial = emptyList())
    val allDecisions by container.database.eventDao().observeRecentDecisions().collectAsState(initial = emptyList())
    val allGaps by container.database.coverageGapDao().observeRecent().collectAsState(initial = emptyList())

    val events = remember(latestSession?.id, allEvents) {
        val sid = latestSession?.id
        if (sid == null) allEvents else allEvents.filter { it.sessionId == sid }
    }
    val decisions = remember(latestSession?.id, allDecisions) {
        val sid = latestSession?.id
        if (sid == null) allDecisions else allDecisions.filter { it.sessionId == sid }
    }
    val gaps = remember(latestSession?.id, allGaps) {
        val sid = latestSession?.id
        if (sid == null) allGaps else allGaps.filter { it.sessionId == sid }
    }

    var selectedEvent by remember { mutableStateOf<EventEntity?>(null) }
    var evidenceItems by remember { mutableStateOf<List<EvidencePreviewItem>>(emptyList()) }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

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
            containerColor = IosPalette.GroupedSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(ev.title, style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                Text(
                    text = "风险 ${ev.risk} · 紧迫度 ${ev.urgency} · 需本人 ${ev.requiresUser} · rev ${ev.revision}",
                    style = MaterialTheme.typography.labelMedium,
                    color = IosPalette.AccentBlue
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
                Text("晨间与小憩结束摘要、唤醒依据与缺口", style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
            }
        }

        item {
            IosGroupedSection {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    SummaryCounter("事件", events.size.toString(), IosPalette.AccentBlue)
                    SummaryCounter("决策", decisions.size.toString(), IosPalette.IceBlue)
                    SummaryCounter("缺口", gaps.size.toString(), if (gaps.isEmpty()) IosPalette.Green else IosPalette.Red)
                }
            }
        }

        item {
            IosGroupedSection(header = "最近休息会话") {
                if (latestSession == null) {
                    IosSettingsRow(title = "尚无休息会话记录", subtitle = "在首页开启一次休息后即可在此查看")
                } else {
                    val s = latestSession!!
                    IosSettingsRow(
                        icon = Icons.Default.NightsStay,
                        iconTint = IosPalette.AccentBlue,
                        title = "${if (s.mode == "NIGHT") "夜间睡眠" else "短时小憩"} (${s.guardMode})",
                        subtitle = "开始 ${timeFmt.format(Date(s.startAtMillis))}" +
                            (s.actualEndAtMillis?.let { " · 结束 ${timeFmt.format(Date(it))}" } ?: " · 进行中"),
                        valueText = s.state,
                        valueColor = if (s.state == "DEGRADED" || s.state == "FAILED") IosPalette.Red else IosPalette.Green
                    )
                }
            }
        }

        if (gaps.isNotEmpty()) {
            item {
                IosGroupedSection(header = "未覆盖与异常降级") {
                    gaps.take(5).forEachIndexed { idx, gap ->
                        if (idx > 0) IosInsetDivider()
                        IosSettingsRow(
                            icon = Icons.Default.Error,
                            iconTint = IosPalette.Red,
                            title = gap.cause,
                            subtitle = timeFmt.format(Date(gap.startAtMillis)),
                            valueText = gap.severity,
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
                            title = "${ev.title} (rev ${ev.revision})",
                            subtitle = "${ev.reason}${ev.completionDeadlineAtIso?.let { " · 截止 $it" }.orEmpty()}",
                            valueText = ev.risk,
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
                            title = "${log.action} · rev ${log.eventRevision}",
                            subtitle = "${log.reason} (${log.model})",
                            valueText = timeFmt.format(Date(log.createdAtMillis))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCounter(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, style = MaterialTheme.typography.headlineMedium, color = color)
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
    }
}
