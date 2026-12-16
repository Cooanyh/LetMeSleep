package com.letmesleep.app.domain.briefing

import com.letmesleep.app.domain.analysis.AiTokenUsage
import java.time.ZoneId

sealed interface BriefingAiResult {
    data class Success(
        val draft: BriefingAiDraft,
        val modelUsed: String,
        val tokenUsage: AiTokenUsage? = null
    ) : BriefingAiResult

    data class Failure(
        val reason: String,
        val skippedDueToPrivacyOrBudget: Boolean = false
    ) : BriefingAiResult
}

interface BriefingEditorialProvider {
    suspend fun composeEditorial(
        ctx: BriefingSessionContext,
        localBaseline: BriefingContent
    ): BriefingAiResult
}

data class BriefingEditorialOutcome(
    val content: BriefingContent,
    val source: BriefingGenerationSource,
    val state: BriefingGenerationState,
    val modelUsed: String = "local-editorial",
    val tokenUsage: AiTokenUsage? = null,
    val errorMessage: String? = null
)

class BriefingEditorialEngine(
    private val editorialProvider: BriefingEditorialProvider? = null,
    private val validator: BriefingValidator = BriefingValidator()
) {
    suspend fun compose(
        ctx: BriefingSessionContext,
        issueNumber: Int,
        allowAiEditorial: Boolean,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): BriefingEditorialOutcome {
        val baseline = LocalBriefingGenerator.generate(
            ctx = ctx,
            issueNumber = issueNumber,
            zoneId = zoneId
        )

        // Quiet editions (0 messages, 0 events) and single-message editions don't need cloud editorial cost
        if (ctx.messages.isEmpty() && ctx.events.isEmpty()) {
            return BriefingEditorialOutcome(
                content = baseline,
                source = BriefingGenerationSource.LOCAL,
                state = BriefingGenerationState.LOCAL_READY
            )
        }

        val hasCloudEligibleContent = ctx.cloudAllowedMessageIds.isNotEmpty() || ctx.cloudAllowedEventIds.isNotEmpty()
        if (!allowAiEditorial || editorialProvider == null || ctx.privacyLevel == "LOCAL_ONLY" || !hasCloudEligibleContent) {
            return BriefingEditorialOutcome(
                content = baseline.copy(
                    editorialNotice = if (ctx.blockedConversationIds.isNotEmpty() && !hasCloudEligibleContent) {
                        "本期涉及已禁止云端分析的会话，已完全在本地完成整理。"
                    } else null
                ),
                source = BriefingGenerationSource.LOCAL,
                state = BriefingGenerationState.LOCAL_READY
            )
        }

        return when (val aiRes = editorialProvider.composeEditorial(ctx, baseline)) {
            is BriefingAiResult.Success -> {
                when (val checked = validator.validateAndBindFacts(ctx, aiRes.draft, baseline, zoneId)) {
                    is BriefingValidationResult.Valid -> {
                        BriefingEditorialOutcome(
                            content = checked.content,
                            source = BriefingGenerationSource.AI,
                            state = BriefingGenerationState.AI_READY,
                            modelUsed = aiRes.modelUsed,
                            tokenUsage = aiRes.tokenUsage
                        )
                    }
                    is BriefingValidationResult.Invalid -> {
                        BriefingEditorialOutcome(
                            content = baseline.copy(
                                editorialNotice = "本期采用本地整理，部分内容未经过 AI 编辑。"
                            ),
                            source = BriefingGenerationSource.LOCAL_FALLBACK,
                            state = BriefingGenerationState.LOCAL_FALLBACK,
                            modelUsed = aiRes.modelUsed,
                            tokenUsage = aiRes.tokenUsage,
                            errorMessage = checked.errors.joinToString("; ")
                        )
                    }
                }
            }
            is BriefingAiResult.Failure -> {
                val isCleanLocalSkip = aiRes.skippedDueToPrivacyOrBudget
                BriefingEditorialOutcome(
                    content = baseline.copy(
                        editorialNotice = if (isCleanLocalSkip) null else "本期采用本地整理，部分内容未经过 AI 编辑。"
                    ),
                    source = if (isCleanLocalSkip) BriefingGenerationSource.LOCAL else BriefingGenerationSource.LOCAL_FALLBACK,
                    state = if (isCleanLocalSkip) BriefingGenerationState.LOCAL_READY else BriefingGenerationState.LOCAL_FALLBACK,
                    errorMessage = if (isCleanLocalSkip) null else aiRes.reason
                )
            }
        }
    }
}
