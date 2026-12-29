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

/**
 * Scales the same 3-layer translation goal (faithfulness -> style -> source-language nuance)
 * to each local model's actual capacity so small <=2B models avoid instruction bleeding
 * while 4B/7B models exploit richer register & context rules.
 */
enum class PromptTier(val label: String, val maxGlossaryHits: Int, val maxContextPairs: Int) {
    COMPACT("精简版 (≤2B)", 8, 4),
    STANDARD("标准三层 (4B)", 15, 6),
    FLAGSHIP("旗舰完整 (7B+)", 20, 8);

    companion object {
        fun fromModelSize(sizeBytes: Long): PromptTier = when {
            sizeBytes >= 4_000_000_000L -> FLAGSHIP
            sizeBytes >= 2_000_000_000L -> STANDARD
            else -> COMPACT
        }
    }
}

object PromptAdapters {

    /**
     * Dynamic glossary matching: only inject glossary entries that actually appear
     * in the current chunk's source text, preventing prompt bloat and small-model distraction.
     */
    fun matchGlossary(
        glossary: List<GlossaryEntry>,
        sourceText: String,
        maxItems: Int
    ): List<GlossaryEntry> {
        if (glossary.isEmpty() || sourceText.isBlank() || maxItems <= 0) return emptyList()
        val lower = sourceText.lowercase()
        return glossary.filter { entry ->
            val key = entry.source.trim()
            key.isNotEmpty() && lower.contains(key.lowercase())
        }.take(maxItems)
    }

    /**
     * Layer 1 (Highest priority): Strict semantic faithfulness — never distort meaning for style.
     */
    private fun faithfulnessRule(isZhTarget: Boolean): String = if (isZhTarget) {
        "【1.忠实原意（优先）】准确传达原文含义与事实，严禁增删信息、改写原意、套用固定模板词或擅自加戏。"
    } else {
        "[1. Faithfulness (Highest Priority)] Convey the exact source meaning accurately. Do not add, omit, fabricate details, apply stock phrases, or alter intent."
    }

    /**
     * Layer 2 (Secondary): Universal cross-language style & register tags affecting phrasing/rhythm only.
     */
    private fun styleRule(
        style: TranslationStyle,
        registerTags: List<RegisterTag>,
        customStyleNote: String,
        useStyleAnchor: Boolean,
        isZhTarget: Boolean
    ): String {
        val parts = mutableListOf<String>()
        parts.add("${style.displayName}：${if (isZhTarget) style.hyStyleDirective else style.hyStyleDirectiveEn}")
        if (registerTags.isNotEmpty()) {
            parts.add(
                registerTags.joinToString(if (isZhTarget) "；" else "; ") {
                    if (isZhTarget) it.directiveZh else it.directiveEn
                }
            )
        }
        val extra = customStyleNote.trim()
        if (extra.isNotEmpty()) {
            parts.add(if (isZhTarget) "作品补充：$extra" else "Series note: $extra")
        }
        val anchor = if (useStyleAnchor && registerTags.isEmpty() && extra.isEmpty()) {
            if (isZhTarget) "（语气参考例句：「${style.anchorZh}」）" else " (tone example: \"${style.anchorEn}\")"
        } else ""
        val joined = parts.joinToString(if (isZhTarget) "；" else "; ")
        return if (isZhTarget) {
            "【2.表达风格（仅调措辞节奏，不改原意）】$joined$anchor。"
        } else {
            "[2. Style (Wording & Cadence Only, Preserve Meaning)] $joined$anchor."
        }
    }

    /**
     * Layer 3 (Automatic per detected source language): Subtle linguistic nuance without polluting other languages.
     */
    private fun sourceNuanceRule(effectiveSourceLang: Lang, isZhTarget: Boolean): String? =
        if (isZhTarget) {
            when (effectiveSourceLang) {
                Lang.KO -> "【3.语种细化·韩语】依据句尾与称呼还原礼貌距离和亲疏关系，保留自然停顿，不统一成同一种腔调。"
                Lang.JA -> "【3.语种细化·日语】留意自称/他称、称呼后缀与语尾传达的人物关系和语气，避免生硬直译主语。"
                Lang.EN -> "【3.语种细化·英语】还原头衔称呼、正式/口语缩略及措辞强弱所体现的关系与情绪，理顺目标语语序。"
                Lang.FR -> "【3.语种细化·法语】区分第二人称尊称（vous/tu）及称呼所体现的礼貌距离，表达自然流畅。"
                Lang.ES -> "【3.语种细化·西班牙语】区分第二人称礼貌层级（usted/tú）与称呼语气，保持对白自然。"
                Lang.ZH_HANS, Lang.ZH_HANT -> "【3.语种细化·中文】保留原文称呼、语气词与简练节奏，准确传达亲疏关系。"
                Lang.AUTO -> null
            }
        } else {
            when (effectiveSourceLang) {
                Lang.KO -> "[3. Source Nuance - Korean] Reflect politeness distance and intimacy implied by endings and address terms without flattening everyone into one tone."
                Lang.JA -> "[3. Source Nuance - Japanese] Reflect speaker persona and distance from pronouns, address suffixes, and sentence endings; avoid stiff literal subjects."
                Lang.EN -> "[3. Source Nuance - English] Mirror relational distance from titles, contractions, and register while adapting word order naturally."
                Lang.FR -> "[3. Source Nuance - French] Preserve politeness distance implied by vous/tu and address terms with natural phrasing."
                Lang.ES -> "[3. Source Nuance - Spanish] Preserve politeness distance implied by usted/tú and natural conversational cadence."
                Lang.ZH_HANS, Lang.ZH_HANT -> "[3. Source Nuance - Chinese] Preserve original forms of address, tone particles, and concise rhythm."
                Lang.AUTO -> null
            }
        }

    private fun compactSourceNuance(effectiveSourceLang: Lang, isZhTarget: Boolean): String? =
        if (isZhTarget) {
            when (effectiveSourceLang) {
                Lang.KO -> "韩语留意句尾礼貌亲疏"
                Lang.JA -> "日语留意称呼与语尾"
                Lang.EN -> "英语理顺口语语序"
                Lang.FR -> "法语区分vous/tu"
                Lang.ES -> "西语区分usted/tú"
                else -> null
            }
        } else {
            when (effectiveSourceLang) {
                Lang.KO -> "keep Korean politeness nuance"
                Lang.JA -> "keep Japanese address/ending nuance"
                Lang.EN -> "adapt English register naturally"
                Lang.FR -> "preserve vous/tu distance"
                Lang.ES -> "preserve usted/tú distance"
                else -> null
            }
        }

    private fun composeLayeredInstructions(
        effectiveSourceLang: Lang,
        style: TranslationStyle,
        registerTags: List<RegisterTag>,
        customStyleNote: String,
        useStyleAnchor: Boolean,
        isZhTarget: Boolean,
        promptTier: PromptTier = PromptTier.STANDARD
    ): String {
        if (promptTier == PromptTier.COMPACT) {
            val extra = customStyleNote.trim().take(60)
            val topTags = registerTags.take(2)
            val anchor = if (useStyleAnchor && topTags.isEmpty() && extra.isEmpty()) {
                if (isZhTarget) "（参考：「${style.anchorZh}」）" else " (e.g. \"${style.anchorEn}\")"
            } else ""
            val nuance = compactSourceNuance(effectiveSourceLang, isZhTarget)
            return if (isZhTarget) {
                buildList {
                    add("忠实原意不增删")
                    add("风格:${style.displayName}$anchor")
                    if (topTags.isNotEmpty()) add(topTags.joinToString("/") { it.label })
                    if (extra.isNotEmpty()) add("补充:$extra")
                    if (nuance != null) add(nuance)
                }.joinToString("；") + "。"
            } else {
                buildList {
                    add("Faithful meaning only")
                    add("Style: ${style.displayName}$anchor")
                    if (topTags.isNotEmpty()) add(topTags.joinToString(", ") { it.directiveEn })
                    if (extra.isNotEmpty()) add("Note: $extra")
                    if (nuance != null) add(nuance)
                }.joinToString("; ") + "."
            }
        }

        return buildString {
            append(faithfulnessRule(isZhTarget))
            append('\n')
            append(styleRule(style, registerTags, customStyleNote, useStyleAnchor, isZhTarget))
            sourceNuanceRule(effectiveSourceLang, isZhTarget)?.let {
                append('\n')
                append(it)
            }
            if (promptTier == PromptTier.FLAGSHIP) {
                append('\n')
                append(
                    if (isZhTarget) {
                        "【一致性校验】确保跨句人称、称谓与语气连贯；省略主语可结合上文自然补全，但严禁编造事实。"
                    } else {
                        "[Consistency] Keep pronouns, forms of address, and tone consistent across lines; resolve omitted subjects from context without inventing facts."
                    }
                )
            }
        }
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
        useStyleAnchor: Boolean = false,
        effectiveSourceLang: Lang = sourceLang,
        promptTier: PromptTier = PromptTier.STANDARD
    ): PromptPayload {
        val isSingle = items.size == 1
        // For single-bubble pages, omit [id] prefix so Hy-MT3 uses its exact native highest-accuracy format
        val bodyText = if (isSingle) items[0].text else items.joinToString("\n") { "[${it.bubble.id}] ${it.text}" }
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT

        return when (adapterId) {
            "qwen3_v1" -> buildQwen3Prompt(
                bodyText, isSingle, sourceLang, targetLang, style, customStyleNote,
                glossary, previousContext, isZhTarget, registerTags, useStyleAnchor, effectiveSourceLang, promptTier
            )
            "sakura_v1" -> buildSakuraPrompt(
                bodyText, isSingle, style, customStyleNote,
                glossary, previousContext, registerTags, useStyleAnchor, effectiveSourceLang, promptTier
            )
            "galtransl_v3" -> buildGalTranslPrompt(
                bodyText, glossary, previousContext, promptTier
            )
            "fumeto_ja_zh_v1" -> buildFumetoJaZhPrompt(
                bodyText, glossary, promptTier
            )
            "gemma_translate_v1" -> buildGemmaTranslatePrompt(
                bodyText, isSingle, sourceLang, targetLang, style, customStyleNote,
                glossary, previousContext, isZhTarget, registerTags, useStyleAnchor, effectiveSourceLang, promptTier
            )
            else -> buildHyMt3Prompt(
                adapterId, bodyText, isSingle, sourceLang, targetLang, style, customStyleNote,
                glossary, previousContext, isZhTarget, registerTags, useStyleAnchor, effectiveSourceLang, promptTier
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
        useStyleAnchor: Boolean = false,
        effectiveSourceLang: Lang = sourceLang,
        promptTier: PromptTier = PromptTier.STANDARD
    ): PromptPayload {
        if (adapterId == "galtransl_v3") {
            return buildGalTranslPrompt(text, glossary, previousContext, promptTier)
        }
        if (adapterId == "fumeto_ja_zh_v1") {
            return buildFumetoJaZhPrompt(text, glossary, promptTier)
        }
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
        val layers = composeLayeredInstructions(effectiveSourceLang, style, registerTags, customStyleNote, useStyleAnchor, isZhTarget, promptTier)
        val user = if (isZhTarget) {
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("参考下面的翻译：")
                    glossary.take(promptTier.maxGlossaryHits).forEach { appendLine("${it.source} 翻译成 ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    previousContext.takeLast(promptTier.maxContextPairs).forEach { appendLine("${it.source} -> ${it.target}") }
                    appendLine("参考上面的信息，把下面的文本翻译成${targetLang.chineseName}，注意不需要翻译上文，也不要额外解释。")
                }
                appendLine(layers)
                append("请将以下文本翻译为${targetLang.chineseName}，只输出译文：\n")
                append(text)
            }
        } else {
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("Refer to the following translation:")
                    glossary.take(promptTier.maxGlossaryHits).forEach { appendLine("Translate ${it.source} into ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    previousContext.takeLast(promptTier.maxContextPairs).forEach { appendLine("${it.source} -> ${it.target}") }
                    appendLine("Refer to the information above to translate the text below into ${targetLang.englishName}. Do not translate the context.")
                }
                appendLine(layers)
                append("Translate into ${targetLang.englishName}. Output only the translation:\n")
                append(text)
            }
        }
        return wrapByAdapter(adapterId, user)
    }

    /**
     * Lightweight second-pass colloquial polishing prompt keeping the exact same priority order:
     * faithfulness -> universal style -> detected source-language nuance.
     */
    fun buildPolishBatchPrompt(
        adapterId: String,
        pairs: List<Pair<Int, Pair<String, String>>>,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        registerTags: List<RegisterTag> = emptyList(),
        effectiveSourceLang: Lang = Lang.AUTO,
        promptTier: PromptTier = PromptTier.STANDARD
    ): PromptPayload {
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
        val layers = composeLayeredInstructions(effectiveSourceLang, style, registerTags, customStyleNote, useStyleAnchor = false, isZhTarget = isZhTarget, promptTier = promptTier)
        val lines = pairs.joinToString("\n") { (id, st) ->
            "[$id] 原文: ${st.first} || 初译: ${st.second}"
        }
        val user = if (isZhTarget) {
            buildString {
                appendLine(layers)
                appendLine("请作为漫画汉化校对，将下面每条「初译」去翻译腔并理顺成自然的${targetLang.chineseName}对白（不改变原意、不增删事实、不弱化或放大情绪）。")
                appendLine("严格按每行 [编号] 润色后译文 输出，不要输出“原文/初译”字样或解释：")
                append(lines)
            }
        } else {
            buildString {
                appendLine(layers)
                appendLine("Act as a comic lettering editor. Smooth each draft into natural ${targetLang.englishName} dialogue without altering meaning or emotional strength.")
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
        registerTags: List<RegisterTag> = emptyList(),
        effectiveSourceLang: Lang = Lang.AUTO,
        promptTier: PromptTier = PromptTier.STANDARD
    ): PromptPayload {
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
        val layers = composeLayeredInstructions(effectiveSourceLang, style, registerTags, customStyleNote, useStyleAnchor = false, isZhTarget = isZhTarget, promptTier = promptTier)
        val user = if (isZhTarget) {
            "$layers\n请将下面这句初译润色成自然的${targetLang.chineseName}对白（只去掉生硬翻译腔，不改变原意）。只输出润色后的台词：\n原文：$sourceText\n初译：$draftTranslation"
        } else {
            "$layers\nPolish this comic draft into natural ${targetLang.englishName} dialogue without altering meaning. Output only the polished line:\nSource: $sourceText\nDraft: $draftTranslation"
        }
        return wrapByAdapter(adapterId, user)
    }

    /**
     * Uses Tencent Hy-MT3's official terminology & context phrasing paired with the capacity-tiered rules.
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
        useStyleAnchor: Boolean,
        effectiveSourceLang: Lang,
        promptTier: PromptTier
    ): PromptPayload {
        val srcZh = if (sourceLang == Lang.AUTO) "" else "${sourceLang.chineseName}"
        val srcEn = if (sourceLang == Lang.AUTO) "" else "${sourceLang.englishName} "
        val layers = composeLayeredInstructions(effectiveSourceLang, style, registerTags, customStyleNote, useStyleAnchor, isZhTarget, promptTier)

        val user = if (isZhTarget) {
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("参考下面的翻译：")
                    glossary.take(promptTier.maxGlossaryHits).forEach { appendLine("${it.source} 翻译成 ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    previousContext.takeLast(promptTier.maxContextPairs).forEach { appendLine("${it.source} -> ${it.target}") }
                    appendLine("参考上面的信息，把下面的文本翻译成${targetLang.chineseName}，注意不需要翻译上文，也不要额外解释。")
                }
                appendLine(layers)
                if (isSingle) {
                    appendLine("请将以下${srcZh}漫画台词翻译为${targetLang.chineseName}，只输出译文，不要解释：")
                } else {
                    appendLine("请将以下${srcZh}漫画对白逐条翻译为${targetLang.chineseName}，严格保留每行开头的[编号]格式，只输出译文，不要解释：")
                }
                append(bodyText)
            }
        } else {
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("Refer to the following translation:")
                    glossary.take(promptTier.maxGlossaryHits).forEach { appendLine("Translate ${it.source} into ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    previousContext.takeLast(promptTier.maxContextPairs).forEach { appendLine("${it.source} -> ${it.target}") }
                    appendLine("Refer to the information above to translate the text below into ${targetLang.englishName}. Do not translate the context.")
                }
                appendLine(layers)
                if (isSingle) {
                    appendLine("Translate the following ${srcEn}comic line into ${targetLang.englishName}. Output only the translation:")
                } else {
                    appendLine("Translate the following ${srcEn}comic lines into ${targetLang.englishName}. Keep each [id] prefix and output only translations:")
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
        useStyleAnchor: Boolean,
        effectiveSourceLang: Lang,
        promptTier: PromptTier
    ): PromptPayload {
        val srcZh = if (sourceLang == Lang.AUTO) "" else sourceLang.chineseName
        val srcEn = if (sourceLang == Lang.AUTO) "" else "${sourceLang.englishName} "
        val layers = composeLayeredInstructions(effectiveSourceLang, style, registerTags, customStyleNote, useStyleAnchor, isZhTarget, promptTier)
        val user = buildString {
            appendLine("/no_think")
            if (glossary.isNotEmpty()) {
                appendLine("Glossary: " + glossary.take(promptTier.maxGlossaryHits).joinToString("; ") { "${it.source}=${it.target}" })
            }
            if (previousContext.isNotEmpty()) {
                appendLine("Context (do not translate):")
                previousContext.takeLast(promptTier.maxContextPairs).forEach { appendLine("${it.source} -> ${it.target}") }
            }
            appendLine(layers)
            if (isZhTarget) {
                val idRule = if (isSingle) "只输出译文" else "严格保留[编号]，只输出译文"
                appendLine("将以下${srcZh}漫画对白翻译为${targetLang.chineseName}。$idRule：")
            } else {
                val idRule = if (isSingle) "translation only" else "keep [id] format, translations only"
                appendLine("Translate these ${srcEn}comic lines into ${targetLang.englishName}. $idRule:")
            }
            append(bodyText)
        }
        return wrapByAdapter("qwen3_v1", user)
    }

    private fun buildGemmaTranslatePrompt(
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
        useStyleAnchor: Boolean,
        effectiveSourceLang: Lang,
        promptTier: PromptTier
    ): PromptPayload {
        val srcLabel = if (sourceLang == Lang.AUTO) "auto-detected" else "${sourceLang.englishName} (${sourceLang.code})"
        val tgtLabel = "${targetLang.englishName} (${targetLang.code})"
        val layers = composeLayeredInstructions(effectiveSourceLang, style, registerTags, customStyleNote, useStyleAnchor, isZhTarget, promptTier)
        val user = buildString {
            appendLine("You are a professional $srcLabel to $tgtLabel comic translator. Produce only the ${targetLang.englishName} translation without commentary.")
            if (glossary.isNotEmpty()) {
                appendLine("Glossary: " + glossary.take(promptTier.maxGlossaryHits).joinToString("; ") { "${it.source} -> ${it.target}" })
            }
            if (previousContext.isNotEmpty()) {
                appendLine("Previous lines (reference only, do not translate):")
                previousContext.takeLast(promptTier.maxContextPairs).forEach { appendLine("${it.source} -> ${it.target}") }
            }
            appendLine(layers)
            if (isSingle) {
                appendLine("Translate into ${targetLang.englishName}:")
            } else {
                appendLine("Translate each line into ${targetLang.englishName} keeping every [id] prefix exactly:")
            }
            append(bodyText)
        }
        return wrapByAdapter("gemma_translate_v1", user)
    }

    /**
     * Exact official prompt format for Sakura-GalTransl-7B-v3.7 & GalTransl-v4-4B-2601.
     */
    private fun buildGalTranslPrompt(
        bodyText: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>,
        promptTier: PromptTier
    ): PromptPayload {
        val user = buildString {
            if (previousContext.isNotEmpty()) {
                append("历史翻译：")
                appendLine(previousContext.takeLast(promptTier.maxContextPairs).joinToString("\n") { it.target })
                appendLine()
            }
            appendLine("参考以下术语表（可为空，格式为src->dst #备注）：")
            glossary.take(promptTier.maxGlossaryHits).forEach { appendLine("${it.source}->${it.target}") }
            appendLine()
            appendLine("根据以上术语表的对应关系和备注，结合历史剧情和上下文，将下面的文本从日文翻译成简体中文：")
            append(bodyText)
        }
        return wrapByAdapter("galtransl_v3", user)
    }

    /**
     * Exact trained prompt format for fumetodev/Hy-MT2-1.8B-JP-Manga-Finetune-chinese-zh-Hans-v1-GGUF:
     * Chinese glossary block + English instruction line (do NOT translate instruction to Chinese).
     */
    private fun buildFumetoJaZhPrompt(
        bodyText: String,
        glossary: List<GlossaryEntry>,
        promptTier: PromptTier
    ): PromptPayload {
        val user = buildString {
            if (glossary.isNotEmpty()) {
                appendLine("Reference the following manga translations:")
                glossary.take(promptTier.maxGlossaryHits).forEach { appendLine("${it.source}对应“${it.target}”") }
                appendLine()
            }
            appendLine("Translate the following text from Japanese into Simplified Chinese as natural, concise manga dialogue. Preserve specific nouns, exact meaning, speaker intent, tone, punctuation, and sound effects. Output only the translated result without any explanation:")
            appendLine()
            append(bodyText)
        }
        return wrapByAdapter("fumeto_ja_zh_v1", user)
    }

    private fun buildSakuraPrompt(
        bodyText: String,
        isSingle: Boolean,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>,
        registerTags: List<RegisterTag>,
        useStyleAnchor: Boolean,
        effectiveSourceLang: Lang,
        promptTier: PromptTier
    ): PromptPayload {
        val resolvedLang = if (effectiveSourceLang == Lang.AUTO) Lang.JA else effectiveSourceLang
        val layers = composeLayeredInstructions(resolvedLang, style, registerTags, customStyleNote, useStyleAnchor, isZhTarget = true, promptTier = promptTier)
        val user = buildString {
            if (glossary.isNotEmpty()) {
                appendLine("根据以下术语表进行翻译：")
                glossary.take(promptTier.maxGlossaryHits).forEach { appendLine("${it.source}->${it.target}") }
            }
            if (previousContext.isNotEmpty()) {
                appendLine("上文对照：")
                previousContext.takeLast(promptTier.maxContextPairs).forEach { appendLine("${it.source} -> ${it.target}") }
            }
            appendLine(layers)
            val idRule = if (isSingle) "只输出译文" else "严格保留每行的 [编号]"
            appendLine("将下面的日文漫画对白翻译成自然流畅的中文，$idRule：")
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
            "sakura_v1" -> PromptPayload(
                systemPrompt = "",
                userPrompt = userPrompt,
                // Official Sakura-1.5B-Qwen2.5-v1.0 ChatML prompt structure with required system role
                rawBuilder = { _ ->
                    "<|im_start|>system\n你是一个轻小说翻译模型，可以流畅通顺地以日本轻小说的风格将日文翻译成简体中文，并联系上下文正确使用人称代词，不擅自添加原文中没有的代词。<|im_end|>\n<|im_start|>user\n$userPrompt<|im_end|>\n<|im_start|>assistant\n" to false
                },
                stopWords = arrayOf("<|im_end|>", "<|endoftext|>")
            )
            "galtransl_v3" -> PromptPayload(
                systemPrompt = "",
                userPrompt = userPrompt,
                // Official Sakura-GalTransl-7B-v3.7 / GalTransl-v4-4B-2601 system prompt
                rawBuilder = { _ ->
                    "<|im_start|>system\n你是一个视觉小说翻译模型，可以通顺地使用给定的术语表以指定的风格将日文翻译成简体中文，并联系上下文正确使用人称代词，注意不要混淆使役态和被动态的主语和宾语，不要擅自添加原文中没有的特殊符号，也不要擅自增加或减少换行。<|im_end|>\n<|im_start|>user\n$userPrompt<|im_end|>\n<|im_start|>assistant\n" to false
                },
                stopWords = arrayOf("<|im_end|>", "<|endoftext|>")
            )
            "fumeto_ja_zh_v1" -> PromptPayload(
                systemPrompt = "",
                userPrompt = userPrompt,
                // Base model is tencent/Hy-MT2-1.8B (hunyuan-dense)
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
            "gemma_translate_v1" -> PromptPayload(
                systemPrompt = "",
                userPrompt = userPrompt,
                // TranslateGemma (Gemma 3) supports user/model turns only (no system role)
                rawBuilder = { _ ->
                    "<start_of_turn>user\n$userPrompt<end_of_turn>\n<start_of_turn>model\n" to false
                },
                stopWords = arrayOf("<end_of_turn>", "<eos>", "<start_of_turn>")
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
