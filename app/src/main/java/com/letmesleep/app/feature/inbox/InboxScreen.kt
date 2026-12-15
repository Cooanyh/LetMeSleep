package com.letmesleep.app.feature.inbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.IdentityConfidence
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

    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
    val grouped = remember(messages) {
        messages.groupBy { "${it.sourceApp.displayName} · ${it.conversationLabel} (${it.conversationType.name})" }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("已捕获消息", style = MaterialTheme.typography.headlineSmall)
                OutlinedButton(onClick = {
                    scope.launch { container.notificationIngestor.clearAllCapturedData() }
                }) {
                    Text("清空数据")
                }
            }
        }

        if (!isConnected || gaps.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = if (!isConnected) "通知监听服务未连接，无法捕获新通知" else "存在采集缺口记录 (${gaps.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        gaps.firstOrNull()?.let { latestGap ->
                            Text(
                                text = "最近缺口: ${latestGap.cause} (${timeFormat.format(Date(latestGap.startAtMillis))})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("监听来源开关", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.listenWeChat,
                            onClick = {
                                scope.launch { container.settingsRepository.setSourceEnabled(wechat = !settings.listenWeChat) }
                            },
                            label = { Text("微信") }
                        )
                        FilterChip(
                            selected = settings.listenQq,
                            onClick = {
                                scope.launch { container.settingsRepository.setSourceEnabled(qq = !settings.listenQq) }
                            },
                            label = { Text("QQ") }
                        )
                        FilterChip(
                            selected = settings.listenOther,
                            onClick = {
                                scope.launch { container.settingsRepository.setSourceEnabled(other = !settings.listenOther) }
                            },
                            label = { Text("其他应用") }
                        )
                    }
                }
            }
        }

        if (grouped.isEmpty()) {
            item {
                Text(
                    text = "暂无已归档通知。请先在诊断页授予通知访问权限，然后向本机微信或 QQ 发送测试消息。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            grouped.forEach { (groupHeader, itemsInConv) ->
                item(key = "header_$groupHeader") {
                    Text(
                        text = "$groupHeader (${itemsInConv.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                items(itemsInConv, key = { it.id }) { msg ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (msg.senderConfidence == IdentityConfidence.UNKNOWN) {
                                        "发信人: 未知 (不可信匹配)"
                                    } else {
                                        "发信人: ${msg.senderLabel}"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                                AssistChip(
                                    onClick = {},
                                    label = { Text(msg.visibility.name) }
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = msg.content.ifBlank { "(正文不可见)" },
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = timeFormat.format(Date(msg.receivedAtMillis)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
