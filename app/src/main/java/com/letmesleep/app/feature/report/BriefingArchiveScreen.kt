package com.letmesleep.app.feature.report

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.briefing.DecryptedBookmarkItem
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.briefing.BriefingEditionResolver
import com.letmesleep.app.domain.briefing.BriefingIssue
import com.letmesleep.app.domain.briefing.BriefingThemeMode
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.ui.components.UiFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class ArchiveTab(val label: String) {
    ALL_ISSUES("全部报刊"),
    BOOKMARKED_ISSUES("收藏报刊"),
    BOOKMARKED_ARTICLES("收藏报道")
}

data class BriefingArchiveUiState(
    val activeTab: ArchiveTab = ArchiveTab.ALL_ISSUES,
    val searchQuery: String = "",
    val modeFilter: RestMode? = null,
    val selectedYearMonth: String? = null,
    val selectedDateIso: String? = null,
    val hideQuietIssues: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefingArchiveScreen(
    container: AppContainer,
    currentSessionId: String?,
    archiveState: BriefingArchiveUiState = BriefingArchiveUiState(),
    onArchiveStateChange: ((BriefingArchiveUiState) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    onSelectIssue: (String) -> Unit,
    onJumpToLatest: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val themeMode = remember(settings.briefingThemeMode) {
        BriefingThemeMode.fromName(settings.briefingThemeMode)
    }

    val allIssues by remember(container) {
        container.briefingRepository.observeAllIssues()
    }.collectAsState(initial = emptyList())
    val bookmarkedArticles by remember(container) {
        container.briefingRepository.observeAllBookmarkedArticles()
    }.collectAsState(initial = emptyList())

    var localState by remember(archiveState) { mutableStateOf(archiveState) }
    val currentState = if (onArchiveStateChange != null) archiveState else localState
    fun updateState(next: BriefingArchiveUiState) {
        localState = next
        onArchiveStateChange?.invoke(next)
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var pendingDeleteIssue by remember { mutableStateOf<BriefingIssue?>(null) }

    val availableMonths = remember(allIssues) {
        allIssues.map { it.yearMonth }.distinct().sortedDescending()
    }
    val bookmarkedIssueCount = remember(allIssues) {
        allIssues.count { it.isBookmarked }
    }

    var debouncedQuery by remember { mutableStateOf(currentState.searchQuery) }
    LaunchedEffect(currentState.searchQuery) {
        if (currentState.searchQuery.isBlank()) {
            debouncedQuery = ""
        } else {
            delay(180)
            debouncedQuery = currentState.searchQuery
        }
    }

    var filteredIssues by remember { mutableStateOf<List<BriefingIssue>>(emptyList()) }
    LaunchedEffect(
        allIssues,
        debouncedQuery,
        currentState.modeFilter,
        currentState.selectedYearMonth,
        currentState.selectedDateIso,
        currentState.activeTab,
        currentState.hideQuietIssues
    ) {
        filteredIssues = withContext(Dispatchers.Default) {
            container.briefingRepository.filterIssues(
                issues = allIssues,
                query = debouncedQuery,
                restModeFilter = currentState.modeFilter,
                yearMonthFilter = currentState.selectedYearMonth,
                dateIsoFilter = currentState.selectedDateIso,
                bookmarkedOnly = currentState.activeTab == ArchiveTab.BOOKMARKED_ISSUES,
                hideQuietIssues = currentState.hideQuietIssues
            )
        }
    }

    var filteredBookmarkedArticles by remember { mutableStateOf<List<DecryptedBookmarkItem>>(emptyList()) }
    LaunchedEffect(bookmarkedArticles, debouncedQuery) {
        filteredBookmarkedArticles = withContext(Dispatchers.Default) {
            val q = debouncedQuery.trim()
            if (q.isBlank()) bookmarkedArticles
            else bookmarkedArticles.filter {
                it.articleTitle.contains(q, ignoreCase = true) ||
                    it.category.contains(q, ignoreCase = true)
            }
        }
    }

    PillowPostTheme(themeMode = themeMode) {
        val palette = LocalPillowPostPalette.current

        if (showDatePicker) {
            val pickerState = rememberDatePickerState()
            DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        val millis = pickerState.selectedDateMillis
                        if (millis != null) {
                            val dateIso = Instant.ofEpochMilli(millis)
                                .atZone(ZoneId.of("UTC"))
                                .toLocalDate()
                                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                            updateState(
                                currentState.copy(
                                    selectedDateIso = dateIso,
                                    selectedYearMonth = null
                                )
                            )
                        }
                        showDatePicker = false
                    }) {
                        Text("筛选当日", color = palette.accentCrimson)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        updateState(currentState.copy(selectedDateIso = null))
                        showDatePicker = false
                    }) {
                        Text("清除日期", color = palette.inkSecondary)
                    }
                }
            ) {
                DatePicker(state = pickerState)
            }
        }

        if (pendingDeleteIssue != null) {
            val target = pendingDeleteIssue!!
            AlertDialog(
                onDismissRequest = { pendingDeleteIssue = null },
                shape = RoundedCornerShape(14.dp),
                containerColor = palette.paperElevated,
                title = {
                    Text(
                        text = "删除本期报纸？",
                        style = PillowPostTypography.articleHeadline,
                        color = palette.inkPrimary
                    )
                },
                text = {
                    Text(
                        text = "将永久移除 ${BriefingEditionResolver.formatIssueNumber(target.issueNumber)}（${target.publicationDateIso} · ${target.editionLabel}），其余期刊编号保持不变。",
                        style = PillowPostTypography.bodyCompact,
                        color = palette.inkSecondary
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingDeleteIssue = null
                        scope.launch {
                            container.briefingRepository.deleteIssue(target.sessionId)
                        }
                    }) {
                        Text("确认删除", color = palette.accentCrimson)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteIssue = null }) {
                        Text("取消", color = palette.inkSecondary)
                    }
                }
            )
        }

        BriefingArchiveContent(
            issues = filteredIssues,
            allIssues = allIssues,
            totalIssueCount = allIssues.size,
            bookmarkedIssueCount = bookmarkedIssueCount,
            bookmarkedArticles = filteredBookmarkedArticles,
            totalBookmarkedArticlesCount = bookmarkedArticles.size,
            state = currentState,
            availableMonths = availableMonths,
            currentSessionId = currentSessionId,
            listState = listState,
            palette = palette,
            onTabChange = { updateState(currentState.copy(activeTab = it)) },
            onSearchChange = { updateState(currentState.copy(searchQuery = it)) },
            onModeFilterChange = { updateState(currentState.copy(modeFilter = it)) },
            onSelectYearMonth = {
                updateState(currentState.copy(selectedYearMonth = it, selectedDateIso = null))
            },
            onOpenDatePicker = { showDatePicker = true },
            onClearDate = { updateState(currentState.copy(selectedDateIso = null)) },
            onToggleHideQuiet = {
                updateState(currentState.copy(hideQuietIssues = !currentState.hideQuietIssues))
            },
            onSelectIssue = onSelectIssue,
            onToggleIssueBookmark = { sid ->
                scope.launch { container.briefingRepository.toggleIssueBookmark(sid) }
            },
            onRequestDeleteIssue = { pendingDeleteIssue = it },
            onJumpToLatest = onJumpToLatest,
            onBack = onBack,
            modifier = modifier
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BriefingArchiveContent(
    issues: List<BriefingIssue>,
    allIssues: List<BriefingIssue>,
    totalIssueCount: Int,
    bookmarkedIssueCount: Int,
    bookmarkedArticles: List<DecryptedBookmarkItem>,
    totalBookmarkedArticlesCount: Int,
    state: BriefingArchiveUiState,
    availableMonths: List<String>,
    currentSessionId: String?,
    listState: LazyListState,
    palette: PillowPostPalette,
    onTabChange: (ArchiveTab) -> Unit,
    onSearchChange: (String) -> Unit,
    onModeFilterChange: (RestMode?) -> Unit,
    onSelectYearMonth: (String?) -> Unit,
    onOpenDatePicker: () -> Unit,
    onClearDate: () -> Unit,
    onToggleHideQuiet: () -> Unit,
    onSelectIssue: (String) -> Unit,
    onToggleIssueBookmark: (String) -> Unit,
    onRequestDeleteIssue: (BriefingIssue) -> Unit,
    onJumpToLatest: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val grainBrush = rememberCachedPaperGrainBrush(palette.isNightInk)
    val groupedByDate = remember(issues) {
        issues.groupBy { it.publicationDateIso }
    }
    val issueMap = remember(allIssues) { allIssues.associateBy { it.sessionId } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.paperBg)
            .background(grainBrush)
    ) {
        // Compact top navigation bar stays pinned; filter/search panel scrolls with list
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .sizeIn(minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onBack)
                        .padding(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "返回",
                        tint = palette.inkPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "枕边报",
                        style = PillowPostTypography.metadata,
                        color = palette.inkSecondary
                    )
                }
                Text(
                    text = "历史报刊档案馆",
                    style = PillowPostTypography.sectionHeader,
                    color = palette.inkPrimary
                )
                Box(
                    modifier = Modifier
                        .sizeIn(minHeight = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onJumpToLatest)
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                        text = "回最新一期",
                        style = PillowPostTypography.metadata,
                        color = palette.accentCrimson
                    )
                }
            }
            NewspaperDoubleRule(palette = palette)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            item(key = "archive_filters") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 3 distinct tabs cleanly aligned
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ArchiveTab.entries.forEach { tab ->
                            val selected = tab == state.activeTab
                            val countSuffix = when (tab) {
                                ArchiveTab.ALL_ISSUES -> totalIssueCount
                                ArchiveTab.BOOKMARKED_ISSUES -> bookmarkedIssueCount
                                ArchiveTab.BOOKMARKED_ARTICLES -> totalBookmarkedArticlesCount
                            }
                            Text(
                                text = "${tab.label} ($countSuffix)",
                                style = PillowPostTypography.caption.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) palette.accentCrimson else palette.inkMuted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (selected) 0.9.dp else 0.5.dp,
                                        color = if (selected) palette.accentCrimson else palette.ruleHairline,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { onTabChange(tab) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // Search Box + Calendar Picker
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.paperSurface, RoundedCornerShape(10.dp))
                                .border(0.6.dp, palette.ruleHairline, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = palette.inkMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Box(modifier = Modifier.weight(1f)) {
                                if (state.searchQuery.isEmpty()) {
                                    Text(
                                        text = if (state.activeTab == ArchiveTab.BOOKMARKED_ARTICLES) {
                                            "搜索收藏报道标题或栏目…"
                                        } else {
                                            "搜索历史标题、导读或正文…"
                                        },
                                        style = PillowPostTypography.caption,
                                        color = palette.inkMuted
                                    )
                                }
                                BasicTextField(
                                    value = state.searchQuery,
                                    onValueChange = onSearchChange,
                                    singleLine = true,
                                    textStyle = PillowPostTypography.bodyCompact.copy(color = palette.inkPrimary),
                                    cursorBrush = SolidColor(palette.accentCrimson),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchChange("") },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "清空搜索",
                                        tint = palette.inkMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        if (state.activeTab != ArchiveTab.BOOKMARKED_ARTICLES) {
                            Row(
                                modifier = Modifier
                                    .sizeIn(minHeight = 44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(0.6.dp, palette.ruleHairline, RoundedCornerShape(8.dp))
                                    .clickable(onClick = onOpenDatePicker)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CalendarMonth,
                                    contentDescription = "按日历选期",
                                    tint = if (state.selectedDateIso != null) palette.accentCrimson else palette.inkSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = state.selectedDateIso ?: "选日期",
                                    style = PillowPostTypography.caption,
                                    color = if (state.selectedDateIso != null) palette.accentCrimson else palette.inkSecondary
                                )
                            }
                        }
                    }

                    if (state.activeTab != ArchiveTab.BOOKMARKED_ARTICLES) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ArchiveFilterChip(
                                label = "全部版别",
                                selected = state.modeFilter == null,
                                palette = palette,
                                onClick = { onModeFilterChange(null) }
                            )
                            ArchiveFilterChip(
                                label = "夜间睡眠版",
                                selected = state.modeFilter == RestMode.NIGHT,
                                palette = palette,
                                onClick = { onModeFilterChange(if (state.modeFilter == RestMode.NIGHT) null else RestMode.NIGHT) }
                            )
                            ArchiveFilterChip(
                                label = "小憩版",
                                selected = state.modeFilter == RestMode.NAP,
                                palette = palette,
                                onClick = { onModeFilterChange(if (state.modeFilter == RestMode.NAP) null else RestMode.NAP) }
                            )
                            ArchiveFilterChip(
                                label = "隐藏无消息期刊",
                                selected = state.hideQuietIssues,
                                palette = palette,
                                onClick = onToggleHideQuiet
                            )
                            if (state.selectedDateIso != null) {
                                ArchiveFilterChip(
                                    label = "${state.selectedDateIso} ×",
                                    selected = true,
                                    palette = palette,
                                    onClick = onClearDate
                                )
                            }
                            availableMonths.forEach { ym ->
                                ArchiveFilterChip(
                                    label = ym,
                                    selected = state.selectedYearMonth == ym,
                                    palette = palette,
                                    onClick = { onSelectYearMonth(if (state.selectedYearMonth == ym) null else ym) }
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.6.dp, color = palette.ruleHairline)
                }
            }

            if (state.activeTab != ArchiveTab.BOOKMARKED_ARTICLES) {
                if (issues.isEmpty()) {
                    item(key = "empty_issues") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when {
                                    totalIssueCount == 0 -> "尚未存档任何历史报纸"
                                    state.activeTab == ArchiveTab.BOOKMARKED_ISSUES && bookmarkedIssueCount == 0 -> "尚未收藏整期报刊"
                                    else -> "没有符合筛选条件的历史刊物"
                                },
                                style = PillowPostTypography.bodyCompact,
                                color = palette.inkMuted
                            )
                        }
                    }
                } else {
                    groupedByDate.forEach { (dateIso, dayIssues) ->
                        item(key = "hdr:$dateIso") {
                            Text(
                                text = BriefingEditionResolver.formatChinesePublicationDate(dateIso),
                                style = PillowPostTypography.kicker,
                                color = palette.accentCrimson
                            )
                        }
                        items(
                            items = dayIssues,
                            key = { "issue:${it.sessionId}" }
                        ) { issue ->
                            ArchiveIssueThumbnailCard(
                                issue = issue,
                                isCurrentlyReading = issue.sessionId == currentSessionId,
                                palette = palette,
                                onClick = { onSelectIssue(issue.sessionId) },
                                onToggleBookmark = { onToggleIssueBookmark(issue.sessionId) },
                                onDelete = { onRequestDeleteIssue(issue) }
                            )
                        }
                    }
                }
            } else {
                if (bookmarkedArticles.isEmpty()) {
                    item(key = "empty_articles") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (totalBookmarkedArticlesCount == 0) "尚未收藏单篇报道" else "未找到匹配的收藏报道",
                                style = PillowPostTypography.bodyCompact,
                                color = palette.inkMuted
                            )
                        }
                    }
                } else {
                    items(
                        items = bookmarkedArticles,
                        key = { it.id }
                    ) { item ->
                        val parentIssue = issueMap[item.sessionId]
                        val articleCardShape = RoundedCornerShape(12.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(articleCardShape)
                                .background(palette.paperSurface, articleCardShape)
                                .border(0.6.dp, palette.ruleHairline, articleCardShape)
                                .clickable { onSelectIssue(item.sessionId) }
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "【${item.category}】",
                                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.accentCrimson
                                )
                                parentIssue?.let { p ->
                                    Text(
                                        text = "${p.publicationDateIso} · ${BriefingEditionResolver.formatShortIssueNumber(p.issueNumber)}",
                                        style = PillowPostTypography.caption,
                                        color = palette.inkMuted
                                    )
                                }
                            }
                            Text(
                                text = item.articleTitle,
                                style = PillowPostTypography.subHeadline.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.inkPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchiveFilterChip(
    label: String,
    selected: Boolean,
    palette: PillowPostPalette,
    onClick: () -> Unit
) {
    val chipShape = RoundedCornerShape(8.dp)
    Text(
        text = label,
        style = PillowPostTypography.caption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
        color = if (selected) palette.accentCrimson else palette.inkSecondary,
        modifier = Modifier
            .clip(chipShape)
            .background(if (selected) palette.urgentBg else palette.paperSurface, chipShape)
            .border(
                width = 0.6.dp,
                color = if (selected) palette.accentCrimson else palette.ruleHairline,
                shape = chipShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    )
}

@Composable
private fun ArchiveIssueThumbnailCard(
    issue: BriefingIssue,
    isCurrentlyReading: Boolean,
    palette: PillowPostPalette,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    onDelete: () -> Unit
) {
    val zone = ZoneId.systemDefault()
    var showOverflowMenu by remember { mutableStateOf(false) }
    val range = remember(issue.restStartAtMillis, issue.restEndAtMillis) {
        BriefingEditionResolver.formatRestRange(issue.restStartAtMillis, issue.restEndAtMillis, zone)
    }
    val metrics = remember(issue.content) { issue.content.resolvedOverviewMetrics() }
    val durationText = remember(issue.content.guardNote.restDurationMillis) {
        UiFormatters.formatDurationChinese(issue.content.guardNote.restDurationMillis)
    }
    val isCompactQuiet = issue.content.isQuietEdition && !issue.content.guardNote.hasCoverageGaps

    val cardShape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.paperSurface, cardShape)
            .border(
                width = if (isCurrentlyReading) 1.1.dp else 0.6.dp,
                color = if (isCurrentlyReading) palette.accentCrimson else palette.ruleHairline,
                shape = cardShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = if (isCompactQuiet) 9.dp else 11.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCompactQuiet) 4.dp else 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = BriefingEditionResolver.formatIssueNumber(issue.issueNumber),
                    style = PillowPostTypography.metadata.copy(fontWeight = FontWeight.Bold),
                    color = palette.inkPrimary
                )
                Text(
                    text = issue.editionLabel,
                    style = PillowPostTypography.caption,
                    color = palette.accentGold
                )
                if (!issue.isRead) {
                    Text(
                        text = "未读",
                        style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accentCrimson
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = range,
                    style = PillowPostTypography.caption,
                    color = palette.inkMuted
                )
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = if (issue.isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = "收藏期号",
                        tint = if (issue.isBookmarked) palette.accentCrimson else palette.inkMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreHoriz,
                            contentDescription = "更多操作",
                            tint = palette.inkMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = palette.paperElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("阅读本期", style = PillowPostTypography.bodyCompact, color = palette.inkPrimary) },
                            onClick = {
                                showOverflowMenu = false
                                onClick()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (issue.isBookmarked) "取消收藏期号" else "收藏整期报刊",
                                    style = PillowPostTypography.bodyCompact,
                                    color = palette.inkPrimary
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onToggleBookmark()
                            }
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
                        DropdownMenuItem(
                            text = { Text("删除本期…", style = PillowPostTypography.bodyCompact, color = palette.accentCrimson) },
                            onClick = {
                                showOverflowMenu = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }

        if (isCompactQuiet) {
            Text(
                text = "本期无新消息 · 持续 $durationText",
                style = PillowPostTypography.caption,
                color = palette.inkMuted
            )
        } else {
            HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)

            Text(
                text = issue.content.headline,
                style = PillowPostTypography.subHeadline.copy(fontWeight = FontWeight.Bold),
                color = palette.inkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val summaryText = remember(issue.content) {
                buildArchiveHeadlineSummary(issue)
            }
            Text(
                text = summaryText,
                style = PillowPostTypography.caption,
                color = palette.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            val metaStats = buildList {
                add("持续 $durationText")
                add("收录 ${metrics.capturedMessageCount} 条")
                if (metrics.articleCount > 0) add("${metrics.articleCount} 篇报道")
                if (metrics.todoCount > 0) add("${metrics.todoCount} 项待办")
            }.joinToString(" · ")

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = metaStats,
                    style = PillowPostTypography.caption,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (issue.content.guardNote.hasCoverageGaps) {
                    Text(
                        text = "监听有中断",
                        style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accentCrimson,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
        }
    }
}

private fun buildArchiveHeadlineSummary(issue: BriefingIssue): String {
    val c = issue.content
    val leadSummary = c.leadArticles.firstOrNull()?.leadText
        ?: c.leadArticles.firstOrNull()?.paragraphs?.firstOrNull()
    if (!leadSummary.isNullOrBlank()) return leadSummary

    val secSummary = c.sections.firstOrNull()?.articles?.firstOrNull()?.let { a ->
        a.leadText ?: a.paragraphs.firstOrNull() ?: a.title
    }
    if (!secSummary.isNullOrBlank()) return secSummary

    val shortSummary = c.shortNews.firstOrNull()?.let { "${it.source}：${it.summary}" }
    if (!shortSummary.isNullOrBlank()) return shortSummary

    // Strip leading greetings such as "早上好。/下午好，小涵。" so archive snippets are factual
    return c.introduction
        .replace(Regex("""^(早上好|上午好|中午好|下午好|傍晚好|晚上好|欢迎回来)([^。！\n]*[。！]\s*)?"""), "")
        .trim()
        .ifBlank { c.introduction }
}

@Preview(name = "13. 历史报刊档案馆", widthDp = 390, heightDp = 780, showBackground = true)
@Composable
private fun PreviewArchiveScreen() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        val sampleIssues = listOf(
            BriefingPreviewFixtures.napIssue(),
            BriefingPreviewFixtures.fullNightIssue().copy(isRead = true, isBookmarked = true),
            BriefingPreviewFixtures.quietIssue().copy(sessionId = "quiet-archive", issueNumber = 25, isRead = true)
        )
        BriefingArchiveContent(
            issues = sampleIssues,
            allIssues = sampleIssues,
            totalIssueCount = 3,
            bookmarkedIssueCount = 1,
            bookmarkedArticles = emptyList(),
            totalBookmarkedArticlesCount = 0,
            state = BriefingArchiveUiState(),
            availableMonths = listOf("2026-12"),
            currentSessionId = sampleIssues.first().sessionId,
            listState = rememberLazyListState(),
            palette = LocalPillowPostPalette.current,
            onTabChange = {},
            onSearchChange = {},
            onModeFilterChange = {},
            onSelectYearMonth = {},
            onOpenDatePicker = {},
            onClearDate = {},
            onToggleHideQuiet = {},
            onSelectIssue = {},
            onToggleIssueBookmark = {},
            onRequestDeleteIssue = {},
            onJumpToLatest = {},
            onBack = {}
        )
    }
}
