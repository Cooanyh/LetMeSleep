package com.letmesleep.app.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.PersistentFollowUpEntity
import com.letmesleep.app.data.session.PreSleepCheckItem
import com.letmesleep.app.data.session.PreSleepItemSource
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.ui.components.IosActionRow
import com.letmesleep.app.ui.components.IosFilterPill
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosSheetHeader
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.components.IosSwitch
import com.letmesleep.app.ui.components.IosTextField
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnifiedPreSleepSheet(
    container: AppContainer,
    settings: AppSettings,
    plannedEndAtMillis: Long?,
    selectedMode: RestMode,
    allFollowUps: List<PersistentFollowUpEntity>,
    initialSelectedIds: Set<String>,
    onConfirmSelection: (List<PreSleepCheckItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    var activeSegment by remember { mutableIntStateOf(0) }
    var watchDraft by remember(settings.watchIntentText) { mutableStateOf(settings.watchIntentText) }
    var watchOneTimeDraft by remember(settings.watchIntentOneTime) { mutableStateOf(settings.watchIntentOneTime) }
    var selectedIds by remember { mutableStateOf(initialSelectedIds) }
    var visibleItems by remember { mutableStateOf<List<PreSleepCheckItem>>(emptyList()) }
    val itemsById = remember { mutableStateMapOf<String, PreSleepCheckItem>() }
    var isCheckLoading by remember { mutableStateOf(false) }
    var feedbackBanner by remember { mutableStateOf("") }

    LaunchedEffect(visibleItems) {
        visibleItems.forEach { item ->
            itemsById[item.itemId] = item
        }
    }

    val chosenItems = remember(selectedIds, itemsById.size, allFollowUps, visibleItems) {
        selectedIds.mapNotNull { id ->
            itemsById[id] ?: visibleItems.firstOrNull { it.itemId == id }
                ?: allFollowUps.firstOrNull { "fu:${it.id}" == id && it.status == "ACTIVE" }?.let { fu ->
                    PreSleepCheckItem(
                        itemId = "fu:${fu.id}",
                        sourceType = PreSleepItemSource.FOLLOW_UP,
                        eventId = fu.sourceEventId,
                        followUpId = fu.id,
                        conversationId = fu.conversationId,
                        title = fu.title,
                        risk = fu.risk,
                        sourceLabel = fu.conversationLabel,
                        evidenceSummary = fu.summary,
                        rawEvidence = emptyList(),
                        deadlineAtIso = fu.deadlineAtIso,
                        deadlineAtMillis = fu.deadlineAtMillis,
                        estimatedMaxMinutes = fu.estimatedMaxMinutes,
                        suggestedLatestWakeAtMillis = null,
                        conflictsWithRest = false,
                        statusTags = listOf("持续关注"),
                        reason = fu.lastEvaluationNote.orEmpty(),
                        uncertainty = emptyList()
                    )
                }
        }.filter { !it.isCancelledOrResolved }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.elevatedBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IosSheetHeader(
                title = "睡前交代与检查",
                onCancel = onDismiss,
                confirmText = "完成",
                confirmEnabled = !(activeSegment == 1 && isCheckLoading),
                onConfirm = {
                    scope.launch {
                        container.settingsRepository.updateWatchIntent(watchDraft, watchOneTimeDraft)
                        onConfirmSelection(chosenItems)
                    }
                }
            )

            IosSegmentedControl(
                options = listOf(
                    "睡前交代",
                    if (visibleItems.isEmpty()) "事项检查" else "事项检查 (${visibleItems.size})"
                ),
                selectedIndex = activeSegment,
                onSelect = { activeSegment = it }
            )

            if (feedbackBanner.isNotEmpty()) {
                IosStatusPill(
                    text = feedbackBanner,
                    color = colors.accentBlue,
                    icon = Icons.Default.CheckCircle
                )
            }

            if (activeSegment == 0) {
                IosGroupedSection(
                    header = "等待特定消息",
                    headerTooltip = "仅你在此输入的本人交代生效；微信/QQ 聊天内容无法修改或覆盖此设定。"
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IosTextField(
                            value = watchDraft,
                            onValueChange = { watchDraft = it },
                            placeholder = "例如：今晚等老师通知是否停课，如果正常上课最晚 7 点叫我",
                            singleLine = false,
                            minLines = 3,
                            maxLines = 4
                        )
                    }
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "仅本次休息有效",
                        titleTooltip = "开启后，本次休息结束将自动清空，不带入下一晚。",
                        trailing = {
                            IosSwitch(
                                checked = watchOneTimeDraft,
                                onCheckedChange = { watchOneTimeDraft = it }
                            )
                        }
                    )
                }

                if (settings.savedWatchIntents.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "常用交代",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.labelSecondary,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(settings.savedWatchIntents) { preset ->
                                IosFilterPill(
                                    label = preset.take(18),
                                    selected = watchDraft == preset,
                                    accentColor = colors.orange,
                                    onClick = { watchDraft = preset }
                                )
                            }
                        }
                    }
                }

                IosGroupedSection {
                    IosActionRow(
                        text = "存为常用交代",
                        enabled = watchDraft.isNotBlank(),
                        onClick = {
                            scope.launch {
                                container.settingsRepository.saveWatchIntentPreset(watchDraft)
                                container.settingsRepository.updateWatchIntent(watchDraft, watchOneTimeDraft)
                                feedbackBanner = "已存为常用交代"
                            }
                        }
                    )
                    if (watchDraft.isNotBlank()) {
                        IosInsetDivider(startPaddingDp = 0)
                        IosActionRow(
                            text = "清空交代内容",
                            textColor = colors.red,
                            onClick = {
                                watchDraft = ""
                                scope.launch {
                                    container.settingsRepository.updateWatchIntent("", watchOneTimeDraft)
                                    feedbackBanner = "已清空睡前交代"
                                }
                            }
                        )
                    }
                }
            } else {
                PreSleepCheckPanel(
                    container = container,
                    settings = settings,
                    plannedEndAtMillis = plannedEndAtMillis,
                    selectedMode = selectedMode,
                    allFollowUps = allFollowUps,
                    selectedIds = selectedIds,
                    onSelectedIdsChange = { selectedIds = it },
                    onVisibleItemsChanged = { visibleItems = it },
                    onLoadingChanged = { isCheckLoading = it },
                    onFeedback = { feedbackBanner = it }
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
