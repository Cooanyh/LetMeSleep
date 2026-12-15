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
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.EventAnalysisRequest
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.scheduling.WakeCalculationConfig
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.NocturneQuickChip
import com.letmesleep.app.ui.components.NocturneStepperRow
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

private data class SimResultPreview(
    val modelUsed: String,
    val validationStatus: String,
    val requiresUser: String,
    val risk: String,
    val urgency: String,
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

    var simMessage by remember { mutableStateOf("副社长: 请A组明天07:00前提交实习表") }
    var simResult by remember { mutableStateOf<SimResultPreview?>(null) }
    var simRunning by remember { mutableStateOf(false) }

    var statusMsg by remember { mutableStateOf("") }
    var confirmWipe by remember { mutableStateOf(false) }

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

        if (settings.userProfileEncryptedJson.isNotBlank()) {
            val decrypted = container.cipher.decrypt(settings.userProfileEncryptedJson)
            val parsed = decrypted?.let { runCatching { Json.decodeFromString<UserProfileContext>(it) }.getOrNull() }
            if (parsed != null) {
                if (profileAliases.isEmpty()) profileAliases = parsed.aliases
                if (profileGroups.isEmpty()) profileGroups = parsed.groups
                if (profileRoles.isEmpty()) profileRoles = parsed.roles
                if (profileLocations.isEmpty()) profileLocations = parsed.locations
                if (profileExtra.isEmpty()) profileExtra = parsed.extraContext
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

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            containerColor = IosPalette.DeepNightSurface,
            title = { Text("确认清空全部本地业务数据？") },
            text = { Text("将永久删除已捕获消息、事件、证据与决策日志（保留系统设置与规则）。") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmWipe = false
                        scope.launch {
                            container.notificationIngestor.clearAllCapturedData()
                            container.database.eventDao().deleteAllDecisions()
                            container.database.eventDao().deleteAllEvidences()
                            container.database.eventDao().deleteAllEvents()
                            statusMsg = "已清空全部通知、事件与决策记录"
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
                Text("AI 服务商、个人背景、时间缓冲与隐私", style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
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
                            Icon(
                                imageVector = if (expandAi) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = IosPalette.LabelSecondary
                            )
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
                                            container.cipher.encrypt(apiKeyInput.trim())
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
                                            container.cipher.encrypt(apiKeyInput.trim())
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
                .ifBlank { "未填写（点击展开完善身份称呼与群组）" }
            IosGroupedSection(
                header = "个人身份与关联背景",
                footer = "帮助 AI 在群聊未点名道姓时精准判断是否需要叫醒你；本地 Keystore 加密保存。"
            ) {
                IosSettingsRow(
                    icon = Icons.Default.Person,
                    iconTint = IosPalette.AuroraViolet,
                    title = "身份画像",
                    subtitle = profileSummary,
                    onClick = { expandProfile = !expandProfile },
                    trailing = {
                        Icon(
                            imageVector = if (expandProfile) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = IosPalette.LabelSecondary
                        )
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
                        OutlinedTextField(
                            value = profileAliases,
                            onValueChange = { profileAliases = it },
                            label = { Text("姓名 / 外号 / 称呼（如：小A、张三）") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = profileGroups,
                            onValueChange = { profileGroups = it },
                            label = { Text("所属小组 / 组织 / 班级（如：A组、计科23级）") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = profileRoles,
                            onValueChange = { profileRoles = it },
                            label = { Text("担任职务 / 角色（如：社长、值班负责人）") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = profileLocations,
                            onValueChange = { profileLocations = it },
                            label = { Text("关联地点（如：南校区、3号实验楼）") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = profileExtra,
                            onValueChange = { profileExtra = it },
                            label = { Text("其他关联信息（如：本周负责提交实习表）") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            maxLines = 3
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    val profile = UserProfileContext(
                                        aliases = profileAliases.trim(),
                                        groups = profileGroups.trim(),
                                        roles = profileRoles.trim(),
                                        locations = profileLocations.trim(),
                                        extraContext = profileExtra.trim()
                                    )
                                    val jsonStr = Json.encodeToString(profile)
                                    val encrypted = container.cipher.encrypt(jsonStr)
                                    container.settingsRepository.updateUserProfile(encrypted)
                                    statusMsg = "个人身份与关联背景已加密保存"
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("加密保存个人背景") }
                    }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "模拟消息实验室",
                footer = "使用当前 AI 配置与个人背景对测试消息进行全链路试算，不触发真实闹钟。"
            ) {
                IosSettingsRow(
                    icon = Icons.Default.Science,
                    iconTint = IosPalette.IceBlue,
                    title = "AI + 唤醒时间试算",
                    subtitle = "点击展开测试预设场景或自定义消息",
                    onClick = { expandSim = !expandSim },
                    trailing = {
                        Icon(
                            imageVector = if (expandSim) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = IosPalette.LabelSecondary
                        )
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
                        val presets = listOf(
                            "紧急截止" to "副社长: 请A组明天07:00前提交实习表，逾期作废",
                            "普通晚安" to "室友: 早点睡吧，明天上午没课",
                            "会议取消" to "班长: 通知一下，明早8点的例会取消了，大家多睡会儿"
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
                        OutlinedTextField(
                            value = simMessage,
                            onValueChange = { simMessage = it },
                            label = { Text("模拟消息正文") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2
                        )
                        Button(
                            enabled = !simRunning && simMessage.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    simRunning = true
                                    val zone = ZoneId.systemDefault()
                                    val profile = UserProfileContext(
                                        aliases = profileAliases.trim(),
                                        groups = profileGroups.trim(),
                                        roles = profileRoles.trim(),
                                        locations = profileLocations.trim(),
                                        extraContext = profileExtra.trim()
                                    )
                                    val req = EventAnalysisRequest(
                                        requestId = UUID.randomUUID().toString(),
                                        sessionId = "dry-run",
                                        eventId = "dry-event",
                                        eventRevision = 1,
                                        currentTimeIso = OffsetDateTime.now(zone).toString(),
                                        zoneId = zone.id,
                                        restMode = RestMode.NIGHT,
                                        plannedEndTimeIso = null,
                                        appliedStrategy = PolicyStrategy.SMART,
                                        conversationLabel = "模拟群聊",
                                        messages = listOf(
                                            ContextMessageSnippet(
                                                messageId = "m-dry-1",
                                                senderLabel = "测试发信人",
                                                content = simMessage,
                                                receivedAtIso = OffsetDateTime.now(zone).toString()
                                            )
                                        ),
                                        userProfile = profile
                                    )
                                    val outcome = container.aggregationEngine.evaluate(
                                        request = req,
                                        currentRevisionProvider = { 1 },
                                        priorRisk = null,
                                        reliableNormalWakeAt = null,
                                        wakeConfig = WakeCalculationConfig(
                                            preparationMinutes = nightPrep,
                                            safetyBufferMinutes = nightBuf,
                                            attentionWindowMinutes = attentionWin
                                        )
                                    )
                                    simRunning = false
                                    simResult = SimResultPreview(
                                        modelUsed = outcome.modelUsed,
                                        validationStatus = UiFormatters.formatValidationStatus(outcome.validationStatus),
                                        requiresUser = UiFormatters.formatRequiresUser(outcome.decision.requiresUser.name),
                                        risk = UiFormatters.formatRiskLabel(outcome.decision.risk.name),
                                        urgency = UiFormatters.formatUrgencyLabel(outcome.decision.urgency.name),
                                        reason = outcome.decision.reason,
                                        action = UiFormatters.formatWakeAction(outcome.wakeResult?.action?.name ?: "IGNORE_TO_SUMMARY"),
                                        explanation = outcome.wakeResult?.explanation.orEmpty()
                                    )
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                            Text(if (simRunning) "试算中..." else "运行模拟分析")
                        }
                        simResult?.let { res ->
                            NocturneGlassCard(cornerRadiusDp = 14) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${res.action} · ${res.risk} · ${res.requiresUser}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = IosPalette.IceBlue
                                    )
                                    Text(
                                        text = "紧迫度：${res.urgency} | 模型：${res.modelUsed} (${res.validationStatus})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = IosPalette.LabelSecondary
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
                        Icon(
                            imageVector = if (expandBuffers) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = IosPalette.LabelSecondary
                        )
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
                            title = "提前关注窗口 (H)",
                            subtitle = "临近清醒窗口直接合并到正常闹钟",
                            value = attentionWin,
                            minValue = 10,
                            maxValue = 240,
                            step = 10,
                            onValueChange = { attentionWin = it }
                        )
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
