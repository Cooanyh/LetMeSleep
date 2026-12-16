package com.letmesleep.app.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.PersistentFollowUpEntity
import com.letmesleep.app.data.session.PreSleepCheckItem
import com.letmesleep.app.data.session.PreSleepCheckReport
import com.letmesleep.app.data.session.PreSleepCheckWindow
import com.letmesleep.app.data.session.PreSleepEvidenceLine
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.NocturneQuickChip
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PreSleepCheckSheet(
    container: AppContainer,
    settings: AppSettings,
    plannedEndAtMillis: Long?,
    selectedMode: RestMode,
    allFollowUps: List<PersistentFollowUpEntity>,
    initialSelectedIds: Set<String>,
    onConfirmSelection: (List<PreSleepCheckItem>) -> Unit,
    onSkipAndProceed: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var window by remember { mutableStateOf(PreSleepCheckWindow.LAST_3_HOURS) }
    var report by remember { mutableStateOf<PreSleepCheckReport?>(null) }
    var loading by remember { mutableStateOf(true) }
    var dismissedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedIds by remember { mutableStateOf(initialSelectedIds) }
    var expandedEvidenceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showFollowUpEditor by remember { mutableStateOf(false) }
    var expandArchived by remember { mutableStateOf(false) }
    var followUpEvidenceMap by remember { mutableStateOf<Map<String, List<PreSleepEvidenceLine>>>(emptyMap()) }
    var feedbackBanner by remember { mutableStateOf("") }

    var newFuTitle by remember { mutableStateOf("") }
    var newFuDate by remember { mutableStateOf(LocalDate.now().plusDays(1).toString()) }
    var newFuTime by remember { mutableStateOf("09:00") }

    val wakeConfig = remember(selectedMode, settings) {
        if (selectedMode == RestMode.NIGHT) {
            WakeCalculationConfig(
                preparationMinutes = settings.nightPrepMinutes,
                safetyBufferMinutes = settings.nightBufferMinutes,
                attentionWindowMinutes = settings.attentionWindowMinutes
            )
        } else {
            WakeCalculationConfig(
                preparationMinutes = settings.napPrepMinutes,
                safetyBufferMinutes = settings.napBufferMinutes,
                attentionWindowMinutes = settings.attentionWindowMinutes
            )
        }
    }

    suspend fun reload() {
        loading = true
        report = container.preSleepCheckRepository.runCheck(
            window = window,
            plannedEndAtMillis = plannedEndAtMillis,
            wakeConfig = wakeConfig,
            settings = settings
        )
        loading = false
    }

    LaunchedEffect(window, plannedEndAtMillis, allFollowUps.size) {
        reload()
    }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val visibleItems = remember(report, dismissedIds) {
        report?.items?.filterNot { it.itemId in dismissedIds }.orEmpty()
    }
    val archivedFollowUps = remember(allFollowUps) {
        allFollowUps.filter { it.status in setOf("EXPIRED", "COMPLETED", "CANCELLED") }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = IosPalette.DeepNightSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("睡前智能检查", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                CompactStatusBadge(
                    text = if (showFollowUpEditor) "收起新增" else "新增跨天关注",
                    icon = Icons.Default.Add,
                    color = IosPalette.IceBlue,
                    onClick = { showFollowUpEditor = !showFollowUpEditor }
                )
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PreSleepCheckWindow.entries) { w ->
                    NocturneQuickChip(
                        label = w.label,
                        selected = window == w,
                        accentColor = IosPalette.AccentBlue,
                        onClick = { window = w }
                    )
                }
            }

            AnimatedVisibility(visible = showFollowUpEditor) {
                NocturneGlassCard(cornerRadiusDp = 14) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("添加持续关注事项", style = MaterialTheme.typography.labelMedium, color = IosPalette.IceBlue)
                        OutlinedTextField(
                            value = newFuTitle,
                            onValueChange = { newFuTitle = it },
                            label = { Text("例如：周五前提交实习报告") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newFuDate,
                                onValueChange = { newFuDate = it },
                                label = { Text("日期 (YYYY-MM-DD)") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = newFuTime,
                                onValueChange = { newFuTime = it },
                                label = { Text("截止 (HH:mm)") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(0.8f),
                                singleLine = true
                            )
                        }
                        Button(
                            enabled = newFuTitle.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    val zone = ZoneId.systemDefault()
                                    val dlIso = runCatching {
                                        val d = LocalDate.parse(newFuDate.trim())
                                        val t = LocalTime.parse(newFuTime.trim())
                                        OffsetDateTime.of(d, t, zone.rules.getOffset(java.time.Instant.now())).toString()
                                    }.getOrNull()
                                    container.preSleepCheckRepository.createManualFollowUp(
                                        title = newFuTitle,
                                        summary = newFuTitle,
                                        deadlineAtIso = dlIso
                                    )
                                    newFuTitle = ""
                                    showFollowUpEditor = false
                                    feedbackBanner = "已加入跨天持续关注"
                                    reload()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("保存持续关注")
                        }
                    }
                }
            }

            if (feedbackBanner.isNotEmpty()) {
                CompactStatusBadge(
                    text = feedbackBanner,
                    icon = Icons.Default.CheckCircle,
                    color = IosPalette.IceBlue
                )
            }

            report?.captureAvailabilityNote?.let { note ->
                NocturneGlassCard(cornerRadiusDp = 12) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = IosPalette.Amber)
                        Text(note, style = MaterialTheme.typography.bodySmall, color = IosPalette.Amber)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (loading) {
                    item {
                        Text("正在本地核查已采集通知与事件...", style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
                    }
                } else if (visibleItems.isEmpty()) {
                    item {
                        IosGroupedSection {
                            IosSettingsRow(
                                icon = Icons.Default.CheckCircle,
                                iconTint = IosPalette.Green,
                                title = "该时间窗内暂无待关注事项",
                                subtitle = "未发现早于起床时间的未处理消息"
                            )
                        }
                    }
                } else {
                    items(visibleItems, key = { it.itemId }) { item ->
                        val isSelected = item.itemId in selectedIds
                        val showEvidence = item.itemId in expandedEvidenceIds
                        NocturneGlassCard(cornerRadiusDp = 16) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = IosPalette.LabelPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = UiFormatters.formatRiskLabel(item.risk),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (item.risk in setOf("HIGH", "CRITICAL")) IosPalette.Red else IosPalette.Amber
                                    )
                                }
                                Text(
                                    text = "来源：${item.sourceLabel} · ${item.statusTags.joinToString(" · ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IosPalette.IceBlue
                                )
                                if (item.deadlineAtMillis != null || item.suggestedLatestWakeAtMillis != null) {
                                    val dlStr = item.deadlineAtMillis?.let { timeFmt.format(Date(it)) } ?: "无"
                                    val wakeStr = item.suggestedLatestWakeAtMillis?.let { timeFmt.format(Date(it)) } ?: "不提前"
                                    Text(
                                        text = "截止：$dlStr | 建议最晚起床：$wakeStr",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (item.conflictsWithRest) IosPalette.Amber else IosPalette.Green
                                    )
                                }
                                Text(item.reason, style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
                                if (item.uncertainty.isNotEmpty()) {
                                    Text(
                                        text = "不确定性：${item.uncertainty.joinToString("；")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IosPalette.LabelTertiary
                                    )
                                }

                                AnimatedVisibility(visible = showEvidence) {
                                    Column(
                                        modifier = Modifier.padding(top = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (item.rawEvidence.isEmpty()) {
                                            Text("暂无关联原始消息", style = MaterialTheme.typography.labelSmall, color = IosPalette.LabelTertiary)
                                        } else {
                                            item.rawEvidence.forEach { ev ->
                                                Text(
                                                    text = "[${timeFmt.format(Date(ev.receivedAtMillis))}] ${ev.senderLabel}: ${ev.content}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = IosPalette.LabelPrimary
                                                )
                                            }
                                        }
                                    }
                                }

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (!item.isCancelledOrResolved) {
                                        NocturneQuickChip(
                                            label = if (isSelected) "已加入值守 ✓" else "加入本次值守",
                                            selected = isSelected,
                                            accentColor = IosPalette.Green,
                                            onClick = {
                                                selectedIds = if (isSelected) selectedIds - item.itemId else selectedIds + item.itemId
                                            }
                                        )
                                        NocturneQuickChip(
                                            label = "标记已处理",
                                            selected = false,
                                            accentColor = IosPalette.IceBlue,
                                            onClick = {
                                                scope.launch {
                                                    container.preSleepCheckRepository.markItemHandled(item)
                                                    selectedIds = selectedIds - item.itemId
                                                    feedbackBanner = "已标记处理"
                                                    reload()
                                                }
                                            }
                                        )
                                        if (item.followUpId != null) {
                                            NocturneQuickChip(
                                                label = "延后1天截止",
                                                selected = false,
                                                accentColor = IosPalette.Amber,
                                                onClick = {
                                                    scope.launch {
                                                        val baseDt = item.deadlineAtIso?.let {
                                                            runCatching { OffsetDateTime.parse(it) }.getOrNull()
                                                        } ?: OffsetDateTime.now().plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0)
                                                        val nextDt = baseDt.plusDays(1)
                                                        container.database.persistentFollowUpDao().updateDeadline(
                                                            id = item.followUpId,
                                                            deadlineAtIso = nextDt.toString(),
                                                            deadlineAtMillis = nextDt.toInstant().toEpochMilli(),
                                                            updatedAtMillis = System.currentTimeMillis()
                                                        )
                                                        feedbackBanner = "已更新持续事项截止时间"
                                                        reload()
                                                    }
                                                }
                                            )
                                            NocturneQuickChip(
                                                label = "取消关注",
                                                selected = false,
                                                accentColor = IosPalette.Red,
                                                onClick = {
                                                    scope.launch {
                                                        container.database.persistentFollowUpDao().updateStatus(
                                                            id = item.followUpId,
                                                            status = "CANCELLED",
                                                            updatedAtMillis = System.currentTimeMillis()
                                                        )
                                                        selectedIds = selectedIds - item.itemId
                                                        feedbackBanner = "已取消持续关注"
                                                        reload()
                                                    }
                                                }
                                            )
                                        } else {
                                            NocturneQuickChip(
                                                label = "持续关注",
                                                selected = false,
                                                accentColor = IosPalette.AuroraViolet,
                                                onClick = {
                                                    scope.launch {
                                                        container.preSleepCheckRepository.promoteToFollowUp(item)
                                                        feedbackBanner = "已加入跨天持续关注"
                                                        reload()
                                                    }
                                                }
                                            )
                                        }
                                    }
                                    NocturneQuickChip(
                                        label = "忽略本次",
                                        selected = false,
                                        accentColor = IosPalette.LabelSecondary,
                                        onClick = {
                                            dismissedIds = dismissedIds + item.itemId
                                            selectedIds = selectedIds - item.itemId
                                        }
                                    )
                                    NocturneQuickChip(
                                        label = if (showEvidence) "收起证据" else "查看原始证据",
                                        selected = showEvidence,
                                        accentColor = IosPalette.AccentBlue,
                                        onClick = {
                                            expandedEvidenceIds = if (showEvidence) expandedEvidenceIds - item.itemId else expandedEvidenceIds + item.itemId
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (archivedFollowUps.isNotEmpty()) {
                    item {
                        IosGroupedSection {
                            IosSettingsRow(
                                icon = Icons.Default.Schedule,
                                iconTint = IosPalette.LabelSecondary,
                                title = if (expandArchived) "收起已归档持续事项" else "已归档/过期持续事项 (${archivedFollowUps.size})",
                                onClick = { expandArchived = !expandArchived },
                                trailing = {
                                    Icon(
                                        imageVector = if (expandArchived) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        tint = IosPalette.LabelSecondary
                                    )
                                }
                            )
                            AnimatedVisibility(visible = expandArchived) {
                                Column {
                                    archivedFollowUps.forEach { fu ->
                                        IosInsetDivider()
                                        val fuEvidence = followUpEvidenceMap[fu.id]
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = "${fu.title} [${fu.status}]",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = IosPalette.LabelSecondary
                                            )
                                            fu.lastEvaluationNote?.let {
                                                Text(it, style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelTertiary)
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (fu.sourceEventId != null) {
                                                    TextButton(onClick = {
                                                        scope.launch {
                                                            followUpEvidenceMap = followUpEvidenceMap + (fu.id to container.preSleepCheckRepository.loadFollowUpEvidence(fu))
                                                        }
                                                    }) { Text("查看原来源") }
                                                }
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        container.database.persistentFollowUpDao().deleteById(fu.id)
                                                    }
                                                }) { Text("删除", color = IosPalette.Red) }
                                            }
                                            fuEvidence?.forEach { line ->
                                                Text(
                                                    text = "${line.senderLabel}: ${line.content}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = IosPalette.LabelPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val chosenItems = visibleItems.filter { it.itemId in selectedIds && !it.isCancelledOrResolved }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSkipAndProceed,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("跳过并开始休息")
                }
                Button(
                    onClick = { onConfirmSelection(chosenItems) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IosPalette.AccentBlue),
                    modifier = Modifier.weight(1.2f).height(48.dp)
                ) {
                    Text(if (chosenItems.isEmpty()) "确认并继续" else "带入 ${chosenItems.size} 项休息")
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
