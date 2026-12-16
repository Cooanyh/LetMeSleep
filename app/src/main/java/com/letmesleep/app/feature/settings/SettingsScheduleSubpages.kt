package com.letmesleep.app.feature.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.analysis.IcsImportResult
import com.letmesleep.app.domain.analysis.IcsScheduleImporter
import com.letmesleep.app.domain.analysis.ScheduleSlot
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.domain.analysis.SpecialDateException
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.ui.components.IosActionRow
import com.letmesleep.app.ui.components.IosCard
import com.letmesleep.app.ui.components.IosFilterPill
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosSheetHeader
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.components.IosStepperRow
import com.letmesleep.app.ui.components.IosSubpageScaffold
import com.letmesleep.app.ui.components.IosSwitch
import com.letmesleep.app.ui.components.IosTextField
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

@Composable
fun SettingsBuffersSubpage(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    val settingsState by container.settingsRepository.settings.collectAsState(initial = null)
    val settings = settingsState ?: AppSettings()

    var nightPrep by remember { mutableIntStateOf(15) }
    var nightBuf by remember { mutableIntStateOf(15) }
    var napPrep by remember { mutableIntStateOf(5) }
    var napBuf by remember { mutableIntStateOf(10) }
    var attentionWin by remember { mutableIntStateOf(60) }
    var hydrated by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }

    LaunchedEffect(settingsState) {
        val loaded = settingsState ?: return@LaunchedEffect
        if (!hydrated) {
            nightPrep = loaded.nightPrepMinutes
            nightBuf = loaded.nightBufferMinutes
            napPrep = loaded.napPrepMinutes
            napBuf = loaded.napBufferMinutes
            attentionWin = loaded.attentionWindowMinutes
            hydrated = true
        }
    }

    val exampleDeadline = LocalTime.of(9, 0)
    val exampleSafeWake = exampleDeadline.minusMinutes(40L + nightPrep + nightBuf)
    val previewFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }

    IosSubpageScaffold(
        title = "唤醒时间与缓冲",
        backLabel = "设置",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (statusMsg.isNotEmpty()) {
                item {
                    IosStatusPill(text = statusMsg, color = colors.green, icon = Icons.Default.CheckCircle)
                }
            }

            item {
                IosGroupedSection(
                    header = "夜间睡眠参数",
                    headerTooltip = "计算最晚安全唤醒时间时，会在任务截止时间前扣除准备时长(W)与安全缓冲(B)。"
                ) {
                    IosStepperRow(
                        title = "夜间准备时长 (W)",
                        value = nightPrep,
                        minValue = 0,
                        maxValue = 120,
                        step = 5,
                        tooltipText = "起床洗漱、出门前准备所需耗时。",
                        onValueChange = { nightPrep = it }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosStepperRow(
                        title = "夜间安全缓冲 (B)",
                        value = nightBuf,
                        minValue = 0,
                        maxValue = 120,
                        step = 5,
                        tooltipText = "防止踩点迟到的额外余量。",
                        onValueChange = { nightBuf = it }
                    )
                }
            }

            item {
                IosGroupedSection(header = "短时小憩与接入窗口") {
                    IosStepperRow(
                        title = "小憩准备时长 (W)",
                        value = napPrep,
                        minValue = 0,
                        maxValue = 60,
                        step = 5,
                        onValueChange = { napPrep = it }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosStepperRow(
                        title = "小憩安全缓冲 (B)",
                        value = napBuf,
                        minValue = 0,
                        maxValue = 60,
                        step = 5,
                        onValueChange = { napBuf = it }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosStepperRow(
                        title = "紧急介入窗口 (H)",
                        value = attentionWin,
                        minValue = 10,
                        maxValue = 240,
                        step = 10,
                        tooltipText = "高风险事项最晚唤醒时间落入此窗口内会立即唤醒；其余临近起床时间则合并。",
                        onValueChange = { attentionWin = it }
                    )
                }
            }

            item {
                IosCard(cornerRadiusDp = 14) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("算例预览（夜间模式）", style = MaterialTheme.typography.labelMedium, color = colors.accentBlue)
                        Text(
                            text = "收到 09:00 截止、预估耗时 40 分钟的事项：扣除准备 ${nightPrep} 分 + 缓冲 ${nightBuf} 分，最晚安全唤醒为 ${previewFmt.format(exampleSafeWake)}。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "高风险且距今 ≤ ${attentionWin} 分钟将立即唤醒；若原定起床早于 ${previewFmt.format(exampleSafeWake)}，则延后至原定起床。",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.labelSecondary
                        )
                    }
                }
            }

            item {
                IosGroupedSection {
                    IosActionRow(
                        text = "保存时间参数",
                        onClick = {
                            scope.launch {
                                container.settingsRepository.updateBuffers(
                                    nightPrep = nightPrep,
                                    nightBuffer = nightBuf,
                                    napPrep = napPrep,
                                    napBuffer = napBuf,
                                    attentionWindow = attentionWin
                                )
                                statusMsg = "时间参数已保存"
                            }
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsProfileSubpage(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = IosTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsState by container.settingsRepository.settings.collectAsState(initial = null)
    val settings = settingsState ?: AppSettings()

    var profileAliases by remember { mutableStateOf("") }
    var profileGroups by remember { mutableStateOf("") }
    var profileRoles by remember { mutableStateOf("") }
    var profileLocations by remember { mutableStateOf("") }
    var profileExtra by remember { mutableStateOf("") }
    var enableScheduleInAi by remember { mutableStateOf(true) }
    var workdays by remember { mutableStateOf(listOf(1, 2, 3, 4, 5)) }
    var normalWakeTime by remember { mutableStateOf("07:30") }
    var morningPrepMin by remember { mutableIntStateOf(15) }
    var commuteMin by remember { mutableIntStateOf(15) }
    var weeklySlots by remember { mutableStateOf<List<ScheduleSlot>>(emptyList()) }
    var specialExceptions by remember { mutableStateOf<List<SpecialDateException>>(emptyList()) }
    var profileHydrated by remember { mutableStateOf(false) }

    var showAddSlotSheet by remember { mutableStateOf(false) }
    var showAddExSheet by remember { mutableStateOf(false) }
    var pendingIcsResult by remember { mutableStateOf<IcsImportResult?>(null) }
    var selectedIcsSlotIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var icsImportMode by remember { mutableIntStateOf(0) } // 0=追加去重, 1=覆盖现有
    var newSlotDow by remember { mutableIntStateOf(1) }
    var newSlotStart by remember { mutableStateOf("08:00") }
    var newSlotEnd by remember { mutableStateOf("09:40") }
    var newSlotLabel by remember { mutableStateOf("") }
    var newExDate by remember { mutableStateOf(LocalDate.now().plusDays(1).toString()) }
    var newExNote by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf("") }

    suspend fun saveProfileEncrypted(slotsToSave: List<ScheduleSlot>, feedback: String) {
        val profile = UserProfileContext(
            aliases = profileAliases.trim(),
            groups = profileGroups.trim(),
            roles = profileRoles.trim(),
            locations = profileLocations.trim(),
            extraContext = profileExtra.trim(),
            enableScheduleInAi = enableScheduleInAi,
            workdays = workdays,
            normalWakeTime = normalWakeTime.trim().ifBlank { "07:30" },
            morningPrepMinutes = morningPrepMin,
            commuteMinutes = commuteMin,
            weeklySchedule = slotsToSave,
            specialExceptions = specialExceptions
        )
        val encrypted = withContext(Dispatchers.IO) {
            container.cipher.encrypt(Json.encodeToString(profile))
        }
        container.settingsRepository.updateUserProfile(encrypted)
        statusMsg = feedback
    }

    val icsPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val parseOutcome = withContext(Dispatchers.IO) {
                runCatching {
                    val maxBytes = 2 * 1024 * 1024
                    val rawBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                        val out = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val read = stream.read(chunk)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) error("日历文件超过 2MB 上限")
                            out.write(chunk, 0, read)
                        }
                        out.toByteArray()
                    } ?: error("无法读取所选文件")
                    val text = rawBytes.toString(Charsets.UTF_8)
                    IcsScheduleImporter.parse(text)
                }
            }
            parseOutcome.fold(
                onSuccess = { res ->
                    if (res.slots.isEmpty()) {
                        statusMsg = if (res.totalEventsScanned == 0) {
                            "未在文件中检测到有效 VEVENT 日历项"
                        } else {
                            val extraSkip = if (res.skippedNonRecurringOrUnsupportedCount > 0) {
                                " / ${res.skippedNonRecurringOrUnsupportedCount} 单次或暂不支持规则"
                            } else ""
                            "未提取到有效的每周/每日固定安排（已忽略 ${res.skippedAllDayCount} 全天 / ${res.skippedExpiredCount} 过期$extraSkip）"
                        }
                    } else {
                        selectedIcsSlotIds = res.slots.map { it.id }.toSet()
                        icsImportMode = 0
                        pendingIcsResult = res
                    }
                },
                onFailure = { err ->
                    statusMsg = "导入失败：${err.message ?: "文件解析异常"}"
                }
            )
        }
    }

    LaunchedEffect(settingsState) {
        val loaded = settingsState ?: return@LaunchedEffect
        if (!profileHydrated) {
            if (loaded.userProfileEncryptedJson.isNotBlank()) {
                val parsed = withContext(Dispatchers.IO) {
                    container.cipher.decrypt(loaded.userProfileEncryptedJson)
                        ?.let { runCatching { Json.decodeFromString<UserProfileContext>(it) }.getOrNull() }
                }
                if (parsed != null) {
                    profileAliases = parsed.aliases
                    profileGroups = parsed.groups
                    profileRoles = parsed.roles
                    profileLocations = parsed.locations
                    profileExtra = parsed.extraContext
                    enableScheduleInAi = parsed.enableScheduleInAi
                    workdays = parsed.workdays
                    normalWakeTime = parsed.normalWakeTime
                    morningPrepMin = parsed.morningPrepMinutes
                    commuteMin = parsed.commuteMinutes
                    weeklySlots = parsed.weeklySchedule
                    specialExceptions = parsed.specialExceptions
                }
            }
            profileHydrated = true
        }
    }

    if (pendingIcsResult != null) {
        val icsRes = pendingIcsResult!!
        val chosenSlots = icsRes.slots.filter { it.id in selectedIcsSlotIds }
        ModalBottomSheet(
            onDismissRequest = { pendingIcsResult = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.elevatedBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IosSheetHeader(
                    title = "导入 .ics 课表",
                    onCancel = { pendingIcsResult = null },
                    confirmText = "导入 (${chosenSlots.size})",
                    confirmEnabled = chosenSlots.isNotEmpty(),
                    onConfirm = {
                        val merged = IcsScheduleImporter.mergeSlots(
                            existing = weeklySlots,
                            imported = chosenSlots,
                            replaceExisting = icsImportMode == 1
                        )
                        weeklySlots = merged
                        pendingIcsResult = null
                        scope.launch {
                            saveProfileEncrypted(
                                slotsToSave = merged,
                                feedback = "已导入并保存 ${chosenSlots.size} 条日历日程（当前共 ${merged.size} 条）"
                            )
                        }
                    }
                )

                val skipNotes = buildList {
                    if (icsRes.skippedAllDayCount > 0) add("全天 ${icsRes.skippedAllDayCount}")
                    if (icsRes.skippedExpiredCount > 0) add("过期 ${icsRes.skippedExpiredCount}")
                    if (icsRes.skippedCancelledCount > 0) add("已取消 ${icsRes.skippedCancelledCount}")
                    if (icsRes.skippedNonRecurringOrUnsupportedCount > 0) {
                        add("单次/复杂规则 ${icsRes.skippedNonRecurringOrUnsupportedCount}")
                    }
                }.joinToString(" · ")

                IosStatusPill(
                    text = if (skipNotes.isBlank()) {
                        "解析到 ${icsRes.slots.size} 条周固定安排"
                    } else {
                        "解析到 ${icsRes.slots.size} 条（已略过 $skipNotes）"
                    },
                    color = colors.accentBlue,
                    icon = Icons.Default.CheckCircle
                )
                Text(
                    text = "导入边界说明：仅支持每周/每日固定重复课表或班次；单次事件、COUNT=1 及隔周/按月等复杂 RRULE 会自动跳过，请手动补录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )

                IosSegmentedControl(
                    options = listOf("追加合并（去重）", "覆盖现有课表"),
                    selectedIndex = icsImportMode,
                    onSelect = { icsImportMode = it }
                )

                IosCard(cornerRadiusDp = 14) {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        itemsIndexed(icsRes.slots, key = { _, s -> s.id }) { idx, slot ->
                            if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                            val checked = slot.id in selectedIcsSlotIds
                            val dayName = if (slot.dayOfWeek == 0) "每天" else "周${listOf("", "一", "二", "三", "四", "五", "六", "日").getOrElse(slot.dayOfWeek) { "" }}"
                            IosSettingsRow(
                                title = slot.label,
                                subtitle = "$dayName · ${slot.startTime}-${slot.endTime}",
                                onClick = {
                                    selectedIcsSlotIds = if (checked) {
                                        selectedIcsSlotIds - slot.id
                                    } else {
                                        selectedIcsSlotIds + slot.id
                                    }
                                },
                                trailing = {
                                    Icon(
                                        imageVector = if (checked) Icons.Default.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (checked) colors.accentBlue else colors.labelTertiary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showAddSlotSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddSlotSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.elevatedBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IosSheetHeader(
                    title = "添加每周日程",
                    onCancel = { showAddSlotSheet = false },
                    confirmText = "添加",
                    confirmEnabled = newSlotLabel.isNotBlank(),
                    onConfirm = {
                        weeklySlots = weeklySlots + ScheduleSlot(
                            id = UUID.randomUUID().toString(),
                            dayOfWeek = newSlotDow,
                            startTime = newSlotStart.trim(),
                            endTime = newSlotEnd.trim(),
                            label = newSlotLabel.trim(),
                            enabled = true
                        )
                        newSlotLabel = ""
                        showAddSlotSheet = false
                    }
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "日")) { (d, lbl) ->
                        IosFilterPill(
                            label = "周$lbl",
                            selected = newSlotDow == d,
                            onClick = { newSlotDow = d }
                        )
                    }
                }
                IosTextField(value = newSlotLabel, onValueChange = { newSlotLabel = it }, label = "课程 / 班次", placeholder = "如：早八高数")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IosTextField(value = newSlotStart, onValueChange = { newSlotStart = it }, label = "开始", placeholder = "08:00", modifier = Modifier.weight(1f))
                    IosTextField(value = newSlotEnd, onValueChange = { newSlotEnd = it }, label = "结束", placeholder = "09:40", modifier = Modifier.weight(1f))
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    if (showAddExSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddExSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.elevatedBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IosSheetHeader(
                    title = "添加特殊日期例外",
                    onCancel = { showAddExSheet = false },
                    confirmText = "添加",
                    confirmEnabled = newExDate.isNotBlank(),
                    onConfirm = {
                        specialExceptions = specialExceptions + SpecialDateException(
                            id = UUID.randomUUID().toString(),
                            dateIso = newExDate.trim(),
                            isDayOff = true,
                            note = newExNote.trim()
                        )
                        newExNote = ""
                        showAddExSheet = false
                    }
                )
                IosTextField(value = newExDate, onValueChange = { newExDate = it }, label = "日期 (YYYY-MM-DD)", placeholder = "2026-12-17")
                IosTextField(value = newExNote, onValueChange = { newExNote = it }, label = "说明", placeholder = "如：放假停课")
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    IosSubpageScaffold(
        title = "个人背景与作息",
        backLabel = "设置",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (statusMsg.isNotEmpty()) {
                item {
                    IosStatusPill(text = statusMsg, color = colors.green, icon = Icons.Default.CheckCircle)
                }
            }

            item {
                IosGroupedSection(
                    header = "身份画像",
                    headerTooltip = "帮助 AI 识别通知里是否点名到你或你所在的组织；全部采用本地加密存储。"
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IosTextField(value = profileAliases, onValueChange = { profileAliases = it }, label = "姓名 / 称呼", placeholder = "如：小王、张三")
                        IosTextField(value = profileGroups, onValueChange = { profileGroups = it }, label = "小组 / 班级 / 部门", placeholder = "如：软件工程2班")
                        IosTextField(value = profileRoles, onValueChange = { profileRoles = it }, label = "担任角色", placeholder = "如：班长、值班人")
                        IosTextField(value = profileLocations, onValueChange = { profileLocations = it }, label = "常驻地点", placeholder = "如：东区宿舍、实验楼")
                        IosTextField(
                            value = profileExtra,
                            onValueChange = { profileExtra = it },
                            label = "其他备注",
                            placeholder = "如：本周准备考试",
                            singleLine = false,
                            minLines = 2,
                            maxLines = 3
                        )
                    }
                }
            }

            item {
                IosGroupedSection(
                    header = "日常作息与通勤",
                    headerTooltip = "开启 48 小时摘要后，仅向 AI 发送今明关键时段，不上传完整周课表。"
                ) {
                    IosSettingsRow(
                        title = "允许近 48h 日程参与 AI 分析",
                        trailing = {
                            IosSwitch(checked = enableScheduleInAi, onCheckedChange = { enableScheduleInAi = it })
                        }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("工作日 / 上课日", style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            listOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "日").forEach { (dow, lbl) ->
                                val selected = dow in workdays
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) colors.accentBlue else colors.tertiaryGroupedBackground)
                                        .border(
                                            0.5.dp,
                                            if (selected) colors.accentBlue else colors.separator,
                                            CircleShape
                                        )
                                        .clickable {
                                            workdays = if (selected) workdays - dow else (workdays + dow).sorted()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = lbl,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) Color.White else colors.labelPrimary
                                    )
                                }
                            }
                        }
                    }
                    IosInsetDivider(startPaddingDp = 16)
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        IosTextField(
                            value = normalWakeTime,
                            onValueChange = { normalWakeTime = it },
                            label = "日常正常起床时间 (HH:mm)",
                            placeholder = "07:30"
                        )
                    }
                    IosInsetDivider(startPaddingDp = 16)
                    IosStepperRow(
                        title = "洗漱准备",
                        value = morningPrepMin,
                        minValue = 0,
                        maxValue = 90,
                        step = 5,
                        onValueChange = { morningPrepMin = it }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosStepperRow(
                        title = "通勤时长",
                        value = commuteMin,
                        minValue = 0,
                        maxValue = 120,
                        step = 5,
                        tooltipText = "需要到场时自动扣减，不与准备时长重复叠加。",
                        onValueChange = { commuteMin = it }
                    )
                }
            }

            item {
                IosGroupedSection(
                    header = "每周固定课表 / 班次 (${weeklySlots.size})",
                    headerTooltip = "仅导入每周/每日固定重复课表；单次日程、COUNT=1 及隔周等复杂规则会自动略过，不误转为永久每周循环。",
                    headerAction = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                icsPickerLauncher.launch(arrayOf("text/calendar", "application/ics", "*/*"))
                            }) {
                                Text("导入 .ics", color = colors.accentBlue)
                            }
                            IconButton(onClick = { showAddSlotSheet = true }) {
                                Icon(Icons.Default.Add, contentDescription = "添加日程", tint = colors.accentBlue)
                            }
                        }
                    }
                ) {
                    if (weeklySlots.isEmpty()) {
                        IosSettingsRow(title = "暂无固定日程", subtitle = "可点右上角「导入 .ics」或「+」手动添加")
                    } else {
                        weeklySlots.forEachIndexed { idx, slot ->
                            if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                            val dayName = if (slot.dayOfWeek == 0) "每天" else "周${listOf("", "一", "二", "三", "四", "五", "六", "日").getOrElse(slot.dayOfWeek) { "" }}"
                            IosSettingsRow(
                                title = slot.label,
                                subtitle = "$dayName · ${slot.startTime}-${slot.endTime}",
                                trailing = {
                                    TextButton(onClick = { weeklySlots = weeklySlots.filterNot { it.id == slot.id } }) {
                                        Text("移除", color = colors.red)
                                    }
                                }
                            )
                        }
                        IosInsetDivider(startPaddingDp = 0)
                        IosActionRow(
                            text = "清空全部课表",
                            textColor = colors.red,
                            onClick = { weeklySlots = emptyList() }
                        )
                    }
                }
            }

            item {
                IosGroupedSection(
                    header = "特殊日期例外 (${specialExceptions.size})",
                    headerAction = {
                        IconButton(onClick = { showAddExSheet = true }) {
                            Icon(Icons.Default.Add, contentDescription = "添加例外", tint = colors.accentBlue)
                        }
                    }
                ) {
                    if (specialExceptions.isEmpty()) {
                        IosSettingsRow(title = "暂无特殊日期例外")
                    } else {
                        specialExceptions.forEachIndexed { idx, ex ->
                            if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = ex.dateIso,
                                subtitle = "${if (ex.isDayOff) "休息/停课" else "调休"} ${ex.note}",
                                trailing = {
                                    TextButton(onClick = { specialExceptions = specialExceptions.filterNot { it.id == ex.id } }) {
                                        Text("移除", color = colors.red)
                                    }
                                }
                            )
                        }
                    }
                }
            }

            item {
                IosGroupedSection {
                    IosActionRow(
                        text = "加密保存身份与作息",
                        onClick = {
                            scope.launch {
                                saveProfileEncrypted(
                                    slotsToSave = weeklySlots,
                                    feedback = "个人身份与作息已加密保存"
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}
