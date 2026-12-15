package com.letmesleep.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.AiProviderStatus
import com.letmesleep.app.ui.components.GlassCard
import com.letmesleep.app.ui.components.PillTone
import com.letmesleep.app.ui.components.SectionHeader
import com.letmesleep.app.ui.components.StatusPill
import com.letmesleep.app.ui.theme.LetMeSleepPalette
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
                    colors = ButtonDefaults.buttonColors(containerColor = LetMeSleepPalette.CoralError)
                ) {
                    Text("确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipe = false }) { Text("取消") }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "设置与隐私",
                subtitle = "OpenAI-Compatible 模型配置、时间缓冲与密钥安全"
            )
        }

        if (statusMsg.isNotEmpty()) {
            item {
                StatusPill(
                    text = statusMsg,
                    icon = Icons.Default.CheckCircle,
                    tone = PillTone.INFO
                )
            }
        }

        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = LetMeSleepPalette.MoonlightGold)
                        Text("AI 事件理解服务", style = MaterialTheme.typography.titleMedium)
                    }
                    StatusPill(
                        text = when (aiStatus) {
                            AiProviderStatus.CONNECTED -> "已连接"
                            AiProviderStatus.NOT_CONFIGURED -> "未配置"
                            AiProviderStatus.ERROR -> "异常"
                        },
                        icon = if (aiStatus == AiProviderStatus.CONNECTED) Icons.Default.CheckCircle else Icons.Default.Warning,
                        tone = when (aiStatus) {
                            AiProviderStatus.CONNECTED -> PillTone.HEALTHY
                            AiProviderStatus.NOT_CONFIGURED -> PillTone.NEUTRAL
                            AiProviderStatus.ERROR -> PillTone.ERROR
                        }
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "API Key 使用 Android Keystore 硬件级加密存储，不进入日志或系统备份。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LetMeSleepPalette.TextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL (例如 https://api.openai.com/v1)") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("模型名称") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text(if (settings.aiApiKeyEncrypted.isNotBlank()) "API Key（已加密保存，留空不变）" else "API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = timeoutSec,
                    onValueChange = { timeoutSec = it.filter(Char::isDigit) },
                    label = { Text("超时时间（秒）") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "同意向上述地址发送事件所需最少上下文",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextSecondary
                    )
                    Switch(checked = consentGranted, onCheckedChange = { consentGranted = it })
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LetMeSleepPalette.MoonlightGold,
                            contentColor = Color(0xFF1A1407)
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("保存配置")
                    }
                    OutlinedButton(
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
                        shape = RoundedCornerShape(50)
                    ) {
                        Text("测试连接")
                    }
                }
            }
        }

        item {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Schedule, contentDescription = null, tint = LetMeSleepPalette.DawnTeal)
                    Text("唤醒时间准备与安全缓冲（分钟）", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "默认建议参数（夜间 15/15，小憩 5/10）仅作工程初值，并非普适医学建议。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LetMeSleepPalette.TextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nightPrep,
                        onValueChange = { nightPrep = it.filter(Char::isDigit) },
                        label = { Text("夜间准备 W") },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = nightBuf,
                        onValueChange = { nightBuf = it.filter(Char::isDigit) },
                        label = { Text("夜间缓冲 B") },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = napPrep,
                        onValueChange = { napPrep = it.filter(Char::isDigit) },
                        label = { Text("小憩准备 W") },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = napBuf,
                        onValueChange = { napBuf = it.filter(Char::isDigit) },
                        label = { Text("小憩缓冲 B") },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = attentionWin,
                    onValueChange = { attentionWin = it.filter(Char::isDigit) },
                    label = { Text("提前关注窗口 H（分钟）") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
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
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("保存时间参数")
                }
            }
        }

        item {
            GlassCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = LetMeSleepPalette.HealthyEmerald)
                    Text("本地隐私与数据保留", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "无遥测、无广告 SDK。默认原文保留 ${settings.rawRetentionDays} 天，摘要保留 ${settings.summaryRetentionDays} 天。",
                    style = MaterialTheme.typography.bodySmall,
                    color = LetMeSleepPalette.TextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { confirmWipe = true },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, tint = LetMeSleepPalette.CoralError)
                    Spacer(modifier = Modifier.weight(0.05f))
                    Text("清空全部本地业务数据", color = LetMeSleepPalette.CoralError)
                }
            }
        }
    }
}
