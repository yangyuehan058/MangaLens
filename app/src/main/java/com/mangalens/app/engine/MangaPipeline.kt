package com.mangalens.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import com.mangalens.app.core.AppSettings
import com.mangalens.app.core.BitmapUtils
import com.mangalens.app.core.BubbleItem
import com.mangalens.app.core.ContextPair
import com.mangalens.app.core.DeviceProfiler
import com.mangalens.app.core.Lang
import com.mangalens.app.core.OcrItem
import com.mangalens.app.core.PipelineResult
import com.mangalens.app.core.PipelineTiming
import com.mangalens.app.core.PreparedPageContext
import com.mangalens.app.core.RegisterTag
import com.mangalens.app.core.TranslatedBubble
import com.mangalens.app.core.TranslationRunMode
import com.mangalens.app.core.TranslationTier
import com.mangalens.app.modelhub.ModelRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * End-to-end 5-step local offline comic translation pipeline with:
 * - Automatic source language detection (JP / KR / EN / FR / ES / ZH -> Target)
 * - Cross-bubble continuation sentence merging for smoother tone & grammar
 * - Persistent per-series isolated context memory (up to 8 bilingual source->target pairs)
 * - Optional two-pass colloquial polishing ("精译润色") + single-bubble polish/retranslate
 * - Area-select multi-bubble translation ("框定范围翻译") & single-box fallback ("框选补译")
 * - Progressive chunk rendering for dense/long pages
 */
class MangaPipeline(
    private val context: Context,
    private val modelRegistry: ModelRegistry
) {
    private val detector = BubbleDetector(context)
    private val ocrEngine = PpOcrEngine(context)
    private val nmtEngine = OnnxNmtEngine()
    private val contextPrefs = context.getSharedPreferences(PREFS_CONTEXT, Context.MODE_PRIVATE)
    private val contextLock = Any()

    // Persistent isolated rolling bilingual context per series profile
    private val contextBySeries = mutableMapOf<String, ArrayDeque<ContextPair>>()
    private val resultCache = LinkedHashMap<Long, PipelineResult>(24, 0.75f, true)
    private val pageSessionSeq = AtomicLong(0L)
    private val activeSessionId = AtomicLong(0L)

    init {
        loadContextMemory()
    }

    fun nextSessionId(): Long {
        val next = pageSessionSeq.incrementAndGet()
        activeSessionId.set(next)
        return next
    }

    fun cancelActiveSession() {
        activeSessionId.set(-1L)
        LlamaBridge.cancelCurrent()
    }

    fun getContextMemorySnapshot(seriesId: String): List<ContextPair> = synchronized(contextLock) {
        contextBySeries[seriesId]?.toList().orEmpty()
    }

    fun clearContextMemory(seriesId: String? = null) {
        synchronized(contextLock) {
            if (seriesId != null) {
                contextBySeries.remove(seriesId)
            } else {
                contextBySeries.clear()
            }
            saveContextMemoryLocked()
        }
        resultCache.clear()
    }

    fun removeContextPair(seriesId: String, index: Int) {
        synchronized(contextLock) {
            val deque = contextBySeries[seriesId] ?: return
            if (index !in deque.indices) return
            val items = deque.toMutableList()
            items.removeAt(index)
            if (items.isEmpty()) {
                contextBySeries.remove(seriesId)
            } else {
                val next = ArrayDeque<ContextPair>()
                items.forEach { next.addLast(it) }
                contextBySeries[seriesId] = next
            }
            saveContextMemoryLocked()
        }
        resultCache.clear()
    }

    private fun resolveRegisterTags(settings: AppSettings): List<RegisterTag> =
        settings.registerTags.mapNotNull { name ->
            runCatching { RegisterTag.valueOf(name) }.getOrNull()
        }

    private fun hasMeaningfulText(s: String): Boolean =
        s.any { ch ->
            ch.isLetterOrDigit() ||
                ch.code in 0x4E00..0x9FFF ||
                ch.code in 0x3040..0x30FF ||
                ch.code in 0xAC00..0xD7AF
        }

    private fun isValidContextPair(source: String, target: String, minOcrConf: Float = 1f): Boolean {
        val s = source.trim()
        val t = target.trim()
        return minOcrConf >= MIN_CTX_OCR_CONF &&
            s.length >= 2 &&
            t.length >= 2 &&
            !s.equals(t, ignoreCase = true) &&
            hasMeaningfulText(s)
    }

    private fun loadContextMemory() = synchronized(contextLock) {
        val raw = contextPrefs.getString(KEY_SERIES_MAP, null) ?: return@synchronized
        runCatching {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val sid = keys.next()
                val arr = root.optJSONArray(sid) ?: continue
                val deque = ArrayDeque<ContextPair>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val s = obj.optString("s").trim()
                    val t = obj.optString("t").trim()
                    if (s.isNotEmpty() && t.isNotEmpty()) {
                        deque.addLast(ContextPair(s, t))
                        while (deque.size > MAX_SERIES_CONTEXT) deque.removeFirst()
                    }
                }
                if (deque.isNotEmpty()) contextBySeries[sid] = deque
            }
        }.onFailure { e ->
            Log.w(TAG, "Failed to restore context memory: ${e.message}")
        }
    }

    private fun saveContextMemoryLocked() {
        runCatching {
            val root = JSONObject()
            for ((sid, deque) in contextBySeries) {
                if (deque.isEmpty()) continue
                val arr = JSONArray()
                for (pair in deque) {
                    arr.put(JSONObject().put("s", pair.source).put("t", pair.target))
                }
                root.put(sid, arr)
            }
            contextPrefs.edit().putString(KEY_SERIES_MAP, root.toString()).apply()
        }.onFailure { e ->
            Log.w(TAG, "Failed to persist context memory: ${e.message}")
        }
    }

    private fun appendSeriesContext(seriesId: String, pairs: List<ContextPair>) {
        if (pairs.isEmpty()) return
        synchronized(contextLock) {
            val deque = contextBySeries.getOrPut(seriesId) { ArrayDeque() }
            for (p in pairs) {
                if (!isValidContextPair(p.source, p.target)) continue
                if (deque.lastOrNull() == p) continue
                deque.addLast(p)
                while (deque.size > MAX_SERIES_CONTEXT) deque.removeFirst()
            }
            if (deque.isEmpty()) contextBySeries.remove(seriesId)
            saveContextMemoryLocked()
        }
    }

    private fun effectiveTemp(settings: AppSettings): Float =
        if (settings.temperature <= 0.01f) 0f
        else maxOf(settings.temperature, settings.translationStyle.minDynamicTemp)

    private fun effectiveTempForModel(settings: AppSettings, adapterId: String): Float {
        val base = effectiveTemp(settings)
        return when (adapterId) {
            "sakura_v1", "fumeto_ja_zh_v1" -> base.coerceAtMost(0.15f) // officially tuned low temp
            "galtransl_v3" -> if (base <= 0.01f) 0f else base.coerceAtMost(0.32f) // official ~0.3
            else -> base
        }
    }

    private fun isJaOnlyAdapter(adapterId: String): Boolean =
        adapterId == "sakura_v1" || adapterId == "galtransl_v3" || adapterId == "fumeto_ja_zh_v1"

    private fun computeDynamicCtx(
        totalRamMB: Long,
        modelSizeBytes: Long,
        adapterId: String = ""
    ): Pair<Int, Int> = when {
        modelSizeBytes >= 4_000_000_000L -> 1024 to 4 // 7B tier: lean KV cache
        adapterId == "galtransl_v3" && totalRamMB >= 9500L -> 2048 to 6 // official GalTransl recommendation
        modelSizeBytes >= 2_000_000_000L -> (if (totalRamMB >= 7500L) 1280 else 1024) to 4 // 4B tier
        else -> (if (totalRamMB >= 5500L) 1536 else 1024) to (if (totalRamMB >= 5500L) 6 else 4)
    }

    suspend fun translatePage(
        bitmap: Bitmap,
        settings: AppSettings,
        useCache: Boolean = true,
        sessionId: Long = nextSessionId(),
        onProgress: ((String) -> Unit)? = null,
        onPartialResult: ((PipelineResult) -> Unit)? = null
    ): PipelineResult = withContext(Dispatchers.Default) {
        activeSessionId.set(sessionId)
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
            settings.registerTags.hashCode().toLong() xor
            settings.customStyleNote.hashCode().toLong() xor
            (if (settings.enableContextMemory) 0x2468L else 0x1357L) xor
            (if (settings.useStyleAnchor) 0x99L else 0x33L) xor
            settings.glossary.hashCode().toLong() xor
            settings.activeSeriesId.hashCode().toLong() xor
            (if (settings.mergeSplitBubbles) 0x55L else 0xAAL) xor
            (if (settings.enablePolishPass) 0x1337L else 0L) xor
            (settings.translationRunMode.ordinal.toLong() shl 48) xor
            settings.dualFastModelId.hashCode().toLong() xor
            settings.dualRefinedModelId.hashCode().toLong() xor
            settings.activeLlmModelId.hashCode().toLong() xor
            (java.lang.Float.floatToIntBits(settings.temperature).toLong() shl 8)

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
        val bubbleMasks = ocrItems.associate { item ->
            val bg = bgSamples[item.bubble.id]!!
            item.bubble.id to BubbleMasker.compute(
                src = bitmap,
                textBox = item.bubble.textBox,
                bubbleBox = item.bubble.bubbleBox,
                bgSample = bg,
                isFreeText = item.bubble.isFreeText
            )
        }

        val detectedScriptHint = if (settings.sourceLang == Lang.AUTO) {
            detectDominantLang(ocrItems.joinToString(" ") { it.text })
        } else {
            settings.sourceLang
        }

        // Group continuation bubbles into coherent sentences before translation
        val mergedGroups = SentenceMerger.groupForTranslation(
            items = ocrItems,
            comicMode = settings.comicMode,
            enabled = settings.mergeSplitBubbles
        )
        val llmUnits = mergedGroups.map { it.proxyItem }
        val mergedCount = mergedGroups.count { it.isMerged }
        if (mergedCount > 0) {
            Log.i(TAG, "SentenceMerger combined $mergedCount split-sentence pair(s)")
        }

        // Step 3: Resolve active model according to SINGLE vs DUAL_PARALLEL mode
        val isDualRequested = settings.translationRunMode == TranslationRunMode.DUAL_PARALLEL
        val dualFastSpec = if (isDualRequested) modelRegistry.getInstalledFastSpec(settings.dualFastModelId) else null
        val dualRefinedSpec = if (isDualRequested) modelRegistry.getInstalledRefinedSpec(settings.dualRefinedModelId) else null
        val dualActive = isDualRequested && dualFastSpec != null && dualRefinedSpec != null

        val activeSpec = when {
            dualActive -> dualFastSpec
            isDualRequested && dualFastSpec != null -> dualFastSpec
            isDualRequested && dualRefinedSpec != null -> dualRefinedSpec
            else -> modelRegistry.getActiveLlmSpec(settings.activeLlmModelId)
        }
        val isNmtMode = activeSpec?.engine == "onnx_nmt"
        val modelFile = activeSpec?.let { modelRegistry.getInstalledModelFile(it) }
        val trStart = SystemClock.elapsedRealtime()

        // Group continuation bubbles only for LLM mode; keep 1:1 snappy decoding for OPUS-MT NMT
        val effectiveGroups = if (isNmtMode) {
            SentenceMerger.groupForTranslation(ocrItems, settings.comicMode, enabled = false)
        } else {
            mergedGroups
        }
        val effectiveUnits = effectiveGroups.map { it.proxyItem }

        val groupTranslations = LinkedHashMap<Int, String>()
        var warning: String? = when {
            isDualRequested && dualFastSpec == null && dualRefinedSpec != null ->
                "双轨并行缺少极速粗译包，当前先以大模型精译运行"
            isDualRequested && dualFastSpec != null && dualRefinedSpec == null ->
                "双轨并行缺少精译大模型，当前先以极速粗译运行"
            else -> null
        }
        val modelLabel = activeSpec?.displayName ?: "未安装模型"
        var lastLoadMs = 0L
        var sumPrefillMs = 0L
        var sumDecodeMs = 0L
        var sumPromptTok = 0
        var sumGenTok = 0
        var lastStopReason = ""
        var cpuBackend = ""
        var usedContextCount = 0
        var usedGlossaryCount = 0
        val deviceProfile = DeviceProfiler.inspect(context)
        val (dynamicCtx, ctxLimitForModel) = computeDynamicCtx(
            deviceProfile.totalRamMB,
            activeSpec?.sizeBytes ?: 0L,
            activeSpec?.promptAdapterId.orEmpty()
        )
        val threadsBatch = deviceProfile.cpuCores.coerceIn(4, 8)

        fun recordGenStats() {
            val st = LlamaBridge.lastStats()
            sumPrefillMs += st.prefillMs
            sumDecodeMs += st.decodeMs
            sumPromptTok += st.promptTok
            sumGenTok += st.genTok
            if (st.stopReason.isNotBlank()) lastStopReason = st.stopReason
            if (st.backend.isNotBlank()) cpuBackend = st.backend
        }

        if (activeSpec == null || (!isNmtMode && (modelFile == null || !modelFile.exists()))) {
            warning = "尚未安装本地翻译模型，请前往「模型」页下载或导入"
            effectiveUnits.forEach { groupTranslations[it.bubble.id] = it.text }
        } else if (isNmtMode) {
            if (!dualActive && deviceProfile.totalRamMB < 6000L && LlamaBridge.isLoaded()) {
                LlamaBridge.unload()
            }
            val nmtDir = modelRegistry.modelDir(activeSpec)
            onProgress?.invoke(
                if (dualActive) "极速粗译 (${effectiveUnits.size} 处) · 随后后台精译…"
                else "3/3 极速直译 (${effectiveUnits.size} 处)…"
            )
            cpuBackend = "ONNX INT8 (OPUS-MT)"
            var unsupportedCount = 0
            for (unit in effectiveUnits) {
                if (activeSessionId.get() != sessionId) break
                val unitLang = if (settings.sourceLang == Lang.AUTO) {
                    detectDominantLang(unit.text)
                } else {
                    settings.sourceLang
                }
                if (!nmtEngine.supportsPair(unitLang, settings.targetLang)) {
                    unsupportedCount++
                    groupTranslations[unit.bubble.id] = unit.text
                    continue
                }
                val nmtRes = runCatching {
                    nmtEngine.translate(nmtDir, unit.text, unitLang, settings.targetLang)
                }.getOrElse { e ->
                    Log.e(TAG, "ONNX NMT failed for '${unit.text}'", e)
                    warning = "极速翻译失败：${e.message}"
                    null
                }
                if (nmtRes != null) {
                    groupTranslations[unit.bubble.id] = nmtRes.text
                    lastLoadMs += nmtRes.stats.loadMs
                    sumPrefillMs += nmtRes.stats.encodeMs
                    sumDecodeMs += nmtRes.stats.decodeMs
                    sumPromptTok += nmtRes.stats.promptTok
                    sumGenTok += nmtRes.stats.genTok
                    lastStopReason = nmtRes.stats.stopReason
                    cpuBackend = nmtRes.stats.backend
                } else {
                    groupTranslations[unit.bubble.id] = unit.text
                }
                // Stream each bubble onto screen as soon as it finishes (~0.2-0.4s first token feel!)
                if (onPartialResult != null && groupTranslations.size < effectiveUnits.size) {
                    val partialExpanded = SentenceMerger.expandTranslations(effectiveGroups, groupTranslations)
                    val partialList = buildRenderedList(ocrItems, partialExpanded, bgSamples, bubbleMasks, TranslationTier.DRAFT)
                    if (partialList.isNotEmpty() && activeSessionId.get() == sessionId) {
                        val partialTps = if (sumDecodeMs > 0) sumGenTok * 1000f / sumDecodeMs else 0f
                        onPartialResult(
                            PipelineResult(
                                bubbles = partialList,
                                timing = PipelineTiming(
                                    detectMs = detMs,
                                    ocrMs = ocrMs,
                                    translateMs = SystemClock.elapsedRealtime() - trStart,
                                    totalMs = SystemClock.elapsedRealtime() - totalStart,
                                    bubbleCount = partialList.size,
                                    modelName = modelLabel,
                                    loadMs = lastLoadMs,
                                    prefillMs = sumPrefillMs,
                                    decodeMs = sumDecodeMs,
                                    promptTok = sumPromptTok,
                                    genTok = sumGenTok,
                                    decodeTps = partialTps,
                                    stopReason = lastStopReason,
                                    cpuBackend = cpuBackend
                                )
                            )
                        )
                    }
                }
            }
            if (warning == null && unsupportedCount == effectiveUnits.size && effectiveUnits.isNotEmpty()) {
                warning = "极速包当前支持 日/韩/英→简繁中 与 日/韩→英；其他语种请切回 Hy-MT3 / Qwen3"
            }
        } else {
            if (isJaOnlyAdapter(activeSpec.promptAdapterId) &&
                detectedScriptHint != Lang.JA && detectedScriptHint != Lang.AUTO
            ) {
                warning = "${activeSpec.displayName} 仅专精日→中；当前识别为${detectedScriptHint.chineseName}，建议切回 Hy-MT3 / TranslateGemma / Qwen3"
            }
            onProgress?.invoke("3/3 加载 ${activeSpec.displayName}…")
            val loaded = LlamaBridge.ensureLoaded(
                modelFile = modelFile!!,
                nCtx = dynamicCtx,
                nThreads = settings.llmThreads,
                nThreadsBatch = threadsBatch,
                idleUnloadMinutes = settings.idleUnloadMinutes
            )
            val loadStats = LlamaBridge.lastStats()
            lastLoadMs = loadStats.loadMs
            if (loadStats.backend.isNotBlank()) cpuBackend = loadStats.backend
            if (!loaded) {
                warning = "模型加载失败：请检查可用内存或文件完整性"
                llmUnits.forEach { groupTranslations[it.bubble.id] = it.text }
            } else {
                val totalChars = llmUnits.sumOf { it.text.length }
                val chunkMax = when {
                    activeSpec.promptAdapterId == "fumeto_ja_zh_v1" -> 1 // trained 1 line at a time
                    activeSpec.sizeBytes >= 4_000_000_000L -> 3
                    else -> 4
                }
                val chunks = if (llmUnits.size > chunkMax || totalChars >= 120) {
                    llmUnits.chunked(chunkMax)
                } else {
                    listOf(llmUnits)
                }

                val promptTier = PromptTier.fromModelSize(activeSpec.sizeBytes)
                val ctxLimit = minOf(ctxLimitForModel, promptTier.maxContextPairs)
                val registerTags = resolveRegisterTags(settings)
                var rollingContext = if (settings.enableContextMemory) {
                    getContextMemorySnapshot(settings.activeSeriesId)
                } else emptyList()
                val promptLang = if (settings.sourceLang == Lang.AUTO) Lang.AUTO else settings.sourceLang
                val runTemp = effectiveTempForModel(settings, activeSpec.promptAdapterId)

                for ((ci, chunk) in chunks.withIndex()) {
                    val label = if (chunks.size > 1) {
                        "3/3 译文中 (${ci + 1}/${chunks.size}) · ${settings.translationStyle.shortName}"
                    } else {
                        "3/3 译文中 (${chunk.size} 句) · ${settings.translationStyle.shortName}"
                    }
                    onProgress?.invoke(label)

                    val expectedIds = chunk.map { it.bubble.id }
                    val chunkJoined = chunk.joinToString(" ") { it.text }
                    val chunkLangHint = if (settings.sourceLang == Lang.AUTO) {
                        detectDominantLang(chunkJoined)
                    } else settings.sourceLang
                    val matchedGlossary = PromptAdapters.matchGlossary(
                        settings.glossary,
                        chunkJoined,
                        promptTier.maxGlossaryHits
                    )
                    val chunkCtx = if (settings.enableContextMemory) rollingContext.takeLast(ctxLimit) else emptyList()
                    usedContextCount = maxOf(usedContextCount, chunkCtx.size)
                    usedGlossaryCount = maxOf(usedGlossaryCount, matchedGlossary.size)
                    val payload = PromptAdapters.buildBatchPrompt(
                        adapterId = activeSpec.promptAdapterId,
                        items = chunk,
                        sourceLang = promptLang,
                        targetLang = settings.targetLang,
                        style = settings.translationStyle,
                        customStyleNote = settings.customStyleNote,
                        glossary = matchedGlossary,
                        previousContext = chunkCtx,
                        registerTags = registerTags,
                        useStyleAnchor = settings.useStyleAnchor,
                        effectiveSourceLang = chunkLangHint,
                        promptTier = promptTier
                    )
                    val maxTok = (chunk.sumOf { it.text.length } * 2 + 80).coerceIn(128, 680)
                    val rawOut = LlamaBridge.generate(
                        systemPrompt = payload.systemPrompt,
                        userPrompt = payload.userPrompt,
                        rawPromptBuilder = payload.rawBuilder,
                        maxTokens = maxTok,
                        temperature = runTemp,
                        stopWords = payload.stopWords,
                        idleUnloadMinutes = settings.idleUnloadMinutes
                    )
                    recordGenStats()
                    Log.d(TAG, "Chunk ${ci + 1}/${chunks.size} [${activeSpec.promptAdapterId}/${settings.translationStyle.name} T=$runTemp ctx=${chunkCtx.size}] raw:\n$rawOut")
                    groupTranslations.putAll(TranslationParser.parseBatchOutput(rawOut, expectedIds))

                    val missing = chunk.filter { !groupTranslations.containsKey(it.bubble.id) }
                    for (miss in missing.take(3)) {
                        val missLangHint = if (settings.sourceLang == Lang.AUTO) {
                            detectDominantLang(miss.text).takeIf { it != Lang.AUTO } ?: chunkLangHint
                        } else settings.sourceLang
                        val missGlossary = PromptAdapters.matchGlossary(
                            settings.glossary,
                            miss.text,
                            promptTier.maxGlossaryHits
                        )
                        val sp = PromptAdapters.buildSingleRetryPrompt(
                            adapterId = activeSpec.promptAdapterId,
                            text = miss.text,
                            sourceLang = promptLang,
                            targetLang = settings.targetLang,
                            style = settings.translationStyle,
                            customStyleNote = settings.customStyleNote,
                            glossary = missGlossary,
                            previousContext = chunkCtx,
                            registerTags = registerTags,
                            useStyleAnchor = settings.useStyleAnchor,
                            effectiveSourceLang = missLangHint,
                            promptTier = promptTier
                        )
                        val singleRaw = LlamaBridge.generate(
                            systemPrompt = sp.systemPrompt,
                            userPrompt = sp.userPrompt,
                            rawPromptBuilder = sp.rawBuilder,
                            maxTokens = (miss.text.length * 3 + 48).coerceIn(48, 240),
                            temperature = runTemp,
                            stopWords = sp.stopWords,
                            idleUnloadMinutes = settings.idleUnloadMinutes
                        )
                        recordGenStats()
                        val cleaned = TranslationParser.cleanOutput(singleRaw)
                        if (cleaned.isNotEmpty()) {
                            groupTranslations[miss.bubble.id] = cleaned
                        }
                    }

                    // Optional second-pass colloquial polishing
                    if (settings.enablePolishPass) {
                        val draftPairs = chunk.mapNotNull { unit ->
                            val draft = groupTranslations[unit.bubble.id]?.trim().orEmpty()
                            if (draft.isNotEmpty()) unit.bubble.id to (unit.text to draft) else null
                        }
                        if (draftPairs.isNotEmpty()) {
                            onProgress?.invoke(
                                if (chunks.size > 1) "3/3 口语润色 (${ci + 1}/${chunks.size})…"
                                else "3/3 口语润色中…"
                            )
                            val polishPayload = PromptAdapters.buildPolishBatchPrompt(
                                adapterId = activeSpec.promptAdapterId,
                                pairs = draftPairs,
                                targetLang = settings.targetLang,
                                style = settings.translationStyle,
                                customStyleNote = settings.customStyleNote,
                                registerTags = registerTags,
                                effectiveSourceLang = chunkLangHint,
                                promptTier = promptTier
                            )
                            val polishRaw = LlamaBridge.generate(
                                systemPrompt = polishPayload.systemPrompt,
                                userPrompt = polishPayload.userPrompt,
                                rawPromptBuilder = polishPayload.rawBuilder,
                                maxTokens = (draftPairs.sumOf { it.second.second.length } * 2 + 80).coerceIn(128, 680),
                                temperature = (runTemp * 0.8f).coerceAtLeast(0.10f),
                                stopWords = polishPayload.stopWords,
                                idleUnloadMinutes = settings.idleUnloadMinutes
                            )
                            recordGenStats()
                            val polished = TranslationParser.parseBatchOutput(
                                polishRaw,
                                draftPairs.map { it.first }
                            )
                            for ((id, text) in polished) {
                                if (text.isNotBlank()) groupTranslations[id] = text
                            }
                        }
                    }

                    if (settings.enableContextMemory) {
                        val chunkPairs = chunk.mapNotNull { item ->
                            val t = groupTranslations[item.bubble.id]?.trim().orEmpty()
                            if (isValidContextPair(item.text, t, item.confidence)) ContextPair(item.text, t) else null
                        }
                        rollingContext = (rollingContext + chunkPairs).takeLast(MAX_SERIES_CONTEXT)
                    }

                    if (chunks.size > 1 && ci < chunks.lastIndex && onPartialResult != null) {
                        val expandedPartial = SentenceMerger.expandTranslations(mergedGroups, groupTranslations)
                        val partialBubbles = buildRenderedList(ocrItems, expandedPartial, bgSamples, bubbleMasks, TranslationTier.REFINED)
                        if (partialBubbles.isNotEmpty()) {
                            val partialTps = if (sumDecodeMs > 0) sumGenTok * 1000f / sumDecodeMs else 0f
                            onPartialResult(
                                PipelineResult(
                                    bubbles = partialBubbles,
                                    timing = PipelineTiming(
                                        detectMs = detMs,
                                        ocrMs = ocrMs,
                                        translateMs = SystemClock.elapsedRealtime() - trStart,
                                        totalMs = SystemClock.elapsedRealtime() - totalStart,
                                        bubbleCount = partialBubbles.size,
                                        modelName = modelLabel,
                                        loadMs = lastLoadMs,
                                        prefillMs = sumPrefillMs,
                                        decodeMs = sumDecodeMs,
                                        promptTok = sumPromptTok,
                                        genTok = sumGenTok,
                                        decodeTps = partialTps,
                                        stopReason = lastStopReason,
                                        cpuBackend = cpuBackend,
                                        contextCount = usedContextCount,
                                        glossaryCount = usedGlossaryCount
                                    )
                                )
                            )
                        }
                    }
                }
            }
        }
        val trMs = SystemClock.elapsedRealtime() - trStart

        val expandedTranslations = SentenceMerger.expandTranslations(effectiveGroups, groupTranslations)
        val initialTier = if (isNmtMode) TranslationTier.DRAFT else TranslationTier.REFINED
        val rendered = buildRenderedList(ocrItems, expandedTranslations, bgSamples, bubbleMasks, initialTier)
        if (warning == null && effectiveGroups.isNotEmpty() && !isNmtMode && settings.enableContextMemory) {
            val newPairs = effectiveGroups.takeLast(MAX_SERIES_CONTEXT).mapNotNull { group ->
                val unit = group.proxyItem
                val minConf = group.members.minOf { it.confidence }
                val t = groupTranslations[unit.bubble.id]?.trim().orEmpty()
                if (isValidContextPair(unit.text, t, minConf)) ContextPair(unit.text, t) else null
            }
            appendSeriesContext(settings.activeSeriesId, newPairs)
        }

        val totalMs = SystemClock.elapsedRealtime() - totalStart
        val decodeTps = if (sumDecodeMs > 0) sumGenTok * 1000f / sumDecodeMs else 0f
        val suffix = buildString {
            if (settings.sourceLang == Lang.AUTO) append(" · ${detectedScriptHint.chineseName}")
            if (!isNmtMode && mergedCount > 0) append(" · 合句$mergedCount")
            if (!isNmtMode && settings.enablePolishPass) append(" · 润色")
        }
        val modeTag = when {
            dualActive -> "粗译(后台精译中)"
            isNmtMode -> "极速粗译"
            else -> settings.translationStyle.shortName
        }
        val timing = PipelineTiming(
            detectMs = detMs,
            ocrMs = ocrMs,
            translateMs = trMs,
            totalMs = totalMs,
            bubbleCount = rendered.size,
            modelName = "$modelLabel · $modeTag$suffix",
            loadMs = lastLoadMs,
            prefillMs = sumPrefillMs,
            decodeMs = sumDecodeMs,
            promptTok = sumPromptTok,
            genTok = sumGenTok,
            decodeTps = decodeTps,
            stopReason = lastStopReason,
            cpuBackend = cpuBackend,
            contextCount = usedContextCount,
            glossaryCount = usedGlossaryCount
        )
        val prepared = if (dualActive && rendered.isNotEmpty()) {
            PreparedPageContext(
                sessionId = sessionId,
                ocrItems = ocrItems,
                bgSamples = bgSamples,
                baseBubbles = rendered,
                baseTiming = timing,
                detectedScriptHint = detectedScriptHint
            )
        } else null
        val result = PipelineResult(
            bubbles = rendered,
            timing = timing,
            warning = warning,
            preparedForRefine = prepared
        )

        // Do not cache partial dual-track draft-only results as final
        if (warning == null && rendered.isNotEmpty() && !dualActive) {
            if (resultCache.size >= 24) {
                val eldest = resultCache.keys.firstOrNull()
                if (eldest != null) resultCache.remove(eldest)
            }
            resultCache[cacheKey] = result
        }
        result
    }

    /**
     * Phase 2 of Dual-Track Parallel Mode:
     * Runs the local GGUF LLM directly from OCR source text + SeriesProfile + SentenceMerger
     * (never anchored on the fast NMT draft!) while reusing detection & OCR completely.
     * Cancels cleanly if user flips to another page before completion.
     */
    suspend fun refinePreparedPage(
        prepared: PreparedPageContext,
        settings: AppSettings,
        onProgress: ((String) -> Unit)? = null
    ): PipelineResult? = withContext(Dispatchers.Default) {
        if (activeSessionId.get() != prepared.sessionId) return@withContext null
        val refinedSpec = modelRegistry.getInstalledRefinedSpec(settings.dualRefinedModelId) ?: return@withContext null
        val modelFile = modelRegistry.getInstalledModelFile(refinedSpec) ?: return@withContext null

        val trStart = SystemClock.elapsedRealtime()
        val mergedGroups = SentenceMerger.groupForTranslation(
            items = prepared.ocrItems,
            comicMode = settings.comicMode,
            enabled = settings.mergeSplitBubbles
        )
        val llmUnits = mergedGroups.map { it.proxyItem }
        val mergedCount = mergedGroups.count { it.isMerged }

        val deviceProfile = DeviceProfiler.inspect(context)
        val (dynamicCtx, ctxLimit) = computeDynamicCtx(
            deviceProfile.totalRamMB,
            refinedSpec.sizeBytes,
            refinedSpec.promptAdapterId
        )
        val threadsBatch = deviceProfile.cpuCores.coerceIn(4, 8)

        onProgress?.invoke("后台加载 ${refinedSpec.displayName}…")
        val loaded = LlamaBridge.ensureLoaded(
            modelFile = modelFile,
            nCtx = dynamicCtx,
            nThreads = settings.llmThreads,
            nThreadsBatch = threadsBatch,
            idleUnloadMinutes = settings.idleUnloadMinutes
        )
        if (!loaded || activeSessionId.get() != prepared.sessionId) return@withContext null

        val loadStats = LlamaBridge.lastStats()
        var sumPrefillMs = 0L
        var sumDecodeMs = 0L
        var sumPromptTok = 0
        var sumGenTok = 0
        var lastStopReason = ""
        var cpuBackend = loadStats.backend
        var usedContextCount = 0
        var usedGlossaryCount = 0

        fun recordGenStats() {
            val st = LlamaBridge.lastStats()
            sumPrefillMs += st.prefillMs
            sumDecodeMs += st.decodeMs
            sumPromptTok += st.promptTok
            sumGenTok += st.genTok
            if (st.stopReason.isNotBlank()) lastStopReason = st.stopReason
            if (st.backend.isNotBlank()) cpuBackend = st.backend
        }

        val promptTier = PromptTier.fromModelSize(refinedSpec.sizeBytes)
        val effCtxLimit = minOf(ctxLimit, promptTier.maxContextPairs)
        val registerTags = resolveRegisterTags(settings)
        val groupTranslations = LinkedHashMap<Int, String>()
        val totalChars = llmUnits.sumOf { it.text.length }
        val chunkMax = when {
            refinedSpec.promptAdapterId == "fumeto_ja_zh_v1" -> 1
            refinedSpec.sizeBytes >= 4_000_000_000L -> 3
            else -> 4
        }
        val chunks = if (llmUnits.size > chunkMax || totalChars >= 120) llmUnits.chunked(chunkMax) else listOf(llmUnits)
        var rollingContext = if (settings.enableContextMemory) {
            getContextMemorySnapshot(settings.activeSeriesId)
        } else emptyList()
        val promptLang = if (settings.sourceLang == Lang.AUTO) Lang.AUTO else settings.sourceLang
        val runTemp = effectiveTempForModel(settings, refinedSpec.promptAdapterId)

        for ((ci, chunk) in chunks.withIndex()) {
            if (activeSessionId.get() != prepared.sessionId) return@withContext null
            onProgress?.invoke(
                if (chunks.size > 1) "后台精译 (${ci + 1}/${chunks.size})…"
                else "后台精译 (${chunk.size} 句)…"
            )
            val expectedIds = chunk.map { it.bubble.id }
            val chunkJoined = chunk.joinToString(" ") { it.text }
            val chunkLangHint = if (settings.sourceLang == Lang.AUTO) {
                detectDominantLang(chunkJoined)
            } else settings.sourceLang
            val matchedGlossary = PromptAdapters.matchGlossary(
                settings.glossary,
                chunkJoined,
                promptTier.maxGlossaryHits
            )
            val chunkCtx = if (settings.enableContextMemory) rollingContext.takeLast(effCtxLimit) else emptyList()
            usedContextCount = maxOf(usedContextCount, chunkCtx.size)
            usedGlossaryCount = maxOf(usedGlossaryCount, matchedGlossary.size)
            val payload = PromptAdapters.buildBatchPrompt(
                adapterId = refinedSpec.promptAdapterId,
                items = chunk,
                sourceLang = promptLang,
                targetLang = settings.targetLang,
                style = settings.translationStyle,
                customStyleNote = settings.customStyleNote,
                glossary = matchedGlossary,
                previousContext = chunkCtx,
                registerTags = registerTags,
                useStyleAnchor = settings.useStyleAnchor,
                effectiveSourceLang = chunkLangHint,
                promptTier = promptTier
            )
            val maxTok = (chunk.sumOf { it.text.length } * 2 + 80).coerceIn(128, 680)
            val rawOut = LlamaBridge.generate(
                systemPrompt = payload.systemPrompt,
                userPrompt = payload.userPrompt,
                rawPromptBuilder = payload.rawBuilder,
                maxTokens = maxTok,
                temperature = runTemp,
                stopWords = payload.stopWords,
                idleUnloadMinutes = settings.idleUnloadMinutes
            )
            if (activeSessionId.get() != prepared.sessionId) return@withContext null
            recordGenStats()
            groupTranslations.putAll(TranslationParser.parseBatchOutput(rawOut, expectedIds))

            val missing = chunk.filter { !groupTranslations.containsKey(it.bubble.id) }
            for (miss in missing.take(3)) {
                if (activeSessionId.get() != prepared.sessionId) return@withContext null
                val missLangHint = if (settings.sourceLang == Lang.AUTO) {
                    detectDominantLang(miss.text).takeIf { it != Lang.AUTO } ?: chunkLangHint
                } else settings.sourceLang
                val missGlossary = PromptAdapters.matchGlossary(
                    settings.glossary,
                    miss.text,
                    promptTier.maxGlossaryHits
                )
                val sp = PromptAdapters.buildSingleRetryPrompt(
                    adapterId = refinedSpec.promptAdapterId,
                    text = miss.text,
                    sourceLang = promptLang,
                    targetLang = settings.targetLang,
                    style = settings.translationStyle,
                    customStyleNote = settings.customStyleNote,
                    glossary = missGlossary,
                    previousContext = chunkCtx,
                    registerTags = registerTags,
                    useStyleAnchor = settings.useStyleAnchor,
                    effectiveSourceLang = missLangHint,
                    promptTier = promptTier
                )
                val singleRaw = LlamaBridge.generate(
                    systemPrompt = sp.systemPrompt,
                    userPrompt = sp.userPrompt,
                    rawPromptBuilder = sp.rawBuilder,
                    maxTokens = (miss.text.length * 3 + 48).coerceIn(48, 240),
                    temperature = runTemp,
                    stopWords = sp.stopWords,
                    idleUnloadMinutes = settings.idleUnloadMinutes
                )
                if (activeSessionId.get() != prepared.sessionId) return@withContext null
                recordGenStats()
                val cleaned = TranslationParser.cleanOutput(singleRaw)
                if (cleaned.isNotEmpty()) groupTranslations[miss.bubble.id] = cleaned
            }

            if (settings.enablePolishPass) {
                val draftPairs = chunk.mapNotNull { unit ->
                    val d = groupTranslations[unit.bubble.id]?.trim().orEmpty()
                    if (d.isNotEmpty()) unit.bubble.id to (unit.text to d) else null
                }
                if (draftPairs.isNotEmpty()) {
                    if (activeSessionId.get() != prepared.sessionId) return@withContext null
                    val polishPayload = PromptAdapters.buildPolishBatchPrompt(
                        adapterId = refinedSpec.promptAdapterId,
                        pairs = draftPairs,
                        targetLang = settings.targetLang,
                        style = settings.translationStyle,
                        customStyleNote = settings.customStyleNote,
                        registerTags = registerTags,
                        effectiveSourceLang = chunkLangHint,
                        promptTier = promptTier
                    )
                    val polishRaw = LlamaBridge.generate(
                        systemPrompt = polishPayload.systemPrompt,
                        userPrompt = polishPayload.userPrompt,
                        rawPromptBuilder = polishPayload.rawBuilder,
                        maxTokens = (draftPairs.sumOf { it.second.second.length } * 2 + 80).coerceIn(128, 680),
                        temperature = (runTemp * 0.8f).coerceAtLeast(0.10f),
                        stopWords = polishPayload.stopWords,
                        idleUnloadMinutes = settings.idleUnloadMinutes
                    )
                    if (activeSessionId.get() != prepared.sessionId) return@withContext null
                    recordGenStats()
                    val polished = TranslationParser.parseBatchOutput(polishRaw, draftPairs.map { it.first })
                    for ((id, text) in polished) {
                        if (text.isNotBlank()) groupTranslations[id] = text
                    }
                }
            }

            if (settings.enableContextMemory) {
                val chunkPairs = chunk.mapNotNull { item ->
                    val t = groupTranslations[item.bubble.id]?.trim().orEmpty()
                    if (isValidContextPair(item.text, t, item.confidence)) ContextPair(item.text, t) else null
                }
                rollingContext = (rollingContext + chunkPairs).takeLast(MAX_SERIES_CONTEXT)
            }
        }

        if (activeSessionId.get() != prepared.sessionId) return@withContext null
        val expandedRefined = SentenceMerger.expandTranslations(mergedGroups, groupTranslations)
        if (mergedGroups.isNotEmpty() && settings.enableContextMemory) {
            val newPairs = mergedGroups.takeLast(MAX_SERIES_CONTEXT).mapNotNull { group ->
                val unit = group.proxyItem
                val minConf = group.members.minOf { it.confidence }
                val t = groupTranslations[unit.bubble.id]?.trim().orEmpty()
                if (isValidContextPair(unit.text, t, minConf)) ContextPair(unit.text, t) else null
            }
            appendSeriesContext(settings.activeSeriesId, newPairs)
        }

        val refinedBubbles = prepared.baseBubbles.map { b ->
            val ref = expandedRefined[b.id]?.trim().orEmpty()
            if (ref.isNotEmpty()) b.copy(refinedText = ref) else b
        }
        val trMs = SystemClock.elapsedRealtime() - trStart
        val decodeTps = if (sumDecodeMs > 0) sumGenTok * 1000f / sumDecodeMs else 0f
        val suffix = buildString {
            if (settings.sourceLang == Lang.AUTO) append(" · ${prepared.detectedScriptHint.chineseName}")
            if (mergedCount > 0) append(" · 合句$mergedCount")
            if (settings.enablePolishPass) append(" · 润色")
        }
        PipelineResult(
            bubbles = refinedBubbles,
            timing = PipelineTiming(
                detectMs = prepared.baseTiming.detectMs,
                ocrMs = prepared.baseTiming.ocrMs,
                translateMs = trMs,
                totalMs = prepared.baseTiming.totalMs + trMs,
                bubbleCount = refinedBubbles.size,
                modelName = "${refinedSpec.displayName} · 精译就绪$suffix",
                loadMs = loadStats.loadMs,
                prefillMs = sumPrefillMs,
                decodeMs = sumDecodeMs,
                promptTok = sumPromptTok,
                genTok = sumGenTok,
                decodeTps = decodeTps,
                stopReason = lastStopReason,
                cpuBackend = cpuBackend,
                contextCount = usedContextCount,
                glossaryCount = usedGlossaryCount
            )
        )
    }

    /**
     * Area-select multi-bubble translation: crops the dragged screen region,
     * runs full bubble detection + reading order + OCR + active translation mode (SINGLE or DUAL_PARALLEL),
     * falls back to single free-text OCR if 0 bubbles are detected inside the crop,
     * and maps all returned boxes back into full-bitmap coordinates.
     */
    suspend fun translateArea(
        bitmap: Bitmap,
        region: RectF,
        settings: AppSettings,
        sessionId: Long = nextSessionId(),
        onProgress: ((String) -> Unit)? = null,
        onPartialResult: ((PipelineResult) -> Unit)? = null
    ): PipelineResult = withContext(Dispatchers.Default) {
        val l = region.left.roundToInt().coerceIn(0, (bitmap.width - 24).coerceAtLeast(0))
        val t = region.top.roundToInt().coerceIn(0, (bitmap.height - 24).coerceAtLeast(0))
        val r = region.right.roundToInt().coerceIn((l + 24).coerceAtMost(bitmap.width), bitmap.width)
        val b = region.bottom.roundToInt().coerceIn((t + 24).coerceAtMost(bitmap.height), bitmap.height)
        val w = (r - l).coerceAtLeast(1)
        val h = (b - t).coerceAtLeast(1)

        if (w < 24 || h < 24) {
            return@withContext PipelineResult(
                bubbles = emptyList(),
                timing = PipelineTiming(),
                warning = "框选范围太小，请拉大一些再试"
            )
        }

        val ox = l.toFloat()
        val oy = t.toFloat()
        val cropBmp = Bitmap.createBitmap(bitmap, l, t, w, h)
        try {
            onProgress?.invoke("定位框选区域内气泡…")
            val subResult = translatePage(
                bitmap = cropBmp,
                settings = settings,
                useCache = false,
                sessionId = sessionId,
                onProgress = onProgress,
                onPartialResult = onPartialResult?.let { cb ->
                    { partial -> cb(offsetResult(partial, ox, oy)) }
                }
            )
            if (subResult.bubbles.isNotEmpty()) {
                return@withContext offsetResult(subResult, ox, oy)
            }

            // Fallback: user dragged a tight box around unbubbled / dark-panel caption text
            onProgress?.invoke("按整框文字识别翻译…")
            val fallbackRect = RectF(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat())
            val single = translateRegion(bitmap, fallbackRect, settings, bubbleId = 1)
            if (single != null) {
                return@withContext PipelineResult(
                    bubbles = listOf(single),
                    timing = subResult.timing.copy(
                        bubbleCount = 1,
                        modelName = "${subResult.timing.modelName.ifBlank { "整框翻译" }} · 整框"
                    )
                )
            }
            subResult.copy(warning = subResult.warning ?: "框选范围内未识别到有效文字")
        } finally {
            cropBmp.recycle()
        }
    }

    private fun offsetRect(src: RectF, dx: Float, dy: Float): RectF =
        RectF(src.left + dx, src.top + dy, src.right + dx, src.bottom + dy)

    private fun offsetBubble(b: TranslatedBubble, dx: Float, dy: Float): TranslatedBubble =
        b.copy(
            textBox = offsetRect(b.textBox, dx, dy),
            bubbleBox = b.bubbleBox?.let { offsetRect(it, dx, dy) },
            maskRect = b.maskRect?.let { offsetRect(it, dx, dy) },
            innerTextRect = b.innerTextRect?.let { offsetRect(it, dx, dy) }
        )

    private fun offsetResult(res: PipelineResult, dx: Float, dy: Float): PipelineResult {
        val shiftedBubbles = res.bubbles.map { offsetBubble(it, dx, dy) }
        val shiftedPrepared = res.preparedForRefine?.let { prep ->
            prep.copy(
                ocrItems = prep.ocrItems.map { item ->
                    item.copy(
                        bubble = item.bubble.copy(
                            textBox = offsetRect(item.bubble.textBox, dx, dy),
                            bubbleBox = item.bubble.bubbleBox?.let { offsetRect(it, dx, dy) }
                        )
                    )
                },
                baseBubbles = prep.baseBubbles.map { offsetBubble(it, dx, dy) }
            )
        }
        return res.copy(bubbles = shiftedBubbles, preparedForRefine = shiftedPrepared)
    }

    /**
     * Manual drag-to-select OCR & translation for missed bubbles, captions, or stylized notes.
     */
    suspend fun translateRegion(
        bitmap: Bitmap,
        region: RectF,
        settings: AppSettings,
        bubbleId: Int
    ): TranslatedBubble? = withContext(Dispatchers.Default) {
        val safeRect = RectF(
            region.left.coerceIn(0f, (bitmap.width - 8).toFloat()),
            region.top.coerceIn(0f, (bitmap.height - 8).toFloat()),
            region.right.coerceIn(region.left + 8f, bitmap.width.toFloat()),
            region.bottom.coerceIn(region.top + 8f, bitmap.height.toFloat())
        )
        val bubble = BubbleItem(
            id = bubbleId,
            textBox = safeRect,
            bubbleBox = null,
            isFreeText = true,
            detectionScore = 1f
        )
        val ocrItem = ocrEngine.recognizeBubble(bitmap, bubble, settings.sourceLang, settings.comicMode)
        val cleanedText = normalizeOcrForTranslation(ocrItem.text)
        if (cleanedText.isBlank()) return@withContext null

        val translated = retranslateSingle(cleanedText, settings)
        val bg = BitmapUtils.sampleBackground(bitmap, safeRect, null)
        val mask = BubbleMasker.compute(bitmap, safeRect, null, bg, isFreeText = true)
        TranslatedBubble(
            id = bubbleId,
            textBox = safeRect,
            bubbleBox = null,
            isFreeText = true,
            isVerticalSource = ocrItem.isVerticalSource,
            sourceText = cleanedText,
            translatedText = translated,
            ocrConfidence = ocrItem.confidence,
            bgSample = bg,
            maskRect = mask.maskRect,
            innerTextRect = mask.innerTextRect,
            maskBitmap = mask.maskBitmap,
            shapeProfile = mask.shapeProfile
        )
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
        bgSamples: Map<Int, com.mangalens.app.core.BgSample>,
        bubbleMasks: Map<Int, BubbleMaskResult>,
        tier: TranslationTier = TranslationTier.DRAFT
    ): List<TranslatedBubble> = ocrItems.mapNotNull { item ->
        val translated = translations[item.bubble.id]?.trim().orEmpty()
        if (translated.isEmpty()) return@mapNotNull null
        val bg = bgSamples[item.bubble.id] ?: return@mapNotNull null
        val mask = bubbleMasks[item.bubble.id]
        TranslatedBubble(
            id = item.bubble.id,
            textBox = item.bubble.textBox,
            bubbleBox = item.bubble.bubbleBox,
            isFreeText = item.bubble.isFreeText,
            isVerticalSource = item.isVerticalSource,
            sourceText = item.text,
            translatedText = translated,
            ocrConfidence = item.confidence,
            bgSample = bg,
            draftText = translated,
            refinedText = if (tier == TranslationTier.REFINED) translated else null,
            tier = tier,
            maskRect = mask?.maskRect,
            innerTextRect = mask?.innerTextRect,
            maskBitmap = mask?.maskBitmap,
            shapeProfile = mask?.shapeProfile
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
        if (activeSpec.engine == "onnx_nmt") {
            val srcLang = if (settings.sourceLang == Lang.AUTO) detectDominantLang(sourceText) else settings.sourceLang
            if (!nmtEngine.supportsPair(srcLang, settings.targetLang)) return sourceText
            return runCatching {
                nmtEngine.translate(modelRegistry.modelDir(activeSpec), sourceText, srcLang, settings.targetLang).text
            }.getOrDefault(sourceText)
        }
        val file = modelRegistry.getInstalledModelFile(activeSpec) ?: return sourceText
        val prof = DeviceProfiler.inspect(context)
        val (dynamicCtx, ctxLimit) = computeDynamicCtx(prof.totalRamMB, activeSpec.sizeBytes)
        val threadsBatch = prof.cpuCores.coerceIn(4, 8)
        if (!LlamaBridge.ensureLoaded(file, nCtx = dynamicCtx, nThreads = settings.llmThreads, nThreadsBatch = threadsBatch, idleUnloadMinutes = settings.idleUnloadMinutes)) {
            return sourceText
        }
        val promptTier = PromptTier.fromModelSize(activeSpec.sizeBytes)
        val ctx = if (settings.enableContextMemory) getContextMemorySnapshot(settings.activeSeriesId).takeLast(minOf(ctxLimit, promptTier.maxContextPairs)) else emptyList()
        val registerTags = resolveRegisterTags(settings)
        val effLang = if (settings.sourceLang == Lang.AUTO) detectDominantLang(sourceText) else settings.sourceLang
        val matchedGlossary = PromptAdapters.matchGlossary(settings.glossary, sourceText, promptTier.maxGlossaryHits)
        val sp = PromptAdapters.buildSingleRetryPrompt(
            adapterId = activeSpec.promptAdapterId,
            text = sourceText,
            sourceLang = settings.sourceLang,
            targetLang = settings.targetLang,
            style = settings.translationStyle,
            customStyleNote = settings.customStyleNote,
            glossary = matchedGlossary,
            previousContext = ctx,
            registerTags = registerTags,
            useStyleAnchor = settings.useStyleAnchor,
            effectiveSourceLang = effLang,
            promptTier = promptTier
        )
        val raw = LlamaBridge.generate(
            systemPrompt = sp.systemPrompt,
            userPrompt = sp.userPrompt,
            rawPromptBuilder = sp.rawBuilder,
            maxTokens = (sourceText.length * 3 + 48).coerceIn(48, 240),
            temperature = effectiveTempForModel(settings, activeSpec.promptAdapterId),
            stopWords = sp.stopWords,
            idleUnloadMinutes = settings.idleUnloadMinutes
        )
        return TranslationParser.cleanOutput(raw).ifBlank { sourceText }
    }

    /**
     * Re-translates a single OCR source line using the installed GGUF refined model
     * (never anchored on an English-pivot NMT draft!).
     */
    suspend fun refineSingleFromSource(
        sourceText: String,
        settings: AppSettings
    ): String {
        val activeSpec = modelRegistry.getInstalledRefinedSpec(settings.dualRefinedModelId)
            ?: return sourceText
        val file = modelRegistry.getInstalledModelFile(activeSpec) ?: return sourceText
        val prof = DeviceProfiler.inspect(context)
        val (dynamicCtx, ctxLimit) = computeDynamicCtx(prof.totalRamMB, activeSpec.sizeBytes)
        val threadsBatch = prof.cpuCores.coerceIn(4, 8)
        if (!LlamaBridge.ensureLoaded(file, nCtx = dynamicCtx, nThreads = settings.llmThreads, nThreadsBatch = threadsBatch, idleUnloadMinutes = settings.idleUnloadMinutes)) {
            return sourceText
        }
        val promptTier = PromptTier.fromModelSize(activeSpec.sizeBytes)
        val ctx = if (settings.enableContextMemory) getContextMemorySnapshot(settings.activeSeriesId).takeLast(minOf(ctxLimit, promptTier.maxContextPairs)) else emptyList()
        val registerTags = resolveRegisterTags(settings)
        val effLang = if (settings.sourceLang == Lang.AUTO) detectDominantLang(sourceText) else settings.sourceLang
        val matchedGlossary = PromptAdapters.matchGlossary(settings.glossary, sourceText, promptTier.maxGlossaryHits)
        val sp = PromptAdapters.buildSingleRetryPrompt(
            adapterId = activeSpec.promptAdapterId,
            text = sourceText,
            sourceLang = settings.sourceLang,
            targetLang = settings.targetLang,
            style = settings.translationStyle,
            customStyleNote = settings.customStyleNote,
            glossary = matchedGlossary,
            previousContext = ctx,
            registerTags = registerTags,
            useStyleAnchor = settings.useStyleAnchor,
            effectiveSourceLang = effLang,
            promptTier = promptTier
        )
        val raw = LlamaBridge.generate(
            systemPrompt = sp.systemPrompt,
            userPrompt = sp.userPrompt,
            rawPromptBuilder = sp.rawBuilder,
            maxTokens = (sourceText.length * 3 + 48).coerceIn(48, 240),
            temperature = effectiveTempForModel(settings, activeSpec.promptAdapterId),
            stopWords = sp.stopWords,
            idleUnloadMinutes = settings.idleUnloadMinutes
        )
        return TranslationParser.cleanOutput(raw).ifBlank { sourceText }
    }

    suspend fun polishSingle(
        sourceText: String,
        draftTranslation: String,
        settings: AppSettings
    ): String {
        // Dual-track upgrade: when using instant OPUS-MT NMT, tapping "润色" automatically upgrades
        // the single bubble using any installed GGUF LLM (e.g. Hy-MT3 1.8B).
        val activeSpec = modelRegistry.getActiveLlmSpec(settings.activeLlmModelId)
            ?.takeIf { it.engine == "llama_cpp" }
            ?: modelRegistry.getInstalledGgufSpec()
            ?: return draftTranslation
        val file = modelRegistry.getInstalledModelFile(activeSpec) ?: return draftTranslation
        val prof = DeviceProfiler.inspect(context)
        val (dynamicCtx, _) = computeDynamicCtx(prof.totalRamMB, activeSpec.sizeBytes)
        val threadsBatch = prof.cpuCores.coerceIn(4, 8)
        if (!LlamaBridge.ensureLoaded(file, nCtx = dynamicCtx, nThreads = settings.llmThreads, nThreadsBatch = threadsBatch, idleUnloadMinutes = settings.idleUnloadMinutes)) {
            return draftTranslation
        }
        val promptTier = PromptTier.fromModelSize(activeSpec.sizeBytes)
        val registerTags = resolveRegisterTags(settings)
        val effLang = if (settings.sourceLang == Lang.AUTO) detectDominantLang(sourceText) else settings.sourceLang
        val sp = PromptAdapters.buildPolishSinglePrompt(
            adapterId = activeSpec.promptAdapterId,
            sourceText = sourceText,
            draftTranslation = draftTranslation,
            targetLang = settings.targetLang,
            style = settings.translationStyle,
            customStyleNote = settings.customStyleNote,
            registerTags = registerTags,
            effectiveSourceLang = effLang,
            promptTier = promptTier
        )
        val raw = LlamaBridge.generate(
            systemPrompt = sp.systemPrompt,
            userPrompt = sp.userPrompt,
            rawPromptBuilder = sp.rawBuilder,
            maxTokens = (draftTranslation.length * 2 + 48).coerceIn(48, 220),
            temperature = (settings.temperature * 0.8f).coerceAtLeast(0.10f),
            stopWords = sp.stopWords,
            idleUnloadMinutes = settings.idleUnloadMinutes
        )
        return TranslationParser.cleanOutput(raw).ifBlank { draftTranslation }
    }

    fun releaseVision() {
        detector.close()
        ocrEngine.close()
        nmtEngine.close()
    }

    companion object {
        private const val TAG = "MangaPipeline"
        private const val PREFS_CONTEXT = "mangalens_context_memory"
        private const val KEY_SERIES_MAP = "series_pairs_json"
        private const val MAX_SERIES_CONTEXT = 8
        private const val MAX_GLOSSARY_ITEMS = 15
        private const val MIN_CTX_OCR_CONF = 0.45f
    }
}
