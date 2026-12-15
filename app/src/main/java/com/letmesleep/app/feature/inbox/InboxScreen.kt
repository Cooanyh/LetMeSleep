package com.letmesleep.app.feature.inbox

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.ContentVisibility
import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.SourceApp
import com.letmesleep.app.ui.components.GlassCard
import com.letmesleep.app.ui.components.PillTone
import com.letmesleep.app.ui.components.SectionHeader
import com.letmesleep.app.ui.components.SourceAvatarBadge
import com.letmesleep.app.ui.components.StatusPill
import com.letmesleep.app.ui.theme.LetMeSleepPalette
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

    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
    val grouped = remember(messages) {
        messages.groupBy { "${it.sourceApp.displayName} · ${it.conversationLabel} (${it.conversationType.name})" }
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
                    colors = ButtonDefaults.buttonColors(containerColor = LetMeSleepPalette.CoralError)
                ) {
                    Text("确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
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
                title = "消息收件箱",
                subtitle = "仅归档系统实际提供且允许读取的通知字段",
                action = {
                    OutlinedButton(
                        onClick = { confirmClear = true },
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                        Text("清空")
                    }
                }
            )
        }

        if (!isConnected || gaps.isNotEmpty()) {
            item {
                GlassCard(
                    borderColor = LetMeSleepPalette.CoralError.copy(alpha = 0.5f),
                    containerColor = LetMeSleepPalette.CoralErrorSoft
                ) {
                    StatusPill(
                        text = if (!isConnected) "监听服务未连接" else "存在采集缺口 (${gaps.size})",
                        icon = Icons.Default.Error,
                        tone = PillTone.ERROR
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = gaps.firstOrNull()?.let { "${it.cause} (${timeFormat.format(Date(it.startAtMillis))})" }
                            ?: "NotificationListenerService 当前未连接，无法捕获新通知。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextPrimary
                    )
                }
            }
        }

        item {
            GlassCard {
                Text("监听来源开关", style = MaterialTheme.typography.titleSmall, color = LetMeSleepPalette.TextPrimary)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SourceFilterChip(
                        label = "微信",
                        selected = settings.listenWeChat,
                        accent = LetMeSleepPalette.WeChatGreen,
                        onClick = { scope.launch { container.settingsRepository.setSourceEnabled(wechat = !settings.listenWeChat) } },
                        modifier = Modifier.weight(1f)
                    )
                    SourceFilterChip(
                        label = "QQ",
                        selected = settings.listenQq,
                        accent = LetMeSleepPalette.QqBlue,
                        onClick = { scope.launch { container.settingsRepository.setSourceEnabled(qq = !settings.listenQq) } },
                        modifier = Modifier.weight(1f)
                    )
                    SourceFilterChip(
                        label = "其他应用",
                        selected = settings.listenOther,
                        accent = LetMeSleepPalette.MoonlightGold,
                        onClick = { scope.launch { container.settingsRepository.setSourceEnabled(other = !settings.listenOther) } },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (grouped.isEmpty()) {
            item {
                GlassCard {
                    Text(
                        text = "暂无已归档通知",
                        style = MaterialTheme.typography.titleMedium,
                        color = LetMeSleepPalette.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "请先在「首页 → 系统诊断」授予通知访问权限，再向本机微信或 QQ 发送测试消息。系统折叠或隐藏详情的通知会如实标注为 PARTIAL / MISSING。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextSecondary
                    )
                }
            }
        } else {
            grouped.forEach { (groupHeader, itemsInConv) ->
                item(key = "header_$groupHeader") {
                    Text(
                        text = "$groupHeader · ${itemsInConv.size} 条",
                        style = MaterialTheme.typography.labelLarge,
                        color = LetMeSleepPalette.MoonlightGold
                    )
                }
                items(itemsInConv, key = { it.id }) { msg ->
                    val (badgeLetter, badgeColor) = when (msg.sourceApp) {
                        SourceApp.WECHAT -> "微" to LetMeSleepPalette.WeChatGreen
                        SourceApp.QQ -> "Q" to LetMeSleepPalette.QqBlue
                        SourceApp.OTHER -> "他" to LetMeSleepPalette.TextSecondary
                    }
                    GlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                SourceAvatarBadge(letter = badgeLetter, color = badgeColor)
                                Column {
                                    Text(
                                        text = if (msg.senderConfidence == IdentityConfidence.UNKNOWN) {
                                            "未知发信人"
                                        } else {
                                            msg.senderLabel
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        color = LetMeSleepPalette.TextPrimary
                                    )
                                    Text(
                                        text = timeFormat.format(Date(msg.receivedAtMillis)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LetMeSleepPalette.TextMuted
                                    )
                                }
                            }
                            StatusPill(
                                text = msg.visibility.name,
                                icon = when (msg.visibility) {
                                    ContentVisibility.FULL -> Icons.Default.CheckCircle
                                    ContentVisibility.PARTIAL -> Icons.Default.Visibility
                                    ContentVisibility.MISSING -> Icons.Default.HelpOutline
                                },
                                tone = when (msg.visibility) {
                                    ContentVisibility.FULL -> PillTone.HEALTHY
                                    ContentVisibility.PARTIAL -> PillTone.WARNING
                                    ContentVisibility.MISSING -> PillTone.ERROR
                                }
                            )
                        }
                        if (msg.senderConfidence == IdentityConfidence.UNKNOWN) {
                            Spacer(modifier = Modifier.height(6.dp))
                            StatusPill(
                                text = "身份未确认 · 不命中个人静默规则",
                                icon = Icons.Default.Warning,
                                tone = PillTone.NEUTRAL
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = msg.content.ifBlank { "(正文不可见或被系统隐藏)" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = LetMeSleepPalette.TextPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceFilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = accent.copy(alpha = 0.2f),
            selectedLabelColor = accent,
            containerColor = LetMeSleepPalette.DeepSky.copy(alpha = 0.6f),
            labelColor = LetMeSleepPalette.TextSecondary
        )
    )
}
