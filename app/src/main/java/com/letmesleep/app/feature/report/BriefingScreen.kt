package com.letmesleep.app.feature.report

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.ui.components.AnimatedIntCounter
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.NocturneQuickChip
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class EvidencePreviewItem(
    val senderLabel: String,
    val content: String,
    val timeLabel: String
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    var selectedDecision by remember { mutableStateOf<DecisionLogEntity?>(null) }
    var selectedGap by remember { mutableStateOf<CoverageGapEntity?>(null) }

    val activeEvidenceEventId = selectedEvent?.id ?: selectedDecision?.eventId
    var evidenceItems by remember { mutableStateOf<List<EvidencePreviewItem>>(emptyList()) }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val clockOnlyFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val shortChipFmt = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(activeEvidenceEventId) {
        val eid = activeEvidenceEventId
        if (eid == null) {
            evidenceItems = emptyList()
        } else {
            evidenceItems = withContext(Dispatchers.IO) {
                val msgs = container.database.eventDao().getEvidenceMessagesForEvent(eid)
                msgs.map { m ->
                    EvidencePreviewItem(
                        senderLabel = m.senderLabel,
                        content = container.cipher.decrypt(m.contentEncrypted) ?: "(无法解密)",
                        timeLabel = timeFmt.format(Date(m.receivedAtMillis))
                    )
                }
            }
        }
    }

    if (selectedEvent != null) {
        val ev = selectedEvent!!
        val latestDecisionForEvent = remember(ev.id, decisions) {
            decisions.firstOrNull { it.eventId == ev.id }
        }
        val completionFriendly = UiFormatters.formatIsoToFriendlyLocal(ev.completionDeadlineAtIso)
        val interventionFriendly = UiFormatters.formatIsoToFriendlyLocal(ev.interventionDeadlineAtIso)

        ModalBottomSheet(
            onDismissRequest = { selectedEvent = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(ev.title, style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactStatusBadge(
                        text = UiFormatters.formatRiskLabel(ev.risk),
                        icon = Icons.Default.Schedule,
                        color = riskColor(ev.risk)
                    )
                    CompactStatusBadge(
                        text = UiFormatters.formatUrgencyLabel(ev.urgency),
                        icon = Icons.Default.Alarm,
                        color = IosPalette.IceBlue
                    )
                    CompactStatusBadge(
                        text = UiFormatters.formatRequiresUser(ev.requiresUser),
                        icon = Icons.Default.CheckCircle,
                        color = if (ev.requiresUser == "YES") IosPalette.Amber else IosPalette.Green
                    )
                }

                if (latestDecisionForEvent != null) {
                    NocturneGlassCard(cornerRadiusDp = 16) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("最终处理结论", style = MaterialTheme.typography.labelMedium, color = IosPalette.IceBlue)
                            Text(
                                text = UiFormatters.friendlyDecisionSummary(
                                    latestDecisionForEvent.action,
                                    latestDecisionForEvent.targetWakeAtMillis
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = IosPalette.LabelPrimary
                            )
                        }
                    }
                }

                if (completionFriendly != null || interventionFriendly != null || ev.estimatedMaxMinutes != null) {
                    IosGroupedSection(header = "时间与耗时评估") {
                        var hasPrev = false
                        if (completionFriendly != null) {
                            IosSettingsRow(
                                title = "任务完成截止",
                                valueText = completionFriendly,
                                valueColor = IosPalette.Amber
                            )
                            hasPrev = true
                        }
                        if (interventionFriendly != null) {
                            if (hasPrev) IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = "最晚介入时间",
                                valueText = interventionFriendly,
                                valueColor = IosPalette.IceBlue
                            )
                            hasPrev = true
                        }
                        ev.estimatedMaxMinutes?.let { mins ->
                            if (hasPrev) IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = "预估处理耗时上限",
                                valueText = "${mins} 分钟"
                            )
                        }
                    }
                }

                IosGroupedSection(header = "AI 分析依据（完整）") {
                    Text(
                        text = UiFormatters.humanizeText(ev.reason).ifBlank { "暂无详细分析依据" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = IosPalette.LabelPrimary,
                        modifier = Modifier.padding(16.dp)
                    )
                }

                EvidenceSection(evidenceItems = evidenceItems)

                Text(
                    text = "最近更新于 ${timeFmt.format(Date(ev.updatedAtMillis))} · 第 ${ev.revision} 次上下文更新",
                    style = MaterialTheme.typography.labelSmall,
                    color = IosPalette.LabelTertiary
                )
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    if (selectedDecision != null) {
        val log = selectedDecision!!
        val parsed = remember(log.id, log.reason) { UiFormatters.parseDecisionParts(log.reason) }
        val summary = remember(log.id, log.action, log.targetWakeAtMillis) {
            UiFormatters.friendlyDecisionSummary(log.action, log.targetWakeAtMillis)
        }

        ModalBottomSheet(
            onDismissRequest = { selectedDecision = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("唤醒决策细则", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                    CompactStatusBadge(
                        text = UiFormatters.formatWakeAction(log.action),
                        icon = Icons.Default.Alarm,
                        color = if (log.action.contains("WAKE")) IosPalette.Amber else IosPalette.IceBlue
                    )
                }

                NocturneGlassCard(cornerRadiusDp = 16) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("一句话结论", style = MaterialTheme.typography.labelMedium, color = IosPalette.IceBlue)
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.titleMedium,
                            color = IosPalette.LabelPrimary
                        )
                    }
                }

                IosGroupedSection(header = "1. AI 为什么这么判断") {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = IosPalette.AccentBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = parsed.aiAnalysis,
                            style = MaterialTheme.typography.bodyMedium,
                            color = IosPalette.LabelPrimary
                        )
                    }
                }

                IosGroupedSection(header = "2. 唤醒时间怎么算出来的") {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = IosPalette.MoonlightGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = parsed.wakeCalculation,
                            style = MaterialTheme.typography.bodyMedium,
                            color = IosPalette.LabelPrimary
                        )
                    }
                }

                IosGroupedSection(header = "3. 命中的来源规则") {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Rule,
                            contentDescription = null,
                            tint = IosPalette.Green,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = parsed.policyTrace,
                            style = MaterialTheme.typography.bodyMedium,
                            color = IosPalette.LabelPrimary
                        )
                    }
                }

                EvidenceSection(evidenceItems = evidenceItems)

                IosGroupedSection(header = "审计记录") {
                    IosSettingsRow(title = "使用模型", valueText = log.model)
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "安全校验",
                        valueText = UiFormatters.formatValidationStatus(log.validationStatus),
                        valueColor = if (log.validationStatus == "VALID") IosPalette.Green else IosPalette.Amber
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(title = "记录时间", valueText = timeFmt.format(Date(log.createdAtMillis)))
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    if (selectedGap != null) {
        val gap = selectedGap!!
        ModalBottomSheet(
            onDismissRequest = { selectedGap = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("未覆盖与异常降级详情", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                IosGroupedSection(header = "异常说明") {
                    Text(
                        text = gap.cause,
                        style = MaterialTheme.typography.bodyMedium,
                        color = IosPalette.LabelPrimary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                IosGroupedSection(header = "时间与等级") {
                    IosSettingsRow(title = "严重等级", valueText = UiFormatters.formatRiskLabel(gap.severity), valueColor = IosPalette.Red)
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(title = "发生时间", valueText = timeFmt.format(Date(gap.startAtMillis)))
                    gap.endAtMillis?.let { end ->
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "恢复时间", valueText = timeFmt.format(Date(end)))
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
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
                IosGroupedSection(
                    header = "未覆盖与异常降级 (${gaps.size})",
                    footer = "点击可查看完整异常详情"
                ) {
                    gaps.take(5).forEachIndexed { idx, gap ->
                        if (idx > 0) IosInsetDivider()
                        IosSettingsRow(
                            icon = Icons.Default.Error,
                            iconTint = IosPalette.Red,
                            title = gap.cause,
                            subtitle = timeFmt.format(Date(gap.startAtMillis)),
                            valueText = UiFormatters.formatRiskLabel(gap.severity),
                            valueColor = IosPalette.Red,
                            showChevron = true,
                            onClick = { selectedGap = gap }
                        )
                    }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "事件与待处理事项 (${events.size})",
                footer = if (events.isNotEmpty()) "点击任意事件可查看完整 AI 分析与原始微信/QQ消息" else null
            ) {
                if (events.isEmpty()) {
                    IosSettingsRow(title = "暂无事件记录")
                } else {
                    events.forEachIndexed { idx, ev ->
                        if (idx > 0) IosInsetDivider()
                        val deadlineText = UiFormatters.formatIsoToFriendlyLocal(ev.completionDeadlineAtIso)
                        val needUserText = UiFormatters.formatRequiresUser(ev.requiresUser)
                        val reasonPreview = UiFormatters.humanizeText(ev.reason)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedEvent = ev }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = ev.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = IosPalette.LabelPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = UiFormatters.formatRiskLabel(ev.risk),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = riskColor(ev.risk)
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "查看细则",
                                        tint = IosPalette.LabelTertiary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = reasonPreview,
                                style = MaterialTheme.typography.bodySmall,
                                color = IosPalette.LabelSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (deadlineText != null) "$needUserText · 截止 $deadlineText" else needUserText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (deadlineText != null) IosPalette.Amber else IosPalette.LabelTertiary
                            )
                        }
                    }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "唤醒与决策时间线 (${decisions.size})",
                footer = if (decisions.isNotEmpty()) "点击任意决策可查看算时过程、命中规则与原消息" else null
            ) {
                if (decisions.isEmpty()) {
                    IosSettingsRow(title = "暂无决策记录")
                } else {
                    decisions.take(15).forEachIndexed { idx, log ->
                        if (idx > 0) IosInsetDivider()
                        val parsed = UiFormatters.parseDecisionParts(log.reason)
                        val actionTitle = buildString {
                            append(UiFormatters.formatWakeAction(log.action))
                            if (log.targetWakeAtMillis != null && log.action.contains("WAKE")) {
                                append(" · ")
                                append(clockOnlyFmt.format(Date(log.targetWakeAtMillis)))
                            }
                        }
                        IosSettingsRow(
                            icon = Icons.Default.Alarm,
                            iconTint = if (log.action.contains("WAKE")) IosPalette.Amber else IosPalette.AccentBlue,
                            title = actionTitle,
                            subtitle = parsed.aiAnalysis,
                            valueText = timeFmt.format(Date(log.createdAtMillis)),
                            showChevron = true,
                            onClick = { selectedDecision = log }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EvidenceSection(evidenceItems: List<EvidencePreviewItem>) {
    IosGroupedSection(header = "关联原始消息 (${evidenceItems.size})") {
        if (evidenceItems.isEmpty()) {
            IosSettingsRow(title = "暂无关联原始消息")
        } else {
            evidenceItems.forEachIndexed { idx, item ->
                if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.senderLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = IosPalette.LabelPrimary
                        )
                        Text(
                            text = item.timeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = IosPalette.LabelTertiary
                        )
                    }
                    Text(
                        text = item.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = IosPalette.LabelSecondary
                    )
                }
            }
        }
    }
}

private fun riskColor(risk: String): Color = when (risk) {
    "CRITICAL", "HIGH" -> IosPalette.Red
    "MEDIUM" -> IosPalette.Amber
    else -> IosPalette.LabelSecondary
}

@Composable
private fun SummaryCounter(label: String, value: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedIntCounter(targetValue = value, style = MaterialTheme.typography.headlineMedium, color = color)
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
    }
}
