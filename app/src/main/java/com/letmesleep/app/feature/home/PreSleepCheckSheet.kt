package com.letmesleep.app.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.PersistentFollowUpEntity
import com.letmesleep.app.data.session.PreSleepCheckItem
import com.letmesleep.app.data.session.PreSleepCheckReport
import com.letmesleep.app.data.session.PreSleepCheckWindow
import com.letmesleep.app.data.session.PreSleepEvidenceLine
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.ui.components.IosCard
import com.letmesleep.app.ui.components.IosFilterPill
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosPrimaryButton
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.components.IosTextField
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PreSleepCheckPanel(
    container: AppContainer,
    settings: AppSettings,
    plannedEndAtMillis: Long?,
    selectedMode: RestMode,
    allFollowUps: List<PersistentFollowUpEntity>,
    selectedIds: Set<String>,
    onSelectedIdsChange: (Set<String>) -> Unit,
    onVisibleItemsChanged: (List<PreSleepCheckItem>) -> Unit,
    onLoadingChanged: (Boolean) -> Unit = {},
    onFeedback: (String) -> Unit
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    var window by remember { mutableStateOf(PreSleepCheckWindow.LAST_3_HOURS) }
    var report by remember { mutableStateOf<PreSleepCheckReport?>(null) }
    var loading by remember { mutableStateOf(true) }
    var dismissedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var expandedEvidenceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showFollowUpEditor by remember { mutableStateOf(false) }
    var expandArchived by remember { mutableStateOf(false) }
    var followUpEvidenceMap by remember { mutableStateOf<Map<String, List<PreSleepEvidenceLine>>>(emptyMap()) }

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

    val visibleItems = remember(report, dismissedIds) {
        report?.items?.filterNot { it.itemId in dismissedIds }.orEmpty()
    }

    LaunchedEffect(visibleItems) {
        onVisibleItemsChanged(visibleItems)
    }
    LaunchedEffect(loading) {
        onLoadingChanged(loading)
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
    val archivedFollowUps = remember(allFollowUps) {
        allFollowUps.filter { it.status in setOf("EXPIRED", "COMPLETED", "CANCELLED") }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(PreSleepCheckWindow.entries) { w ->
                    IosFilterPill(
                        label = w.label,
                        selected = window == w,
                        onClick = { window = w }
                    )
                }
            }
            TextButton(onClick = { showFollowUpEditor = !showFollowUpEditor }) {
                Icon(imageVector = Icons.Default.Add, contentDescription = null, tint = colors.accentBlue)
                Text(text = if (showFollowUpEditor) "收起" else "跨天关注", color = colors.accentBlue)
            }
        }

        AnimatedVisibility(visible = showFollowUpEditor) {
            IosCard(cornerRadiusDp = 14) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IosTextField(
                        value = newFuTitle,
                        onValueChange = { newFuTitle = it },
                        placeholder = "事项名称（如：周五前交实习报告）"
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IosTextField(
                            value = newFuDate,
                            onValueChange = { newFuDate = it },
                            placeholder = "YYYY-MM-DD",
                            label = "截止日期",
                            modifier = Modifier.weight(1f)
                        )
                        IosTextField(
                            value = newFuTime,
                            onValueChange = { newFuTime = it },
                            placeholder = "HH:mm",
                            label = "时间",
                            modifier = Modifier.weight(0.75f)
                        )
                    }
                    IosPrimaryButton(
                        text = "添加跨天持续关注",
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
                                onFeedback("已加入跨天持续关注")
                                reload()
                            }
                        }
                    )
                }
            }
        }

        report?.captureAvailabilityNote?.let { note ->
            IosCard(cornerRadiusDp = 12, backgroundColor = colors.orange.copy(alpha = 0.12f)) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = colors.orange)
                    Text(note, style = MaterialTheme.typography.bodySmall, color = colors.orange)
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = 360.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (loading) {
                item {
                    Text(
                        text = "正在本地检索近期事项...",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelSecondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else if (visibleItems.isEmpty()) {
                item {
                    IosGroupedSection {
                        IosSettingsRow(
                            icon = Icons.Default.CheckCircle,
                            iconTint = colors.green,
                            title = "该时间窗内无待关注事项"
                        )
                    }
                }
            } else {
                items(visibleItems, key = { it.itemId }) { item ->
                    val isSelected = item.itemId in selectedIds
                    val showEvidence = item.itemId in expandedEvidenceIds
                    IosCard(cornerRadiusDp = 14) {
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
                                    color = colors.labelPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                IosStatusPill(
                                    text = UiFormatters.formatRiskLabel(item.risk),
                                    color = if (item.risk in setOf("HIGH", "CRITICAL")) colors.red else colors.orange
                                )
                            }
                            Text(
                                text = "${item.sourceLabel} · ${item.statusTags.joinToString(" · ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accentBlue
                            )
                            if (item.deadlineAtMillis != null || item.suggestedLatestWakeAtMillis != null) {
                                val dlStr = item.deadlineAtMillis?.let { timeFmt.format(Date(it)) } ?: "无"
                                val wakeStr = item.suggestedLatestWakeAtMillis?.let { timeFmt.format(Date(it)) } ?: "不提前"
                                Text(
                                    text = "截止 $dlStr · 建议最晚 $wakeStr",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.conflictsWithRest) colors.orange else colors.green
                                )
                            }
                            Text(item.reason, style = MaterialTheme.typography.bodySmall, color = colors.labelSecondary)

                            AnimatedVisibility(visible = showEvidence) {
                                Column(
                                    modifier = Modifier.padding(top = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (item.rawEvidence.isEmpty()) {
                                        Text("暂无关联原始消息", style = MaterialTheme.typography.labelSmall, color = colors.labelTertiary)
                                    } else {
                                        item.rawEvidence.forEach { ev ->
                                            Text(
                                                text = "[${timeFmt.format(Date(ev.receivedAtMillis))}] ${ev.senderLabel}: ${ev.content}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.labelPrimary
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
                                    IosFilterPill(
                                        label = if (isSelected) "已选入 ✓" else "带入值守",
                                        selected = isSelected,
                                        accentColor = colors.green,
                                        onClick = {
                                            onSelectedIdsChange(
                                                if (isSelected) selectedIds - item.itemId else selectedIds + item.itemId
                                            )
                                        }
                                    )
                                    IosFilterPill(
                                        label = "标已处理",
                                        selected = false,
                                        accentColor = colors.accentBlue,
                                        onClick = {
                                            scope.launch {
                                                container.preSleepCheckRepository.markItemHandled(item)
                                                onSelectedIdsChange(selectedIds - item.itemId)
                                                onFeedback("已标记处理")
                                                reload()
                                            }
                                        }
                                    )
                                    if (item.followUpId != null) {
                                        IosFilterPill(
                                            label = "延后1天",
                                            selected = false,
                                            accentColor = colors.orange,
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
                                                    onFeedback("已延后 1 天")
                                                    reload()
                                                }
                                            }
                                        )
                                        IosFilterPill(
                                            label = "取消关注",
                                            selected = false,
                                            accentColor = colors.red,
                                            onClick = {
                                                scope.launch {
                                                    container.database.persistentFollowUpDao().updateStatus(
                                                        id = item.followUpId,
                                                        status = "CANCELLED",
                                                        updatedAtMillis = System.currentTimeMillis()
                                                    )
                                                    onSelectedIdsChange(selectedIds - item.itemId)
                                                    onFeedback("已取消持续关注")
                                                    reload()
                                                }
                                            }
                                        )
                                    } else {
                                        IosFilterPill(
                                            label = "持续关注",
                                            selected = false,
                                            accentColor = colors.sleepIndigo,
                                            onClick = {
                                                scope.launch {
                                                    container.preSleepCheckRepository.promoteToFollowUp(item)
                                                    onFeedback("已加入跨天持续关注")
                                                    reload()
                                                }
                                            }
                                        )
                                    }
                                }
                                IosFilterPill(
                                    label = if (showEvidence) "收起原文" else "看原文",
                                    selected = showEvidence,
                                    accentColor = colors.accentBlue,
                                    onClick = {
                                        expandedEvidenceIds = if (showEvidence) expandedEvidenceIds - item.itemId else expandedEvidenceIds + item.itemId
                                    }
                                )
                                IosFilterPill(
                                    label = "忽略",
                                    selected = false,
                                    onClick = {
                                        dismissedIds = dismissedIds + item.itemId
                                        onSelectedIdsChange(selectedIds - item.itemId)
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
                            iconTint = colors.labelSecondary,
                            title = "已归档持续事项 (${archivedFollowUps.size})",
                            onClick = { expandArchived = !expandArchived },
                            trailing = {
                                Icon(
                                    imageVector = if (expandArchived) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = colors.labelSecondary
                                )
                            }
                        )
                        AnimatedVisibility(visible = expandArchived) {
                            Column {
                                archivedFollowUps.forEach { fu ->
                                    IosInsetDivider(startPaddingDp = 16)
                                    val fuEvidence = followUpEvidenceMap[fu.id]
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${fu.title} · ${fu.status}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.labelSecondary
                                        )
                                        fu.lastEvaluationNote?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.labelTertiary)
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (fu.sourceEventId != null) {
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        followUpEvidenceMap = followUpEvidenceMap + (fu.id to container.preSleepCheckRepository.loadFollowUpEvidence(fu))
                                                    }
                                                }) { Text("原来源", color = colors.accentBlue) }
                                            }
                                            TextButton(onClick = {
                                                scope.launch {
                                                    container.database.persistentFollowUpDao().deleteById(fu.id)
                                                }
                                            }) { Text("删除", color = colors.red) }
                                        }
                                        fuEvidence?.forEach { line ->
                                            Text(
                                                text = "${line.senderLabel}: ${line.content}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.labelPrimary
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
    }
}
