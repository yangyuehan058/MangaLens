package com.mangalens.app.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.os.SystemClock
import android.util.Log
import com.mangalens.app.core.Lang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer

data class NmtStats(
    val loadMs: Long = 0,
    val encodeMs: Long = 0,
    val decodeMs: Long = 0,
    val promptTok: Int = 0,
    val genTok: Int = 0,
    val stopReason: String = "eos",
    val backend: String = "ONNX INT8 (OPUS-MT)"
)

data class NmtResult(
    val text: String,
    val stats: NmtStats
)

/**
 * Ultra-fast local offline MarianMT (OPUS-MT INT8) translation engine powered by ONNX Runtime.
 * Supports lazy per-pair loading (`en-zh`, `ja-en`, `ko-en`), KV-cached merged decoder execution,
 * Simplified/Traditional Chinese routing (`>>cmn_Hans<<` / `>>cmn_Hant<<`), and zero-copy logit argmax.
 */
class OnnxNmtEngine {
    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val mutex = Mutex()
    private val loadedPairs = mutableMapOf<String, LoadedPair>()
    private var loadedModelRoot: String? = null

    private class LoadedPair(
        val tokenizer: UnigramTokenizer,
        val encoder: OrtSession,
        val decoder: OrtSession
    ) {
        fun close() {
            runCatching { encoder.close() }
            runCatching { decoder.close() }
        }
    }

    fun supportsPair(sourceLang: Lang, targetLang: Lang): Boolean {
        if (sourceLang == targetLang) return true
        return when (sourceLang) {
            Lang.EN -> targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT
            Lang.JA, Lang.KO -> targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT || targetLang == Lang.EN
            Lang.AUTO -> targetLang == Lang.ZH_HANS || targetLang == Lang.ZH_HANT || targetLang == Lang.EN
            else -> false
        }
    }

    suspend fun translate(
        modelDir: File,
        rawText: String,
        sourceLang: Lang,
        targetLang: Lang
    ): NmtResult = withContext(Dispatchers.Default) {
        val text = normalizeInput(rawText)
        if (text.isBlank()) return@withContext NmtResult(rawText, NmtStats(stopReason = "empty"))
        if (sourceLang == targetLang) return@withContext NmtResult(text, NmtStats(stopReason = "same"))
        if (!hasTranslatableChars(text)) return@withContext NmtResult(text, NmtStats(stopReason = "punct"))

        mutex.withLock {
            if (loadedModelRoot != modelDir.absolutePath) {
                closeAllLocked()
                loadedModelRoot = modelDir.absolutePath
            }

            var loadMs = 0L
            var encMs = 0L
            var decMs = 0L
            var promptTok = 0
            var genTok = 0
            var stopReason = "eos"

            val zhPrefix = when (targetLang) {
                Lang.ZH_HANT -> ">>cmn_Hant<<"
                Lang.ZH_HANS -> ">>cmn_Hans<<"
                else -> null
            }

            fun runHop(pairKey: String, input: String, prefix: String?, targetCjk: Boolean): String {
                val (pair, lms) = ensurePairLocked(modelDir, pairKey)
                loadMs += lms
                val res = runSeq2Seq(pair, input, prefix, targetCjk)
                encMs += res.encodeMs
                decMs += res.decodeMs
                promptTok += res.promptTok
                genTok += res.genTok
                stopReason = res.stopReason
                return res.text
            }

            val output = when {
                sourceLang == Lang.EN && zhPrefix != null -> {
                    runHop("en-zh", text, zhPrefix, targetCjk = true)
                }
                sourceLang == Lang.JA && targetLang == Lang.EN -> {
                    runHop("ja-en", text, null, targetCjk = false)
                }
                sourceLang == Lang.KO && targetLang == Lang.EN -> {
                    runHop("ko-en", text, null, targetCjk = false)
                }
                sourceLang == Lang.JA && zhPrefix != null -> {
                    val pivotEn = runHop("ja-en", text, null, targetCjk = false)
                    if (pivotEn.isBlank()) text else runHop("en-zh", pivotEn, zhPrefix, targetCjk = true)
                }
                sourceLang == Lang.KO && zhPrefix != null -> {
                    val pivotEn = runHop("ko-en", text, null, targetCjk = false)
                    if (pivotEn.isBlank()) text else runHop("en-zh", pivotEn, zhPrefix, targetCjk = true)
                }
                else -> {
                    stopReason = "unsupported"
                    text
                }
            }

            NmtResult(
                text = output.ifBlank { text },
                stats = NmtStats(
                    loadMs = loadMs,
                    encodeMs = encMs,
                    decodeMs = decMs,
                    promptTok = promptTok,
                    genTok = genTok,
                    stopReason = stopReason,
                    backend = "ONNX INT8 (OPUS-MT)"
                )
            )
        }
    }

    private fun ensurePairLocked(modelDir: File, pairKey: String): Pair<LoadedPair, Long> {
        loadedPairs[pairKey]?.let { return it to 0L }
        val t0 = SystemClock.elapsedRealtime()
        val pairDir = File(modelDir, pairKey)
        val tokFile = File(pairDir, "tokenizer.json")
        val encFile = File(pairDir, "encoder_model_quantized.onnx")
        val decFile = File(pairDir, "decoder_model_merged_quantized.onnx")
        require(tokFile.exists() && encFile.exists() && decFile.exists()) {
            "缺少极速翻译子模块: $pairKey"
        }

        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val tokenizer = UnigramTokenizer.fromFile(tokFile)
        val encoder = env.createSession(encFile.absolutePath, opts)
        val decoder = env.createSession(decFile.absolutePath, opts)
        val loaded = LoadedPair(tokenizer, encoder, decoder)
        loadedPairs[pairKey] = loaded
        val ms = SystemClock.elapsedRealtime() - t0
        Log.i(TAG, "Loaded OPUS-MT pair '$pairKey' in ${ms}ms (vocab=${tokenizer.padId + 1})")
        return loaded to ms
    }

    private data class HopResult(
        val text: String,
        val encodeMs: Long,
        val decodeMs: Long,
        val promptTok: Int,
        val genTok: Int,
        val stopReason: String
    )

    private fun runSeq2Seq(
        pair: LoadedPair,
        text: String,
        prefixToken: String?,
        targetIsCjk: Boolean
    ): HopResult {
        val tStart = SystemClock.elapsedRealtime()
        val inputIds = pair.tokenizer.encode(text, prefixToken)
        val attnMask = LongArray(inputIds.size) { 1L }
        val maxNew = (inputIds.size * 2 + 12).coerceIn(16, 96)

        val inputIdsTensor = OnnxTensor.createTensor(env, arrayOf(inputIds))
        val attnMaskTensor = OnnxTensor.createTensor(env, arrayOf(attnMask))
        val emptyKv = OnnxTensor.createTensor(env, FloatBuffer.wrap(FloatArray(0)), EMPTY_KV_SHAPE)
        val useCacheFalse = OnnxTensor.createTensor(env, booleanArrayOf(false))
        val useCacheTrue = OnnxTensor.createTensor(env, booleanArrayOf(true))

        var encRes: OrtSession.Result? = null
        var step0Res: OrtSession.Result? = null
        var prevDecRes: OrtSession.Result? = null

        return try {
            encRes = pair.encoder.run(
                mapOf(
                    "input_ids" to inputIdsTensor,
                    "attention_mask" to attnMaskTensor
                )
            )
            val encHidden = encRes.get(0) as OnnxTensor
            val tEnc = SystemClock.elapsedRealtime()

            val encKv = arrayOfNulls<OnnxTensor>(NUM_LAYERS * 2)
            val decKv = arrayOfNulls<OnnxTensor>(NUM_LAYERS * 2)
            val generated = IntArray(maxNew)
            var genCount = 0
            var curTok = pair.tokenizer.padId.toLong()
            var lastTok = -1
            var repeatRun = 0
            var stopReason = "max"

            for (step in 0 until maxNew) {
                val useCache = step > 0
                val curTokTensor = OnnxTensor.createTensor(env, arrayOf(longArrayOf(curTok)))
                val feed = HashMap<String, OnnxTensor>(32)
                feed["encoder_attention_mask"] = attnMaskTensor
                feed["input_ids"] = curTokTensor
                feed["encoder_hidden_states"] = encHidden
                feed["use_cache_branch"] = if (useCache) useCacheTrue else useCacheFalse

                for (layer in 0 until NUM_LAYERS) {
                    val base = layer * 2
                    if (!useCache) {
                        feed[DEC_K_NAMES[layer]] = emptyKv
                        feed[DEC_V_NAMES[layer]] = emptyKv
                        feed[ENC_K_NAMES[layer]] = emptyKv
                        feed[ENC_V_NAMES[layer]] = emptyKv
                    } else {
                        feed[DEC_K_NAMES[layer]] = decKv[base]!!
                        feed[DEC_V_NAMES[layer]] = decKv[base + 1]!!
                        feed[ENC_K_NAMES[layer]] = encKv[base]!!
                        feed[ENC_V_NAMES[layer]] = encKv[base + 1]!!
                    }
                }

                val res = try {
                    pair.decoder.run(feed)
                } finally {
                    curTokTensor.close()
                }

                val nextTok = argmaxLogits(res.get(0) as OnnxTensor)

                // Retain encoder KV from step 0 and swap decoder KV safely without dangling buffers
                val oldPrev = prevDecRes
                if (step == 0) {
                    step0Res = res
                    for (layer in 0 until NUM_LAYERS) {
                        val outBase = 1 + layer * 4
                        decKv[layer * 2] = res.get(outBase) as OnnxTensor
                        decKv[layer * 2 + 1] = res.get(outBase + 1) as OnnxTensor
                        encKv[layer * 2] = res.get(outBase + 2) as OnnxTensor
                        encKv[layer * 2 + 1] = res.get(outBase + 3) as OnnxTensor
                    }
                } else {
                    for (layer in 0 until NUM_LAYERS) {
                        val outBase = 1 + layer * 4
                        decKv[layer * 2] = res.get(outBase) as OnnxTensor
                        decKv[layer * 2 + 1] = res.get(outBase + 1) as OnnxTensor
                    }
                }
                prevDecRes = res
                if (oldPrev != null && oldPrev !== step0Res) {
                    oldPrev.close()
                }

                if (nextTok == pair.tokenizer.eosId) {
                    stopReason = "eos"
                    break
                }
                if (nextTok == pair.tokenizer.padId) {
                    stopReason = "pad"
                    break
                }
                generated[genCount++] = nextTok
                curTok = nextTok.toLong()

                if (nextTok == lastTok) {
                    repeatRun++
                    if (repeatRun >= 4) {
                        stopReason = "repeat"
                        break
                    }
                } else {
                    lastTok = nextTok
                    repeatRun = 0
                }
            }

            val tEnd = SystemClock.elapsedRealtime()
            val trimmed = generated.copyOf(genCount)
            HopResult(
                text = pair.tokenizer.decode(trimmed, targetIsCjk),
                encodeMs = tEnc - tStart,
                decodeMs = tEnd - tEnc,
                promptTok = inputIds.size,
                genTok = genCount,
                stopReason = stopReason
            )
        } finally {
            if (prevDecRes != null && prevDecRes !== step0Res) {
                runCatching { prevDecRes.close() }
            }
            runCatching { step0Res?.close() }
            runCatching { encRes?.close() }
            runCatching { emptyKv.close() }
            runCatching { useCacheFalse.close() }
            runCatching { useCacheTrue.close() }
            runCatching { attnMaskTensor.close() }
            runCatching { inputIdsTensor.close() }
        }
    }

    private fun argmaxLogits(logitsTensor: OnnxTensor): Int {
        val buf = logitsTensor.floatBuffer
        val count = buf.remaining()
        var bestIdx = 0
        var bestVal = Float.NEGATIVE_INFINITY
        val start = buf.position()
        for (i in 0 until count) {
            val v = buf.get(start + i)
            if (v > bestVal) {
                bestVal = v
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun normalizeInput(raw: String): String {
        return raw
            .replace('…', ' ')
            .replace("...", ", ")
            .replace('「', '"').replace('」', '"')
            .replace('『', '"').replace('』', '"')
            .replace('！', '!').replace('？', '?')
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    private fun hasTranslatableChars(s: String): Boolean {
        for (ch in s) {
            if (ch.isLetterOrDigit()) return true
        }
        return false
    }

    private fun closeAllLocked() {
        loadedPairs.values.forEach { it.close() }
        loadedPairs.clear()
        loadedModelRoot = null
    }

    fun close() {
        loadedPairs.values.forEach { it.close() }
        loadedPairs.clear()
        loadedModelRoot = null
    }

    companion object {
        private const val TAG = "OnnxNmtEngine"
        private const val NUM_LAYERS = 6
        private val EMPTY_KV_SHAPE = longArrayOf(1, 8, 0, 64)
        private val DEC_K_NAMES = Array(NUM_LAYERS) { "past_key_values.$it.decoder.key" }
        private val DEC_V_NAMES = Array(NUM_LAYERS) { "past_key_values.$it.decoder.value" }
        private val ENC_K_NAMES = Array(NUM_LAYERS) { "past_key_values.$it.encoder.key" }
        private val ENC_V_NAMES = Array(NUM_LAYERS) { "past_key_values.$it.encoder.value" }
    }
}
