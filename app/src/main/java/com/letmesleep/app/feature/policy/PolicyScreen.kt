package com.letmesleep.app.feature.policy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.letmesleep.app.data.db.SourcePolicyEntity
import com.letmesleep.app.domain.model.IdentityConfidence
import com.letmesleep.app.domain.model.SourceApp
import com.letmesleep.app.domain.policy.MessageSource
import com.letmesleep.app.domain.policy.PolicyModeScope
import com.letmesleep.app.domain.policy.PolicyScopeType
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.domain.policy.SourcePolicyRule
import com.letmesleep.app.ui.components.GlassCard
import com.letmesleep.app.ui.components.PillTone
import com.letmesleep.app.ui.components.SectionHeader
import com.letmesleep.app.ui.components.StatusPill
import com.letmesleep.app.ui.theme.LetMeSleepPalette
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun PolicyScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val policies by container.database.sourcePolicyDao().observeAll().collectAsState(initial = emptyList())
    val conversations by container.database.notificationDao().observeConversations().collectAsState(initial = emptyList())

    var selectedScopeType by remember { mutableStateOf(PolicyScopeType.APP) }
    var selectedScopeId by remember { mutableStateOf(SourceApp.WECHAT.name) }
    var selectedMode by remember { mutableStateOf(PolicyModeScope.ALL) }
    var selectedStrategy by remember { mutableStateOf(PolicyStrategy.SMART) }
    var previewMode by remember { mutableStateOf(RestMode.NIGHT) }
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

    val saveRuleAction = {
        scope.launch {
            container.database.sourcePolicyDao().upsert(
                SourcePolicyEntity(
                    id = UUID.randomUUID().toString(),
                    scopeType = selectedScopeType.name,
                    scopeId = selectedScopeId,
                    mode = selectedMode.name,
                    strategy = selectedStrategy.name,
                    enabled = true,
                    updatedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    if (showNeverWakeWarning) {
        AlertDialog(
            onDismissRequest = { showNeverWakeWarning = false },
            title = { Text("确认设置 NEVER_WAKE（硬静默）？") },
            text = {
                Text("NEVER_WAKE 会硬静默匹配来源的所有消息，仅记入休息摘要，存在漏报紧急事项的风险。身份未知的发信人不会被允许命中个人级 NEVER_WAKE。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNeverWakeWarning = false
                        saveRuleAction()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LetMeSleepPalette.CoralError)
                ) {
                    Text("确认保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNeverWakeWarning = false }) { Text("取消") }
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
                title = "来源规则与继承",
                subtitle = "发信人 → 会话 → 已确认联系人 → 应用 → 全局"
            )
        }

        item {
            GlassCard {
                Text("新增或覆盖规则", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))

                Text("1. 作用域层级", style = MaterialTheme.typography.labelMedium, color = LetMeSleepPalette.TextSecondary)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        PolicyScopeType.GLOBAL to "全局",
                        PolicyScopeType.APP to "应用",
                        PolicyScopeType.CONVERSATION to "会话"
                    ).forEach { (type, label) ->
                        FilterChip(
                            selected = selectedScopeType == type,
                            onClick = {
                                selectedScopeType = type
                                selectedScopeId = when (type) {
                                    PolicyScopeType.GLOBAL -> "global"
                                    PolicyScopeType.APP -> SourceApp.WECHAT.name
                                    PolicyScopeType.CONVERSATION -> conversations.firstOrNull()?.id ?: ""
                                    else -> ""
                                }
                            },
                            label = { Text(label) },
                            modifier = Modifier.weight(1f),
                            colors = policyChipColors()
                        )
                    }
                }

                if (selectedScopeType == PolicyScopeType.APP) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(SourceApp.WECHAT, SourceApp.QQ).forEach { app ->
                            FilterChip(
                                selected = selectedScopeId == app.name,
                                onClick = { selectedScopeId = app.name },
                                label = { Text(app.displayName) },
                                colors = policyChipColors()
                            )
                        }
                    }
                } else if (selectedScopeType == PolicyScopeType.CONVERSATION) {
                    if (conversations.isEmpty()) {
                        Text(
                            "暂无已捕获会话，请先在「消息」页采集微信/QQ通知。",
                            style = MaterialTheme.typography.bodySmall,
                            color = LetMeSleepPalette.WarningAmber
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            conversations.take(5).forEach { conv ->
                                FilterChip(
                                    selected = selectedScopeId == conv.id,
                                    onClick = { selectedScopeId = conv.id },
                                    label = { Text("${conv.app}: ${conv.displayName}") },
                                    colors = policyChipColors()
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("2. 适用休息模式", style = MaterialTheme.typography.labelMedium, color = LetMeSleepPalette.TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PolicyModeScope.entries.forEach { m ->
                        FilterChip(
                            selected = selectedMode == m,
                            onClick = { selectedMode = m },
                            label = { Text(when (m) {
                                PolicyModeScope.ALL -> "全部"
                                PolicyModeScope.NIGHT -> "夜间"
                                PolicyModeScope.NAP -> "小憩"
                            }) },
                            modifier = Modifier.weight(1f),
                            colors = policyChipColors()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text("3. 决策策略", style = MaterialTheme.typography.labelMedium, color = LetMeSleepPalette.TextSecondary)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PolicyStrategy.entries.chunked(2).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            row.forEach { st ->
                                FilterChip(
                                    selected = selectedStrategy == st,
                                    onClick = { selectedStrategy = st },
                                    label = { Text(strategyLabel(st)) },
                                    modifier = Modifier.weight(1f),
                                    colors = policyChipColors()
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    enabled = selectedScopeId.isNotBlank(),
                    onClick = {
                        if (selectedStrategy == PolicyStrategy.NEVER_WAKE) {
                            showNeverWakeWarning = true
                        } else {
                            saveRuleAction()
                        }
                    },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LetMeSleepPalette.MoonlightGold,
                        contentColor = Color(0xFF1A1407)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("保存规则")
                }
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
                        Icon(Icons.Default.AccountTree, contentDescription = null, tint = LetMeSleepPalette.DawnTeal)
                        Text("最终命中预览", style = MaterialTheme.typography.titleMedium)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RestMode.entries.forEach { rm ->
                            FilterChip(
                                selected = previewMode == rm,
                                onClick = { previewMode = rm },
                                label = { Text(if (rm == RestMode.NIGHT) "夜间" else "小憩") },
                                colors = policyChipColors()
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                val previewTargets = if (conversations.isEmpty()) {
                    listOf(
                        "微信示例会话" to MessageSource(SourceApp.WECHAT, "sample_wc", null, IdentityConfidence.UNKNOWN, false),
                        "QQ示例会话" to MessageSource(SourceApp.QQ, "sample_qq", null, IdentityConfidence.UNKNOWN, false)
                    )
                } else {
                    conversations.take(4).map { conv ->
                        "${conv.app} · ${conv.displayName}" to MessageSource(
                            app = runCatching { SourceApp.valueOf(conv.app) }.getOrDefault(SourceApp.OTHER),
                            conversationId = conv.id,
                            senderId = null,
                            senderConfidence = IdentityConfidence.UNKNOWN,
                            senderUserConfirmed = false
                        )
                    }
                }

                previewTargets.forEach { (label, source) ->
                    val resolved = container.policyResolver.resolve(source, previewMode, domainRules)
                    Text(
                        text = "$label → ${strategyLabel(resolved.strategy)}",
                        style = MaterialTheme.typography.titleSmall,
                        color = LetMeSleepPalette.MoonlightGold
                    )
                    Text(
                        text = resolved.trace.lastOrNull().orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = LetMeSleepPalette.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }

        item {
            Text(
                text = "已保存规则 (${policies.size})",
                style = MaterialTheme.typography.titleMedium,
                color = LetMeSleepPalette.TextPrimary
            )
        }

        items(policies, key = { it.id }) { rule ->
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${rule.scopeType}[${rule.scopeId}]",
                            style = MaterialTheme.typography.titleSmall,
                            color = LetMeSleepPalette.TextPrimary
                        )
                        StatusPill(
                            text = "${rule.mode} · ${rule.strategy}",
                            icon = Icons.Default.Shield,
                            tone = if (rule.strategy == "NEVER_WAKE") PillTone.ERROR else PillTone.INFO
                        )
                    }
                    IconButton(onClick = {
                        scope.launch { container.database.sourcePolicyDao().deleteById(rule.id) }
                    }) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "删除规则",
                            tint = LetMeSleepPalette.CoralError
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun policyChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = LetMeSleepPalette.MoonlightGoldSoft,
    selectedLabelColor = LetMeSleepPalette.MoonlightGold,
    containerColor = LetMeSleepPalette.DeepSky.copy(alpha = 0.6f),
    labelColor = LetMeSleepPalette.TextSecondary
)

private fun strategyLabel(strategy: PolicyStrategy): String = when (strategy) {
    PolicyStrategy.ALWAYS_WAKE -> "ALWAYS_WAKE 必醒"
    PolicyStrategy.HIGH_ATTENTION -> "HIGH 高关注"
    PolicyStrategy.SMART -> "SMART 智能"
    PolicyStrategy.LOW_ATTENTION -> "LOW 低打扰"
    PolicyStrategy.NEVER_WAKE -> "NEVER 硬静默"
}
