package com.letmesleep.app.feature.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.ContentVisibility
import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.SourceApp
import com.letmesleep.app.ui.components.AppIconImage
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun InboxScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val messages by container.notificationIngestor.observeCapturedMessages().collectAsState(initial = emptyList())
    val gaps by container.database.coverageGapDao().observeRecent().collectAsState(initial = emptyList())
    val isConnected by container.listenerConnectionTracker.isConnected.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }

    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val grouped = remember(messages) {
        messages.groupBy {
            val typeLabel = when (it.conversationType) {
                com.letmesleep.app.domain.model.ConversationType.PRIVATE -> "私聊"
                com.letmesleep.app.domain.model.ConversationType.GROUP -> "群聊"
                com.letmesleep.app.domain.model.ConversationType.OFFICIAL_ACCOUNT -> "公众号"
                com.letmesleep.app.domain.model.ConversationType.MINI_PROGRAM -> "小程序/服务"
                com.letmesleep.app.domain.model.ConversationType.UNKNOWN -> "未知"
            }
            "${it.sourceApp.displayName} · ${it.conversationLabel} ($typeLabel)"
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清空已捕获消息？") },
            text = { Text("将清除本地所有已归档的通知记录、会话、发信人别名与采集缺口。") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClear = false
                        scope.launch { container.notificationIngestor.clearAllCapturedData() }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IosPalette.Red)
                ) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("消息", style = MaterialTheme.typography.headlineMedium, color = IosPalette.LabelPrimary)
                    Text("按应用与会话归档的真实通知", style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
                }
                TextButton(onClick = { confirmClear = true }) {
                    Text("清空", color = IosPalette.Red)
                }
            }
        }

        if (!isConnected || gaps.isNotEmpty()) {
            item {
                IosGroupedSection {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CompactStatusBadge(
                            text = if (!isConnected) "未连接" else "缺口 ${gaps.size}",
                            icon = Icons.Default.Error,
                            color = IosPalette.Red
                        )
                        Text(
                            text = gaps.firstOrNull()?.cause ?: "通知监听服务未连接，无法捕获新通知",
                            style = MaterialTheme.typography.bodySmall,
                            color = IosPalette.LabelPrimary
                        )
                    }
                }
            }
        }

        item {
            IosGroupedSection(header = "监听来源") {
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
                        fallbackColor = IosPalette.WeChatGreen,
                        size = 28.dp
                    )
                    Text("微信", style = MaterialTheme.typography.bodyLarge, color = IosPalette.LabelPrimary, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.listenWeChat,
                        onCheckedChange = { scope.launch { container.settingsRepository.setSourceEnabled(wechat = it) } },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Green)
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
                        fallbackColor = IosPalette.QqBlue,
                        size = 28.dp
                    )
                    Text("QQ / TIM", style = MaterialTheme.typography.bodyLarge, color = IosPalette.LabelPrimary, modifier = Modifier.weight(1f))
                    Switch(
                        checked = settings.listenQq,
                        onCheckedChange = { scope.launch { container.settingsRepository.setSourceEnabled(qq = it) } },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Green)
                    )
                }
                IosInsetDivider()
                IosSettingsRow(
                    icon = Icons.Default.Notifications,
                    iconTint = IosPalette.LabelTertiary,
                    title = "其他应用（通用兜底）",
                    trailing = {
                        Switch(
                            checked = settings.listenOther,
                            onCheckedChange = { scope.launch { container.settingsRepository.setSourceEnabled(other = it) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Green)
                        )
                    }
                )
            }
        }

        if (grouped.isEmpty()) {
            item {
                IosGroupedSection {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text("暂无已归档通知", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "在「首页 → 系统能力与权限诊断」授予通知访问权限后，向本机微信或 QQ 发送测试消息即可在此查看解析结果。",
                            style = MaterialTheme.typography.bodySmall,
                            color = IosPalette.LabelSecondary
                        )
                    }
                }
            }
        } else {
            grouped.forEach { (groupHeader, itemsInConv) ->
                item(key = "conv_$groupHeader") {
                    IosGroupedSection(header = "$groupHeader (${itemsInConv.size})") {
                        itemsInConv.forEachIndexed { idx, msg ->
                            if (idx > 0) IosInsetDivider(startPaddingDp = 62)
                            val (letter, badgeColor) = when (msg.sourceApp) {
                                SourceApp.WECHAT -> "微" to IosPalette.WeChatGreen
                                SourceApp.QQ -> "Q" to IosPalette.QqBlue
                                SourceApp.OTHER -> "他" to IosPalette.LabelTertiary
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                AppIconImage(
                                    packageName = msg.packageName,
                                    fallbackLetter = letter,
                                    fallbackColor = badgeColor,
                                    size = 34.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (msg.senderConfidence == IdentityConfidence.UNKNOWN) "未知发信人" else msg.senderLabel,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = IosPalette.LabelPrimary
                                        )
                                        Text(
                                            text = timeFormat.format(Date(msg.receivedAtMillis)),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = IosPalette.LabelTertiary
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = msg.content.ifBlank { "(正文不可见或被隐藏)" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = IosPalette.LabelSecondary
                                    )
                                    if (msg.visibility != ContentVisibility.FULL || msg.senderConfidence == IdentityConfidence.UNKNOWN) {
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (msg.visibility != ContentVisibility.FULL) {
                                                CompactStatusBadge(
                                                    text = msg.visibility.name,
                                                    icon = Icons.Default.Warning,
                                                    color = IosPalette.Amber
                                                )
                                            }
                                            if (msg.senderConfidence == IdentityConfidence.UNKNOWN) {
                                                CompactStatusBadge(
                                                    text = "身份未知",
                                                    icon = Icons.Default.Warning,
                                                    color = IosPalette.LabelSecondary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
