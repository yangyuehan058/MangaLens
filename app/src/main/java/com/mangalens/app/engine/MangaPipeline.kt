package com.mangalens.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.mangalens.app.core.AppSettings
import com.mangalens.app.core.BitmapUtils
import com.mangalens.app.core.ContextPair
import com.mangalens.app.core.DeviceProfiler
import com.mangalens.app.core.Lang
import com.mangalens.app.core.OcrItem
import com.mangalens.app.core.PipelineResult
import com.mangalens.app.core.PipelineTiming
import com.mangalens.app.core.TranslatedBubble
import com.mangalens.app.modelhub.ModelRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * End-to-end 5-step local offline comic translation pipeline with:
 * - Automatic source language detection (JP / KR / EN / FR / ES / ZH -> Target)
 * - Style-controlled translation (Hy-MT3 official 【style】 directive + custom note + mild sampling)
 * - Bilingual cross-page context memory (last 4 source=>target pairs for consistent honorifics & tone)
 * - Progressive chunk rendering for dense/long pages
 */
class MangaPipeline(
    private val context: Context,
    private val modelRegistry: ModelRegistry
) {
    private val detector = BubbleDetector(context)
    private val ocrEngine = PpOcrEngine(context)

    private val lastPageContext = ArrayDeque<ContextPair>()
    private val resultCache = LinkedHashMap<Long, PipelineResult>(16, 0.75f, true)

    fun clearContextMemory() {
        lastPageContext.clear()
        resultCache.clear()
    }

    suspend fun translatePage(
        bitmap: Bitmap,
        settings: AppSettings,
        useCache: Boolean = true,
        onProgress: ((String) -> Unit)? = null,
        onPartialResult: ((PipelineResult) -> Unit)? = null
    ): PipelineResult = withContext(Dispatchers.Default) {
        val totalStart = SystemClock.elapsedRealtime()

        if (BitmapUtils.isLikelyBlackSecureFrame(bitmap)) {
            return@withContext PipelineResult(
                bubbles = emptyList(),
                timing = PipelineTiming(),
                warning = "检测到纯黑画面：当前应用可能启用了防截屏保护 (FLAG_SECURE)。"
            )
        }

        val cacheKey = BitmapUtils.computeSimpleHash(bitmap) xor
            (settings.sourceLang.ordinal.toLong() shl 16) xor
            (settings.targetLang.ordinal.toLong() shl 24) xor
            (settings.comicMode.ordinal.toLong() shl 32) xor
            (settings.translationStyle.ordinal.toLong() shl 40) xor
            settings.customStyleNote.hashCode().toLong() xor
            settings.glossary.hashCode().toLong() xor
            settings.activeLlmModelId.hashCode().toLong()

        if (useCache) {
            resultCache[cacheKey]?.let {
                Log.i(TAG, "Cache hit for page hash=$cacheKey")
                return@withContext it
            }
        }

        // Step 1: Detect bubbles & text regions
        onProgress?.invoke("1/3 定位气泡…")
        val detStart = SystemClock.elapsedRealtime()
        val rawRegions = detector.detect(bitmap)
        val orderedBubbles = ReadingOrderSorter.buildOrderedBubbles(
            raw = rawRegions,
            mode = settings.comicMode,
            includeFreeText = settings.translateFreeText
        )
        val detMs = SystemClock.elapsedRealtime() - detStart

        if (orderedBubbles.isEmpty()) {
            return@withContext PipelineResult(
                bubbles = emptyList(),
                timing = PipelineTiming(detectMs = detMs, totalMs = SystemClock.elapsedRealtime() - totalStart),
                warning = "未检测到气泡或文本区域"
            )
        }

        // Step 2: OCR per detected text box (with AUTO script detection)
        onProgress?.invoke("2/3 识别文字 (${orderedBubbles.size} 处)…")
        val ocrStart = SystemClock.elapsedRealtime()
        val ocrItems = mutableListOf<OcrItem>()
        for (bubble in orderedBubbles) {
            val item = ocrEngine.recognizeBubble(bitmap, bubble, settings.sourceLang, settings.comicMode)
            val cleanedText = normalizeOcrForTranslation(item.text)
            if (cleanedText.isNotBlank()) {
                ocrItems.add(item.copy(text = cleanedText))
            }
        }
        val ocrMs = SystemClock.elapsedRealtime() - ocrStart

        if (ocrItems.isEmpty()) {
            return@withContext PipelineResult(
                bubbles = emptyList(),
                timing = PipelineTiming(
                    detectMs = detMs,
                    ocrMs = ocrMs,
                    totalMs = SystemClock.elapsedRealtime() - totalStart
                ),
                warning = "检测到 ${orderedBubbles.size} 个区域，但未识别出有效文字"
            )
        }

        val bgSamples = ocrItems.associate { item ->
            item.bubble.id to BitmapUtils.sampleBackground(bitmap, item.bubble.textBox, item.bubble.bubbleBox)
        }

        val detectedScriptHint = if (settings.sourceLang == Lang.AUTO) {
            detectDominantLang(ocrItems.joinToString(" ") { it.text })
        } else {
            settings.sourceLang
        }

        // Step 3: Load local LLM & run style-controlled translation
        val activeSpec = modelRegistry.getActiveLlmSpec(settings.activeLlmModelId)
        val modelFile = activeSpec?.let { modelRegistry.getInstalledModelFile(it) }
        val trStart = SystemClock.elapsedRealtime()

        val translations = LinkedHashMap<Int, String>()
        var warning: String? = null
        val modelLabel = activeSpec?.displayName ?: "未安装模型"

        if (activeSpec == null || modelFile == null || !modelFile.exists()) {
            warning = "尚未安装本地翻译模型，请前往「模型」页下载或导入"
            ocrItems.forEach { translations[it.bubble.id] = it.text }
        } else {
            onProgress?.invoke("3/3 加载 ${activeSpec.displayName}…")
            val dynamicCtx = if (DeviceProfiler.inspect(context).totalRamMB >= 5500L) 1536 else 1024
            val loaded = LlamaBridge.ensureLoaded(
                modelFile = modelFile,
                nCtx = dynamicCtx,
                nThreads = settings.llmThreads,
                idleUnloadMinutes = settings.idleUnloadMinutes
            )
            if (!loaded) {
                warning = "模型加载失败：请检查可用内存或文件完整性"
                ocrItems.forEach { translations[it.bubble.id] = it.text }
            } else {
                val totalChars = ocrItems.sumOf { it.text.length }
                val chunks = if (ocrItems.size >= 5 || totalChars >= 120) {
                    ocrItems.chunked(4)
                } else {
                    listOf(ocrItems)
                }

                var rollingContext = lastPageContext.toList()
                val promptLang = if (settings.sourceLang == Lang.AUTO) Lang.AUTO else settings.sourceLang

                for ((ci, chunk) in chunks.withIndex()) {
                    val label = if (chunks.size > 1) {
                        "3/3 译文中 (${ci + 1}/${chunks.size}) · ${settings.translationStyle.shortName}"
                    } else {
                        "3/3 译文中 (${chunk.size} 处) · ${settings.translationStyle.shortName}"
                    }
                    onProgress?.invoke(label)

                    val expectedIds = chunk.map { it.bubble.id }
                    val payload = PromptAdapters.buildBatchPrompt(
                        adapterId = activeSpec.promptAdapterId,
                        items = chunk,
                        sourceLang = promptLang,
                        targetLang = settings.targetLang,
                        style = settings.translationStyle,
                        customStyleNote = settings.customStyleNote,
                        glossary = settings.glossary,
                        previousContext = rollingContext
                    )
                    val maxTok = (chunk.sumOf { it.text.length } * 2 + 72).coerceIn(128, 640)
                    val rawOut = LlamaBridge.generate(
                        systemPrompt = payload.systemPrompt,
                        userPrompt = payload.userPrompt,
                        rawPromptBuilder = payload.rawBuilder,
                        maxTokens = maxTok,
                        temperature = settings.temperature,
                        stopWords = payload.stopWords,
                        idleUnloadMinutes = settings.idleUnloadMinutes
                    )
                    Log.d(TAG, "Chunk ${ci + 1}/${chunks.size} [${settings.translationStyle.name}] raw:\n$rawOut")
                    translations.putAll(TranslationParser.parseBatchOutput(rawOut, expectedIds))

                    val missing = chunk.filter { !translations.containsKey(it.bubble.id) }
                    for (miss in missing.take(3)) {
                        val sp = PromptAdapters.buildSingleRetryPrompt(
                            adapterId = activeSpec.promptAdapterId,
                            text = miss.text,
                            sourceLang = promptLang,
                            targetLang = settings.targetLang,
                            style = settings.translationStyle,
                            customStyleNote = settings.customStyleNote,
                            glossary = settings.glossary
                        )
                        val singleRaw = LlamaBridge.generate(
                            systemPrompt = sp.systemPrompt,
                            userPrompt = sp.userPrompt,
                            rawPromptBuilder = sp.rawBuilder,
                            maxTokens = (miss.text.length * 3 + 40).coerceIn(48, 220),
                            temperature = settings.temperature,
                            stopWords = sp.stopWords,
                            idleUnloadMinutes = settings.idleUnloadMinutes
                        )
                        val cleaned = TranslationParser.cleanOutput(singleRaw)
                        if (cleaned.isNotEmpty()) {
                            translations[miss.bubble.id] = cleaned
                        }
                    }

                    // Carry bilingual source=>target pairs forward so tone/honorifics stay locked across chunks
                    val chunkPairs = chunk.mapNotNull { item ->
                        val t = translations[item.bubble.id]?.trim().orEmpty()
                        if (t.isNotEmpty()) ContextPair(item.text, t) else null
                    }
                    rollingContext = (rollingContext + chunkPairs).takeLast(4)

                    if (chunks.size > 1 && ci < chunks.lastIndex && onPartialResult != null) {
                        val partialBubbles = buildRenderedList(ocrItems, translations, bgSamples)
                        if (partialBubbles.isNotEmpty()) {
                            onPartialResult(
                                PipelineResult(
                                    bubbles = partialBubbles,
                                    timing = PipelineTiming(
                                        detectMs = detMs,
                                        ocrMs = ocrMs,
                                        translateMs = SystemClock.elapsedRealtime() - trStart,
                                        totalMs = SystemClock.elapsedRealtime() - totalStart,
                                        bubbleCount = partialBubbles.size,
                                        modelName = modelLabel
                                    )
                                )
                            )
                        }
                    }
                }
            }
        }
        val trMs = SystemClock.elapsedRealtime() - trStart

        val rendered = buildRenderedList(ocrItems, translations, bgSamples)
        if (warning == null && rendered.isNotEmpty()) {
            // Retain last 4 bilingual pairs across page turns
            rendered.takeLast(4).forEach {
                lastPageContext.addLast(ContextPair(it.sourceText, it.translatedText))
                while (lastPageContext.size > 4) lastPageContext.removeFirst()
            }
        }

        val totalMs = SystemClock.elapsedRealtime() - totalStart
        val suffix = if (settings.sourceLang == Lang.AUTO) " · ${detectedScriptHint.chineseName}" else ""
        val result = PipelineResult(
            bubbles = rendered,
            timing = PipelineTiming(
                detectMs = detMs,
                ocrMs = ocrMs,
                translateMs = trMs,
                totalMs = totalMs,
                bubbleCount = rendered.size,
                modelName = "$modelLabel · ${settings.translationStyle.shortName}$suffix"
            ),
            warning = warning
        )

        if (warning == null && rendered.isNotEmpty()) {
            if (resultCache.size >= 24) {
                val eldest = resultCache.keys.firstOrNull()
                if (eldest != null) resultCache.remove(eldest)
            }
            resultCache[cacheKey] = result
        }
        result
    }

    private fun normalizeOcrForTranslation(raw: String): String {
        return raw
            .replace('\u3000', ' ')
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .replace(Regex("\\.{4,}"), "...")
            .replace(Regex("。{2,}"), "。")
            .replace(Regex("^[|\\s_]+|[|\\s_]+$"), "")
            .trim()
    }

    private fun buildRenderedList(
        ocrItems: List<OcrItem>,
        translations: Map<Int, String>,
        bgSamples: Map<Int, com.mangalens.app.core.BgSample>
    ): List<TranslatedBubble> = ocrItems.mapNotNull { item ->
        val translated = translations[item.bubble.id]?.trim().orEmpty()
        if (translated.isEmpty()) return@mapNotNull null
        val bg = bgSamples[item.bubble.id] ?: return@mapNotNull null
        TranslatedBubble(
            id = item.bubble.id,
            textBox = item.bubble.textBox,
            bubbleBox = item.bubble.bubbleBox,
            isFreeText = item.bubble.isFreeText,
            isVerticalSource = item.isVerticalSource,
            sourceText = item.text,
            translatedText = translated,
            ocrConfidence = item.confidence,
            bgSample = bg
        )
    }

    private fun detectDominantLang(sample: String): Lang {
        var kana = 0; var hangul = 0; var han = 0; var latin = 0
        for (ch in sample) {
            when {
                ch.code in 0x3040..0x30FF -> kana++
                ch.code in 0xAC00..0xD7AF || ch.code in 0x1100..0x11FF -> hangul++
                ch.code in 0x4E00..0x9FFF -> han++
                ch in 'a'..'z' || ch in 'A'..'Z' -> latin++
            }
        }
        return when {
            kana >= 2 -> Lang.JA
            hangul >= 2 -> Lang.KO
            han >= 4 && kana == 0 -> Lang.ZH_HANS
            latin >= 3 -> Lang.EN
            else -> Lang.AUTO
        }
    }

    suspend fun retranslateSingle(
        sourceText: String,
        settings: AppSettings
    ): String {
        val activeSpec = modelRegistry.getActiveLlmSpec(settings.activeLlmModelId) ?: return sourceText
        val file = modelRegistry.getInstalledModelFile(activeSpec) ?: return sourceText
        if (!LlamaBridge.ensureLoaded(file, nThreads = settings.llmThreads, idleUnloadMinutes = settings.idleUnloadMinutes)) {
            return sourceText
        }
        val sp = PromptAdapters.buildSingleRetryPrompt(
            adapterId = activeSpec.promptAdapterId,
            text = sourceText,
            sourceLang = settings.sourceLang,
            targetLang = settings.targetLang,
            style = settings.translationStyle,
            customStyleNote = settings.customStyleNote,
            glossary = settings.glossary
        )
        val raw = LlamaBridge.generate(
            systemPrompt = sp.systemPrompt,
            userPrompt = sp.userPrompt,
            rawPromptBuilder = sp.rawBuilder,
            maxTokens = (sourceText.length * 3 + 48).coerceIn(48, 220),
            temperature = settings.temperature,
            stopWords = sp.stopWords,
            idleUnloadMinutes = settings.idleUnloadMinutes
        )
        return TranslationParser.cleanOutput(raw).ifBlank { sourceText }
    }

    fun releaseVision() {
        detector.close()
        ocrEngine.close()
    }

    companion object {
        private const val TAG = "MangaPipeline"
    }
}
