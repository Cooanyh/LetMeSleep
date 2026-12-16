package com.letmesleep.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.HistoricalReplayReport
import com.letmesleep.app.domain.analysis.HistoricalSessionReplayer
import com.letmesleep.app.domain.analysis.ReplaySimulationParams
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.ui.components.IosCard
import com.letmesleep.app.ui.components.IosFilterPill
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosPrimaryButton
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosSwitch
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale

@Composable
fun HistoricalReplaySection(
    container: AppContainer,
    prepMinutes: Int,
    bufferMinutes: Int,
    attentionMinutes: Int
) {
    val colors = IosTheme.colors
    val scope = rememberCoroutineScope()
    var endedSessions by remember { mutableStateOf<List<RestSessionEntity>>(emptyList()) }
    var selectedSessionId by remember { mutableStateOf<String?>(null) }
    var simStrategy by remember { mutableStateOf(PolicyStrategy.SMART) }
    var simSensitivity by remember { mutableStateOf("BALANCED") }
    var allowCloudReanalysis by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf<HistoricalReplayReport?>(null) }

    LaunchedEffect(Unit) {
        endedSessions = withContext(Dispatchers.IO) {
            container.database.restSessionDao().getRecentEndedSessions(15)
        }
        if (selectedSessionId == null) {
            selectedSessionId = endedSessions.firstOrNull()?.id
        }
    }

    val shortFmt = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }
    val clockFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val selectedSession = endedSessions.firstOrNull { it.id == selectedSessionId }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (endedSessions.isEmpty()) {
            IosGroupedSection {
                IosSettingsRow(title = "暂无已结束的休息会话可供回放")
            }
            return@Column
        }

        Text("选择场次", style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(endedSessions, key = { it.id }) { sess ->
                val modeTag = if (sess.mode == "NIGHT") "夜间" else "小憩"
                IosFilterPill(
                    label = "$modeTag · ${shortFmt.format(Date(sess.startAtMillis))}",
                    selected = sess.id == selectedSessionId,
                    accentColor = colors.napTeal,
                    onClick = { selectedSessionId = sess.id }
                )
            }
        }

        Text("模拟策略与灵敏度", style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(PolicyStrategy.SMART, PolicyStrategy.HIGH_ATTENTION, PolicyStrategy.LOW_ATTENTION, PolicyStrategy.NEVER_WAKE)) { st ->
                IosFilterPill(
                    label = UiFormatters.formatPolicyStrategyShort(st.name),
                    selected = simStrategy == st,
                    onClick = { simStrategy = st }
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("BALANCED" to "均衡", "CATCH_UP" to "补觉降噪", "ON_CALL" to "待命保守")) { (key, label) ->
                IosFilterPill(
                    label = label,
                    selected = simSensitivity == key,
                    accentColor = colors.orange,
                    onClick = { simSensitivity = key }
                )
            }
        }

        IosGroupedSection {
            IosSettingsRow(
                title = "允许重新发往云端 AI",
                titleTooltip = "关闭时仅复用历史判定并本地重算时间；开启则会重新上传该会话事件上下文。",
                trailing = {
                    IosSwitch(
                        checked = allowCloudReanalysis,
                        onCheckedChange = { allowCloudReanalysis = it },
                        checkedColor = colors.orange
                    )
                }
            )
        }

        IosPrimaryButton(
            text = if (running) "隔离环境回放中..." else "运行历史回放（不响铃）",
            icon = Icons.Default.PlayArrow,
            enabled = !running && selectedSession != null,
            onClick = {
                val sess = selectedSession ?: return@IosPrimaryButton
                scope.launch {
                    running = true
                    report = withContext(Dispatchers.IO) {
                        val currentSettings = container.settingsRepository.settings.first()
                        val events = container.database.eventDao().getEventsForSessionSync(sess.id)
                        val decisions = container.database.eventDao().getDecisionsForSessionSync(sess.id)
                        val zone = ZoneId.systemDefault()
                        val evidenceMap = events.associate { ev ->
                            val msgs = container.database.eventDao().getEvidenceMessagesForEvent(ev.id)
                            ev.id to msgs.map { m ->
                                ContextMessageSnippet(
                                    messageId = m.id,
                                    senderLabel = m.senderLabel,
                                    content = container.cipher.decrypt(m.contentEncrypted).orEmpty(),
                                    receivedAtIso = OffsetDateTime.ofInstant(Instant.ofEpochMilli(m.receivedAtMillis), zone).toString()
                                )
                            }
                        }
                        HistoricalSessionReplayer.replay(
                            session = sess,
                            events = events,
                            decisions = decisions,
                            evidenceByEventId = evidenceMap,
                            params = ReplaySimulationParams(
                                strategy = simStrategy,
                                sensitivityPreset = simSensitivity,
                                preparationMinutes = prepMinutes,
                                safetyBufferMinutes = bufferMinutes,
                                attentionWindowMinutes = attentionMinutes,
                                allowCloudReanalysis = allowCloudReanalysis,
                                blockedConversationIds = currentSettings.aiBlockedConversationIds
                            ),
                            aiProvider = if (allowCloudReanalysis) container.aiProvider else null,
                            zoneId = zone
                        )
                    }
                    running = false
                }
            }
        )

        report?.let { rep ->
            if (!rep.sufficientData) {
                Text(
                    text = rep.insufficientReason ?: "历史数据不足，无法模拟",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.orange
                )
            } else {
                IosCard(cornerRadiusDp = 14) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "理论可安全延睡：${rep.totalTheoreticalSleepGainMinutes} 分钟",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.green
                        )
                        Text(
                            text = "不晚于最晚安全时间的前提下估算 · 回放 ${rep.items.size} 项事件",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.labelSecondary
                        )
                    }
                }
                rep.items.forEach { item ->
                    IosCard(cornerRadiusDp = 14) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, color = colors.labelPrimary)
                            val histTime = item.historicalTargetWakeAtMillis?.let { clockFmt.format(Date(it)) } ?: "无"
                            val simTime = item.simulatedTargetWakeAtMillis?.let { clockFmt.format(Date(it)) } ?: "无"
                            Text(
                                text = "历史：${UiFormatters.formatWakeAction(item.historicalAction)} ($histTime) → 模拟：${UiFormatters.formatWakeAction(item.simulatedAction.name)} ($simTime)",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.accentBlue
                            )
                            item.wakeDiffMinutes?.let { diff ->
                                Text(
                                    text = "时间差：${if (diff >= 0) "+$diff" else "$diff"} 分钟（可延睡 ${item.theoreticalSleepGainMinutes} 分钟）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.theoreticalSleepGainMinutes > 0) colors.green else colors.labelSecondary
                                )
                            }
                            Text("原因：${item.whyChanged}", style = MaterialTheme.typography.bodySmall, color = colors.labelSecondary)
                            if (item.escalationEvidence.isNotEmpty()) {
                                Text(
                                    text = "线索：${item.escalationEvidence.joinToString(" | ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.labelTertiary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
