package com.letmesleep.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.analysis.UserProfileContext
import com.letmesleep.app.domain.model.AiProviderStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val aiStatus by container.aiProvider.status.collectAsState()

    var baseUrl by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("gpt-4o-mini") }
    var apiKeyInput by remember { mutableStateOf("") }
    var timeoutSec by remember { mutableStateOf("20") }
    var consentGranted by remember { mutableStateOf(false) }

    var nightPrep by remember { mutableStateOf("15") }
    var nightBuf by remember { mutableStateOf("15") }
    var napPrep by remember { mutableStateOf("5") }
    var napBuf by remember { mutableStateOf("10") }
    var attentionWin by remember { mutableStateOf("60") }

    var profileAliases by remember { mutableStateOf("") }
    var profileGroups by remember { mutableStateOf("") }
    var profileRoles by remember { mutableStateOf("") }
    var profileLocations by remember { mutableStateOf("") }
    var profileExtra by remember { mutableStateOf("") }

    var statusMsg by remember { mutableStateOf("") }
    var confirmWipe by remember { mutableStateOf(false) }

    LaunchedEffect(settings) {
        if (baseUrl.isEmpty() && settings.aiBaseUrl.isNotEmpty()) baseUrl = settings.aiBaseUrl
        if (settings.aiModel.isNotEmpty()) model = settings.aiModel
        timeoutSec = settings.aiTimeoutSeconds.toString()
        consentGranted = settings.aiCloudConsentGranted
        nightPrep = settings.nightPrepMinutes.toString()
        nightBuf = settings.nightBufferMinutes.toString()
        napPrep = settings.napPrepMinutes.toString()
        napBuf = settings.napBufferMinutes.toString()
        attentionWin = settings.attentionWindowMinutes.toString()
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

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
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
                Text("AI 接口、唤醒时间缓冲与本地隐私", style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
            }
        }

        if (statusMsg.isNotEmpty()) {
            item {
                CompactStatusBadge(
                    text = statusMsg,
                    icon = Icons.Default.CheckCircle,
                    color = IosPalette.IceBlue
                )
            }
        }

        item {
            IosGroupedSection(
                header = "AI 事件理解服务",
                footer = "API Key 使用 Android Keystore 硬件加密存储，绝不写入日志或备份。"
            ) {
                IosSettingsRow(
                    icon = Icons.Default.AutoAwesome,
                    iconTint = IosPalette.AccentBlue,
                    title = "连接状态",
                    valueText = when (aiStatus) {
                        AiProviderStatus.CONNECTED -> "已连接"
                        AiProviderStatus.NOT_CONFIGURED -> "未配置"
                        AiProviderStatus.ERROR -> "异常"
                    },
                    valueColor = when (aiStatus) {
                        AiProviderStatus.CONNECTED -> IosPalette.Green
                        AiProviderStatus.NOT_CONFIGURED -> IosPalette.LabelSecondary
                        AiProviderStatus.ERROR -> IosPalette.Red
                    }
                )
                IosInsetDivider()
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("Base URL (如 https://api.openai.com/v1)") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("模型名称") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text(if (settings.aiApiKeyEncrypted.isNotBlank()) "API Key（已加密保存，留空不变）" else "API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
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
                                statusMsg = "AI 配置已保存"
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("保存配置") }
                    Button(
                        onClick = {
                            scope.launch {
                                statusMsg = "正在测试连接..."
                                val res = container.aiProvider.testConnection()
                                statusMsg = res.fold(
                                    onSuccess = { "测试通过: $it" },
                                    onFailure = { "连接失败: ${it.message}" }
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IosPalette.ElevatedSurface)
                    ) { Text("测试连接") }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "个人身份与关联背景（供 AI 精准识别）",
                footer = "填写你的称呼、分组、职务、地点等，帮助 AI 在群聊未点名道姓时精准判断是否需要叫醒你；本地 Keystore 加密保存。"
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
                    ) { Text("保存个人背景") }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "唤醒时间准备与缓冲（分钟）",
                footer = "默认夜间 15/15、小憩 5/10 仅为工程初值，可按个人习惯修改。"
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = nightPrep,
                            onValueChange = { nightPrep = it.filter(Char::isDigit) },
                            label = { Text("夜间准备 W") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = nightBuf,
                            onValueChange = { nightBuf = it.filter(Char::isDigit) },
                            label = { Text("夜间缓冲 B") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = napPrep,
                            onValueChange = { napPrep = it.filter(Char::isDigit) },
                            label = { Text("小憩准备 W") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = napBuf,
                            onValueChange = { napBuf = it.filter(Char::isDigit) },
                            label = { Text("小憩缓冲 B") },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = attentionWin,
                        onValueChange = { attentionWin = it.filter(Char::isDigit) },
                        label = { Text("提前关注窗口 H") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                container.settingsRepository.updateBuffers(
                                    nightPrep = nightPrep.toIntOrNull() ?: 15,
                                    nightBuffer = nightBuf.toIntOrNull() ?: 15,
                                    napPrep = napPrep.toIntOrNull() ?: 5,
                                    napBuffer = napBuf.toIntOrNull() ?: 10,
                                    attentionWindow = attentionWin.toIntOrNull() ?: 60
                                )
                                statusMsg = "时间参数已更新"
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("保存时间参数") }
                }
            }
        }

        item {
            IosGroupedSection(header = "隐私与数据保留") {
                IosSettingsRow(
                    icon = Icons.Default.Lock,
                    iconTint = IosPalette.Green,
                    title = "自动清理策略",
                    subtitle = "默认保留原文 ${settings.rawRetentionDays} 天 · 摘要 ${settings.summaryRetentionDays} 天",
                    valueText = "无遥测"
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
