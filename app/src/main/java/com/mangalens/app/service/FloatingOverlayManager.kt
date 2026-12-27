package com.mangalens.app.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.mangalens.app.core.ComicMode
import com.mangalens.app.core.FreeTextStyle
import com.mangalens.app.core.LayoutStyle
import com.mangalens.app.core.PipelineResult
import com.mangalens.app.core.TranslatedBubble
import com.mangalens.app.core.TranslationStyle
import com.mangalens.app.core.TranslationTier
import kotlin.math.abs

/**
 * Restrained, physical-feel floating orb & overlay manager inspired by Mihon / iOS AssistiveTouch.
 * No neon glow, no emoji clutter — clean ink-slate hardware-button styling with a rotating sweep arc while translating.
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onDoubleTapTranslate: () -> Unit,
    private val onSwitchComicMode: (ComicMode) -> Unit,
    private val onSwitchTranslationStyle: (TranslationStyle) -> Unit,
    private val onSetAutoLang: () -> Unit,
    private val onSwitchFreeTextStyle: (FreeTextStyle) -> Unit = {},
    private val onAreaSelectTranslate: (RectF) -> Unit = {},
    private val onRegionSelectTranslate: (RectF) -> Unit = {},
    private val onRetranslateBubble: (TranslatedBubble, (String) -> Unit) -> Unit,
    private val onRefineBubble: (TranslatedBubble, (String) -> Unit) -> Unit = onRetranslateBubble,
    private val onPolishBubble: (TranslatedBubble, String, (String) -> Unit) -> Unit = { _, d, cb -> cb(d) },
    private val onToggleRefineTier: () -> Unit = {},
    private val onCancelRefine: () -> Unit = {},
    private val onAddGlossary: (String, String) -> Unit,
    private val onOpenMainApp: () -> Unit,
    private val onStopService: () -> Unit
) {
    enum class BallState { IDLE, TRANSLATING, DONE }
    enum class RefinePillState { HIDDEN, REFINING, READY_DRAFT, SHOWING_REFINED }

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private var ballView: FloatingOrbView? = null
    private var ballParams: WindowManager.LayoutParams? = null
    private var refinePillView: TextView? = null
    private var refinePillParams: WindowManager.LayoutParams? = null
    private var refinePillState: RefinePillState = RefinePillState.HIDDEN
    private var spinAnimator: ValueAnimator? = null
    private var overlayView: BubbleOverlayView? = null
    private var statusView: TextView? = null
    private var menuView: View? = null
    private var inspectorView: View? = null
    private var regionSelectView: View? = null

    private var isOverlayVisible = false
    private var hasLastResult = false
    private var currentComicMode = ComicMode.WEBTOON_KR
    private var currentLayoutStyle = LayoutStyle.AUTO
    private var currentFreeTextStyle = FreeTextStyle.FROSTED_PILL
    private var currentTranslationStyle = TranslationStyle.MANHWA_DRAMA
    private var dimIdleBall = true
    private val dimBallRunnable = Runnable {
        if (dimIdleBall && menuView == null && ballView?.orbState != BallState.TRANSLATING) {
            ballView?.animate()?.alpha(0.42f)?.setDuration(280L)?.start()
        }
    }

    private fun wakeAndScheduleDim() {
        handler.removeCallbacks(dimBallRunnable)
        ballView?.animate()?.alpha(0.95f)?.setDuration(120L)?.start()
        if (dimIdleBall) {
            handler.postDelayed(dimBallRunnable, 3500L)
        }
    }

    private val overlayType: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun screenSize(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        return dm.widthPixels to dm.heightPixels
    }

    private fun dp(v: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics
    ).toInt()

    @SuppressLint("ClickableViewAccessibility")
    fun showFloatingBall() {
        if (ballView != null) return
        val (sw, sh) = screenSize()

        val ball = FloatingOrbView(context).apply {
            elevation = dp(6f).toFloat()
            alpha = 0.90f
        }

        val size = dp(48f)
        val lp = WindowManager.LayoutParams(
            size, size,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = sw - size - dp(10f)
            y = (sh * 0.48f).toInt()
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var lastTapTime = 0L
        var singleTapRunnable: Runnable? = null

        ball.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.removeCallbacks(dimBallRunnable)
                    v.animate().cancel()
                    v.alpha = 1f
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downRawX).toInt()
                    val dy = (ev.rawY - downRawY).toInt()
                    if (abs(dx) > dp(6f) || abs(dy) > dp(6f)) {
                        moved = true
                        val (w, h) = screenSize()
                        lp.x = (startX + dx).coerceIn(0, w - size)
                        lp.y = (startY + dy).coerceIn(dp(28f), h - size - dp(40f))
                        runCatching { wm.updateViewLayout(ball, lp) }
                        repositionRefinePill()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val (w, _) = screenSize()
                    if (moved) {
                        lp.x = if (lp.x + size / 2 < w / 2) dp(6f) else w - size - dp(6f)
                        runCatching { wm.updateViewLayout(ball, lp) }
                        repositionRefinePill()
                        wakeAndScheduleDim()
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 320L) {
                            singleTapRunnable?.let { handler.removeCallbacks(it) }
                            singleTapRunnable = null
                            lastTapTime = 0L
                            dismissMenu()
                            onDoubleTapTranslate()
                        } else {
                            lastTapTime = now
                            singleTapRunnable = Runnable {
                                if (hasLastResult && isOverlayVisible) {
                                    hideTranslationOverlay()
                                } else if (hasLastResult && !isOverlayVisible) {
                                    showTranslationOverlayOnly()
                                } else {
                                    toggleMenu()
                                }
                            }
                            handler.postDelayed(singleTapRunnable!!, 320L)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        ball.setOnLongClickListener {
            toggleMenu()
            true
        }

        ballView = ball
        ballParams = lp
        runCatching { wm.addView(ball, lp) }
        wakeAndScheduleDim()
    }

    fun setBallVisible(visible: Boolean) {
        handler.post {
            ballView?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
            refinePillView?.visibility = if (visible && refinePillState != RefinePillState.HIDDEN) View.VISIBLE else View.GONE
        }
    }

    fun setRefinePillState(state: RefinePillState, labelOverride: String? = null) {
        handler.post {
            refinePillState = state
            if (state == RefinePillState.HIDDEN) {
                refinePillView?.let { runCatching { wm.removeView(it) } }
                refinePillView = null
                refinePillParams = null
                return@post
            }
            val pill = refinePillView ?: TextView(context).apply {
                textSize = 12f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setPadding(dp(12f), dp(7f), dp(12f), dp(7f))
                elevation = dp(7f).toFloat()
                setOnClickListener {
                    when (refinePillState) {
                        RefinePillState.REFINING -> onCancelRefine()
                        RefinePillState.READY_DRAFT, RefinePillState.SHOWING_REFINED -> onToggleRefineTier()
                        RefinePillState.HIDDEN -> Unit
                    }
                }
            }.also {
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                }
                refinePillParams = lp
                refinePillView = it
                runCatching { wm.addView(it, lp) }
            }

            val (txt, fg, bg, stroke) = when (state) {
                RefinePillState.REFINING -> Quad(
                    labelOverride ?: "精译中…",
                    Color.rgb(218, 224, 236),
                    Color.argb(232, 26, 30, 38),
                    Color.argb(95, 110, 162, 255)
                )
                RefinePillState.READY_DRAFT -> Quad(
                    labelOverride ?: "精 ✓",
                    Color.rgb(232, 253, 245),
                    Color.argb(242, 20, 74, 54),
                    Color.argb(190, 52, 211, 153)
                )
                RefinePillState.SHOWING_REFINED -> Quad(
                    labelOverride ?: "切回粗译",
                    Color.rgb(220, 232, 252),
                    Color.argb(236, 31, 56, 94),
                    Color.argb(165, 110, 162, 255)
                )
                RefinePillState.HIDDEN -> Quad("", Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT)
            }
            pill.text = txt
            pill.setTextColor(fg)
            pill.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18f).toFloat()
                setColor(bg)
                setStroke(dp(1f), stroke)
            }
            pill.visibility = if (ballView?.visibility == View.VISIBLE) View.VISIBLE else View.GONE
            repositionRefinePill()
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun repositionRefinePill() {
        val pill = refinePillView ?: return
        val pp = refinePillParams ?: return
        val bp = ballParams ?: return
        val (sw, _) = screenSize()
        val ballSize = dp(48f)
        pill.measure(
            View.MeasureSpec.makeMeasureSpec(sw, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(dp(44f), View.MeasureSpec.AT_MOST)
        )
        val pw = pill.measuredWidth.coerceAtLeast(dp(56f))
        val ph = pill.measuredHeight.coerceAtLeast(dp(32f))
        val onRightHalf = bp.x + ballSize / 2 >= sw / 2
        pp.x = if (onRightHalf) (bp.x - pw - dp(8f)).coerceAtLeast(dp(8f))
               else (bp.x + ballSize + dp(8f)).coerceAtMost(sw - pw - dp(8f))
        pp.y = bp.y + (ballSize - ph) / 2
        runCatching { wm.updateViewLayout(pill, pp) }
    }

    fun mergeRefinedResults(refinedBubbles: List<TranslatedBubble>, autoSwitch: Boolean): Boolean {
        val map = refinedBubbles.associateBy { it.id }
        var changed = false
        handler.post {
            val view = overlayView ?: return@post
            val updated = view.bubbles.map { cur ->
                val ref = map[cur.id]?.refinedText
                if (!ref.isNullOrBlank()) {
                    changed = true
                    if (autoSwitch) {
                        cur.copy(refinedText = ref, translatedText = ref, tier = TranslationTier.REFINED)
                    } else {
                        cur.copy(refinedText = ref)
                    }
                } else cur
            }
            view.bubbles = updated
        }
        return true
    }

    fun switchAllTier(targetTier: TranslationTier) {
        handler.post {
            val view = overlayView ?: return@post
            view.bubbles = view.bubbles.map { b ->
                val targetText = when (targetTier) {
                    TranslationTier.REFINED -> b.refinedText ?: b.translatedText
                    TranslationTier.DRAFT -> b.draftText
                }
                val resolvedTier = if (targetTier == TranslationTier.REFINED && !b.refinedText.isNullOrBlank()) {
                    TranslationTier.REFINED
                } else TranslationTier.DRAFT
                b.copy(translatedText = targetText, tier = resolvedTier)
            }
            view.visibility = View.VISIBLE
            isOverlayVisible = true
        }
    }

    fun hasRefinedAvailable(): Boolean = overlayView?.bubbles?.any { !it.refinedText.isNullOrBlank() } == true

    fun currentTier(): TranslationTier =
        if (overlayView?.bubbles?.any { it.tier == TranslationTier.REFINED } == true) TranslationTier.REFINED
        else TranslationTier.DRAFT

    fun setBallState(state: BallState) {
        handler.post {
            val ball = ballView ?: return@post
            ball.orbState = state
            spinAnimator?.cancel()
            spinAnimator = null
            if (state == BallState.TRANSLATING) {
                handler.removeCallbacks(dimBallRunnable)
                ball.animate().alpha(1f).setDuration(100L).start()
                spinAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
                    duration = 1000L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        ball.sweepAngle = it.animatedValue as Float
                        ball.invalidate()
                    }
                    start()
                }
            } else {
                wakeAndScheduleDim()
            }
        }
    }

    fun updateStyle(
        mode: ComicMode,
        layout: LayoutStyle,
        translationStyle: TranslationStyle,
        freeTextStyle: FreeTextStyle = currentFreeTextStyle,
        dimIdle: Boolean = dimIdleBall
    ) {
        currentComicMode = mode
        currentLayoutStyle = layout
        currentTranslationStyle = translationStyle
        currentFreeTextStyle = freeTextStyle
        dimIdleBall = dimIdle
        overlayView?.layoutStyle = layout
        overlayView?.freeTextStyle = freeTextStyle
        if (!dimIdle) {
            handler.removeCallbacks(dimBallRunnable)
            ballView?.animate()?.alpha(0.92f)?.setDuration(120L)?.start()
        } else {
            wakeAndScheduleDim()
        }
    }

    fun showStatus(text: String?) {
        handler.post {
            if (text.isNullOrBlank()) {
                statusView?.let { runCatching { wm.removeView(it) } }
                statusView = null
                return@post
            }
            val tv = statusView ?: TextView(context).apply {
                setTextColor(Color.rgb(240, 238, 234))
                textSize = 12.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
                elevation = dp(6f).toFloat()
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18f).toFloat()
                    setColor(Color.argb(236, 28, 28, 26))
                    setStroke(dp(0.8f), Color.argb(60, 255, 255, 255))
                }
            }.also {
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    y = dp(44f)
                }
                runCatching { wm.addView(it, lp) }
                statusView = it
            }
            tv.text = text
        }
    }

    fun renderResult(
        result: PipelineResult,
        srcW: Int,
        srcH: Int,
        showBorderHint: Boolean,
        isPartial: Boolean = false
    ) {
        handler.post {
            if (result.bubbles.isEmpty()) {
                if (!isPartial) {
                    result.warning?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
                }
                return@post
            }
            hasLastResult = true
            val isNewOverlay = overlayView == null
            val view = overlayView ?: BubbleOverlayView(
                context,
                onBubbleLongPress = { showInspector(it) },
                onEmptyDoubleTap = { hideTranslationOverlay() }
            ).also {
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = 0
                    y = 0
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                runCatching { wm.addView(it, lp) }
                overlayView = it
            }

            if (isNewOverlay) {
                ballView?.let { b ->
                    ballParams?.let { p ->
                        runCatching {
                            wm.removeView(b)
                            wm.addView(b, p)
                        }
                    }
                }
            }

            view.sourceBitmapWidth = srcW
            view.sourceBitmapHeight = srcH
            view.layoutStyle = currentLayoutStyle
            view.freeTextStyle = currentFreeTextStyle
            view.showBorderHint = showBorderHint
            view.bubbles = result.bubbles
            view.visibility = View.VISIBLE
            isOverlayVisible = true

            if (!isPartial) {
                val t = result.timing
                val msg = if (result.warning != null) {
                    result.warning
                } else if (t.decodeTps > 0f) {
                    "已译 ${t.bubbleCount} 处 · ${String.format("%.1f", t.totalMs / 1000f)}s (${String.format("%.1f", t.decodeTps)} tok/s)"
                } else {
                    "已译 ${t.bubbleCount} 处 · ${String.format("%.1f", t.totalMs / 1000f)}s"
                }
                showStatus(msg)
                handler.postDelayed({ showStatus(null) }, 2200L)
            }
        }
    }

    private fun showTranslationOverlayOnly() {
        overlayView?.visibility = View.VISIBLE
        isOverlayVisible = true
    }

    fun hideTranslationOverlay() {
        handler.post {
            overlayView?.visibility = View.GONE
            isOverlayVisible = false
            dismissInspector()
        }
    }

    fun clearTranslationOverlay() {
        handler.post {
            hasLastResult = false
            isOverlayVisible = false
            overlayView?.let { runCatching { wm.removeView(it) } }
            overlayView = null
            setRefinePillState(RefinePillState.HIDDEN)
            dismissInspector()
        }
    }

    private fun toggleMenu() {
        if (menuView != null) {
            dismissMenu()
            return
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            elevation = dp(10f).toFloat()
            background = GradientDrawable().apply {
                cornerRadius = dp(16f).toFloat()
                setColor(Color.argb(246, 26, 26, 24))
                setStroke(dp(0.8f), Color.argb(55, 255, 255, 255))
            }
        }

        fun addDivider() {
            val d = View(context).apply {
                setBackgroundColor(Color.argb(38, 255, 255, 255))
            }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(0.6f)).apply {
                topMargin = dp(4f); bottomMargin = dp(4f)
            }
            box.addView(d, lp)
        }

        fun addLabel(text: String) {
            val tv = TextView(context).apply {
                this.text = text
                setTextColor(Color.rgb(156, 151, 142))
                textSize = 11f
                setPadding(dp(12f), dp(6f), dp(12f), dp(2f))
            }
            box.addView(tv)
        }

        fun addItem(label: String, selected: Boolean = false, primary: Boolean = false, action: () -> Unit) {
            val tv = TextView(context).apply {
                text = if (selected) "✓  $label" else label
                setTextColor(
                    when {
                        primary -> Color.rgb(155, 182, 222)
                        selected -> Color.rgb(234, 231, 225)
                        else -> Color.rgb(212, 208, 200)
                    }
                )
                textSize = 14f
                typeface = if (primary || selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
                setOnClickListener {
                    dismissMenu()
                    action()
                }
            }
            box.addView(tv)
        }

        addItem("立即翻译（也可双击悬浮球）", primary = true) { onDoubleTapTranslate() }
        if (hasLastResult) {
            addItem(if (isOverlayVisible) "隐藏译文查看原图" else "显示译文叠加") {
                if (isOverlayVisible) hideTranslationOverlay() else showTranslationOverlayOnly()
            }
            addItem("清除当前译文") { clearTranslationOverlay() }
        }
        addItem("框定范围翻译（只译框内文字）", primary = true) {
            showRegionSelector(hint = "拖动框定翻译范围（自动识别多处，轻点取消）") { rect ->
                onAreaSelectTranslate(rect)
            }
        }
        addItem("框选补译漏字（追加到当前）") {
            showRegionSelector(hint = "拖动框选漏译气泡 / 旁白（轻点取消）") { rect ->
                onRegionSelectTranslate(rect)
            }
        }
        addDivider()
        addLabel("翻译风格")
        TranslationStyle.entries.forEach { st ->
            addItem(st.displayName, selected = currentTranslationStyle == st) {
                onSwitchTranslationStyle(st)
            }
        }
        addDivider()
        addLabel("语言与版式")
        addItem("自动识别 → 简体中文") { onSetAutoLang() }
        addItem("彩底：${if (currentFreeTextStyle == FreeTextStyle.OUTLINE_TEXT) "描边无底" else "磨砂底丸"}（点此切换）") {
            val next = if (currentFreeTextStyle == FreeTextStyle.OUTLINE_TEXT) {
                FreeTextStyle.FROSTED_PILL
            } else FreeTextStyle.OUTLINE_TEXT
            onSwitchFreeTextStyle(next)
        }
        addItem("韩漫条漫（上→下）", selected = currentComicMode == ComicMode.WEBTOON_KR) { onSwitchComicMode(ComicMode.WEBTOON_KR) }
        addItem("日漫（右上→左下）", selected = currentComicMode == ComicMode.MANGA_JP) { onSwitchComicMode(ComicMode.MANGA_JP) }
        addItem("英漫（左上→右下）", selected = currentComicMode == ComicMode.COMIC_EN) { onSwitchComicMode(ComicMode.COMIC_EN) }
        addDivider()
        addItem("打开主界面") { onOpenMainApp() }
        addItem("关闭悬浮球") { onStopService() }

        val scroll = android.widget.ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(box)
        }
        val lp = WindowManager.LayoutParams(
            dp(256f),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }

        scroll.setOnTouchListener { _, ev ->
            if (ev.action == MotionEvent.ACTION_OUTSIDE) {
                dismissMenu()
                true
            } else false
        }
        menuView = scroll
        runCatching { wm.addView(scroll, lp) }
    }

    private fun dismissMenu() {
        menuView?.let { runCatching { wm.removeView(it) } }
        menuView = null
    }

    private fun showInspector(bubble: TranslatedBubble) {
        dismissInspector()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            elevation = dp(10f).toFloat()
            background = GradientDrawable().apply {
                cornerRadius = dp(18f).toFloat()
                setColor(Color.argb(248, 26, 26, 24))
                setStroke(dp(0.8f), Color.argb(60, 255, 255, 255))
            }
        }
        val title = TextView(context).apply {
            val tierTag = if (bubble.tier == TranslationTier.REFINED) "精译" else "粗译"
            text = "气泡 #${bubble.id} · $tierTag · OCR ${(bubble.ocrConfidence * 100).toInt()}%"
            setTextColor(Color.rgb(155, 182, 222))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        }
        val srcTv = TextView(context).apply {
            text = "原文：${bubble.sourceText}"
            setTextColor(Color.rgb(185, 180, 172))
            textSize = 13f
            setPadding(0, dp(8f), 0, dp(6f))
        }
        val editTarget = EditText(context).apply {
            setText(bubble.translatedText)
            setTextColor(Color.rgb(234, 231, 225))
            setHintTextColor(Color.GRAY)
            textSize = 14f
        }
        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10f), 0, 0)
        }
        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(4f), 0, 0)
        }
        val reBtn = Button(context).apply {
            text = "重译"
            setOnClickListener {
                onRetranslateBubble(bubble) { newText ->
                    editTarget.setText(newText)
                    val cur = overlayView?.bubbles ?: return@onRetranslateBubble
                    overlayView?.bubbles = cur.map { if (it.id == bubble.id) it.copy(translatedText = newText) else it }
                }
            }
        }
        val polishBtn = Button(context).apply {
            val isDraft = bubble.tier == TranslationTier.DRAFT
            text = if (isDraft) "精译" else "润色"
            setOnClickListener {
                if (isDraft) {
                    onRefineBubble(bubble) { refined ->
                        editTarget.setText(refined)
                        val cur = overlayView?.bubbles ?: return@onRefineBubble
                        overlayView?.bubbles = cur.map {
                            if (it.id == bubble.id) {
                                it.copy(translatedText = refined, refinedText = refined, tier = TranslationTier.REFINED)
                            } else it
                        }
                    }
                } else {
                    val draft = editTarget.text.toString().trim().ifEmpty { bubble.translatedText }
                    onPolishBubble(bubble, draft) { polished ->
                        editTarget.setText(polished)
                        val cur = overlayView?.bubbles ?: return@onPolishBubble
                        overlayView?.bubbles = cur.map {
                            if (it.id == bubble.id) {
                                it.copy(translatedText = polished, refinedText = polished, tier = TranslationTier.REFINED)
                            } else it
                        }
                    }
                }
            }
        }
        val glossBtn = Button(context).apply {
            text = "存术语"
            setOnClickListener {
                val t = editTarget.text.toString().trim()
                if (t.isNotEmpty()) {
                    onAddGlossary(bubble.sourceText, t)
                    val cur = overlayView?.bubbles
                    if (cur != null) {
                        overlayView?.bubbles = cur.map { if (it.id == bubble.id) it.copy(translatedText = t) else it }
                    }
                    Toast.makeText(context, "已存入当前作品术语表并更新", Toast.LENGTH_SHORT).show()
                }
                dismissInspector()
            }
        }
        val hideOneBtn = Button(context).apply {
            text = "隐藏此框"
            setOnClickListener {
                val cur = overlayView?.bubbles ?: emptyList()
                overlayView?.bubbles = cur.filterNot { it.id == bubble.id }
                dismissInspector()
            }
        }
        val closeBtn = Button(context).apply {
            text = "关闭"
            setOnClickListener { dismissInspector() }
        }
        row1.addView(reBtn)
        row1.addView(polishBtn)
        row1.addView(glossBtn)
        row2.addView(hideOneBtn)
        row2.addView(closeBtn)

        card.addView(title)
        card.addView(srcTv)
        card.addView(editTarget)
        card.addView(row1)
        card.addView(row2)

        val lp = WindowManager.LayoutParams(
            (screenSize().first * 0.88f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        inspectorView = card
        runCatching { wm.addView(card, lp) }
    }

    fun appendBubble(bubble: TranslatedBubble, srcW: Int, srcH: Int, showBorderHint: Boolean) {
        handler.post {
            val isNewOverlay = overlayView == null
            val view = overlayView ?: BubbleOverlayView(
                context,
                onBubbleLongPress = { showInspector(it) },
                onEmptyDoubleTap = { hideTranslationOverlay() }
            ).also {
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    }
                }
                runCatching { wm.addView(it, lp) }
                overlayView = it
            }
            if (isNewOverlay) {
                ballView?.let { b ->
                    ballParams?.let { p -> runCatching { wm.removeView(b); wm.addView(b, p) } }
                }
            }
            view.sourceBitmapWidth = srcW
            view.sourceBitmapHeight = srcH
            view.layoutStyle = currentLayoutStyle
            view.freeTextStyle = currentFreeTextStyle
            view.showBorderHint = showBorderHint
            view.bubbles = view.bubbles + bubble
            view.visibility = View.VISIBLE
            hasLastResult = true
            isOverlayVisible = true
        }
    }

    fun nextOverlayBubbleId(): Int = (overlayView?.bubbles?.maxOfOrNull { it.id } ?: 0) + 1

    private fun showRegionSelector(hint: String, onPicked: (RectF) -> Unit) {
        dismissRegionSelector()
        val view = RegionSelectView(
            context,
            hintText = hint,
            onRegionSelected = { rect ->
                dismissRegionSelector()
                onPicked(rect)
            },
            onCancel = { dismissRegionSelector() }
        )
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        regionSelectView = view
        runCatching { wm.addView(view, lp) }
    }

    private fun dismissRegionSelector() {
        regionSelectView?.let { runCatching { wm.removeView(it) } }
        regionSelectView = null
    }

    private fun dismissInspector() {
        inspectorView?.let { runCatching { wm.removeView(it) } }
        inspectorView = null
    }

    fun destroy() {
        spinAnimator?.cancel()
        spinAnimator = null
        handler.removeCallbacksAndMessages(null)
        dismissMenu()
        dismissInspector()
        dismissRegionSelector()
        clearTranslationOverlay()
        setRefinePillState(RefinePillState.HIDDEN)
        showStatus(null)
        ballView?.let { runCatching { wm.removeView(it) } }
        ballView = null
    }

    /**
     * Minimal hardware-like floating disc (charcoal slate fill, subtle border, sweep progress ring when translating).
     */
    private class FloatingOrbView(context: Context) : View(context) {
        var orbState: BallState = BallState.IDLE
            set(value) {
                field = value
                invalidate()
            }
        var sweepAngle: Float = 0f

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(245, 243, 239)
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.5f
            val cy = height * 0.5f
            val r = minOf(width, height) * 0.46f

            // Solid restrained disc
            paint.style = Paint.Style.FILL
            paint.color = when (orbState) {
                BallState.IDLE -> Color.argb(232, 30, 30, 28)
                BallState.TRANSLATING -> Color.argb(242, 43, 76, 126)
                BallState.DONE -> Color.argb(242, 42, 111, 78)
            }
            canvas.drawCircle(cx, cy, r, paint)

            // Crisp hairline ring
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = r * 0.06f
            paint.color = Color.argb(115, 255, 255, 255)
            canvas.drawCircle(cx, cy, r - paint.strokeWidth * 0.5f, paint)

            // Precision sweep arc while translating
            if (orbState == BallState.TRANSLATING) {
                paint.strokeWidth = r * 0.11f
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = Color.rgb(220, 231, 247)
                val arcR = r - paint.strokeWidth * 0.7f
                canvas.drawArc(
                    RectF(cx - arcR, cy - arcR, cx + arcR, cy + arcR),
                    sweepAngle,
                    110f,
                    false,
                    paint
                )
            }

            // Crisp center character
            paint.style = Paint.Style.FILL
            textPaint.textSize = r * 0.88f
            val fm = textPaint.fontMetrics
            val ty = cy - (fm.ascent + fm.descent) * 0.5f
            val glyph = when (orbState) {
                BallState.IDLE -> "译"
                BallState.TRANSLATING -> "译"
                BallState.DONE -> "✓"
            }
            canvas.drawText(glyph, cx, ty, textPaint)
        }
    }
}
