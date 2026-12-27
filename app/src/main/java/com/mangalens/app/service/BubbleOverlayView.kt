package com.mangalens.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import com.mangalens.app.core.FreeTextStyle
import com.mangalens.app.core.LayoutStyle
import com.mangalens.app.core.TranslatedBubble
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Pixel-fitted comic bubble overlay renderer.
 * - Uses BubbleMasker's exact eroded ALPHA_8 interior mask on solid speech bubbles so original
 *   black outlines, cloud bumps, spiky bursts & tails remain 100% crisp and untouched
 * - Centers lettering inside the tail-stripped interior rectangle (never skewed toward tails)
 * - Uses tight rounded frosted capsule or crisp outlined text on colorful/gradient free text
 * - Accounts for screen-origin offset if an OEM window manager shifts the overlay window
 */
@SuppressLint("ViewConstructor")
class BubbleOverlayView(
    context: Context,
    private val onBubbleLongPress: ((TranslatedBubble) -> Unit)? = null,
    private val onEmptyDoubleTap: (() -> Unit)? = null
) : View(context) {

    var bubbles: List<TranslatedBubble> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    var layoutStyle: LayoutStyle = LayoutStyle.AUTO
        set(value) {
            field = value
            invalidate()
        }

    var freeTextStyle: FreeTextStyle = FreeTextStyle.FROSTED_PILL
        set(value) {
            field = value
            invalidate()
        }

    var showBorderHint: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    /** True only when hosted in WindowManager fullscreen overlay so ROM origin offsets are corrected. */
    var isFullScreenOverlay: Boolean = false

    var sourceBitmapWidth: Int = 1
    var sourceBitmapHeight: Int = 1

    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val screenLoc = IntArray(2)

    private var lastTapMs = 0L
    private var lastDownBubble: TranslatedBubble? = null
    private val longPressRunnable = Runnable {
        lastDownBubble?.let { onBubbleLongPress?.invoke(it) }
    }

    private fun coordTransform(): Triple<Float, Float, Pair<Float, Float>> {
        val sx = width.toFloat() / sourceBitmapWidth.coerceAtLeast(1)
        val sy = height.toFloat() / sourceBitmapHeight.coerceAtLeast(1)
        if (!isFullScreenOverlay) return Triple(sx, sy, 0f to 0f)
        getLocationOnScreen(screenLoc)
        // If window manager inset the view below status bar / cutout, shift back to true screen coords
        val fullSx = if (absDiff(width, sourceBitmapWidth) <= 2) 1f else sx
        val fullSy = if (absDiff(height, sourceBitmapHeight) <= 2) 1f else sy
        return Triple(fullSx, fullSy, -screenLoc[0].toFloat() to -screenLoc[1].toFloat())
    }

    private fun absDiff(a: Int, b: Int): Int = if (a >= b) a - b else b - a

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bubbles.isEmpty() || width <= 0 || height <= 0) return

        val (sx, sy, offset) = coordTransform()
        val ox = offset.first
        val oy = offset.second

        for (bubble in bubbles) {
            val maskRect = mapRect(bubble.maskRect ?: fallbackMaskRect(bubble), sx, sy, ox, oy)
            val innerTextRect = mapRect(bubble.innerTextRect ?: fallbackInnerRect(bubble, maskRect, sx, sy, ox, oy), 1f, 1f, 0f, 0f).let {
                if (bubble.innerTextRect != null) mapRect(bubble.innerTextRect, sx, sy, ox, oy)
                else it
            }

            val isDarkBg = bubble.bgSample.luminance < 128f
            val useSolidMask = !bubble.isFreeText && bubble.bgSample.isSolidClean
            val useOutlineOnly = bubble.isFreeText && freeTextStyle == FreeTextStyle.OUTLINE_TEXT
            val exactMask = if (useSolidMask && bubble.maskBitmap != null && !bubble.maskBitmap.isRecycled) bubble.maskBitmap else null

            // Smooth continuous corner fallback when no pixel-contour mask exists
            val rx = if (bubble.isFreeText) {
                min(maskRect.width(), maskRect.height()) * 0.28f
            } else {
                min(maskRect.width(), maskRect.height()) * 0.24f
            }

            if (!useOutlineOnly) {
                if (exactMask != null) {
                    // Draw exact flood-filled & eroded speech bubble interior (ALPHA_8 tinted with sampled fill)
                    maskPaint.color = Color.argb(
                        255,
                        Color.red(bubble.bgSample.color),
                        Color.green(bubble.bgSample.color),
                        Color.blue(bubble.bgSample.color)
                    )
                    canvas.drawBitmap(exactMask, null, maskRect, maskPaint)
                } else if (useSolidMask) {
                    maskPaint.color = Color.argb(
                        255,
                        Color.red(bubble.bgSample.color),
                        Color.green(bubble.bgSample.color),
                        Color.blue(bubble.bgSample.color)
                    )
                    canvas.drawRoundRect(maskRect, rx, rx, maskPaint)
                } else {
                    // Colorful / gradient webtoon free text -> tight frosted capsule
                    maskPaint.color = if (isDarkBg) Color.argb(238, 18, 20, 24) else Color.argb(244, 252, 252, 250)
                    canvas.drawRoundRect(maskRect, rx, rx, maskPaint)
                    strokePaint.color = if (isDarkBg) Color.argb(85, 255, 255, 255) else Color.argb(65, 20, 22, 28)
                    strokePaint.strokeWidth = 1.6f
                    canvas.drawRoundRect(maskRect, rx, rx, strokePaint)
                }
            }

            if (showBorderHint) {
                strokePaint.color = Color.argb(190, 64, 156, 255)
                strokePaint.strokeWidth = 2f
                canvas.drawRect(maskRect, strokePaint)
                strokePaint.color = Color.argb(200, 48, 209, 88)
                strokePaint.strokeWidth = 1.8f
                canvas.drawRect(innerTextRect, strokePaint)
            }

            val fgColor = if (isDarkBg) Color.WHITE else Color.rgb(18, 20, 24)
            val outlineColor = if (useOutlineOnly) {
                if (isDarkBg) Color.argb(242, 12, 12, 14) else Color.argb(246, 255, 255, 255)
            } else 0

            val safeInner = clampRect(innerTextRect)
            if (safeInner.width() < 12f || safeInner.height() < 12f) continue

            val useVertical = shouldDrawVertical(bubble, safeInner)
            if (useVertical) {
                drawVerticalCjk(canvas, bubble.translatedText, safeInner, fgColor, outlineColor)
            } else {
                drawHorizontalFitted(canvas, bubble.translatedText, safeInner, fgColor, outlineColor)
            }

            // Subtle corner micro-dot marking bubbles upgraded to LLM refined tier
            if (bubble.tier == com.mangalens.app.core.TranslationTier.REFINED && !useOutlineOnly) {
                val dotR = (min(safeInner.width(), safeInner.height()) * 0.036f).coerceIn(3.5f, 5.5f)
                val dotCx = safeInner.right - dotR * 0.4f
                val dotCy = safeInner.top + dotR * 0.4f
                maskPaint.color = if (isDarkBg) Color.argb(215, 64, 156, 255) else Color.argb(205, 10, 102, 255)
                canvas.drawCircle(dotCx, dotCy, dotR, maskPaint)
            }
        }
    }

    private fun mapRect(r: RectF, sx: Float, sy: Float, ox: Float, oy: Float): RectF =
        RectF(r.left * sx + ox, r.top * sy + oy, r.right * sx + ox, r.bottom * sy + oy)

    private fun clampRect(r: RectF): RectF = RectF(
        r.left.coerceIn(2f, (width - 4).toFloat().coerceAtLeast(2f)),
        r.top.coerceIn(2f, (height - 4).toFloat().coerceAtLeast(2f)),
        r.right.coerceIn(min(r.left + 8f, width.toFloat()), width - 2f),
        r.bottom.coerceIn(min(r.top + 8f, height.toFloat()), height - 2f)
    )

    private fun fallbackMaskRect(bubble: TranslatedBubble): RectF {
        val tb = bubble.textBox
        val padX = max(6f, tb.width() * 0.07f)
        val padY = max(6f, tb.height() * 0.08f)
        val expanded = RectF(tb.left - padX, tb.top - padY, tb.right + padX, tb.bottom + padY)
        val bb = bubble.bubbleBox ?: return expanded
        val ins = min(bb.width(), bb.height()) * 0.06f
        return RectF(
            max(bb.left + ins, expanded.left),
            max(bb.top + ins, expanded.top),
            min(bb.right - ins, expanded.right),
            min(bb.bottom - ins, expanded.bottom)
        )
    }

    private fun fallbackInnerRect(
        bubble: TranslatedBubble,
        mappedMask: RectF,
        sx: Float,
        sy: Float,
        ox: Float,
        oy: Float
    ): RectF {
        val padX = mappedMask.width() * 0.08f
        val padY = mappedMask.height() * 0.08f
        return RectF(
            mappedMask.left + padX,
            mappedMask.top + padY,
            mappedMask.right - padX,
            mappedMask.bottom - padY
        )
    }

    private fun shouldDrawVertical(bubble: TranslatedBubble, rect: RectF): Boolean {
        val hasCjk = bubble.translatedText.any { it.code in 0x4E00..0x9FFF || it.code in 0x3040..0x30FF }
        if (!hasCjk) return false
        return when (layoutStyle) {
            LayoutStyle.VERTICAL -> true
            LayoutStyle.HORIZONTAL -> false
            LayoutStyle.AUTO -> bubble.isVerticalSource && rect.height() > rect.width() * 1.12f
        }
    }

    private fun sp(v: Float): Float = android.util.TypedValue.applyDimension(
        android.util.TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics
    )

    private fun smartComicLineBreak(raw: String): String {
        val text = raw.trim()
        if (text.length < 8 || text.contains('\n')) return text
        val breaks = listOf('，', '、', '。', '！', '？', '!', '?')
        val mid = text.length / 2
        val candidates = text.indices.filter { i ->
            i in 2 until (text.length - 2) && text[i] in breaks
        }
        val best = candidates.minByOrNull { kotlin.math.abs(it - mid) } ?: return text
        return text.substring(0, best + 1) + "\n" + text.substring(best + 1).trimStart()
    }

    private fun drawHorizontalFitted(
        canvas: Canvas,
        rawText: String,
        inner: RectF,
        color: Int,
        outlineColor: Int
    ) {
        val text = smartComicLineBreak(rawText)
        val maxW = inner.width().toInt().coerceAtLeast(16)
        val maxH = inner.height()
        textPaint.color = color
        textPaint.style = Paint.Style.FILL

        var low = sp(9f)
        var high = min(sp(28f), maxH * 0.78f).coerceAtLeast(low)
        var bestLayout: StaticLayout? = null
        var bestSize = low

        repeat(9) {
            val mid = (low + high) * 0.5f
            textPaint.textSize = mid
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, maxW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(1f, 1.05f)
                .setIncludePad(false)
                .build()
            var maxLineW = 0f
            for (i in 0 until layout.lineCount) {
                maxLineW = max(maxLineW, layout.getLineWidth(i))
            }
            if (layout.height <= maxH && maxLineW <= maxW + 1f) {
                bestLayout = layout
                bestSize = mid
                low = mid
            } else {
                high = mid
            }
        }

        textPaint.textSize = bestSize
        val finalLayout = bestLayout ?: StaticLayout.Builder.obtain(text, 0, text.length, textPaint, maxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(1f, 1.03f)
            .setIncludePad(false)
            .build()

        canvas.save()
        val dy = inner.top + (maxH - finalLayout.height) * 0.5f
        canvas.translate(inner.left, dy.coerceAtLeast(inner.top))
        if (outlineColor != 0) {
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeJoin = Paint.Join.ROUND
            textPaint.strokeWidth = (bestSize * 0.22f).coerceIn(3f, 8f)
            textPaint.color = outlineColor
            finalLayout.draw(canvas)
        }
        textPaint.style = Paint.Style.FILL
        textPaint.color = color
        finalLayout.draw(canvas)
        canvas.restore()
    }

    private fun drawVerticalCjk(
        canvas: Canvas,
        text: String,
        inner: RectF,
        color: Int,
        outlineColor: Int
    ) {
        val chars = text.replace("\n", "").toList()
        if (chars.isEmpty()) return
        textPaint.textAlign = Paint.Align.CENTER

        var low = sp(9.5f)
        var high = min(sp(25f), inner.width() * 0.85f).coerceAtLeast(low)
        var bestSize = low
        var bestCols = 1
        var bestPerCol = chars.size

        repeat(9) {
            val mid = (low + high) * 0.5f
            val charStepY = mid * 1.06f
            val colStepX = mid * 1.18f
            val perCol = (inner.height() / charStepY).toInt().coerceAtLeast(1)
            val colsNeeded = ceil(chars.size.toDouble() / perCol).toInt()
            if (colsNeeded * colStepX <= inner.width() + mid * 0.20f) {
                bestSize = mid
                bestCols = colsNeeded
                bestPerCol = perCol
                low = mid
            } else {
                high = mid
            }
        }

        textPaint.textSize = bestSize
        val colStepX = bestSize * 1.18f
        val charStepY = bestSize * 1.06f
        val totalW = bestCols * colStepX
        val startRightX = inner.centerX() + totalW * 0.5f - colStepX * 0.5f
        val fm = textPaint.fontMetrics
        val strokeW = (bestSize * 0.22f).coerceIn(3f, 7f)

        for (col in 0 until bestCols) {
            val startIdx = col * bestPerCol
            val endIdx = min(chars.size, startIdx + bestPerCol)
            val count = endIdx - startIdx
            val colH = count * charStepY
            val startY = inner.centerY() - colH * 0.5f + charStepY * 0.5f - (fm.ascent + fm.descent) * 0.5f
            val cx = startRightX - col * colStepX

            for (i in 0 until count) {
                val ch = chars[startIdx + i].toString()
                val mapped = when (ch) {
                    "（", "(" -> "︵"
                    "）", ")" -> "︶"
                    "「" -> "﹁"
                    "」" -> "﹂"
                    "『" -> "﹃"
                    "』" -> "﹄"
                    "《" -> "︽"
                    "》" -> "︾"
                    "〈" -> "︿"
                    "〉" -> "﹀"
                    "【" -> "︻"
                    "】" -> "︼"
                    "…" -> "⋮"
                    "—", "ー", "～", "~" -> "｜"
                    else -> ch
                }
                val gy = startY + i * charStepY
                if (outlineColor != 0) {
                    textPaint.style = Paint.Style.STROKE
                    textPaint.strokeJoin = Paint.Join.ROUND
                    textPaint.strokeWidth = strokeW
                    textPaint.color = outlineColor
                    canvas.drawText(mapped, cx, gy, textPaint)
                }
                textPaint.style = Paint.Style.FILL
                textPaint.color = color
                canvas.drawText(mapped, cx, gy, textPaint)
            }
        }
        textPaint.textAlign = Paint.Align.LEFT
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val (sx, sy, offset) = coordTransform()
        val ox = offset.first
        val oy = offset.second
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = bubbles.firstOrNull {
                    mapRect(it.maskRect ?: fallbackMaskRect(it), sx, sy, ox, oy).contains(event.x, event.y)
                }
                lastDownBubble = hit
                if (hit != null) {
                    postDelayed(longPressRunnable, 450L)
                    return true
                }
                val now = System.currentTimeMillis()
                if (now - lastTapMs < 320L) {
                    onEmptyDoubleTap?.invoke()
                }
                lastTapMs = now
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                lastDownBubble = null
            }
        }
        return super.onTouchEvent(event)
    }
}
