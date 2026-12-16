package com.letmesleep.app.feature.report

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.RestSessionEntity
import com.letmesleep.app.data.feedback.WakeFeedbackType
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.analysis.AiQualityDashboardCalculator
import com.letmesleep.app.domain.analysis.AiQualityDashboardSnapshot
import com.letmesleep.app.domain.analysis.GuardHealthReport
import com.letmesleep.app.domain.analysis.GuardHealthReportBuilder
import com.letmesleep.app.ui.components.IosCard
import com.letmesleep.app.ui.components.IosActionRow
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSegmentedControl
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.IosSheetHeader
import com.letmesleep.app.ui.components.IosStatusPill
import com.letmesleep.app.ui.components.IosSubpageScaffold
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class EvidencePreviewItem(
    val senderLabel: String,
    val content: String,
    val timeLabel: String
)

@Composable
internal fun EvidenceSection(evidenceItems: List<EvidencePreviewItem>) {
    val colors = IosTheme.colors
    IosGroupedSection(header = "关联原始消息 (${evidenceItems.size})") {
        if (evidenceItems.isEmpty()) {
            IosSettingsRow(title = "暂无关联原始消息")
        } else {
            evidenceItems.forEachIndexed { idx, item ->
                if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.senderLabel, style = MaterialTheme.typography.titleSmall, color = colors.labelPrimary)
                        Text(item.timeLabel, style = MaterialTheme.typography.labelSmall, color = colors.labelTertiary)
                    }
                    Text(item.content, style = MaterialTheme.typography.bodyMedium, color = colors.labelSecondary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefingAuditScreen(
    container: AppContainer,
    sessionId: String?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IosTheme.colors
    val sessionsState by produceState<List<RestSessionEntity>?>(initialValue = null, container) {
        container.database.restSessionDao().observeRecentSessions(20).collect { value = it }
    }
    val recentSessions = sessionsState.orEmpty()
    var allowFallbackLatest by rememberSaveable(sessionId) { mutableStateOf(false) }
    val requestedSessionMissing = sessionsState != null &&
        !sessionId.isNullOrBlank() &&
        recentSessions.none { it.id == sessionId }
    val activeDisplaySession = remember(recentSessions, sessionId, allowFallbackLatest, requestedSessionMissing) {
        when {
            !sessionId.isNullOrBlank() -> {
                recentSessions.firstOrNull { it.id == sessionId }
                    ?: if (allowFallbackLatest) recentSessions.firstOrNull() else null
            }
            else -> recentSessions.firstOrNull()
        }
    }
    val targetSessionId = activeDisplaySession?.id

    val sessionMessages by remember(container, targetSessionId) {
        targetSessionId?.let { container.database.notificationDao().observeMessagesForSession(it) } ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val events by remember(container, targetSessionId) {
        targetSessionId?.let { container.database.eventDao().observeEventsForSession(it) } ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val decisions by remember(container, targetSessionId) {
        targetSessionId?.let { container.database.eventDao().observeDecisionsForSession(it) } ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val gaps by remember(container, targetSessionId) {
        targetSessionId?.let { container.database.coverageGapDao().observeForSession(it) } ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val alarmExecutions by remember(container, targetSessionId) {
        targetSessionId?.let { container.database.alarmExecutionDao().observeForSession(it) } ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val activeFollowUps by remember(container) {
        container.database.persistentFollowUpDao().observeActive()
    }.collectAsState(initial = emptyList())

    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val feedbackRecords by container.feedbackRepository.records.collectAsState()
    val queueState by container.messageAnalysisDispatcher.queueState.collectAsState()

    var healthReport by remember { mutableStateOf<GuardHealthReport?>(null) }
    var aiWindowTab by remember { mutableIntStateOf(0) }
    var aiDashboard by remember { mutableStateOf<AiQualityDashboardSnapshot?>(null) }
    var statsSummary by remember { mutableStateOf<Map<String, String>?>(null) }
    var selectedDecision by remember { mutableStateOf<DecisionLogEntity?>(null) }
    var decisionEvidence by remember { mutableStateOf<List<EvidencePreviewItem>>(emptyList()) }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val clockOnlyFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    LaunchedEffect(
        activeDisplaySession,
        sessionMessages,
        events,
        decisions,
        gaps,
        alarmExecutions,
        queueState,
        feedbackRecords,
        activeFollowUps
    ) {
        if (activeDisplaySession == null) {
            healthReport = null
            return@LaunchedEffect
        }
        healthReport = withContext(Dispatchers.IO) {
            GuardHealthReportBuilder.build(
                session = activeDisplaySession,
                capturedMessageCount = sessionMessages.size,
                events = events,
                decisions = decisions,
                gaps = gaps,
                alarmExecutions = alarmExecutions,
                queueSnapshot = queueState,
                feedbackRecords = feedbackRecords,
                pendingFollowUpCount = activeFollowUps.size
            )
        }
    }

    LaunchedEffect(
        aiWindowTab,
        activeDisplaySession,
        feedbackRecords,
        recentSessions,
        settings.aiInputPricePerMillion,
        settings.aiOutputPricePerMillion,
        settings.aiPriceCurrency
    ) {
        withContext(Dispatchers.IO) {
            val since30d = System.currentTimeMillis() - 30L * 24L * 3600_000L
            val sessions30d = container.database.restSessionDao().getSessionsSince(since30d)
            val decs30d = container.database.eventDao().getDecisionsSince(since30d)
            aiDashboard = AiQualityDashboardCalculator.calculate(
                currentSession = activeDisplaySession,
                recentSessions = sessions30d,
                recentDecisions = decs30d,
                inputPricePerMillion = settings.aiInputPricePerMillion,
                outputPricePerMillion = settings.aiOutputPricePerMillion,
                currency = settings.aiPriceCurrency
            )
            val days = if (aiWindowTab == 2) 30 else 7
            val since = System.currentTimeMillis() - days * 24L * 3600_000L
            val sessions = sessions30d.filter { it.startAtMillis >= since }
            val totalMillis = sessions.sumOf {
                val end = it.actualEndAtMillis ?: System.currentTimeMillis()
                (end - it.startAtMillis).coerceAtLeast(0L)
            }
            val msgCount = container.database.notificationDao().countMessagesSince(since)
            val fbRecent = feedbackRecords.filter { it.createdAtMillis >= since }
            statsSummary = mapOf(
                "duration" to UiFormatters.formatDurationChinese(totalMillis),
                "sessions" to "${sessions.size} 次",
                "messages" to "$msgCount 条",
                "feedback" to "准确 ${fbRecent.count { it.feedbackType == WakeFeedbackType.CORRECT_WAKE }} · 误唤醒 ${fbRecent.count { it.feedbackType == WakeFeedbackType.FALSE_WAKE }} · 漏提醒 ${fbRecent.count { it.feedbackType == WakeFeedbackType.MISSED_WAKE }}"
            )
        }
    }

    LaunchedEffect(selectedDecision?.eventId) {
        val eid = selectedDecision?.eventId
        decisionEvidence = if (eid == null) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                container.database.eventDao().getEvidenceMessagesForEvent(eid).map { m ->
                    EvidencePreviewItem(
                        senderLabel = m.senderLabel,
                        content = container.cipher.decrypt(m.contentEncrypted) ?: "(无法解密)",
                        timeLabel = timeFmt.format(Date(m.receivedAtMillis))
                    )
                }
            }
        }
    }

    if (selectedDecision != null) {
        val log = selectedDecision!!
        val parsed = remember(log.id, log.reason) { UiFormatters.parseDecisionParts(log.reason) }
        val summary = remember(log.id, log.action, log.targetWakeAtMillis) {
            UiFormatters.friendlyDecisionSummary(log.action, log.targetWakeAtMillis)
        }
        ModalBottomSheet(
            onDismissRequest = { selectedDecision = null },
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
                IosSheetHeader(
                    title = "决策审计细则",
                    cancelText = "关闭",
                    onCancel = { selectedDecision = null }
                )
                IosCard(cornerRadiusDp = 14) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IosStatusPill(
                            text = UiFormatters.formatWakeAction(log.action),
                            color = if (log.action.contains("WAKE")) colors.orange else colors.accentBlue,
                            icon = Icons.Default.Alarm
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(summary, style = MaterialTheme.typography.titleMedium, color = colors.labelPrimary)
                    }
                }
                IosGroupedSection(header = "1. AI 分析依据") {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = colors.accentBlue, modifier = Modifier.size(18.dp))
                        Text(parsed.aiAnalysis, style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
                    }
                }
                IosGroupedSection(header = "2. 算时过程") {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Default.Schedule, contentDescription = null, tint = colors.orange, modifier = Modifier.size(18.dp))
                        Text(parsed.wakeCalculation, style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
                    }
                }
                IosGroupedSection(header = "3. 命中规则") {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Rule, contentDescription = null, tint = colors.green, modifier = Modifier.size(18.dp))
                        Text(parsed.policyTrace, style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
                    }
                }
                EvidenceSection(evidenceItems = decisionEvidence)
                IosGroupedSection(header = "审计元数据") {
                    IosSettingsRow(title = "使用模型", valueText = log.model)
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "安全校验",
                        valueText = UiFormatters.formatValidationStatus(log.validationStatus),
                        valueColor = if (log.validationStatus == "VALID") colors.green else colors.orange
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(title = "记录时间", valueText = timeFmt.format(Date(log.createdAtMillis)))
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    IosSubpageScaffold(
        title = "值守报告",
        backLabel = "枕边报",
        onBack = onBack,
        modifier = modifier
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (requestedSessionMissing && !allowFallbackLatest) {
                item {
                    IosGroupedSection(header = "未找到目标会话审计") {
                        IosSettingsRow(
                            title = "目标会话不在近期档案中",
                            subtitle = "该休息记录可能已被清理或已超出最近 20 条保留窗口。"
                        )
                        if (recentSessions.isNotEmpty()) {
                            IosInsetDivider(startPaddingDp = 16)
                            IosActionRow(
                                text = "改为查看最近一次会话报告",
                                onClick = { allowFallbackLatest = true }
                            )
                        }
                    }
                }
            }
            healthReport?.let { hr ->
                item {
                    IosGroupedSection(
                        header = "值守健康报告",
                        headerTooltip = hr.zeroGapsDisclaimer,
                        footer = hr.alarmAudioDisclaimer
                    ) {
                        IosSettingsRow(
                            icon = Icons.Default.CheckCircle,
                            iconTint = colors.green,
                            title = "总值守时长",
                            valueText = UiFormatters.formatDurationChinese(hr.totalGuardDurationMillis)
                        )
                        IosInsetDivider()
                        IosSettingsRow(title = "采集消息 / 队列积压", valueText = "${hr.capturedMessageCount} / ${hr.taskBacklogCount}")
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "分析成功 / 失败", valueText = "${hr.analysisSuccessCount} / ${hr.analysisFailureCount}")
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "AI 调用 / 本地降级", valueText = "${hr.aiModelCallCount} / ${hr.localFallbackCount}")
                        IosInsetDivider(startPaddingDp = 16)
                        val delayStr = if (hr.avgAlarmDelayMillis != null) "均${hr.avgAlarmDelayMillis}ms · 峰${hr.maxAlarmDelayMillis}ms" else "无"
                        IosSettingsRow(title = "有效唤醒 / 闹钟延迟", valueText = "${hr.effectiveWakeCount} 次 ($delayStr)")
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "反馈 误唤醒 / 漏提醒", valueText = "${hr.confirmedFalseWakeCount} / ${hr.confirmedMissedWakeCount}")
                    }
                }
            }

            item {
                IosGroupedSection(
                    header = "AI 质量与成本",
                    headerTooltip = "Token 仅在模型接口返回真实用量时统计；费用仅在设置中填写单价后估算。"
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        IosSegmentedControl(
                            options = listOf("本次", "近 7 天", "近 30 天"),
                            selectedIndex = aiWindowTab,
                            onSelect = { aiWindowTab = it }
                        )
                    }
                    val activeWin = when (aiWindowTab) {
                        0 -> aiDashboard?.currentSession ?: aiDashboard?.last7Days
                        1 -> aiDashboard?.last7Days
                        else -> aiDashboard?.last30Days
                    }
                    activeWin?.let { m ->
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "调用次数 / 成功率", valueText = "${m.totalCalls} 次 · ${m.successRatePercent?.let { "$it%" } ?: "未知"}")
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "超时 / 429 / 结构异常", valueText = "${m.timeoutCount} / ${m.rateLimit429Count} / ${m.structuredFailureCount}")
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(
                            title = "平均 / P95 延迟",
                            valueText = "${m.avgLatencyMillis?.let { "${it}ms" } ?: "未知"} / ${m.p95LatencyMillis?.let { "${it}ms" } ?: "未知"}"
                        )
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "重试 / 降级", valueText = "${m.retryCount} / ${m.fallbackCount} 次")
                        IosInsetDivider(startPaddingDp = 16)
                        val tokenText = if (m.totalTokens != null) {
                            "入 ${m.promptTokens ?: "?"} · 出 ${m.completionTokens ?: "?"} · 共 ${m.totalTokens}"
                        } else "未知"
                        IosSettingsRow(title = "Token 用量", valueText = tokenText)
                        m.estimatedCost?.let { cost ->
                            IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = "估算费用",
                                valueText = String.format(Locale.US, "%.4f %s", cost, m.costCurrency),
                                valueColor = colors.orange
                            )
                        }
                    }
                    statsSummary?.let { st ->
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "周期汇总 (${st["sessions"]})", valueText = "${st["duration"]} · ${st["messages"]}")
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "反馈统计", valueText = st["feedback"].orEmpty(), valueColor = colors.accentBlue)
                    }
                }
            }

            if (alarmExecutions.isNotEmpty()) {
                item {
                    IosGroupedSection(
                        header = "闹钟执行流水 (${alarmExecutions.size})",
                        headerTooltip = "严格区分已注册、系统触发、音频播放与用户确认；无记录字段显示未知。"
                    ) {
                        alarmExecutions.take(20).forEachIndexed { idx, rec ->
                            if (idx > 0) IosInsetDivider()
                            val statusLabel = when (rec.status) {
                                "REGISTERED" -> "已注册"
                                "SYSTEM_TRIGGERED" -> "系统触发"
                                "AUDIO_PLAYED" -> "音频已播"
                                "USER_ACKNOWLEDGED" -> "已确认听到"
                                "CANCELLED" -> "已取消"
                                "EXPIRED" -> "已过期"
                                "FAILED" -> "失败"
                                "IGNORED_STALE" -> "过期忽略"
                                else -> "未知"
                            }
                            val delayLabel = rec.actualDelayMillis?.let { "${it / 1000.0}s" } ?: "未知"
                            val screenLabel = when (rec.screenStateAtTrigger) {
                                "INTERACTIVE" -> "亮屏"
                                "NON_INTERACTIVE" -> "熄屏"
                                else -> "未知"
                            }
                            val sub = buildString {
                                append("${rec.planType} · ${clockOnlyFmt.format(Date(rec.targetAtMillis))} · 延迟$delayLabel · $screenLabel")
                                rec.audioFailureReason?.let { append(" · 音频异常:$it") }
                                rec.terminationReason?.let { append(" · $it") }
                            }
                            IosSettingsRow(
                                icon = Icons.Default.Alarm,
                                iconTint = when (rec.status) {
                                    "USER_ACKNOWLEDGED", "AUDIO_PLAYED" -> colors.green
                                    "FAILED" -> colors.red
                                    else -> colors.orange
                                },
                                title = "$statusLabel (rev ${rec.revision})",
                                subtitle = sub,
                                valueText = timeFmt.format(Date(rec.updatedAtMillis))
                            )
                        }
                    }
                }
            }

            if (decisions.isNotEmpty()) {
                item {
                    IosGroupedSection(header = "决策流水 (${decisions.size})") {
                        decisions.take(25).forEachIndexed { idx, log ->
                            if (idx > 0) IosInsetDivider()
                            val parsed = remember(log.id, log.reason) { UiFormatters.parseDecisionParts(log.reason) }
                            val actionTitle = buildString {
                                append(UiFormatters.formatWakeAction(log.action))
                                if (log.targetWakeAtMillis != null && log.action.contains("WAKE")) {
                                    append(" · ")
                                    append(clockOnlyFmt.format(Date(log.targetWakeAtMillis)))
                                }
                            }
                            IosSettingsRow(
                                icon = Icons.Default.Alarm,
                                iconTint = if (log.action.contains("WAKE")) colors.orange else colors.accentBlue,
                                title = actionTitle,
                                subtitle = parsed.aiAnalysis,
                                valueText = timeFmt.format(Date(log.createdAtMillis)),
                                showChevron = true,
                                onClick = { selectedDecision = log }
                            )
                        }
                    }
                }
            }
        }
    }
}
