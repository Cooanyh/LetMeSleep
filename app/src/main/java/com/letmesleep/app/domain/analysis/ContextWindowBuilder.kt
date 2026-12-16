package com.letmesleep.app.domain.analysis

/**
 * Selects a bounded, chronologically ordered set of context messages for AI analysis:
 * - Always preserves pinned active-event evidence messages so early important tasks
 *   are not evicted by subsequent group chatter.
 * - Preserves current batch/trigger messages.
 * - Bounds total message count and total character length to keep AI prompts predictable.
 */
object ContextWindowBuilder {

    fun build(
        pinnedEvidenceMessages: List<ContextMessageSnippet>,
        batchMessages: List<ContextMessageSnippet>,
        recentMessages: List<ContextMessageSnippet>,
        maxMessages: Int = 12,
        maxTotalChars: Int = 3_000,
        maxSingleMessageChars: Int = 400
    ): List<ContextMessageSnippet> {
        val safeMaxMessages = maxMessages.coerceAtLeast(1)
        val safeMaxChars = maxTotalChars.coerceAtLeast(200)
        val safeSingleChars = maxSingleMessageChars.coerceAtLeast(60)

        val allOrdered = (pinnedEvidenceMessages + recentMessages + batchMessages)
            .distinctBy { it.messageId }

        if (allOrdered.isEmpty()) return emptyList()

        val pinnedIds = pinnedEvidenceMessages.map { it.messageId }.toSet()
        val batchIds = batchMessages.map { it.messageId }.toSet()

        val orderIndex = allOrdered.withIndex().associate { it.value.messageId to it.index }

        val selected = linkedMapOf<String, ContextMessageSnippet>()

        // 1. Always keep current batch messages (prioritizing newest + oldest if batch itself exceeds cap)
        val batchOrdered = allOrdered.filter { it.messageId in batchIds }
        if (batchOrdered.size <= safeMaxMessages) {
            batchOrdered.forEach { selected[it.messageId] = it }
        } else {
            val head = batchOrdered.first()
            val tail = batchOrdered.takeLast(safeMaxMessages - 1)
            (listOf(head) + tail).distinctBy { it.messageId }.forEach { selected[it.messageId] = it }
        }

        // 2. Preserve early active-event anchor evidence messages so they are never pushed out by spam
        for (evMsg in allOrdered) {
            if (selected.size >= safeMaxMessages) break
            if (evMsg.messageId in pinnedIds && evMsg.messageId !in selected) {
                selected[evMsg.messageId] = evMsg
            }
        }

        // 3. Fill remaining slots with most recent conversation messages
        for (recent in allOrdered.asReversed()) {
            if (selected.size >= safeMaxMessages) break
            if (recent.messageId !in selected) {
                selected[recent.messageId] = recent
            }
        }

        var chrono = selected.values
            .sortedBy { orderIndex[it.messageId] ?: Int.MAX_VALUE }
            .map { snippet ->
                if (snippet.content.length > safeSingleChars) {
                    snippet.copy(content = snippet.content.take(safeSingleChars - 1) + "…")
                } else {
                    snippet
                }
            }

        // 4. Enforce total character cap by dropping non-essential tier-3 fillers first
        while (chrono.sumOf { it.content.length } > safeMaxChars && chrono.size > 1) {
            val dropCandidate = chrono.firstOrNull {
                it.messageId !in batchIds && it.messageId !in pinnedIds
            } ?: chrono.firstOrNull {
                it.messageId != batchOrdered.lastOrNull()?.messageId
            } ?: break
            chrono = chrono.filterNot { it.messageId == dropCandidate.messageId }
        }

        if (chrono.sumOf { it.content.length } > safeMaxChars && chrono.size == 1) {
            val only = chrono.first()
            chrono = listOf(only.copy(content = only.content.take(safeMaxChars - 1) + "…"))
        }

        return chrono
    }
}
