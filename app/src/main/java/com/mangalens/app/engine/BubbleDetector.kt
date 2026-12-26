package com.mangalens.app.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.util.Log
import com.mangalens.app.core.DetectedRegion
import com.mangalens.app.core.RegionKind
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Wraps ogkalu/comic-text-and-bubble-detector (RT-DETR-v2 INT8 ONNX, ~10.6 MB).
 * Inputs:
 *   images: [1, 3, 640, 640] float32 in [0, 1] (do_rescale=true, do_normalize=false)
 *   orig_target_sizes: [1, 2] int64 -> [width, height] (verified against ONNX graph)
 * Outputs:
 *   labels: [1, 300] int64 (0=bubble, 1=text_bubble, 2=text_free)
 *   boxes:  [1, 300, 4] float32 (x1, y1, x2, y2 in original pixel coords)
 *   scores: [1, 300] float32
 */
class BubbleDetector(
    private val context: Context,
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
) {
    private var session: OrtSession? = null
    private val inputSize = 640

    @Volatile
    var origSizeIsWidthFirst: Boolean = true

    @Synchronized
    fun ensureLoaded() {
        if (session != null) return
        val modelFile = copyAssetIfNeeded(
            "ocr/det/detector-v4-s_int8.onnx",
            File(context.filesDir, "builtin_models/detector-v4-s_int8.onnx")
        )
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        session = env.createSession(modelFile.absolutePath, opts)
        Log.i(TAG, "BubbleDetector loaded: ${modelFile.length()} bytes")
    }

    fun detect(
        bitmap: Bitmap,
        scoreThresholdBubble: Float = 0.35f,
        scoreThresholdText: Float = 0.32f
    ): List<DetectedRegion> {
        ensureLoaded()
        val sess = session ?: return emptyList()

        val origW = bitmap.width
        val origH = bitmap.height
        val resized = Bitmap.createScaledBitmap(bitmap, inputSize, inputSize, true)

        val pixels = IntArray(inputSize * inputSize)
        resized.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
        if (resized !== bitmap) resized.recycle()

        val planeSize = inputSize * inputSize
        val chw = FloatArray(3 * planeSize)
        val inv255 = 1f / 255f
        for (i in 0 until planeSize) {
            val c = pixels[i]
            chw[i] = Color.red(c) * inv255
            chw[planeSize + i] = Color.green(c) * inv255
            chw[2 * planeSize + i] = Color.blue(c) * inv255
        }

        val sizeArr = if (origSizeIsWidthFirst) {
            longArrayOf(origW.toLong(), origH.toLong())
        } else {
            longArrayOf(origH.toLong(), origW.toLong())
        }

        val imgTensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(chw),
            longArrayOf(1, 3, inputSize.toLong(), inputSize.toLong())
        )
        val sizeTensor = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(sizeArr),
            longArrayOf(1, 2)
        )

        val results = mutableListOf<DetectedRegion>()
        try {
            val inputs = mapOf(
                "images" to imgTensor,
                "orig_target_sizes" to sizeTensor
            )
            sess.run(inputs).use { out ->
                val labels = (out.get("labels").get().value as Array<LongArray>)[0]
                val scores = (out.get("scores").get().value as Array<FloatArray>)[0]
                val boxes = (out.get("boxes").get().value as Array<Array<FloatArray>>)[0]

                for (i in scores.indices) {
                    val s = scores[i]
                    val kind = when (labels[i].toInt()) {
                        0 -> RegionKind.BUBBLE
                        1 -> RegionKind.TEXT_BUBBLE
                        2 -> RegionKind.TEXT_FREE
                        else -> continue
                    }
                    val thr = if (kind == RegionKind.BUBBLE) scoreThresholdBubble else scoreThresholdText
                    if (s < thr) continue

                    val b = boxes[i]
                    val rect = RectF(
                        b[0].coerceIn(0f, origW.toFloat()),
                        b[1].coerceIn(0f, origH.toFloat()),
                        b[2].coerceIn(0f, origW.toFloat()),
                        b[3].coerceIn(0f, origH.toFloat())
                    )
                    if (rect.width() < 12f || rect.height() < 12f) continue
                    results.add(DetectedRegion(kind = kind, box = rect, score = s))
                }
            }
        } finally {
            imgTensor.close()
            sizeTensor.close()
        }

        Log.d(TAG, "Detected ${results.size} raw regions on ${origW}x${origH}")
        return results
    }

    @Synchronized
    fun close() {
        session?.close()
        session = null
    }

    private fun copyAssetIfNeeded(assetPath: String, dest: File): File {
        if (dest.exists() && dest.length() > 1024) return dest
        dest.parentFile?.mkdirs()
        context.assets.open(assetPath).use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        }
        return dest
    }

    companion object {
        private const val TAG = "BubbleDetector"
    }
}
