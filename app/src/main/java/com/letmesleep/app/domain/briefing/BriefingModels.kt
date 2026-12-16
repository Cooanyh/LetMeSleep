package com.letmesleep.app.domain.briefing

import com.letmesleep.app.domain.analysis.FlexibleStringListSerializer
import com.letmesleep.app.domain.policy.RestMode
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
enum class BriefingThemeMode(val label: String) {
    FOLLOW_SYSTEM("跟随系统"),
    DAY_PAPER("日间纸张"),
    NIGHT_INK("夜间油墨");

    companion object {
        fun fromName(raw: String?): BriefingThemeMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FOLLOW_SYSTEM
    }
}

@Serializable
enum class BriefingReadingMode(val label: String) {
    QUICK("速读"),
    STANDARD("标准"),
    DEEP("详读");

    companion object {
        fun fromName(raw: String?): BriefingReadingMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: STANDARD
    }
}

enum class BriefingGenerationState {
    PENDING,
    LOCAL_READY,
    AI_GENERATING,
    AI_READY,
    LOCAL_FALLBACK,
    FAILED
}

enum class BriefingGenerationSource {
    LOCAL,
    AI,
    LOCAL_FALLBACK
}

@Serializable
enum class EventChangeKind(val label: String) {
    NEW_REQUIREMENT("新增要求"),
    SUPPLEMENT("补充说明"),
    MODIFIED_REQUIREMENT("修改要求"),
    EXPLICIT_REPLACEMENT("明确替代"),
    CANCELLED("取消事件"),
    RESTORED("恢复事件"),
    UNCONFIRMED("尚未确认"),
    CONFLICT("存在冲突")
}

@Serializable
data class BriefingArticle(
    val articleId: String,
    val title: String,
    val subtitle: String? = null,
    val category: String,
    val changeLabel: String? = null,
    val sourceLabel: String = "",
    val timeLabel: String = "",
    val leadText: String? = null,
    val paragraphs: List<String> = emptyList(),
    val latestStatus: String? = null,
    val userRelation: String? = null,
    val nextAction: String? = null,
    val evidenceAttributionNote: String? = null,
    val guardDecisionSummary: String? = null,
    val hasInsufficientContent: Boolean = false,
    val deadlineLabel: String? = null,
    val deadlineAtIso: String? = null,
    val deadlinePassedUnconfirmed: Boolean = false,
    val isUrgent: Boolean = false,
    val isCancelledOrResolved: Boolean = false,
    val isLeadStory: Boolean = false,
    val isFollowUpArticle: Boolean = false,
    val followUpId: String? = null,
    val priorIssueNumber: Int? = null,
    val priorSessionId: String? = null,
    val totalRelatedMessageCount: Int = 0,
    val viewableEvidenceCount: Int = 0,
    val purgedEvidenceCount: Int = 0,
    val preRestMessageCount: Int = 0,
    val conversationId: String? = null,
    val eventIds: List<String> = emptyList(),
    val evidenceIds: List<String> = emptyList(),
    val uncertainties: List<String> = emptyList()
) {
    fun effectiveRelatedCount(): Int =
        if (totalRelatedMessageCount > 0) totalRelatedMessageCount else evidenceIds.size

    fun effectiveViewableCount(): Int =
        if (totalRelatedMessageCount > 0 || purgedEvidenceCount > 0) viewableEvidenceCount else evidenceIds.size
}

@Serializable
data class BriefingSection(
    val sectionId: String,
    val title: String,
    val articles: List<BriefingArticle>
)

@Serializable
data class BriefingTimelineStep(
    val timeLabel: String,
    val description: String,
    val isSuperseded: Boolean = false,
    val isLatestEffective: Boolean = false,
    val evidenceMessageId: String? = null,
    val changeKind: EventChangeKind = EventChangeKind.NEW_REQUIREMENT,
    val supersededTargetLabel: String? = null
)

@Serializable
data class BriefingEventTimeline(
    val eventId: String,
    val title: String,
    val sourceLabel: String,
    val finalEffectiveStatus: String,
    val isCancelled: Boolean = false,
    val isResolved: Boolean = false,
    val hasConflict: Boolean = false,
    val isExpandedByDefault: Boolean = false,
    val collapsedSummary: String = "",
    val steps: List<BriefingTimelineStep>,
    val evidenceIds: List<String> = emptyList()
)

@Serializable
data class BriefingShortNewsItem(
    val id: String,
    val source: String,
    val summary: String,
    val timeLabel: String = "",
    val messageCount: Int = 1,
    val conversationId: String? = null,
    val evidenceIds: List<String> = emptyList()
)

@Serializable
data class BriefingTodoItem(
    val eventId: String,
    val conversationId: String,
    val title: String,
    val sourceLabel: String,
    val urgencyTag: String, // "今日必办" | "即将到期" | "需回复" | "已改期" | "稍后处理"
    val status: String, // OPEN | UPDATED | RESOLVED | CANCELLED
    val deadlineLabel: String? = null,
    val deadlineAtIso: String? = null,
    val deadlinePassedUnconfirmed: Boolean = false,
    val latestEffectiveSummary: String,
    val wakeRecordLabel: String? = null,
    val estimatedMinutes: Int? = null,
    val evidenceIds: List<String> = emptyList(),
    val isUrgent: Boolean = false
)

@Serializable
data class BriefingOverviewMetrics(
    val capturedMessageCount: Int = 0,
    val organizedEventCount: Int = 0,
    val articleCount: Int = 0,
    val shortNewsCount: Int = 0,
    val todoCount: Int = 0
)

@Serializable
data class BriefingUrgentAlert(
    val label: String,
    val targetArticleId: String
)

@Serializable
data class BriefingGuardNote(
    val restDurationMillis: Long,
    val capturedMessageCount: Int,
    val organizedEventCount: Int,
    val actualWakeCount: Int,
    val hasCoverageGaps: Boolean,
    val coverageGapSummaries: List<String> = emptyList(),
    val aiFallbackUsed: Boolean = false,
    val incompleteAnalysisCount: Int = 0,
    val summarySentence: String,
    val honestyFootnote: String
)

@Serializable
data class BriefingContent(
    val schemaVersion: Int = 1,
    val headline: String,
    val introduction: String,
    val isQuietEdition: Boolean = false,
    val isCompactSingleMessage: Boolean = false,
    val overviewMetrics: BriefingOverviewMetrics? = null,
    val urgentAlert: BriefingUrgentAlert? = null,
    val leadArticles: List<BriefingArticle> = emptyList(),
    val timelines: List<BriefingEventTimeline> = emptyList(),
    val sections: List<BriefingSection> = emptyList(),
    val shortNews: List<BriefingShortNewsItem> = emptyList(),
    val todos: List<BriefingTodoItem> = emptyList(),
    val guardNote: BriefingGuardNote,
    val closingNote: String,
    val editorialNotice: String? = null,
    val validationScopeSummary: String? = null
) {
    fun resolvedOverviewMetrics(): BriefingOverviewMetrics =
        overviewMetrics?.let { m ->
            m.copy(
                organizedEventCount = if (m.organizedEventCount > 0) m.organizedEventCount else guardNote.organizedEventCount,
                shortNewsCount = if (m.shortNewsCount > 0) m.shortNewsCount else shortNews.size
            )
        } ?: BriefingOverviewMetrics(
            capturedMessageCount = guardNote.capturedMessageCount,
            organizedEventCount = guardNote.organizedEventCount,
            articleCount = leadArticles.size + sections.sumOf { it.articles.size },
            shortNewsCount = shortNews.size,
            todoCount = todos.count { it.status !in setOf("CANCELLED", "RESOLVED") }
        )
}

data class BriefingIssue(
    val sessionId: String,
    val issueNumber: Int,
    val publicationDateIso: String,
    val yearMonth: String,
    val restMode: RestMode,
    val editionLabel: String,
    val greetingText: String,
    val restStartAtMillis: Long,
    val restEndAtMillis: Long,
    val generatedAtMillis: Long,
    val generationState: BriefingGenerationState,
    val generationSource: BriefingGenerationSource,
    val content: BriefingContent,
    val isBookmarked: Boolean = false,
    val isRead: Boolean = false,
    val autoPresentedAtMillis: Long? = null,
    val scrollAnchorIndex: Int = 0,
    val generationRevision: Int = 1,
    val lastError: String? = null,
    val updatedAtMillis: Long = generatedAtMillis,
    val isSyntheticPreview: Boolean = false
)

@Serializable
data class BriefingAiDraft(
    val schemaVersion: Int = 1,
    val sessionId: String = "",
    val headline: String = "",
    val introduction: String = "",
    val leadArticles: List<BriefingAiArticleDraft> = emptyList(),
    val sections: List<BriefingAiSectionDraft> = emptyList(),
    val shortNews: List<BriefingAiShortNewsDraft> = emptyList(),
    val closingNote: String = ""
)

@Serializable
data class BriefingAiArticleDraft(
    val title: String = "",
    val subtitle: String? = null,
    val category: String = "",
    val sourceLabel: String? = null,
    val timeLabel: String? = null,
    val leadText: String? = null,
    val latestStatus: String? = null,
    val userRelation: String? = null,
    val nextAction: String? = null,
    @Serializable(with = FlexibleStringListSerializer::class)
    val paragraphs: List<String> = emptyList(),
    @Serializable(with = FlexibleStringListSerializer::class)
    val eventIds: List<String> = emptyList(),
    @Serializable(with = FlexibleStringListSerializer::class)
    val evidenceIds: List<String> = emptyList(),
    @Serializable(with = FlexibleStringListSerializer::class)
    val uncertainties: List<String> = emptyList()
)

@Serializable
data class BriefingAiSectionDraft(
    val title: String = "",
    val articles: List<BriefingAiArticleDraft> = emptyList()
)

@Serializable
data class BriefingAiShortNewsDraft(
    val source: String = "",
    val summary: String = "",
    @Serializable(with = FlexibleStringListSerializer::class)
    val evidenceIds: List<String> = emptyList()
)

/**
 * Computes consistent Chinese edition metadata and greetings anchored at the time of issue creation.
 */
object BriefingEditionResolver {
    private val dateIsoFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val yearMonthFmt = DateTimeFormatter.ofPattern("yyyy-MM")
    private val chineseDateFmt = DateTimeFormatter.ofPattern("yyyy年M月d日 EEEE", Locale.CHINA)
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun resolveEditionLabel(restMode: RestMode, endAtMillis: Long, zoneId: ZoneId): String {
        if (restMode == RestMode.NIGHT) return "夜间睡眠版"
        val hour = Instant.ofEpochMilli(endAtMillis).atZone(zoneId).hour
        return when (hour) {
            in 11..13 -> "午间小憩版"
            in 14..16 -> "午后小憩版"
            in 17..20 -> "傍晚休息版"
            else -> "临时休息版"
        }
    }

    fun resolveGreeting(endAtMillis: Long, zoneId: ZoneId): String {
        val zdt = Instant.ofEpochMilli(endAtMillis).atZone(zoneId)
        val totalMinutes = zdt.hour * 60 + zdt.minute
        return when {
            totalMinutes in (5 * 60) until (9 * 60) -> "早上好"
            totalMinutes in (9 * 60) until (11 * 60 + 30) -> "上午好"
            totalMinutes in (11 * 60 + 30) until (13 * 60 + 30) -> "中午好"
            totalMinutes in (13 * 60 + 30) until (17 * 60 + 30) -> "下午好"
            totalMinutes in (17 * 60 + 30) until (19 * 60 + 30) -> "傍晚好"
            else -> "晚上好"
        }
    }

    fun formatIssueNumber(issueNumber: Int): String =
        String.format(Locale.US, "总第%03d期", issueNumber.coerceAtLeast(1))

    fun formatShortIssueNumber(issueNumber: Int): String =
        String.format(Locale.US, "第%03d期", issueNumber.coerceAtLeast(1))

    fun formatPublicationDateIso(endAtMillis: Long, zoneId: ZoneId): String =
        Instant.ofEpochMilli(endAtMillis).atZone(zoneId).format(dateIsoFmt)

    fun formatYearMonth(endAtMillis: Long, zoneId: ZoneId): String =
        Instant.ofEpochMilli(endAtMillis).atZone(zoneId).format(yearMonthFmt)

    fun formatChinesePublicationDate(publicationDateIso: String): String {
        val date = runCatching { LocalDate.parse(publicationDateIso, dateIsoFmt) }.getOrNull()
            ?: return publicationDateIso
        return date.format(chineseDateFmt)
    }

    fun formatRestRange(startAtMillis: Long, endAtMillis: Long, zoneId: ZoneId): String {
        val s = Instant.ofEpochMilli(startAtMillis).atZone(zoneId).format(clockFmt)
        val e = Instant.ofEpochMilli(endAtMillis).atZone(zoneId).format(clockFmt)
        return "$s—$e"
    }
}
