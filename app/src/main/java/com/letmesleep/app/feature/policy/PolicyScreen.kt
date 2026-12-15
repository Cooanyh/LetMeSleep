package com.letmesleep.app.feature.policy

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.NocturneStaggerItem
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PolicyScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val policies by remember(container) { container.database.sourcePolicyDao().observeAll() }.collectAsState(initial = emptyList())
    val conversations by remember(container) { container.database.notificationDao().observeConversations() }.collectAsState(initial = emptyList())
    val senderAliases by remember(container) { container.database.notificationDao().observeSenderAliases() }.collectAsState(initial = emptyList())

    var previewMode by remember { mutableStateOf(RestMode.NIGHT) }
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
            containerColor = IosPalette.DeepNightSurface,
            title = { Text("确认设置硬静默（NEVER_WAKE）？") },
            text = { Text("硬静默会静默匹配来源的所有消息，仅记入休息摘要，存在漏报紧急事项的风险。身份未知的发信人不会被允许命中个人级硬静默。") },
            confirmButton = {
                Button(
                    onClick = {
                        showNeverWakeWarning = false
                        saveRuleAction()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IosPalette.Red)
                ) { Text("确认保存") }
            },
            dismissButton = {
                TextButton(onClick = { showNeverWakeWarning = false }) { Text("取消") }
            }
        )
    }

    if (showCreateSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (editingRuleId == null) "新建来源规则" else "编辑来源规则",
                    style = MaterialTheme.typography.titleMedium,
                    color = IosPalette.LabelPrimary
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
                        Text("暂无已捕获会话，请先采集微信/QQ通知", style = MaterialTheme.typography.bodySmall, color = IosPalette.Amber)
                    } else {
                        IosGroupedSection {
                            conversations.forEachIndexed { idx, conv ->
                                if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                                val appName = runCatching { SourceApp.valueOf(conv.app).displayName }.getOrDefault(conv.app)
                                IosSettingsRow(
                                    title = "$appName: ${conv.displayName}",
                                    valueText = if (selectedScopeId == conv.id) "已选" else null,
                                    valueColor = IosPalette.AccentBlue,
                                    onClick = { selectedScopeId = conv.id }
                                )
                            }
                        }
                    }
                } else if (selectedScopeType == PolicyScopeType.CONVERSATION_SENDER) {
                    if (senderAliases.isEmpty()) {
                        Text("暂无已捕获发信人，请先采集微信/QQ通知", style = MaterialTheme.typography.bodySmall, color = IosPalette.Amber)
                    } else {
                        val convMap = remember(conversations) { conversations.associateBy { it.id } }
                        IosGroupedSection {
                            senderAliases.forEachIndexed { idx, sender ->
                                if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                                val scopeKey = "${sender.conversationId}:${sender.id}"
                                val convName = convMap[sender.conversationId]?.displayName ?: "会话"
                                IosSettingsRow(
                                    title = "${sender.displayName} · $convName",
                                    subtitle = if (sender.userConfirmed) "已确认身份" else "未确认身份（仅可设非静默规则）",
                                    trailing = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (!sender.userConfirmed) {
                                                TextButton(onClick = {
                                                    scope.launch { container.database.notificationDao().confirmSenderAlias(sender.id) }
                                                }) {
                                                    Text("确认身份", color = IosPalette.Green)
                                                }
                                            }
                                            if (selectedScopeId == scopeKey) {
                                                Text("已选", color = IosPalette.AccentBlue, style = MaterialTheme.typography.labelMedium)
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

                IosGroupedSection(header = "选择策略") {
                    PolicyStrategy.entries.forEachIndexed { idx, st ->
                        if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(
                            title = UiFormatters.formatPolicyStrategy(st.name),
                            valueText = if (selectedStrategy == st) "已选" else null,
                            valueColor = IosPalette.AccentBlue,
                            onClick = { selectedStrategy = st }
                        )
                    }
                }

                Button(
                    enabled = selectedScopeId.isNotBlank(),
                    onClick = {
                        if (selectedStrategy == PolicyStrategy.NEVER_WAKE) {
                            showNeverWakeWarning = true
                        } else {
                            saveRuleAction()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    Text("保存规则")
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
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
                    Text("规则", style = MaterialTheme.typography.headlineMedium, color = IosPalette.LabelPrimary)
                    Text("按来源层级覆盖与继承命中策略", style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
                }
                CompactStatusBadge(
                    text = "新建规则",
                    icon = Icons.Default.Add,
                    color = IosPalette.AccentBlue,
                    onClick = { openNewRuleSheet() }
                )
            }
        }

        item {
            NocturneStaggerItem(index = 0) {
                NocturneGlassCard(cornerRadiusDp = 16) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("优先级覆盖顺序", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                        Text(
                            text = "群内发信人  >  指定会话  >  应用  >  全局默认",
                            style = MaterialTheme.typography.titleSmall,
                            color = IosPalette.IceBlue
                        )
                    }
                }
            }
        }

        item {
            IosSegmentedControl(
                options = listOf("夜间模式命中预览", "小憩模式命中预览"),
                selectedIndex = if (previewMode == RestMode.NIGHT) 0 else 1,
                onSelect = { previewMode = if (it == 0) RestMode.NIGHT else RestMode.NAP }
            )
        }

        item {
            val previewTargets = if (conversations.isEmpty()) {
                listOf(
                    "微信示例会话" to MessageSource(SourceApp.WECHAT, "sample_wc", null, IdentityConfidence.UNKNOWN, false),
                    "QQ示例会话" to MessageSource(SourceApp.QQ, "sample_qq", null, IdentityConfidence.UNKNOWN, false)
                )
            } else {
                conversations.take(4).map { conv ->
                    val appName = runCatching { SourceApp.valueOf(conv.app).displayName }.getOrDefault(conv.app)
                    "$appName · ${conv.displayName}" to MessageSource(
                        app = runCatching { SourceApp.valueOf(conv.app) }.getOrDefault(SourceApp.OTHER),
                        conversationId = conv.id,
                        senderId = null,
                        senderConfidence = IdentityConfidence.UNKNOWN,
                        senderUserConfirmed = false
                    )
                }
            }

            IosGroupedSection(header = "继承命中结果") {
                previewTargets.forEachIndexed { idx, (label, source) ->
                    if (idx > 0) IosInsetDivider()
                    val resolved = container.policyResolver.resolve(source, previewMode, domainRules)
                    IosSettingsRow(
                        icon = Icons.Default.AccountTree,
                        iconTint = IosPalette.AccentBlue,
                        title = label,
                        subtitle = resolved.trace.lastOrNull().orEmpty(),
                        valueText = UiFormatters.formatPolicyStrategyShort(resolved.strategy.name),
                        valueColor = strategyColor(resolved.strategy.name)
                    )
                }
            }
        }

        item {
            IosGroupedSection(
                header = "已保存规则 (${policies.size})",
                footer = if (policies.isNotEmpty()) "点击规则可编辑策略，或使用开关临时停用" else null
            ) {
                if (policies.isEmpty()) {
                    IosSettingsRow(
                        title = "暂无自定义规则",
                        subtitle = "点击右上角「新建规则」添加应用或会话级规则"
                    )
                } else {
                    val convMap = remember(conversations) { conversations.associateBy { it.id } }
                    val senderMap = remember(senderAliases) { senderAliases.associateBy { it.id } }
                    policies.forEachIndexed { idx, rule ->
                        if (idx > 0) IosInsetDivider()
                        val readableTitle = when (rule.scopeType) {
                            PolicyScopeType.GLOBAL.name -> "全局默认规则"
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
                            iconTint = if (rule.enabled) strategyColor(rule.strategy) else IosPalette.LabelTertiary,
                            title = readableTitle,
                            subtitle = "$modeName · $strategyName",
                            onClick = { openEditRuleSheet(rule) },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Switch(
                                        checked = rule.enabled,
                                        onCheckedChange = { checked ->
                                            scope.launch {
                                                container.database.sourcePolicyDao().setEnabled(
                                                    id = rule.id,
                                                    enabled = checked,
                                                    updatedAtMillis = System.currentTimeMillis()
                                                )
                                            }
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.White,
                                            checkedTrackColor = IosPalette.Green
                                        )
                                    )
                                    IconButton(onClick = {
                                        scope.launch { container.database.sourcePolicyDao().deleteById(rule.id) }
                                    }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "删除", tint = IosPalette.Red)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun strategyColor(strategy: String): Color = when (strategy) {
    "ALWAYS_WAKE" -> IosPalette.Red
    "HIGH_ATTENTION" -> IosPalette.Amber
    "SMART" -> IosPalette.AccentBlue
    "LOW_ATTENTION" -> IosPalette.IceBlue
    "NEVER_WAKE" -> IosPalette.LabelSecondary
    else -> IosPalette.Green
}
