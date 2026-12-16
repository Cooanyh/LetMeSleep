package com.letmesleep.app.feature.inbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.R
import com.letmesleep.app.data.db.SourcePolicyEntity
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.model.ContentVisibility
import com.letmesleep.app.domain.model.ConversationType
import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.SourceApp
import com.letmesleep.app.domain.policy.PolicyModeScope
import com.letmesleep.app.domain.policy.PolicyScopeType
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.ui.components.AppIconImage
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneQuickChip
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private enum class InboxFilter(val label: String) {
    ALL("全部"),
    WECHAT("微信"),
    QQ("QQ"),
    OTHER("其他")
}

private data class QuickRuleTarget(
    val conversationId: String,
    val conversationTitle: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val messages by remember(container) { container.notificationIngestor.observeCapturedMessages() }.collectAsState(initial = emptyList())
    val gaps by remember(container) { container.database.coverageGapDao().observeRecent() }.collectAsState(initial = emptyList())
    val isConnected by container.listenerConnectionTracker.isConnected.collectAsState()

    var confirmClear by remember { mutableStateOf(false) }
    var showSourcePanel by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf(InboxFilter.ALL) }
    var quickRuleTarget by remember { mutableStateOf<QuickRuleTarget?>(null) }
    var pendingNeverWakeTarget by remember { mutableStateOf<QuickRuleTarget?>(null) }
    var feedbackBanner by remember { mutableStateOf("") }

    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    val filteredMessages = remember(messages, activeFilter) {
        when (activeFilter) {
            InboxFilter.ALL -> messages
            InboxFilter.WECHAT -> messages.filter { it.sourceApp == SourceApp.WECHAT }
            InboxFilter.QQ -> messages.filter { it.sourceApp == SourceApp.QQ }
            InboxFilter.OTHER -> messages.filter { it.sourceApp == SourceApp.OTHER }
        }
    }

    val grouped = remember(filteredMessages) {
        filteredMessages.groupBy { msg ->
            val typeLabel = when (msg.conversationType) {
                com.letmesleep.app.domain.model.ConversationType.PRIVATE -> "私聊"
                com.letmesleep.app.domain.model.ConversationType.GROUP -> "群聊"
                com.letmesleep.app.domain.model.ConversationType.OFFICIAL_ACCOUNT -> "公众号"
                com.letmesleep.app.domain.model.ConversationType.MINI_PROGRAM -> "小程序/服务"
                com.letmesleep.app.domain.model.ConversationType.UNKNOWN -> "未知"
            }
            msg.conversationId to "${msg.sourceApp.displayName} · ${msg.conversationLabel} ($typeLabel)"
        }
    }

    fun saveQuickRule(target: QuickRuleTarget, strategy: PolicyStrategy) {
        scope.launch {
            container.database.sourcePolicyDao().upsert(
                SourcePolicyEntity(
                    id = UUID.randomUUID().toString(),
                    scopeType = PolicyScopeType.CONVERSATION.name,
                    scopeId = target.conversationId,
                    mode = PolicyModeScope.ALL.name,
                    strategy = strategy.name,
                    enabled = true,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            quickRuleTarget = null
            feedbackBanner = "已为「${target.conversationTitle}」设置规则：${UiFormatters.formatPolicyStrategy(strategy.name)}"
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = IosPalette.DeepNightSurface,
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

    if (pendingNeverWakeTarget != null) {
        val target = pendingNeverWakeTarget!!
        AlertDialog(
            onDismissRequest = { pendingNeverWakeTarget = null },
            containerColor = IosPalette.DeepNightSurface,
            title = { Text("确认对该会话硬静默？") },
            text = { Text("「${target.conversationTitle}」将设为硬静默（NEVER_WAKE），休息期间所有消息仅记入摘要，不会响铃唤醒。") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingNeverWakeTarget = null
                        saveQuickRule(target, PolicyStrategy.NEVER_WAKE)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IosPalette.Red)
                ) { Text("确认硬静默") }
            },
            dismissButton = {
                TextButton(onClick = { pendingNeverWakeTarget = null }) { Text("取消") }
            }
        )
    }

    if (quickRuleTarget != null) {
        val target = quickRuleTarget!!
        ModalBottomSheet(
            onDismissRequest = { quickRuleTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("快捷设置会话规则", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                Text(target.conversationTitle, style = MaterialTheme.typography.bodySmall, color = IosPalette.IceBlue)
                Text("校准会话类型（已确认后将自动复用）", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val types = listOf(
                        ConversationType.GROUP to "群聊",
                        ConversationType.PRIVATE to "私聊",
                        ConversationType.OFFICIAL_ACCOUNT to "公众号",
                        ConversationType.MINI_PROGRAM to "小程序"
                    )
                    items(types.size) { idx ->
                        val (convType, label) = types[idx]
                        NocturneQuickChip(
                            label = label,
                            selected = false,
                            onClick = {
                                scope.launch {
                                    container.database.notificationDao().updateConversationType(
                                        conversationId = target.conversationId,
                                        type = convType.name,
                                        confidence = IdentityConfidence.CONFIRMED.name
                                    )
                                    quickRuleTarget = null
                                    feedbackBanner = "已将「${target.conversationTitle}」校准为：$label"
                                }
                            }
                        )
                    }
                }
                val allowCloudAi = target.conversationId !in settings.aiBlockedConversationIds
                IosGroupedSection(header = "来源级隐私控制") {
                    IosSettingsRow(
                        title = "允许发往云端 AI 分析",
                        subtitle = if (allowCloudAi) "开启：可结合上下文智能判断" else "已禁止：该会话仅走本地规则兜底",
                        trailing = {
                            Switch(
                                checked = allowCloudAi,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        container.settingsRepository.setConversationCloudAiAllowed(target.conversationId, checked)
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = IosPalette.Green
                                )
                            )
                        }
                    )
                }
                IosGroupedSection(header = "选择命中策略（全部休息模式生效）") {
                    PolicyStrategy.entries.forEachIndexed { idx, st ->
                        if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(
                            title = UiFormatters.formatPolicyStrategy(st.name),
                            valueText = UiFormatters.formatPolicyStrategyShort(st.name),
                            valueColor = when (st) {
                                PolicyStrategy.ALWAYS_WAKE -> IosPalette.Red
                                PolicyStrategy.HIGH_ATTENTION -> IosPalette.Amber
                                PolicyStrategy.SMART -> IosPalette.AccentBlue
                                PolicyStrategy.LOW_ATTENTION -> IosPalette.IceBlue
                                PolicyStrategy.NEVER_WAKE -> IosPalette.LabelSecondary
                            },
                            showChevron = true,
                            onClick = {
                                if (st == PolicyStrategy.NEVER_WAKE) {
                                    pendingNeverWakeTarget = target
                                } else {
                                    saveQuickRule(target, st)
                                }
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactStatusBadge(
                        text = "来源开关",
                        icon = Icons.Default.Tune,
                        color = if (showSourcePanel) IosPalette.AccentBlue else IosPalette.LabelSecondary,
                        onClick = { showSourcePanel = !showSourcePanel }
                    )
                    TextButton(onClick = { confirmClear = true }) {
                        Text("清空", color = IosPalette.Red)
                    }
                }
            }
        }

        item {
            val (wcCount, qqCount, otherCount) = remember(messages) {
                Triple(
                    messages.count { it.sourceApp == SourceApp.WECHAT },
                    messages.count { it.sourceApp == SourceApp.QQ },
                    messages.count { it.sourceApp == SourceApp.OTHER }
                )
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    NocturneQuickChip(
                        label = "全部 (${messages.size})",
                        selected = activeFilter == InboxFilter.ALL,
                        onClick = { activeFilter = InboxFilter.ALL }
                    )
                }
                item {
                    NocturneQuickChip(
                        label = "微信 ($wcCount)",
                        selected = activeFilter == InboxFilter.WECHAT,
                        accentColor = IosPalette.WeChatGreen,
                        onClick = { activeFilter = InboxFilter.WECHAT }
                    )
                }
                item {
                    NocturneQuickChip(
                        label = "QQ ($qqCount)",
                        selected = activeFilter == InboxFilter.QQ,
                        accentColor = IosPalette.QqBlue,
                        onClick = { activeFilter = InboxFilter.QQ }
                    )
                }
                if (otherCount > 0 || activeFilter == InboxFilter.OTHER) {
                    item {
                        NocturneQuickChip(
                            label = "其他 ($otherCount)",
                            selected = activeFilter == InboxFilter.OTHER,
                            onClick = { activeFilter = InboxFilter.OTHER }
                        )
                    }
                }
            }
        }

        if (feedbackBanner.isNotEmpty()) {
            item {
                CompactStatusBadge(
                    text = feedbackBanner,
                    icon = Icons.AutoMirrored.Filled.Rule,
                    color = IosPalette.Green
                )
            }
        }

        item {
            AnimatedVisibility(
                visible = showSourcePanel,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                IosGroupedSection(header = "监听来源配置") {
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

        if (grouped.isEmpty()) {
            item {
                IosGroupedSection {
                    Row(
                        modifier = Modifier.padding(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.brand_cat_moon),
                            contentDescription = null,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (messages.isEmpty()) "暂无已归档通知" else "当前筛选下暂无消息",
                                style = MaterialTheme.typography.titleMedium,
                                color = IosPalette.LabelPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "在「首页 → 系统能力与权限诊断」授予通知访问权限后，向本机微信或 QQ 发送测试消息即可在此查看解析结果，并可一键为会话设置值守规则。",
                                style = MaterialTheme.typography.bodySmall,
                                color = IosPalette.LabelSecondary
                            )
                        }
                    }
                }
            }
        } else {
            grouped.forEach { (convPair, itemsInConv) ->
                val (convId, groupHeader) = convPair
                item(key = "conv_$convId") {
                    IosGroupedSection(
                        header = "$groupHeader (${itemsInConv.size})",
                        headerAction = {
                            CompactStatusBadge(
                                text = "设规则",
                                icon = Icons.AutoMirrored.Filled.Rule,
                                color = IosPalette.IceBlue,
                                onClick = { quickRuleTarget = QuickRuleTarget(convId, groupHeader) }
                            )
                        }
                    ) {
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
                                                    text = UiFormatters.formatVisibilityLabel(msg.visibility.name),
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
