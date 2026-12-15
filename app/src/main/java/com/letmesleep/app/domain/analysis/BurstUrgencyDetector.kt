package com.letmesleep.app.domain.analysis

import java.time.Duration
import java.time.OffsetDateTime

data class BurstEscalationResult(
    val escalated: Boolean,
    val reason: String? = null
)

/**
 * Detects repeated urgent nudging from the same sender in a short time window,
 * escalating risk/urgency without mis-triggering on casual multi-user group chatter.
 */
object BurstUrgencyDetector {

    fun detect(
        messages: List<ContextMessageSnippet>,
        isPrivateChat: Boolean,
        windowMinutes: Long = 5L
    ): BurstEscalationResult {
        if (messages.size < 2) return BurstEscalationResult(false)

        val latest = messages.last()
        val latestTime = parseTime(latest.receivedAtIso)
        val sender = latest.senderLabel.trim()
        if (sender.isEmpty()) return BurstEscalationResult(false)

        val sameSenderRecent = messages.filter { msg ->
            if (msg.senderLabel.trim() != sender) return@filter false
            val t = parseTime(msg.receivedAtIso)
            if (latestTime != null && t != null) {
                val diff = Duration.between(t, latestTime).toMinutes()
                diff in 0L..windowMinutes
            } else {
                true
            }
        }

        val urgentNudgeCount = sameSenderRecent.count { msg ->
            val lower = msg.content.lowercase()
            NUDGE_KEYWORDS.any { lower.contains(it) }
        }
        if (urgentNudgeCount >= 2) {
            return BurstEscalationResult(
                escalated = true,
                reason = "同一发信人短时间连续催促 (${urgentNudgeCount}条)，自动升级紧急度"
            )
        }

        if (isPrivateChat && sameSenderRecent.size >= 4) {
            val hasPromptSignal = sameSenderRecent.any { msg ->
                val text = msg.content.lowercase()
                text.contains("?") || text.contains("？") || text.contains("!") || text.contains("！") ||
                    NUDGE_KEYWORDS.any { text.contains(it) }
            }
            if (hasPromptSignal) {
                return BurstEscalationResult(
                    escalated = true,
                    reason = "私聊发信人 ${windowMinutes} 分钟内连发 ${sameSenderRecent.size} 条催促消息，自动升级紧急度"
                )
            }
        }

        return BurstEscalationResult(false)
    }

    private fun parseTime(iso: String): OffsetDateTime? =
        runCatching { OffsetDateTime.parse(iso.trim()) }.getOrNull()

    private val NUDGE_KEYWORDS = listOf(
        "在吗", "醒了吗", "接电话", "快接", "急事", "快回", "赶紧", "马上", "火急", "回消息", "速回"
    )
}
