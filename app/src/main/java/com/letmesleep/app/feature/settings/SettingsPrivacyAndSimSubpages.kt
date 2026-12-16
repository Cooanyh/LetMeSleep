package com.letmesleep.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.BuildConfig
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.analysis.ActiveEventSummary
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.EventAnalysisRequest
import com.letmesleep.app.domain.analysis.EventMatcher
import com.letmesleep.app.domain.analysis.ScheduleContextBuilder
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.ui.components.IosActionRow
import com.letmesleep.app.ui.components.IosCard
import com.letmesleep.app.ui.components.IosFilterPill
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosPrimaryButton
import com.letmesleep.app.ui.components.IosSecondaryButton
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.components.IosSubpageScaffold
import com.letmesleep.app.ui.components.IosSwitch
import com.letmesleep.app.ui.components.IosTextField
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private data class SimResultPreview(
    val round: Int,
    val senderLabel: String,
    val messageContent: String,
    val eventTitle: String,
    val isNewEvent: Boolean,
    val modelUsed: String,
    val validationStatus: String,
    val requiresUser: String,
    val risk: String,
    val urgency: String,
    val completionDeadline: String?,
    val latestSafeWake: String?,
    val reason: String,
    val action: String,
    val explanation: String
)

@Composable
fun SettingsPrivacySubpage(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    val settingsState by container.settingsRepository.settings.collectAsState(initial = null)
    val settings = settingsState ?: AppSettings()

    var rawDays by remember { mutableIntStateOf(7) }
    var summaryDays by remember { mutableIntStateOf(30) }
    var hydrated by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }
    var showAiPreviewDialog by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }
    var wipeIncludeFollowUps by remember { mutableStateOf(true) }

    LaunchedEffect(settingsState) {
        val loaded = settingsState ?: return@LaunchedEffect
        if (!hydrated) {
            rawDays = loaded.rawRetentionDays
            summaryDays = loaded.summaryRetentionDays
            hydrated = true
        }
    }

    if (showAiPreviewDialog) {
        val sampleText = "您的验证码为 482910，手机号 13800138000，邮箱 test@example.com，明早 09:00 前提交实验报告。"
        val (previewJson, maskedFields) = remember(settings.redactSensitiveBeforeAi, settings.privacyLevel) {
            container.aiProvider.buildUploadPreview(
                sampleMessage = sampleText,
                redact = settings.redactSensitiveBeforeAi,
                privacyLevel = settings.privacyLevel
            )
        }
        AlertDialog(
            onDismissRequest = { showAiPreviewDialog = false },
            containerColor = colors.elevatedBackground,
            title = { Text("上传载荷预览 (${settings.privacyLevel})", color = colors.labelPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (maskedFields.isNotEmpty()) {
                            "已遮蔽：${maskedFields.joinToString("、")}"
                        } else {
                            "当前未开启脱敏，示例 JSON："
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.green
                    )
                    Text(
                        text = previewJson,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.accentBlue
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAiPreviewDialog = false }) { Text("关闭", color = colors.accentBlue) }
            }
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            containerColor = colors.elevatedBackground,
            title = { Text("清空全部本地业务数据？", color = colors.labelPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "将先结束当前休息会话、取消已排闹钟并退出本应用勿扰，再永久删除已捕获消息、会话、事件、简报、唤醒计划与反馈记录（保留基础设置与来源规则）。",
                        color = colors.labelSecondary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("同时清除跨天持续关注", style = MaterialTheme.typography.bodySmall, color = colors.orange)
                        IosSwitch(
                            checked = wipeIncludeFollowUps,
                            onCheckedChange = { wipeIncludeFollowUps = it },
                            checkedColor = colors.red
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val includeFollowUps = wipeIncludeFollowUps
                        confirmWipe = false
                        scope.launch {
                            val res = container.dataRetentionManager.clearAllBusinessData(
                                includeFollowUps = includeFollowUps
                            )
                            statusMsg = res.fold(
                                onSuccess = {
                                    if (includeFollowUps) "已清空全部业务数据与持续关注" else "已清空消息、会话、计划与简报"
                                },
                                onFailure = { err ->
                                    "清空未完全成功：${err.message ?: err.javaClass.simpleName}"
                                }
                            )
                        }
                    }
                ) { Text("确认清空", color = colors.red) }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipe = false }) { Text("取消", color = colors.accentBlue) }
            }
        )
    }

    IosSubpageScaffold(
        title = "隐私保护与数据",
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
                    header = "隐私等级与预算",
                    headerTooltip = "标准：本地脱敏后发送最小上下文；严格：匿名化处理；仅本地：完全禁用云端请求。"
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("隐私保护等级", style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val levels = listOf(
                                "STANDARD" to "标准(脱敏)",
                                "STRICT" to "严格(匿名)",
                                "LOCAL_ONLY" to "仅本地"
                            )
                            items(levels) { (key, label) ->
                                IosFilterPill(
                                    label = label,
                                    selected = settings.privacyLevel == key,
                                    accentColor = if (key == "LOCAL_ONLY") colors.green else colors.accentBlue,
                                    onClick = { scope.launch { container.settingsRepository.updatePrivacyControls(privacyLevel = key) } }
                                )
                            }
                        }
                        Text("单次休息 AI 调用上限", style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(10, 30, 60, 100)) { budget ->
                                IosFilterPill(
                                    label = "$budget 次",
                                    selected = settings.maxAiCallsPerSession == budget,
                                    accentColor = colors.orange,
                                    onClick = { scope.launch { container.settingsRepository.updateMaxAiCallsPerSession(budget) } }
                                )
                            }
                        }
                    }
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "云端 AI 敏感信息脱敏",
                        titleTooltip = "上传前本地遮蔽验证码、身份证号、银行卡号与手机号。",
                        trailing = {
                            IosSwitch(
                                checked = settings.redactSensitiveBeforeAi,
                                onCheckedChange = { scope.launch { container.settingsRepository.updatePrivacyControls(redactBeforeAi = it) } }
                            )
                        }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "仅休息期间采集通知",
                        titleTooltip = "关闭非休息时段的通知监听归档，进一步减少日常留存。",
                        trailing = {
                            IosSwitch(
                                checked = settings.captureOnlyDuringRest,
                                onCheckedChange = { scope.launch { container.settingsRepository.updatePrivacyControls(captureOnlyDuringRest = it) } }
                            )
                        }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "锁屏响铃隐藏消息详情",
                        titleTooltip = "闹钟响铃界面默认遮蔽正文，需轻点「查看详情」再显示。",
                        trailing = {
                            IosSwitch(
                                checked = settings.hideContentOnLockscreen,
                                onCheckedChange = { scope.launch { container.settingsRepository.updatePrivacyControls(hideOnLockscreen = it) } }
                            )
                        }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "预览 AI 上传字段与脱敏效果",
                        showChevron = true,
                        onClick = { showAiPreviewDialog = true }
                    )
                }
            }

            item {
                IosGroupedSection(header = "数据自动保留期限") {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("消息原文保留", style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(3, 7, 14, 30)) { d ->
                                IosFilterPill(
                                    label = "$d 天",
                                    selected = rawDays == d,
                                    onClick = { rawDays = d }
                                )
                            }
                        }
                        Text("简报摘要保留", style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(7, 30, 60, 90)) { d ->
                                IosFilterPill(
                                    label = "$d 天",
                                    selected = summaryDays == d,
                                    accentColor = colors.napTeal,
                                    onClick = { summaryDays = d }
                                )
                            }
                        }
                    }
                    IosInsetDivider(startPaddingDp = 16)
                    IosActionRow(
                        text = "保存保留期限并立即清理过期数据",
                        onClick = {
                            scope.launch {
                                container.settingsRepository.updateRetention(rawDays = rawDays, summaryDays = summaryDays)
                                container.dataRetentionManager.purgeExpiredData()
                                statusMsg = "保留策略已更新并清理过期数据"
                            }
                        }
                    )
                }
            }

            item {
                IosGroupedSection {
                    IosActionRow(
                        text = "清空全部本地业务数据",
                        textColor = colors.red,
                        onClick = { confirmWipe = true }
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsSimulatorSubpage(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())

    var simTabIndex by remember { mutableIntStateOf(0) }
    var simConversation by remember { mutableStateOf("班级通知群") }
    var simSender by remember { mutableStateOf("辅导员") }
    var simRestMode by remember { mutableStateOf(RestMode.NIGHT) }
    var simWakePreset by remember { mutableStateOf("09:00") }
    var simStrategy by remember { mutableStateOf(PolicyStrategy.SMART) }
    var simMessage by remember { mutableStateOf("明天早上八点前把报名表发我，没交视为放弃") }
    var simThread by remember { mutableStateOf<List<ContextMessageSnippet>>(emptyList()) }
    var simActiveEvents by remember { mutableStateOf<List<ActiveEventSummary>>(emptyList()) }
    var simHistory by remember { mutableStateOf<List<SimResultPreview>>(emptyList()) }
    var simRunning by remember { mutableStateOf(false) }

    var loadedProfile by remember { mutableStateOf(UserProfileContext()) }
    LaunchedEffect(settings.userProfileEncryptedJson) {
        if (settings.userProfileEncryptedJson.isNotBlank()) {
            val parsed = withContext(Dispatchers.IO) {
                container.cipher.decrypt(settings.userProfileEncryptedJson)
                    ?.let { runCatching { Json.decodeFromString<UserProfileContext>(it) }.getOrNull() }
            }
            if (parsed != null) loadedProfile = parsed
        }
    }

    IosSubpageScaffold(
        title = "AI 模拟器与历史回放",
        backLabel = "设置",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                IosSegmentedControl(
                    options = listOf("多轮消息模拟", "历史会话回放"),
                    selectedIndex = simTabIndex,
                    onSelect = { simTabIndex = it }
                )
            }

            if (simTabIndex == 1) {
                item {
                    HistoricalReplaySection(
                        container = container,
                        prepMinutes = settings.nightPrepMinutes,
                        bufferMinutes = settings.nightBufferMinutes,
                        attentionMinutes = settings.attentionWindowMinutes
                    )
                }
            } else {
                item {
                    val presets = listOf(
                        "紧急截止" to "明天早上八点前把报名表交给我，逾期视为放弃",
                        "同事项延期" to "通知一下，报名表截止时间延期到明天下午五点",
                        "同群新事项" to "明天上午八点半在学校南门口准时集合",
                        "普通晚安" to "早点睡吧，明天上午没课"
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(presets) { (tag, content) ->
                            IosFilterPill(
                                label = tag,
                                selected = simMessage == content,
                                onClick = { simMessage = content }
                            )
                        }
                    }
                }

                item {
                    IosGroupedSection(
                        header = "模拟消息参数",
                        headerTooltip = "全程运行于独立沙盒与虚拟时钟，绝不触发真实闹钟或勿扰。"
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IosTextField(value = simConversation, onValueChange = { simConversation = it }, label = "来源会话", placeholder = "群名", modifier = Modifier.weight(1f))
                                IosTextField(value = simSender, onValueChange = { simSender = it }, label = "发信人", placeholder = "发信人", modifier = Modifier.weight(1f))
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    IosFilterPill(
                                        label = if (simRestMode == RestMode.NIGHT) "夜间" else "小憩",
                                        selected = true,
                                        onClick = { simRestMode = if (simRestMode == RestMode.NIGHT) RestMode.NAP else RestMode.NIGHT }
                                    )
                                }
                                items(listOf("自然醒", "07:30", "09:00")) { wakeOpt ->
                                    IosFilterPill(
                                        label = "起床 $wakeOpt",
                                        selected = simWakePreset == wakeOpt,
                                        accentColor = colors.orange,
                                        onClick = { simWakePreset = wakeOpt }
                                    )
                                }
                                items(listOf(PolicyStrategy.SMART, PolicyStrategy.HIGH_ATTENTION, PolicyStrategy.LOW_ATTENTION)) { st ->
                                    IosFilterPill(
                                        label = UiFormatters.formatPolicyStrategyShort(st.name),
                                        selected = simStrategy == st,
                                        accentColor = colors.sleepIndigo,
                                        onClick = { simStrategy = st }
                                    )
                                }
                            }
                            IosTextField(
                                value = simMessage,
                                onValueChange = { simMessage = it },
                                label = "模拟消息内容",
                                placeholder = "输入需要测试的消息正文",
                                singleLine = false,
                                minLines = 2
                            )
                        }
                    }
                }

                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IosPrimaryButton(
                            text = if (simRunning) "试算中..." else if (simThread.isEmpty()) "运行模拟分析" else "追加下一条",
                            icon = Icons.Default.PlayArrow,
                            enabled = !simRunning && simMessage.isNotBlank(),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    simRunning = true
                                    val zone = ZoneId.systemDefault()
                                    val nowDt = OffsetDateTime.now(zone)
                                    val msgId = "m-dry-${simThread.size + 1}"
                                    val newSnippet = ContextMessageSnippet(
                                        messageId = msgId,
                                        senderLabel = simSender.ifBlank { "测试发信人" },
                                        content = simMessage.trim(),
                                        receivedAtIso = nowDt.toString()
                                    )
                                    val updatedThread = simThread + newSnippet
                                    val plannedEndIso = when (simWakePreset) {
                                        "07:30" -> {
                                            val t = LocalTime.of(7, 30)
                                            val d = if (nowDt.toLocalTime().isAfter(t)) LocalDate.now(zone).plusDays(1) else LocalDate.now(zone)
                                            OffsetDateTime.of(d, t, zone.rules.getOffset(nowDt.toInstant())).toString()
                                        }
                                        "09:00" -> {
                                            val t = LocalTime.of(9, 0)
                                            val d = if (nowDt.toLocalTime().isAfter(t)) LocalDate.now(zone).plusDays(1) else LocalDate.now(zone)
                                            OffsetDateTime.of(d, t, zone.rules.getOffset(nowDt.toInstant())).toString()
                                        }
                                        else -> null
                                    }
                                    val simScheduleSummary = ScheduleContextBuilder.buildMinimalSummary(
                                        profile = loadedProfile,
                                        now = nowDt,
                                        redactSensitive = settings.redactSensitiveBeforeAi
                                    )
                                    val candidateId = "sim-event-${simActiveEvents.size + 1}"
                                    val req = EventAnalysisRequest(
                                        requestId = UUID.randomUUID().toString(),
                                        sessionId = "dry-run",
                                        eventId = candidateId,
                                        eventRevision = 1,
                                        currentTimeIso = nowDt.toString(),
                                        zoneId = zone.id,
                                        restMode = simRestMode,
                                        plannedEndTimeIso = plannedEndIso,
                                        appliedStrategy = simStrategy,
                                        conversationLabel = simConversation.ifBlank { "模拟会话" },
                                        messages = updatedThread,
                                        userProfile = loadedProfile,
                                        activeEvents = simActiveEvents,
                                        relevantScheduleSummary = simScheduleSummary
                                    )
                                    val simCommute = if (loadedProfile.enableScheduleInAi) loadedProfile.commuteMinutes.coerceIn(0, 120) else 0
                                    val wakeCfg = if (simRestMode == RestMode.NIGHT) {
                                        WakeCalculationConfig(settings.nightPrepMinutes, settings.nightBufferMinutes, settings.attentionWindowMinutes, commuteMinutes = simCommute)
                                    } else {
                                        WakeCalculationConfig(settings.napPrepMinutes, settings.napBufferMinutes, settings.attentionWindowMinutes, commuteMinutes = simCommute)
                                    }
                                    val outcome = container.aggregationEngine.evaluate(
                                        request = req,
                                        currentRevisionProvider = { 1 },
                                        priorRisk = null,
                                        reliableNormalWakeAt = plannedEndIso?.let { OffsetDateTime.parse(it).toInstant() },
                                        wakeConfig = wakeCfg
                                    )
                                    val d = outcome.decision
                                    val matchedId = EventMatcher.resolveTargetEventId(
                                        aiMatchedEventId = d.matchedEventId,
                                        messageContent = newSnippet.content,
                                        activeEvents = simActiveEvents,
                                        isFallback = outcome.validationStatus != "VALID"
                                    )
                                    val isNew = matchedId == null
                                    val targetEvId = matchedId ?: candidateId
                                    val evTitle = d.eventTitle?.trim()?.takeIf { it.isNotEmpty() }
                                        ?: simActiveEvents.firstOrNull { it.eventId == targetEvId }?.title
                                        ?: "${newSnippet.senderLabel} 事项"

                                    val newSummary = ActiveEventSummary(
                                        eventId = targetEvId,
                                        title = evTitle,
                                        status = d.eventStatus.name,
                                        risk = d.risk.name,
                                        completionDeadlineAt = d.completionDeadlineAt,
                                        reason = d.reason
                                    )
                                    simActiveEvents = simActiveEvents.filterNot { it.eventId == targetEvId } + newSummary
                                    simThread = updatedThread

                                    val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm")
                                    val latestSafeStr = if (outcome.wakeResult?.action == WakeAction.DEFER_TO_SESSION_END) {
                                        "延至正常起床（无提醒待办）"
                                    } else {
                                        outcome.wakeResult?.latestSafeWakeAt?.let { fmt.format(it.atZone(zone)) }
                                    }
                                    val deadlineStr = d.completionDeadlineAt?.let { UiFormatters.formatIsoToFriendlyLocal(it) }

                                    simHistory = simHistory + SimResultPreview(
                                        round = simHistory.size + 1,
                                        senderLabel = newSnippet.senderLabel,
                                        messageContent = newSnippet.content,
                                        eventTitle = evTitle,
                                        isNewEvent = isNew,
                                        modelUsed = outcome.modelUsed,
                                        validationStatus = UiFormatters.formatValidationStatus(outcome.validationStatus),
                                        requiresUser = UiFormatters.formatRequiresUser(d.requiresUser.name),
                                        risk = UiFormatters.formatRiskLabel(d.risk.name),
                                        urgency = UiFormatters.formatUrgencyLabel(d.urgency.name),
                                        completionDeadline = deadlineStr,
                                        latestSafeWake = latestSafeStr,
                                        reason = d.reason,
                                        action = UiFormatters.formatWakeAction(outcome.wakeResult?.action?.name ?: "IGNORE_TO_SUMMARY"),
                                        explanation = outcome.wakeResult?.explanation.orEmpty()
                                    )
                                    simRunning = false
                                }
                            }
                        )
                        if (simHistory.isNotEmpty()) {
                            IosSecondaryButton(
                                text = "清空",
                                textColor = colors.red,
                                modifier = Modifier.weight(0.36f),
                                onClick = {
                                    simThread = emptyList()
                                    simActiveEvents = emptyList()
                                    simHistory = emptyList()
                                }
                            )
                        }
                    }
                }

                items(simHistory.reversed(), key = { it.round }) { res ->
                    IosCard(cornerRadiusDp = 14) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "#${res.round} [${if (res.isNewEvent) "新建" else "更新"}] ${res.eventTitle}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.orange
                            )
                            Text("${res.senderLabel}: ${res.messageContent}", style = MaterialTheme.typography.bodySmall, color = colors.labelSecondary)
                            Text("${res.action} · ${res.risk} · ${res.requiresUser}", style = MaterialTheme.typography.titleSmall, color = colors.accentBlue)
                            if (res.completionDeadline != null || res.latestSafeWake != null) {
                                Text(
                                    text = "截止：${res.completionDeadline ?: "无"} · 最晚安全：${res.latestSafeWake ?: "无"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.green
                                )
                            }
                            Text(
                                text = "${res.urgency} · ${res.modelUsed} (${res.validationStatus})",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.labelTertiary
                            )
                            Text(res.reason, style = MaterialTheme.typography.bodySmall, color = colors.labelPrimary)
                            if (res.explanation.isNotBlank()) {
                                Text(res.explanation, style = MaterialTheme.typography.bodySmall, color = colors.labelSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsAboutSubpage(
    onBack: () -> Unit
) {
    val colors = IosTheme.colors
    IosSubpageScaffold(
        title = "关于与安全声明",
        backLabel = "设置",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                IosGroupedSection(header = "应用信息") {
                    IosSettingsRow(
                        icon = Icons.Default.Shield,
                        iconTint = colors.sleepIndigo,
                        title = "我要睡觉 · LetMeSleep",
                        valueText = "v${BuildConfig.VERSION_NAME}"
                    )
                    IosInsetDivider()
                    IosSettingsRow(
                        icon = Icons.Default.Lock,
                        iconTint = colors.green,
                        title = "隐私与安全机制",
                        subtitle = "密钥与通知正文全部采用本地 Keystore 加密，无遥测、无云账号同步、已禁用系统自动备份；AI 仅保留建议权，最终响铃由本地确定性状态机执行。"
                    )
                }
            }
        }
    }
}
