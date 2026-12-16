package com.letmesleep.app.domain.briefing

import java.time.ZoneId

sealed interface BriefingValidationResult {
    data class Valid(val content: BriefingContent) : BriefingValidationResult
    data class Invalid(val errors: List<String>) : BriefingValidationResult
}

/**
 * Validates AI-generated Pillow Post drafts against strict session scope,
 * evidence allowlists, injection/HTML safety, and local factual truth.
 */
class BriefingValidator {

    fun validateAndBindFacts(
        ctx: BriefingSessionContext,
        draft: BriefingAiDraft,
        localBaseline: BriefingContent,
        zoneId: ZoneId = ZoneId.systemDefault(),
        referenceNowMillis: Long = ctx.endAtMillis
    ): BriefingValidationResult {
        val errors = mutableListOf<String>()

        if (draft.schemaVersion != 1) {
            errors += "schemaVersion must be 1"
        }
        if (draft.sessionId != ctx.sessionId) {
            errors += "sessionId mismatch"
        }
        if (draft.headline.isBlank()) {
            errors += "headline is blank"
        }
        if (draft.introduction.isBlank()) {
            errors += "introduction is blank"
        }
        if (errors.isNotEmpty()) {
            return BriefingValidationResult.Invalid(errors)
        }

        val allTextToCheck = buildList {
            add(draft.headline)
            add(draft.introduction)
            add(draft.closingNote)
            draft.leadArticles.forEach { a ->
                add(a.title); a.subtitle?.let(::add); add(a.category)
                a.sourceLabel?.let(::add); a.timeLabel?.let(::add)
                a.leadText?.let(::add); a.latestStatus?.let(::add)
                a.userRelation?.let(::add); a.nextAction?.let(::add)
                addAll(a.paragraphs); addAll(a.uncertainties)
            }
            draft.sections.forEach { s ->
                add(s.title)
                s.articles.forEach { a ->
                    add(a.title); a.subtitle?.let(::add); add(a.category)
                    a.sourceLabel?.let(::add); a.timeLabel?.let(::add)
                    a.leadText?.let(::add); a.latestStatus?.let(::add)
                    a.userRelation?.let(::add); a.nextAction?.let(::add)
                    addAll(a.paragraphs); addAll(a.uncertainties)
                }
            }
            draft.shortNews.forEach { n ->
                add(n.source); add(n.summary)
            }
        }
        if (allTextToCheck.any { containsUnsafeExecutableOrMarkup(it) || containsInternalLeakage(it) }) {
            return BriefingValidationResult.Invalid(listOf("unsafe script/html/intent or internal field leakage detected"))
        }

        val allowedEventIds = ctx.cloudAllowedEventIds
        val allowedEvidenceIds = ctx.cloudAllowedMessageIds
        val eventById = ctx.events.associateBy { it.eventId }
        val eventIdsByEvidenceId = buildMap<String, MutableList<String>> {
            ctx.events.forEach { ev ->
                ev.evidenceMessageIds.forEach { mid ->
                    getOrPut(mid) { mutableListOf() }.add(ev.eventId)
                }
            }
        }
        val msgById = ctx.messages.associateBy { it.messageId }
        val localArticleByEventId = (localBaseline.leadArticles + localBaseline.sections.flatMap { it.articles })
            .flatMap { art -> art.eventIds.map { eid -> eid to art } }
            .toMap()

        val usedArticleIds = mutableSetOf<String>()
        val usedEventIds = mutableSetOf<String>()

        fun sanitizeArticle(raw: BriefingAiArticleDraft, isLead: Boolean, index: Int): BriefingArticle? {
            val title = raw.title.trim().take(60)
            if (title.isBlank()) return null

            // Reject any reference to events or evidence outside this session
            if (raw.eventIds.any { it !in allowedEventIds }) return null
            if (raw.evidenceIds.any { it !in allowedEvidenceIds }) return null

            val claimedEventIds = raw.eventIds.distinct()
            val verifiedEvidenceIds = if (raw.evidenceIds.isNotEmpty()) {
                raw.evidenceIds.distinct()
            } else {
                claimedEventIds.flatMap { eid -> eventById[eid]?.evidenceMessageIds.orEmpty() }
                    .filter { it in allowedEvidenceIds }
                    .distinct()
            }

            // BRI-01 & BRI-04: Derive all owning events from referenced evidences as well as claimed eventIds
            val inferredEventIds = verifiedEvidenceIds
                .flatMap { mid -> eventIdsByEvidenceId[mid].orEmpty() }
                .filter { it in allowedEventIds }
            val verifiedEventIds = (claimedEventIds + inferredEventIds).distinct()

            // Do not allow ungrounded lead/section articles when session has events/messages
            if (verifiedEventIds.isEmpty() && verifiedEvidenceIds.isEmpty()) {
                return null
            }
            // BRI-03: Prevent duplicate articles covering the exact same already-covered events
            if (verifiedEventIds.isNotEmpty() && verifiedEventIds.all { it in usedEventIds }) {
                return null
            }

            val linkedEventsRaw = verifiedEventIds.mapNotNull { eventById[it] }
            val linkedEvents = linkedEventsRaw.sortedWith(
                compareBy<BriefingSourceEvent> { it.status in setOf("CANCELLED", "RESOLVED") }
                    .thenByDescending { riskWeight(it.risk) }
            )
            val linkedMessages = verifiedEvidenceIds.mapNotNull { msgById[it] }
            val primaryEvent = linkedEvents.firstOrNull()
            val convId = primaryEvent?.conversationId ?: linkedMessages.firstOrNull()?.conversationId
            val localMatches = linkedEvents.mapNotNull { localArticleByEventId[it.eventId] }.distinctBy { it.articleId }
            val localMatch = localMatches.firstOrNull()

            // Trusted local truth overrides AI guesses on cancellation, deadlines, expiry, follow-up, and urgency
            val allCancelledOrResolved = linkedEvents.isNotEmpty() &&
                linkedEvents.all { it.status in setOf("CANCELLED", "RESOLVED") }
            val anyCancelled = linkedEvents.any { it.status == "CANCELLED" }
            val anyActiveCancelled = linkedEvents.any { it.status == "CANCELLED" } && !linkedEvents.any { it.status !in setOf("CANCELLED", "RESOLVED") }
            val activeEventWithDeadline = linkedEvents
                .firstOrNull { it.status !in setOf("CANCELLED", "RESOLVED") && (it.completionDeadlineAtIso ?: it.interventionDeadlineAtIso) != null }
            val trustedDeadlineIso = activeEventWithDeadline?.let { it.completionDeadlineAtIso ?: it.interventionDeadlineAtIso }
            val trustedDeadline = localMatches.firstOrNull { it.deadlineLabel != null }?.deadlineLabel
                ?: trustedDeadlineIso?.let { com.letmesleep.app.ui.components.UiFormatters.formatIsoToFriendlyLocal(it, zoneId) }
            val deadlinePassed = EventProgressionAnalyzer.isDeadlinePassed(trustedDeadlineIso, referenceNowMillis)

            val enforcedStatus = when {
                localMatches.any { m -> m.uncertainties.any { it.contains("冲突") } } ->
                    localMatches.first { m -> m.uncertainties.any { it.contains("冲突") } }.latestStatus
                allCancelledOrResolved && anyCancelled -> "该事项已确认取消，原安排不再执行。"
                allCancelledOrResolved -> "该事项已处理完成，无需再次跟进。"
                anyActiveCancelled -> "关联事项已取消，其余仍待跟进。"
                deadlinePassed && trustedDeadline != null -> "原定截止时间（$trustedDeadline）已过，处理状态待确认。"
                else -> raw.latestStatus?.trim()?.take(100)?.takeIf { it.isNotBlank() }
            }
            val enforcedNextAction = when {
                allCancelledOrResolved -> null
                deadlinePassed && trustedDeadline != null -> "原截止时间（$trustedDeadline）已过，处理状态待确认，建议核对当前是否已处理。"
                else -> raw.nextAction?.trim()?.take(120)?.takeIf { it.isNotBlank() }
            }

            val cleanParagraphs = raw.paragraphs
                .map { it.trim().take(280) }
                .filter { it.isNotBlank() }
                .take(5)
                .ifEmpty { return null }

            val distinctLinkedEvidenceInSession = linkedEvents.flatMap { it.evidenceMessageIds }
                .distinct()
                .count { it in msgById }
                .coerceAtLeast(linkedMessages.size)
            val purgedCount = linkedEvents.maxOfOrNull { ev ->
                val expectedTotal = ctx.totalEventLinkedEvidenceCount[ev.eventId] ?: ev.evidenceMessageIds.size
                val inSessionForEvent = ev.evidenceMessageIds.distinct().count { it in msgById }
                (expectedTotal - inSessionForEvent).coerceAtLeast(0)
            } ?: 0
            val totalLinkedCount = distinctLinkedEvidenceInSession + purgedCount
            val viewableCount = linkedMessages.count { it.visibility != "MISSING" && it.content.isNotBlank() }
            val preRestCount = linkedMessages.count { it.receivedAtMillis < ctx.startAtMillis }
            val mergedUncertainties = buildList {
                localMatches.forEach { addAll(it.uncertainties) }
                addAll(raw.uncertainties.map { it.trim().take(120) }.filter { it.isNotBlank() })
            }.distinct().take(6)

            val baseArticleId = localMatch?.articleId
                ?: if (isLead) "ai:lead:$index" else "ai:sec:${raw.category}:$index"
            var uniqueArticleId = baseArticleId
            var suffix = 2
            while (uniqueArticleId in usedArticleIds) {
                uniqueArticleId = "$baseArticleId#$suffix"
                suffix++
            }
            usedArticleIds.add(uniqueArticleId)
            usedEventIds.addAll(verifiedEventIds)

            val trustedSourceLabel = localMatch?.sourceLabel?.takeIf { it.isNotBlank() }
                ?: primaryEvent?.conversationLabel?.takeIf { it.isNotBlank() }
                ?: linkedMessages.firstOrNull()?.conversationLabel?.takeIf { it.isNotBlank() }
                ?: raw.sourceLabel?.trim()?.take(50).orEmpty()
            val trustedTimeLabel = localMatch?.timeLabel?.takeIf { it.isNotBlank() }
                ?: raw.timeLabel?.trim()?.take(30).orEmpty()

            return BriefingArticle(
                articleId = uniqueArticleId,
                title = title,
                subtitle = raw.subtitle?.trim()?.take(80)?.takeIf { it.isNotBlank() },
                category = localMatch?.takeIf { it.isFollowUpArticle }?.category
                    ?: raw.category.trim().take(24).ifBlank { "综合动态" },
                changeLabel = localMatch?.changeLabel,
                sourceLabel = trustedSourceLabel,
                timeLabel = trustedTimeLabel,
                leadText = raw.leadText?.trim()?.take(140)?.takeIf { it.isNotBlank() },
                paragraphs = cleanParagraphs,
                latestStatus = enforcedStatus,
                userRelation = null,
                nextAction = enforcedNextAction,
                evidenceAttributionNote = localMatch?.evidenceAttributionNote,
                guardDecisionSummary = localMatch?.guardDecisionSummary,
                hasInsufficientContent = localMatches.any { it.hasInsufficientContent },
                deadlineLabel = trustedDeadline,
                deadlineAtIso = trustedDeadlineIso,
                deadlinePassedUnconfirmed = deadlinePassed && !allCancelledOrResolved,
                isUrgent = !allCancelledOrResolved && linkedEvents.any {
                    it.status !in setOf("CANCELLED", "RESOLVED") && it.risk in setOf("CRITICAL", "HIGH")
                },
                isCancelledOrResolved = allCancelledOrResolved,
                isLeadStory = isLead,
                isFollowUpArticle = localMatches.any { it.isFollowUpArticle },
                followUpId = localMatch?.followUpId,
                priorIssueNumber = localMatch?.priorIssueNumber,
                priorSessionId = localMatch?.priorSessionId,
                totalRelatedMessageCount = totalLinkedCount,
                viewableEvidenceCount = viewableCount,
                purgedEvidenceCount = purgedCount,
                preRestMessageCount = preRestCount,
                conversationId = convId,
                eventIds = verifiedEventIds,
                evidenceIds = verifiedEvidenceIds,
                uncertainties = mergedUncertainties
            )
        }

        // Reject whole response if AI explicitly attempted cross-session/forged IDs
        val allClaimedEvents = draft.leadArticles.flatMap { it.eventIds } +
            draft.sections.flatMap { s -> s.articles.flatMap { it.eventIds } }
        val allClaimedEvidences = draft.leadArticles.flatMap { it.evidenceIds } +
            draft.sections.flatMap { s -> s.articles.flatMap { it.evidenceIds } } +
            draft.shortNews.flatMap { it.evidenceIds }

        if (allClaimedEvents.any { it !in allowedEventIds }) {
            return BriefingValidationResult.Invalid(listOf("eventId outside session or blocked conversation"))
        }
        if (allClaimedEvidences.any { it !in allowedEvidenceIds }) {
            return BriefingValidationResult.Invalid(listOf("evidenceId outside session or blocked conversation"))
        }

        // Preserve any blocked-conversation content purely from localBaseline so nothing is lost
        val blockedShortNews = if (ctx.blockedConversationIds.isNotEmpty()) {
            localBaseline.shortNews.filter { it.conversationId in ctx.blockedConversationIds }
        } else {
            emptyList()
        }
        val blockedArticles = if (ctx.blockedConversationIds.isNotEmpty()) {
            (localBaseline.leadArticles + localBaseline.sections.flatMap { it.articles })
                .filter { it.conversationId in ctx.blockedConversationIds }
        } else {
            emptyList()
        }

        val leadArticles = draft.leadArticles
            .mapIndexedNotNull { idx, a -> sanitizeArticle(a, isLead = true, index = idx) }
            .take(3)

        val sections = draft.sections.mapIndexedNotNull { sIdx, sec ->
            val secTitle = sec.title.trim().take(24)
            if (secTitle.isBlank()) return@mapIndexedNotNull null
            val articles = sec.articles
                .mapIndexedNotNull { aIdx, a -> sanitizeArticle(a, isLead = false, index = sIdx * 10 + aIdx) }
                .take(6)
            if (articles.isEmpty()) null else BriefingSection(
                sectionId = "ai:sec:$sIdx",
                title = secTitle,
                articles = articles
            )
        }.take(6)

        val aiShortBudget = (12 - blockedShortNews.size).coerceAtLeast(0)
        val shortNews = draft.shortNews.mapIndexedNotNull { idx, item ->
            val src = item.source.trim().take(40)
            val sum = item.summary.trim().take(160)
            if (src.isBlank() || sum.isBlank()) return@mapIndexedNotNull null
            val evIds = item.evidenceIds.filter { it in allowedEvidenceIds }.distinct()
            if (evIds.isEmpty() && allowedEvidenceIds.isNotEmpty()) return@mapIndexedNotNull null
            val convId = evIds.firstOrNull()?.let { msgById[it]?.conversationId }
            BriefingShortNewsItem(
                id = "ai:short:$idx",
                source = src,
                summary = sum,
                messageCount = evIds.size.coerceAtLeast(1),
                conversationId = convId,
                evidenceIds = evIds
            )
        }.take(aiShortBudget)

        // If session had cloud-allowed messages/events, require at least one grounded piece of news
        if (allowedEvidenceIds.isNotEmpty() && leadArticles.isEmpty() && sections.isEmpty() && shortNews.isEmpty()) {
            return BriefingValidationResult.Invalid(listOf("AI output dropped all grounded items"))
        }

        // BRI-02: Never let AI silently drop uncancelled local high-risk/urgent baseline articles
        val coveredAiEvents = (leadArticles + sections.flatMap { it.articles })
            .flatMap { it.eventIds }
            .toSet()
        val missingLocalUrgent = (localBaseline.leadArticles + localBaseline.sections.flatMap { it.articles })
            .filter { art ->
                art.conversationId !in ctx.blockedConversationIds &&
                    art.isUrgent &&
                    !art.isCancelledOrResolved &&
                    art.eventIds.none { it in coveredAiEvents } &&
                    art.articleId !in usedArticleIds
            }
        val restoredLeads = (leadArticles + missingLocalUrgent.filter { it.isLeadStory })
            .distinctBy { it.articleId }
            .take(4)
        val extraUrgentForSection = missingLocalUrgent.filter { art -> restoredLeads.none { it.articleId == art.articleId } }

        val finalSections = buildList {
            addAll(sections)
            if (extraUrgentForSection.isNotEmpty()) {
                add(
                    BriefingSection(
                        sectionId = "local:urgent:restored",
                        title = "重点关注（本地安全补回）",
                        articles = extraUrgentForSection
                    )
                )
            }
            if (blockedArticles.isNotEmpty()) {
                add(
                    BriefingSection(
                        sectionId = "local:blocked:sec",
                        title = "仅本地整理",
                        articles = blockedArticles
                    )
                )
            }
        }

        // BRI-07: Enforce coverage-gap honesty across headline, introduction, and closingNote
        val hasGaps = ctx.coverageGaps.isNotEmpty()
        val safeHeadline = if (hasGaps && containsCalmDenial(draft.headline)) {
            localBaseline.headline
        } else {
            draft.headline.trim().take(80)
        }
        val safeIntroduction = if (hasGaps && containsCalmDenial(draft.introduction)) {
            localBaseline.introduction
        } else {
            draft.introduction.trim().take(320)
        }
        val rawClosing = draft.closingNote.trim().take(100)
        val safeClosing = if (rawClosing.isBlank() || (hasGaps && containsCalmDenial(rawClosing))) {
            localBaseline.closingNote
        } else {
            rawClosing
        }

        val allArticles = restoredLeads + finalSections.flatMap { it.articles }
        val finalShortNews = (shortNews + blockedShortNews).distinctBy { it.id }.take(12)
        val activeTodoCount = localBaseline.todos.count { it.status !in setOf("CANCELLED", "RESOLVED") }
        val firstUrgent = allArticles.firstOrNull { it.isUrgent && !it.isCancelledOrResolved }

        val boundContent = BriefingContent(
            schemaVersion = 1,
            headline = safeHeadline,
            introduction = safeIntroduction,
            isQuietEdition = localBaseline.isQuietEdition,
            isCompactSingleMessage = localBaseline.isCompactSingleMessage,
            overviewMetrics = BriefingOverviewMetrics(
                capturedMessageCount = localBaseline.guardNote.capturedMessageCount,
                organizedEventCount = localBaseline.guardNote.organizedEventCount,
                articleCount = allArticles.size,
                shortNewsCount = finalShortNews.size,
                todoCount = activeTodoCount
            ),
            urgentAlert = firstUrgent?.let {
                BriefingUrgentAlert(
                    label = "优先关注：${it.title}",
                    targetArticleId = it.articleId
                )
            },
            leadArticles = restoredLeads,
            timelines = localBaseline.timelines,
            sections = finalSections,
            shortNews = finalShortNews,
            todos = localBaseline.todos,
            guardNote = localBaseline.guardNote,
            closingNote = safeClosing,
            editorialNotice = if (ctx.blockedConversationIds.isNotEmpty()) {
                "部分设密或禁止云端的会话仅在本地完成整理。"
            } else null,
            validationScopeSummary = "AI 辅助编辑并通过本地事实验证（会话归属、证据白名单、本地截止与取消状态对齐）。"
        )

        return BriefingValidationResult.Valid(boundContent)
    }

    private fun riskWeight(risk: String): Int = when (risk) {
        "CRITICAL" -> 4
        "HIGH" -> 3
        "MEDIUM" -> 2
        "LOW" -> 1
        else -> 0
    }

    private fun containsCalmDenial(text: String): Boolean {
        return text.contains("一切平静") ||
            text.contains("没有任何消息") ||
            text.contains("风平浪静") ||
            text.contains("毫无动态") ||
            text.contains("未错过任何消息") ||
            text.contains("全程无遗漏")
    }

    private fun containsUnsafeExecutableOrMarkup(text: String): Boolean {
        val compact = text
            .replace(Regex("""[\u0000-\u0020]+"""), "")
            .lowercase()
        return compact.contains("<script") ||
            compact.contains("javascript:") ||
            compact.contains("vbscript:") ||
            compact.contains("data:text/html") ||
            compact.contains("intent://") ||
            compact.contains("<iframe") ||
            compact.contains("onclick=") ||
            compact.contains("onerror=")
    }

    private fun containsInternalLeakage(text: String): Boolean {
        return text.contains("IGNORE_TO_SUMMARY") ||
            text.contains("DEFER_TO_SESSION_END") ||
            text.contains("SCHEDULE_WAKE") ||
            text.contains("WAKE_IMMEDIATE") ||
            text.contains("resolutionEvidenceIds") ||
            text.contains("matchedEventId") ||
            text.contains("AI判定风险较高") ||
            text.contains("保守起见立即响铃") ||
            text.contains("命中高风险规则") ||
            text.contains("本地兜底分析") ||
            text.contains("schemaVersion") ||
            text.contains("\"eventIds\"") ||
            text.contains("\"evidenceIds\"")
    }
}
