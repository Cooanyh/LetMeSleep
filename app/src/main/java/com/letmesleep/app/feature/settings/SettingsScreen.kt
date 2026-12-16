package com.letmesleep.app.feature.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.ai.AiProviderPresets
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.analysis.ActiveEventSummary
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.EventAnalysisRequest
import com.letmesleep.app.domain.analysis.EventMatcher
import com.letmesleep.app.domain.analysis.ScheduleContextBuilder
import com.letmesleep.app.domain.analysis.ScheduleSlot
import com.letmesleep.app.domain.analysis.SpecialDateException
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeAction
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.NocturneQuickChip
import com.letmesleep.app.ui.components.NocturneStaggerItem
import com.letmesleep.app.ui.components.NocturneStepperRow
import com.letmesleep.app.ui.components.RotatingChevron
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val aiStatus by container.aiProvider.status.collectAsState()

    var selectedPreset by remember { mutableStateOf(AiProviderPresets.all.first()) }
    var baseUrl by remember { mutableStateOf(AiProviderPresets.all.first().baseUrl) }
    var model by remember { mutableStateOf(AiProviderPresets.all.first().defaultModel) }
    var apiKeyInput by remember { mutableStateOf("") }
    var timeoutSec by remember { mutableStateOf("20") }
    var consentGranted by remember { mutableStateOf(false) }

    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var showModelSheet by remember { mutableStateOf(false) }
    var modelSearch by remember { mutableStateOf("") }
    var fetchingModels by remember { mutableStateOf(false) }

    var nightPrep by remember { mutableIntStateOf(15) }
    var nightBuf by remember { mutableIntStateOf(15) }
    var napPrep by remember { mutableIntStateOf(5) }
    var napBuf by remember { mutableIntStateOf(10) }
    var attentionWin by remember { mutableIntStateOf(60) }

    var rawDays by remember { mutableIntStateOf(7) }
    var summaryDays by remember { mutableIntStateOf(30) }

    var profileAliases by remember { mutableStateOf("") }
    var profileGroups by remember { mutableStateOf("") }
    var profileRoles by remember { mutableStateOf("") }
    var profileLocations by remember { mutableStateOf("") }
    var profileExtra by remember { mutableStateOf("") }
    var profileHydrated by remember { mutableStateOf(false) }
    var enableScheduleInAi by remember { mutableStateOf(true) }
    var workdays by remember { mutableStateOf(listOf(1, 2, 3, 4, 5)) }
    var normalWakeTime by remember { mutableStateOf("07:30") }
    var morningPrepMin by remember { mutableIntStateOf(15) }
    var commuteMin by remember { mutableIntStateOf(15) }
    var weeklySlots by remember { mutableStateOf<List<ScheduleSlot>>(emptyList()) }
    var specialExceptions by remember { mutableStateOf<List<SpecialDateException>>(emptyList()) }
    var newSlotDow by remember { mutableIntStateOf(1) }
    var newSlotStart by remember { mutableStateOf("08:00") }
    var newSlotEnd by remember { mutableStateOf("09:40") }
    var newSlotLabel by remember { mutableStateOf("") }
    var newExDate by remember { mutableStateOf(LocalDate.now().plusDays(1).toString()) }
    var newExNote by remember { mutableStateOf("") }

    var inputPriceInput by remember { mutableStateOf("") }
    var outputPriceInput by remember { mutableStateOf("") }
    var simTabIndex by remember { mutableIntStateOf(0) } // 0=新消息模拟, 1=历史回放
    var wipeIncludeFollowUps by remember { mutableStateOf(false) }

    var simConversation by remember { mutableStateOf("班级通知群") }
    var simSender by remember { mutableStateOf("辅导员") }
    var simRestMode by remember { mutableStateOf(RestMode.NIGHT) }
    var simWakePreset by remember { mutableStateOf("09:00") } // 自然醒 | 07:30 | 09:00
    var simStrategy by remember { mutableStateOf(PolicyStrategy.SMART) }
    var simMessage by remember { mutableStateOf("明天早上八点前把报名表发我，没交视为放弃") }
    var simThread by remember { mutableStateOf<List<ContextMessageSnippet>>(emptyList()) }
    var simActiveEvents by remember { mutableStateOf<List<ActiveEventSummary>>(emptyList()) }
    var simHistory by remember { mutableStateOf<List<SimResultPreview>>(emptyList()) }
    var simRunning by remember { mutableStateOf(false) }

    var statusMsg by remember { mutableStateOf("") }
    var confirmWipe by remember { mutableStateOf(false) }
    var showAiPreviewDialog by remember { mutableStateOf(false) }

    var expandAi by remember { mutableStateOf(aiStatus != AiProviderStatus.CONNECTED) }
    var expandProfile by remember { mutableStateOf(false) }
    var expandSim by remember { mutableStateOf(false) }
    var expandBuffers by remember { mutableStateOf(false) }

    LaunchedEffect(settings) {
        if (settings.aiBaseUrl.isNotBlank()) {
            baseUrl = settings.aiBaseUrl
            selectedPreset = AiProviderPresets.matchByBaseUrl(settings.aiBaseUrl)
        }
        if (settings.aiModel.isNotBlank()) model = settings.aiModel
        timeoutSec = settings.aiTimeoutSeconds.toString()
        consentGranted = settings.aiCloudConsentGranted
        nightPrep = settings.nightPrepMinutes
        nightBuf = settings.nightBufferMinutes
        napPrep = settings.napPrepMinutes
        napBuf = settings.napBufferMinutes
        attentionWin = settings.attentionWindowMinutes
        rawDays = settings.rawRetentionDays
        summaryDays = settings.summaryRetentionDays
        if (inputPriceInput.isEmpty() && settings.aiInputPricePerMillion != null) {
            inputPriceInput = settings.aiInputPricePerMillion.toString()
        }
        if (outputPriceInput.isEmpty() && settings.aiOutputPricePerMillion != null) {
            outputPriceInput = settings.aiOutputPricePerMillion.toString()
        }

        if (settings.userProfileEncryptedJson.isNotBlank() && !profileHydrated) {
            val parsed = withContext(Dispatchers.IO) {
                val decrypted = container.cipher.decrypt(settings.userProfileEncryptedJson)
                decrypted?.let { runCatching { Json.decodeFromString<UserProfileContext>(it) }.getOrNull() }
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
                profileHydrated = true
            }
        }
    }

    LaunchedEffect(apiKeyInput, baseUrl) {
        val trimmedKey = apiKeyInput.trim()
        if (trimmedKey.length >= 16 && baseUrl.isNotBlank()) {
            delay(900L)
            fetchingModels = true
            val res = container.aiProvider.fetchModels(baseUrl, trimmedKey)
            fetchingModels = false
            res.onSuccess { list ->
                fetchedModels = list
                if (model.isBlank() || !list.contains(model)) {
                    model = list.first()
                }
                statusMsg = "已自动拉取 ${list.size} 个可用模型，点击模型框可选择"
            }
        }
    }

    if (showModelSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("选择可用模型 (${fetchedModels.size})", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                OutlinedTextField(
                    value = modelSearch,
                    onValueChange = { modelSearch = it },
                    label = { Text("搜索模型名称") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                val filtered = remember(fetchedModels, modelSearch) {
                    if (modelSearch.isBlank()) fetchedModels
                    else fetchedModels.filter { it.contains(modelSearch, ignoreCase = true) }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(filtered) { itemModel ->
                        IosSettingsRow(
                            title = itemModel,
                            valueText = if (itemModel == model) "当前" else null,
                            valueColor = IosPalette.AccentBlue,
                            onClick = {
                                model = itemModel
                                showModelSheet = false
                            }
                        )
                        IosInsetDivider(startPaddingDp = 16)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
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
            containerColor = IosPalette.DeepNightSurface,
            title = { Text("云端 AI 上传字段预览 (${settings.privacyLevel})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (maskedFields.isNotEmpty()) {
                            "已遮蔽/保护项：${maskedFields.joinToString("、")}"
                        } else {
                            "当前未开启脱敏，以下为实际发送的 JSON 结构示例："
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = IosPalette.Green
                    )
                    Text(
                        text = previewJson,
                        style = MaterialTheme.typography.labelSmall,
                        color = IosPalette.IceBlue
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAiPreviewDialog = false }) { Text("关闭") }
            }
        )
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            containerColor = IosPalette.DeepNightSurface,
            title = { Text("确认清空全部本地业务数据？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("将永久删除已捕获消息、事件、证据与决策日志（保留系统设置与规则）。")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "同时清除「持续关注」跨天事项",
                            style = MaterialTheme.typography.bodySmall,
                            color = IosPalette.Amber
                        )
                        Switch(
                            checked = wipeIncludeFollowUps,
                            onCheckedChange = { wipeIncludeFollowUps = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Red)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val includeFollowUps = wipeIncludeFollowUps
                        confirmWipe = false
                        scope.launch {
                            container.notificationIngestor.clearAllCapturedData()
                            container.database.eventDao().deleteAllDecisions()
                            container.database.eventDao().deleteAllEvidences()
                            container.database.eventDao().deleteAllEvents()
                            if (includeFollowUps) {
                                container.database.persistentFollowUpDao().deleteAll()
                            }
                            statusMsg = if (includeFollowUps) {
                                "已清空全部通知、事件、决策与持续关注事项"
                            } else {
                                "已清空通知、事件与决策记录（保留了持续关注事项）"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IosPalette.Red)
                ) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipe = false }) { Text("取消") }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                Text("设置", style = MaterialTheme.typography.headlineMedium, color = IosPalette.LabelPrimary)
            }
        }

        if (statusMsg.isNotEmpty()) {
            item {
                CompactStatusBadge(
                    text = statusMsg,
                    icon = Icons.Default.CheckCircle,
                    color = if (statusMsg.contains("失败") || statusMsg.contains("异常")) IosPalette.Red else IosPalette.IceBlue
                )
            }
        }

        item {
            IosGroupedSection(
                header = "AI 事件理解服务",
                footer = "输入 API Key 后将自动请求 /models 拉取可用模型；密钥使用 Keystore 加密存储。"
            ) {
                IosSettingsRow(
                    icon = Icons.Default.AutoAwesome,
                    iconTint = IosPalette.AccentBlue,
                    title = "${selectedPreset.displayName} · ${model.ifBlank { "未选模型" }}",
                    subtitle = when (aiStatus) {
                        AiProviderStatus.CONNECTED -> if (consentGranted) "已连接并允许最小上下文发送" else "已连接（未开启发送同意）"
                        AiProviderStatus.NOT_CONFIGURED -> "点击展开配置 API Key"
                        AiProviderStatus.ERROR -> "连接异常，点击排查"
                    },
                    onClick = { expandAi = !expandAi },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = when (aiStatus) {
                                    AiProviderStatus.CONNECTED -> "已连接"
                                    AiProviderStatus.NOT_CONFIGURED -> "未配置"
                                    AiProviderStatus.ERROR -> "异常"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = when {
                                    aiStatus == AiProviderStatus.CONNECTED && consentGranted -> IosPalette.Green
                                    aiStatus == AiProviderStatus.CONNECTED -> IosPalette.Amber
                                    aiStatus == AiProviderStatus.ERROR -> IosPalette.Red
                                    else -> IosPalette.LabelSecondary
                                }
                            )
                            RotatingChevron(expanded = expandAi)
                        }
                    }
                )

                AnimatedVisibility(
                    visible = expandAi,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(modifier = Modifier.animateContentSize()) {
                        IosInsetDivider()
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(AiProviderPresets.all, key = { it.id }) { preset ->
                                FilterChip(
                                    selected = selectedPreset.id == preset.id,
                                    onClick = {
                                        selectedPreset = preset
                                        if (!preset.isCustom) {
                                            baseUrl = preset.baseUrl
                                            model = preset.defaultModel
                                        }
                                    },
                                    label = { Text(preset.displayName) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = IosPalette.AccentBlue.copy(alpha = 0.24f),
                                        selectedLabelColor = IosPalette.IceBlue,
                                        containerColor = IosPalette.ObsidianBase.copy(alpha = 0.5f),
                                        labelColor = IosPalette.LabelSecondary
                                    )
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = baseUrl,
                                onValueChange = {
                                    baseUrl = it
                                    selectedPreset = AiProviderPresets.matchByBaseUrl(it)
                                },
                                label = { Text("Base URL") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = apiKeyInput,
                                onValueChange = { apiKeyInput = it },
                                label = {
                                    Text(
                                        if (settings.aiApiKeyEncrypted.isNotBlank()) {
                                            "API Key（已加密保存，输入新 Key 自动拉取模型）"
                                        } else {
                                            "API Key（输入后自动拉取模型）"
                                        }
                                    )
                                },
                                visualTransformation = PasswordVisualTransformation(),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = model,
                                    onValueChange = { model = it },
                                    label = { Text("模型名称") },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                Button(
                                    onClick = {
                                        if (fetchedModels.isNotEmpty() && apiKeyInput.isBlank()) {
                                            showModelSheet = true
                                        } else {
                                            scope.launch {
                                                fetchingModels = true
                                                val res = container.aiProvider.fetchModels(baseUrl, apiKeyInput.takeIf { it.isNotBlank() })
                                                fetchingModels = false
                                                res.fold(
                                                    onSuccess = { list ->
                                                        fetchedModels = list
                                                        showModelSheet = true
                                                    },
                                                    onFailure = { err ->
                                                        statusMsg = "拉取模型失败: ${err.message}"
                                                    }
                                                )
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = IosPalette.ElevatedSurface),
                                    modifier = Modifier.padding(top = 6.dp)
                                ) {
                                    Text(if (fetchingModels) "拉取中" else "选模型")
                                }
                            }
                            OutlinedTextField(
                                value = timeoutSec,
                                onValueChange = { timeoutSec = it.filter(Char::isDigit) },
                                label = { Text("超时时间（秒）") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = inputPriceInput,
                                    onValueChange = { inputPriceInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                                    label = { Text("输入单价/百万Token(可选)") },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = outputPriceInput,
                                    onValueChange = { outputPriceInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                                    label = { Text("输出单价/百万Token(可选)") },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                            }
                        }
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(
                            title = "允许向上述地址发送最少上下文",
                            subtitle = if (!consentGranted) "未开启时所有消息将走本地兜底，不请求云端 AI" else null,
                            trailing = {
                                Switch(
                                    checked = consentGranted,
                                    onCheckedChange = { consentGranted = it },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Green)
                                )
                            }
                        )
                        IosInsetDivider(startPaddingDp = 16)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        val encryptedKey = if (apiKeyInput.isNotBlank()) {
                                            withContext(Dispatchers.IO) {
                                                container.cipher.encrypt(apiKeyInput.trim())
                                            }
                                        } else {
                                            null
                                        }
                                        container.settingsRepository.updateAiConfig(
                                            baseUrl = baseUrl,
                                            model = model,
                                            apiKeyEncrypted = encryptedKey,
                                            timeoutSeconds = timeoutSec.toIntOrNull() ?: 20,
                                            consentGranted = consentGranted
                                        )
                                        container.settingsRepository.updateAiPricing(
                                            inputPricePerMillion = inputPriceInput.toDoubleOrNull(),
                                            outputPricePerMillion = outputPriceInput.toDoubleOrNull()
                                        )
                                        apiKeyInput = ""
                                        statusMsg = if (consentGranted) "AI 配置已保存" else "AI 配置已保存（注意：尚未开启发送同意开关）"
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("保存配置") }
                            Button(
                                onClick = {
                                    scope.launch {
                                        statusMsg = "正在测试连接..."
                                        val encryptedKey = if (apiKeyInput.isNotBlank()) {
                                            withContext(Dispatchers.IO) {
                                                container.cipher.encrypt(apiKeyInput.trim())
                                            }
                                        } else {
                                            null
                                        }
                                        container.settingsRepository.updateAiConfig(
                                            baseUrl = baseUrl,
                                            model = model,
                                            apiKeyEncrypted = encryptedKey,
                                            timeoutSeconds = timeoutSec.toIntOrNull() ?: 20,
                                            consentGranted = consentGranted
                                        )
                                        container.settingsRepository.updateAiPricing(
                                            inputPricePerMillion = inputPriceInput.toDoubleOrNull(),
                                            outputPricePerMillion = outputPriceInput.toDoubleOrNull()
                                        )
                                        val res = container.aiProvider.testConnectionWithInputs(baseUrl, model, apiKeyInput.takeIf { it.isNotBlank() })
                                        if (apiKeyInput.isNotBlank()) apiKeyInput = ""
                                        statusMsg = res.fold(
                                            onSuccess = {
                                                if (consentGranted) "测试通过: $it"
                                                else "测试通过: $it（请开启上方发送同意开关以启用云端分析）"
                                            },
                                            onFailure = { "连接失败: ${it.message}" }
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = IosPalette.ElevatedSurface)
                            ) { Text("保存并测试") }
                        }
                    }
                }
            }
        }

        item {
            val profileSummary = listOf(profileAliases, profileGroups, profileRoles)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .ifBlank { "未填写" }
            IosGroupedSection(
                header = "个人身份与作息日程背景",
                footer = "本地加密保存；关闭云端日程后仅本地计算使用，默认不上传完整课表和地址。"
            ) {
                IosSettingsRow(
                    icon = Icons.Default.Person,
                    iconTint = IosPalette.AuroraViolet,
                    title = "身份画像与日程作息",
                    subtitle = "$profileSummary · 起床 $normalWakeTime · 通勤 ${commuteMin}分",
                    onClick = { expandProfile = !expandProfile },
                    trailing = {
                        RotatingChevron(expanded = expandProfile)
                    }
                )
                AnimatedVisibility(
                    visible = expandProfile,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IosSettingsRow(
                            title = "允许近48小时日程摘要参与 AI 分析",
                            subtitle = if (enableScheduleInAi) "仅发送今日/明日关键时段，不上传完整周课表" else "已关闭：日程仅用于本地提醒展示",
                            trailing = {
                                Switch(
                                    checked = enableScheduleInAi,
                                    onCheckedChange = { enableScheduleInAi = it },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Green)
                                )
                            }
                        )
                        OutlinedTextField(
                            value = profileAliases,
                            onValueChange = { profileAliases = it },
                            label = { Text("姓名 / 外号 / 称呼") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = profileGroups,
                            onValueChange = { profileGroups = it },
                            label = { Text("所属小组 / 组织 / 班级") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = profileRoles,
                            onValueChange = { profileRoles = it },
                            label = { Text("担任职务 / 角色") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = profileLocations,
                            onValueChange = { profileLocations = it },
                            label = { Text("关联地点") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = profileExtra,
                            onValueChange = { profileExtra = it },
                            label = { Text("其他关联信息") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 3
                        )

                        Text("工作日 / 上课日", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val dowLabels = listOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "日")
                            items(dowLabels) { (dow, lbl) ->
                                NocturneQuickChip(
                                    label = "周$lbl",
                                    selected = dow in workdays,
                                    accentColor = IosPalette.AccentBlue,
                                    onClick = {
                                        workdays = if (dow in workdays) workdays - dow else (workdays + dow).sorted()
                                    }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = normalWakeTime,
                            onValueChange = { normalWakeTime = it },
                            label = { Text("日常正常起床时间 (HH:mm)") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        NocturneStepperRow(
                            title = "洗漱准备时长",
                            value = morningPrepMin,
                            minValue = 0,
                            maxValue = 90,
                            step = 5,
                            onValueChange = { morningPrepMin = it }
                        )
                        NocturneStepperRow(
                            title = "通勤时长（需要到场时扣减，不重复扣准备）",
                            value = commuteMin,
                            minValue = 0,
                            maxValue = 120,
                            step = 5,
                            onValueChange = { commuteMin = it }
                        )

                        Text("每周固定课表 / 工作安排 (${weeklySlots.size})", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                        weeklySlots.forEach { slot ->
                            val dayName = if (slot.dayOfWeek == 0) "每天" else "周${listOf("", "一", "二", "三", "四", "五", "六", "日").getOrElse(slot.dayOfWeek) { "" }}"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "$dayName ${slot.startTime}-${slot.endTime} ${slot.label}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IosPalette.LabelPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    weeklySlots = weeklySlots.filterNot { it.id == slot.id }
                                }) { Text("移除", color = IosPalette.Red) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = newSlotStart,
                                onValueChange = { newSlotStart = it },
                                label = { Text("开始") },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(0.8f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = newSlotEnd,
                                onValueChange = { newSlotEnd = it },
                                label = { Text("结束") },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(0.8f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = newSlotLabel,
                                onValueChange = { newSlotLabel = it },
                                label = { Text("课程/班次") },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1.2f),
                                singleLine = true
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "日")) { (d, lbl) ->
                                NocturneQuickChip(
                                    label = "周$lbl",
                                    selected = newSlotDow == d,
                                    accentColor = IosPalette.IceBlue,
                                    onClick = { newSlotDow = d }
                                )
                            }
                            item {
                                NocturneQuickChip(
                                    label = "+ 添加日程",
                                    selected = false,
                                    accentColor = IosPalette.Green,
                                    onClick = {
                                        if (newSlotLabel.isNotBlank()) {
                                            weeklySlots = weeklySlots + ScheduleSlot(
                                                id = UUID.randomUUID().toString(),
                                                dayOfWeek = newSlotDow,
                                                startTime = newSlotStart.trim(),
                                                endTime = newSlotEnd.trim(),
                                                label = newSlotLabel.trim(),
                                                enabled = true
                                            )
                                            newSlotLabel = ""
                                        }
                                    }
                                )
                            }
                        }

                        Text("特殊日期例外 (${specialExceptions.size})", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                        specialExceptions.forEach { ex ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${ex.dateIso} · ${if (ex.isDayOff) "休息/停课" else "调休上班"} ${ex.note}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IosPalette.LabelPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    specialExceptions = specialExceptions.filterNot { it.id == ex.id }
                                }) { Text("移除", color = IosPalette.Red) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newExDate,
                                onValueChange = { newExDate = it },
                                label = { Text("日期 YYYY-MM-DD") },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = newExNote,
                                onValueChange = { newExNote = it },
                                label = { Text("说明(如放假)") },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            TextButton(onClick = {
                                if (newExDate.isNotBlank()) {
                                    specialExceptions = specialExceptions + SpecialDateException(
                                        id = UUID.randomUUID().toString(),
                                        dateIso = newExDate.trim(),
                                        isDayOff = true,
                                        note = newExNote.trim()
                                    )
                                    newExNote = ""
                                }
                            }) { Text("添加") }
                        }

                        Button(
                            onClick = {
                                scope.launch {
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
                                        weeklySchedule = weeklySlots,
                                        specialExceptions = specialExceptions
                                    )
                                    val encrypted = withContext(Dispatchers.IO) {
                                        val jsonStr = Json.encodeToString(profile)
                                        container.cipher.encrypt(jsonStr)
                                    }
                                    container.settingsRepository.updateUserProfile(encrypted)
                                    statusMsg = "个人身份与作息日程已加密保存"
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("加密保存背景与作息") }
                    }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "AI 模拟器与历史回放",
                footer = "全程使用独立模拟环境与虚拟时钟，绝不触发真实响铃或勿扰。"
            ) {
                IosSettingsRow(
                    icon = Icons.Default.Science,
                    iconTint = IosPalette.IceBlue,
                    title = "AI 值守模拟与历史回放 (${simHistory.size} 轮)",
                    subtitle = "新消息试算 / 已结束会话策略回放对比",
                    onClick = { expandSim = !expandSim },
                    trailing = {
                        RotatingChevron(expanded = expandSim)
                    }
                )
                AnimatedVisibility(
                    visible = expandSim,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IosSegmentedControl(
                            options = listOf("新消息多轮模拟", "历史会话回放"),
                            selectedIndex = simTabIndex,
                            onSelect = { simTabIndex = it }
                        )
                        if (simTabIndex == 1) {
                            HistoricalReplaySection(
                                container = container,
                                prepMinutes = nightPrep,
                                bufferMinutes = nightBuf,
                                attentionMinutes = attentionWin
                            )
                        } else {
                        val presets = listOf(
                            "紧急截止" to "明天早上八点前把报名表交给我，逾期视为放弃",
                            "同一事项延期" to "通知一下，报名表截止时间延期到明天下午五点",
                            "同群新事项" to "明天上午八点半在学校南门口准时集合",
                            "普通晚安" to "早点睡吧，明天上午没课"
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(presets) { (tag, content) ->
                                NocturneQuickChip(
                                    label = tag,
                                    selected = simMessage == content,
                                    accentColor = IosPalette.IceBlue,
                                    onClick = { simMessage = content }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = simConversation,
                                onValueChange = { simConversation = it },
                                label = { Text("来源会话") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = simSender,
                                onValueChange = { simSender = it },
                                label = { Text("发信人") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                NocturneQuickChip(
                                    label = if (simRestMode == RestMode.NIGHT) "夜间睡眠" else "午间小憩",
                                    selected = true,
                                    onClick = {
                                        simRestMode = if (simRestMode == RestMode.NIGHT) RestMode.NAP else RestMode.NIGHT
                                    }
                                )
                            }
                            items(listOf("自然醒", "07:30", "09:00")) { wakeOpt ->
                                NocturneQuickChip(
                                    label = "起床:$wakeOpt",
                                    selected = simWakePreset == wakeOpt,
                                    accentColor = IosPalette.Amber,
                                    onClick = { simWakePreset = wakeOpt }
                                )
                            }
                            items(listOf(PolicyStrategy.SMART, PolicyStrategy.HIGH_ATTENTION, PolicyStrategy.LOW_ATTENTION)) { st ->
                                NocturneQuickChip(
                                    label = UiFormatters.formatPolicyStrategy(st.name),
                                    selected = simStrategy == st,
                                    accentColor = IosPalette.IceBlue,
                                    onClick = { simStrategy = st }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = simMessage,
                            onValueChange = { simMessage = it },
                            label = { Text("追加消息正文") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !simRunning && simMessage.isNotBlank(),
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
                                            weeklySchedule = weeklySlots,
                                            specialExceptions = specialExceptions
                                        )
                                        val simScheduleSummary = ScheduleContextBuilder.buildMinimalSummary(
                                            profile = profile,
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
                                            userProfile = profile,
                                            activeEvents = simActiveEvents,
                                            relevantScheduleSummary = simScheduleSummary
                                        )
                                        val simCommute = if (enableScheduleInAi) commuteMin.coerceIn(0, 120) else 0
                                        val wakeCfg = if (simRestMode == RestMode.NIGHT) {
                                            WakeCalculationConfig(nightPrep, nightBuf, attentionWin, commuteMinutes = simCommute)
                                        } else {
                                            WakeCalculationConfig(napPrep, napBuf, attentionWin, commuteMinutes = simCommute)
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
                                            "已自动取消唤醒（晚于起床时间，转为普通无提醒待办）"
                                        } else {
                                            outcome.wakeResult?.latestSafeWakeAt?.let {
                                                fmt.format(it.atZone(zone))
                                            }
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
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                                Text(if (simRunning) "试算中..." else if (simThread.isEmpty()) "运行模拟分析" else "追加下一条")
                            }
                            if (simHistory.isNotEmpty()) {
                                Button(
                                    onClick = {
                                        simThread = emptyList()
                                        simActiveEvents = emptyList()
                                        simHistory = emptyList()
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = IosPalette.ElevatedSurface)
                                ) {
                                    Text("清空")
                                }
                            }
                        }
                        simHistory.reversed().forEach { res ->
                            NocturneGlassCard(cornerRadiusDp = 14) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = "#${res.round} [${if (res.isNewEvent) "新建事项" else "更新既有事项"}] ${res.eventTitle}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = IosPalette.Amber
                                    )
                                    Text(
                                        text = "${res.senderLabel}: ${res.messageContent}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IosPalette.LabelSecondary
                                    )
                                    Text(
                                        text = "${res.action} · ${res.risk} · ${res.requiresUser}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = IosPalette.IceBlue
                                    )
                                    if (res.completionDeadline != null || res.latestSafeWake != null) {
                                        Text(
                                            text = "截止：${res.completionDeadline ?: "无"} | 最晚安全唤醒：${res.latestSafeWake ?: "无"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = IosPalette.Green
                                        )
                                    }
                                    Text(
                                        text = "紧迫度：${res.urgency} | 模型：${res.modelUsed} (${res.validationStatus})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IosPalette.LabelTertiary
                                    )
                                    Text(res.reason, style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelPrimary)
                                    if (res.explanation.isNotBlank()) {
                                        Text(res.explanation, style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "唤醒准备与安全缓冲",
                footer = "计算最晚安全唤醒时间时，会在截止时间基础上扣除准备时长 W 与安全缓冲 B。"
            ) {
                IosSettingsRow(
                    icon = Icons.Default.Schedule,
                    iconTint = IosPalette.Amber,
                    title = "时间缓冲参数",
                    subtitle = "夜间 ${nightPrep}+${nightBuf}分 · 小憩 ${napPrep}+${napBuf}分 · 关注窗口 ${attentionWin}分",
                    onClick = { expandBuffers = !expandBuffers },
                    trailing = {
                        RotatingChevron(expanded = expandBuffers)
                    }
                )
                AnimatedVisibility(
                    visible = expandBuffers,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column {
                        IosInsetDivider()
                        NocturneStepperRow(
                            title = "夜间准备时长 (W)",
                            subtitle = "起床洗漱、出门前准备",
                            value = nightPrep,
                            minValue = 0,
                            maxValue = 120,
                            step = 5,
                            onValueChange = { nightPrep = it }
                        )
                        IosInsetDivider(startPaddingDp = 16)
                        NocturneStepperRow(
                            title = "夜间安全缓冲 (B)",
                            subtitle = "防止踩点迟到的余量",
                            value = nightBuf,
                            minValue = 0,
                            maxValue = 120,
                            step = 5,
                            onValueChange = { nightBuf = it }
                        )
                        IosInsetDivider(startPaddingDp = 16)
                        NocturneStepperRow(
                            title = "小憩准备时长 (W)",
                            value = napPrep,
                            minValue = 0,
                            maxValue = 60,
                            step = 5,
                            onValueChange = { napPrep = it }
                        )
                        IosInsetDivider(startPaddingDp = 16)
                        NocturneStepperRow(
                            title = "小憩安全缓冲 (B)",
                            value = napBuf,
                            minValue = 0,
                            maxValue = 60,
                            step = 5,
                            onValueChange = { napBuf = it }
                        )
                        IosInsetDivider(startPaddingDp = 16)
                        NocturneStepperRow(
                            title = "紧急介入窗口 (H)",
                            subtitle = "高风险事项最晚唤醒时间落入此窗口内立即唤醒；其余临近清醒窗口并入正常闹钟",
                            value = attentionWin,
                            minValue = 10,
                            maxValue = 240,
                            step = 10,
                            onValueChange = { attentionWin = it }
                        )
                        val exampleDeadline = LocalTime.of(9, 0)
                        val exampleSafeWake = exampleDeadline.minusMinutes(40L + nightPrep + nightBuf)
                        val previewFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
                        NocturneGlassCard(
                            cornerRadiusDp = 14,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "策略实时预览（夜间模式示例）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = IosPalette.IceBlue
                                )
                                Text(
                                    text = "若 07:00 收到 09:00 截止、预计耗时 40 分钟的事项：扣除准备 ${nightPrep} 分 + 缓冲 ${nightBuf} 分，最晚安全唤醒为 ${previewFmt.format(exampleSafeWake)}。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IosPalette.LabelPrimary
                                )
                                Text(
                                    text = "若属于高风险且距今 ≤ ${attentionWin} 分钟，将直接立即唤醒；若正常起床早于 ${previewFmt.format(exampleSafeWake)}，则延后至正常起床。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IosPalette.LabelSecondary
                                )
                            }
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    container.settingsRepository.updateBuffers(
                                        nightPrep = nightPrep,
                                        nightBuffer = nightBuf,
                                        napPrep = napPrep,
                                        napBuffer = napBuf,
                                        attentionWindow = attentionWin
                                    )
                                    statusMsg = "时间缓冲参数已更新"
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) { Text("保存时间参数") }
                    }
                }
            }
        }

        item {
            IosGroupedSection(header = "隐私与数据保留") {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("原文保留天数", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(3, 7, 14, 30)) { d ->
                            NocturneQuickChip(
                                label = "${d} 天",
                                selected = rawDays == d,
                                onClick = { rawDays = d }
                            )
                        }
                    }
                    Text("简报摘要保留天数", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(7, 30, 60, 90)) { d ->
                            NocturneQuickChip(
                                label = "${d} 天",
                                selected = summaryDays == d,
                                accentColor = IosPalette.IceBlue,
                                onClick = { summaryDays = d }
                            )
                        }
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                container.settingsRepository.updateRetention(rawDays = rawDays, summaryDays = summaryDays)
                                container.dataRetentionManager.purgeExpiredData()
                                statusMsg = "保留策略已更新并清理过期数据"
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("保存并立即清理过期数据") }
                }
                IosInsetDivider(startPaddingDp = 16)
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("隐私保护等级", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val levels = listOf(
                            "STANDARD" to "标准(脱敏)",
                            "STRICT" to "严格(匿名化)",
                            "LOCAL_ONLY" to "仅本地(禁云端)"
                        )
                        items(levels) { (key, label) ->
                            NocturneQuickChip(
                                label = label,
                                selected = settings.privacyLevel == key,
                                accentColor = if (key == "LOCAL_ONLY") IosPalette.Green else IosPalette.IceBlue,
                                onClick = {
                                    scope.launch { container.settingsRepository.updatePrivacyControls(privacyLevel = key) }
                                }
                            )
                        }
                    }
                    Text("单次休息 AI 调用预算上限", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(listOf(10, 30, 60, 100)) { budget ->
                            NocturneQuickChip(
                                label = "${budget} 次",
                                selected = settings.maxAiCallsPerSession == budget,
                                accentColor = IosPalette.Amber,
                                onClick = {
                                    scope.launch { container.settingsRepository.updateMaxAiCallsPerSession(budget) }
                                }
                            )
                        }
                    }
                }
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    title = "云端 AI 敏感信息脱敏",
                    subtitle = "上传前本地遮蔽验证码、身份证号、银行卡号与手机号",
                    trailing = {
                        Switch(
                            checked = settings.redactSensitiveBeforeAi,
                            onCheckedChange = { checked ->
                                scope.launch { container.settingsRepository.updatePrivacyControls(redactBeforeAi = checked) }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Green)
                        )
                    }
                )
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    title = "仅休息期间采集通知",
                    subtitle = "关闭非休息时段的通知监听归档，进一步减少日常数据留存",
                    trailing = {
                        Switch(
                            checked = settings.captureOnlyDuringRest,
                            onCheckedChange = { checked ->
                                scope.launch { container.settingsRepository.updatePrivacyControls(captureOnlyDuringRest = checked) }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Green)
                        )
                    }
                )
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    title = "锁屏响铃隐藏消息详情",
                    subtitle = "闹钟响铃界面默认遮蔽消息正文，点击「查看详情」再显示",
                    trailing = {
                        Switch(
                            checked = settings.hideContentOnLockscreen,
                            onCheckedChange = { checked ->
                                scope.launch { container.settingsRepository.updatePrivacyControls(hideOnLockscreen = checked) }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Green)
                        )
                    }
                )
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    title = "预览 AI 上传字段与脱敏效果",
                    subtitle = "查看一次 AI 请求实际发送的最小字段载荷",
                    showChevron = true,
                    onClick = { showAiPreviewDialog = true }
                )
                IosInsetDivider(startPaddingDp = 16)
                IosSettingsRow(
                    icon = Icons.Default.Lock,
                    iconTint = IosPalette.Green,
                    title = "遥测与备份隔离",
                    valueText = "无遥测 / 已禁备份"
                )
                IosInsetDivider()
                IosSettingsRow(
                    icon = Icons.Default.DeleteForever,
                    iconTint = IosPalette.Red,
                    title = "清空全部本地业务数据",
                    valueColor = IosPalette.Red,
                    onClick = { confirmWipe = true }
                )
            }
        }
    }
}
