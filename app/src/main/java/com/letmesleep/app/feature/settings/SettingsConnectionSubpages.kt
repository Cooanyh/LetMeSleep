package com.letmesleep.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.ai.AiProviderPresets
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.data.settings.AppSettingsRepository
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.domain.model.DndCallAllowMode
import com.letmesleep.app.ui.components.AppIconImage
import com.letmesleep.app.ui.components.IosActionRow
import com.letmesleep.app.ui.components.IosFilterPill
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSecondaryButton
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosSheetHeader
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.components.IosSubpageScaffold
import com.letmesleep.app.ui.components.IosSwitch
import com.letmesleep.app.ui.components.IosTextField
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsSourcesSubpage(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())

    IosSubpageScaffold(
        title = "消息监听来源",
        backLabel = "设置",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                IosGroupedSection(
                    header = "支持的应用",
                    footer = "仅读取系统实际展示的通知栏内容；关闭后不归档该应用的通知。"
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppIconImage(
                            packageName = "com.tencent.mm",
                            fallbackLetter = "微",
                            fallbackColor = colors.weChatGreen,
                            size = 29.dp
                        )
                        Text("微信", style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary, modifier = Modifier.weight(1f))
                        IosSwitch(
                            checked = settings.listenWeChat,
                            onCheckedChange = { scope.launch { container.settingsRepository.setSourceEnabled(wechat = it) } }
                        )
                    }
                    IosInsetDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppIconImage(
                            packageName = "com.tencent.mobileqq",
                            fallbackLetter = "Q",
                            fallbackColor = colors.qqBlue,
                            size = 29.dp
                        )
                        Text("QQ / TIM", style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary, modifier = Modifier.weight(1f))
                        IosSwitch(
                            checked = settings.listenQq,
                            onCheckedChange = { scope.launch { container.settingsRepository.setSourceEnabled(qq = it) } }
                        )
                    }
                    IosInsetDivider()
                    IosSettingsRow(
                        icon = Icons.Default.Notifications,
                        iconTint = colors.labelSecondary,
                        title = "其他应用（通用兜底）",
                        trailing = {
                            IosSwitch(
                                checked = settings.listenOther,
                                onCheckedChange = { scope.launch { container.settingsRepository.setSourceEnabled(other = it) } }
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsCallPolicySubpage(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val selectedMode = DndCallAllowMode.fromName(settings.dndCallAllowMode)
    var statusMsg by remember { mutableStateOf("") }

    IosSubpageScaffold(
        title = "勿扰来电放行",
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
                    IosStatusPill(
                        text = statusMsg,
                        color = colors.green,
                        icon = Icons.Default.CheckCircle
                    )
                }
            }

            item {
                IosGroupedSection(
                    header = "值守期间允许呼入的电话",
                    headerTooltip = "开启真实值守时，仅通过系统原生勿扰策略静音普通通知；来电放行范围由下方选项控制，默认不拦截任何电话。"
                ) {
                    DndCallAllowMode.entries.forEachIndexed { idx, mode ->
                        if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                        val isSelected = selectedMode == mode
                        IosSettingsRow(
                            icon = if (idx == 0) Icons.Default.Call else null,
                            iconTint = colors.green,
                            title = mode.label,
                            subtitle = mode.description,
                            onClick = {
                                scope.launch {
                                    container.settingsRepository.updateDndCallPolicy(allowMode = mode.name)
                                    container.dndController.refreshActiveRuleIfEnabled()
                                    statusMsg = "已设为：${mode.label}"
                                }
                            },
                            trailing = {
                                Icon(
                                    imageVector = if (isSelected) Icons.Default.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (isSelected) colors.accentBlue else colors.labelTertiary
                                )
                            }
                        )
                    }
                }
            }

            item {
                IosGroupedSection(
                    header = "紧急兜底",
                    footer = if (selectedMode == DndCallAllowMode.STARRED) {
                        "提示：星标联系人需在系统「通讯录 / 电话」应用中将对应联系人设为收藏或星标。"
                    } else null
                ) {
                    IosSettingsRow(
                        title = "15 分钟内重复来电放行",
                        titleTooltip = "当选择仅联系人、星标或拦截全部时，同一号码 15 分钟内连续拨打第二次自动响铃。",
                        trailing = {
                            IosSwitch(
                                checked = settings.dndAllowRepeatCallers,
                                enabled = selectedMode != DndCallAllowMode.ANYONE,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        container.settingsRepository.updateDndCallPolicy(allowRepeatCallers = checked)
                                        container.dndController.refreshActiveRuleIfEnabled()
                                        statusMsg = if (checked) "已开启重复来电放行" else "已关闭重复来电放行"
                                    }
                                }
                            )
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAiSubpage(
    container: AppContainer,
    onBack: () -> Unit
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    val settingsState by container.settingsRepository.settings.collectAsState(initial = null)
    val settings = settingsState ?: AppSettings()
    val aiStatus by container.aiProvider.status.collectAsState()

    var selectedPreset by remember { mutableStateOf(AiProviderPresets.all.first()) }
    var baseUrl by remember { mutableStateOf(AiProviderPresets.all.first().baseUrl) }
    var model by remember { mutableStateOf(AiProviderPresets.all.first().defaultModel) }
    var apiKeyInput by remember { mutableStateOf("") }
    var timeoutSec by remember { mutableStateOf("20") }
    var consentGranted by remember { mutableStateOf(false) }
    var inputPriceInput by remember { mutableStateOf("") }
    var outputPriceInput by remember { mutableStateOf("") }

    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var showModelSheet by remember { mutableStateOf(false) }
    var modelSearch by remember { mutableStateOf("") }
    var fetchingModels by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }
    var hydrated by remember { mutableStateOf(false) }

    LaunchedEffect(settingsState) {
        val loaded = settingsState ?: return@LaunchedEffect
        if (!hydrated) {
            if (loaded.aiBaseUrl.isNotBlank()) {
                baseUrl = loaded.aiBaseUrl
                selectedPreset = AiProviderPresets.matchByBaseUrl(loaded.aiBaseUrl)
            }
            if (loaded.aiModel.isNotBlank()) model = loaded.aiModel
            timeoutSec = loaded.aiTimeoutSeconds.toString()
            consentGranted = loaded.aiCloudConsentGranted
            if (loaded.aiInputPricePerMillion != null) {
                inputPriceInput = loaded.aiInputPricePerMillion.toString()
            }
            if (loaded.aiOutputPricePerMillion != null) {
                outputPriceInput = loaded.aiOutputPricePerMillion.toString()
            }
            hydrated = true
        }
    }

    if (showModelSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.elevatedBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IosSheetHeader(
                    title = "选择模型 (${fetchedModels.size})",
                    cancelText = "关闭",
                    onCancel = { showModelSheet = false }
                )
                IosTextField(
                    value = modelSearch,
                    onValueChange = { modelSearch = it },
                    placeholder = "搜索模型名称"
                )
                val filtered = remember(fetchedModels, modelSearch) {
                    if (modelSearch.isBlank()) fetchedModels
                    else fetchedModels.filter { it.contains(modelSearch, ignoreCase = true) }
                }
                LazyColumn(modifier = Modifier.heightIn(max = 340.dp)) {
                    items(filtered) { itemModel ->
                        IosSettingsRow(
                            title = itemModel,
                            valueText = if (itemModel == model) "✓" else null,
                            valueColor = colors.accentBlue,
                            onClick = {
                                model = itemModel
                                container.aiProvider.invalidateVerification()
                                showModelSheet = false
                            }
                        )
                        IosInsetDivider(startPaddingDp = 16)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    IosSubpageScaffold(
        title = "AI 模型与接口",
        backLabel = "设置",
        onBack = onBack
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (statusMsg.isNotEmpty()) {
                item {
                    IosStatusPill(
                        text = statusMsg,
                        color = if (statusMsg.contains("失败") || statusMsg.contains("异常")) colors.red else colors.accentBlue,
                        icon = Icons.Default.CheckCircle
                    )
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AiProviderPresets.all, key = { it.id }) { preset ->
                        IosFilterPill(
                            label = preset.displayName,
                            selected = selectedPreset.id == preset.id,
                            onClick = {
                                val switchingTarget = !preset.isCustom &&
                                    AppSettingsRepository.normalizeConsentBaseUrl(preset.baseUrl) !=
                                    AppSettingsRepository.normalizeConsentBaseUrl(baseUrl)
                                selectedPreset = preset
                                if (!preset.isCustom) {
                                    baseUrl = preset.baseUrl
                                    model = preset.defaultModel
                                }
                                container.aiProvider.invalidateVerification()
                                if (switchingTarget) {
                                    apiKeyInput = ""
                                    fetchedModels = emptyList()
                                    if (AppSettingsRepository.normalizeConsentBaseUrl(preset.baseUrl) != settings.aiConsentBaseUrl) {
                                        consentGranted = false
                                    }
                                    statusMsg = "已切换服务商预设，请填写对应密钥并重新确认发送许可"
                                }
                            }
                        )
                    }
                }
            }

            item {
                IosGroupedSection(
                    header = "接口配置",
                    headerTooltip = "仅在点击「选模型」或「测试连接」时请求接口；密钥采用系统 Keystore 加密存储。"
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IosTextField(
                            value = baseUrl,
                            onValueChange = {
                                baseUrl = it
                                selectedPreset = AiProviderPresets.matchByBaseUrl(it)
                                container.aiProvider.invalidateVerification()
                                val normalized = AppSettingsRepository.normalizeConsentBaseUrl(it)
                                if (settings.aiConsentBaseUrl.isNotBlank() && normalized != settings.aiConsentBaseUrl) {
                                    consentGranted = false
                                }
                            },
                            label = "Base URL",
                            placeholder = "https://api.deepseek.com/v1"
                        )
                        IosTextField(
                            value = apiKeyInput,
                            onValueChange = {
                                apiKeyInput = it
                                container.aiProvider.invalidateVerification()
                            },
                            label = if (settings.aiApiKeyEncrypted.isNotBlank()) "API Key（已加密保存，留空不改）" else "API Key",
                            placeholder = "sk-...",
                            visualTransformation = PasswordVisualTransformation()
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IosTextField(
                                value = model,
                                onValueChange = {
                                    model = it
                                    container.aiProvider.invalidateVerification()
                                },
                                label = "模型名称",
                                placeholder = "deepseek-chat",
                                modifier = Modifier.weight(1f)
                            )
                            IosSecondaryButton(
                                text = if (fetchingModels) "拉取中" else "选模型",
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
                                                onFailure = { err -> statusMsg = "拉取模型失败: ${err.message}" }
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.weight(0.45f)
                            )
                        }
                        IosTextField(
                            value = timeoutSec,
                            onValueChange = { timeoutSec = it.filter(Char::isDigit) },
                            label = "请求超时（秒）",
                            placeholder = "20"
                        )
                    }
                }
            }

            item {
                IosGroupedSection(
                    header = "发送许可与费用估算",
                    headerTooltip = "未开启发送许可时，应用只使用本地规则兜底，不发起网络请求。单价仅用于简报内估算费用。"
                ) {
                    IosSettingsRow(
                        title = "允许向接口发送最少上下文",
                        trailing = {
                            IosSwitch(
                                checked = consentGranted,
                                onCheckedChange = { consentGranted = it }
                            )
                        }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "允许云端 AI 编排「枕边报」",
                        subtitle = "默认使用本地报刊引擎；开启后可在休息结束时脱敏润色与归纳报纸报道",
                        trailing = {
                            IosSwitch(
                                checked = settings.aiBriefingCloudConsentGranted,
                                enabled = consentGranted && settings.privacyLevel != "LOCAL_ONLY",
                                onCheckedChange = { granted ->
                                    scope.launch {
                                        container.settingsRepository.updateAiBriefingCloudConsent(granted)
                                    }
                                }
                            )
                        }
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IosTextField(
                            value = inputPriceInput,
                            onValueChange = { inputPriceInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = "输入单价/百万Token",
                            placeholder = "可选",
                            modifier = Modifier.weight(1f)
                        )
                        IosTextField(
                            value = outputPriceInput,
                            onValueChange = { outputPriceInput = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = "输出单价/百万Token",
                            placeholder = "可选",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            item {
                IosGroupedSection {
                    IosActionRow(
                        text = "保存配置",
                        onClick = {
                            scope.launch {
                                val encryptedKey = if (apiKeyInput.isNotBlank()) {
                                    val encRes = withContext(Dispatchers.IO) {
                                        container.cipher.encryptResult(apiKeyInput.trim())
                                    }
                                    if (encRes.isFailure) {
                                        statusMsg = "API Key 加密失败，未保存变更（已保留原密钥）"
                                        return@launch
                                    }
                                    encRes.getOrThrow()
                                } else null
                                container.settingsRepository.updateAiConfig(
                                    baseUrl = baseUrl,
                                    model = model,
                                    apiKeyEncrypted = encryptedKey,
                                    timeoutSeconds = timeoutSec.toIntOrNull() ?: 20,
                                    consentGranted = consentGranted,
                                    consentConfirmedForBaseUrl = if (consentGranted) baseUrl else null
                                )
                                container.settingsRepository.updateAiPricing(
                                    inputPricePerMillion = inputPriceInput.toDoubleOrNull(),
                                    outputPricePerMillion = outputPriceInput.toDoubleOrNull()
                                )
                                if (encryptedKey != null ||
                                    AppSettingsRepository.normalizeConsentBaseUrl(baseUrl) != AppSettingsRepository.normalizeConsentBaseUrl(settings.aiBaseUrl) ||
                                    model.trim() != settings.aiModel.trim()
                                ) {
                                    container.aiProvider.invalidateVerification()
                                }
                                apiKeyInput = ""
                                statusMsg = if (consentGranted) "AI 配置已保存，请点击「保存并测试连接」完成校验" else "配置已保存（未开启发送许可）"
                            }
                        }
                    )
                    IosInsetDivider(startPaddingDp = 0)
                    IosActionRow(
                        text = "保存并测试连接",
                        textColor = colors.green,
                        onClick = {
                            scope.launch {
                                statusMsg = "正在测试连接..."
                                val encryptedKey = if (apiKeyInput.isNotBlank()) {
                                    val encRes = withContext(Dispatchers.IO) {
                                        container.cipher.encryptResult(apiKeyInput.trim())
                                    }
                                    if (encRes.isFailure) {
                                        statusMsg = "API Key 加密失败，测试中止（已保留原密钥）"
                                        return@launch
                                    }
                                    encRes.getOrThrow()
                                } else null
                                container.settingsRepository.updateAiConfig(
                                    baseUrl = baseUrl,
                                    model = model,
                                    apiKeyEncrypted = encryptedKey,
                                    timeoutSeconds = timeoutSec.toIntOrNull() ?: 20,
                                    consentGranted = consentGranted,
                                    consentConfirmedForBaseUrl = if (consentGranted) baseUrl else null
                                )
                                container.settingsRepository.updateAiPricing(
                                    inputPricePerMillion = inputPriceInput.toDoubleOrNull(),
                                    outputPricePerMillion = outputPriceInput.toDoubleOrNull()
                                )
                                val res = container.aiProvider.testConnectionWithInputs(
                                    baseUrl,
                                    model,
                                    apiKeyInput.takeIf { it.isNotBlank() }
                                )
                                if (apiKeyInput.isNotBlank()) apiKeyInput = ""
                                statusMsg = res.fold(
                                    onSuccess = {
                                        if (consentGranted) "测试通过: $it" else "测试通过: $it（请开启发送许可）"
                                    },
                                    onFailure = { "连接失败: ${it.message}" }
                                )
                            }
                        }
                    )
                }
            }

            item {
                val hasSavedConfig = settings.aiBaseUrl.isNotBlank() &&
                    settings.aiModel.isNotBlank() &&
                    settings.aiApiKeyEncrypted.isNotBlank()
                IosGroupedSection {
                    IosSettingsRow(
                        title = "当前连接状态",
                        valueText = when (aiStatus) {
                            AiProviderStatus.CONNECTED -> "已连接（已验证）"
                            AiProviderStatus.NOT_CONFIGURED -> if (hasSavedConfig) "已保存（待测试验证）" else "未配置"
                            AiProviderStatus.ERROR -> "异常"
                        },
                        valueColor = when (aiStatus) {
                            AiProviderStatus.CONNECTED -> colors.green
                            AiProviderStatus.ERROR -> colors.red
                            AiProviderStatus.NOT_CONFIGURED -> if (hasSavedConfig) colors.orange else colors.labelSecondary
                        }
                    )
                }
            }
        }
    }
}
