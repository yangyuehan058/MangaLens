package com.mangalens.app.engine

import org.json.JSONObject
import java.io.File

/**
 * Pure-Kotlin SentencePiece / HuggingFace Unigram tokenizer loader for `tokenizer.json`.
 * Implements exact Viterbi DP segmentation matching MarianMT/OPUS-MT pre-tokenization
 * (`WhitespaceSplit` + `Metaspace('▁', addPrefixSpace=true)` + trailing `</s>`)
 * with zero extra native C++ dependencies.
 */
class UnigramTokenizer private constructor(
    private val vocabTokens: Array<String>,
    private val pieceToId: HashMap<String, Int>,
    private val scores: FloatArray,
    private val maxPieceLen: Int,
    val unkId: Int,
    val eosId: Int,
    val padId: Int
) {
    fun encode(text: String, prefixToken: String? = null): LongArray {
        val ids = ArrayList<Long>(text.length + 8)
        if (!prefixToken.isNullOrEmpty()) {
            pieceToId[prefixToken]?.let { ids.add(it.toLong()) }
        }
        val words = text.trim().split(WHITESPACE_REGEX)
        for (word in words) {
            if (word.isEmpty()) continue
            encodeWord(word, ids)
        }
        ids.add(eosId.toLong())
        return ids.toLongArray()
    }

    private fun encodeWord(word: String, out: ArrayList<Long>) {
        val s = "\u2581$word"
        val n = s.length
        val dp = DoubleArray(n + 1) { NEG_INF }
        val prev = IntArray(n + 1) { -1 }
        val tokId = IntArray(n + 1) { unkId }
        dp[0] = 0.0

        for (i in 0 until n) {
            val baseScore = dp[i]
            if (baseScore <= NEG_INF_THRESHOLD) continue
            val limit = minOf(n, i + maxPieceLen)
            for (j in i + 1..limit) {
                val id = pieceToId[s.substring(i, j)]
                if (id != null) {
                    val candidate = baseScore + scores[id]
                    if (candidate > dp[j]) {
                        dp[j] = candidate
                        prev[j] = i
                        tokId[j] = id
                    }
                }
            }
            val unkScore = baseScore + UNK_PENALTY
            if (unkScore > dp[i + 1]) {
                dp[i + 1] = unkScore
                prev[i + 1] = i
                tokId[i + 1] = unkId
            }
        }

        val startSize = out.size
        var cur = n
        while (cur > 0) {
            out.add(tokId[cur].toLong())
            cur = prev[cur]
        }
        // Reverse newly appended segment in-place
        var left = startSize
        var right = out.size - 1
        while (left < right) {
            val tmp = out[left]
            out[left] = out[right]
            out[right] = tmp
            left++
            right--
        }
    }

    fun decode(ids: IntArray, targetIsCjk: Boolean): String {
        val sb = StringBuilder(ids.size * 2)
        for (id in ids) {
            if (id == eosId) break
            if (id < 0 || id >= vocabTokens.size) continue
            val tok = vocabTokens[id]
            if (tok == "<pad>" || tok == "</s>" || tok == "<unk>" || (tok.startsWith(">>") && tok.endsWith("<<"))) {
                continue
            }
            sb.append(tok)
        }
        val raw = sb.toString().replace('\u2581', ' ').trim()
        return if (targetIsCjk) polishCjkSpacingAndPunct(raw) else raw
    }

    companion object {
        private const val NEG_INF = -1e18
        private const val NEG_INF_THRESHOLD = -1e17
        private const val UNK_PENALTY = -25.0
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val CJK_SPACE_REGEX = Regex("([\\u4E00-\\u9FFF\\u3000-\\u303F\\uFF00-\\uFFEF])\\s+([\\u4E00-\\u9FFF\\u3000-\\u303F\\uFF00-\\uFFEF])")

        fun fromFile(file: File): UnigramTokenizer {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val vocabArr = root.getJSONObject("model").getJSONArray("vocab")
            val size = vocabArr.length()
            val tokens = Array(size) { "" }
            val scores = FloatArray(size)
            val pieceMap = HashMap<String, Int>(size * 2)
            var maxLen = 1

            for (i in 0 until size) {
                val pair = vocabArr.getJSONArray(i)
                val tok = pair.getString(0)
                val score = pair.getDouble(1).toFloat()
                tokens[i] = tok
                scores[i] = score
                if (!pieceMap.containsKey(tok)) {
                    pieceMap[tok] = i
                }
                if (!(tok.startsWith("<") && tok.endsWith(">")) && tok.length > maxLen) {
                    maxLen = tok.length
                }
            }

            // Always read special IDs from added_tokens / vocab rather than model.unk_id
            // (Xenova Marian tokenizer.json exports `model.unk_id = 2`, whereas `<unk>` is ID 1).
            var unkId = pieceMap["<unk>"] ?: 1
            var eosId = pieceMap["</s>"] ?: 0
            var padId = pieceMap["<pad>"] ?: (size - 1)
            val added = root.optJSONArray("added_tokens")
            if (added != null) {
                for (i in 0 until added.length()) {
                    val obj = added.getJSONObject(i)
                    val content = obj.optString("content")
                    val id = obj.optInt("id", -1)
                    if (id >= 0) {
                        when (content) {
                            "<unk>" -> unkId = id
                            "</s>" -> eosId = id
                            "<pad>" -> padId = id
                        }
                    }
                }
            }
            return UnigramTokenizer(tokens, pieceMap, scores, maxLen, unkId, eosId, padId)
        }

        private fun polishCjkSpacingAndPunct(text: String): String {
            var s = text
                .replace(Regex("(?<=[\\u4E00-\\u9FFF]),"), "，")
                .replace(Regex("(?<=[\\u4E00-\\u9FFF])\\?"), "？")
                .replace(Regex("(?<=[\\u4E00-\\u9FFF])!"), "！")
                .replace(Regex(",(?=[\\u4E00-\\u9FFF])"), "，")
                .replace(Regex("(?<=[\\u4E00-\\u9FFF])\\s*([，。！？；：、])"), "$1")
                .replace(Regex("([，。！？；：、])\\s+(?=[\\u4E00-\\u9FFF])"), "$1")
            // Two passes handle runs of 3+ spaced CJK chars cleanly
            repeat(2) {
                s = CJK_SPACE_REGEX.replace(s, "$1$2")
            }
            return s.trim()
        }
    }
}
