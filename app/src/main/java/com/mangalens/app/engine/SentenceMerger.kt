package com.mangalens.app.engine

import android.graphics.RectF
import com.mangalens.app.core.ComicMode
import com.mangalens.app.core.OcrItem
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Merges adjacent comic speech bubbles that clearly belong to a single split sentence
 * (common in Korean webtoons and Japanese manga), feeds the full sentence to the LLM
 * for much more coherent tone/grammar, then splits the translated result back across
 * the original bubbles at natural Chinese/Latin punctuation boundaries.
 */
object SentenceMerger {

    data class MergedGroup(
        val proxyItem: OcrItem,
        val members: List<OcrItem>
    ) {
        val primaryId: Int get() = proxyItem.bubble.id
        val isMerged: Boolean get() = members.size > 1
    }

    private val hardEndChars = setOf('.', '!', '?', '。', '！', '？', '」', '』', '”', '"', ')')
    private val contPunctEndings = listOf("...", "…", "—", "–", "-", ",", "，", "、", "~", "～")
    private val koContEndings = listOf(
        "는데", "지만", "거나", "면서", "니까", "해서", "아서", "어서",
        "려고", "자면", "다가", "이며", "인데", "거든", "더니"
    )
    private val jaContEndings = listOf(
        "けれど", "けど", "のに", "から", "ので", "なら", "たら", "って", "じゃ", "でも"
    )
    private val enContWords = setOf(
        "and", "but", "so", "or", "because", "that", "if", "when", "to", "of", "with", "for"
    )
    private val splitPuncts = setOf('，', '、', '。', '！', '？', '…', '—', '；', ',', '.', '!', '?', ';', ' ')

    fun groupForTranslation(
        items: List<OcrItem>,
        comicMode: ComicMode,
        enabled: Boolean
    ): List<MergedGroup> {
        if (!enabled || items.size <= 1) {
            return items.map { MergedGroup(it, listOf(it)) }
        }

        val groups = mutableListOf<MergedGroup>()
        var i = 0
        while (i < items.size) {
            val first = items[i]
            if (i + 1 < items.size && shouldMergePair(first, items[i + 1], comicMode)) {
                val second = items[i + 1]
                val joined = joinSourceLines(first.text, second.text)
                val proxy = first.copy(text = joined)
                groups.add(MergedGroup(proxy, listOf(first, second)))
                i += 2
            } else {
                groups.add(MergedGroup(first, listOf(first)))
                i++
            }
        }
        return groups
    }

    fun expandTranslations(
        groups: List<MergedGroup>,
        groupTranslations: Map<Int, String>
    ): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        for (g in groups) {
            val tr = groupTranslations[g.primaryId]?.trim().orEmpty()
            if (tr.isEmpty()) continue
            if (!g.isMerged) {
                out[g.primaryId] = tr
            } else {
                val parts = splitBackForPair(tr, g.members[0].text.length, g.members[1].text.length)
                out[g.members[0].bubble.id] = parts.first
                if (parts.second.isNotEmpty()) {
                    out[g.members[1].bubble.id] = parts.second
                }
            }
        }
        return out
    }

    private fun shouldMergePair(a: OcrItem, b: OcrItem, mode: ComicMode): Boolean {
        if (a.bubble.isFreeText || b.bubble.isFreeText) return false
        val ta = a.text.trim()
        val tb = b.text.trim()
        if (ta.length < 2 || tb.length < 2) return false
        if (ta.length + tb.length > 140) return false
        if (!looksIncomplete(ta)) return false

        val ra = a.bubble.bubbleBox ?: a.bubble.textBox
        val rb = b.bubble.bubbleBox ?: b.bubble.textBox
        val dist = rectEdgeDistance(ra, rb)
        val refSize = if (mode == ComicMode.MANGA_JP) {
            max(ra.width(), rb.width())
        } else {
            max(ra.height(), rb.height())
        }
        return dist <= max(100f, refSize * 1.10f)
    }

    private fun looksIncomplete(text: String): Boolean {
        if (contPunctEndings.any { text.endsWith(it) }) return true
        val last = text.last()
        if (last in hardEndChars) return false
        if (koContEndings.any { text.endsWith(it) }) return true
        if (jaContEndings.any { text.endsWith(it) }) return true
        val lastWord = text.substringAfterLast(' ').lowercase().trimEnd(',', ';', ':')
        if (lastWord in enContWords) return true
        return false
    }

    private fun joinSourceLines(a: String, b: String): String {
        val ca = a.trim()
        val cb = b.trim().trimStart('…', '.', ' ', '-', '—')
        val isJaOrZh = ca.any { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF } &&
            ca.none { it.code in 0xAC00..0xD7AF }
        val sep = if (isJaOrZh && !ca.endsWith("...") && !ca.endsWith("…")) "" else " "
        return (ca + sep + cb).trim()
    }

    internal fun splitBackForPair(translated: String, lenA: Int, lenB: Int): Pair<String, String> {
        val t = translated.trim()
        if (t.length < 4) return t to ""
        val totalW = (lenA.coerceAtLeast(1) + lenB.coerceAtLeast(1)).toFloat()
        val target = (t.length * (lenA.coerceAtLeast(1) / totalW)).toInt()
            .coerceIn(1, t.length - 1)
        val span = max(3, t.length / 4)
        val lo = max(1, target - span)
        val hi = min(t.length - 2, target + span)

        // Prefer natural punctuation near the proportional length ratio
        var bestIdx = -1
        var bestDist = Int.MAX_VALUE
        for (idx in lo..hi) {
            if (t[idx] in splitPuncts) {
                val d = abs(idx - target)
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = idx
                }
            }
        }
        val splitAfter = if (bestIdx >= 0) bestIdx + 1 else target
        val left = t.substring(0, splitAfter).trim()
        val right = t.substring(splitAfter).trim()
        return if (left.isNotEmpty() && right.isNotEmpty()) {
            left to right
        } else {
            t to ""
        }
    }

    private fun rectEdgeDistance(a: RectF, b: RectF): Float {
        val dx = when {
            a.right < b.left -> b.left - a.right
            b.right < a.left -> a.left - b.right
            else -> 0f
        }
        val dy = when {
            a.bottom < b.top -> b.top - a.bottom
            b.bottom < a.top -> a.top - b.bottom
            else -> 0f
        }
        return hypot(dx, dy)
    }
}
