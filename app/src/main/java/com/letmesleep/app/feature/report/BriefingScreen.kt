package com.letmesleep.app.feature.report

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.CoverageGapEntity
import com.letmesleep.app.data.db.DecisionLogEntity
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.db.SourcePolicyEntity
import com.letmesleep.app.data.feedback.FeedbackReasonCode
import com.letmesleep.app.data.feedback.FeedbackSuggestionActionLog
import com.letmesleep.app.data.feedback.SuggestionDecisionState
import com.letmesleep.app.data.feedback.WakeFeedbackType
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.analysis.AiQualityDashboardCalculator
import com.letmesleep.app.domain.analysis.AiQualityDashboardSnapshot
import com.letmesleep.app.domain.analysis.GuardHealthReport
import com.letmesleep.app.domain.analysis.GuardHealthReportBuilder
import com.letmesleep.app.domain.policy.FeedbackRuleSuggestionEngine
import com.letmesleep.app.domain.policy.PolicyModeScope
import com.letmesleep.app.domain.policy.PolicyScopeType
import com.letmesleep.app.domain.policy.PolicyStrategy
import com.letmesleep.app.domain.policy.RuleSuggestionKind
import kotlinx.coroutines.launch
import java.util.UUID
import com.letmesleep.app.ui.components.AnimatedIntCounter
import com.letmesleep.app.ui.components.CompactStatusBadge
import com.letmesleep.app.ui.components.IosGroupedSection
import com.letmesleep.app.ui.components.IosInsetDivider
import com.letmesleep.app.ui.components.IosSettingsRow
import com.letmesleep.app.ui.components.NocturneGlassCard
import com.letmesleep.app.ui.components.NocturneQuickChip
import com.letmesleep.app.ui.components.RotatingChevron
import com.letmesleep.app.ui.components.UiFormatters
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class EvidencePreviewItem(
    val senderLabel: String,
    val content: String,
    val timeLabel: String
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BriefingScreen(
    container: AppContainer,
    modifier: Modifier = Modifier
) {
    val recentSessions by remember(container) {
        container.database.restSessionDao().observeRecentSessions(20)
    }.collectAsState(initial = emptyList())

    var selectedSessionId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(recentSessions) {
        if (selectedSessionId == null || recentSessions.none { it.id == selectedSessionId }) {
            selectedSessionId = recentSessions.firstOrNull()?.id
        }
    }

    val activeDisplaySession = remember(recentSessions, selectedSessionId) {
        recentSessions.firstOrNull { it.id == selectedSessionId } ?: recentSessions.firstOrNull()
    }
    val activeSessionId = activeDisplaySession?.id

    val sessionMessages by remember(container, activeSessionId) {
        activeSessionId?.let { container.database.notificationDao().observeMessagesForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val events by remember(container, activeSessionId) {
        activeSessionId?.let { container.database.eventDao().observeEventsForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val decisions by remember(container, activeSessionId) {
        activeSessionId?.let { container.database.eventDao().observeDecisionsForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val gaps by remember(container, activeSessionId) {
        activeSessionId?.let { container.database.coverageGapDao().observeForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val alarmExecutions by remember(container, activeSessionId) {
        activeSessionId?.let { container.database.alarmExecutionDao().observeForSession(it) }
            ?: flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val watchIntentMatches = remember(events) {
        events.filter { it.matchedWatchIntent }
    }

    val latestDecisionByEvent = remember(decisions) {
        decisions.groupBy { it.eventId }.mapValues { (_, list) -> list.first() }
    }

    val actionableEvents = remember(events, latestDecisionByEvent) {
        events.filter { ev ->
            val dec = latestDecisionByEvent[ev.id]
            ev.requiresUser == "YES" ||
                ev.risk in setOf("CRITICAL", "HIGH", "MEDIUM") ||
                (dec != null && dec.action.contains("WAKE") && !dec.action.contains("IGNORE"))
        }
    }
    val mutedEvents = remember(events, actionableEvents) {
        val actionIds = actionableEvents.map { it.id }.toSet()
        events.filter { it.id !in actionIds }
    }
    val wakeTriggeredCount = remember(decisions) {
        decisions.count { it.action == "WAKE_IMMEDIATE" || it.action == "SCHEDULE_WAKE" }
    }

    var selectedEvent by remember { mutableStateOf<EventEntity?>(null) }
    var selectedDecision by remember { mutableStateOf<DecisionLogEntity?>(null) }
    var selectedGap by remember { mutableStateOf<CoverageGapEntity?>(null) }
    var expandDecisionLogs by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val feedbackRecords by container.feedbackRepository.records.collectAsState()
    val suggestionLogs by container.feedbackRepository.suggestionLogs.collectAsState()
    val allPolicies by remember(container) { container.database.sourcePolicyDao().observeAll() }.collectAsState(initial = emptyList())
    val conversations by remember(container) { container.database.notificationDao().observeConversations() }.collectAsState(initial = emptyList())
    val activeFollowUps by remember(container) { container.database.persistentFollowUpDao().observeActive() }.collectAsState(initial = emptyList())
    val queueState by container.messageAnalysisDispatcher.queueState.collectAsState()

    var feedbackBanner by remember { mutableStateOf("") }
    var expandHealthReport by remember { mutableStateOf(false) }
    var healthReport by remember { mutableStateOf<GuardHealthReport?>(null) }
    var expandStats by remember { mutableStateOf(false) }
    var aiWindowTab by remember { mutableIntStateOf(0) } // 0=session, 1=7d, 2=30d
    var aiDashboard by remember { mutableStateOf<AiQualityDashboardSnapshot?>(null) }
    var statsSummary by remember { mutableStateOf<Map<String, String>?>(null) }

    val convNameMap = remember(conversations) { conversations.associate { it.id to it.displayName } }
    val convStrategyMap = remember(allPolicies) {
        allPolicies
            .filter { it.enabled && it.scopeType == PolicyScopeType.CONVERSATION.name }
            .mapNotNull { p -> runCatching { p.scopeId to PolicyStrategy.valueOf(p.strategy) }.getOrNull() }
            .toMap()
    }
    val ruleSuggestions = remember(feedbackRecords, suggestionLogs, convNameMap, convStrategyMap) {
        FeedbackRuleSuggestionEngine.generateSuggestions(
            records = feedbackRecords,
            actionLogs = suggestionLogs,
            conversationNames = convNameMap,
            currentConversationStrategies = convStrategyMap
        )
    }

    LaunchedEffect(expandHealthReport, activeDisplaySession, sessionMessages.size, events.size, decisions.size, gaps.size, alarmExecutions.size, feedbackRecords.size, activeFollowUps.size) {
        if (!expandHealthReport || activeDisplaySession == null) return@LaunchedEffect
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

    LaunchedEffect(expandStats, aiWindowTab, activeDisplaySession, feedbackRecords.size, recentSessions.size, settings.aiInputPricePerMillion, settings.aiOutputPricePerMillion) {
        if (!expandStats) return@LaunchedEffect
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
            val decs = decs30d.filter { it.createdAtMillis >= since }
            val wakeCount = decs.count { it.action == "WAKE_IMMEDIATE" || it.action == "SCHEDULE_WAKE" }
            val fbRecent = feedbackRecords.filter { it.createdAtMillis >= since }
            val correctFb = fbRecent.count { it.feedbackType == WakeFeedbackType.CORRECT_WAKE }
            val falseFb = fbRecent.count { it.feedbackType == WakeFeedbackType.FALSE_WAKE }
            val missedFb = fbRecent.count { it.feedbackType == WakeFeedbackType.MISSED_WAKE }

            statsSummary = mapOf(
                "duration" to UiFormatters.formatDurationChinese(totalMillis),
                "sessions" to "${sessions.size} 次",
                "messages" to "$msgCount 条",
                "wakes" to "$wakeCount 次",
                "feedback" to "准确 $correctFb · 误唤醒 $falseFb · 漏提醒(已反馈) $missedFb"
            )
        }
    }

    val activeEvidenceEventId = selectedEvent?.id ?: selectedDecision?.eventId
    var evidenceItems by remember { mutableStateOf<List<EvidencePreviewItem>>(emptyList()) }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val clockOnlyFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val shortChipFmt = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(activeEvidenceEventId) {
        val eid = activeEvidenceEventId
        if (eid == null) {
            evidenceItems = emptyList()
        } else {
            evidenceItems = withContext(Dispatchers.IO) {
                var msgs = container.database.eventDao().getEvidenceMessagesForEvent(eid)
                // Fallback for historical events whose evidence links were cleared by pre-fix REPLACE upserts
                if (msgs.isEmpty()) {
                    val ev = selectedEvent ?: container.database.eventDao().getEventById(eid)
                    if (ev != null) {
                        val sessionStart = activeDisplaySession?.startAtMillis ?: 0L
                        msgs = if (sessionStart > 0L) {
                            container.database.notificationDao()
                                .getRecentMessagesForConversationSince(ev.conversationId, sessionStart)
                                .sortedBy { it.receivedAtMillis }
                        } else {
                            emptyList()
                        }
                        if (msgs.isEmpty()) {
                            msgs = container.database.notificationDao()
                                .getRecentMessagesForConversation(ev.conversationId)
                                .sortedBy { it.receivedAtMillis }
                        }
                    }
                }
                msgs.map { m ->
                    EvidencePreviewItem(
                        senderLabel = m.senderLabel,
                        content = container.cipher.decrypt(m.contentEncrypted) ?: "(无法解密)",
                        timeLabel = timeFmt.format(Date(m.receivedAtMillis))
                    )
                }
            }
        }
    }

    if (selectedEvent != null) {
        val ev = selectedEvent!!
        val latestDecisionForEvent = latestDecisionByEvent[ev.id]
        val completionFriendly = UiFormatters.formatIsoToFriendlyLocal(ev.completionDeadlineAtIso)
        val interventionFriendly = UiFormatters.formatIsoToFriendlyLocal(ev.interventionDeadlineAtIso)

        ModalBottomSheet(
            onDismissRequest = { selectedEvent = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(ev.title, style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompactStatusBadge(
                        text = UiFormatters.formatRiskLabel(ev.risk),
                        icon = Icons.Default.Schedule,
                        color = riskColor(ev.risk)
                    )
                    CompactStatusBadge(
                        text = UiFormatters.formatUrgencyLabel(ev.urgency),
                        icon = Icons.Default.Alarm,
                        color = IosPalette.IceBlue
                    )
                    CompactStatusBadge(
                        text = UiFormatters.formatRequiresUser(ev.requiresUser),
                        icon = Icons.Default.CheckCircle,
                        color = if (ev.requiresUser == "YES") IosPalette.Amber else IosPalette.Green
                    )
                }

                if (latestDecisionForEvent != null) {
                    NocturneGlassCard(cornerRadiusDp = 16) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("最终处理结论", style = MaterialTheme.typography.labelMedium, color = IosPalette.IceBlue)
                            Text(
                                text = UiFormatters.friendlyDecisionSummary(
                                    latestDecisionForEvent.action,
                                    latestDecisionForEvent.targetWakeAtMillis
                                ),
                                style = MaterialTheme.typography.titleSmall,
                                color = IosPalette.LabelPrimary
                            )
                        }
                    }
                }

                if (completionFriendly != null || interventionFriendly != null || ev.estimatedMaxMinutes != null) {
                    IosGroupedSection(header = "时间与耗时评估") {
                        var hasPrev = false
                        if (completionFriendly != null) {
                            IosSettingsRow(
                                title = "任务完成截止",
                                valueText = completionFriendly,
                                valueColor = IosPalette.Amber
                            )
                            hasPrev = true
                        }
                        if (interventionFriendly != null) {
                            if (hasPrev) IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = "最晚介入时间",
                                valueText = interventionFriendly,
                                valueColor = IosPalette.IceBlue
                            )
                            hasPrev = true
                        }
                        ev.estimatedMaxMinutes?.let { mins ->
                            if (hasPrev) IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = "预估处理耗时上限",
                                valueText = "${mins} 分钟"
                            )
                        }
                    }
                }

                IosGroupedSection(header = "AI 分析依据（完整）") {
                    Text(
                        text = UiFormatters.humanizeText(ev.reason).ifBlank { "暂无详细分析依据" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = IosPalette.LabelPrimary,
                        modifier = Modifier.padding(16.dp)
                    )
                }

                EvidenceSection(evidenceItems = evidenceItems)

                if (ev.status !in setOf("CANCELLED", "RESOLVED")) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val convLabel = convNameMap[ev.conversationId] ?: "会话"
                                container.preSleepCheckRepository.promoteEventToFollowUp(ev, convLabel)
                                feedbackBanner = "已加入「持续关注」，后续睡前检查将持续追踪"
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("加入跨天持续关注")
                    }
                }

                val existingRecord = feedbackRecords.firstOrNull { it.eventId == ev.id }
                val currentFeedback = existingRecord?.feedbackType
                val currentReasonCode = existingRecord?.reasonCode
                IosGroupedSection(
                    header = "唤醒效果反馈与细化原因",
                    footer = feedbackBanner.ifBlank { null }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            NocturneQuickChip(
                                label = "应该叫醒",
                                selected = currentFeedback == WakeFeedbackType.CORRECT_WAKE,
                                accentColor = IosPalette.Green,
                                onClick = {
                                    container.feedbackRepository.recordFeedback(
                                        eventId = ev.id,
                                        conversationId = ev.conversationId,
                                        type = WakeFeedbackType.CORRECT_WAKE,
                                        eventTitle = ev.title
                                    )
                                    feedbackBanner = "已记录：本次唤醒准确"
                                }
                            )
                            NocturneQuickChip(
                                label = "不该叫醒",
                                selected = currentFeedback == WakeFeedbackType.FALSE_WAKE,
                                accentColor = IosPalette.Red,
                                onClick = {
                                    container.feedbackRepository.recordFeedback(
                                        eventId = ev.id,
                                        conversationId = ev.conversationId,
                                        type = WakeFeedbackType.FALSE_WAKE,
                                        reasonCode = currentReasonCode ?: FeedbackReasonCode.OTHER,
                                        eventTitle = ev.title
                                    )
                                    feedbackBanner = "请选择下方具体原因，帮助后续优化"
                                }
                            )
                            NocturneQuickChip(
                                label = "昨晚漏提醒",
                                selected = currentFeedback == WakeFeedbackType.MISSED_WAKE,
                                accentColor = IosPalette.Amber,
                                onClick = {
                                    container.feedbackRepository.recordFeedback(
                                        eventId = ev.id,
                                        conversationId = ev.conversationId,
                                        type = WakeFeedbackType.MISSED_WAKE,
                                        reasonCode = FeedbackReasonCode.SHOULD_HAVE_REMINDED,
                                        eventTitle = ev.title
                                    )
                                    feedbackBanner = "已记录漏提醒样本"
                                }
                            )
                        }
                        if (currentFeedback == WakeFeedbackType.FALSE_WAKE || currentFeedback == WakeFeedbackType.MISSED_WAKE) {
                            Text("细化反馈原因", style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
                            val reasonList = if (currentFeedback == WakeFeedbackType.MISSED_WAKE) {
                                listOf(FeedbackReasonCode.SHOULD_HAVE_REMINDED, FeedbackReasonCode.WRONG_TIME, FeedbackReasonCode.OTHER)
                            } else {
                                FeedbackReasonCode.entries.filter { it != FeedbackReasonCode.SHOULD_HAVE_REMINDED }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                reasonList.forEach { code ->
                                    NocturneQuickChip(
                                        label = code.label,
                                        selected = currentReasonCode == code,
                                        accentColor = IosPalette.IceBlue,
                                        onClick = {
                                            container.feedbackRepository.recordFeedback(
                                                eventId = ev.id,
                                                conversationId = ev.conversationId,
                                                type = currentFeedback,
                                                reasonCode = code,
                                                eventTitle = ev.title
                                            )
                                            feedbackBanner = "已记录细化原因：${code.label}"
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "最近更新于 ${timeFmt.format(Date(ev.updatedAtMillis))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = IosPalette.LabelTertiary
                )
                Spacer(modifier = Modifier.height(18.dp))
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
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("唤醒决策细则", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                    CompactStatusBadge(
                        text = UiFormatters.formatWakeAction(log.action),
                        icon = Icons.Default.Alarm,
                        color = if (log.action.contains("WAKE")) IosPalette.Amber else IosPalette.IceBlue
                    )
                }

                NocturneGlassCard(cornerRadiusDp = 16) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("一句话结论", style = MaterialTheme.typography.labelMedium, color = IosPalette.IceBlue)
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.titleMedium,
                            color = IosPalette.LabelPrimary
                        )
                    }
                }

                IosGroupedSection(header = "1. AI 为什么这么判断") {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = IosPalette.AccentBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = parsed.aiAnalysis,
                            style = MaterialTheme.typography.bodyMedium,
                            color = IosPalette.LabelPrimary
                        )
                    }
                }

                IosGroupedSection(header = "2. 唤醒时间怎么算出来的") {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = IosPalette.MoonlightGold,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = parsed.wakeCalculation,
                            style = MaterialTheme.typography.bodyMedium,
                            color = IosPalette.LabelPrimary
                        )
                    }
                }

                IosGroupedSection(header = "3. 命中的来源规则") {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Rule,
                            contentDescription = null,
                            tint = IosPalette.Green,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = parsed.policyTrace,
                            style = MaterialTheme.typography.bodyMedium,
                            color = IosPalette.LabelPrimary
                        )
                    }
                }

                EvidenceSection(evidenceItems = evidenceItems)

                IosGroupedSection(header = "审计记录") {
                    IosSettingsRow(title = "使用模型", valueText = log.model)
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(
                        title = "安全校验",
                        valueText = UiFormatters.formatValidationStatus(log.validationStatus),
                        valueColor = if (log.validationStatus == "VALID") IosPalette.Green else IosPalette.Amber
                    )
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(title = "记录时间", valueText = timeFmt.format(Date(log.createdAtMillis)))
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    if (selectedGap != null) {
        val gap = selectedGap!!
        ModalBottomSheet(
            onDismissRequest = { selectedGap = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = IosPalette.DeepNightSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("未覆盖与异常降级详情", style = MaterialTheme.typography.titleMedium, color = IosPalette.LabelPrimary)
                IosGroupedSection(header = "异常说明") {
                    Text(
                        text = gap.cause,
                        style = MaterialTheme.typography.bodyMedium,
                        color = IosPalette.LabelPrimary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                IosGroupedSection(header = "时间与等级") {
                    IosSettingsRow(title = "严重等级", valueText = UiFormatters.formatRiskLabel(gap.severity), valueColor = IosPalette.Red)
                    IosInsetDivider(startPaddingDp = 16)
                    IosSettingsRow(title = "发生时间", valueText = timeFmt.format(Date(gap.startAtMillis)))
                    gap.endAtMillis?.let { end ->
                        IosInsetDivider(startPaddingDp = 16)
                        IosSettingsRow(title = "恢复时间", valueText = timeFmt.format(Date(end)))
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                Text("休息简报", style = MaterialTheme.typography.headlineMedium, color = IosPalette.LabelPrimary)
            }
        }

        if (recentSessions.size > 1) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(recentSessions, key = { it.id }) { session ->
                        val modeStr = if (session.mode == "NIGHT") "夜间" else "小憩"
                        val label = "$modeStr · ${shortChipFmt.format(Date(session.startAtMillis))}"
                        NocturneQuickChip(
                            label = label,
                            selected = activeDisplaySession?.id == session.id,
                            onClick = { selectedSessionId = session.id }
                        )
                    }
                }
            }
        }

        item {
            AnimatedContent(
                targetState = activeDisplaySession,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "briefing_hero_switch"
            ) { session ->
                NocturneGlassCard(cornerRadiusDp = 20) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (session == null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CompactStatusBadge(
                                    text = "尚无记录",
                                    icon = Icons.Default.NightsStay,
                                    color = IosPalette.IceBlue
                                )
                                Text(
                                    text = "在首页开启一次休息后即可查看简报",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IosPalette.LabelSecondary
                                )
                            }
                        } else {
                            val endMs = session.actualEndAtMillis ?: System.currentTimeMillis()
                            val durationText = UiFormatters.formatDurationChinese(endMs - session.startAtMillis)
                            val isHealthy = session.state != "DEGRADED" && session.state != "FAILED"
                            val secretaryHeadline = when {
                                actionableEvents.isNotEmpty() ->
                                    "本次休息有 ${actionableEvents.size} 件需要你关注的事项"
                                sessionMessages.isNotEmpty() ->
                                    "睡得很安稳，已为你安静拦下 ${sessionMessages.size} 条非紧急消息"
                                else ->
                                    "休息期间安稳无扰，未收到需要处理的消息"
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${UiFormatters.formatRestMode(session.mode)} · ${UiFormatters.formatGuardMode(session.guardMode)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = IosPalette.IceBlue
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = secretaryHeadline,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = IosPalette.LabelPrimary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "时长 $durationText · 开始 ${timeFmt.format(Date(session.startAtMillis))}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IosPalette.LabelSecondary
                                    )
                                }
                                CompactStatusBadge(
                                    text = UiFormatters.formatSessionState(session.state),
                                    icon = if (isHealthy) Icons.Default.CheckCircle else Icons.Default.Error,
                                    color = if (isHealthy) IosPalette.Green else IosPalette.Red
                                )
                            }
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = IosPalette.Separator)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            SummaryCounter("拦下消息", sessionMessages.size, IosPalette.IceBlue)
                            SummaryCounter("需你关注", actionableEvents.size, if (actionableEvents.isEmpty()) IosPalette.Green else IosPalette.Amber)
                            SummaryCounter("触发唤醒", wakeTriggeredCount, if (wakeTriggeredCount == 0) IosPalette.LabelSecondary else IosPalette.Red)
                        }
                    }
                }
            }
        }

        if (gaps.isNotEmpty()) {
            item {
                IosGroupedSection(
                    header = "异常提醒与未覆盖时段 (${gaps.size})",
                    footer = "点击可查看完整异常详情"
                ) {
                    gaps.take(5).forEachIndexed { idx, gap ->
                        if (idx > 0) IosInsetDivider()
                        IosSettingsRow(
                            icon = Icons.Default.Error,
                            iconTint = IosPalette.Red,
                            title = gap.cause,
                            subtitle = timeFmt.format(Date(gap.startAtMillis)),
                            valueText = UiFormatters.formatRiskLabel(gap.severity),
                            valueColor = IosPalette.Red,
                            showChevron = true,
                            onClick = { selectedGap = gap }
                        )
                    }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "需要你处理 (${actionableEvents.size})",
                footer = if (actionableEvents.isNotEmpty()) "点击任意卡片可查看完整 AI 依据与原始微信/QQ消息" else null
            ) {
                if (actionableEvents.isEmpty()) {
                    IosSettingsRow(
                        icon = Icons.Default.CheckCircle,
                        iconTint = IosPalette.Green,
                        title = "暂无需要你紧急处理的事项",
                        subtitle = "休息期间没有发现高风险或需本人介入的消息"
                    )
                } else {
                    actionableEvents.forEachIndexed { idx, ev ->
                        if (idx > 0) IosInsetDivider()
                        val dec = latestDecisionByEvent[ev.id]
                        val statusLine = if (dec != null) {
                            UiFormatters.friendlyDecisionSummary(dec.action, dec.targetWakeAtMillis)
                        } else {
                            UiFormatters.formatRequiresUser(ev.requiresUser)
                        }
                        BriefingEventItemRow(
                            event = ev,
                            statusLine = statusLine,
                            onClick = { selectedEvent = ev }
                        )
                    }
                }
            }
        }

        val watchSnapshot = activeDisplaySession?.watchIntentSnapshot
        if (!watchSnapshot.isNullOrBlank()) {
            item {
                val hitCount = watchIntentMatches.size
                val stillActive = activeDisplaySession.state in setOf("STARTING", "ACTIVE", "DEGRADED", "RECOVERING")
                IosGroupedSection(
                    header = "睡前交代追踪",
                    footer = if (hitCount > 0) "已高亮命中本次睡前交代的消息与依据" else null
                ) {
                    IosSettingsRow(
                        icon = Icons.Default.AutoAwesome,
                        iconTint = if (hitCount > 0) IosPalette.Amber else IosPalette.IceBlue,
                        title = if (hitCount > 0) {
                            "已命中睡前交代（${hitCount} 条相关事项）"
                        } else if (stillActive) {
                            "仍在等待匹配消息..."
                        } else {
                            "本次休息未命中相关消息"
                        },
                        subtitle = "交代内容：$watchSnapshot"
                    )
                    watchIntentMatches.forEach { ev ->
                        IosInsetDivider()
                        IosSettingsRow(
                            title = ev.title,
                            subtitle = ev.watchIntentEvidence?.takeIf { it.isNotBlank() } ?: ev.reason,
                            valueText = "查看详情",
                            valueColor = IosPalette.Amber,
                            showChevron = true,
                            onClick = { selectedEvent = ev }
                        )
                    }
                }
            }
        }

        if (mutedEvents.isNotEmpty()) {
            item {
                IosGroupedSection(
                    header = "已为你静默拦下 (${mutedEvents.size})",
                    footer = "以下事项无需打扰睡眠，点击仍可查看原消息"
                ) {
                    mutedEvents.forEachIndexed { idx, ev ->
                        if (idx > 0) IosInsetDivider()
                        val dec = latestDecisionByEvent[ev.id]
                        val statusLine = if (dec != null) {
                            UiFormatters.friendlyDecisionSummary(dec.action, dec.targetWakeAtMillis)
                        } else {
                            "已静默归档"
                        }
                        BriefingEventItemRow(
                            event = ev,
                            statusLine = statusLine,
                            onClick = { selectedEvent = ev }
                        )
                    }
                }
            }
        }

        if (alarmExecutions.isNotEmpty()) {
            item {
                IosGroupedSection(
                    header = "闹钟执行记录 (${alarmExecutions.size})",
                    footer = "严格区分已注册、系统已触发、音频已播放与用户已确认；无证据字段显示为未知"
                ) {
                    alarmExecutions.take(15).forEachIndexed { idx, rec ->
                        if (idx > 0) IosInsetDivider()
                        val statusLabel = when (rec.status) {
                            "REGISTERED" -> "计划已注册"
                            "SYSTEM_TRIGGERED" -> "系统已触发"
                            "AUDIO_PLAYED" -> "音频已播放"
                            "USER_ACKNOWLEDGED" -> "用户已确认听到"
                            "CANCELLED" -> "已取消"
                            "EXPIRED" -> "已过期"
                            "FAILED" -> "调度失败"
                            "IGNORED_STALE" -> "过期已忽略"
                            else -> "未知"
                        }
                        val delayLabel = rec.actualDelayMillis?.let { "${it / 1000.0}s" } ?: "未知"
                        val screenLabel = when (rec.screenStateAtTrigger) {
                            "INTERACTIVE" -> "亮屏"
                            "NON_INTERACTIVE" -> "熄屏"
                            else -> "未知"
                        }
                        val subtitle = buildString {
                            append("类型=${rec.planType} · 计划=${clockOnlyFmt.format(Date(rec.targetAtMillis))}")
                            append(" · 延迟=$delayLabel · 屏幕=$screenLabel")
                            rec.audioFailureReason?.let { append(" · 音频异常=$it") }
                            rec.terminationReason?.let { append(" · 说明=$it") }
                        }
                        IosSettingsRow(
                            icon = Icons.Default.Alarm,
                            iconTint = when (rec.status) {
                                "USER_ACKNOWLEDGED", "AUDIO_PLAYED" -> IosPalette.Green
                                "FAILED" -> IosPalette.Red
                                else -> IosPalette.Amber
                            },
                            title = "$statusLabel (rev ${rec.revision})",
                            subtitle = subtitle,
                            valueText = timeFmt.format(Date(rec.updatedAtMillis))
                        )
                    }
                }
            }
        }

        if (decisions.isNotEmpty()) {
            item {
                IosGroupedSection(
                    header = "决策明细与审计日志",
                    footer = if (expandDecisionLogs) "点击任意记录可查看完整算时过程、命中规则与原消息" else null
                ) {
                    IosSettingsRow(
                        icon = Icons.Default.History,
                        iconTint = IosPalette.LabelSecondary,
                        title = if (expandDecisionLogs) "收起完整决策流水" else "展开查看全部 ${decisions.size} 条决策明细",
                        subtitle = "包含 AI 分析、算时过程与规则命中记录",
                        onClick = { expandDecisionLogs = !expandDecisionLogs },
                        trailing = { RotatingChevron(expanded = expandDecisionLogs) }
                    )
                    AnimatedVisibility(
                        visible = expandDecisionLogs,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column {
                            decisions.take(20).forEach { log ->
                                IosInsetDivider()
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
                                    iconTint = if (log.action.contains("WAKE")) IosPalette.Amber else IosPalette.AccentBlue,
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

        if (ruleSuggestions.isNotEmpty()) {
            item {
                IosGroupedSection(
                    header = "智能规则建议 (${ruleSuggestions.size})",
                    footer = "所有建议仅作用于单个会话，需本人确认，支持拒绝与撤销。"
                ) {
                    ruleSuggestions.forEachIndexed { idx, sugg ->
                        if (idx > 0) IosInsetDivider()
                        val actionLog = suggestionLogs.firstOrNull { it.suggestionId == sugg.suggestionId }
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(sugg.title, style = MaterialTheme.typography.titleSmall, color = IosPalette.LabelPrimary, modifier = Modifier.weight(1f))
                                sugg.statusLabel?.let { lbl ->
                                    Text(lbl, style = MaterialTheme.typography.labelSmall, color = IosPalette.IceBlue)
                                }
                            }
                            Text(sugg.explanation, style = MaterialTheme.typography.bodySmall, color = IosPalette.LabelSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (actionLog?.state == SuggestionDecisionState.ACCEPTED && sugg.targetStrategy != null) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                val now = System.currentTimeMillis()
                                                if (actionLog.previousPolicyId != null && actionLog.previousStrategy != null) {
                                                    container.database.sourcePolicyDao().upsert(
                                                        SourcePolicyEntity(
                                                            id = actionLog.previousPolicyId,
                                                            scopeType = PolicyScopeType.CONVERSATION.name,
                                                            scopeId = sugg.conversationId,
                                                            mode = PolicyModeScope.ALL.name,
                                                            strategy = actionLog.previousStrategy,
                                                            enabled = actionLog.previousEnabled ?: true,
                                                            updatedAtMillis = now
                                                        )
                                                    )
                                                } else if (actionLog.appliedPolicyId != null) {
                                                    container.database.sourcePolicyDao().deleteById(actionLog.appliedPolicyId)
                                                }
                                                container.feedbackRepository.recordSuggestionAction(
                                                    actionLog.copy(state = SuggestionDecisionState.REVERTED, updatedAtMillis = now)
                                                )
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) { Text("撤销调整") }
                                } else {
                                    if (sugg.targetStrategy != null) {
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    val now = System.currentTimeMillis()
                                                    val prev = allPolicies.firstOrNull {
                                                        it.scopeType == PolicyScopeType.CONVERSATION.name &&
                                                            it.scopeId == sugg.conversationId &&
                                                            it.mode == PolicyModeScope.ALL.name
                                                    }
                                                    val targetId = prev?.id ?: UUID.randomUUID().toString()
                                                    container.database.sourcePolicyDao().upsert(
                                                        SourcePolicyEntity(
                                                            id = targetId,
                                                            scopeType = PolicyScopeType.CONVERSATION.name,
                                                            scopeId = sugg.conversationId,
                                                            mode = PolicyModeScope.ALL.name,
                                                            strategy = sugg.targetStrategy.name,
                                                            enabled = true,
                                                            updatedAtMillis = now
                                                        )
                                                    )
                                                    container.feedbackRepository.recordSuggestionAction(
                                                        FeedbackSuggestionActionLog(
                                                            suggestionId = sugg.suggestionId,
                                                            conversationId = sugg.conversationId,
                                                            state = SuggestionDecisionState.ACCEPTED,
                                                            suggestedStrategy = sugg.targetStrategy.name,
                                                            previousPolicyId = prev?.id,
                                                            previousStrategy = prev?.strategy,
                                                            previousEnabled = prev?.enabled,
                                                            appliedPolicyId = targetId,
                                                            updatedAtMillis = now
                                                        )
                                                    )
                                                }
                                            },
                                            shape = RoundedCornerShape(12.dp)
                                        ) { Text("预览并采纳") }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            container.feedbackRepository.recordSuggestionAction(
                                                FeedbackSuggestionActionLog(
                                                    suggestionId = sugg.suggestionId,
                                                    conversationId = sugg.conversationId,
                                                    state = SuggestionDecisionState.REJECTED,
                                                    suggestedStrategy = sugg.targetStrategy?.name ?: sugg.kind.name,
                                                    updatedAtMillis = System.currentTimeMillis()
                                                )
                                            )
                                        },
                                        shape = RoundedCornerShape(12.dp)
                                    ) { Text("拒绝建议") }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (activeDisplaySession != null) {
            item {
                IosGroupedSection(
                    header = "值守健康报告",
                    footer = if (expandHealthReport) healthReport?.zeroGapsDisclaimer else null
                ) {
                    IosSettingsRow(
                        icon = Icons.Default.CheckCircle,
                        iconTint = IosPalette.Green,
                        title = if (expandHealthReport) "收起值守健康报告" else "展开本次值守健康报告",
                        subtitle = "采集、分析降级、有效唤醒、延迟与遗留追踪",
                        onClick = { expandHealthReport = !expandHealthReport },
                        trailing = { RotatingChevron(expanded = expandHealthReport) }
                    )
                    AnimatedVisibility(
                        visible = expandHealthReport,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        healthReport?.let { hr ->
                            Column {
                                IosInsetDivider()
                                IosSettingsRow(title = "总值守时长", valueText = UiFormatters.formatDurationChinese(hr.totalGuardDurationMillis))
                                IosInsetDivider(startPaddingDp = 16)
                                IosSettingsRow(title = "实际采集消息 / 队列积压", valueText = "${hr.capturedMessageCount} 条 / ${hr.taskBacklogCount} 条")
                                IosInsetDivider(startPaddingDp = 16)
                                IosSettingsRow(title = "分析成功 / 失败", valueText = "${hr.analysisSuccessCount} / ${hr.analysisFailureCount}")
                                IosInsetDivider(startPaddingDp = 16)
                                IosSettingsRow(title = "AI 调用 / 本地降级", valueText = "${hr.aiModelCallCount} 次 / ${hr.localFallbackCount} 次")
                                IosInsetDivider(startPaddingDp = 16)
                                IosSettingsRow(title = "已知采集缺口", valueText = "${hr.knownGapCount} 条")
                                IosInsetDivider(startPaddingDp = 16)
                                val delayStr = if (hr.avgAlarmDelayMillis != null) {
                                    "均值 ${hr.avgAlarmDelayMillis}ms · 最大 ${hr.maxAlarmDelayMillis}ms"
                                } else "无记录"
                                IosSettingsRow(title = "有效唤醒 / 闹钟延迟", valueText = "${hr.effectiveWakeCount} 次 ($delayStr)")
                                IosInsetDivider(startPaddingDp = 16)
                                IosSettingsRow(title = "反馈误唤醒 / 漏提醒", valueText = "${hr.confirmedFalseWakeCount} / ${hr.confirmedMissedWakeCount}")
                                IosInsetDivider(startPaddingDp = 16)
                                IosSettingsRow(
                                    title = "睡前交代 / 待处理持续事项",
                                    valueText = "${if (hr.unmatchedWatchIntent) "未命中" else "正常"} / ${hr.pendingFollowUpCount} 项"
                                )
                                Text(
                                    text = hr.alarmAudioDisclaimer,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = IosPalette.LabelTertiary,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            IosGroupedSection(
                header = "AI 质量与成本仪表板",
                footer = "Token 仅在接口返回真实用量时统计；费用仅在填写自定义单价后估算。"
            ) {
                IosSettingsRow(
                    icon = Icons.Default.AutoAwesome,
                    iconTint = IosPalette.IceBlue,
                    title = if (expandStats) "收起 AI 质量与复盘统计" else "展开 AI 质量与复盘统计",
                    subtitle = "成功率、延迟 P95、超时/429、Token 与趋势",
                    onClick = { expandStats = !expandStats },
                    trailing = { RotatingChevron(expanded = expandStats) }
                )
                AnimatedVisibility(
                    visible = expandStats,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NocturneQuickChip(label = "本次", selected = aiWindowTab == 0, onClick = { aiWindowTab = 0 })
                            NocturneQuickChip(label = "近 7 天", selected = aiWindowTab == 1, onClick = { aiWindowTab = 1 })
                            NocturneQuickChip(label = "近 30 天", selected = aiWindowTab == 2, onClick = { aiWindowTab = 2 })
                        }
                        val activeWin = when (aiWindowTab) {
                            0 -> aiDashboard?.currentSession ?: aiDashboard?.last7Days
                            1 -> aiDashboard?.last7Days
                            else -> aiDashboard?.last30Days
                        }
                        activeWin?.let { m ->
                            IosSettingsRow(title = "AI 调用次数 / 成功率", valueText = "${m.totalCalls} 次 · ${m.successRatePercent?.let { "$it%" } ?: "未知"}")
                            IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(title = "超时 / HTTP 429 / 结构化失败", valueText = "${m.timeoutCount} / ${m.rateLimit429Count} / ${m.structuredFailureCount}")
                            IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(
                                title = "平均延迟 / P95 延迟",
                                valueText = "${m.avgLatencyMillis?.let { "${it}ms" } ?: "未知"} / ${m.p95LatencyMillis?.let { "${it}ms" } ?: "未知"}"
                            )
                            IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(title = "重试 / 本地降级", valueText = "${m.retryCount} / ${m.fallbackCount} 次")
                            IosInsetDivider(startPaddingDp = 16)
                            val tokenText = if (m.totalTokens != null) {
                                "输入 ${m.promptTokens ?: "未知"} · 输出 ${m.completionTokens ?: "未知"} · 总 ${m.totalTokens}"
                            } else "未知（模型未返回用量）"
                            IosSettingsRow(title = "Token 用量", valueText = tokenText)
                            m.estimatedCost?.let { cost ->
                                IosInsetDivider(startPaddingDp = 16)
                                IosSettingsRow(
                                    title = "估算费用（按自设单价）",
                                    valueText = String.format(Locale.US, "%.4f %s", cost, m.costCurrency),
                                    valueColor = IosPalette.Amber
                                )
                            }
                        }
                        statsSummary?.let { st ->
                            IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(title = "休息汇总 (${st["sessions"]})", valueText = "${st["duration"]} · ${st["messages"]}")
                            IosInsetDivider(startPaddingDp = 16)
                            IosSettingsRow(title = "反馈复盘", valueText = st["feedback"].orEmpty(), valueColor = IosPalette.IceBlue)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BriefingEventItemRow(
    event: EventEntity,
    statusLine: String,
    onClick: () -> Unit
) {
    val deadlineText = UiFormatters.formatIsoToFriendlyLocal(event.completionDeadlineAtIso)
    val reasonPreview = UiFormatters.humanizeText(event.reason)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = event.title,
                style = MaterialTheme.typography.titleSmall,
                color = IosPalette.LabelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = UiFormatters.formatRiskLabel(event.risk),
                    style = MaterialTheme.typography.labelMedium,
                    color = riskColor(event.risk)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "查看细则",
                    tint = IosPalette.LabelTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Text(
            text = reasonPreview,
            style = MaterialTheme.typography.bodySmall,
            color = IosPalette.LabelSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (deadlineText != null) "$statusLine · 截止 $deadlineText" else statusLine,
            style = MaterialTheme.typography.labelSmall,
            color = if (deadlineText != null) IosPalette.Amber else IosPalette.IceBlue
        )
    }
}

@Composable
private fun EvidenceSection(evidenceItems: List<EvidencePreviewItem>) {
    IosGroupedSection(header = "关联原始微信/QQ消息 (${evidenceItems.size})") {
        if (evidenceItems.isEmpty()) {
            IosSettingsRow(title = "暂无关联原始消息")
        } else {
            evidenceItems.forEachIndexed { idx, item ->
                if (idx > 0) IosInsetDivider(startPaddingDp = 16)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.senderLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = IosPalette.LabelPrimary
                        )
                        Text(
                            text = item.timeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = IosPalette.LabelTertiary
                        )
                    }
                    Text(
                        text = item.content,
                        style = MaterialTheme.typography.bodyMedium,
                        color = IosPalette.LabelSecondary
                    )
                }
            }
        }
    }
}

private fun riskColor(risk: String): Color = when (risk) {
    "CRITICAL", "HIGH" -> IosPalette.Red
    "MEDIUM" -> IosPalette.Amber
    else -> IosPalette.LabelSecondary
}

@Composable
private fun SummaryCounter(label: String, value: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedIntCounter(targetValue = value, style = MaterialTheme.typography.headlineMedium, color = color)
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = IosPalette.LabelSecondary)
    }
}
