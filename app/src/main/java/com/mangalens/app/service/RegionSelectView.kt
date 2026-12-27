package com.mangalens.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight full-screen drag-to-select overlay for translating missed text,
 * stylized captions, or hand-written notes without re-translating the whole page.
 */
@SuppressLint("ViewConstructor")
class RegionSelectView(
    context: Context,
    private val hintText: String = "拖动框选翻译范围（轻点取消）",
    private val onRegionSelected: (RectF) -> Unit,
    private val onCancel: () -> Unit
) : View(context) {

    private var startX = 0f
    private var startY = 0f
    private var curX = 0f
    private var curY = 0f
    private var dragging = false

    private val scrimPaint = Paint().apply { color = Color.argb(120, 12, 14, 18) }
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(40, 255, 255, 255)
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(155, 182, 222)
        style = Paint.Style.STROKE
        strokeWidth = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 2f, resources.displayMetrics)
        pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    }
    private val hintBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(232, 26, 26, 24) }
    private val hintTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(240, 238, 234)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)

        // Top instructional pill
        val py = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 52f, resources.displayMetrics)
        val pw = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 276f, resources.displayMetrics)
        val ph = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 36f, resources.displayMetrics)
        val pill = RectF(width * 0.5f - pw * 0.5f, py, width * 0.5f + pw * 0.5f, py + ph)
        canvas.drawRoundRect(pill, ph * 0.5f, ph * 0.5f, hintBgPaint)
        val fm = hintTextPaint.fontMetrics
        canvas.drawText(
            hintText,
            width * 0.5f,
            pill.centerY() - (fm.ascent + fm.descent) * 0.5f,
            hintTextPaint
        )

        if (dragging) {
            val rect = RectF(min(startX, curX), min(startY, curY), max(startX, curX), max(startY, curY))
            canvas.drawRoundRect(rect, 14f, 14f, clearPaint)
            canvas.drawRoundRect(rect, 14f, 14f, borderPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                curX = event.x
                curY = event.y
                dragging = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                curX = event.x
                curY = event.y
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                dragging = false
                val w = abs(curX - startX)
                val h = abs(curY - startY)
                if (w < 40f || h < 24f) {
                    onCancel()
                } else {
                    onRegionSelected(
                        RectF(min(startX, curX), min(startY, curY), max(startX, curX), max(startY, curY))
                    )
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                onCancel()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
