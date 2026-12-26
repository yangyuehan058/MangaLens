package com.mangalens.app.engine

object TranslationParser {
    private val thinkBlockRegex = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    private val idLineRegex = Regex("^\\s*(?:\\[|\\【|（|\\()(\\d+)(?:\\]|\\】|）|\\))[:：\\s]*(.+)$")
    private val numberedDotRegex = Regex("^\\s*(\\d+)[.、:：]\\s*(.+)$")

    fun cleanOutput(raw: String): String {
        return raw
            .replace(thinkBlockRegex, "")
            .replace("<｜hy_place▁holder▁no▁2｜>", "")
            .replace("<｜hy_place▁holder▁no▁8｜>", "")
            .replace("<｜hy_begin▁of▁sentence｜>", "")
            .replace("<｜hy_Assistant｜>", "")
            .replace("<｜hy_User｜>", "")
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .replace("<|eos|>", "")
            .replace("<|extra_0|>", "")
            .replace("<|extra_4|>", "")
            .replace("[|endofturn|]", "")
            .replace("[|assistant|]", "")
            .replace("[|user|]", "")
            .trim()
            .let { s ->
                // Strip stray wrapping quote pairs occasionally added by small LLMs
                if (s.length >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("“") && s.endsWith("”")))) {
                    s.substring(1, s.length - 1).trim()
                } else s
            }
    }

    /**
     * Parses `[1] 译文` style output into id -> translated text map.
     */
    fun parseBatchOutput(raw: String, expectedIds: List<Int>): Map<Int, String> {
        val cleaned = cleanOutput(raw)
        val map = LinkedHashMap<Int, String>()
        val expectedSet = expectedIds.toSet()

        val lines = cleaned.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var lastId: Int? = null
        for (line in lines) {
            val m = idLineRegex.matchEntire(line) ?: numberedDotRegex.matchEntire(line)
            if (m != null) {
                val id = m.groupValues[1].toIntOrNull()
                val text = m.groupValues[2].trim()
                if (id != null && id in expectedSet && text.isNotEmpty()) {
                    map[id] = text
                    lastId = id
                    continue
                }
            }
            if (lastId != null && map.containsKey(lastId)) {
                map[lastId] = (map[lastId] + " " + line).trim()
            }
        }

        // Single-item fallback: model skipped `[1]`
        if (map.isEmpty() && expectedIds.size == 1 && cleaned.isNotEmpty()) {
            map[expectedIds.first()] = cleaned
        } else if (map.isEmpty() && lines.size == expectedIds.size) {
            // Line-by-line positional fallback when count matches identically
            expectedIds.forEachIndexed { idx, id ->
                map[id] = lines[idx]
            }
        }
        return map
    }
}
