package com.letmesleep.app.feature.policy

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
            title = { Text("确认设置 NEVER_WAKE？") },
            text = {
                Text("NEVER_WAKE 会硬静默匹配来源的所有消息，仅记入休息摘要，存在漏报紧急事项的风险。身份未知的发信人不会被允许命中个人级 NEVER_WAKE。")
            },
            confirmButton = {
                Button(onClick = {
                    showNeverWakeWarning = false
                    saveRuleAction()
                }) {
                    Text("确认保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNeverWakeWarning = false }) {
                    Text("取消")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("来源规则与继承预览", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = "优先级：会话内发信人 → 会话 → 已确认联系人 → 应用 → 全局（同层模式专属规则优先于 ALL）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
                    Text("新增或覆盖规则", style = MaterialTheme.typography.titleMedium)

                    Text("1. 层级", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                label = { Text(label) }
                            )
                        }
                    }

                    if (selectedScopeType == PolicyScopeType.APP) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(SourceApp.WECHAT, SourceApp.QQ).forEach { app ->
                                FilterChip(
                                    selected = selectedScopeId == app.name,
                                    onClick = { selectedScopeId = app.name },
                                    label = { Text(app.displayName) }
                                )
                            }
                        }
                    } else if (selectedScopeType == PolicyScopeType.CONVERSATION) {
                        if (conversations.isEmpty()) {
                            Text(
                                "暂无已捕获会话，请先采集微信/QQ通知。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                conversations.take(5).forEach { conv ->
                                    FilterChip(
                                        selected = selectedScopeId == conv.id,
                                        onClick = { selectedScopeId = conv.id },
                                        label = { Text("${conv.app}: ${conv.displayName}") }
                                    )
                                }
                            }
                        }
                    }

                    Text("2. 适用模式", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PolicyModeScope.entries.forEach { m ->
                            FilterChip(
                                selected = selectedMode == m,
                                onClick = { selectedMode = m },
                                label = { Text(m.name) }
                            )
                        }
                    }

                    Text("3. 策略", style = MaterialTheme.typography.labelMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PolicyStrategy.entries.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { st ->
                                    FilterChip(
                                        selected = selectedStrategy == st,
                                        onClick = { selectedStrategy = st },
                                        label = { Text(st.name) }
                                    )
                                }
                            }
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
                        }
                    ) {
                        Text("保存规则")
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("继承命中预览", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RestMode.entries.forEach { rm ->
                                FilterChip(
                                    selected = previewMode == rm,
                                    onClick = { previewMode = rm },
                                    label = { Text(if (rm == RestMode.NIGHT) "夜间" else "小憩") }
                                )
                            }
                        }
                    }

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
                            text = "$label → ${resolved.strategy.name}",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = resolved.trace.lastOrNull().orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }
            }
        }

        item {
            Text("已保存规则 (${policies.size})", style = MaterialTheme.typography.titleMedium)
        }

        items(policies, key = { it.id }) { rule ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${rule.scopeType}[${rule.scopeId}] · ${rule.mode}", style = MaterialTheme.typography.titleSmall)
                        Text("策略: ${rule.strategy}", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = {
                        scope.launch { container.database.sourcePolicyDao().deleteById(rule.id) }
                    }) {
                        Text("删除")
                    }
                }
            }
        }
    }
}
