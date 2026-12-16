package com.letmesleep.app.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.domain.analysis.ContextMessageSnippet
import com.letmesleep.app.domain.analysis.HistoricalReplayReport
import com.letmesleep.app.domain.analysis.HistoricalSessionReplayer
import com.letmesleep.app.domain.analysis.ReplaySimulationParams
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.NocturneQuickChip
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.Dispatchers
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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (endedSessions.isEmpty()) {
            Text(
                text = "暂无已结束的休息会话可供回放",
                style = MaterialTheme.typography.bodySmall,
                color = IosPalette.LabelSecondary
            )
            return@Column
        }

        Text("选择已结束休息会话", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(endedSessions, key = { it.id }) { sess ->
                val modeTag = if (sess.mode == "NIGHT") "夜间" else "小憩"
                NocturneQuickChip(
                    label = "$modeTag · ${shortFmt.format(Date(sess.startAtMillis))}",
                    selected = sess.id == selectedSessionId,
                    accentColor = IosPalette.IceBlue,
                    onClick = { selectedSessionId = sess.id }
                )
            }
        }

        Text("模拟策略与灵敏度", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(PolicyStrategy.SMART, PolicyStrategy.HIGH_ATTENTION, PolicyStrategy.LOW_ATTENTION, PolicyStrategy.NEVER_WAKE)) { st ->
                NocturneQuickChip(
                    label = UiFormatters.formatPolicyStrategyShort(st.name),
                    selected = simStrategy == st,
                    accentColor = IosPalette.AccentBlue,
                    onClick = { simStrategy = st }
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("BALANCED" to "均衡", "CATCH_UP" to "补觉降噪", "ON_CALL" to "待命保守")) { (key, label) ->
                NocturneQuickChip(
                    label = label,
                    selected = simSensitivity == key,
                    accentColor = IosPalette.Amber,
                    onClick = { simSensitivity = key }
                )
            }
        }

        IosSettingsRow(
            title = "允许重新发送给云端 AI",
            subtitle = if (allowCloudReanalysis) "将上传本次历史事件上下文至已配置的云端接口" else "默认关闭：仅复用历史判定并本地重算时间",
            trailing = {
                Switch(
                    checked = allowCloudReanalysis,
                    onCheckedChange = { allowCloudReanalysis = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = IosPalette.Amber)
                )
            }
        )

        Button(
            enabled = !running && selectedSession != null,
            onClick = {
                val sess = selectedSession ?: return@Button
                scope.launch {
                    running = true
                    report = withContext(Dispatchers.IO) {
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
                                allowCloudReanalysis = allowCloudReanalysis
                            ),
                            aiProvider = if (allowCloudReanalysis) container.aiProvider else null,
                            zoneId = zone
                        )
                    }
                    running = false
                }
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null)
            Text(if (running) "正在隔离环境回放..." else "运行历史会话回放（不触发真闹钟）")
        }

        report?.let { rep ->
            if (!rep.sufficientData) {
                Text(
                    text = rep.insufficientReason ?: "历史数据不足，无法模拟",
                    style = MaterialTheme.typography.bodySmall,
                    color = IosPalette.Amber
                )
            } else {
                NocturneGlassCard(cornerRadiusDp = 12) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "理论可安全延长睡眠：${rep.totalTheoreticalSleepGainMinutes} 分钟",
                            style = MaterialTheme.typography.titleSmall,
                            color = IosPalette.Green
                        )
                        Text(
                            text = "不晚于最晚安全时间的前提下估算；共回放 ${rep.items.size} 项事件。",
                            style = MaterialTheme.typography.labelSmall,
                            color = IosPalette.LabelSecondary
                        )
                    }
                }
                rep.items.forEach { item ->
                    NocturneGlassCard(cornerRadiusDp = 14) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, color = IosPalette.LabelPrimary)
                            val histTime = item.historicalTargetWakeAtMillis?.let { clockFmt.format(Date(it)) } ?: "无"
                            val simTime = item.simulatedTargetWakeAtMillis?.let { clockFmt.format(Date(it)) } ?: "无"
                            Text(
                                text = "历史：${UiFormatters.formatWakeAction(item.historicalAction)} ($histTime) → 模拟：${UiFormatters.formatWakeAction(item.simulatedAction.name)} ($simTime)",
                                style = MaterialTheme.typography.bodySmall,
                                color = IosPalette.IceBlue
                            )
                            item.wakeDiffMinutes?.let { diff ->
                                Text(
                                    text = "唤醒时间差异：${if (diff >= 0) "+$diff" else "$diff"} 分钟（可延长 ${item.theoreticalSleepGainMinutes} 分钟）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.theoreticalSleepGainMinutes > 0) IosPalette.Green else IosPalette.LabelSecondary
                                )
                            }
                            Text("原因：${item.whyChanged}", style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
                            if (item.escalationEvidence.isNotEmpty()) {
                                Text(
                                    text = "证据线索：${item.escalationEvidence.joinToString(" | ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IosPalette.LabelTertiary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
