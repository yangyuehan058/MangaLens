package com.mangalens.app.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.util.Log
import com.mangalens.app.core.BitmapUtils
import com.mangalens.app.core.BubbleItem
import com.mangalens.app.core.ComicMode
import com.mangalens.app.core.Lang
import com.mangalens.app.core.OcrItem
import com.mangalens.app.core.OcrLine
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.util.ArrayDeque
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Multi-language PP-OCRv5 / PP-OCRv6 Mobile ONNX Runtime engine.
 * - det: builtin PP-OCRv5 DBNet (universal), dynamically upgrading to PP-OCRv6_manga det for JA/ZH if installed
 * - rec routing (automatically selects highest-tier installed pack):
 *     JA / ZH -> ocr-ppv6-manga (JIS 1+2, 19053 chars) > v6-medium > v6-small > builtin ppv5
 *     FR / ES -> v6-medium > v6-small > ocr-latin-ppv5 > builtin ppv5
 *     EN      -> v6-medium > v6-small > builtin en
 *     KO      -> builtin Korean rec (11947 Hangul classes; PP-OCRv6 base omits Hangul)
 */
class PpOcrEngine(
    private val context: Context,
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
) {
    private var detSession: OrtSession? = null
    private var mangaDetSession: OrtSession? = null
    private val recSessions = mutableMapOf<String, Pair<OrtSession, List<String>>>()
    private val recFilePaths = mutableMapOf<String, String>()

    private val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val std = floatArrayOf(0.229f, 0.224f, 0.225f)

    @Synchronized
    fun ensureDetLoaded() {
        if (detSession != null) return
        val file = copyAssetIfNeeded(
            "ocr/ppv5/det.onnx",
            File(context.filesDir, "builtin_models/ppv5_det.onnx")
        )
        detSession = env.createSession(file.absolutePath, defaultOpts())
        Log.i(TAG, "PP-OCRv5 det loaded")
    }

    @Synchronized
    private fun getDetSession(useMangaDet: Boolean): OrtSession? {
        ensureDetLoaded()
        if (useMangaDet) {
            val mangaDetFile = File(context.filesDir, "models/ocr-ppv6-manga/det/manga_det.onnx")
            if (mangaDetFile.exists() && mangaDetFile.length() > 1024L) {
                if (mangaDetSession == null) {
                    runCatching {
                        mangaDetSession = env.createSession(mangaDetFile.absolutePath, defaultOpts())
                        Log.i(TAG, "PP-OCRv6_manga det loaded")
                    }.onFailure { e ->
                        Log.w(TAG, "Failed to load PP-OCRv6_manga det, falling back to PP-OCRv5: ${e.message}")
                    }
                }
                mangaDetSession?.let { return it }
            } else if (mangaDetSession != null) {
                mangaDetSession?.close()
                mangaDetSession = null
            }
        }
        return detSession
    }

    @Synchronized
    private fun getRecForLang(lang: Lang): Pair<OrtSession, List<String>> {
        val customDir = File(context.filesDir, "models")
        val mangaRecOnnx = File(customDir, "ocr-ppv6-manga/rec/manga_rec.onnx")
        val mangaDictTxt = File(customDir, "ocr-ppv6-manga/ppocrv6_dict.txt")
        val v6MedOnnx = File(customDir, "ocr-ppv6-medium-rec/inference.onnx")
        val v6MedYml = File(customDir, "ocr-ppv6-medium-rec/inference.yml")
        val v6SmallOnnx = File(customDir, "ocr-ppv6-small-rec/inference.onnx")
        val v6SmallYml = File(customDir, "ocr-ppv6-small-rec/inference.yml")
        val latinOfficialOnnx = File(customDir, "ocr-latin-ppv5/inference.onnx")
        val latinOfficialYml = File(customDir, "ocr-latin-ppv5/inference.yml")
        val latinLegacyOnnx = File(customDir, "ocr-latin-ppv5/rec.onnx")
        val latinLegacyDict = File(customDir, "ocr-latin-ppv5/dict.txt")

        val hasManga = mangaRecOnnx.exists() && mangaDictTxt.exists()
        val hasV6Med = v6MedOnnx.exists() && v6MedYml.exists()
        val hasV6Small = v6SmallOnnx.exists() && v6SmallYml.exists()
        val hasLatinOfficial = latinOfficialOnnx.exists() && latinOfficialYml.exists()
        val hasLatinLegacy = latinLegacyOnnx.exists() && latinLegacyDict.exists()

        val packKey = when (lang) {
            Lang.KO -> "ko" // PP-OCRv6 base 50-lang does not cover Korean Hangul
            Lang.JA, Lang.ZH_HANS, Lang.ZH_HANT -> when {
                hasManga -> "ppv6_manga"
                hasV6Med -> "ppv6_medium"
                hasV6Small -> "ppv6_small"
                else -> "ppv5"
            }
            Lang.FR, Lang.ES -> when {
                hasV6Med -> "ppv6_medium"
                hasV6Small -> "ppv6_small"
                hasLatinOfficial -> "latin_official"
                hasLatinLegacy -> "latin_legacy"
                else -> "ppv5"
            }
            Lang.EN -> when {
                hasV6Med -> "ppv6_medium"
                hasV6Small -> "ppv6_small"
                else -> "en"
            }
            else -> when {
                hasV6Med -> "ppv6_medium"
                hasV6Small -> "ppv6_small"
                else -> "ppv5"
            }
        }

        val (modelFile, dictFile) = when (packKey) {
            "ppv6_manga" -> mangaRecOnnx to mangaDictTxt
            "ppv6_medium" -> v6MedOnnx to v6MedYml
            "ppv6_small" -> v6SmallOnnx to v6SmallYml
            "latin_official" -> latinOfficialOnnx to latinOfficialYml
            "latin_legacy" -> latinLegacyOnnx to latinLegacyDict
            "ko" -> {
                copyAssetIfNeeded("ocr/ko/rec.onnx", File(context.filesDir, "builtin_models/ko_rec.onnx")) to
                    copyAssetIfNeeded("ocr/ko/dict.txt", File(context.filesDir, "builtin_models/ko_dict.txt"))
            }
            "en" -> {
                copyAssetIfNeeded("ocr/en/rec.onnx", File(context.filesDir, "builtin_models/en_rec.onnx")) to
                    copyAssetIfNeeded("ocr/en/dict.txt", File(context.filesDir, "builtin_models/en_dict.txt"))
            }
            else -> {
                copyAssetIfNeeded("ocr/ppv5/rec.onnx", File(context.filesDir, "builtin_models/ppv5_rec.onnx")) to
                    copyAssetIfNeeded("ocr/ppv5/dict.txt", File(context.filesDir, "builtin_models/ppv5_dict.txt"))
            }
        }

        recSessions[packKey]?.let { cached ->
            if (recFilePaths[packKey] == modelFile.absolutePath && modelFile.exists()) {
                return cached
            }
            cached.first.close()
            recSessions.remove(packKey)
            recFilePaths.remove(packKey)
        }

        val dict = if (dictFile.name.endsWith(".yml", ignoreCase = true)) {
            parsePaddleYmlDict(dictFile)
        } else {
            dictFile.readLines(Charsets.UTF_8).map { it.trimEnd('\r', '\n') }
        }
        val sess = env.createSession(modelFile.absolutePath, defaultOpts())
        val pair = sess to dict
        recSessions[packKey] = pair
        recFilePaths[packKey] = modelFile.absolutePath
        Log.i(TAG, "OCR rec [$packKey] loaded (dict=${dict.size}, file=${modelFile.name})")
        return pair
    }

    private fun parsePaddleYmlDict(ymlFile: File): List<String> {
        val result = mutableListOf<String>()
        var inDict = false
        var baseIndent = 0
        for (raw in ymlFile.readLines(Charsets.UTF_8)) {
            val line = raw.trimEnd('\r')
            val stripped = line.trimStart(' ')
            val indent = line.length - stripped.length
            if (!inDict) {
                if (stripped.startsWith("character_dict:")) {
                    inDict = true
                    baseIndent = indent
                }
                continue
            }
            if (stripped.startsWith("- ") && indent >= baseIndent) {
                var value = stripped.substring(2)
                if (value.length >= 2 && value.startsWith("'") && value.endsWith("'")) {
                    value = value.substring(1, value.length - 1).replace("''", "'")
                } else if (value.length >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length - 1)
                        .replace("\\\"", "\"")
                        .replace("\\\\", "\\")
                }
                result.add(value)
            } else if (stripped.isNotEmpty() && indent <= baseIndent) {
                break
            }
        }
        return result
    }

    fun recognizeBubble(
        pageBitmap: Bitmap,
        bubble: BubbleItem,
        sourceLang: Lang,
        comicMode: ComicMode
    ): OcrItem {
        val pad = if (bubble.isFreeText) 6 else 8
        val crop = BitmapUtils.cropSafe(pageBitmap, bubble.textBox, paddingPx = pad)
            ?: return OcrItem(bubble, "", 0f, false)

        try {
            // First pass language pack selection (AUTO starts with PP-OCRv5/v6 multilingual for JP/ZH/EN/FR/ES)
            val primaryLang = when {
                sourceLang != Lang.AUTO -> sourceLang
                comicMode == ComicMode.WEBTOON_KR -> Lang.KO
                comicMode == ComicMode.COMIC_EN -> Lang.EN
                else -> Lang.JA
            }
            val useMangaDet = primaryLang == Lang.JA || primaryLang == Lang.ZH_HANS || primaryLang == Lang.ZH_HANT

            // Fast path: very compact single-line horizontal crops skip DBNet line detection
            val lineBoxes = if (crop.height <= 64 && crop.width > crop.height * 1.4f) {
                listOf(RectF(0f, 0f, crop.width.toFloat(), crop.height.toFloat()))
            } else {
                detectLineBoxes(crop, comicMode == ComicMode.MANGA_JP, useMangaDet).ifEmpty {
                    listOf(RectF(0f, 0f, crop.width.toFloat(), crop.height.toFloat()))
                }
            }

            var bestResult = runRecognitionPass(crop, lineBoxes, primaryLang, comicMode)

            // In AUTO mode, if confidence looks weak or empty, probe fallback script packs
            // (PP-OCRv5 covers JP/ZH/EN/FR/ES; Korean Hangul lives in dedicated `ko` dict)
            if (sourceLang == Lang.AUTO && (bestResult.text.isBlank() || bestResult.confidence < 0.65f)) {
                val fallbacks = if (primaryLang == Lang.KO) listOf(Lang.JA, Lang.EN) else listOf(Lang.KO)
                for (fb in fallbacks) {
                    val alt = runRecognitionPass(crop, lineBoxes, fb, comicMode)
                    if (alt.text.isNotBlank() && alt.confidence > bestResult.confidence + 0.08f) {
                        bestResult = alt
                    }
                }
            }

            return bestResult.copy(bubble = bubble)
        } finally {
            crop.recycle()
        }
    }

    private fun runRecognitionPass(
        crop: Bitmap,
        boxesToRead: List<RectF>,
        lang: Lang,
        comicMode: ComicMode
    ): OcrItem {
        val dummy = BubbleItem(0, RectF(), null, false, 0f)
        val ocrLines = mutableListOf<OcrLine>()
        var verticalVotes = 0
        for (lb in boxesToRead) {
            val allowVert = comicMode == ComicMode.MANGA_JP || lang == Lang.JA || lang == Lang.ZH_HANS || lang == Lang.ZH_HANT
            val isVert = allowVert && lb.height() > lb.width() * 1.4f
            val rawLineCrop = BitmapUtils.cropSafe(crop, lb, paddingPx = 2) ?: continue
            val prepared = if (isVert) {
                val rot = BitmapUtils.rotateCounterClockwise90(rawLineCrop)
                rawLineCrop.recycle()
                rot
            } else {
                rawLineCrop
            }
            val (text, conf) = recognizeLine(prepared, lang)
            prepared.recycle()

            val cleaned = text.trim()
            if (cleaned.isNotEmpty() && conf >= 0.35f) {
                if (isVert) verticalVotes++
                ocrLines.add(OcrLine(lb, cleaned, conf, isVert))
            }
        }

        if (ocrLines.isEmpty()) {
            return OcrItem(dummy, "", 0f, false)
        }

        val majorityVertical = verticalVotes > ocrLines.size / 2
        val ordered = if (majorityVertical) {
            ocrLines.sortedByDescending { it.box.centerX() }
        } else {
            ocrLines.sortedWith(compareBy({ (it.box.centerY() / 16f).toInt() }, { it.box.left }))
        }

        val sampleCombined = ordered.joinToString("") { it.text }
        val isLatinOrHangul = lang == Lang.EN || lang == Lang.FR || lang == Lang.ES || lang == Lang.KO ||
            sampleCombined.any { it in 'a'..'z' || it in 'A'..'Z' || it.code in 0xAC00..0xD7AF }
        val hasKanaOrHan = sampleCombined.any { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF }
        val joiner = if (isLatinOrHangul && !hasKanaOrHan) " " else ""

        val fullText = ordered.joinToString(joiner) { it.text }.replace(Regex("\\s+"), " ").trim()
        val avgConf = ordered.map { it.confidence }.average().toFloat()

        return OcrItem(
            bubble = dummy,
            text = fullText,
            confidence = avgConf,
            isVerticalSource = majorityVertical,
            lines = ordered
        )
    }

    /**
     * Run DBNet line detector on a cropped speech bubble and return merged/unclipped line rects.
     */
    private fun detectLineBoxes(crop: Bitmap, expectVertical: Boolean, useMangaDet: Boolean): List<RectF> {
        val sess = getDetSession(useMangaDet) ?: return emptyList()
        val inputName = sess.inputNames.firstOrNull() ?: "x"

        // Scale crop so longest side sits comfortably in [192, 640] while being multiple of 32
        val maxSide = max(crop.width, crop.height)
        val targetMax = when {
            maxSide > 640 -> 640f
            maxSide < 192 -> 256f
            else -> maxSide.toFloat()
        }
        val scale = targetMax / maxSide.toFloat()
        val detW = (ceil((crop.width * scale) / 32.0) * 32).toInt().coerceIn(32, 640)
        val detH = (ceil((crop.height * scale) / 32.0) * 32).toInt().coerceIn(32, 640)

        val scaled = Bitmap.createScaledBitmap(crop, detW, detH, true)
        val pixels = IntArray(detW * detH)
        scaled.getPixels(pixels, 0, detW, 0, 0, detW, detH)
        if (scaled !== crop) scaled.recycle()

        val plane = detW * detH
        val chw = FloatArray(3 * plane)
        val inv255 = 1f / 255f
        for (i in 0 until plane) {
            val c = pixels[i]
            chw[i] = (Color.red(c) * inv255 - mean[0]) / std[0]
            chw[plane + i] = (Color.green(c) * inv255 - mean[1]) / std[1]
            chw[2 * plane + i] = (Color.blue(c) * inv255 - mean[2]) / std[2]
        }

        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, detH.toLong(), detW.toLong()))
        val probMap = try {
            sess.run(mapOf(inputName to tensor)).use { res ->
                val out = res.get(0).value as Array<Array<Array<FloatArray>>>
                out[0][0]
            }
        } finally {
            tensor.close()
        }

        val threshold = 0.30f
        val visited = BooleanArray(detW * detH)
        val boxes = mutableListOf<RectF>()
        val sx = crop.width.toFloat() / detW.toFloat()
        val sy = crop.height.toFloat() / detH.toFloat()
        val queue = ArrayDeque<Int>(256)

        for (y in 0 until detH) {
            for (x in 0 until detW) {
                val idx = y * detW + x
                if (visited[idx] || probMap[y][x] < threshold) continue
                var minX = x; var maxX = x
                var minY = y; var maxY = y
                var count = 0
                var probSum = 0f

                queue.clear()
                queue.add(idx)
                visited[idx] = true

                while (queue.isNotEmpty()) {
                    val cur = queue.removeFirst()
                    val cy = cur / detW
                    val cx = cur - cy * detW
                    count++
                    probSum += probMap[cy][cx]
                    if (cx < minX) minX = cx
                    if (cx > maxX) maxX = cx
                    if (cy < minY) minY = cy
                    if (cy > maxY) maxY = cy

                    // 4-neighbors
                    if (cx > 0 && !visited[cur - 1] && probMap[cy][cx - 1] >= threshold) {
                        visited[cur - 1] = true; queue.add(cur - 1)
                    }
                    if (cx + 1 < detW && !visited[cur + 1] && probMap[cy][cx + 1] >= threshold) {
                        visited[cur + 1] = true; queue.add(cur + 1)
                    }
                    if (cy > 0 && !visited[cur - detW] && probMap[cy - 1][cx] >= threshold) {
                        visited[cur - detW] = true; queue.add(cur - detW)
                    }
                    if (cy + 1 < detH && !visited[cur + detW] && probMap[cy + 1][cx] >= threshold) {
                        visited[cur + detW] = true; queue.add(cur + detW)
                    }
                }

                val bw = maxX - minX + 1
                val bh = maxY - minY + 1
                if (count < 10 || probSum / count < 0.45f) continue
                if (bw < 3 || bh < 3) continue

                // DBNet shrink unclip approximation: give generous horizontal margin so trailing kana/punctuation never clip
                val minSide = min(bw, bh).toFloat()
                val padX = max(5f, minSide * (if (expectVertical) 0.42f else 0.50f))
                val padY = max(4f, minSide * 0.40f)
                val r = RectF(
                    ((minX - padX) * sx).coerceIn(0f, crop.width.toFloat()),
                    ((minY - padY) * sy).coerceIn(0f, crop.height.toFloat()),
                    ((maxX + 1 + padX) * sx).coerceIn(0f, crop.width.toFloat()),
                    ((maxY + 1 + padY) * sy).coerceIn(0f, crop.height.toFloat())
                )
                if (r.width() >= 8f && r.height() >= 8f) {
                    boxes.add(r)
                }
            }
        }
        return boxes
    }

    private fun recognizeLine(lineBmp: Bitmap, lang: Lang): Pair<String, Float> {
        val (sess, dict) = getRecForLang(lang)
        val targetH = 48
        val aspect = (lineBmp.width.toFloat() / lineBmp.height.coerceAtLeast(1)).coerceIn(0.5f, 40f)
        val targetW = (targetH * aspect).roundToInt().coerceIn(32, 1600)

        val resized = Bitmap.createScaledBitmap(lineBmp, targetW, targetH, true)
        val pixels = IntArray(targetW * targetH)
        resized.getPixels(pixels, 0, targetW, 0, 0, targetW, targetH)
        if (resized !== lineBmp) resized.recycle()

        // PaddleOCR rec normalization: (pixel / 255 - 0.5) / 0.5
        val plane = targetW * targetH
        val chw = FloatArray(3 * plane)
        val scale = 2f / 255f
        for (i in 0 until plane) {
            val c = pixels[i]
            chw[i] = Color.red(c) * scale - 1f
            chw[plane + i] = Color.green(c) * scale - 1f
            chw[2 * plane + i] = Color.blue(c) * scale - 1f
        }

        val inputName = sess.inputNames.firstOrNull() ?: "x"
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, targetH.toLong(), targetW.toLong()))
        return try {
            sess.run(mapOf(inputName to tensor)).use { res ->
                val logits = (res.get(0).value as Array<Array<FloatArray>>)[0]
                ctcDecode(logits, dict)
            }
        } finally {
            tensor.close()
        }
    }

    private fun ctcDecode(logits: Array<FloatArray>, dict: List<String>): Pair<String, Float> {
        val sb = StringBuilder()
        var lastIdx = 0
        var confSum = 0f
        var charCount = 0

        for (step in logits.indices) {
            val row = logits[step]
            var bestIdx = 0
            var bestVal = row[0]
            for (c in 1 until row.size) {
                if (row[c] > bestVal) {
                    bestVal = row[c]
                    bestIdx = c
                }
            }
            if (bestIdx != 0 && bestIdx != lastIdx) {
                // Fast single-pass confidence check: skip full softmax when logits are already probabilities
                val prob = if (bestVal in 0f..1f) {
                    var sum = 0f
                    for (v in row) {
                        if (v < -0.01f) {
                            sum = -1f
                            break
                        }
                        sum += v
                        if (sum > 1.03f) {
                            sum = -1f
                            break
                        }
                    }
                    if (sum in 0.98f..1.02f) {
                        bestVal
                    } else {
                        var denom = 0.0
                        for (v in row) denom += exp((v - bestVal).toDouble().coerceAtLeast(-20.0))
                        (1.0 / denom).toFloat()
                    }
                } else {
                    var denom = 0.0
                    for (v in row) denom += exp((v - bestVal).toDouble().coerceAtLeast(-20.0))
                    (1.0 / denom).toFloat()
                }
                val charIdx = bestIdx - 1
                val ch = when {
                    charIdx in dict.indices -> dict[charIdx]
                    charIdx == dict.size -> " "
                    else -> ""
                }
                if (ch.isNotEmpty()) {
                    sb.append(ch)
                    confSum += prob
                    charCount++
                }
            }
            lastIdx = bestIdx
        }

        val avgConf = if (charCount > 0) confSum / charCount else 0f
        return sb.toString() to avgConf
    }

    private fun defaultOpts(): OrtSession.SessionOptions = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }

    private fun copyAssetIfNeeded(assetPath: String, dest: File): File {
        if (dest.exists() && dest.length() > 100) return dest
        dest.parentFile?.mkdirs()
        context.assets.open(assetPath).use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        }
        return dest
    }

    @Synchronized
    fun close() {
        detSession?.close()
        detSession = null
        mangaDetSession?.close()
        mangaDetSession = null
        recSessions.values.forEach { it.first.close() }
        recSessions.clear()
        recFilePaths.clear()
    }

    companion object {
        private const val TAG = "PpOcrEngine"
    }
}
