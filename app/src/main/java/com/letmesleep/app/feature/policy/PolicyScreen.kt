package com.letmesleep.app.feature.policy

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.SourcePolicyEntity
import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.SourceApp
import com.letmesleep.app.domain.policy.MessageSource
import com.letmesleep.app.domain.policy.PolicyModeScope
import com.letmesleep.app.domain.policy.PolicyScopeType
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.policy.SourcePolicyRule
import com.letmesleep.app.ui.components.IosActionRow
import com.letmesleep.app.ui.components.IosFilterPill
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosSheetHeader
import com.letmesleep.app.ui.components.IosSwitch
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PolicyRulesContent(
    container: AppContainer,
    createRuleTrigger: Int,
    onConsumeCreateRuleTrigger: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    val policies by remember(container) { container.database.sourcePolicyDao().observeAll() }.collectAsState(initial = emptyList())
    val conversations by remember(container) { container.database.notificationDao().observeConversations() }.collectAsState(initial = emptyList())
    val senderAliases by remember(container) { container.database.notificationDao().observeSenderAliases() }.collectAsState(initial = emptyList())

    var previewMode by remember { mutableStateOf(RestMode.NIGHT) }
    var previewConvId by remember { mutableStateOf<String?>(null) }
    var previewSenderId by remember { mutableStateOf<String?>(null) }
    var showCreateSheet by remember { mutableStateOf(false) }

    var editingRuleId by remember { mutableStateOf<String?>(null) }
    var selectedScopeType by remember { mutableStateOf(PolicyScopeType.APP) }
    var selectedScopeId by remember { mutableStateOf(SourceApp.WECHAT.name) }
    var selectedMode by remember { mutableStateOf(PolicyModeScope.ALL) }
    var selectedStrategy by remember { mutableStateOf(PolicyStrategy.SMART) }
    var showNeverWakeWarning by remember { mutableStateOf(false) }

    val domainRules = remember(policies) {
        policies.mapNotNull { entity ->
            runCatching {
                SourcePolicyRule(
                    id = entity.id,
                    scopeType = PolicyScopeType.valueOf(entity.scopeType),
                    scopeId = entity.scopeId,
                    mode = PolicyModeScope.valueOf(entity.mode),
                    strategy = PolicyStrategy.valueOf(entity.strategy),
                    enabled = entity.enabled
                )
            }.getOrNull()
        }
    }

    fun openNewRuleSheet() {
        editingRuleId = null
        selectedScopeType = PolicyScopeType.APP
        selectedScopeId = SourceApp.WECHAT.name
        selectedMode = PolicyModeScope.ALL
        selectedStrategy = PolicyStrategy.SMART
        showCreateSheet = true
    }

    fun openEditRuleSheet(rule: SourcePolicyEntity) {
        editingRuleId = rule.id
        selectedScopeType = runCatching { PolicyScopeType.valueOf(rule.scopeType) }.getOrDefault(PolicyScopeType.APP)
        selectedScopeId = rule.scopeId
        selectedMode = runCatching { PolicyModeScope.valueOf(rule.mode) }.getOrDefault(PolicyModeScope.ALL)
        selectedStrategy = runCatching { PolicyStrategy.valueOf(rule.strategy) }.getOrDefault(PolicyStrategy.SMART)
        showCreateSheet = true
    }

    LaunchedEffect(createRuleTrigger) {
        if (createRuleTrigger > 0) {
            openNewRuleSheet()
            onConsumeCreateRuleTrigger()
        }
    }

    val saveRuleAction = {
        scope.launch {
            container.database.sourcePolicyDao().upsert(
                SourcePolicyEntity(
                    id = editingRuleId ?: UUID.randomUUID().toString(),
                    scopeType = selectedScopeType.name,
                    scopeId = selectedScopeId,
                    mode = selectedMode.name,
                    strategy = selectedStrategy.name,
                    enabled = true,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
            showCreateSheet = false
            editingRuleId = null
        }
    }

    if (showNeverWakeWarning) {
        AlertDialog(
            onDismissRequest = { showNeverWakeWarning = false },
            containerColor = colors.elevatedBackground,
            title = { Text("确认设为硬静默？", color = colors.labelPrimary) },
            text = {
                Text(
                    "硬静默会静默匹配来源的所有消息，仅记入摘要，存在漏报紧急事项风险；未知身份发信人不会命中个人级硬静默。",
                    color = colors.labelSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showNeverWakeWarning = false
                        saveRuleAction()
                    }
                ) { Text("确认保存", color = colors.red) }
            },
            dismissButton = {
                TextButton(onClick = { showNeverWakeWarning = false }) { Text("取消", color = colors.accentBlue) }
            }
        )
    }

    if (showCreateSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.elevatedBackground
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val selectedSender = if (selectedScopeType == PolicyScopeType.CONVERSATION_SENDER) {
                    val sid = selectedScopeId.substringAfter(':', "")
                    senderAliases.firstOrNull { it.id == sid }
                } else null
                val senderPersonalVerified = selectedSender != null &&
                    selectedSender.userConfirmed &&
                    selectedSender.identityConfidence == IdentityConfidence.CONFIRMED.name
                val blockedUnconfirmedNeverWake = selectedScopeType == PolicyScopeType.CONVERSATION_SENDER &&
                    selectedStrategy == PolicyStrategy.NEVER_WAKE &&
                    !senderPersonalVerified

                IosSheetHeader(
                    title = if (editingRuleId == null) "新建规则" else "编辑规则",
                    onCancel = { showCreateSheet = false },
                    confirmText = "保存",
                    confirmEnabled = selectedScopeId.isNotBlank() && !blockedUnconfirmedNeverWake,
                    onConfirm = {
                        if (selectedStrategy == PolicyStrategy.NEVER_WAKE) {
                            showNeverWakeWarning = true
                        } else {
                            saveRuleAction()
                        }
                    }
                )

                IosSegmentedControl(
                    options = listOf("全局", "应用", "会话", "发信人"),
                    selectedIndex = when (selectedScopeType) {
                        PolicyScopeType.GLOBAL -> 0
                        PolicyScopeType.APP -> 1
                        PolicyScopeType.CONVERSATION -> 2
                        else -> 3
                    },
                    onSelect = { idx ->
                        when (idx) {
                            0 -> {
                                selectedScopeType = PolicyScopeType.GLOBAL
                                selectedScopeId = "global"
                            }
                            1 -> {
                                selectedScopeType = PolicyScopeType.APP
                                selectedScopeId = SourceApp.WECHAT.name
                            }
                            2 -> {
                                selectedScopeType = PolicyScopeType.CONVERSATION
                                selectedScopeId = conversations.firstOrNull()?.id ?: ""
                            }
                            else -> {
                                selectedScopeType = PolicyScopeType.CONVERSATION_SENDER
                                val firstSender = senderAliases.firstOrNull()
                                selectedScopeId = if (firstSender != null) "${firstSender.conversationId}:${firstSender.id}" else ""
                            }
                        }
                    }
                )

                if (selectedScopeType == PolicyScopeType.APP) {
                    IosSegmentedControl(
                        options = listOf("微信", "QQ"),
                        selectedIndex = if (selectedScopeId == SourceApp.WECHAT.name) 0 else 1,
                        onSelect = { idx ->
                            selectedScopeId = if (idx == 0) SourceApp.WECHAT.name else SourceApp.QQ.name
                        }
                    )
                } else if (selectedScopeType == PolicyScopeType.CONVERSATION) {
                    if (conversations.isEmpty()) {
                        Text("暂无已捕获会话，请先采集微信/QQ通知", style = MaterialTheme.typography.bodySmall, color = colors.orange)
                    } else {
                        IosGroupedSection {
                            conversations.forEachIndexed { idx, conv ->
                                if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                                val appName = runCatching { SourceApp.valueOf(conv.app).displayName }.getOrDefault(conv.app)
                                IosSettingsRow(
                                    title = "$appName · ${conv.displayName}",
                                    valueText = if (selectedScopeId == conv.id) "已选" else null,
                                    valueColor = colors.accentBlue,
                                    onClick = { selectedScopeId = conv.id }
                                )
                            }
                        }
                    }
                } else if (selectedScopeType == PolicyScopeType.CONVERSATION_SENDER) {
                    if (senderAliases.isEmpty()) {
                        Text("暂无已捕获发信人，请先采集微信/QQ通知", style = MaterialTheme.typography.bodySmall, color = colors.orange)
                    } else {
                        val convMap = remember(conversations) { conversations.associateBy { it.id } }
                        IosGroupedSection {
                            senderAliases.forEachIndexed { idx, sender ->
                                if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                                val scopeKey = "${sender.conversationId}:${sender.id}"
                                val convName = convMap[sender.conversationId]?.displayName ?: "会话"
                                IosSettingsRow(
                                    title = "${sender.displayName} · $convName",
                                    subtitle = if (sender.userConfirmed) "已确认身份" else "未确认身份",
                                    trailing = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (!sender.userConfirmed) {
                                                TextButton(onClick = {
                                                    scope.launch { container.database.notificationDao().confirmSenderAlias(sender.id) }
                                                }) {
                                                    Text("确认身份", color = colors.green)
                                                }
                                            }
                                            if (selectedScopeId == scopeKey) {
                                                Text("已选", color = colors.accentBlue, style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    },
                                    onClick = { selectedScopeId = scopeKey }
                                )
                            }
                        }
                    }
                }

                IosSegmentedControl(
                    options = listOf("全部模式", "仅夜间", "仅小憩"),
                    selectedIndex = selectedMode.ordinal,
                    onSelect = { selectedMode = PolicyModeScope.entries[it] }
                )

                IosGroupedSection(header = "唤醒策略") {
                    PolicyStrategy.entries.forEachIndexed { idx, st ->
                        if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                        val isUnconfirmedPersonalSilence = selectedScopeType == PolicyScopeType.CONVERSATION_SENDER &&
                            st == PolicyStrategy.NEVER_WAKE &&
                            !senderPersonalVerified
                        IosSettingsRow(
                            title = UiFormatters.formatPolicyStrategy(st.name),
                            subtitle = if (isUnconfirmedPersonalSilence) {
                                "发信人身份未由用户确认，需先点击上方「确认身份」后才可设为硬静默"
                            } else {
                                null
                            },
                            valueText = when {
                                isUnconfirmedPersonalSilence -> "需确认身份"
                                selectedStrategy == st -> "✓"
                                else -> null
                            },
                            valueColor = if (isUnconfirmedPersonalSilence) colors.orange else colors.accentBlue,
                            onClick = {
                                if (!isUnconfirmedPersonalSilence) {
                                    selectedStrategy = st
                                }
                            }
                        )
                    }
                }

                if (editingRuleId != null) {
                    val delId = editingRuleId!!
                    IosGroupedSection {
                        IosActionRow(
                            text = "删除此规则",
                            textColor = colors.red,
                            onClick = {
                                scope.launch {
                                    container.database.sourcePolicyDao().deleteById(delId)
                                    showCreateSheet = false
                                    editingRuleId = null
                                }
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            IosGroupedSection(header = "已保存规则 (${policies.size})") {
                if (policies.isEmpty()) {
                    IosSettingsRow(
                        title = "暂无自定义规则",
                        subtitle = "点击右上角 + 或在消息卡片点「规则」添加"
                    )
                } else {
                    val convMap = remember(conversations) { conversations.associateBy { it.id } }
                    val senderMap = remember(senderAliases) { senderAliases.associateBy { it.id } }
                    policies.forEachIndexed { idx, rule ->
                        if (idx > 0) IosInsetDivider()
                        val readableTitle = when (rule.scopeType) {
                            PolicyScopeType.GLOBAL.name -> "全局默认"
                            PolicyScopeType.APP.name -> {
                                val appLabel = runCatching { SourceApp.valueOf(rule.scopeId).displayName }.getOrDefault(rule.scopeId)
                                "应用 · $appLabel"
                            }
                            PolicyScopeType.CONVERSATION.name -> {
                                val conv = convMap[rule.scopeId]
                                if (conv != null) "会话 · ${conv.displayName}" else "会话 · ${rule.scopeId.take(8)}"
                            }
                            PolicyScopeType.CONVERSATION_SENDER.name -> {
                                val parts = rule.scopeId.split(':', limit = 2)
                                val convName = convMap[parts.getOrNull(0)]?.displayName ?: "会话"
                                val senderName = senderMap[parts.getOrNull(1)]?.displayName ?: "发信人"
                                "发信人 · $senderName ($convName)"
                            }
                            else -> "${rule.scopeType}[${rule.scopeId}]"
                        }
                        val strategyName = UiFormatters.formatPolicyStrategyShort(rule.strategy)
                        val modeName = UiFormatters.formatPolicyMode(rule.mode)
                        IosSettingsRow(
                            icon = Icons.Default.Shield,
                            iconTint = if (rule.enabled) strategyColor(rule.strategy) else colors.labelTertiary,
                            title = readableTitle,
                            subtitle = "$modeName · $strategyName",
                            onClick = { openEditRuleSheet(rule) },
                            trailing = {
                                IosSwitch(
                                    checked = rule.enabled,
                                    onCheckedChange = { checked ->
                                        scope.launch {
                                            container.database.sourcePolicyDao().setEnabled(
                                                id = rule.id,
                                                enabled = checked,
                                                updatedAtMillis = System.currentTimeMillis()
                                            )
                                        }
                                    }
                                )
                            }
                        )
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                IosSegmentedControl(
                    options = listOf("夜间命中预览", "小憩命中预览"),
                    selectedIndex = if (previewMode == RestMode.NIGHT) 0 else 1,
                    onSelect = { previewMode = if (it == 0) RestMode.NIGHT else RestMode.NAP }
                )

                val selectedPreviewConv = conversations.firstOrNull { it.id == previewConvId } ?: conversations.firstOrNull()
                val convSenders = remember(selectedPreviewConv?.id, senderAliases) {
                    if (selectedPreviewConv == null) emptyList()
                    else senderAliases.filter { it.conversationId == selectedPreviewConv.id }
                }
                val selectedPreviewSender = convSenders.firstOrNull { it.id == previewSenderId }

                if (conversations.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(conversations, key = { it.id }) { conv ->
                            val appName = runCatching { SourceApp.valueOf(conv.app).displayName }.getOrDefault(conv.app)
                            IosFilterPill(
                                label = "$appName · ${conv.displayName}",
                                selected = selectedPreviewConv?.id == conv.id,
                                onClick = {
                                    previewConvId = conv.id
                                    previewSenderId = null
                                }
                            )
                        }
                    }
                }
                if (convSenders.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            IosFilterPill(
                                label = "整会话默认（不指定发信人）",
                                selected = selectedPreviewSender == null,
                                onClick = { previewSenderId = null }
                            )
                        }
                        items(convSenders, key = { it.id }) { sender ->
                            val tag = if (sender.userConfirmed) "已确认" else "未确认"
                            IosFilterPill(
                                label = "${sender.displayName} ($tag)",
                                selected = selectedPreviewSender?.id == sender.id,
                                onClick = { previewSenderId = sender.id }
                            )
                        }
                    }
                }

                val previewTargets = if (selectedPreviewConv == null) {
                    listOf(
                        "微信示例会话" to MessageSource(SourceApp.WECHAT, "sample_wc", null, IdentityConfidence.UNKNOWN, false),
                        "QQ示例会话" to MessageSource(SourceApp.QQ, "sample_qq", null, IdentityConfidence.UNKNOWN, false)
                    )
                } else {
                    val appEnum = runCatching { SourceApp.valueOf(selectedPreviewConv.app) }.getOrDefault(SourceApp.OTHER)
                    val title = buildString {
                        append(appEnum.displayName)
                        append(" · ")
                        append(selectedPreviewConv.displayName)
                        if (selectedPreviewSender != null) {
                            append(" · 发信人:")
                            append(selectedPreviewSender.displayName)
                        }
                    }
                    val source = MessageSource(
                        app = appEnum,
                        conversationId = selectedPreviewConv.id,
                        senderId = selectedPreviewSender?.id,
                        senderConfidence = runCatching {
                            IdentityConfidence.valueOf(selectedPreviewSender?.identityConfidence ?: "UNKNOWN")
                        }.getOrDefault(IdentityConfidence.UNKNOWN),
                        senderUserConfirmed = selectedPreviewSender?.userConfirmed ?: false
                    )
                    listOf(title to source)
                }

                IosGroupedSection(
                    header = "最终命中预览",
                    headerTooltip = "覆盖优先级：群内发信人 > 指定会话 > 已确认联系人 > 应用 > 全局默认"
                ) {
                    previewTargets.forEachIndexed { idx, (label, source) ->
                        if (idx > 0) IosInsetDivider()
                        val resolved = container.policyResolver.resolve(source, previewMode, domainRules)
                        IosSettingsRow(
                            icon = Icons.Default.AccountTree,
                            iconTint = colors.accentBlue,
                            title = label,
                            subtitle = resolved.trace.joinToString("\n"),
                            valueText = UiFormatters.formatPolicyStrategyShort(resolved.strategy.name),
                            valueColor = strategyColor(resolved.strategy.name)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun strategyColor(strategy: String): Color {
    val colors = IosTheme.colors
    return when (strategy) {
        "ALWAYS_WAKE" -> colors.red
        "HIGH_ATTENTION" -> colors.orange
        "SMART" -> colors.accentBlue
        "LOW_ATTENTION" -> colors.napTeal
        "NEVER_WAKE" -> colors.labelSecondary
        else -> colors.green
    }
}
