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
import android.provider.Settings
import android.text.TextUtils
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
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
 * Unified floating orb, anchored pop-out menu & overlay manager sharing the app's
 * Editorial Paper & Ink + mochi-compose design language:
 * - Concentric rounded geometry (24dp sheets -> 12dp inner pills)
 * - Orb-anchored pop-out card with spring scale/fade entrance & quick settle exit
 * - Optional Android 12+ background blur behind modal sheets with clean solid-tinted fallback
 * - Compact 3x2 style grid & 3-segment reading order bar (zero scrolling required)
 * - Tactile press-scale feedback, edge-snap animation, haptics, and reduce-motion support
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
    private var snapAnimator: ValueAnimator? = null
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
            ballView?.animate()?.alpha(0.42f)?.setDuration(260L)?.start()
        }
    }

    private fun reduceMotion(): Boolean = runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) <= 0.01f
    }.getOrDefault(false)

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

    private fun pillBg(
        fillColor: Int,
        radiusDp: Float,
        strokeColor: Int = Color.TRANSPARENT,
        strokeDp: Float = 0f
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(fillColor)
        if (strokeDp > 0f && strokeColor != Color.TRANSPARENT) {
            setStroke(dp(strokeDp).coerceAtLeast(1), strokeColor)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachPressScale(target: View, pressedScale: Float = 0.95f) {
        target.setOnTouchListener { v, ev ->
            if (reduceMotion()) return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(pressedScale)
                        .scaleY(pressedScale)
                        .setDuration(90L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(190L)
                        .setInterpolator(OvershootInterpolator(1.08f))
                        .start()
                }
            }
            false
        }
    }

    private fun applyModalBackdropBlur(lp: WindowManager.LayoutParams, dimAmount: Float = 0.18f) {
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_DIM_BEHIND
        lp.dimAmount = dimAmount
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            lp.blurBehindRadius = dp(20f)
        }
    }

    private fun vibrateTick(view: View?) {
        runCatching {
            view?.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) HapticFeedbackConstants.CLOCK_TICK
                else HapticFeedbackConstants.VIRTUAL_KEY
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showFloatingBall() {
        if (ballView != null) return
        val (sw, sh) = screenSize()

        val ball = FloatingOrbView(context).apply {
            elevation = dp(7f).toFloat()
            alpha = 0.92f
        }

        val size = dp(48f)
        val lp = WindowManager.LayoutParams(
            size, size,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = sw - size - dp(8f)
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
                    snapAnimator?.cancel()
                    handler.removeCallbacks(dimBallRunnable)
                    v.animate().cancel()
                    v.alpha = 1f
                    if (!reduceMotion()) {
                        v.animate()
                            .scaleX(0.90f)
                            .scaleY(0.90f)
                            .setDuration(90L)
                            .setInterpolator(DecelerateInterpolator())
                            .start()
                    }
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
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!reduceMotion()) {
                        v.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(200L)
                            .setInterpolator(OvershootInterpolator(1.2f))
                            .start()
                    }
                    val (w, _) = screenSize()
                    if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                        wakeAndScheduleDim()
                        return@setOnTouchListener true
                    }
                    if (moved) {
                        val targetX = if (lp.x + size / 2 < w / 2) dp(8f) else w - size - dp(8f)
                        animateOrbToEdge(ball, lp, targetX)
                        vibrateTick(ball)
                        wakeAndScheduleDim()
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime < 300L) {
                            singleTapRunnable?.let { handler.removeCallbacks(it) }
                            singleTapRunnable = null
                            lastTapTime = 0L
                            vibrateTick(ball)
                            dismissMenu()
                            onDoubleTapTranslate()
                        } else {
                            lastTapTime = now
                            singleTapRunnable = Runnable {
                                vibrateTick(ball)
                                if (hasLastResult && isOverlayVisible) {
                                    hideTranslationOverlay()
                                } else if (hasLastResult && !isOverlayVisible) {
                                    showTranslationOverlayOnly()
                                } else {
                                    toggleMenu()
                                }
                            }
                            handler.postDelayed(singleTapRunnable!!, 300L)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        ball.setOnLongClickListener {
            vibrateTick(ball)
            toggleMenu()
            true
        }

        ballView = ball
        ballParams = lp
        runCatching { wm.addView(ball, lp) }
        wakeAndScheduleDim()
    }

    private fun animateOrbToEdge(ball: View, lp: WindowManager.LayoutParams, targetX: Int) {
        snapAnimator?.cancel()
        if (reduceMotion() || lp.x == targetX) {
            lp.x = targetX
            runCatching { wm.updateViewLayout(ball, lp) }
            repositionRefinePill()
            return
        }
        snapAnimator = ValueAnimator.ofInt(lp.x, targetX).apply {
            duration = 210L
            interpolator = DecelerateInterpolator(2.2f)
            addUpdateListener {
                lp.x = it.animatedValue as Int
                runCatching { wm.updateViewLayout(ball, lp) }
                repositionRefinePill()
            }
            start()
        }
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
                setPadding(dp(13f), dp(7f), dp(13f), dp(7f))
                elevation = dp(7f).toFloat()
                attachPressScale(this, 0.93f)
                setOnClickListener {
                    vibrateTick(this)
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
                if (!reduceMotion()) {
                    it.alpha = 0f
                    it.scaleX = 0.85f
                    it.scaleY = 0.85f
                    it.animate().alpha(1f).scaleX(1f).scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(OvershootInterpolator(1.1f))
                        .start()
                }
                refinePillParams = lp
                refinePillView = it
                runCatching { wm.addView(it, lp) }
            }

            val (txt, fg, bg, stroke) = when (state) {
                RefinePillState.REFINING -> Quad(
                    labelOverride ?: "精译中…",
                    Color.rgb(218, 224, 236),
                    Color.argb(236, 26, 30, 38),
                    Color.argb(95, 155, 182, 222)
                )
                RefinePillState.READY_DRAFT -> Quad(
                    labelOverride ?: "精 ✓",
                    Color.rgb(228, 250, 240),
                    Color.argb(244, 22, 74, 54),
                    Color.argb(180, 122, 198, 158)
                )
                RefinePillState.SHOWING_REFINED -> Quad(
                    labelOverride ?: "切回粗译",
                    Color.rgb(220, 232, 252),
                    Color.argb(238, 31, 56, 94),
                    Color.argb(165, 155, 182, 222)
                )
                RefinePillState.HIDDEN -> Quad("", Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT)
            }
            pill.text = txt
            pill.setTextColor(fg)
            pill.background = pillBg(bg, 18f, stroke, 0.9f)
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
        handler.post {
            val view = overlayView ?: return@post
            val updated = view.bubbles.map { cur ->
                val ref = map[cur.id]?.refinedText
                if (!ref.isNullOrBlank()) {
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
                if (!reduceMotion()) {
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
                val old = statusView ?: return@post
                statusView = null
                if (reduceMotion()) {
                    runCatching { wm.removeView(old) }
                } else {
                    old.animate().alpha(0f).translationY(-dp(8f).toFloat()).setDuration(140L)
                        .withEndAction { runCatching { wm.removeView(old) } }
                        .start()
                }
                return@post
            }
            val tv = statusView ?: TextView(context).apply {
                setTextColor(Color.rgb(242, 240, 236))
                textSize = 12.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
                elevation = dp(8f).toFloat()
                background = pillBg(Color.argb(238, 28, 28, 26), 19f, Color.argb(58, 255, 255, 255), 0.7f)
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
                if (!reduceMotion()) {
                    it.alpha = 0f
                    it.translationY = -dp(10f).toFloat()
                    it.animate().alpha(1f).translationY(0f).setDuration(200L)
                        .setInterpolator(DecelerateInterpolator(2f))
                        .start()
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
            view.isFullScreenOverlay = true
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

    /**
     * Redesigned orb-anchored pop-out control card matching the main app's
     * Editorial Paper & Ink + mochi-compose aesthetic:
     * - Concentric 24dp card -> 12dp inner pills
     * - Compact header + primary translate CTA + 2-column area actions
     * - 3x2 style chip grid & 3-segment reading order bar (all visible at one glance!)
     * - Spring scale/fade pop-out from the orb's side + Android 12+ optional backdrop blur
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun toggleMenu() {
        if (menuView != null) {
            dismissMenu()
            return
        }
        handler.removeCallbacks(dimBallRunnable)
        ballView?.animate()?.alpha(1f)?.setDuration(100L)?.start()

        val cardBg = Color.argb(232, 28, 28, 30)
        val surfacePill = Color.argb(255, 44, 44, 46)
        val strokeSubtle = Color.argb(46, 255, 255, 255)
        val accentFill = Color.rgb(10, 132, 255)
        val accentTintBg = Color.argb(255, 20, 42, 74)
        val accentStroke = Color.argb(165, 64, 156, 255)
        val textPrimary = Color.rgb(255, 255, 255)
        val textSecondary = Color.rgb(152, 152, 159)
        val textAccent = Color.rgb(112, 184, 255)
        val textDanger = Color.rgb(255, 69, 58)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15f), dp(14f), dp(15f), dp(12f))
            elevation = dp(18f).toFloat()
            background = pillBg(cardBg, 28f, Color.argb(78, 255, 255, 255), 0.9f)
        }

        fun makePillButton(
            label: String,
            bgColor: Int,
            fgColor: Int,
            strokeColor: Int = Color.TRANSPARENT,
            strokeDp: Float = 0f,
            bold: Boolean = false,
            textSp: Float = 13f,
            heightDp: Float = 40f,
            radiusDp: Float = 12f,
            action: () -> Unit
        ): TextView = TextView(context).apply {
            text = label
            setTextColor(fgColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(heightDp)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
            background = pillBg(bgColor, radiusDp, strokeColor, strokeDp)
            attachPressScale(this, 0.945f)
            setOnClickListener {
                vibrateTick(this)
                dismissMenu()
                action()
            }
        }

        fun sectionLabel(label: String): TextView = TextView(context).apply {
            text = label
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(3f), dp(8f), dp(3f), dp(5f))
        }

        fun addSpacer(heightDp: Float) {
            card.addView(View(context), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp)))
        }

        fun addHairline(topDp: Float = 8f, bottomDp: Float = 6f) {
            val line = View(context).apply { setBackgroundColor(Color.argb(34, 255, 255, 255)) }
            card.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = dp(topDp)
                bottomMargin = dp(bottomDp)
            })
        }

        // 1. Header Row
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(context).apply {
            text = "漫译"
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val statusBadge = TextView(context).apply {
            val active = hasLastResult && isOverlayVisible
            text = when {
                active -> "已译"
                hasLastResult -> "已隐藏"
                else -> "待命"
            }
            setTextColor(if (active) Color.rgb(142, 214, 176) else textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(8f), dp(2.5f), dp(8f), dp(2.5f))
            background = pillBg(
                if (active) Color.argb(255, 31, 56, 43) else Color.argb(255, 42, 42, 39),
                12f
            )
        }
        val closeBtn = TextView(context).apply {
            text = "×"
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            background = pillBg(Color.argb(255, 40, 40, 37), 16f)
            attachPressScale(this, 0.90f)
            setOnClickListener {
                vibrateTick(this)
                dismissMenu()
            }
        }
        header.addView(titleTv)
        header.addView(statusBadge, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(8f) })
        header.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(30f), dp(30f)))
        card.addView(header)
        addSpacer(10f)

        // 2. Primary Hero Action
        card.addView(
            makePillButton(
                label = "立即翻译（也可双击悬浮球）",
                bgColor = accentFill,
                fgColor = Color.rgb(244, 247, 252),
                strokeColor = Color.argb(120, 180, 206, 244),
                strokeDp = 0.7f,
                bold = true,
                textSp = 13.5f,
                heightDp = 44f,
                radiusDp = 13f
            ) { onDoubleTapTranslate() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44f))
        )
        addSpacer(8f)

        // 3. Area Actions (2-column pill row)
        val areaRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        areaRow.addView(
            makePillButton(
                label = "框定范围",
                bgColor = accentTintBg,
                fgColor = textAccent,
                strokeColor = accentStroke,
                strokeDp = 0.7f,
                bold = true,
                textSp = 12.5f,
                heightDp = 38f,
                radiusDp = 11.5f
            ) {
                showRegionSelector(hint = "拖动框定翻译范围（自动识别多处，轻点取消）") { rect ->
                    onAreaSelectTranslate(rect)
                }
            },
            LinearLayout.LayoutParams(0, dp(38f), 1f).apply { marginEnd = dp(4f) }
        )
        areaRow.addView(
            makePillButton(
                label = "框选补译",
                bgColor = surfacePill,
                fgColor = textPrimary,
                strokeColor = strokeSubtle,
                strokeDp = 0.6f,
                bold = false,
                textSp = 12.5f,
                heightDp = 38f,
                radiusDp = 11.5f
            ) {
                showRegionSelector(hint = "拖动框选漏译气泡 / 旁白（轻点取消）") { rect ->
                    onRegionSelectTranslate(rect)
                }
            },
            LinearLayout.LayoutParams(0, dp(38f), 1f).apply { marginStart = dp(4f) }
        )
        card.addView(areaRow)

        // 4. Conditional Overlay Visibility Row
        if (hasLastResult) {
            addSpacer(7f)
            val visRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            visRow.addView(
                makePillButton(
                    label = if (isOverlayVisible) "隐藏看原图" else "显示译文",
                    bgColor = surfacePill,
                    fgColor = textPrimary,
                    strokeColor = strokeSubtle,
                    strokeDp = 0.6f,
                    textSp = 12f,
                    heightDp = 36f,
                    radiusDp = 11f
                ) {
                    if (isOverlayVisible) hideTranslationOverlay() else showTranslationOverlayOnly()
                },
                LinearLayout.LayoutParams(0, dp(36f), 1f).apply { marginEnd = dp(4f) }
            )
            visRow.addView(
                makePillButton(
                    label = "清除译文",
                    bgColor = Color.argb(255, 52, 34, 34),
                    fgColor = textDanger,
                    strokeColor = Color.argb(72, 230, 150, 150),
                    strokeDp = 0.6f,
                    textSp = 12f,
                    heightDp = 36f,
                    radiusDp = 11f
                ) { clearTranslationOverlay() },
                LinearLayout.LayoutParams(0, dp(36f), 1f).apply { marginStart = dp(4f) }
            )
            card.addView(visRow)
        }

        // 5. Compact 3x2 Translation Style Grid (all 6 visible without scrolling)
        card.addView(sectionLabel("翻译风格"))
        TranslationStyle.entries.chunked(3).forEachIndexed { rIdx, rowStyles ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            rowStyles.forEachIndexed { cIdx, st ->
                val selected = currentTranslationStyle == st
                row.addView(
                    makePillButton(
                        label = st.shortName,
                        bgColor = if (selected) accentTintBg else surfacePill,
                        fgColor = if (selected) textAccent else Color.rgb(206, 202, 194),
                        strokeColor = if (selected) accentStroke else strokeSubtle,
                        strokeDp = if (selected) 0.9f else 0.5f,
                        bold = selected,
                        textSp = 12f,
                        heightDp = 36f,
                        radiusDp = 10.5f
                    ) { onSwitchTranslationStyle(st) },
                    LinearLayout.LayoutParams(0, dp(36f), 1f).apply {
                        if (cIdx > 0) marginStart = dp(3.5f)
                        if (cIdx < rowStyles.lastIndex) marginEnd = dp(3.5f)
                    }
                )
            }
            card.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (rIdx > 0) topMargin = dp(6f)
            })
        }

        // 6. Segmented Reading Order Bar (matches SegmentedPillRow from main app)
        card.addView(sectionLabel("阅读序"))
        val segTrack = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
            background = pillBg(Color.argb(255, 16, 16, 14), 12f, Color.argb(30, 255, 255, 255), 0.5f)
        }
        val orderModes = listOf(ComicMode.WEBTOON_KR, ComicMode.MANGA_JP, ComicMode.COMIC_EN)
        orderModes.forEach { mode ->
            val selected = currentComicMode == mode
            val seg = TextView(context).apply {
                text = mode.shortName
                setTextColor(if (selected) textPrimary else textSecondary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create(Typeface.SANS_SERIF, if (selected) Typeface.BOLD else Typeface.NORMAL)
                gravity = Gravity.CENTER
                maxLines = 1
                background = if (selected) {
                    pillBg(Color.argb(255, 52, 52, 48), 9f, Color.argb(58, 255, 255, 255), 0.6f)
                } else null
                attachPressScale(this, 0.94f)
                setOnClickListener {
                    vibrateTick(this)
                    dismissMenu()
                    onSwitchComicMode(mode)
                }
            }
            segTrack.addView(seg, LinearLayout.LayoutParams(0, dp(32f), 1f))
        }
        card.addView(segTrack)

        // 7. Quick Lang & FreeText Style Row
        addSpacer(8f)
        val quickRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        quickRow.addView(
            makePillButton(
                label = "自动识别→中",
                bgColor = surfacePill,
                fgColor = Color.rgb(214, 210, 202),
                strokeColor = strokeSubtle,
                strokeDp = 0.5f,
                textSp = 11.5f,
                heightDp = 34f,
                radiusDp = 10f
            ) { onSetAutoLang() },
            LinearLayout.LayoutParams(0, dp(34f), 1f).apply { marginEnd = dp(3.5f) }
        )
        quickRow.addView(
            makePillButton(
                label = if (currentFreeTextStyle == FreeTextStyle.OUTLINE_TEXT) "彩底：描边" else "彩底：磨砂",
                bgColor = surfacePill,
                fgColor = Color.rgb(214, 210, 202),
                strokeColor = strokeSubtle,
                strokeDp = 0.5f,
                textSp = 11.5f,
                heightDp = 34f,
                radiusDp = 10f
            ) {
                val next = if (currentFreeTextStyle == FreeTextStyle.OUTLINE_TEXT) {
                    FreeTextStyle.FROSTED_PILL
                } else FreeTextStyle.OUTLINE_TEXT
                onSwitchFreeTextStyle(next)
            },
            LinearLayout.LayoutParams(0, dp(34f), 1f).apply { marginStart = dp(3.5f) }
        )
        card.addView(quickRow)

        // 8. Footer Utility Row
        addHairline(topDp = 10f, bottomDp = 6f)
        val footer = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        footer.addView(
            makePillButton(
                label = "打开主界面",
                bgColor = Color.TRANSPARENT,
                fgColor = textPrimary,
                textSp = 12.5f,
                heightDp = 36f,
                radiusDp = 10f
            ) { onOpenMainApp() },
            LinearLayout.LayoutParams(0, dp(36f), 1f)
        )
        footer.addView(
            View(context).apply { setBackgroundColor(Color.argb(34, 255, 255, 255)) },
            LinearLayout.LayoutParams(1, dp(18f)).apply { gravity = Gravity.CENTER_VERTICAL }
        )
        footer.addView(
            makePillButton(
                label = "关闭悬浮球",
                bgColor = Color.TRANSPARENT,
                fgColor = textDanger,
                textSp = 12.5f,
                heightDp = 36f,
                radiusDp = 10f
            ) { onStopService() },
            LinearLayout.LayoutParams(0, dp(36f), 1f)
        )
        card.addView(footer)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(card)
        }

        // Compute anchored pop-out position next to the floating orb
        val (sw, sh) = screenSize()
        val menuW = dp(286f).coerceAtMost(sw - dp(24f))
        scroll.measure(
            View.MeasureSpec.makeMeasureSpec(menuW, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(sh - dp(96f), View.MeasureSpec.AT_MOST)
        )
        val menuH = scroll.measuredHeight.coerceIn(dp(260f), sh - dp(96f))
        val bp = ballParams
        val ballSize = dp(48f)
        val orbOnRight = bp == null || (bp.x + ballSize / 2 >= sw / 2)
        val anchorX = if (orbOnRight) {
            (sw - menuW - dp(12f)).coerceAtLeast(dp(12f))
        } else {
            dp(12f)
        }
        val desiredY = if (bp != null) (bp.y + ballSize / 2 - menuH / 2) else ((sh - menuH) / 2)
        val anchorY = desiredY.coerceIn(dp(44f), (sh - menuH - dp(52f)).coerceAtLeast(dp(44f)))

        val lp = WindowManager.LayoutParams(
            menuW,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = anchorX
            y = anchorY
            applyModalBackdropBlur(this, dimAmount = 0.20f)
        }

        scroll.setOnTouchListener { _, ev ->
            if (ev.action == MotionEvent.ACTION_OUTSIDE) {
                dismissMenu()
                true
            } else false
        }

        if (!reduceMotion()) {
            val slideDx = if (orbOnRight) dp(14f).toFloat() else -dp(14f).toFloat()
            scroll.pivotX = if (orbOnRight) menuW.toFloat() else 0f
            scroll.pivotY = if (bp != null) (bp.y + ballSize / 2f - anchorY).coerceIn(dp(24f).toFloat(), menuH - dp(24f).toFloat()) else menuH * 0.5f
            scroll.alpha = 0f
            scroll.scaleX = 0.86f
            scroll.scaleY = 0.86f
            scroll.translationX = slideDx
            scroll.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationX(0f)
                .setDuration(230L)
                .setInterpolator(OvershootInterpolator(1.06f))
                .start()
        }

        menuView = scroll
        runCatching { wm.addView(scroll, lp) }
    }

    private fun dismissMenu() {
        val old = menuView ?: return
        menuView = null
        if (reduceMotion()) {
            runCatching { wm.removeView(old) }
        } else {
            old.animate().cancel()
            old.animate()
                .alpha(0f)
                .scaleX(0.92f)
                .scaleY(0.92f)
                .setDuration(130L)
                .setInterpolator(AccelerateInterpolator())
                .withEndAction { runCatching { wm.removeView(old) } }
                .start()
        }
        wakeAndScheduleDim()
    }

    private fun showInspector(bubble: TranslatedBubble) {
        dismissInspector()
        val surfacePill = Color.argb(255, 44, 44, 46)
        val strokeSubtle = Color.argb(48, 255, 255, 255)
        val accentFill = Color.rgb(10, 132, 255)
        val textPrimary = Color.rgb(255, 255, 255)
        val textSecondary = Color.rgb(152, 152, 159)

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(16f), dp(18f), dp(14f))
            elevation = dp(18f).toFloat()
            background = pillBg(Color.argb(238, 28, 28, 30), 28f, Color.argb(78, 255, 255, 255), 0.9f)
        }
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tierTag = if (bubble.tier == TranslationTier.REFINED) "精译" else "粗译"
        val title = TextView(context).apply {
            text = "气泡 #${bubble.id} · OCR ${(bubble.ocrConfidence * 100).toInt()}%"
            setTextColor(Color.rgb(186, 206, 238))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val badge = TextView(context).apply {
            text = tierTag
            setTextColor(if (bubble.tier == TranslationTier.REFINED) Color.rgb(142, 214, 176) else textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
            background = pillBg(
                if (bubble.tier == TranslationTier.REFINED) Color.argb(255, 31, 56, 43) else surfacePill,
                10f
            )
        }
        titleRow.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(badge)

        val srcTv = TextView(context).apply {
            text = bubble.sourceText
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            background = pillBg(Color.argb(255, 34, 34, 31), 12f, strokeSubtle, 0.5f)
        }
        val editTarget = EditText(context).apply {
            setText(bubble.translatedText)
            setTextColor(textPrimary)
            setHintTextColor(Color.GRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = pillBg(Color.argb(255, 19, 19, 17), 12f, Color.argb(65, 155, 182, 222), 0.7f)
        }

        fun chipBtn(
            label: String,
            bg: Int,
            fg: Int,
            stroke: Int = Color.TRANSPARENT,
            bold: Boolean = false,
            onClick: () -> Unit
        ): TextView = TextView(context).apply {
            text = label
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            gravity = Gravity.CENTER
            minHeight = dp(38f)
            setPadding(dp(10f), dp(7f), dp(10f), dp(7f))
            background = pillBg(bg, 11f, stroke, if (stroke != Color.TRANSPARENT) 0.6f else 0f)
            attachPressScale(this, 0.945f)
            setOnClickListener {
                vibrateTick(this)
                onClick()
            }
        }

        val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(
            chipBtn("重译", surfacePill, textPrimary, strokeSubtle) {
                onRetranslateBubble(bubble) { newText ->
                    editTarget.setText(newText)
                    val cur = overlayView?.bubbles ?: return@onRetranslateBubble
                    overlayView?.bubbles = cur.map { if (it.id == bubble.id) it.copy(translatedText = newText) else it }
                }
            },
            LinearLayout.LayoutParams(0, dp(38f), 1f).apply { marginEnd = dp(4f) }
        )
        val isDraft = bubble.tier == TranslationTier.DRAFT
        row1.addView(
            chipBtn(if (isDraft) "精译" else "润色", accentFill, Color.rgb(244, 247, 252), Color.argb(120, 180, 206, 244), bold = true) {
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
            },
            LinearLayout.LayoutParams(0, dp(38f), 1f).apply { marginStart = dp(4f); marginEnd = dp(4f) }
        )
        row1.addView(
            chipBtn("存术语", Color.argb(255, 31, 56, 43), Color.rgb(214, 246, 228), Color.argb(110, 122, 198, 158), bold = true) {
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
            },
            LinearLayout.LayoutParams(0, dp(38f), 1f).apply { marginStart = dp(4f) }
        )

        val row2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(
            chipBtn("隐藏此框", Color.argb(255, 52, 34, 34), Color.rgb(230, 150, 150), Color.argb(66, 230, 150, 150)) {
                val cur = overlayView?.bubbles ?: emptyList()
                overlayView?.bubbles = cur.filterNot { it.id == bubble.id }
                dismissInspector()
            },
            LinearLayout.LayoutParams(0, dp(36f), 1f).apply { marginEnd = dp(4f) }
        )
        row2.addView(
            chipBtn("关闭", surfacePill, textSecondary, strokeSubtle) { dismissInspector() },
            LinearLayout.LayoutParams(0, dp(36f), 1f).apply { marginStart = dp(4f) }
        )

        card.addView(titleRow)
        card.addView(srcTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
        card.addView(editTarget, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })
        card.addView(row1, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12f) })
        card.addView(row2, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f) })

        val lp = WindowManager.LayoutParams(
            (screenSize().first * 0.88f).toInt().coerceAtMost(dp(380f)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            applyModalBackdropBlur(this, dimAmount = 0.24f)
        }
        if (!reduceMotion()) {
            card.alpha = 0f
            card.scaleX = 0.90f
            card.scaleY = 0.90f
            card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(220L)
                .setInterpolator(OvershootInterpolator(1.06f))
                .start()
        }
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
            view.isFullScreenOverlay = true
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
        val old = inspectorView ?: return
        inspectorView = null
        if (reduceMotion()) {
            runCatching { wm.removeView(old) }
        } else {
            old.animate().cancel()
            old.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f)
                .setDuration(120L)
                .setInterpolator(AccelerateInterpolator())
                .withEndAction { runCatching { wm.removeView(old) } }
                .start()
        }
    }

    fun destroy() {
        spinAnimator?.cancel()
        spinAnimator = null
        snapAnimator?.cancel()
        snapAnimator = null
        handler.removeCallbacksAndMessages(null)
        menuView?.let { runCatching { wm.removeView(it) } }
        menuView = null
        inspectorView?.let { runCatching { wm.removeView(it) } }
        inspectorView = null
        dismissRegionSelector()
        clearTranslationOverlay()
        setRefinePillState(RefinePillState.HIDDEN)
        statusView?.let { runCatching { wm.removeView(it) } }
        statusView = null
        ballView?.let { runCatching { wm.removeView(it) } }
        ballView = null
    }

    /**
     * Minimal hardware-like floating disc (charcoal slate fill, subtle top rim, sweep progress ring when translating).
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

            // Solid restrained disc matching Mochi iOS 26 palette
            paint.style = Paint.Style.FILL
            paint.shader = null
            paint.color = when (orbState) {
                BallState.IDLE -> Color.argb(226, 28, 28, 30)
                BallState.TRANSLATING -> Color.argb(244, 10, 132, 255)
                BallState.DONE -> Color.argb(244, 48, 209, 88)
            }
            canvas.drawCircle(cx, cy, r, paint)

            // Subtle liquid-glass top specular crescent sheen
            paint.shader = android.graphics.LinearGradient(
                cx, cy - r, cx, cy + r * 0.25f,
                Color.argb(95, 255, 255, 255),
                Color.TRANSPARENT,
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r * 0.94f, paint)
            paint.shader = null

            // Crisp specular hairline rim
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = r * 0.06f
            paint.color = Color.argb(140, 255, 255, 255)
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
