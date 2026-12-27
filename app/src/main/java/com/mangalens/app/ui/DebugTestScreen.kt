package com.mangalens.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mangalens.app.core.AppSettings
import com.mangalens.app.core.ComicMode
import com.mangalens.app.core.PipelineResult
import com.mangalens.app.core.TranslationTier
import com.mangalens.app.engine.MangaPipeline
import com.mangalens.app.service.BubbleOverlayView
import com.mangalens.app.ui.components.SegmentedPillRow
import com.mangalens.app.ui.components.StatusBadge
import com.mangalens.app.ui.theme.MochiShapes
import com.mangalens.app.ui.theme.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DebugTestScreen(
    settings: AppSettings,
    scrollState: ScrollState = rememberScrollState(),
    pipeline: MangaPipeline,
    onSwitchMode: (ComicMode) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography

    var sampleBitmap by remember { mutableStateOf(generateSampleComic(settings.comicMode)) }
    var result by remember { mutableStateOf<PipelineResult?>(null) }
    var refinedResult by remember { mutableStateOf<PipelineResult?>(null) }
    var viewTier by remember { mutableStateOf(TranslationTier.DRAFT) }
    var isRefining by remember { mutableStateOf(false) }
    var isRunning by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("当前风格：${settings.translationStyle.displayName} · 选样张或相册图片验证") }
    var showOverlay by remember { mutableStateOf(true) }

    val activeDisplayResult = if (viewTier == TranslationTier.REFINED && refinedResult != null) {
        refinedResult
    } else result

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }
                if (bmp != null) {
                    sampleBitmap = bmp
                    result = null
                    refinedResult = null
                    viewTier = TranslationTier.DRAFT
                    isRefining = false
                    statusText = "已载入图片 (${bmp.width}×${bmp.height})"
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("实测", style = ty.headlineMedium, modifier = Modifier.padding(top = 6.dp))

        SegmentedPillRow(
            labels = ComicMode.entries.map { "${it.shortName}样张" },
            selectedIndex = ComicMode.entries.indexOf(settings.comicMode),
            onSelect = { idx ->
                val mode = ComicMode.entries[idx]
                onSwitchMode(mode)
                sampleBitmap = generateSampleComic(mode)
                result = null
                refinedResult = null
                viewTier = TranslationTier.DRAFT
                isRefining = false
            }
        )

        val aspect = (sampleBitmap.width.toFloat() / sampleBitmap.height.coerceAtLeast(1)).coerceIn(0.55f, 1.35f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(MochiShapes.section)
                .background(cs.surfaceContainer)
        ) {
            Image(
                bitmap = sampleBitmap.asImageBitmap(),
                contentDescription = "漫画样张",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
            if (showOverlay && activeDisplayResult != null && activeDisplayResult.bubbles.isNotEmpty()) {
                AndroidView(
                    factory = { ctx -> BubbleOverlayView(ctx) },
                    update = { view ->
                        view.sourceBitmapWidth = sampleBitmap.width
                        view.sourceBitmapHeight = sampleBitmap.height
                        view.layoutStyle = settings.layoutStyle
                        view.freeTextStyle = settings.freeTextStyle
                        view.showBorderHint = settings.showOriginalBorderHint
                        view.bubbles = activeDisplayResult.bubbles
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (activeDisplayResult != null && activeDisplayResult.bubbles.isNotEmpty()) {
                Surface(
                    onClick = { showOverlay = !showOverlay },
                    shape = CircleShape,
                    color = androidx.compose.ui.graphics.Color(0xD91A1A18),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (showOverlay) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            contentDescription = null,
                            tint = androidx.compose.ui.graphics.Color(0xFFEAE7E1),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (showOverlay) "看原图" else "看译文",
                            style = ty.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = androidx.compose.ui.graphics.Color(0xFFEAE7E1)
                        )
                    }
                }
            }
        }

        if (isRefining || refinedResult != null) {
            SegmentedPillRow(
                labels = listOf(
                    "极速粗译",
                    if (isRefining) "后台精译中…" else "精译 (零等待切)"
                ),
                selectedIndex = if (viewTier == TranslationTier.REFINED) 1 else 0,
                onSelect = { idx ->
                    if (idx == 0) {
                        viewTier = TranslationTier.DRAFT
                    } else if (refinedResult != null) {
                        viewTier = TranslationTier.REFINED
                    }
                },
                height = 38.dp
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    if (isRunning) return@Button
                    scope.launch {
                        pipeline.cancelActiveSession()
                        isRunning = true
                        isRefining = false
                        refinedResult = null
                        viewTier = TranslationTier.DRAFT
                        statusText = "正在启动本地流水线…"
                        val sessionId = pipeline.nextSessionId()
                        val r = pipeline.translatePage(
                            bitmap = sampleBitmap,
                            settings = settings,
                            useCache = false,
                            sessionId = sessionId,
                            onProgress = { msg -> statusText = msg },
                            onPartialResult = { partial ->
                                result = partial
                                showOverlay = true
                            }
                        )
                        result = r
                        showOverlay = true
                        isRunning = false
                        val t = r.timing
                        statusText = r.warning ?: "完成 · ${t.modelName}"

                        // Dual-track concurrent Phase 2 inside DebugTestScreen!
                        val prepared = r.preparedForRefine
                        if (prepared != null) {
                            isRefining = true
                            val ref = pipeline.refinePreparedPage(
                                prepared = prepared,
                                settings = settings,
                                onProgress = { msg -> statusText = "粗译已出 · $msg" }
                            )
                            isRefining = false
                            if (ref != null) {
                                val swapped = ref.copy(
                                    bubbles = ref.bubbles.map { b ->
                                        val txt = b.refinedText ?: b.translatedText
                                        b.copy(
                                            translatedText = txt,
                                            tier = if (!b.refinedText.isNullOrBlank()) TranslationTier.REFINED else TranslationTier.DRAFT
                                        )
                                    }
                                )
                                refinedResult = swapped
                                if (settings.autoSwitchToRefined) viewTier = TranslationTier.REFINED
                                statusText = "精译已就绪 · 点击上方「精译」零等待切换 · ${ref.timing.modelName}"
                            }
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
                enabled = !isRunning,
                shape = RoundedCornerShape(13.dp)
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        color = cs.onPrimary,
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("翻译中")
                } else {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("运行本地翻译")
                }
            }
            OutlinedButton(
                onClick = { imagePicker.launch("image/*") },
                modifier = Modifier.height(46.dp),
                shape = RoundedCornerShape(13.dp)
            ) {
                Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("选图")
            }
        }

        // Compact timing dashboard card
        SectionCard(contentPadding = 14.dp) {
            val timing = activeDisplayResult?.timing
            if (timing != null && timing.totalMs > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TimingStat("检测", "${timing.detectMs}ms")
                    TimingStat("OCR", "${timing.ocrMs}ms")
                    TimingStat("翻译", "${timing.translateMs}ms")
                    TimingStat("总计", String.format("%.1fs", timing.totalMs / 1000f))
                }
                if (timing.genTok > 0 || timing.loadMs > 0 || timing.cpuBackend.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TimingStat("加载", if (timing.loadMs > 0) "${timing.loadMs}ms" else "已驻留")
                        TimingStat("预填充", "${timing.prefillMs}ms")
                        TimingStat("解码", "${timing.decodeMs}ms")
                        TimingStat(
                            "速率",
                            if (timing.decodeTps > 0f) String.format("%.1f tok/s", timing.decodeTps) else "-"
                        )
                    }
                    if (timing.cpuBackend.isNotBlank() || timing.promptTok > 0 || timing.contextCount > 0) {
                        Spacer(Modifier.height(6.dp))
                        val meta = buildString {
                            if (timing.promptTok > 0 || timing.genTok > 0) {
                                append("Token ${timing.promptTok}→${timing.genTok}")
                                if (timing.stopReason.isNotBlank()) append(" (${timing.stopReason})")
                            }
                            if (timing.cpuBackend.contains("ONNX", ignoreCase = true)) {
                                if (isNotEmpty()) append(" · ")
                                append("极速直译无上下文")
                            } else {
                                if (isNotEmpty()) append(" · ")
                                append("前文 ${timing.contextCount} 句")
                                if (timing.glossaryCount > 0) append(" / 术语 ${timing.glossaryCount} 条")
                            }
                            if (timing.cpuBackend.isNotBlank()) {
                                if (isNotEmpty()) append(" · ")
                                append(timing.cpuBackend)
                            }
                        }
                        Text(meta, style = ty.labelSmall, color = cs.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
                Spacer(Modifier.height(6.dp))
            }
            Text(statusText, style = ty.bodySmall, color = cs.onSurfaceVariant)
        }

        if (activeDisplayResult != null && activeDisplayResult.bubbles.isNotEmpty()) {
            SectionCard {
                activeDisplayResult.bubbles.forEachIndexed { idx, b ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 15.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatusBadge(
                                text = if (b.tier == TranslationTier.REFINED) "#${b.id} 精译" else "#${b.id} 粗译",
                                containerColor = cs.primaryContainer,
                                contentColor = cs.onPrimaryContainer
                            )
                            Text(
                                "OCR ${(b.ocrConfidence * 100).toInt()}% · ${if (b.isFreeText) "自由文字" else "气泡"}",
                                style = ty.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                        Text(b.sourceText, style = ty.bodySmall, color = cs.onSurfaceVariant)
                        Text(b.translatedText, style = ty.bodyMedium.copy(fontWeight = FontWeight.Medium))
                    }
                    if (idx < activeDisplayResult.bubbles.lastIndex) {
                        HorizontalDivider(Modifier.padding(horizontal = 15.dp), 0.5.dp, cs.outlineVariant)
                    }
                }
            }
        }

        Spacer(Modifier.height(104.dp))
    }
}

@Composable
private fun TimingStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(value, style = MaterialTheme.typography.titleSmall)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun generateSampleComic(mode: ComicMode): Bitmap {
    val w = 900
    val h = 1200
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)

    canvas.drawColor(if (mode == ComicMode.WEBTOON_KR) Color.rgb(34, 42, 60) else Color.rgb(245, 243, 238))
    val panelBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (mode == ComicMode.WEBTOON_KR) Color.rgb(92, 118, 165) else Color.rgb(30, 30, 30)
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    val bubbleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    val bubbleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(20, 20, 20)
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    val panelFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (mode == ComicMode.WEBTOON_KR) Color.rgb(52, 68, 96) else Color.rgb(225, 224, 219)
        style = Paint.Style.FILL
    }

    val p1 = RectF(40f, 40f, 860f, 560f)
    val p2 = RectF(40f, 600f, 860f, 1160f)
    canvas.drawRect(p1, panelFill); canvas.drawRect(p1, panelBorder)
    canvas.drawRect(p2, panelFill); canvas.drawRect(p2, panelBorder)

    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(18, 18, 18)
        textSize = 31f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    fun drawBubble(rect: RectF, text: String) {
        canvas.drawOval(rect, bubbleFill)
        canvas.drawOval(rect, bubbleStroke)
        val innerW = (rect.width() * 0.66f).toInt().coerceAtLeast(100)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, innerW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(6f, 1.15f)
            .build()
        canvas.save()
        canvas.translate(rect.centerX() - innerW / 2f, rect.centerY() - layout.height / 2f)
        layout.draw(canvas)
        canvas.restore()
    }

    when (mode) {
        ComicMode.MANGA_JP -> {
            drawBubble(RectF(445f, 85f, 835f, 340f), "おい、早くしないと\n遅刻するぞ！")
            drawBubble(RectF(65f, 265f, 470f, 515f), "わかってるってば、\n今すぐ出るよ！")
            drawBubble(RectF(140f, 680f, 750f, 980f), "昨日の約束、\nまさか忘れてないよな？")
        }
        ComicMode.WEBTOON_KR -> {
            drawBubble(RectF(110f, 110f, 780f, 340f), "선배님, 오늘 밤에\n잠깐 시간 있으세요?")
            drawBubble(RectF(140f, 690f, 760f, 930f), "아니… 자꾸 그렇게\n보지 말라고요.")
        }
        ComicMode.COMIC_EN -> {
            drawBubble(RectF(95f, 100f, 520f, 320f), "WAIT! DID YOU\nJUST HEAR THAT?")
            drawBubble(RectF(360f, 300f, 815f, 510f), "Relax, it's probably\njust the wind.")
            drawBubble(RectF(150f, 690f, 740f, 960f), "No time to argue.\nLet's move out now!")
        }
    }
    return bmp
}
