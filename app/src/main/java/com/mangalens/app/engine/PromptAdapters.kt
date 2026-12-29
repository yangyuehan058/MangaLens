package com.mangalens.app.engine

import com.mangalens.app.core.ContextPair
import com.mangalens.app.core.GlossaryEntry
import com.mangalens.app.core.Lang
import com.mangalens.app.core.OcrItem
import com.mangalens.app.core.RegisterTag
import com.mangalens.app.core.TranslationStyle

data class PromptPayload(
    val systemPrompt: String,
    val userPrompt: String,
    val rawBuilder: ((modelTemplate: String) -> Pair<String, Boolean>)? = null,
    val stopWords: Array<String> = emptyArray()
)

object PromptAdapters {

    private const val FIDELITY_RULE_ZH =
        "忠实保留原文的人称、敬语/平语层级、长短句节奏与情绪强度，不要套用固定模板词或擅自加戏"
    private const val FIDELITY_RULE_EN =
        "Preserve the source pronouns, formality level, sentence cadence, and emotional intensity without stock templates or embellishment"

    private fun composeStyleDirective(
        style: TranslationStyle,
        registerTags: List<RegisterTag>,
        customStyleNote: String,
        isZhTarget: Boolean
    ): String {
        val parts = mutableListOf<String>()
        parts.add(if (isZhTarget) FIDELITY_RULE_ZH else FIDELITY_RULE_EN)
        parts.add(if (isZhTarget) style.hyStyleDirective else style.hyStyleDirectiveEn)
        if (registerTags.isNotEmpty()) {
            val tagText = registerTags.joinToString(if (isZhTarget) "；" else "; ") {
                if (isZhTarget) it.directiveZh else it.directiveEn
            }
            parts.add(tagText)
        }
        val extra = customStyleNote.trim()
        if (extra.isNotEmpty()) {
            parts.add(if (isZhTarget) "作品补充：$extra" else "Series note: $extra")
        }
        return parts.joinToString(if (isZhTarget) "；" else "; ")
    }

    /**
     * Only inject the built-in 1-line anchor sentence when the user explicitly opts in
     * AND has not configured custom register tags or a series note — preventing unrelated
     * comics from being pulled toward a single canned phrase (e.g. "前辈……").
     */
    private fun optionalAnchorClause(
        style: TranslationStyle,
        registerTags: List<RegisterTag>,
        customStyleNote: String,
        useStyleAnchor: Boolean,
        isZhTarget: Boolean
    ): String {
        if (!useStyleAnchor || registerTags.isNotEmpty() || customStyleNote.isNotBlank()) return ""
        return if (isZhTarget) "（语气参考例句：「${style.anchorZh}」）" else " (tone example: \"${style.anchorEn}\")"
    }

    fun buildBatchPrompt(
        adapterId: String,
        items: List<OcrItem>,
        sourceLang: Lang,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>,
        registerTags: List<RegisterTag> = emptyList(),
        useStyleAnchor: Boolean = false
    ): PromptPayload {
        val isSingle = items.size == 1
        // For single-bubble pages, omit [id] prefix so Hy-MT3 uses its exact native highest-accuracy format
        val bodyText = if (isSingle) items[0].text else items.joinToString("\n") { "[${it.bubble.id}] ${it.text}" }
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT

        return when (adapterId) {
            "qwen3_v1" -> buildQwen3Prompt(
                bodyText, isSingle, sourceLang, targetLang, style, customStyleNote,
                glossary, previousContext, isZhTarget, registerTags, useStyleAnchor
            )
            "sakura_v1" -> buildSakuraPrompt(
                bodyText, isSingle, style, customStyleNote,
                glossary, previousContext, registerTags, useStyleAnchor
            )
            else -> buildHyMt3Prompt(
                adapterId, bodyText, isSingle, sourceLang, targetLang, style, customStyleNote,
                glossary, previousContext, isZhTarget, registerTags, useStyleAnchor
            )
        }
    }

    fun buildSingleRetryPrompt(
        adapterId: String,
        text: String,
        sourceLang: Lang,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair> = emptyList(),
        registerTags: List<RegisterTag> = emptyList(),
        useStyleAnchor: Boolean = false
    ): PromptPayload {
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
        val styleDesc = composeStyleDirective(style, registerTags, customStyleNote, isZhTarget)
        val anchorClause = optionalAnchorClause(style, registerTags, customStyleNote, useStyleAnchor, isZhTarget)
        val user = if (isZhTarget) {
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("参考下面的翻译：")
                    glossary.take(15).forEach { appendLine("${it.source} 翻译成 ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    previousContext.takeLast(6).forEach { appendLine("${it.source} -> ${it.target}") }
                    appendLine("参考上面的信息，把下面的文本翻译成${targetLang.chineseName}，注意不需要翻译上文，也不要额外解释。")
                }
                append("语气符合【${style.displayName}：$styleDesc】$anchorClause，请将以下文本翻译为${targetLang.chineseName}，只输出译文：\n")
                append(text)
            }
        } else {
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("Refer to the following translation:")
                    glossary.take(15).forEach { appendLine("Translate ${it.source} into ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    previousContext.takeLast(6).forEach { appendLine("${it.source} -> ${it.target}") }
                    appendLine("Refer to the information above to translate the text below into ${targetLang.englishName}. Do not translate the context.")
                }
                append("Translate into ${targetLang.englishName} matching style [${style.displayName}: $styleDesc]$anchorClause. Output only the translation:\n")
                append(text)
            }
        }
        return wrapByAdapter(adapterId, user)
    }

    /**
     * Lightweight second-pass colloquial polishing prompt to strip translationese
     * (excessive "的/地/我的/你的", stiff passive phrasing, awkward clause order)
     * while preserving exact original meaning, honorifics, and [id] structure.
     */
    fun buildPolishBatchPrompt(
        adapterId: String,
        pairs: List<Pair<Int, Pair<String, String>>>,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        registerTags: List<RegisterTag> = emptyList()
    ): PromptPayload {
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
        val styleDesc = composeStyleDirective(style, registerTags, customStyleNote, isZhTarget)
        val lines = pairs.joinToString("\n") { (id, st) ->
            "[$id] 原文: ${st.first} || 初译: ${st.second}"
        }
        val user = if (isZhTarget) {
            buildString {
                appendLine("请作为漫画汉化校对，在不改变原意、不弱化情绪的前提下，将下面每条「初译」润色成更地道流畅的${targetLang.chineseName}对白（去掉多余的“的/地/我的/你的”、理顺语序、保留称谓敬语与停顿，符合【$styleDesc】）。")
                appendLine("严格按每行 [编号] 润色后译文 输出，不要输出“原文/初译”字样或解释：")
                append(lines)
            }
        } else {
            buildString {
                appendLine("Act as a comic lettering editor. Polish each draft translation into smoother, more natural ${targetLang.englishName} dialogue matching [$styleDesc] without altering meaning or softening tone.")
                appendLine("Output strictly one line per entry as `[id] polished text`:")
                append(lines)
            }
        }
        return wrapByAdapter(adapterId, user)
    }

    fun buildPolishSinglePrompt(
        adapterId: String,
        sourceText: String,
        draftTranslation: String,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        registerTags: List<RegisterTag> = emptyList()
    ): PromptPayload {
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
        val styleDesc = composeStyleDirective(style, registerTags, customStyleNote, isZhTarget)
        val user = if (isZhTarget) {
            "请作为漫画汉化校对，在不改变原意、不弱化情绪的前提下润色下面这句初译，去掉生硬翻译腔（多余的“的/地/我的/你的”等），使其符合【$styleDesc】。只输出润色后的台词：\n原文：$sourceText\n初译：$draftTranslation"
        } else {
            "Polish this comic draft translation into more natural ${targetLang.englishName} dialogue matching [$styleDesc], keeping exact meaning. Output only the polished line:\nSource: $sourceText\nDraft: $draftTranslation"
        }
        return wrapByAdapter(adapterId, user)
    }

    /**
     * Uses Tencent Hy-MT3's official terminology & context phrasing
     * (`参考下面的翻译：` + `{ctx}\n参考上面的信息，把下面的文本翻译成...，注意不需要翻译上文，也不要额外解释`)
     * paired with explicit source-fidelity instructions + user-chosen register tags.
     */
    private fun buildHyMt3Prompt(
        adapterId: String,
        bodyText: String,
        isSingle: Boolean,
        sourceLang: Lang,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>,
        isZhTarget: Boolean,
        registerTags: List<RegisterTag>,
        useStyleAnchor: Boolean
    ): PromptPayload {
        val srcZh = if (sourceLang == Lang.AUTO) "" else "${sourceLang.chineseName}"
        val srcEn = if (sourceLang == Lang.AUTO) "" else "${sourceLang.englishName} "
        val styleDesc = composeStyleDirective(style, registerTags, customStyleNote, isZhTarget)
        val anchorClause = optionalAnchorClause(style, registerTags, customStyleNote, useStyleAnchor, isZhTarget)

        val user = if (isZhTarget) {
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("参考下面的翻译：")
                    glossary.take(15).forEach { appendLine("${it.source} 翻译成 ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    previousContext.takeLast(6).forEach { appendLine("${it.source} -> ${it.target}") }
                    appendLine("参考上面的信息，把下面的文本翻译成${targetLang.chineseName}，注意不需要翻译上文，也不要额外解释。")
                }
                if (isSingle) {
                    appendLine("请将以下${srcZh}漫画台词翻译为${targetLang.chineseName}。语气风格符合【${style.displayName}：$styleDesc】$anchorClause，只输出译文，不要解释：")
                } else {
                    appendLine("请将以下${srcZh}漫画对白逐条翻译为${targetLang.chineseName}。语气风格符合【${style.displayName}：$styleDesc】$anchorClause，严格保留每行开头的[编号]格式，只输出译文，不要解释：")
                }
                append(bodyText)
            }
        } else {
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("Refer to the following translation:")
                    glossary.take(15).forEach { appendLine("Translate ${it.source} into ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    previousContext.takeLast(6).forEach { appendLine("${it.source} -> ${it.target}") }
                    appendLine("Refer to the information above to translate the text below into ${targetLang.englishName}. Do not translate the context.")
                }
                if (isSingle) {
                    appendLine("Translate the following ${srcEn}comic line into ${targetLang.englishName}. Style matches [${style.displayName}: $styleDesc]$anchorClause. Output only the translation:")
                } else {
                    appendLine("Translate the following ${srcEn}comic lines into ${targetLang.englishName}. Style matches [${style.displayName}: $styleDesc]$anchorClause. Keep each [id] prefix and output only translations:")
                }
                append(bodyText)
            }
        }
        return wrapByAdapter(adapterId, user)
    }

    private fun buildQwen3Prompt(
        bodyText: String,
        isSingle: Boolean,
        sourceLang: Lang,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>,
        isZhTarget: Boolean,
        registerTags: List<RegisterTag>,
        useStyleAnchor: Boolean
    ): PromptPayload {
        val styleDesc = composeStyleDirective(style, registerTags, customStyleNote, isZhTarget)
        val anchorClause = optionalAnchorClause(style, registerTags, customStyleNote, useStyleAnchor, isZhTarget)
        val srcZh = if (sourceLang == Lang.AUTO) "" else sourceLang.chineseName
        val srcEn = if (sourceLang == Lang.AUTO) "" else "${sourceLang.englishName} "
        val user = buildString {
            appendLine("/no_think")
            if (glossary.isNotEmpty()) {
                appendLine("Glossary: " + glossary.take(15).joinToString("; ") { "${it.source}=${it.target}" })
            }
            if (previousContext.isNotEmpty()) {
                appendLine("Context (do not translate):")
                previousContext.takeLast(6).forEach { appendLine("${it.source} -> ${it.target}") }
            }
            if (isZhTarget) {
                val idRule = if (isSingle) "只输出译文" else "严格保留[编号]，只输出译文"
                appendLine("将以下${srcZh}漫画对白翻译为${targetLang.chineseName}。风格：【${style.displayName}：$styleDesc】$anchorClause。$idRule：")
            } else {
                val idRule = if (isSingle) "translation only" else "keep [id] format, translations only"
                appendLine("Translate these ${srcEn}comic lines into ${targetLang.englishName}. Style: [${style.displayName}: $styleDesc]$anchorClause. $idRule:")
            }
            append(bodyText)
        }
        return wrapByAdapter("qwen3_v1", user)
    }

    private fun buildSakuraPrompt(
        bodyText: String,
        isSingle: Boolean,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>,
        registerTags: List<RegisterTag>,
        useStyleAnchor: Boolean
    ): PromptPayload {
        val styleDesc = composeStyleDirective(style, registerTags, customStyleNote, isZhTarget = true)
        val anchorClause = optionalAnchorClause(style, registerTags, customStyleNote, useStyleAnchor, isZhTarget = true)
        val user = buildString {
            if (glossary.isNotEmpty()) {
                appendLine("根据以下术语表进行翻译：")
                glossary.take(15).forEach { appendLine("${it.source}->${it.target}") }
            }
            if (previousContext.isNotEmpty()) {
                appendLine("上文对照：")
                previousContext.takeLast(6).forEach { appendLine("${it.source} -> ${it.target}") }
            }
            val idRule = if (isSingle) "只输出译文" else "严格保留每行的 [编号]"
            appendLine("将下面的日文漫画对白翻译成自然流畅的中文（${style.displayName}，$styleDesc）$anchorClause，$idRule：")
            append(bodyText)
        }
        return wrapByAdapter("sakura_v1", user)
    }

    private fun wrapByAdapter(adapterId: String, userPrompt: String): PromptPayload {
        return when (adapterId) {
            "hymt3_v1" -> PromptPayload(
                systemPrompt = "",
                userPrompt = userPrompt,
                // Verified directly from Hy-MT3-1.8B-Q4_K_M.gguf header (hunyuan-dense)
                rawBuilder = { tmpl ->
                    when {
                        tmpl.contains("<｜hy_User｜>") ->
                            "<｜hy_begin▁of▁sentence｜><｜hy_User｜>$userPrompt<｜hy_Assistant｜>" to false
                        tmpl.contains("<|im_start|>") ->
                            "<|im_start|>user\n$userPrompt<|im_end|>\n<|im_start|>assistant\n" to false
                        else ->
                            "<｜hy_begin▁of▁sentence｜><｜hy_User｜>$userPrompt<｜hy_Assistant｜>" to false
                    }
                },
                stopWords = arrayOf(
                    "<｜hy_place▁holder▁no▁2｜>",
                    "<｜hy_place▁holder▁no▁8｜>",
                    "<｜hy_User｜>",
                    "<|im_end|>",
                    "<|eos|>",
                    "<|endoftext|>",
                    "<｜end▁of▁sentence｜>"
                )
            )
            "qwen3_v1" -> PromptPayload(
                systemPrompt = "",
                userPrompt = userPrompt,
                rawBuilder = { _ ->
                    "<|im_start|>user\n$userPrompt<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n" to false
                },
                stopWords = arrayOf("<|im_end|>", "<|endoftext|>")
            )
            "exaone_v1" -> PromptPayload(
                systemPrompt = "",
                userPrompt = userPrompt,
                rawBuilder = { _ ->
                    "[|user|]\n$userPrompt[|endofturn|]\n[|assistant|]\n" to false
                },
                stopWords = arrayOf("[|endofturn|]", "<|endoftext|>")
            )
            else -> PromptPayload(
                systemPrompt = "",
                userPrompt = userPrompt,
                rawBuilder = { _ ->
                    "<|im_start|>user\n$userPrompt<|im_end|>\n<|im_start|>assistant\n" to false
                },
                stopWords = arrayOf("<|im_end|>", "<|endoftext|>")
            )
        }
    }
}
