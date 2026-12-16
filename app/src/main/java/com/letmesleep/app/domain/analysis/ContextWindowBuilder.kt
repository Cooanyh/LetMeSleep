package com.letmesleep.app.domain.analysis

import java.time.OffsetDateTime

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

        fun parseEpochOrMax(iso: String): Long =
            runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrDefault(Long.MAX_VALUE)

        val rawCombined = (pinnedEvidenceMessages + recentMessages + batchMessages)
            .distinctBy { it.messageId }
        if (rawCombined.isEmpty()) return emptyList()

        // AI-14: Sort deterministically by actual message timestamp then messageId before indexing
        val allOrdered = rawCombined.sortedWith(
            compareBy<ContextMessageSnippet>(
                { parseEpochOrMax(it.receivedAtIso) },
                { it.receivedAtIso },
                { it.messageId }
            )
        )

        val pinnedIds = pinnedEvidenceMessages.map { it.messageId }.toSet()
        val batchIds = batchMessages.map { it.messageId }.toSet()

        val orderIndex = allOrdered.withIndex().associate { it.value.messageId to it.index }

        val selected = linkedMapOf<String, ContextMessageSnippet>()
        val pinnedOrdered = allOrdered.filter { it.messageId in pinnedIds }
        val batchOrdered = allOrdered.filter { it.messageId in batchIds }

        // AI-12: Reserve slots for pinned anchor evidence before letting large batches exhaust capacity
        val reservedPinnedCap = if (pinnedOrdered.isEmpty() || safeMaxMessages <= 1) {
            0
        } else {
            minOf(pinnedOrdered.size, (safeMaxMessages / 3).coerceAtLeast(1), safeMaxMessages - 1)
        }
        val maxBatchSlots = (safeMaxMessages - reservedPinnedCap).coerceAtLeast(1)

        // 1. Keep current batch messages within batch slot cap (preserving oldest + newest of batch)
        if (batchOrdered.size <= maxBatchSlots) {
            batchOrdered.forEach { selected[it.messageId] = it }
        } else if (maxBatchSlots == 1) {
            selected[batchOrdered.last().messageId] = batchOrdered.last()
        } else {
            val head = batchOrdered.first()
            val tail = batchOrdered.takeLast(maxBatchSlots - 1)
            (listOf(head) + tail).distinctBy { it.messageId }.forEach { selected[it.messageId] = it }
        }

        // 2. Preserve early active-event anchor evidence messages so they are never pushed out by spam
        for (evMsg in pinnedOrdered) {
            if (selected.size >= safeMaxMessages) break
            if (evMsg.messageId !in selected) {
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

        // 4. Enforce total character cap: drop tier-3 fillers first, then older non-pinned batch items, keeping pinned + newest trigger
        val latestBatchId = batchOrdered.lastOrNull()?.messageId
        while (chrono.sumOf { it.content.length } > safeMaxChars && chrono.size > 1) {
            val dropCandidate = chrono.firstOrNull {
                it.messageId !in batchIds && it.messageId !in pinnedIds
            } ?: chrono.firstOrNull {
                it.messageId !in pinnedIds && it.messageId != latestBatchId
            } ?: chrono.firstOrNull {
                it.messageId != latestBatchId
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
