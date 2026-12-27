package com.mangalens.app.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.mangalens.app.MainActivity
import com.mangalens.app.MangaLensApp
import com.mangalens.app.R
import com.mangalens.app.core.BitmapUtils
import com.mangalens.app.core.TranslationTier
import com.mangalens.app.engine.LlamaBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ScreenCaptureService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var overlayManager: FloatingOverlayManager? = null
    private var translateJob: Job? = null
    private var refineJob: Job? = null
    private var activeSessionId: Long = 0L
    private var scrollWatchJob: Job? = null
    private var lastOverlayBaselineLuma: ByteArray? = null
    private var lastSettledLuma: ByteArray? = null
    private var sawScrollMotion: Boolean = false
    private var overlayShownAtMs: Long = 0L
    private var consecutiveScrollDiffs: Int = 0
    private var screenW = 1080
    private var screenH = 2400
    private var densityDpi = 420

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        captureThread = HandlerThread("MangaLensCapture").apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        val dm = DisplayMetrics()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        screenW = dm.widthPixels
        screenH = dm.heightPixels
        densityDpi = dm.densityDpi

        val app = application as MangaLensApp
        overlayManager = FloatingOverlayManager(
            context = this,
            onDoubleTapTranslate = { triggerScreenTranslate() },
            onSwitchComicMode = { mode ->
                app.settingsStore.switchComicMode(mode)
                overlayManager?.updateStyle(mode, app.settingsStore.current.layoutStyle, app.settingsStore.current.translationStyle)
                overlayManager?.showStatus("已切换：${mode.shortName}模式")
            },
            onSwitchTranslationStyle = { style ->
                app.settingsStore.update { it.copy(translationStyle = style) }
                overlayManager?.updateStyle(app.settingsStore.current.comicMode, app.settingsStore.current.layoutStyle, style)
                overlayManager?.showStatus("翻译风格：${style.displayName}")
            },
            onSetAutoLang = {
                app.settingsStore.update { it.copy(sourceLang = com.mangalens.app.core.Lang.AUTO, targetLang = com.mangalens.app.core.Lang.ZH_HANS) }
                overlayManager?.showStatus("自动识别 → 简体中文")
            },
            onSwitchFreeTextStyle = { fts ->
                app.settingsStore.update { it.copy(freeTextStyle = fts) }
                val cur = app.settingsStore.current
                overlayManager?.updateStyle(cur.comicMode, cur.layoutStyle, cur.translationStyle, fts, cur.dimIdleBall)
                overlayManager?.showStatus("彩底文字：${fts.displayName}")
            },
            onAreaSelectTranslate = { areaRect -> triggerAreaTranslate(areaRect) },
            onRegionSelectTranslate = { regionRect -> triggerRegionTranslate(regionRect) },
            onRetranslateBubble = { bubble, onDone ->
                scope.launch {
                    val text = app.pipeline.retranslateSingle(bubble.sourceText, app.settingsStore.current)
                    onDone(text)
                }
            },
            onRefineBubble = { bubble, onDone ->
                scope.launch {
                    overlayManager?.showStatus("正在基于原文精译该句…")
                    val text = app.pipeline.refineSingleFromSource(bubble.sourceText, app.settingsStore.current)
                    overlayManager?.showStatus(null)
                    onDone(text)
                }
            },
            onPolishBubble = { bubble, draft, onDone ->
                scope.launch {
                    val text = app.pipeline.polishSingle(bubble.sourceText, draft, app.settingsStore.current)
                    onDone(text)
                }
            },
            onToggleRefineTier = {
                val om = overlayManager ?: return@FloatingOverlayManager
                if (!om.hasRefinedAvailable()) return@FloatingOverlayManager
                val nextTier = if (om.currentTier() == TranslationTier.REFINED) {
                    TranslationTier.DRAFT
                } else TranslationTier.REFINED
                om.switchAllTier(nextTier)
                om.setRefinePillState(
                    if (nextTier == TranslationTier.REFINED) FloatingOverlayManager.RefinePillState.SHOWING_REFINED
                    else FloatingOverlayManager.RefinePillState.READY_DRAFT
                )
                om.showStatus(if (nextTier == TranslationTier.REFINED) "已切换精译" else "已切回粗译")
                scope.launch {
                    delay(1200L)
                    overlayManager?.showStatus(null)
                }
            },
            onCancelRefine = {
                refineJob?.cancel()
                refineJob = null
                app.pipeline.cancelActiveSession()
                overlayManager?.setRefinePillState(FloatingOverlayManager.RefinePillState.HIDDEN)
                overlayManager?.showStatus("已取消后台精译")
                scope.launch {
                    delay(1200L)
                    overlayManager?.showStatus(null)
                }
            },
            onAddGlossary = { src, tgt -> app.settingsStore.addGlossary(src, tgt) },
            onOpenMainApp = {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                })
            },
            onStopService = { stopSelf() }
        )
        val sInit = app.settingsStore.current
        overlayManager?.updateStyle(
            sInit.comicMode,
            sInit.layoutStyle,
            sInit.translationStyle,
            sInit.freeTextStyle,
            sInit.dimIdleBall
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_FREE_MEM -> {
                scope.launch {
                    LlamaBridge.unload()
                    overlayManager?.showStatus("已释放翻译模型内存")
                    delay(1500)
                    overlayManager?.showStatus(null)
                }
                return START_STICKY
            }
            ACTION_TRIGGER_TRANSLATE -> {
                triggerScreenTranslate()
                return START_STICKY
            }
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode == Activity.RESULT_OK && resultData != null) {
            setupProjection(resultCode, resultData)
            overlayManager?.showFloatingBall()
            _isRunning.value = true
            startScrollWatcher()
        } else {
            Log.e(TAG, "Missing MediaProjection grant")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun setupProjection(resultCode: Int, resultData: Intent) {
        releaseProjection()
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = mpm.getMediaProjection(resultCode, resultData) ?: return
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "MediaProjection stopped by system")
                stopSelf()
            }
        }, captureHandler)

        val reader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        val vd = mp.createVirtualDisplay(
            "MangaLensDisplay",
            screenW, screenH, densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, captureHandler
        )
        projection = mp
        imageReader = reader
        virtualDisplay = vd
    }

    private fun grabLatestFrame(): Bitmap? {
        val reader = imageReader ?: return null
        val image = reader.acquireLatestImage() ?: return null
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val padded = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            padded.copyPixelsFromBuffer(buffer)
            if (rowPadding == 0) padded
            else {
                val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
                padded.recycle()
                cropped
            }
        } finally {
            image.close()
        }
    }

    fun triggerScreenTranslate() {
        if (translateJob?.isActive == true) {
            overlayManager?.showStatus("正在翻译当前页…")
            return
        }
        val appRef = application as MangaLensApp
        // Cancel any lingering background refine from previous page immediately
        refineJob?.cancel()
        refineJob = null
        appRef.pipeline.cancelActiveSession()
        overlayManager?.setRefinePillState(FloatingOverlayManager.RefinePillState.HIDDEN)

        translateJob = scope.launch {
            val app = appRef
            val settings = app.settingsStore.current
            val sessionId = app.pipeline.nextSessionId()
            activeSessionId = sessionId
            overlayManager?.updateStyle(
                settings.comicMode,
                settings.layoutStyle,
                settings.translationStyle,
                settings.freeTextStyle,
                settings.dimIdleBall
            )

            // Hide ball & old overlay briefly so capture gets clean manga pixels
            lastOverlayBaselineLuma = null
            consecutiveScrollDiffs = 0
            overlayManager?.hideTranslationOverlay()
            overlayManager?.setBallVisible(false)
            delay(90L)

            val frame = grabLatestFrame()
            overlayManager?.setBallVisible(true)
            overlayManager?.setBallState(FloatingOverlayManager.BallState.TRANSLATING)
            if (frame == null) {
                overlayManager?.setBallState(FloatingOverlayManager.BallState.IDLE)
                overlayManager?.showStatus("截屏帧获取失败，请再试一次")
                delay(1500)
                overlayManager?.showStatus(null)
                return@launch
            }

            val fw = frame.width
            val fh = frame.height
            overlayManager?.showStatus("正在定位气泡与文字…")

            val result = app.pipeline.translatePage(
                bitmap = frame,
                settings = settings,
                useCache = true,
                sessionId = sessionId,
                onProgress = { msg -> overlayManager?.showStatus(msg) },
                onPartialResult = { partial ->
                    // Show early bubbles immediately while remaining chunks finish translating!
                    overlayShownAtMs = System.currentTimeMillis()
                    overlayManager?.renderResult(
                        partial, fw, fh, settings.showOriginalBorderHint, isPartial = true
                    )
                }
            )
            frame.recycle()

            overlayManager?.setBallState(FloatingOverlayManager.BallState.DONE)
            overlayShownAtMs = System.currentTimeMillis()
            overlayManager?.renderResult(
                result, fw, fh, settings.showOriginalBorderHint, isPartial = false
            )

            // Dual-track concurrent Phase 2: launch GGUF refined pass right after fast draft renders
            result.preparedForRefine?.let { prepared ->
                launchBackgroundRefine(app, settings, sessionId, prepared)
            }

            // CRITICAL FIX: Wait for SurfaceFlinger to composite the new translation overlay,
            // THEN capture the post-overlay frame as the scroll-watcher baseline so the overlay
            // NEVER mistakes its own white masks for a page turn and vanishes!
            delay(380L)
            captureOverlayBaseline()
            delay(1200L)
            overlayManager?.setBallState(FloatingOverlayManager.BallState.IDLE)
        }
    }

    private fun launchBackgroundRefine(
        app: MangaLensApp,
        settings: com.mangalens.app.core.AppSettings,
        sessionId: Long,
        prepared: com.mangalens.app.core.PreparedPageContext
    ) {
        if (activeSessionId != sessionId) return
        overlayManager?.setRefinePillState(FloatingOverlayManager.RefinePillState.REFINING)
        refineJob = scope.launch {
            val refined = app.pipeline.refinePreparedPage(
                prepared = prepared,
                settings = settings,
                onProgress = { msg ->
                    if (activeSessionId == sessionId) {
                        overlayManager?.setRefinePillState(
                            FloatingOverlayManager.RefinePillState.REFINING,
                            labelOverride = if (msg.contains("加载")) "精译加载中…" else "精译中…"
                        )
                    }
                }
            )
            if (refined != null && activeSessionId == sessionId) {
                val auto = settings.autoSwitchToRefined
                overlayManager?.mergeRefinedResults(refined.bubbles, autoSwitch = auto)
                overlayManager?.setRefinePillState(
                    if (auto) FloatingOverlayManager.RefinePillState.SHOWING_REFINED
                    else FloatingOverlayManager.RefinePillState.READY_DRAFT
                )
                overlayManager?.showStatus(
                    if (auto) "已自动切换精译（点「切回粗译」对比）"
                    else "精译已就绪，点「精 ✓」零等待切换"
                )
                delay(1800L)
                overlayManager?.showStatus(null)
            } else if (activeSessionId == sessionId) {
                overlayManager?.setRefinePillState(FloatingOverlayManager.RefinePillState.HIDDEN)
            }
        }
    }

    private fun triggerAreaTranslate(screenRect: android.graphics.RectF) {
        if (translateJob?.isActive == true) {
            overlayManager?.showStatus("正在翻译当前区域…")
            return
        }
        val appRef = application as MangaLensApp
        refineJob?.cancel()
        refineJob = null
        appRef.pipeline.cancelActiveSession()
        overlayManager?.setRefinePillState(FloatingOverlayManager.RefinePillState.HIDDEN)

        translateJob = scope.launch {
            val app = appRef
            val settings = app.settingsStore.current
            val sessionId = app.pipeline.nextSessionId()
            activeSessionId = sessionId
            overlayManager?.updateStyle(
                settings.comicMode,
                settings.layoutStyle,
                settings.translationStyle,
                settings.freeTextStyle,
                settings.dimIdleBall
            )

            lastOverlayBaselineLuma = null
            consecutiveScrollDiffs = 0
            overlayManager?.hideTranslationOverlay()
            overlayManager?.setBallVisible(false)
            delay(85L)

            val frame = grabLatestFrame()
            overlayManager?.setBallVisible(true)
            overlayManager?.setBallState(FloatingOverlayManager.BallState.TRANSLATING)
            if (frame == null) {
                overlayManager?.setBallState(FloatingOverlayManager.BallState.IDLE)
                overlayManager?.showStatus("截屏帧获取失败，请再试一次")
                delay(1500)
                overlayManager?.showStatus(null)
                return@launch
            }

            val fw = frame.width
            val fh = frame.height
            val sx = fw.toFloat() / screenW.coerceAtLeast(1)
            val sy = fh.toFloat() / screenH.coerceAtLeast(1)
            val bmpRect = android.graphics.RectF(
                screenRect.left * sx,
                screenRect.top * sy,
                screenRect.right * sx,
                screenRect.bottom * sy
            )
            overlayManager?.showStatus("正在翻译框定范围…")

            val result = app.pipeline.translateArea(
                bitmap = frame,
                region = bmpRect,
                settings = settings,
                sessionId = sessionId,
                onProgress = { msg -> overlayManager?.showStatus(msg) },
                onPartialResult = { partial ->
                    overlayShownAtMs = System.currentTimeMillis()
                    overlayManager?.renderResult(
                        partial, fw, fh, settings.showOriginalBorderHint, isPartial = true
                    )
                }
            )
            frame.recycle()

            overlayManager?.setBallState(FloatingOverlayManager.BallState.DONE)
            overlayShownAtMs = System.currentTimeMillis()
            overlayManager?.renderResult(
                result, fw, fh, settings.showOriginalBorderHint, isPartial = false
            )

            result.preparedForRefine?.let { prepared ->
                launchBackgroundRefine(app, settings, sessionId, prepared)
            }

            delay(380L)
            captureOverlayBaseline()
            delay(1200L)
            overlayManager?.setBallState(FloatingOverlayManager.BallState.IDLE)
        }
    }

    private fun triggerRegionTranslate(screenRect: android.graphics.RectF) {
        if (translateJob?.isActive == true) {
            overlayManager?.showStatus("请等待当前翻译完成")
            return
        }
        translateJob = scope.launch {
            val app = application as MangaLensApp
            val settings = app.settingsStore.current
            overlayManager?.setBallVisible(false)
            delay(80L)
            val frame = grabLatestFrame()
            overlayManager?.setBallVisible(true)
            overlayManager?.setBallState(FloatingOverlayManager.BallState.TRANSLATING)
            if (frame == null) {
                overlayManager?.setBallState(FloatingOverlayManager.BallState.IDLE)
                overlayManager?.showStatus("截屏帧获取失败，请再试一次")
                return@launch
            }
            val fw = frame.width
            val fh = frame.height
            val sx = fw.toFloat() / screenW.coerceAtLeast(1)
            val sy = fh.toFloat() / screenH.coerceAtLeast(1)
            val bmpRect = android.graphics.RectF(
                screenRect.left * sx,
                screenRect.top * sy,
                screenRect.right * sx,
                screenRect.bottom * sy
            )
            overlayManager?.showStatus("正在补译框选区域…")
            val nextId = overlayManager?.nextOverlayBubbleId() ?: 99
            val added = app.pipeline.translateRegion(frame, bmpRect, settings, nextId)
            frame.recycle()

            if (added != null) {
                overlayManager?.appendBubble(added, fw, fh, settings.showOriginalBorderHint)
                overlayShownAtMs = System.currentTimeMillis()
                overlayManager?.setBallState(FloatingOverlayManager.BallState.DONE)
                overlayManager?.showStatus("已补译框选内容")
                delay(360L)
                captureOverlayBaseline()
            } else {
                overlayManager?.setBallState(FloatingOverlayManager.BallState.IDLE)
                overlayManager?.showStatus("框选区域未识别到文字")
            }
            delay(1200L)
            overlayManager?.setBallState(FloatingOverlayManager.BallState.IDLE)
            overlayManager?.showStatus(null)
        }
    }

    private fun grabMidRegionLumaZeroCopy(): ByteArray? {
        val reader = imageReader ?: return null
        val image = reader.acquireLatestImage() ?: return null
        return try {
            BitmapUtils.computeMidRegionLumaFromImage(image, 32)
        } finally {
            image.close()
        }
    }

    private fun captureOverlayBaseline() {
        val luma = grabMidRegionLumaZeroCopy() ?: return
        lastOverlayBaselineLuma = luma
        lastSettledLuma = luma
        sawScrollMotion = false
        consecutiveScrollDiffs = 0
    }

    private fun startScrollWatcher() {
        scrollWatchJob?.cancel()
        scrollWatchJob = scope.launch {
            while (isActive) {
                delay(750L)
                val app = application as MangaLensApp
                val curSettings = app.settingsStore.current
                if (!curSettings.autoClearOnScroll && !curSettings.autoTranslateOnScroll) continue
                if (translateJob?.isActive == true) continue
                val prev = lastOverlayBaselineLuma ?: lastSettledLuma
                val cur = grabMidRegionLumaZeroCopy() ?: continue

                if (lastOverlayBaselineLuma != null) {
                    // Never auto-clear during minimum reading grace period (3.2s after appearing)
                    if (System.currentTimeMillis() - overlayShownAtMs < 3200L) continue
                    val diff = BitmapUtils.meanAbsDiff(lastOverlayBaselineLuma!!, cur)
                    if (diff > 32f) {
                        consecutiveScrollDiffs++
                        if (consecutiveScrollDiffs >= 2) {
                            lastOverlayBaselineLuma = null
                            consecutiveScrollDiffs = 0
                            sawScrollMotion = true
                            lastSettledLuma = cur
                            if (curSettings.autoClearOnScroll) {
                                activeSessionId = -1L
                                refineJob?.cancel()
                                refineJob = null
                                app.pipeline.cancelActiveSession()
                                overlayManager?.clearTranslationOverlay()
                            }
                        }
                    } else {
                        consecutiveScrollDiffs = 0
                    }
                } else if (curSettings.autoTranslateOnScroll && prev != null) {
                    val moveDiff = BitmapUtils.meanAbsDiff(prev, cur)
                    if (moveDiff > 22f) {
                        sawScrollMotion = true
                        lastSettledLuma = cur
                    } else if (sawScrollMotion && moveDiff < 9f) {
                        // Scroll settled cleanly on a new screen -> trigger auto-translation!
                        sawScrollMotion = false
                        triggerScreenTranslate()
                    } else {
                        lastSettledLuma = cur
                    }
                } else {
                    lastSettledLuma = cur
                }
            }
        }
    }

    private fun releaseProjection() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        projection?.stop()
        projection = null
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )
        val freeIntent = PendingIntent.getService(
            this, 2, Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_FREE_MEM },
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, "释放内存", freeIntent)
            .addAction(0, "关闭", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        _isRunning.value = false
        scrollWatchJob?.cancel()
        translateJob?.cancel()
        refineJob?.cancel()
        (application as? MangaLensApp)?.pipeline?.cancelActiveSession()
        scope.cancel()
        overlayManager?.destroy()
        overlayManager = null
        releaseProjection()
        captureThread?.quitSafely()
        captureThread = null
    }

    companion object {
        private const val TAG = "ScreenCaptureService"
        private const val CHANNEL_ID = "mangalens_capture"
        private const val NOTIF_ID = 1001
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val ACTION_STOP = "com.mangalens.action.STOP"
        const val ACTION_FREE_MEM = "com.mangalens.action.FREE_MEM"
        const val ACTION_TRIGGER_TRANSLATE = "com.mangalens.action.TRIGGER_TRANSLATE"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_STOP
            })
        }
    }
}
