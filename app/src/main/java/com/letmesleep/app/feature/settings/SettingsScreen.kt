package com.letmesleep.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.letmesleep.app.data.settings.AppSettings
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())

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

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("AI 与值守参数设置", style = MaterialTheme.typography.headlineSmall)
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("OpenAI-Compatible AI 服务", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "API Key 使用 Android Keystore 加密保存，不写入日志或备份。仅在开启同意开关后发送脱敏事件所需的最少上下文。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("Base URL (例如 https://api.openai.com/v1)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("模型名称") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text(if (settings.aiApiKeyEncrypted.isNotBlank()) "API Key（已保存，留空则保持不变）" else "API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = timeoutSec,
                        onValueChange = { timeoutSec = it.filter(Char::isDigit) },
                        label = { Text("超时时间（秒）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("同意向上述地址发送必要通知上下文", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Switch(checked = consentGranted, onCheckedChange = { consentGranted = it })
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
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
                        }) {
                            Text("保存 AI 配置")
                        }
                        OutlinedButton(onClick = {
                            scope.launch {
                                statusMsg = "正在测试连接..."
                                val res = container.aiProvider.testConnection()
                                statusMsg = res.fold(
                                    onSuccess = { "测试通过: $it" },
                                    onFailure = { "连接失败: ${it.message}" }
                                )
                            }
                        }) {
                            Text("测试连接")
                        }
                    }

                    if (statusMsg.isNotEmpty()) {
                        Text(statusMsg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("唤醒时间准备与缓冲参数（分钟）", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "默认建议参数（夜间 15/15，小憩 5/10）仅作工程初值，并非普适医学建议，可按个人习惯修改。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = nightPrep,
                            onValueChange = { nightPrep = it.filter(Char::isDigit) },
                            label = { Text("夜间准备 W") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = nightBuf,
                            onValueChange = { nightBuf = it.filter(Char::isDigit) },
                            label = { Text("夜间缓冲 B") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = napPrep,
                            onValueChange = { napPrep = it.filter(Char::isDigit) },
                            label = { Text("小憩准备 W") },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = napBuf,
                            onValueChange = { napBuf = it.filter(Char::isDigit) },
                            label = { Text("小憩缓冲 B") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = attentionWin,
                        onValueChange = { attentionWin = it.filter(Char::isDigit) },
                        label = { Text("提前关注窗口 H（分钟）") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = {
                        scope.launch {
                            container.settingsRepository.updateBuffers(
                                nightPrep = nightPrep.toIntOrNull() ?: 15,
                                nightBuffer = nightBuf.toIntOrNull() ?: 15,
                                napPrep = napPrep.toIntOrNull() ?: 5,
                                napBuffer = napBuf.toIntOrNull() ?: 10,
                                attentionWindow = attentionWin.toIntOrNull() ?: 60
                            )
                            statusMsg = "准备与缓冲参数已更新"
                        }
                    }) {
                        Text("保存时间参数")
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("隐私与数据清理", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "无遥测、无广告 SDK。默认原文保留 ${settings.rawRetentionDays} 天，摘要保留 ${settings.summaryRetentionDays} 天。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = {
                        scope.launch {
                            container.notificationIngestor.clearAllCapturedData()
                            container.database.eventDao().deleteAllDecisions()
                            container.database.eventDao().deleteAllEvidences()
                            container.database.eventDao().deleteAllEvents()
                            statusMsg = "已清空全部通知、事件与决策记录"
                        }
                    }) {
                        Text("清空全部本地业务数据")
                    }
                }
            }
        }
    }
}
