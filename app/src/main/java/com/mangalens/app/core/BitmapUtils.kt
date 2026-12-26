package com.mangalens.app.core

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.media.Image
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object BitmapUtils {

    fun cropSafe(src: Bitmap, rect: RectF, paddingPx: Int = 0): Bitmap? {
        val left = (rect.left.toInt() - paddingPx).coerceIn(0, src.width - 1)
        val top = (rect.top.toInt() - paddingPx).coerceIn(0, src.height - 1)
        val right = (rect.right.toInt() + paddingPx).coerceIn(left + 1, src.width)
        val bottom = (rect.bottom.toInt() + paddingPx).coerceIn(top + 1, src.height)
        val w = right - left
        val h = bottom - top
        if (w < 4 || h < 4) return null
        return runCatching { Bitmap.createBitmap(src, left, top, w, h) }.getOrNull()
    }

    fun rotateCounterClockwise90(src: Bitmap): Bitmap {
        val m = Matrix().apply { postRotate(-90f) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    /**
     * Sample background color from the ring around textBox (constrained inside bubbleBox if available)
     * so we match speech bubble fill color without getting polluted by black glyphs in the center.
     */
    fun sampleBackground(src: Bitmap, textBox: RectF, bubbleBox: RectF?): BgSample {
        val outer = if (bubbleBox != null) {
            RectF(
                max(bubbleBox.left + 3f, textBox.left - 14f),
                max(bubbleBox.top + 3f, textBox.top - 14f),
                min(bubbleBox.right - 3f, textBox.right + 14f),
                min(bubbleBox.bottom - 3f, textBox.bottom + 14f)
            )
        } else {
            RectF(
                max(0f, textBox.left - 8f),
                max(0f, textBox.top - 8f),
                min(src.width - 1f, textBox.right + 8f),
                min(src.height - 1f, textBox.bottom + 8f)
            )
        }

        val left = outer.left.toInt().coerceIn(0, src.width - 1)
        val top = outer.top.toInt().coerceIn(0, src.height - 1)
        val right = outer.right.toInt().coerceIn(left + 1, src.width - 1)
        val bottom = outer.bottom.toInt().coerceIn(top + 1, src.height - 1)

        val rs = ArrayList<Int>(64)
        val gs = ArrayList<Int>(64)
        val bs = ArrayList<Int>(64)

        val stepX = max(1, (right - left) / 14)
        val stepY = max(1, (bottom - top) / 14)

        fun record(x: Int, y: Int) {
            val c = src.getPixel(x.coerceIn(0, src.width - 1), y.coerceIn(0, src.height - 1))
            rs.add(Color.red(c))
            gs.add(Color.green(c))
            bs.add(Color.blue(c))
        }

        for (x in left..right step stepX) {
            record(x, top)
            record(x, bottom)
        }
        for (y in top..bottom step stepY) {
            record(left, y)
            record(right, y)
        }

        if (rs.isEmpty()) {
            return BgSample(Color.WHITE, 255f, 0f, true)
        }

        // Build trimmed color distribution (exclude outlier dark/ink strokes if majority is light bubble)
        val lums = IntArray(rs.size) { i -> (rs[i] * 30 + gs[i] * 59 + bs[i] * 11) / 100 }
        val sortedLums = lums.sorted()
        val p70 = sortedLums[(sortedLums.size * 0.70f).toInt().coerceIn(0, sortedLums.lastIndex)]
        val p30 = sortedLums[(sortedLums.size * 0.30f).toInt().coerceIn(0, sortedLums.lastIndex)]
        val keepLight = p70 > 180
        val fr = ArrayList<Int>(rs.size)
        val fg = ArrayList<Int>(gs.size)
        val fb = ArrayList<Int>(bs.size)
        for (i in rs.indices) {
            if (keepLight && lums[i] < 160) continue
            if (!keepLight && p30 < 80 && lums[i] > 120) continue
            fr.add(rs[i]); fg.add(gs[i]); fb.add(bs[i])
        }
        val cr = if (fr.size >= 4) fr else rs
        val cg = if (fg.size >= 4) fg else gs
        val cb = if (fb.size >= 4) fb else bs

        cr.sort(); cg.sort(); cb.sort()
        val mid = cr.size / 2
        val mr = cr[mid]
        val mg = cg[mid]
        val mb = cb[mid]

        var sumSq = 0.0
        for (i in cr.indices) {
            val dr = cr[i] - mr
            val dg = cg[i] - mg
            val db = cb[i] - mb
            sumSq += (dr * dr + dg * dg + db * db) / 3.0
        }
        val std = sqrt(sumSq / cr.size).toFloat()
        val lum = 0.299f * mr + 0.587f * mg + 0.114f * mb
        val solid = std < 32f

        return BgSample(
            color = Color.rgb(mr, mg, mb),
            luminance = lum,
            colorStdDev = std,
            isSolidClean = solid
        )
    }

    /**
     * Detect DRM/FLAG_SECURE blank black captures using a single fast scaled bitmap read.
     */
    fun isLikelyBlackSecureFrame(bmp: Bitmap): Boolean {
        val s = 24
        val scaled = Bitmap.createScaledBitmap(bmp, s, s, false)
        val pixels = IntArray(s * s)
        scaled.getPixels(pixels, 0, s, 0, 0, s, s)
        if (scaled !== bmp) scaled.recycle()
        var nonBlack = 0
        for (c in pixels) {
            val lum = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3
            if (lum > 10) nonBlack++
        }
        return nonBlack < (pixels.size * 0.01f)
    }

    /**
     * Zero-copy stride-sampled grayscale signature of the central comic area (15%..85% height)
     * directly from ImageReader's RGBA buffer, avoiding 18 MB full-frame Bitmap copies on every poll.
     */
    fun computeMidRegionLumaFromImage(image: Image, size: Int = 32): ByteArray {
        val plane = image.planes[0]
        val buf = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val w = image.width.coerceAtLeast(1)
        val h = image.height.coerceAtLeast(1)
        val top = (h * 0.15f).toInt().coerceIn(0, (h - 1).coerceAtLeast(0))
        val bandH = (h * 0.70f).toInt().coerceIn(1, h - top)
        val out = ByteArray(size * size)
        val cap = buf.capacity()
        for (gy in 0 until size) {
            val y = (top + (gy * bandH) / size).coerceIn(0, h - 1)
            val rowOff = y * rowStride
            for (gx in 0 until size) {
                val x = ((gx * w) / size).coerceIn(0, w - 1)
                val idx = rowOff + x * pixelStride
                if (idx + 2 < cap) {
                    val r = buf.get(idx).toInt() and 0xFF
                    val g = buf.get(idx + 1).toInt() and 0xFF
                    val b = buf.get(idx + 2).toInt() and 0xFF
                    out[gy * size + gx] = ((r * 30 + g * 59 + b * 11) / 100).toByte()
                }
            }
        }
        return out
    }

    /**
     * Lightweight grayscale signature of the central comic content area (15%..85% height)
     * so status bar clock ticks, bottom gesture bar, or transient status pills never cause false clears.
     */
    fun computeMidRegionLuma(bmp: Bitmap, size: Int = 32): ByteArray {
        val top = (bmp.height * 0.15f).toInt().coerceIn(0, (bmp.height - 8).coerceAtLeast(0))
        val h = (bmp.height * 0.70f).toInt().coerceIn(8, bmp.height - top)
        val mid = runCatching { Bitmap.createBitmap(bmp, 0, top, bmp.width, h) }.getOrNull() ?: bmp
        val out = computeThumbnailLuma(mid, size)
        if (mid !== bmp) mid.recycle()
        return out
    }

    /**
     * Lightweight 32x32 grayscale signature for scroll / page-turn detection and frame caching.
     */
    fun computeThumbnailLuma(bmp: Bitmap, size: Int = 32): ByteArray {
        val scaled = Bitmap.createScaledBitmap(bmp, size, size, false)
        val out = ByteArray(size * size)
        val pixels = IntArray(size * size)
        scaled.getPixels(pixels, 0, size, 0, 0, size, size)
        for (i in pixels.indices) {
            val p = pixels[i]
            out[i] = ((Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100).toByte()
        }
        if (scaled !== bmp) scaled.recycle()
        return out
    }

    fun meanAbsDiff(a: ByteArray, b: ByteArray): Float {
        if (a.size != b.size || a.isEmpty()) return 255f
        var sum = 0L
        for (i in a.indices) {
            sum += abs((a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF))
        }
        return sum.toFloat() / a.size
    }

    fun computeSimpleHash(bmp: Bitmap): Long {
        val luma = computeThumbnailLuma(bmp, 8)
        var sum = 0
        for (b in luma) sum += (b.toInt() and 0xFF)
        val avg = sum / luma.size
        var hash = 0L
        for (i in 0 until 64) {
            if ((luma[i].toInt() and 0xFF) >= avg) {
                hash = hash or (1L shl i)
            }
        }
        return hash
    }
}
