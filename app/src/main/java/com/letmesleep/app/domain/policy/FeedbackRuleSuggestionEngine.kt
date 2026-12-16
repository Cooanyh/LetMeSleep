package com.letmesleep.app.domain.policy

import com.letmesleep.app.data.feedback.FeedbackReasonCode
import com.letmesleep.app.data.feedback.FeedbackSuggestionActionLog
import com.letmesleep.app.data.feedback.SuggestionDecisionState
import com.letmesleep.app.data.feedback.WakeFeedbackRecord
import com.letmesleep.app.data.feedback.WakeFeedbackType

enum class RuleSuggestionKind {
    LOWER_TO_LOW_ATTENTION,
    RAISE_TO_HIGH_ATTENTION,
    ADJUST_SCHEDULE_OR_BUFFER
}

data class ExplainableRuleSuggestion(
    val suggestionId: String,
    val conversationId: String,
    val kind: RuleSuggestionKind,
    val targetStrategy: PolicyStrategy?,
    val title: String,
    val explanation: String,
    val sampleCount: Int,
    val statusLabel: String? = null
)

/**
 * Generates explainable, conversation-scoped local rule suggestions from user feedback.
 * Safety boundaries:
 * - Never auto-applies rule changes without explicit user confirmation.
 * - Never suggests silencing a contact or conversation from a single false wake.
 * - Never merges identities across conversations or apps by nickname.
 * - Never promotes low-confidence hints globally.
 */
object FeedbackRuleSuggestionEngine {

    fun generateSuggestions(
        records: List<WakeFeedbackRecord>,
        actionLogs: List<FeedbackSuggestionActionLog>,
        conversationNames: Map<String, String> = emptyMap(),
        currentConversationStrategies: Map<String, PolicyStrategy> = emptyMap()
    ): List<ExplainableRuleSuggestion> {
        if (records.isEmpty()) return emptyList()
        val logById = actionLogs.associateBy { it.suggestionId }
        val suggestions = mutableListOf<ExplainableRuleSuggestion>()

        val byConversation = records.groupBy { it.conversationId }
        for ((convId, items) in byConversation) {
            if (convId.isBlank()) continue
            val convLabel = conversationNames[convId] ?: "该会话"
            val currentStrategy = currentConversationStrategies[convId] ?: PolicyStrategy.SMART

            val falseWakes = items.filter { it.feedbackType == WakeFeedbackType.FALSE_WAKE }
            val missedWakes = items.filter { it.feedbackType == WakeFeedbackType.MISSED_WAKE }

            // Require >= 2 false wakes in the same conversation before suggesting lowering attention
            if (falseWakes.size >= 2 && currentStrategy != PolicyStrategy.LOW_ATTENTION && currentStrategy != PolicyStrategy.NEVER_WAKE) {
                val routineCount = falseWakes.count {
                    it.reasonCode in setOf(
                        FeedbackReasonCode.ROUTINE_CLASS_REMINDER,
                        FeedbackReasonCode.NORMAL_GROUP_NOTICE,
                        FeedbackReasonCode.PREFER_AFTER_WAKE,
                        FeedbackReasonCode.NOT_FOR_ME
                    )
                }
                val timingCount = falseWakes.count {
                    it.reasonCode in setOf(FeedbackReasonCode.COULD_WAKE_LATER, FeedbackReasonCode.WRONG_TIME)
                }

                if (timingCount >= 2 && routineCount < timingCount) {
                    val id = "sugg:buf:$convId:${falseWakes.size}"
                    val log = logById[id]
                    if (log?.state != SuggestionDecisionState.REJECTED) {
                        suggestions.add(
                            ExplainableRuleSuggestion(
                                suggestionId = id,
                                conversationId = convId,
                                kind = RuleSuggestionKind.ADJUST_SCHEDULE_OR_BUFFER,
                                targetStrategy = null,
                                title = "「$convLabel」多次偏早叫醒，建议校准作息与缓冲",
                                explanation = "最近 ${timingCount} 次来自「$convLabel」的唤醒被标记为「时间判断错误/可以晚一点」，建议在设置中补充课表作息或适当减小安全缓冲，不建议直接静默该重要来源。",
                                sampleCount = timingCount,
                                statusLabel = when (log?.state) {
                                    SuggestionDecisionState.ACCEPTED -> "已采纳"
                                    SuggestionDecisionState.REVERTED -> "已撤销"
                                    else -> null
                                }
                            )
                        )
                    }
                } else {
                    val id = "sugg:low:$convId:${falseWakes.size}"
                    val log = logById[id]
                    if (log?.state != SuggestionDecisionState.REJECTED) {
                        val reasonHint = if (routineCount >= 2) "同类常规通知/课前叮嘱" else "非紧急通知"
                        suggestions.add(
                            ExplainableRuleSuggestion(
                                suggestionId = id,
                                conversationId = convId,
                                kind = RuleSuggestionKind.LOWER_TO_LOW_ATTENTION,
                                targetStrategy = PolicyStrategy.LOW_ATTENTION,
                                title = "降低「$convLabel」的提前打扰程度",
                                explanation = "最近 ${falseWakes.size} 次来自「$convLabel」的$reasonHint 被标记为误唤醒。建议仅将该会话设为「尽量静默 (LOW_ATTENTION)」，普通事项入摘要，高风险紧急事件仍保留兜底提醒。",
                                sampleCount = falseWakes.size,
                                statusLabel = when (log?.state) {
                                    SuggestionDecisionState.ACCEPTED -> "已采纳（可撤销）"
                                    SuggestionDecisionState.REVERTED -> "已撤销"
                                    else -> null
                                }
                            )
                        )
                    }
                }
            }

            if (missedWakes.isNotEmpty() && currentStrategy != PolicyStrategy.HIGH_ATTENTION && currentStrategy != PolicyStrategy.ALWAYS_WAKE) {
                val id = "sugg:high:$convId:${missedWakes.size}"
                val log = logById[id]
                if (log?.state != SuggestionDecisionState.REJECTED) {
                    suggestions.add(
                        ExplainableRuleSuggestion(
                            suggestionId = id,
                            conversationId = convId,
                            kind = RuleSuggestionKind.RAISE_TO_HIGH_ATTENTION,
                            targetStrategy = PolicyStrategy.HIGH_ATTENTION,
                            title = "提高「$convLabel」的值守敏感度",
                            explanation = "你标记了 ${missedWakes.size} 次「$convLabel」存在漏提醒。建议仅将该会话调整为「高关注判断 (HIGH_ATTENTION)」，不确定事项保守介入。",
                            sampleCount = missedWakes.size,
                            statusLabel = when (log?.state) {
                                SuggestionDecisionState.ACCEPTED -> "已采纳（可撤销）"
                                SuggestionDecisionState.REVERTED -> "已撤销"
                                else -> null
                            }
                        )
                    )
                }
            }
        }
        return suggestions
    }
}
