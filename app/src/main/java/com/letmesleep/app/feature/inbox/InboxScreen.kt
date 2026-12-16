package com.letmesleep.app.feature.inbox

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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
import com.letmesleep.app.feature.policy.PolicyRulesContent
import com.letmesleep.app.ui.components.AppIconImage
import com.letmesleep.app.ui.components.IosFilterPill
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosLargeNavBar
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosSheetHeader
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.components.IosSwitch
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosTheme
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
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val messages by remember(container) { container.notificationIngestor.observeCapturedMessages() }.collectAsState(initial = emptyList())
    val unresolvedGaps by remember(container) { container.database.coverageGapDao().observeUnresolved() }.collectAsState(initial = emptyList())
    val isConnected by container.listenerConnectionTracker.isConnected.collectAsState()

    var activeSegment by rememberSaveable { mutableIntStateOf(0) } // 0=通知归档, 1=唤醒规则
    var createRuleTrigger by remember { mutableIntStateOf(0) }

    var confirmClear by remember { mutableStateOf(false) }
    var showSourceSheet by remember { mutableStateOf(false) }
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
                ConversationType.PRIVATE -> "私聊"
                ConversationType.GROUP -> "群聊"
                ConversationType.OFFICIAL_ACCOUNT -> "公众号"
                ConversationType.MINI_PROGRAM -> "小程序"
                ConversationType.UNKNOWN -> "未知"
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
            feedbackBanner = "已设置规则：${UiFormatters.formatPolicyStrategy(strategy.name)}"
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = colors.elevatedBackground,
            title = { Text("清空已捕获消息？", color = colors.labelPrimary) },
            text = { Text("将清除本地已归档的通知记录、会话、发信人别名与采集缺口。", color = colors.labelSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        scope.launch { container.notificationIngestor.clearAllCapturedData() }
                    }
                ) { Text("确认清空", color = colors.red) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消", color = colors.accentBlue) }
            }
        )
    }

    if (pendingNeverWakeTarget != null) {
        val target = pendingNeverWakeTarget!!
        AlertDialog(
            onDismissRequest = { pendingNeverWakeTarget = null },
            containerColor = colors.elevatedBackground,
            title = { Text("确认设为硬静默？", color = colors.labelPrimary) },
            text = { Text("「${target.conversationTitle}」休息期间所有消息仅记入摘要，不会响铃唤醒。", color = colors.labelSecondary) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingNeverWakeTarget = null
                        saveQuickRule(target, PolicyStrategy.NEVER_WAKE)
                    }
                ) { Text("确认硬静默", color = colors.red) }
            },
            dismissButton = {
                TextButton(onClick = { pendingNeverWakeTarget = null }) { Text("取消", color = colors.accentBlue) }
            }
        )
    }

    if (showSourceSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSourceSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.elevatedBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IosSheetHeader(
                    title = "监听来源",
                    cancelText = "完成",
                    onCancel = { showSourceSheet = false }
                )
                IosGroupedSection {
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
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    if (quickRuleTarget != null) {
        val target = quickRuleTarget!!
        ModalBottomSheet(
            onDismissRequest = { quickRuleTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.elevatedBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IosSheetHeader(
                    title = "会话规则",
                    cancelText = "关闭",
                    onCancel = { quickRuleTarget = null }
                )
                Text(target.conversationTitle, style = MaterialTheme.typography.bodySmall, color = colors.accentBlue)

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val types = listOf(
                        ConversationType.GROUP to "校准为群聊",
                        ConversationType.PRIVATE to "校准为私聊",
                        ConversationType.OFFICIAL_ACCOUNT to "公众号",
                        ConversationType.MINI_PROGRAM to "小程序"
                    )
                    items(types.size) { idx ->
                        val (convType, label) = types[idx]
                        IosFilterPill(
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
                                    feedbackBanner = "已校准为：$label"
                                }
                            }
                        )
                    }
                }

                val allowCloudAi = target.conversationId !in settings.aiBlockedConversationIds
                IosGroupedSection(header = "隐私控制") {
                    IosSettingsRow(
                        title = "允许发往云端 AI 分析",
                        titleTooltip = "关闭后，此会话仅走本地关键词规则，不发送消息给云端模型。",
                        trailing = {
                            IosSwitch(
                                checked = allowCloudAi,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        container.settingsRepository.setConversationCloudAiAllowed(target.conversationId, checked)
                                    }
                                }
                            )
                        }
                    )
                }

                IosGroupedSection(header = "选择命中策略") {
                    PolicyStrategy.entries.forEachIndexed { idx, st ->
                        if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(
                            title = UiFormatters.formatPolicyStrategy(st.name),
                            valueText = UiFormatters.formatPolicyStrategyShort(st.name),
                            valueColor = when (st) {
                                PolicyStrategy.ALWAYS_WAKE -> colors.red
                                PolicyStrategy.HIGH_ATTENTION -> colors.orange
                                PolicyStrategy.SMART -> colors.accentBlue
                                PolicyStrategy.LOW_ATTENTION -> colors.napTeal
                                PolicyStrategy.NEVER_WAKE -> colors.labelSecondary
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
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IosLargeNavBar(
                title = "消息",
                titleTooltip = if (activeSegment == 1) "规则覆盖优先级：群内发信人 > 指定会话 > 应用 > 全局默认" else null,
                trailing = {
                    if (activeSegment == 0) {
                        IconButton(onClick = { showSourceSheet = true }) {
                            Icon(Icons.Default.Tune, contentDescription = "监听来源", tint = colors.accentBlue)
                        }
                        if (messages.isNotEmpty()) {
                            TextButton(onClick = { confirmClear = true }) {
                                Text("清空", color = colors.red)
                            }
                        }
                    } else {
                        IconButton(onClick = { createRuleTrigger++ }) {
                            Icon(Icons.Default.Add, contentDescription = "新建规则", tint = colors.accentBlue)
                        }
                    }
                }
            )

            IosSegmentedControl(
                options = listOf("通知归档", "唤醒规则"),
                selectedIndex = activeSegment,
                onSelect = { activeSegment = it }
            )
        }

        if (activeSegment == 1) {
            PolicyRulesContent(
                container = container,
                createRuleTrigger = createRuleTrigger,
                onConsumeCreateRuleTrigger = { createRuleTrigger = 0 },
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
                            IosFilterPill(
                                label = "全部 (${messages.size})",
                                selected = activeFilter == InboxFilter.ALL,
                                onClick = { activeFilter = InboxFilter.ALL }
                            )
                        }
                        item {
                            IosFilterPill(
                                label = "微信 ($wcCount)",
                                selected = activeFilter == InboxFilter.WECHAT,
                                accentColor = colors.weChatGreen,
                                onClick = { activeFilter = InboxFilter.WECHAT }
                            )
                        }
                        item {
                            IosFilterPill(
                                label = "QQ ($qqCount)",
                                selected = activeFilter == InboxFilter.QQ,
                                accentColor = colors.qqBlue,
                                onClick = { activeFilter = InboxFilter.QQ }
                            )
                        }
                        if (otherCount > 0 || activeFilter == InboxFilter.OTHER) {
                            item {
                                IosFilterPill(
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
                        IosStatusPill(
                            text = feedbackBanner,
                            color = colors.green,
                            icon = Icons.Default.CheckCircle
                        )
                    }
                }

                if (!isConnected || unresolvedGaps.isNotEmpty()) {
                    item {
                        val firstGapSubtitle = unresolvedGaps.firstOrNull()?.let {
                            UiFormatters.sanitizeGapCause(it.cause).ifBlank { null }
                        }
                        IosGroupedSection {
                            IosSettingsRow(
                                icon = Icons.Default.Error,
                                iconTint = colors.red,
                                title = if (!isConnected) "通知监听未连接" else "存在 ${unresolvedGaps.size} 条采集缺口",
                                subtitle = firstGapSubtitle ?: "请前往设置开启通知读取权限",
                                trailing = if (unresolvedGaps.isNotEmpty()) {
                                    {
                                        Text(
                                            text = "知道了",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.accentBlue,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(colors.accentBlue.copy(alpha = 0.12f))
                                                .clickable {
                                                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                                        container.database.coverageGapDao().closeOpenGaps(System.currentTimeMillis())
                                                    }
                                                }
                                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                } else null
                            )
                        }
                    }
                }

                if (grouped.isEmpty()) {
                    item {
                        IosGroupedSection {
                            Row(
                                modifier = Modifier.padding(18.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.brand_cat_moon),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (messages.isEmpty()) "暂无已归档通知" else "当前筛选下暂无消息",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.labelPrimary
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = "授予通知访问权限后，收到微信/QQ 消息即可在此查看并快捷设置规则。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.labelSecondary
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
                                    Text(
                                        text = "规则 >",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.accentBlue,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { quickRuleTarget = QuickRuleTarget(convId, groupHeader) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            ) {
                                itemsInConv.forEachIndexed { idx, msg ->
                                    if (idx > 0) IosInsetDivider(startPaddingDp = 62)
                                    val (letter, badgeColor) = when (msg.sourceApp) {
                                        SourceApp.WECHAT -> "微" to colors.weChatGreen
                                        SourceApp.QQ -> "Q" to colors.qqBlue
                                        SourceApp.OTHER -> "他" to colors.labelSecondary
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
                                                    color = colors.labelPrimary
                                                )
                                                Text(
                                                    text = timeFormat.format(Date(msg.receivedAtMillis)),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.labelTertiary
                                                )
                                            }
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = msg.content.ifBlank { "(正文不可见或被隐藏)" },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colors.labelSecondary
                                            )
                                            if (msg.visibility != ContentVisibility.FULL || msg.senderConfidence == IdentityConfidence.UNKNOWN) {
                                                val warnNote = buildList {
                                                    if (msg.visibility != ContentVisibility.FULL) add(UiFormatters.formatVisibilityLabel(msg.visibility.name))
                                                    if (msg.senderConfidence == IdentityConfidence.UNKNOWN) add("身份未知")
                                                }.joinToString(" · ")
                                                Spacer(modifier = Modifier.height(3.dp))
                                                Text(
                                                    text = warnNote,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.orange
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
