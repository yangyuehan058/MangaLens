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
import kotlin.math.sqrt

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
            val innerTextRect = if (bubble.innerTextRect != null) {
                mapRect(bubble.innerTextRect, sx, sy, ox, oy)
            } else {
                fallbackInnerRect(maskRect)
            }
            val origTextRect = mapRect(bubble.textBox, sx, sy, ox, oy)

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

            val useVertical = shouldDrawVertical(bubble, safeInner, origTextRect)
            if (useVertical) {
                drawVerticalCjk(canvas, bubble.translatedText, safeInner, fgColor, outlineColor)
            } else {
                drawHorizontalFitted(
                    canvas = canvas,
                    rawText = bubble.translatedText,
                    inner = safeInner,
                    maskRect = maskRect,
                    shapeProfile = if (useSolidMask) bubble.shapeProfile else null,
                    isSolidOval = useSolidMask,
                    color = fgColor,
                    outlineColor = outlineColor
                )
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

    private fun fallbackInnerRect(mappedMask: RectF): RectF {
        val padX = mappedMask.width() * 0.08f
        val padY = mappedMask.height() * 0.08f
        return RectF(
            mappedMask.left + padX,
            mappedMask.top + padY,
            mappedMask.right - padX,
            mappedMask.bottom - padY
        )
    }

    private fun shouldDrawVertical(bubble: TranslatedBubble, rect: RectF, origTextRect: RectF): Boolean {
        val clean = bubble.translatedText.replace("\n", "").trim()
        if (clean.length < 2) return false
        val hasCjk = clean.any { it.code in 0x4E00..0x9FFF || it.code in 0x3040..0x30FF }
        if (!hasCjk) return false
        return when (layoutStyle) {
            LayoutStyle.VERTICAL -> true
            LayoutStyle.HORIZONTAL -> false
            LayoutStyle.AUTO -> {
                if (!bubble.isVerticalSource) return false
                // Trust OCR's vertical detection even on nearly-round manga bubbles unless container is clearly wide
                val containerVeryWide = rect.width() > rect.height() * 1.32f
                !containerVeryWide && (
                    origTextRect.height() >= origTextRect.width() * 0.96f ||
                        rect.height() >= rect.width() * 1.02f
                    )
            }
        }
    }

    private fun sp(v: Float): Float = android.util.TypedValue.applyDimension(
        android.util.TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics
    )

    private val noStartPuncts = setOf(
        '，', '。', '！', '？', '、', '；', '：', '）', '》', '」', '』', '】',
        '…', '—', '～', ',', '.', '!', '?', ';', ':', ')', '~'
    )
    private val breakPuncts = setOf('，', '、', '。', '！', '？', '；', '…', '!', '?', ',', '.')
    private val verticalShiftPuncts = setOf('，', '。', '、')

    private data class FittedLine(
        val text: String,
        val centerX: Float,
        val baselineY: Float
    )

    /**
     * Returns the safe horizontal [left, right] pixel bounds at vertical coordinate `y`
     * using BubbleMasker's real pixel contour profile (or a gentle ellipse fallback for oval balloons).
     */
    private fun bandSpanAtY(
        y: Float,
        inner: RectF,
        maskRect: RectF,
        shapeProfile: FloatArray?,
        isSolidOval: Boolean
    ): Pair<Float, Float> {
        if (shapeProfile != null && shapeProfile.size >= 4 && maskRect.height() > 1f) {
            val bands = shapeProfile.size / 2
            val vFrac = ((y - maskRect.top) / maskRect.height()).coerceIn(0f, 0.999f)
            val idx = (vFrac * bands).toInt().coerceIn(0, bands - 1)
            val left = max(inner.left, maskRect.left + shapeProfile[idx * 2] * maskRect.width())
            val right = min(inner.right, maskRect.left + shapeProfile[idx * 2 + 1] * maskRect.width())
            if (right - left >= inner.width() * 0.35f) {
                return left to right
            }
        }
        if (isSolidOval && inner.height() > 1f) {
            val normY = (((y - inner.centerY()) / (inner.height() * 0.56f)).coerceIn(-0.92f, 0.92f))
            val ovalFrac = sqrt((1f - normY * normY).coerceAtLeast(0.28f))
            val halfW = inner.width() * 0.5f * ovalFrac.coerceIn(0.58f, 1f)
            return (inner.centerX() - halfW) to (inner.centerX() + halfW)
        }
        return inner.left to inner.right
    }

    /**
     * Tokenizes mixed CJK/Latin text into atomic wrapping units while keeping closing/trailing
     * punctuation attached (禁则处理) so no line ever begins with orphan punctuation.
     */
    private fun tokenizeForWrap(raw: String): List<String> {
        val cleaned = raw.replace(Regex("[\\r\\n]+"), " ").replace(Regex("\\s{2,}"), " ").trim()
        if (cleaned.isEmpty()) return emptyList()
        val rawTokens = mutableListOf<String>()
        var i = 0
        while (i < cleaned.length) {
            val ch = cleaned[i]
            if (ch.isWhitespace()) {
                if (rawTokens.isNotEmpty() && !rawTokens.last().endsWith(" ")) {
                    rawTokens[rawTokens.lastIndex] = rawTokens.last() + " "
                }
                i++
                continue
            }
            val isWordAscii = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '\'' || ch == '-'
            if (isWordAscii) {
                val start = i
                while (i < cleaned.length && (cleaned[i] in 'a'..'z' || cleaned[i] in 'A'..'Z' ||
                        cleaned[i] in '0'..'9' || cleaned[i] == '\'' || cleaned[i] == '-')) {
                    i++
                }
                rawTokens.add(cleaned.substring(start, i))
            } else {
                rawTokens.add(ch.toString())
                i++
            }
        }
        // Attach leading-prohibited punctuation to the preceding token
        val merged = mutableListOf<String>()
        for (tok in rawTokens) {
            if (tok.isNotEmpty() && tok[0] in noStartPuncts && merged.isNotEmpty()) {
                merged[merged.lastIndex] = merged.last() + tok
            } else {
                merged.add(tok)
            }
        }
        return merged
    }

    /**
     * Packs tokens into balanced lines matching the bubble's real contour width per vertical band.
     * Returns null if tokens cannot fit inside `inner` at the candidate text size.
     */
    private fun tryPackContourLines(
        tokens: List<String>,
        textSize: Float,
        inner: RectF,
        maskRect: RectF,
        shapeProfile: FloatArray?,
        isSolidOval: Boolean
    ): Pair<List<FittedLine>, Float>? {
        textPaint.textSize = textSize
        val fm = textPaint.fontMetrics
        val lineH = (fm.descent - fm.ascent) * 1.10f
        val maxLines = (inner.height() / lineH).toInt().coerceAtLeast(1)

        // First compute greedy count using inner average span, then balance widths gently
        val avgSpan = if (shapeProfile != null || isSolidOval) inner.width() * 0.88f else inner.width()
        val linesOut = mutableListOf<String>()
        var lineIdx = 0
        var tokIdx = 0

        // Estimate total lines needed at this font size for balanced target width
        val totalTextW = tokens.sumOf { textPaint.measureText(it).toDouble() }.toFloat()
        val estLines = ceil((totalTextW / avgSpan.coerceAtLeast(16f)).toDouble()).toInt().coerceAtLeast(1)
        if (estLines > maxLines) return null
        val targetBlockLines = estLines.coerceAtMost(maxLines)
        val blockTopEstimate = inner.centerY() - (targetBlockLines * lineH) * 0.5f

        while (tokIdx < tokens.size) {
            if (lineIdx >= maxLines) return null
            val bandY = blockTopEstimate + (lineIdx + 0.5f) * lineH
            val (bl, br) = bandSpanAtY(bandY, inner, maskRect, shapeProfile, isSolidOval)
            val availW = (br - bl).coerceAtLeast(textSize)
            val sb = StringBuilder()
            var usedW = 0f
            var lastGoodCutTok = -1
            var lastGoodCutLen = 0
            val startTok = tokIdx

            while (tokIdx < tokens.size) {
                val tok = tokens[tokIdx]
                val dispTok = if (sb.isEmpty()) tok.trimStart() else tok
                val w = textPaint.measureText(dispTok)
                if (sb.isNotEmpty() && usedW + w > availW) {
                    break
                }
                sb.append(dispTok)
                usedW += w
                if (tok.trimEnd().lastOrNull() in breakPuncts) {
                    lastGoodCutTok = tokIdx + 1
                    lastGoodCutLen = sb.length
                }
                tokIdx++
                // If this line would overshoot into an unbalanced tiny tail on the next line, prefer punct break
                val remaining = tokens.size - tokIdx
                if (remaining > 0 && lineIdx < maxLines - 1 && totalTextW > avgSpan * 1.15f) {
                    val balancedTarget = (totalTextW / targetBlockLines) * 1.08f
                    if (usedW >= balancedTarget && lastGoodCutTok > startTok && usedW - textPaint.measureText(dispTok) <= availW) {
                        val remLines = targetBlockLines - lineIdx - 1
                        val remW = tokens.subList(lastGoodCutTok, tokens.size).sumOf { textPaint.measureText(it).toDouble() }.toFloat()
                        if (remLines > 0 && remW <= avgSpan * remLines * 1.08f) {
                            sb.setLength(lastGoodCutLen)
                            tokIdx = lastGoodCutTok
                            break
                        }
                    }
                }
            }
            if (tokIdx == startTok) {
                // Single token wider than band -> force consume to prevent infinite loop
                if (textPaint.measureText(tokens[tokIdx].trim()) > inner.width() * 1.04f) return null
                sb.append(tokens[tokIdx].trim())
                tokIdx++
            }
            val finalStr = sb.toString().trim()
            if (finalStr.isNotEmpty()) linesOut.add(finalStr)
            lineIdx++
        }

        // Re-center the final block vertically inside inner, and align every line to its REAL band centerX
        val totalH = linesOut.size * lineH
        if (totalH > inner.height() * 1.03f) return null
        val topY = inner.top + (inner.height() - totalH) * 0.5f
        val fitted = mutableListOf<FittedLine>()
        for ((idx, str) in linesOut.withIndex()) {
            val midY = topY + (idx + 0.5f) * lineH
            val (bl, br) = bandSpanAtY(midY, inner, maskRect, shapeProfile, isSolidOval)
            val lineW = textPaint.measureText(str)
            if (lineW > (br - bl) + textSize * 0.35f) return null
            val baselineY = midY - (fm.ascent + fm.descent) * 0.5f
            fitted.add(FittedLine(str, (bl + br) * 0.5f, baselineY))
        }
        return fitted to totalH
    }

    private fun drawHorizontalFitted(
        canvas: Canvas,
        rawText: String,
        inner: RectF,
        maskRect: RectF,
        shapeProfile: FloatArray?,
        isSolidOval: Boolean,
        color: Int,
        outlineColor: Int
    ) {
        val tokens = tokenizeForWrap(rawText)
        if (tokens.isEmpty()) return

        var low = sp(8f)
        var high = min(sp(25f), inner.height() * 0.72f).coerceAtLeast(low)
        var bestLines: List<FittedLine>? = null
        var bestSize = low

        repeat(10) {
            val mid = (low + high) * 0.5f
            val attempt = tryPackContourLines(tokens, mid, inner, maskRect, shapeProfile, isSolidOval)
            if (attempt != null) {
                bestLines = attempt.first
                bestSize = mid
                low = mid
            } else {
                high = mid
            }
        }

        val finalLines = bestLines
        if (finalLines != null) {
            textPaint.textSize = bestSize
            textPaint.textAlign = Paint.Align.CENTER
            val strokeW = (bestSize * 0.22f).coerceIn(3f, 8f)
            for (line in finalLines) {
                if (outlineColor != 0) {
                    textPaint.style = Paint.Style.STROKE
                    textPaint.strokeJoin = Paint.Join.ROUND
                    textPaint.strokeWidth = strokeW
                    textPaint.color = outlineColor
                    canvas.drawText(line.text, line.centerX, line.baselineY, textPaint)
                }
                textPaint.style = Paint.Style.FILL
                textPaint.color = color
                canvas.drawText(line.text, line.centerX, line.baselineY, textPaint)
            }
            textPaint.textAlign = Paint.Align.LEFT
            return
        }

        // Ultra-dense safety fallback using StaticLayout inside inner rect
        val maxW = inner.width().toInt().coerceAtLeast(16)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = sp(8f)
        val fallbackLayout = StaticLayout.Builder.obtain(rawText.trim(), 0, rawText.trim().length, textPaint, maxW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(1f, 1.03f)
            .setIncludePad(false)
            .build()
        canvas.save()
        val dy = inner.top + (inner.height() - fallbackLayout.height) * 0.5f
        canvas.translate(inner.left, dy.coerceAtLeast(inner.top))
        if (outlineColor != 0) {
            textPaint.style = Paint.Style.STROKE
            textPaint.strokeJoin = Paint.Join.ROUND
            textPaint.strokeWidth = 3f
            textPaint.color = outlineColor
            fallbackLayout.draw(canvas)
        }
        textPaint.style = Paint.Style.FILL
        textPaint.color = color
        fallbackLayout.draw(canvas)
        canvas.restore()
    }

    /**
     * Splits characters into balanced vertical columns (never leaving a 1-char orphan column),
     * preferring natural punctuation breaks near each balanced split point.
     */
    private fun splitBalancedVerticalColumns(chars: List<Char>, colCount: Int, maxPerCol: Int): List<List<Char>> {
        if (colCount <= 1 || chars.size <= maxPerCol) return listOf(chars)
        val cols = mutableListOf<List<Char>>()
        var start = 0
        for (c in 0 until colCount) {
            val remCols = colCount - c
            if (remCols == 1) {
                cols.add(chars.subList(start, chars.size))
                break
            }
            val remChars = chars.size - start
            val target = ceil(remChars.toDouble() / remCols).toInt().coerceIn(1, maxPerCol)
            val lo = max(1, target - 2)
            val hi = min(maxPerCol, min(remChars - (remCols - 1), target + 1))
            var cut = start + target
            for (pos in (start + hi) downTo (start + lo)) {
                if (pos - 1 in chars.indices && chars[pos - 1] in breakPuncts) {
                    cut = pos
                    break
                }
            }
            cut = cut.coerceIn(start + 1, min(chars.size - (remCols - 1), start + maxPerCol))
            cols.add(chars.subList(start, cut))
            start = cut
        }
        return cols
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

        var low = sp(8.5f)
        var high = min(sp(24f), inner.width() * 0.85f).coerceAtLeast(low)
        var bestSize = low
        var bestCols = 1
        var bestPerCol = chars.size

        repeat(10) {
            val mid = (low + high) * 0.5f
            val charStepY = mid * 1.05f
            val colStepX = mid * 1.18f
            val perCol = (inner.height() / charStepY).toInt().coerceAtLeast(1)
            val colsNeeded = ceil(chars.size.toDouble() / perCol).toInt()
            if (colsNeeded * colStepX <= inner.width() + 1f) {
                bestSize = mid
                bestCols = colsNeeded
                bestPerCol = perCol
                low = mid
            } else {
                high = mid
            }
        }

        val columns = splitBalancedVerticalColumns(chars, bestCols, bestPerCol)
        textPaint.textSize = bestSize
        val colStepX = bestSize * 1.18f
        val charStepY = bestSize * 1.05f
        val totalW = columns.size * colStepX
        val startRightX = inner.centerX() + totalW * 0.5f - colStepX * 0.5f
        val fm = textPaint.fontMetrics
        val strokeW = (bestSize * 0.22f).coerceIn(3f, 7f)

        for ((colIdx, colChars) in columns.withIndex()) {
            val colH = colChars.size * charStepY
            val startY = inner.centerY() - colH * 0.5f + charStepY * 0.5f - (fm.ascent + fm.descent) * 0.5f
            val cx = startRightX - colIdx * colStepX

            for (i in colChars.indices) {
                val rawChar = colChars[i]
                val mapped = when (val ch = rawChar.toString()) {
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
                // Authentic CJK vertical typography: nudge ，。、 slightly upper-right
                val dx = if (rawChar in verticalShiftPuncts) bestSize * 0.22f else 0f
                val dy = if (rawChar in verticalShiftPuncts) -bestSize * 0.18f else 0f
                val gy = startY + i * charStepY
                if (outlineColor != 0) {
                    textPaint.style = Paint.Style.STROKE
                    textPaint.strokeJoin = Paint.Join.ROUND
                    textPaint.strokeWidth = strokeW
                    textPaint.color = outlineColor
                    canvas.drawText(mapped, cx + dx, gy + dy, textPaint)
                }
                textPaint.style = Paint.Style.FILL
                textPaint.color = color
                canvas.drawText(mapped, cx + dx, gy + dy, textPaint)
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
