package com.letmesleep.app.domain.briefing

/**
 * Pure-Kotlin smart Chinese headline line-breaker.
 *
 * Keeps common Chinese time/period phrases (今日/明日/上午/下午), numbers+units (15时 / 12月16日 / 09:00),
 * and English identifiers atomic across line breaks, and avoids dangling 1-2 character orphans
 * on the final line without triggering expensive Compose multi-pass measurement loops.
 */
object ChineseHeadlineFormatter {

    private val protectedPhraseTokens = listOf(
        "实验报告", "宿舍检查", "提交期限", "今日", "明日", "昨日", "今晨", "今晚", "明早",
        "上午", "下午", "中午", "傍晚", "凌晨", "周末", "本周", "周一", "周二", "周三",
        "周四", "周五", "周六", "周日", "截止", "延期", "延至", "调整至", "改至", "提前至",
        "已取消", "已恢复", "待确认", "待取", "聚餐", "时间", "地点", "偏好", "快递", "驿站",
        "入柜", "可取", "会议", "答辩", "通知", "消息", "安排"
    )
    private val atomicRegex = Regex(
        """(\d{1,2}[:：]\d{2}|\d{1,2}月\d{1,2}日|\d+(?:\.\d+)?(?:小时|分钟|时|点半|点|分|号楼|号|楼|室|层|天|元|%)|[A-Za-z0-9._-]+)"""
    )
    private val naturalPauseTokens = setOf("延至", "截至", "调整至", "改至", "提前至", "：", "，", " ")

    fun formatBalancedHeadline(
        rawTitle: String,
        maxUnitsPerLine: Int
    ): String {
        val clean = rawTitle.replace("\n", " ").replace(Regex("""\s+"""), " ").trim()
        if (clean.isEmpty() || maxUnitsPerLine <= 3) return clean
        if (visualUnits(clean) <= maxUnitsPerLine) return clean

        val tokens = tokenizePreservingAtoms(clean)
        if (tokens.size <= 1) return clean

        // Greedy balanced line wrapping when more than 2 lines might be needed, or 2-line exact balancing
        val totalUnits = tokens.sumOf { visualUnits(it) }
        if (totalUnits <= maxUnitsPerLine * 2) {
            return pickBestTwoLineSplit(tokens, maxUnitsPerLine) ?: greedyWrap(tokens, maxUnitsPerLine)
        }
        return greedyWrap(tokens, maxUnitsPerLine)
    }

    internal fun tokenizePreservingAtoms(text: String): List<String> {
        val tokens = mutableListOf<String>()
        var idx = 0
        while (idx < text.length) {
            val regexMatch = atomicRegex.matchAt(text, idx)
            if (regexMatch != null) {
                tokens += regexMatch.value
                idx = regexMatch.range.last + 1
                continue
            }
            val matchedPhrase = protectedPhraseTokens.firstOrNull { phrase ->
                text.startsWith(phrase, startIndex = idx)
            }
            if (matchedPhrase != null) {
                tokens += matchedPhrase
                idx += matchedPhrase.length
                continue
            }
            tokens += text[idx].toString()
            idx++
        }
        return tokens
    }

    private fun pickBestTwoLineSplit(tokens: List<String>, maxUnitsPerLine: Int): String? {
        var bestScore = Double.MAX_VALUE
        var bestSplitIndex = -1

        var prefixUnits = 0.0
        val totalUnits = tokens.sumOf { visualUnitsDouble(it) }

        for (split in 1 until tokens.size) {
            prefixUnits += visualUnitsDouble(tokens[split - 1])
            val suffixUnits = totalUnits - prefixUnits
            if (prefixUnits > maxUnitsPerLine || suffixUnits > maxUnitsPerLine) continue

            val secondLineChars = tokens.subList(split, tokens.size).joinToString("").trim().length
            // Strongly penalize orphan 1-2 character final line
            val orphanPenalty = if (secondLineChars <= 2) 50.0 else if (secondLineChars == 3 && tokens.size > 4) 6.0 else 0.0
            val splitPrevToken = tokens[split - 1]
            val splitNextToken = tokens[split]
            val pauseBonus = when {
                splitPrevToken in naturalPauseTokens -> -3.5
                splitNextToken in naturalPauseTokens -> -4.0
                splitPrevToken == "日期" || splitPrevToken == "期限" -> -2.5
                else -> 0.0
            }
            val balanceCost = kotlin.math.abs(prefixUnits - suffixUnits)
            val score = balanceCost + orphanPenalty + pauseBonus
            if (score < bestScore) {
                bestScore = score
                bestSplitIndex = split
            }
        }

        if (bestSplitIndex <= 0) return null
        val line1 = tokens.subList(0, bestSplitIndex).joinToString("").trim()
        val line2 = tokens.subList(bestSplitIndex, tokens.size).joinToString("").trim()
        return if (line1.isBlank() || line2.isBlank()) null else "$line1\n$line2"
    }

    private fun greedyWrap(tokens: List<String>, maxUnitsPerLine: Int): String {
        val lines = mutableListOf<MutableList<String>>()
        var currentLine = mutableListOf<String>()
        var currentUnits = 0.0

        for (tok in tokens) {
            val w = visualUnitsDouble(tok)
            if (currentLine.isNotEmpty() && currentUnits + w > maxUnitsPerLine) {
                lines += currentLine
                currentLine = mutableListOf(tok)
                currentUnits = w
            } else {
                currentLine += tok
                currentUnits += w
            }
        }
        if (currentLine.isNotEmpty()) lines += currentLine

        // Rebalance if last line is a short 1-2 char orphan and previous line has surplus tokens
        if (lines.size >= 2) {
            val last = lines.last()
            val prev = lines[lines.lastIndex - 1]
            if (last.joinToString("").trim().length <= 2 && prev.size >= 3) {
                val moved = prev.removeAt(prev.lastIndex)
                last.add(0, moved)
            }
        }
        return lines.joinToString("\n") { it.joinToString("").trim() }
    }

    private fun visualUnits(text: String): Int =
        kotlin.math.ceil(visualUnitsDouble(text)).toInt()

    private fun visualUnitsDouble(text: String): Double {
        var sum = 0.0
        for (ch in text) {
            sum += if (ch.code <= 0x007F) 0.56 else 1.0
        }
        return sum
    }
}
