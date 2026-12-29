package com.mangalens.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.mangalens.app.core.BgSample
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class BubbleMaskResult(
    val maskRect: RectF,
    val innerTextRect: RectF,
    val maskBitmap: Bitmap?,
    /** 12 vertical bands × [leftFrac, rightFrac] normalized to maskRect (0f..1f). */
    val shapeProfile: FloatArray? = null
)

/**
 * Pixel-level comic bubble interior detector & masker.
 * Replaces naive inscribed ovals (which clip corner text and shift toward bubble tails) with:
 * 1. Flood-fill from bg-matching pixels inside textBox, strictly bounded by the comic's dark outline strokes
 * 2. Hole filling so original Japanese/Korean/English strokes trapped inside are completely erased
 * 3. Slight erosion so crisp original bubble outlines, clouds, spikes & tails stay untouched
 * 4. Tail-stripped interior centroid / inscribed safe text rectangle for authentic typesetting
 */
object BubbleMasker {

    fun compute(
        src: Bitmap,
        textBox: RectF,
        bubbleBox: RectF?,
        bgSample: BgSample,
        isFreeText: Boolean
    ): BubbleMaskResult {
        if (isFreeText || !bgSample.isSolidClean) {
            return tightFallback(src, textBox, bubbleBox, isSolid = false)
        }
        return runCatching {
            computeSolidBubbleMask(src, textBox, bubbleBox, bgSample)
        }.getOrElse {
            tightFallback(src, textBox, bubbleBox, isSolid = true)
        }
    }

    private fun computeSolidBubbleMask(
        src: Bitmap,
        textBox: RectF,
        bubbleBox: RectF?,
        bgSample: BgSample
    ): BubbleMaskResult {
        val imgW = src.width
        val imgH = src.height
        val padT = max(10f, min(textBox.width(), textBox.height()) * 0.14f)
        val rawPatch = if (bubbleBox != null) {
            RectF(
                min(bubbleBox.left, textBox.left - 4f) - 2f,
                min(bubbleBox.top, textBox.top - 4f) - 2f,
                max(bubbleBox.right, textBox.right + 4f) + 2f,
                max(bubbleBox.bottom, textBox.bottom + 4f) + 2f
            )
        } else {
            RectF(
                textBox.left - padT * 1.8f,
                textBox.top - padT * 1.8f,
                textBox.right + padT * 1.8f,
                textBox.bottom + padT * 1.8f
            )
        }

        val pLeft = rawPatch.left.roundToInt().coerceIn(0, (imgW - 2).coerceAtLeast(0))
        val pTop = rawPatch.top.roundToInt().coerceIn(0, (imgH - 2).coerceAtLeast(0))
        val pRight = rawPatch.right.roundToInt().coerceIn((pLeft + 2).coerceAtMost(imgW), imgW)
        val pBottom = rawPatch.bottom.roundToInt().coerceIn((pTop + 2).coerceAtMost(imgH), imgH)
        val fullW = pRight - pLeft
        val fullH = pBottom - pTop
        if (fullW < 12 || fullH < 12) {
            return tightFallback(src, textBox, bubbleBox, isSolid = true)
        }

        // Downsample patch for fast (<1.5ms) BFS while keeping silky anti-aliased scaling
        val maxSide = 160f
        val scale = min(1f, maxSide / max(fullW, fullH).toFloat())
        val pw = max(12, (fullW * scale).roundToInt())
        val ph = max(12, (fullH * scale).roundToInt())

        val crop = Bitmap.createBitmap(src, pLeft, pTop, fullW, fullH)
        val work = if (pw != fullW || ph != fullH) {
            Bitmap.createScaledBitmap(crop, pw, ph, true).also { crop.recycle() }
        } else crop

        val pixels = IntArray(pw * ph)
        work.getPixels(pixels, 0, pw, 0, 0, pw, ph)
        work.recycle()

        val mr = Color.red(bgSample.color)
        val mg = Color.green(bgSample.color)
        val mb = Color.blue(bgSample.color)
        val bgThr = if (bgSample.luminance > 140f) 46f else 42f
        val bgThrSq = bgThr * bgThr

        val isBg = BooleanArray(pw * ph)
        for (i in pixels.indices) {
            val c = pixels[i]
            val dr = Color.red(c) - mr
            val dg = Color.green(c) - mg
            val db = Color.blue(c) - mb
            val distSq = (dr * dr + dg * dg + db * db) / 3f
            isBg[i] = distSq <= bgThrSq
        }

        // Map textBox into patch coords
        val sx = pw.toFloat() / fullW
        val sy = ph.toFloat() / fullH
        val tx0 = ((textBox.left - pLeft) * sx).roundToInt().coerceIn(0, pw - 1)
        val ty0 = ((textBox.top - pTop) * sy).roundToInt().coerceIn(0, ph - 1)
        val tx1 = ((textBox.right - pLeft) * sx).roundToInt().coerceIn(tx0, pw - 1)
        val ty1 = ((textBox.bottom - pTop) * sy).roundToInt().coerceIn(ty0, ph - 1)

        // Seed flood-fill from bg-matching pixels inside/along textBox
        val interior = BooleanArray(pw * ph)
        val queue = ArrayDeque<Int>(pw * 4)
        var seedCount = 0
        for (y in ty0..ty1) {
            val row = y * pw
            for (x in tx0..tx1) {
                val idx = row + x
                if (isBg[idx] && !interior[idx]) {
                    interior[idx] = true
                    queue.addLast(idx)
                    seedCount++
                }
            }
        }

        if (seedCount < 6) {
            return tightFallback(src, textBox, bubbleBox, isSolid = true)
        }

        // BFS through contiguous bubble fill pixels, stopping at dark/colored bubble outline strokes
        while (queue.isNotEmpty()) {
            val idx = queue.removeFirst()
            val x = idx % pw
            val y = idx / pw
            if (x > 0 && isBg[idx - 1] && !interior[idx - 1]) {
                interior[idx - 1] = true; queue.addLast(idx - 1)
            }
            if (x + 1 < pw && isBg[idx + 1] && !interior[idx + 1]) {
                interior[idx + 1] = true; queue.addLast(idx + 1)
            }
            if (y > 0 && isBg[idx - pw] && !interior[idx - pw]) {
                interior[idx - pw] = true; queue.addLast(idx - pw)
            }
            if (y + 1 < ph && isBg[idx + pw] && !interior[idx + pw]) {
                interior[idx + pw] = true; queue.addLast(idx + pw)
            }
        }

        // Check if BFS leaked wildly to the outer borders (broken outline / white-on-white panel)
        var borderHits = 0
        for (x in 0 until pw) {
            if (interior[x]) borderHits++
            if (interior[(ph - 1) * pw + x]) borderHits++
        }
        for (y in 0 until ph) {
            if (interior[y * pw]) borderHits++
            if (interior[y * pw + pw - 1]) borderHits++
        }
        val leaked = borderHits > (pw + ph) * 0.65f
        if (leaked) {
            // Outline is open or matches page bg -> tighten strictly around actual glyph ink + small margin
            return tightGlyphRectMask(pixels, pw, ph, pLeft, pTop, fullW, fullH, tx0, ty0, tx1, ty1, isBg)
        }

        // Fill enclosed holes (all original text glyphs / furigana trapped inside bubble outline!)
        val exterior = BooleanArray(pw * ph)
        val eq = ArrayDeque<Int>(pw * 4)
        fun pushExt(x: Int, y: Int) {
            val i = y * pw + x
            if (!interior[i] && !exterior[i]) {
                exterior[i] = true
                eq.addLast(i)
            }
        }
        for (x in 0 until pw) { pushExt(x, 0); pushExt(x, ph - 1) }
        for (y in 0 until ph) { pushExt(0, y); pushExt(pw - 1, y) }
        while (eq.isNotEmpty()) {
            val idx = eq.removeFirst()
            val x = idx % pw
            val y = idx / pw
            if (x > 0 && !interior[idx - 1] && !exterior[idx - 1]) { exterior[idx - 1] = true; eq.addLast(idx - 1) }
            if (x + 1 < pw && !interior[idx + 1] && !exterior[idx + 1]) { exterior[idx + 1] = true; eq.addLast(idx + 1) }
            if (y > 0 && !interior[idx - pw] && !exterior[idx - pw]) { exterior[idx - pw] = true; eq.addLast(idx - pw) }
            if (y + 1 < ph && !interior[idx + pw] && !exterior[idx + pw]) { exterior[idx + pw] = true; eq.addLast(idx + pw) }
        }

        // Filled bubble interior = everything not reachable from patch exterior
        val filled = BooleanArray(pw * ph) { !exterior[it] }

        // Erode by 1 patch pixel so we NEVER paint over the crisp original black bubble outline
        val eroded = BooleanArray(pw * ph)
        var filledCount = 0
        for (y in 1 until ph - 1) {
            val row = y * pw
            for (x in 1 until pw - 1) {
                val i = row + x
                if (filled[i] && filled[i - 1] && filled[i + 1] && filled[i - pw] && filled[i + pw]) {
                    eroded[i] = true
                    filledCount++
                }
            }
        }

        // Ensure original glyph strokes strictly inside textBox are covered even if one letter kissed the wall
        val minCoverX = (tx0 + 1).coerceIn(1, pw - 2)
        val maxCoverX = (tx1 - 1).coerceIn(minCoverX, pw - 2)
        val minCoverY = (ty0 + 1).coerceIn(1, ph - 2)
        val maxCoverY = (ty1 - 1).coerceIn(minCoverY, ph - 2)
        for (y in minCoverY..maxCoverY) {
            val row = y * pw
            for (x in minCoverX..maxCoverX) {
                val i = row + x
                if (!eroded[i] && !isBg[i] && (filled[i - 1] || filled[i + 1] || filled[i - pw] || filled[i + pw])) {
                    eroded[i] = true
                    filledCount++
                }
            }
        }

        if (filledCount < 16) {
            return tightFallback(src, textBox, bubbleBox, isSolid = true)
        }

        // Find tight bounding box of eroded mask AND tail-stripped inscribed inner text rect (vertical + horizontal tails)
        var minX = pw; var minY = ph; var maxX = 0; var maxY = 0
        val rowWidths = IntArray(ph)
        val rowMinX = IntArray(ph) { pw }
        val rowMaxX = IntArray(ph) { -1 }
        val colHeights = IntArray(pw)
        val colMinY = IntArray(pw) { ph }
        val colMaxY = IntArray(pw) { -1 }
        for (y in 0 until ph) {
            val row = y * pw
            var wRow = 0
            for (x in 0 until pw) {
                if (eroded[row + x]) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    if (x < rowMinX[y]) rowMinX[y] = x
                    if (x > rowMaxX[y]) rowMaxX[y] = x
                    if (y < colMinY[x]) colMinY[x] = y
                    if (y > colMaxY[x]) colMaxY[x] = y
                    colHeights[x]++
                    wRow++
                }
            }
            rowWidths[y] = wRow
        }

        val maxRowW = rowWidths.maxOrNull() ?: 0
        val maxColH = colHeights.maxOrNull() ?: 0
        // Tail stripping in BOTH axes: handles tails pointing up, down, left, or right
        val rowBodyThr = max(6, (maxRowW * 0.55f).roundToInt())
        val colBodyThr = max(6, (maxColH * 0.55f).roundToInt())
        var bodyTop = -1
        var bodyBot = -1
        for (y in minY..maxY) {
            if (rowWidths[y] >= rowBodyThr) {
                if (bodyTop < 0) bodyTop = y
                bodyBot = y
            }
        }
        if (bodyTop < 0 || bodyBot - bodyTop < 4) {
            bodyTop = minY; bodyBot = maxY
        }
        var bodyLeft = -1
        var bodyRight = -1
        for (x in minX..maxX) {
            if (colHeights[x] >= colBodyThr) {
                if (bodyLeft < 0) bodyLeft = x
                bodyRight = x
            }
        }
        if (bodyLeft < 0 || bodyRight - bodyLeft < 4) {
            bodyLeft = minX; bodyRight = maxX
        }

        // Take safe inner span using tail-stripped body rows & columns
        val spanTop = (bodyTop + (bodyBot - bodyTop) * 0.14f).roundToInt().coerceIn(minY, maxY)
        val spanBot = (bodyBot - (bodyBot - bodyTop) * 0.14f).roundToInt().coerceIn(spanTop, maxY)
        var innerL = bodyLeft
        var innerR = bodyRight
        for (y in spanTop..spanBot) {
            if (rowWidths[y] >= rowBodyThr * 0.85f) {
                innerL = max(innerL, rowMinX[y])
                innerR = min(innerR, rowMaxX[y])
            }
        }
        if (innerR - innerL < (bodyRight - bodyLeft) * 0.45f) {
            val midY = (bodyTop + bodyBot) / 2
            val wMid = max(4, ((bodyRight - bodyLeft) * 0.78f).roundToInt())
            val cx = if (rowMinX[midY] <= rowMaxX[midY]) (rowMinX[midY] + rowMaxX[midY]) / 2 else (bodyLeft + bodyRight) / 2
            innerL = (cx - wMid / 2).coerceIn(bodyLeft, bodyRight)
            innerR = (cx + wMid / 2).coerceIn(innerL + 2, bodyRight)
        }

        // Build clean tight ALPHA_8 mask bitmap covering only [minX..maxX, minY..maxY]
        val bw = (maxX - minX + 1).coerceAtLeast(1)
        val bh = (maxY - minY + 1).coerceAtLeast(1)
        val maskBmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8)
        val alphaPixels = ByteArray(bw * bh)
        for (y in 0 until bh) {
            val srcRow = (minY + y) * pw
            val dstRow = y * bw
            for (x in 0 until bw) {
                alphaPixels[dstRow + x] = if (eroded[srcRow + minX + x]) 255.toByte() else 0
            }
        }
        val buf = java.nio.ByteBuffer.wrap(alphaPixels)
        maskBmp.copyPixelsFromBuffer(buf)

        // Compute 12-band horizontal contour profile (normalized 0..1 inside maskRect) for oval/shape-fitted text
        val bands = SHAPE_PROFILE_BANDS
        val shapeProfile = FloatArray(bands * 2)
        val bandInset = 0.04f
        for (b in 0 until bands) {
            val y0 = minY + (b * bh) / bands
            val y1 = minY + (((b + 1) * bh) / bands).coerceAtLeast(b * bh / bands + 1).coerceAtMost(bh)
            var bMinX = bw
            var bMaxX = -1
            for (y in y0 until y1) {
                val rMin = rowMinX[y]
                val rMax = rowMaxX[y]
                if (rMin <= rMax) {
                    bMinX = min(bMinX, (rMin - minX).coerceIn(0, bw - 1))
                    bMaxX = max(bMaxX, (rMax - minX).coerceIn(0, bw - 1))
                }
            }
            if (bMinX <= bMaxX) {
                val lf = (bMinX.toFloat() / bw).coerceIn(0f, 1f)
                val rf = ((bMaxX + 1).toFloat() / bw).coerceIn(lf, 1f)
                val pad = (rf - lf) * bandInset
                shapeProfile[b * 2] = (lf + pad).coerceIn(0f, 0.95f)
                shapeProfile[b * 2 + 1] = (rf - pad).coerceIn(shapeProfile[b * 2] + 0.05f, 1f)
            } else {
                shapeProfile[b * 2] = 0.15f
                shapeProfile[b * 2 + 1] = 0.85f
            }
        }

        // Slight edge feathering via paint isn't needed on bilinear-scaled ALPHA_8,
        // but a 1px soft blur at patch scale eliminates stair-stepping on diagonal ovals!
        val smoothMask = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8)
        val canvas = Canvas(smoothMask)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            color = Color.WHITE
            maskFilter = android.graphics.BlurMaskFilter(0.9f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(maskBmp, 0f, 0f, p)
        // Re-stamp hard interior on top so text never bleeds through feathered pixels
        p.maskFilter = null
        canvas.drawBitmap(maskBmp, 0f, 0f, p)
        maskBmp.recycle()

        val invX = fullW.toFloat() / pw
        val invY = fullH.toFloat() / ph
        val maskRect = RectF(
            pLeft + minX * invX,
            pTop + minY * invY,
            pLeft + (maxX + 1) * invX,
            pTop + (maxY + 1) * invY
        )

        val safeInsetX = ((innerR - innerL) * 0.05f).coerceAtLeast(1f)
        val safeInsetY = ((bodyBot - bodyTop) * 0.06f).coerceAtLeast(1f)
        val bodyInnerRect = RectF(
            pLeft + (innerL + safeInsetX) * invX,
            pTop + (bodyTop + safeInsetY) * invY,
            pLeft + (innerR + 1 - safeInsetX) * invX,
            pTop + (bodyBot + 1 - safeInsetY) * invY
        )

        // Anchor to original textBox when mask is oversized (giant balloon / merged double bubble)
        // so translated text stays right where the artist originally lettered it!
        val textArea = max(1f, textBox.width() * textBox.height())
        val maskArea = max(1f, maskRect.width() * maskRect.height())
        val finalInner = when {
            maskArea > textArea * 3.6f -> {
                val expandX = max(8f, textBox.width() * 0.22f)
                val expandY = max(8f, textBox.height() * 0.18f)
                RectF(
                    max(maskRect.left + 4f, textBox.left - expandX),
                    max(maskRect.top + 4f, textBox.top - expandY),
                    min(maskRect.right - 4f, textBox.right + expandX),
                    min(maskRect.bottom - 4f, textBox.bottom + expandY)
                )
            }
            bodyInnerRect.width() < textBox.width() * 0.55f || bodyInnerRect.height() < textBox.height() * 0.55f -> {
                RectF(
                    max(maskRect.left + 4f, textBox.left),
                    max(maskRect.top + 4f, textBox.top),
                    min(maskRect.right - 4f, textBox.right),
                    min(maskRect.bottom - 4f, textBox.bottom)
                )
            }
            else -> bodyInnerRect
        }

        return BubbleMaskResult(
            maskRect = maskRect,
            innerTextRect = finalInner,
            maskBitmap = smoothMask,
            shapeProfile = shapeProfile
        )
    }

    /**
     * When a bubble has an open/missing outline or sits on the exact same color as the panel background,
     * detect the tight ink pixel bounding box inside textBox so we cover ONLY the actual letters cleanly.
     */
    private fun tightGlyphRectMask(
        pixels: IntArray,
        pw: Int,
        ph: Int,
        pLeft: Int,
        pTop: Int,
        fullW: Int,
        fullH: Int,
        tx0: Int,
        ty0: Int,
        tx1: Int,
        ty1: Int,
        isBg: BooleanArray
    ): BubbleMaskResult {
        var minX = pw; var minY = ph; var maxX = 0; var maxY = 0
        var inkCount = 0
        for (y in ty0..ty1) {
            val row = y * pw
            for (x in tx0..tx1) {
                if (!isBg[row + x]) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    inkCount++
                }
            }
        }
        val invX = fullW.toFloat() / pw
        val invY = fullH.toFloat() / ph
        val base = if (inkCount >= 8) {
            val pad = max(2f, min(maxX - minX, maxY - minY) * 0.08f)
            RectF(
                pLeft + (minX - pad) * invX,
                pTop + (minY - pad) * invY,
                pLeft + (maxX + 1 + pad) * invX,
                pTop + (maxY + 1 + pad) * invY
            )
        } else {
            RectF(
                pLeft + tx0 * invX - 4f,
                pTop + ty0 * invY - 4f,
                pLeft + (tx1 + 1) * invX + 4f,
                pTop + (ty1 + 1) * invY + 4f
            )
        }
        val insetX = base.width() * 0.05f
        val insetY = base.height() * 0.05f
        return BubbleMaskResult(
            maskRect = base,
            innerTextRect = RectF(base.left + insetX, base.top + insetY, base.right - insetX, base.bottom - insetY),
            maskBitmap = null
        )
    }

    private fun tightFallback(
        src: Bitmap,
        textBox: RectF,
        bubbleBox: RectF?,
        isSolid: Boolean
    ): BubbleMaskResult {
        val padX = if (isSolid) max(6f, textBox.width() * 0.07f) else max(8f, textBox.width() * 0.09f)
        val padY = if (isSolid) max(6f, textBox.height() * 0.08f) else max(7f, textBox.height() * 0.09f)
        val raw = RectF(
            (textBox.left - padX).coerceAtLeast(0f),
            (textBox.top - padY).coerceAtLeast(0f),
            (textBox.right + padX).coerceAtMost(src.width.toFloat()),
            (textBox.bottom + padY).coerceAtMost(src.height.toFloat())
        )
        val clamped = if (bubbleBox != null) {
            val ins = min(bubbleBox.width(), bubbleBox.height()) * 0.06f
            RectF(
                max(bubbleBox.left + ins, raw.left),
                max(bubbleBox.top + ins, raw.top),
                min(bubbleBox.right - ins, raw.right),
                min(bubbleBox.bottom - ins, raw.bottom)
            )
        } else raw
        val iX = clamped.width() * 0.06f
        val iY = clamped.height() * 0.06f
        return BubbleMaskResult(
            maskRect = clamped,
            innerTextRect = RectF(clamped.left + iX, clamped.top + iY, clamped.right - iX, clamped.bottom - iY),
            maskBitmap = null
        )
    }

    private const val SHAPE_PROFILE_BANDS = 12
}
