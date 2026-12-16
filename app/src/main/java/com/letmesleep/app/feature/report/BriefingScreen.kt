package com.letmesleep.app.feature.report

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.letmesleep.app.AppContainer
import com.letmesleep.app.data.db.EventEntity
import com.letmesleep.app.data.feedback.FeedbackReasonCode
import com.letmesleep.app.data.feedback.WakeFeedbackType
import com.letmesleep.app.data.settings.AppSettings
import com.letmesleep.app.domain.briefing.BriefingArticle
import com.letmesleep.app.domain.briefing.BriefingEditionResolver
import com.letmesleep.app.domain.briefing.BriefingIssue
import com.letmesleep.app.domain.briefing.BriefingReadingMode
import com.letmesleep.app.domain.briefing.BriefingThemeMode
import com.letmesleep.app.ui.components.UiFormatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale

internal data class NewspaperEvidenceItem(
    val messageId: String,
    val sourceAppLabel: String,
    val conversationName: String,
    val senderLabel: String,
    val content: String,
    val visibilityLabel: String,
    val timeLabel: String
)

internal data class ArticleDetailRequest(
    val title: String,
    val category: String,
    val sourceLabel: String,
    val articleId: String,
    val conversationId: String?,
    val eventIds: List<String>,
    val evidenceIds: List<String>,
    val paragraphs: List<String> = emptyList(),
    val latestStatus: String? = null,
    val nextAction: String? = null,
    val deadlineLabel: String? = null,
    val uncertainties: List<String> = emptyList(),
    val isCancelledOrResolved: Boolean = false,
    val totalRelatedCount: Int = evidenceIds.size,
    val purgedCount: Int = 0,
    val preRestCount: Int = 0,
    val isFollowUpArticle: Boolean = false,
    val followUpId: String? = null,
    val priorIssueNumber: Int? = null,
    val priorSessionId: String? = null,
    val guardDecisionSummary: String? = null,
    val evidenceAttributionNote: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BriefingScreen(
    container: AppContainer,
    targetSessionId: String?,
    onSelectSessionId: (String?) -> Unit,
    onOpenArchive: (String?) -> Unit,
    onOpenAudit: (String?) -> Unit,
    onImmersiveNavHiddenChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(initial = AppSettings())
    val themeMode = remember(settings.briefingThemeMode) {
        BriefingThemeMode.fromName(settings.briefingThemeMode)
    }
    val readingMode = remember(settings.briefingReadingMode) {
        BriefingReadingMode.fromName(settings.briefingReadingMode)
    }

    val issuesState by produceState<List<BriefingIssue>?>(initialValue = null, container) {
        container.briefingRepository.observeAllIssues().collect { value = it }
    }
    val allIssues = issuesState.orEmpty()

    val todayDateIso = remember(allIssues.firstOrNull()?.restEndAtMillis) {
        BriefingEditionResolver.formatPublicationDateIso(System.currentTimeMillis(), ZoneId.systemDefault())
    }

    val defaultIssue = remember(allIssues, todayDateIso) {
        allIssues.firstOrNull { it.publicationDateIso == todayDateIso } ?: allIssues.firstOrNull()
    }

    var targetResolutionDone by remember(targetSessionId) {
        mutableStateOf(targetSessionId.isNullOrBlank())
    }

    val targetedIssue = remember(allIssues, targetSessionId) {
        targetSessionId?.takeIf { it.isNotBlank() }?.let { sid ->
            allIssues.firstOrNull { it.sessionId == sid }
        }
    }

    val activeIssue = remember(targetedIssue, targetSessionId, defaultIssue) {
        if (!targetSessionId.isNullOrBlank()) {
            targetedIssue
        } else {
            defaultIssue
        }
    }

    val isTargetMissing = remember(issuesState, targetSessionId, targetedIssue, targetResolutionDone) {
        issuesState != null &&
            !targetSessionId.isNullOrBlank() &&
            targetedIssue == null &&
            targetResolutionDone
    }

    var showSamplePreview by rememberSaveable { mutableStateOf(false) }
    val displayIssue = if (showSamplePreview) {
        remember { BriefingPreviewFixtures.fullNightIssue() }
    } else {
        activeIssue
    }

    val isHistoricalDefault = remember(displayIssue, targetSessionId, todayDateIso) {
        displayIssue != null &&
            targetSessionId.isNullOrBlank() &&
            displayIssue.publicationDateIso != todayDateIso
    }

    // Ensure targeted session generates local edition immediately if missing
    LaunchedEffect(targetSessionId) {
        val sid = targetSessionId?.takeIf { it.isNotBlank() }
        if (sid == null) {
            targetResolutionDone = true
            return@LaunchedEffect
        }
        targetResolutionDone = false
        val existing = withContext(Dispatchers.IO) { container.briefingRepository.getIssue(sid) }
        if (existing == null) {
            container.briefingGenerationManager.generateLocalEdition(sid, markAiPending = false)
        }
        container.briefingRepository.markRead(sid, isRead = true)
        container.briefingRepository.markAutoPresented(sid)
        targetResolutionDone = true
    }

    // Mark current displayed issue as read & auto-presented once viewed and clear transient detail sheets
    LaunchedEffect(displayIssue?.sessionId) {
        val sid = displayIssue?.takeIf { !it.isSyntheticPreview }?.sessionId
        if (sid != null) {
            container.briefingRepository.markRead(sid, isRead = true)
            container.briefingRepository.markAutoPresented(sid)
        }
    }

    val bookmarks by remember(container, displayIssue?.sessionId) {
        val sid = displayIssue?.takeIf { !it.isSyntheticPreview }?.sessionId
        if (sid != null) container.briefingRepository.observeBookmarksForSession(sid) else flowOf(emptyMap())
    }.collectAsState(initial = emptyMap())

    val sessionEvents by remember(container, displayIssue?.sessionId) {
        val sid = displayIssue?.takeIf { !it.isSyntheticPreview }?.sessionId
        if (sid != null) container.database.eventDao().observeEventsForSession(sid) else flowOf(emptyList())
    }.collectAsState(initial = emptyList())

    val handledEventIds = remember(sessionEvents) {
        sessionEvents.filter { it.status in setOf("RESOLVED", "CANCELLED") }.map { it.id }.toSet()
    }

    val allFollowUps by remember(container) {
        container.database.persistentFollowUpDao().observeAll()
    }.collectAsState(initial = emptyList())
    val activeFollowUps = remember(allFollowUps) {
        allFollowUps.filter { it.status == "ACTIVE" }
    }
    val activeFollowUpEventIds = remember(activeFollowUps) {
        activeFollowUps.mapNotNull { it.sourceEventId }.toSet()
    }
    val activeFollowUpIdByEventId = remember(activeFollowUps) {
        activeFollowUps.mapNotNull { fu -> fu.sourceEventId?.let { eid -> eid to fu.id } }.toMap()
    }
    val activeFollowUpIdSet = remember(activeFollowUps) {
        activeFollowUps.map { it.id }.toSet()
    }
    val issueNumberBySessionId = remember(allIssues) {
        allIssues.associate { it.sessionId to it.issueNumber }
    }
    val laterFollowUpTargets = remember(allFollowUps, issueNumberBySessionId, displayIssue?.sessionId) {
        val currentSid = displayIssue?.sessionId ?: return@remember emptyMap()
        allFollowUps.mapNotNull { fu ->
            val srcEv = fu.sourceEventId ?: return@mapNotNull null
            val laterSid = fu.lastEvaluatedSessionId ?: return@mapNotNull null
            if (fu.sourceSessionId == currentSid &&
                laterSid != currentSid &&
                laterSid in issueNumberBySessionId
            ) {
                srcEv to (laterSid to issueNumberBySessionId[laterSid])
            } else null
        }.toMap()
    }

    val canUpgradeWithAi = remember(settings) {
        settings.privacyLevel != "LOCAL_ONLY" &&
            settings.aiCloudConsentGranted &&
            settings.aiBriefingCloudConsentGranted &&
            settings.aiBaseUrl.isNotBlank() &&
            settings.aiModel.isNotBlank() &&
            settings.aiApiKeyEncrypted.isNotBlank()
    }

    val feedbackRecords by container.feedbackRepository.records.collectAsState()
    var activeDetail by remember { mutableStateOf<ArticleDetailRequest?>(null) }
    var detailEvidence by remember { mutableStateOf<List<NewspaperEvidenceItem>>(emptyList()) }
    var detailEventEntity by remember { mutableStateOf<EventEntity?>(null) }
    var actionNotice by remember { mutableStateOf("") }
    var tocEntriesForSheet by remember { mutableStateOf<List<BriefingTocEntry>?>(null) }
    var showAboutIssueSheet by remember { mutableStateOf(false) }
    var isImmersiveMode by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(displayIssue?.sessionId) {
        activeDetail = null
        detailEvidence = emptyList()
        detailEventEntity = null
        actionNotice = ""
        tocEntriesForSheet = null
        showAboutIssueSheet = false
    }

    BackHandler(enabled = isImmersiveMode) {
        isImmersiveMode = false
        onImmersiveNavHiddenChange(false)
    }

    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(activeDetail, displayIssue?.sessionId) {
        val req = activeDetail
        if (req == null) {
            detailEvidence = emptyList()
            detailEventEntity = null
            return@LaunchedEffect
        }
        if (displayIssue?.isSyntheticPreview == true) {
            detailEvidence = syntheticSampleEvidenceForIds(req.evidenceIds)
            detailEventEntity = null
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            val convMap = container.database.notificationDao().getAllConversationsSync().associateBy { it.id }
            val msgs = if (req.evidenceIds.isNotEmpty()) {
                container.database.notificationDao().getMessagesByIds(req.evidenceIds)
            } else if (req.eventIds.isNotEmpty()) {
                container.database.eventDao().getEvidenceMessagesForEvent(req.eventIds.first())
            } else {
                emptyList()
            }.sortedBy { it.receivedAtMillis }

            detailEvidence = msgs.map { m ->
                val conv = convMap[m.conversationId]
                val appLabel = when (conv?.app) {
                    "WECHAT" -> "微信"
                    "QQ" -> "QQ"
                    else -> "通知"
                }
                NewspaperEvidenceItem(
                    messageId = m.id,
                    sourceAppLabel = appLabel,
                    conversationName = conv?.displayName ?: req.sourceLabel,
                    senderLabel = m.senderLabel,
                    content = container.cipher.decrypt(m.contentEncrypted) ?: "（无法解密或原文不可用）",
                    visibilityLabel = UiFormatters.formatVisibilityLabel(m.visibility),
                    timeLabel = timeFmt.format(Date(m.receivedAtMillis))
                )
            }
            detailEventEntity = req.eventIds.firstOrNull()?.let { eid ->
                container.database.eventDao().getEventById(eid)
            }
        }
    }

    PillowPostTheme(themeMode = themeMode) {
        val palette = LocalPillowPostPalette.current

        if (activeDetail != null) {
            val req = activeDetail!!
            val sid = displayIssue?.sessionId.orEmpty()
            val bookmark = bookmarks[req.articleId]
            val primaryEventId = req.eventIds.firstOrNull()
            val isHandled = (bookmark?.isHandled == true) ||
                (primaryEventId != null && primaryEventId in handledEventIds) ||
                req.isCancelledOrResolved
            val matchedFollowUpId = req.followUpId?.takeIf { it in activeFollowUpIdSet }
                ?: primaryEventId?.let { activeFollowUpIdByEventId[it] }
            val isFollowed = matchedFollowUpId != null

            ModalBottomSheet(
                onDismissRequest = {
                    activeDetail = null
                    actionNotice = ""
                },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                containerColor = palette.paperElevated
            ) {
                ArticleDetailSheetContent(
                    req = req,
                    evidence = detailEvidence,
                    isSynthetic = displayIssue?.isSyntheticPreview == true,
                    isBookmarked = bookmark?.isBookmarked == true,
                    isHandled = isHandled,
                    isFollowed = isFollowed,
                    feedbackRecords = feedbackRecords,
                    actionNotice = actionNotice,
                    palette = palette,
                    onJumpToPriorIssue = req.priorSessionId?.let { priorSid ->
                        {
                            if (displayIssue?.isSyntheticPreview == true || priorSid in issueNumberBySessionId) {
                                activeDetail = null
                                actionNotice = ""
                                onSelectSessionId(priorSid)
                            } else {
                                actionNotice = "对应前期报刊已删除，仅保留当前报道内容"
                            }
                        }
                    },
                    onToggleBookmark = {
                        if (displayIssue?.isSyntheticPreview != true && sid.isNotBlank()) {
                            scope.launch {
                                val next = container.briefingRepository.toggleArticleBookmark(
                                    sessionId = sid,
                                    articleId = req.articleId,
                                    articleTitle = req.title,
                                    category = req.category
                                )
                                actionNotice = if (next) "已收藏本篇报道" else "已取消收藏"
                            }
                        }
                    },
                    onToggleHandled = {
                        if (displayIssue?.isSyntheticPreview != true && sid.isNotBlank()) {
                            scope.launch {
                                val nextHandled = !isHandled
                                container.briefingRepository.markArticleHandled(
                                    sessionId = sid,
                                    articleId = req.articleId,
                                    articleTitle = req.title,
                                    category = req.category,
                                    relatedEventIds = req.eventIds,
                                    handled = nextHandled
                                )
                                actionNotice = if (nextHandled) "已标记为处理完成" else "已恢复为待处理"
                            }
                        }
                    },
                    onToggleFollowUp = {
                        if (isFollowed) {
                            scope.launch {
                                container.database.persistentFollowUpDao().updateStatus(
                                    id = matchedFollowUpId,
                                    status = "CANCELLED",
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                                actionNotice = "已取消持续关注"
                            }
                        } else {
                            val ev = detailEventEntity
                            if (ev != null) {
                                scope.launch {
                                    container.preSleepCheckRepository.promoteEventToFollowUp(ev, req.sourceLabel.ifBlank { "会话" })
                                    actionNotice = "已加入持续关注"
                                }
                            } else {
                                actionNotice = "仅关联本地事件的报道可加入持续关注"
                            }
                        }
                    },
                    onSubmitFeedback = { type, reasonCode ->
                        val eid = primaryEventId ?: req.articleId
                        val cid = req.conversationId ?: detailEventEntity?.conversationId.orEmpty()
                        container.feedbackRepository.recordFeedback(
                            eventId = eid,
                            conversationId = cid,
                            type = type,
                            reasonCode = reasonCode,
                            eventTitle = req.title
                        )
                        actionNotice = when (type) {
                            WakeFeedbackType.FALSE_WAKE -> "已记录：${reasonCode?.label ?: "判断有误"}"
                            WakeFeedbackType.MISSED_WAKE -> "已记录漏提醒反馈"
                            WakeFeedbackType.CORRECT_WAKE -> "已记录确认准确"
                        }
                    },
                    onClose = {
                        activeDetail = null
                        actionNotice = ""
                    }
                )
            }
        }

        if (isTargetMissing && !showSamplePreview) {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(palette.paperBg)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.paperSurface, RoundedCornerShape(14.dp))
                        .border(0.6.dp, palette.ruleHairline, RoundedCornerShape(14.dp))
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "未找到指定期数枕边报",
                        style = PillowPostTypography.articleHeadline,
                        color = palette.inkPrimary,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "该期报纸可能已被手动删除，或对应休息会话尚未产生可归档内容。",
                        style = PillowPostTypography.bodyCompact,
                        color = palette.inkSecondary,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = "返回最新一期",
                            style = PillowPostTypography.metadata.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accentCrimson,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .border(0.8.dp, palette.accentCrimson, RoundedCornerShape(8.dp))
                                .clickable { onSelectSessionId(null) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                        Text(
                            text = "打开档案馆",
                            style = PillowPostTypography.metadata,
                            color = palette.inkSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .border(0.6.dp, palette.ruleHairline, RoundedCornerShape(8.dp))
                                .clickable { onOpenArchive(null) }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        } else if (displayIssue == null) {
            if (issuesState == null || !targetResolutionDone) {
                Box(
                    modifier = modifier
                        .fillMaxSize()
                        .background(palette.paperBg),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "正在调阅本期枕边报…",
                        style = PillowPostTypography.bodyCompact,
                        color = palette.inkMuted
                    )
                }
            } else {
                PreLaunchEditionView(
                    palette = palette,
                    themeMode = themeMode,
                    onSelectTheme = { mode ->
                        scope.launch { container.settingsRepository.updateBriefingThemeMode(mode.name) }
                    },
                    onOpenSamplePreview = { showSamplePreview = true },
                    onOpenArchive = { onOpenArchive(null) },
                    modifier = modifier
                )
            }
        } else {
            val listState = key(displayIssue.sessionId) {
                rememberLazyListState(
                    initialFirstVisibleItemIndex = displayIssue.scrollAnchorIndex.coerceAtLeast(0)
                )
            }
            // Persist reading anchor quietly without resetting scroll when AI upgrades
            LaunchedEffect(displayIssue.sessionId, listState) {
                if (displayIssue.isSyntheticPreview) return@LaunchedEffect
                snapshotFlow { listState.firstVisibleItemIndex }
                    .distinctUntilChanged()
                    .collect { idx ->
                        container.briefingRepository.updateScrollAnchor(displayIssue.sessionId, idx)
                    }
            }

            if (tocEntriesForSheet != null) {
                ModalBottomSheet(
                    onDismissRequest = { tocEntriesForSheet = null },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    containerColor = palette.paperElevated
                ) {
                    BriefingTocSheetContent(
                        issue = displayIssue,
                        entries = tocEntriesForSheet.orEmpty(),
                        palette = palette,
                        onSelectEntry = { entry ->
                            tocEntriesForSheet = null
                            scope.launch { listState.animateScrollToItem(entry.itemIndex) }
                        },
                        onJumpToTop = {
                            tocEntriesForSheet = null
                            scope.launch { listState.animateScrollToItem(0) }
                        },
                        onClose = { tocEntriesForSheet = null }
                    )
                }
            }

            if (showAboutIssueSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showAboutIssueSheet = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    containerColor = palette.paperElevated
                ) {
                    AboutIssueSheetContent(
                        issue = displayIssue,
                        palette = palette,
                        onClose = { showAboutIssueSheet = false }
                    )
                }
            }

            PillowPostNewspaperContent(
                issue = displayIssue,
                palette = palette,
                themeMode = themeMode,
                readingMode = readingMode,
                isImmersiveMode = isImmersiveMode,
                bookmarks = bookmarks,
                handledEventIds = handledEventIds,
                activeFollowUpEventIds = activeFollowUpEventIds,
                laterFollowUpTargets = laterFollowUpTargets,
                isHistoricalDefault = isHistoricalDefault,
                canUpgradeWithAi = canUpgradeWithAi,
                listState = listState,
                onOpenArchive = { onOpenArchive(displayIssue.takeIf { !it.isSyntheticPreview }?.sessionId) },
                onOpenToc = { entries -> tocEntriesForSheet = entries },
                onOpenAboutIssue = { showAboutIssueSheet = true },
                onToggleImmersiveMode = {
                    val next = !isImmersiveMode
                    isImmersiveMode = next
                    onImmersiveNavHiddenChange(next)
                },
                onImmersiveNavHiddenChange = onImmersiveNavHiddenChange,
                onSelectReadingMode = { mode ->
                    scope.launch { container.settingsRepository.updateBriefingReadingMode(mode.name) }
                },
                onToggleIssueBookmark = {
                    if (!displayIssue.isSyntheticPreview) {
                        scope.launch { container.briefingRepository.toggleIssueBookmark(displayIssue.sessionId) }
                    }
                },
                onSelectTheme = { mode ->
                    scope.launch { container.settingsRepository.updateBriefingThemeMode(mode.name) }
                },
                onRegenerateAi = {
                    if (!displayIssue.isSyntheticPreview) {
                        scope.launch {
                            container.briefingGenerationManager.regenerateIssueWithAi(displayIssue.sessionId)
                        }
                    }
                },
                onOpenGuardAudit = {
                    onOpenAudit(displayIssue.takeIf { !it.isSyntheticPreview }?.sessionId)
                },
                onOpenSamplePreview = { showSamplePreview = true },
                onJumpToPriorIssue = { targetSid ->
                    if (targetSid in issueNumberBySessionId) {
                        onSelectSessionId(targetSid)
                    } else {
                        activeDetail = ArticleDetailRequest(
                            title = "关联刊物已不可用",
                            category = "后续关联提示",
                            sourceLabel = "枕边报档案馆",
                            articleId = "missing:$targetSid",
                            conversationId = null,
                            eventIds = emptyList(),
                            evidenceIds = emptyList(),
                            paragraphs = listOf("对应的前期或后续报刊已被清理或删除，当前仅保留本期刊物已固化记录的正文内容。")
                        )
                    }
                },
                onOpenArticleDetail = { article ->
                    if (!displayIssue.isSyntheticPreview) {
                        scope.launch {
                            container.briefingRepository.markArticleRead(
                                sessionId = displayIssue.sessionId,
                                articleId = article.articleId,
                                articleTitle = article.title,
                                category = article.category
                            )
                        }
                    }
                    activeDetail = ArticleDetailRequest(
                        title = article.title,
                        category = article.category,
                        sourceLabel = article.sourceLabel,
                        articleId = article.articleId,
                        conversationId = article.conversationId,
                        eventIds = article.eventIds,
                        evidenceIds = article.evidenceIds,
                        paragraphs = article.paragraphs,
                        latestStatus = article.latestStatus,
                        nextAction = article.nextAction,
                        deadlineLabel = article.deadlineLabel,
                        uncertainties = article.uncertainties,
                        isCancelledOrResolved = article.isCancelledOrResolved,
                        totalRelatedCount = article.effectiveRelatedCount(),
                        purgedCount = article.purgedEvidenceCount,
                        preRestCount = article.preRestMessageCount,
                        isFollowUpArticle = article.isFollowUpArticle,
                        followUpId = article.followUpId,
                        priorIssueNumber = article.priorIssueNumber,
                        priorSessionId = article.priorSessionId,
                        guardDecisionSummary = article.guardDecisionSummary,
                        evidenceAttributionNote = article.evidenceAttributionNote
                    )
                },
                onToggleArticleBookmark = { article ->
                    if (!displayIssue.isSyntheticPreview) {
                        scope.launch {
                            container.briefingRepository.toggleArticleBookmark(
                                sessionId = displayIssue.sessionId,
                                articleId = article.articleId,
                                articleTitle = article.title,
                                category = article.category
                            )
                        }
                    }
                },
                onOpenShortNewsDetail = { shortItem ->
                    activeDetail = ArticleDetailRequest(
                        title = shortItem.source,
                        category = "消息短讯",
                        sourceLabel = shortItem.source,
                        articleId = shortItem.id,
                        conversationId = shortItem.conversationId,
                        eventIds = emptyList(),
                        evidenceIds = shortItem.evidenceIds,
                        paragraphs = listOf(shortItem.summary)
                    )
                },
                onOpenTodoEvidence = { todo ->
                    activeDetail = ArticleDetailRequest(
                        title = todo.title,
                        category = "待办日程",
                        sourceLabel = todo.sourceLabel,
                        articleId = "todo:${todo.eventId}",
                        conversationId = todo.conversationId,
                        eventIds = listOf(todo.eventId),
                        evidenceIds = todo.evidenceIds,
                        paragraphs = listOf(todo.latestEffectiveSummary),
                        deadlineLabel = todo.deadlineLabel,
                        isCancelledOrResolved = todo.status in setOf("RESOLVED", "CANCELLED")
                    )
                },
                onToggleTodoHandled = { todo ->
                    if (!displayIssue.isSyntheticPreview) {
                        scope.launch {
                            val currentlyHandled = (bookmarks["ev:${todo.eventId}"]?.isHandled == true) ||
                                (todo.eventId in handledEventIds)
                            container.briefingRepository.markArticleHandled(
                                sessionId = displayIssue.sessionId,
                                articleId = "ev:${todo.eventId}",
                                articleTitle = todo.title,
                                category = "待办日程",
                                relatedEventIds = listOf(todo.eventId),
                                handled = !currentlyHandled
                            )
                        }
                    }
                },
                onAddTodoFollowUp = { todo ->
                    if (!displayIssue.isSyntheticPreview) {
                        scope.launch {
                            val existingFuId = activeFollowUpIdByEventId[todo.eventId]
                            if (existingFuId != null) {
                                container.database.persistentFollowUpDao().updateStatus(
                                    id = existingFuId,
                                    status = "CANCELLED",
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                            } else {
                                val ev = withContext(Dispatchers.IO) {
                                    container.database.eventDao().getEventById(todo.eventId)
                                }
                                if (ev != null) {
                                    container.preSleepCheckRepository.promoteEventToFollowUp(ev, todo.sourceLabel)
                                }
                            }
                        }
                    }
                },
                onExitPreview = if (showSamplePreview) {
                    { showSamplePreview = false }
                } else null,
                modifier = modifier
            )
        }
    }
}

private fun syntheticSampleEvidenceForIds(ids: List<String>): List<NewspaperEvidenceItem> {
    val pool = mapOf(
        "m1" to NewspaperEvidenceItem("m1", "微信 · 示例", "软件工程一班群", "张老师", "原定明早 09:00 前提交实验报告。", "完整可见", "昨晚 22:30"),
        "m2" to NewspaperEvidenceItem("m2", "微信 · 示例", "软件工程一班群", "助教", "补充要求：PDF 需按学号命名并附带真机运行日志。", "完整可见", "昨晚 23:15"),
        "m3" to NewspaperEvidenceItem("m3", "微信 · 示例", "软件工程一班群", "张老师", "考虑到部分同学需要补充测试截图，截止时间延后至今日 15:00，模板不变。", "完整可见", "今日 06:30"),
        "m4" to NewspaperEvidenceItem("m4", "微信 · 示例", "林同学（私聊）", "林同学", "周六中午或晚上聚餐哪种更方便？校门口那家需要提前一天留位。", "完整可见", "01:18"),
        "m5" to NewspaperEvidenceItem("m5", "通知 · 示例", "菜鸟驿站通知", "菜鸟驿站", "您的包裹已存至北门丰巢柜，请在今日 21:00 前取件。", "完整可见", "07:05")
    )
    return ids.mapNotNull { pool[it] }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArticleDetailSheetContent(
    req: ArticleDetailRequest,
    evidence: List<NewspaperEvidenceItem>,
    isSynthetic: Boolean,
    isBookmarked: Boolean,
    isHandled: Boolean,
    isFollowed: Boolean,
    feedbackRecords: List<com.letmesleep.app.data.feedback.WakeFeedbackRecord>,
    actionNotice: String,
    palette: PillowPostPalette,
    onJumpToPriorIssue: (() -> Unit)? = null,
    onToggleBookmark: () -> Unit,
    onToggleHandled: () -> Unit,
    onToggleFollowUp: () -> Unit,
    onSubmitFeedback: (WakeFeedbackType, FeedbackReasonCode?) -> Unit,
    onClose: () -> Unit
) {
    val existingFb = req.eventIds.firstOrNull()?.let { eid ->
        feedbackRecords.firstOrNull { it.eventId == eid }
    } ?: feedbackRecords.firstOrNull { it.eventId == req.articleId }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "【${req.category}】",
                style = PillowPostTypography.kicker,
                color = palette.accentCrimson
            )
            Text(
                text = "完成",
                style = PillowPostTypography.metadata.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accentCrimson,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClose)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }

        Text(
            text = req.title,
            style = PillowPostTypography.articleHeadline,
            color = palette.inkPrimary
        )

        if (req.sourceLabel.isNotBlank()) {
            Text(
                text = req.sourceLabel,
                style = PillowPostTypography.metadata,
                color = palette.inkMuted
            )
        }

        NewspaperDoubleRule(palette = palette)

        val displayParagraphs = remember(req.paragraphs) {
            sanitizeArticleParagraphs(req.paragraphs)
        }
        displayParagraphs.forEach { para ->
            Text(
                text = para,
                style = PillowPostTypography.body,
                color = palette.inkPrimary
            )
        }

        req.evidenceAttributionNote?.takeIf { it.isNotBlank() }?.let { note ->
            Text(
                text = note,
                style = PillowPostTypography.caption,
                color = palette.accentGold
            )
        }

        req.deadlineLabel?.let { dl ->
            Text(
                text = "有效截止：$dl",
                style = PillowPostTypography.metadata.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accentCrimson
            )
        }

        req.latestStatus?.takeIf { it.isNotBlank() }?.let { st ->
            Text(
                text = st,
                style = PillowPostTypography.bodyCompact,
                color = palette.inkSecondary
            )
        }

        req.nextAction?.takeIf { it.isNotBlank() }?.let { next ->
            Text(
                text = "建议处理：$next",
                style = PillowPostTypography.bodyCompact.copy(fontWeight = FontWeight.Medium),
                color = palette.accentGold
            )
        }

        if (!isSynthetic) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EditorialOutlineChip(
                    label = if (isHandled) "✓ 已标记处理" else "标记已处理",
                    selected = isHandled,
                    accent = palette.accentSage,
                    palette = palette,
                    onClick = onToggleHandled
                )
                EditorialOutlineChip(
                    label = if (isBookmarked) "★ 已收藏" else "收藏报道",
                    selected = isBookmarked,
                    accent = palette.accentCrimson,
                    palette = palette,
                    onClick = onToggleBookmark
                )
                if (req.eventIds.isNotEmpty() && !req.isCancelledOrResolved) {
                    EditorialOutlineChip(
                        label = if (isFollowed) "✓ 已持续关注（取消）" else "加入持续关注",
                        selected = isFollowed,
                        accent = palette.accentGold,
                        palette = palette,
                        onClick = onToggleFollowUp
                    )
                }
                if (req.isFollowUpArticle && onJumpToPriorIssue != null) {
                    EditorialOutlineChip(
                        label = req.priorIssueNumber?.let { "查看前期报道（第${it}期）" } ?: "查看前期报道",
                        selected = false,
                        accent = palette.inkPrimary,
                        palette = palette,
                        onClick = onJumpToPriorIssue
                    )
                }
            }
        }

        if (actionNotice.isNotBlank()) {
            Text(
                text = actionNotice,
                style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                color = palette.accentSage
            )
        }

        HorizontalDivider(thickness = 0.6.dp, color = palette.ruleHairline)

        val evidenceHeader = when {
            req.purgedCount > 0 -> "原始消息依据（可查 ${evidence.size} / 关联 ${req.totalRelatedCount}）"
            else -> "原始消息依据 (${evidence.size})"
        }
        Text(
            text = evidenceHeader,
            style = PillowPostTypography.kicker,
            color = palette.inkSecondary
        )

        if (req.purgedCount > 0 || req.preRestCount > 0) {
            val hints = buildList {
                if (req.purgedCount > 0) add("其中 ${req.purgedCount} 条关联消息因隐私清理策略或过期已不可见")
                if (req.preRestCount > 0) add("包含 ${req.preRestCount} 条休息前前期背景消息")
            }.joinToString("；")
            Text(
                text = hints,
                style = PillowPostTypography.caption,
                color = palette.accentGold
            )
        }

        if (evidence.isEmpty()) {
            val emptyShape = RoundedCornerShape(12.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(emptyShape)
                    .background(palette.paperSurface, emptyShape)
                    .border(0.5.dp, palette.ruleHairline, emptyShape)
                    .padding(14.dp)
            ) {
                Text(
                    text = if (isSynthetic) {
                        "样报预览模式下未连接真实原始消息。"
                    } else if (req.purgedCount > 0) {
                        "该事项关联的 ${req.purgedCount} 条原始消息已因隐私保留策略被自动清理或用户手动删除，当前无法查看正文内容。"
                    } else {
                        "原始消息已过保留期限、被手动清空或本条未关联原文，当前无法查阅完整原消息。"
                    },
                    style = PillowPostTypography.caption,
                    color = palette.inkMuted
                )
            }
        } else {
            val evidenceShape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(evidenceShape)
                    .background(palette.paperSurface, evidenceShape)
                    .border(0.5.dp, palette.ruleHairline, evidenceShape)
            ) {
                evidence.forEachIndexed { idx, item ->
                    if (idx > 0) {
                        HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${item.sourceAppLabel} · ${item.conversationName} · ${item.senderLabel}",
                                style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.inkPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = item.timeLabel,
                                style = PillowPostTypography.caption,
                                color = palette.inkMuted
                            )
                        }
                        Text(
                            text = item.content,
                            style = PillowPostTypography.bodyCompact,
                            color = palette.inkSecondary
                        )
                        Text(
                            text = "可见性：${item.visibilityLabel}",
                            style = PillowPostTypography.caption,
                            color = palette.inkMuted
                        )
                    }
                }
            }
        }

        if (evidence.isNotEmpty() || !req.guardDecisionSummary.isNullOrBlank()) {
            // Optional collapsible guard decision & wake reasoning separated cleanly from news body
            if (!req.guardDecisionSummary.isNullOrBlank()) {
                var showGuardDetails by remember(req.articleId) { mutableStateOf(false) }
                HorizontalDivider(thickness = 0.6.dp, color = palette.ruleHairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showGuardDetails = !showGuardDetails },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "值守研判与唤醒记录",
                        style = PillowPostTypography.kicker,
                        color = palette.inkMuted
                    )
                    Text(
                        text = if (showGuardDetails) "收起 ▴" else "展开详情 ▾",
                        style = PillowPostTypography.caption,
                        color = palette.inkSecondary
                    )
                }
                if (showGuardDetails) {
                    val cardShape = RoundedCornerShape(12.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                            .background(palette.paperSurface, cardShape)
                            .border(0.5.dp, palette.ruleHairline, cardShape)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = req.guardDecisionSummary,
                            style = PillowPostTypography.caption,
                            color = palette.inkSecondary
                        )
                    }
                }
            }
        }

        if (!isSynthetic) {
            HorizontalDivider(thickness = 0.6.dp, color = palette.ruleHairline)
            Text(
                text = "判断校准与反馈",
                style = PillowPostTypography.kicker,
                color = palette.inkMuted
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EditorialOutlineChip(
                    label = "判断准确",
                    selected = existingFb?.feedbackType == WakeFeedbackType.CORRECT_WAKE,
                    accent = palette.accentSage,
                    palette = palette,
                    onClick = { onSubmitFeedback(WakeFeedbackType.CORRECT_WAKE, null) }
                )
                EditorialOutlineChip(
                    label = "报道不准确 / 误判",
                    selected = existingFb?.feedbackType == WakeFeedbackType.FALSE_WAKE,
                    accent = palette.accentCrimson,
                    palette = palette,
                    onClick = { onSubmitFeedback(WakeFeedbackType.FALSE_WAKE, FeedbackReasonCode.OTHER) }
                )
                EditorialOutlineChip(
                    label = "漏报重要事项",
                    selected = existingFb?.feedbackType == WakeFeedbackType.MISSED_WAKE,
                    accent = palette.accentGold,
                    palette = palette,
                    onClick = { onSubmitFeedback(WakeFeedbackType.MISSED_WAKE, FeedbackReasonCode.SHOULD_HAVE_REMINDED) }
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
    }
}

@Composable
private fun EditorialOutlineChip(
    label: String,
    selected: Boolean,
    accent: androidx.compose.ui.graphics.Color,
    palette: PillowPostPalette,
    onClick: () -> Unit
) {
    val chipShape = RoundedCornerShape(8.dp)
    Text(
        text = label,
        style = PillowPostTypography.caption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
        color = if (selected) accent else palette.inkSecondary,
        modifier = Modifier
            .clip(chipShape)
            .background(if (selected) accent.copy(alpha = 0.10f) else palette.paperSurface, chipShape)
            .border(
                width = 0.7.dp,
                color = if (selected) accent else palette.ruleHairline,
                shape = chipShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp)
    )
}

@Preview(name = "12. 文章证据详情", widthDp = 390, heightDp = 760, showBackground = true)
@Composable
private fun PreviewArticleDetailSheet() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        val palette = LocalPillowPostPalette.current
        Box(modifier = Modifier.background(palette.paperElevated)) {
            ArticleDetailSheetContent(
                req = ArticleDetailRequest(
                    title = "实验报告提交时间延后至今日下午三点",
                    category = "校园要闻",
                    sourceLabel = "软件工程一班群 · 张老师",
                    articleId = "preview-lead-1",
                    conversationId = "c1",
                    eventIds = listOf("ev-report"),
                    evidenceIds = listOf("m1", "m2"),
                    paragraphs = listOf("任课老师昨晚公布实验报告安排，并于今晨将原定上午九点的截止时间延后至下午三点。"),
                    latestStatus = "最新有效截止：今日 15:00 前提交。",
                    nextAction = "如尚未完成，可在上午安排时间处理。",
                    deadlineLabel = "12月16日 15:00"
                ),
                evidence = listOf(
                    NewspaperEvidenceItem(
                        messageId = "m1",
                        sourceAppLabel = "微信",
                        conversationName = "软件工程一班群",
                        senderLabel = "张老师",
                        content = "各位同学，实验报告截止时间统一延后至今天下午 15:00，模板不变。",
                        visibilityLabel = "完整可见",
                        timeLabel = "12-16 06:30"
                    )
                ),
                isSynthetic = false,
                isBookmarked = true,
                isHandled = false,
                isFollowed = false,
                feedbackRecords = emptyList(),
                actionNotice = "",
                palette = palette,
                onToggleBookmark = {},
                onToggleHandled = {},
                onToggleFollowUp = {},
                onSubmitFeedback = { _, _ -> },
                onClose = {}
            )
        }
    }
}
