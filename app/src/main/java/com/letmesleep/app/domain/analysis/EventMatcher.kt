package com.letmesleep.app.domain.analysis

/**
 * Resolves which active event in the same conversation a newly analyzed message belongs to,
 * returning null when a distinct new event should be created.
 */
object EventMatcher {

    fun resolveTargetEventId(
        aiMatchedEventId: String?,
        messageContent: String,
        activeEvents: List<ActiveEventSummary>,
        isFallback: Boolean
    ): String? {
        if (activeEvents.isEmpty()) return null
        val activeIds = activeEvents.map { it.eventId }.toSet()

        if (!isFallback) {
            return aiMatchedEventId?.takeIf { it in activeIds }
        }

        // Fallback mode: conservative keyword/bigram matching
        val normalizedMsg = normalizeForMatch(messageContent)
        if (normalizedMsg.isEmpty()) return activeEvents.firstOrNull()?.eventId

        val msgBigrams = bigrams(normalizedMsg)
        var bestId: String? = null
        var bestScore = 0.0

        for (ev in activeEvents) {
            val evText = normalizeForMatch("${ev.title} ${ev.reason}")
            val evBigrams = bigrams(evText)
            if (evBigrams.isEmpty() || msgBigrams.isEmpty()) continue
            val overlap = msgBigrams.intersect(evBigrams).size.toDouble() / minOf(msgBigrams.size, evBigrams.size)
            if (overlap >= 0.25 && overlap > bestScore) {
                bestScore = overlap
                bestId = ev.eventId
            }
        }
        if (bestId != null) return bestId

        // Only attach to a sole open event if message explicitly signals update/cancellation without a distinct topic
        if (activeEvents.size == 1 && UPDATE_ONLY_KEYWORDS.any { normalizedMsg.contains(it) }) {
            return activeEvents.first().eventId
        }
        return null
    }

    private fun normalizeForMatch(raw: String): String =
        raw.lowercase()
            .replace(Regex("""[^\p{L}\p{N}]"""), "")
            .trim()

    private fun bigrams(s: String): Set<String> {
        if (s.length < 2) return emptySet()
        return (0 until s.length - 1).mapTo(HashSet()) { i -> s.substring(i, i + 2) }
    }

    private val UPDATE_ONLY_KEYWORDS = listOf(
        "延期", "推迟", "改期", "取消", "作废", "不用了", "已解决", "改到", "提前"
    )
}
