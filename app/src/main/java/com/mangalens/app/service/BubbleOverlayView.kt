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
 * High-fit comic bubble overlay renderer.
 * - Matches clean solid bubbles tightly using sampled fill color + rounded/oval mask
 * - Uses translucent frosted pill + subtle stroke on colorful/gradient webtoon/free text
 * - Supports Japanese vertical CJK layout inside tall narrow speech bubbles
 * - Binary-searches largest readable font size that fits cleanly with balanced padding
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

    var sourceBitmapWidth: Int = 1
    var sourceBitmapHeight: Int = 1

    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private var lastTapMs = 0L
    private var lastDownBubble: TranslatedBubble? = null
    private val longPressRunnable = Runnable {
        lastDownBubble?.let { onBubbleLongPress?.invoke(it) }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bubbles.isEmpty() || width <= 0 || height <= 0) return

        val sx = width.toFloat() / sourceBitmapWidth.coerceAtLeast(1)
        val sy = height.toFloat() / sourceBitmapHeight.coerceAtLeast(1)

        for (bubble in bubbles) {
            val drawRect = computeFitRect(bubble, sx, sy)
            val isDarkBg = bubble.bgSample.luminance < 128f
            val useSolidMask = !bubble.isFreeText && bubble.bgSample.isSolidClean
            val useOutlineOnly = bubble.isFreeText && freeTextStyle == FreeTextStyle.OUTLINE_TEXT

            // Draw fitted background mask (skipped for outline-only free text over artwork)
            val aspect = drawRect.width() / drawRect.height().coerceAtLeast(1f)
            val useOval = useSolidMask && bubble.bubbleBox != null && aspect in 0.42f..2.4f
            val rx = if (bubble.isFreeText) 16f else min(drawRect.width(), drawRect.height()) * 0.28f
            if (!useOutlineOnly) {
                if (useSolidMask) {
                    // Fully opaque sampled bubble fill so original glyph shadows never bleed through
                    maskPaint.color = Color.argb(
                        255,
                        Color.red(bubble.bgSample.color),
                        Color.green(bubble.bgSample.color),
                        Color.blue(bubble.bgSample.color)
                    )
                    if (useOval) {
                        canvas.drawOval(drawRect, maskPaint)
                    } else {
                        canvas.drawRoundRect(drawRect, rx, rx, maskPaint)
                    }
                } else {
                    // Colorful webtoon / gradient / free narration -> high-opacity frosted capsule
                    maskPaint.color = if (isDarkBg) Color.argb(242, 18, 22, 29) else Color.argb(246, 252, 252, 250)
                    canvas.drawRoundRect(drawRect, rx, rx, maskPaint)
                    strokePaint.color = if (isDarkBg) Color.argb(90, 255, 255, 255) else Color.argb(70, 25, 28, 35)
                    strokePaint.strokeWidth = 2f
                    canvas.drawRoundRect(drawRect, rx, rx, strokePaint)
                }
            }

            if (showBorderHint) {
                strokePaint.color = Color.argb(180, 74, 178, 255)
                strokePaint.strokeWidth = 2.5f
                if (useOval) canvas.drawOval(drawRect, strokePaint)
                else canvas.drawRoundRect(drawRect, rx, rx, strokePaint)
            }

            val fgColor = if (isDarkBg) Color.WHITE else Color.rgb(20, 22, 26)
            val outlineColor = if (useOutlineOnly) {
                if (isDarkBg) Color.argb(240, 14, 14, 18) else Color.argb(245, 255, 255, 255)
            } else 0
            val useVertical = shouldDrawVertical(bubble, drawRect)

            val padFrac = if (useOval) 0.11f else 0.08f
            val padX = (drawRect.width() * padFrac).coerceIn(6f, 24f)
            val padY = (drawRect.height() * padFrac).coerceIn(6f, 24f)
            val inner = RectF(
                drawRect.left + padX,
                drawRect.top + padY,
                drawRect.right - padX,
                drawRect.bottom - padY
            )
            if (inner.width() < 12f || inner.height() < 12f) continue

            if (useVertical) {
                drawVerticalCjk(canvas, bubble.translatedText, inner, fgColor, outlineColor)
            } else {
                drawHorizontalFitted(canvas, bubble.translatedText, inner, fgColor, outlineColor)
            }

            // Subtle cobalt/emerald micro-dot marking bubbles upgraded to LLM refined tier
            if (bubble.tier == com.mangalens.app.core.TranslationTier.REFINED && !useOutlineOnly) {
                val dotR = (min(drawRect.width(), drawRect.height()) * 0.042f).coerceIn(4f, 6.5f)
                val dotCx = drawRect.right - padX * 0.72f - dotR
                val dotCy = drawRect.top + padY * 0.72f + dotR
                maskPaint.color = if (isDarkBg) Color.argb(225, 110, 162, 255) else Color.argb(220, 43, 76, 126)
                canvas.drawCircle(dotCx, dotCy, dotR, maskPaint)
            }
        }
    }

    private fun computeFitRect(bubble: TranslatedBubble, sx: Float, sy: Float): RectF {
        val tb = RectF(
            bubble.textBox.left * sx,
            bubble.textBox.top * sy,
            bubble.textBox.right * sx,
            bubble.textBox.bottom * sy
        )
        // Generous padding to completely cover original strokes & furigana, clamped safely inside bubble stroke
        val padX = max(14f, tb.width() * 0.14f)
        val padY = max(14f, tb.height() * 0.15f)
        val expanded = RectF(tb.left - padX, tb.top - padY, tb.right + padX, tb.bottom + padY)

        val bb = bubble.bubbleBox?.let {
            RectF(it.left * sx, it.top * sy, it.right * sx, it.bottom * sy)
        }
        val fitted = if (bb != null) {
            val inset = min(bb.width(), bb.height()) * 0.08f
            RectF(
                max(bb.left + inset, expanded.left),
                max(bb.top + inset, expanded.top),
                min(bb.right - inset, expanded.right),
                min(bb.bottom - inset, expanded.bottom)
            )
        } else {
            expanded
        }

        // Prevent super tiny masks when horizontal translation expands slightly beyond vertical Japanese text
        val minW = max(fitted.width(), min(width * 0.16f, (bb?.width() ?: expanded.width()) * 0.92f))
        if (fitted.width() < minW && bubble.translatedText.length >= 4 && !shouldDrawVertical(bubble, fitted)) {
            val cx = fitted.centerX()
            val half = minW / 2f
            fitted.left = (cx - half).coerceAtLeast(4f)
            fitted.right = (cx + half).coerceAtMost(width - 4f)
        }
        return RectF(
            fitted.left.coerceIn(2f, width - 4f),
            fitted.top.coerceIn(2f, height - 4f),
            fitted.right.coerceIn(fitted.left + 8f, width - 2f),
            fitted.bottom.coerceIn(fitted.top + 8f, height - 2f)
        )
    }

    private fun shouldDrawVertical(bubble: TranslatedBubble, rect: RectF): Boolean {
        val hasCjk = bubble.translatedText.any { it.code in 0x4E00..0x9FFF || it.code in 0x3040..0x30FF }
        if (!hasCjk) return false
        return when (layoutStyle) {
            LayoutStyle.VERTICAL -> true
            LayoutStyle.HORIZONTAL -> false
            LayoutStyle.AUTO -> bubble.isVerticalSource && rect.height() > rect.width() * 1.25f
        }
    }

    private fun sp(v: Float): Float = android.util.TypedValue.applyDimension(
        android.util.TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics
    )

    /**
     * Breaks short comic dialogue cleanly at Chinese/Latin punctuation so words aren't awkwardly split across lines.
     */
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

        var low = sp(10f)
        var high = min(sp(30f), maxH * 0.8f).coerceAtLeast(low)
        var bestLayout: StaticLayout? = null
        var bestSize = low

        repeat(8) {
            val mid = (low + high) * 0.5f
            textPaint.textSize = mid
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, maxW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(2f, 1.08f)
                .setIncludePad(false)
                .build()
            if (layout.height <= maxH) {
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
            .setLineSpacing(1f, 1.05f)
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

        // Binary-search largest font size that fits columns right-to-left
        var low = sp(10f)
        var high = min(sp(26f), inner.width() * 0.85f).coerceAtLeast(low)
        var bestSize = low
        var bestCols = 1
        var bestPerCol = chars.size

        repeat(9) {
            val mid = (low + high) * 0.5f
            val charStepY = mid * 1.08f
            val colStepX = mid * 1.20f
            val perCol = (inner.height() / charStepY).toInt().coerceAtLeast(1)
            val colsNeeded = ceil(chars.size.toDouble() / perCol).toInt()
            if (colsNeeded * colStepX <= inner.width() + mid * 0.25f) {
                bestSize = mid
                bestCols = colsNeeded
                bestPerCol = perCol
                low = mid
            } else {
                high = mid
            }
        }

        textPaint.textSize = bestSize
        val colStepX = bestSize * 1.20f
        val charStepY = bestSize * 1.08f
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
        val sx = width.toFloat() / sourceBitmapWidth.coerceAtLeast(1)
        val sy = height.toFloat() / sourceBitmapHeight.coerceAtLeast(1)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = bubbles.firstOrNull { computeFitRect(it, sx, sy).contains(event.x, event.y) }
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
