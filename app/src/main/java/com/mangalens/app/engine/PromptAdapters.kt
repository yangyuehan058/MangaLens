package com.mangalens.app.engine

import com.mangalens.app.core.ContextPair
import com.mangalens.app.core.GlossaryEntry
import com.mangalens.app.core.Lang
import com.mangalens.app.core.OcrItem
import com.mangalens.app.core.TranslationStyle

data class PromptPayload(
    val systemPrompt: String,
    val userPrompt: String,
    val rawBuilder: ((modelTemplate: String) -> Pair<String, Boolean>)? = null,
    val stopWords: Array<String> = emptyArray()
)

object PromptAdapters {

    fun buildBatchPrompt(
        adapterId: String,
        items: List<OcrItem>,
        sourceLang: Lang,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>
    ): PromptPayload {
        val numberedLines = items.joinToString("\n") { "[${it.bubble.id}] ${it.text}" }
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT

        return when (adapterId) {
            "qwen3_v1" -> buildQwen3Prompt(
                numberedLines, sourceLang, targetLang, style, customStyleNote, glossary, previousContext, isZhTarget
            )
            "sakura_v1" -> buildSakuraPrompt(
                numberedLines, style, customStyleNote, glossary, previousContext
            )
            else -> buildHyMt3Prompt(
                adapterId, numberedLines, sourceLang, targetLang, style, customStyleNote, glossary, previousContext, isZhTarget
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
        previousContext: List<ContextPair> = emptyList()
    ): PromptPayload {
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
        val extraNote = customStyleNote.trim()
        val user = if (isZhTarget) {
            val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirective}；补充要求：$extraNote" else style.hyStyleDirective
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("参考下面的翻译：")
                    glossary.take(12).forEach { appendLine("${it.source} 翻译成 ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    appendLine("前文对照（仅作语气与称谓参考）：")
                    previousContext.takeLast(4).forEach { appendLine("${it.source} => ${it.target}") }
                }
                append("请将以下文本翻译为${targetLang.chineseName}。注意翻译的风格要严格符合【$styleDesc】，只输出结果，不要额外解释：\n")
                append(text)
            }
        } else {
            val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirectiveEn}; $extraNote" else style.hyStyleDirectiveEn
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("Reference the following translations:")
                    glossary.take(12).forEach { appendLine("${it.source} translates to ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    appendLine("Previous dialogue (tone reference only):")
                    previousContext.takeLast(4).forEach { appendLine("${it.source} => ${it.target}") }
                }
                append("Please translate the following text into ${targetLang.englishName}. Note that the translation style must strictly conform to [$styleDesc]. Only output the translated result:\n")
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
        customStyleNote: String
    ): PromptPayload {
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
        val extraNote = customStyleNote.trim()
        val lines = pairs.joinToString("\n") { (id, st) ->
            "[$id] 原文: ${st.first} || 初译: ${st.second}"
        }
        val user = if (isZhTarget) {
            val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirective}；补充：$extraNote" else style.hyStyleDirective
            buildString {
                appendLine("请作为漫画汉化校对，在不改变原意、不弱化情绪的前提下，将下面每条「初译」润色成更地道流畅的${targetLang.chineseName}对白（去掉多余的“的/地/我的/你的”、理顺语序、保留称谓敬语与停顿，符合【$styleDesc】）。")
                appendLine("严格按每行 [编号] 润色后译文 输出，不要输出“原文/初译”字样或解释：")
                append(lines)
            }
        } else {
            val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirectiveEn}; $extraNote" else style.hyStyleDirectiveEn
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
        customStyleNote: String
    ): PromptPayload {
        val isZhTarget = targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
        val extraNote = customStyleNote.trim()
        val user = if (isZhTarget) {
            val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirective}；补充：$extraNote" else style.hyStyleDirective
            "请作为漫画汉化校对，在不改变原意、不弱化情绪的前提下润色下面这句初译，去掉生硬翻译腔（多余的“的/地/我的/你的”等），使其符合【$styleDesc】。只输出润色后的台词：\n原文：$sourceText\n初译：$draftTranslation"
        } else {
            val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirectiveEn}; $extraNote" else style.hyStyleDirectiveEn
            "Polish this comic draft translation into more natural ${targetLang.englishName} dialogue matching [$styleDesc], keeping exact meaning. Output only the polished line:\nSource: $sourceText\nDraft: $draftTranslation"
        }
        return wrapByAdapter(adapterId, user)
    }

    /**
     * Uses Tencent Hy-MT3's official Style Control template (`注意翻译的风格要严格符合【...】`)
     * combined with concise terminology and bilingual previous-page context pairs.
     */
    private fun buildHyMt3Prompt(
        adapterId: String,
        numberedLines: String,
        sourceLang: Lang,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>,
        isZhTarget: Boolean
    ): PromptPayload {
        val srcZh = if (sourceLang == Lang.AUTO) "" else "${sourceLang.chineseName}"
        val srcEn = if (sourceLang == Lang.AUTO) "" else "${sourceLang.englishName} "
        val extraNote = customStyleNote.trim()

        val user = if (isZhTarget) {
            val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirective}；补充：$extraNote" else style.hyStyleDirective
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("参考下面的翻译：")
                    glossary.take(15).forEach { appendLine("${it.source} 翻译成 ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    appendLine("前文对照（仅作语境参考，勿重复输出）：")
                    previousContext.takeLast(6).forEach { appendLine("${it.source} => ${it.target}") }
                }
                appendLine("请将以下${srcZh}漫画对白逐条翻译为${targetLang.chineseName}。注意翻译的风格要严格符合【$styleDesc】，上下句语气连贯自然，严格保留每行开头的[编号]格式，不要额外解释：")
                append(numberedLines)
            }
        } else {
            val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirectiveEn}; $extraNote" else style.hyStyleDirectiveEn
            buildString {
                if (glossary.isNotEmpty()) {
                    appendLine("Reference the following translations:")
                    glossary.take(15).forEach { appendLine("${it.source} translates to ${it.target}") }
                }
                if (previousContext.isNotEmpty()) {
                    appendLine("Previous dialogue (context only, do not output):")
                    previousContext.takeLast(6).forEach { appendLine("${it.source} => ${it.target}") }
                }
                appendLine("Please translate the following ${srcEn}comic dialogue into ${targetLang.englishName}. Note that the translation style must strictly conform to [$styleDesc] with cohesive dialogue flow. Keep each [id] prefix, output only translations:")
                append(numberedLines)
            }
        }
        return wrapByAdapter(adapterId, user)
    }

    private fun buildQwen3Prompt(
        numberedLines: String,
        sourceLang: Lang,
        targetLang: Lang,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>,
        isZhTarget: Boolean
    ): PromptPayload {
        val extraNote = customStyleNote.trim()
        val srcZh = if (sourceLang == Lang.AUTO) "" else sourceLang.chineseName
        val srcEn = if (sourceLang == Lang.AUTO) "" else "${sourceLang.englishName} "
        val user = buildString {
            appendLine("/no_think")
            if (glossary.isNotEmpty()) {
                appendLine("Glossary: " + glossary.take(15).joinToString("; ") { "${it.source}=${it.target}" })
            }
            if (previousContext.isNotEmpty()) {
                appendLine("Context:")
                previousContext.takeLast(4).forEach { appendLine("${it.source} => ${it.target}") }
            }
            if (isZhTarget) {
                val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirective}；$extraNote" else style.hyStyleDirective
                appendLine("将以下${srcZh}漫画对白翻译为${targetLang.chineseName}。风格要求：$styleDesc。严格保留[编号]，只输出译文：")
            } else {
                val styleDesc = if (extraNote.isNotEmpty()) "${style.hyStyleDirectiveEn}; $extraNote" else style.hyStyleDirectiveEn
                appendLine("Translate these ${srcEn}comic lines into ${targetLang.englishName}. Style: $styleDesc. Keep [id] format, translations only:")
            }
            append(numberedLines)
        }
        return wrapByAdapter("qwen3_v1", user)
    }

    private fun buildSakuraPrompt(
        numberedLines: String,
        style: TranslationStyle,
        customStyleNote: String,
        glossary: List<GlossaryEntry>,
        previousContext: List<ContextPair>
    ): PromptPayload {
        val extraNote = customStyleNote.trim()
        val user = buildString {
            if (glossary.isNotEmpty()) {
                appendLine("根据以下术语表进行翻译：")
                glossary.take(15).forEach { appendLine("${it.source}->${it.target}") }
            }
            if (previousContext.isNotEmpty()) {
                appendLine("上文对照：")
                previousContext.takeLast(4).forEach { appendLine("${it.source} => ${it.target}") }
            }
            val note = if (extraNote.isNotEmpty()) "（${style.displayName}，$extraNote）" else "（${style.displayName}）"
            appendLine("将下面的日文漫画对白翻译成自然流畅的中文$note，严格保留每行的 [编号]：")
            append(numberedLines)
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
