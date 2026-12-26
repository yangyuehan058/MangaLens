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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.mangalens.app.engine.MangaPipeline
import com.mangalens.app.service.BubbleOverlayView
import com.mangalens.app.ui.theme.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DebugTestScreen(
    settings: AppSettings,
    pipeline: MangaPipeline,
    onSwitchMode: (ComicMode) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography

    var sampleBitmap by remember { mutableStateOf(generateSampleComic(settings.comicMode)) }
    var result by remember { mutableStateOf<PipelineResult?>(null) }
    var isRunning by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("当前风格：${settings.translationStyle.displayName} · 选样张或相册图片测试本地翻译") }
    var showOverlay by remember { mutableStateOf(true) }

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
                    statusText = "已载入图片 (${bmp.width}×${bmp.height})"
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("实测", style = ty.headlineLarge, modifier = Modifier.padding(top = 6.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ComicMode.entries.forEach { mode ->
                FilterChip(
                    selected = settings.comicMode == mode,
                    onClick = {
                        onSwitchMode(mode)
                        sampleBitmap = generateSampleComic(mode)
                        result = null
                    },
                    label = { Text("${mode.shortName}样张", style = ty.labelMedium) }
                )
            }
        }

        val aspect = (sampleBitmap.width.toFloat() / sampleBitmap.height.coerceAtLeast(1)).coerceIn(0.5f, 1.4f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(RoundedCornerShape(16.dp))
                .background(cs.surfaceContainer)
        ) {
            Image(
                bitmap = sampleBitmap.asImageBitmap(),
                contentDescription = "漫画样张",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
            if (showOverlay && result != null && result!!.bubbles.isNotEmpty()) {
                AndroidView(
                    factory = { ctx -> BubbleOverlayView(ctx) },
                    update = { view ->
                        view.sourceBitmapWidth = sampleBitmap.width
                        view.sourceBitmapHeight = sampleBitmap.height
                        view.layoutStyle = settings.layoutStyle
                        view.showBorderHint = settings.showOriginalBorderHint
                        view.bubbles = result!!.bubbles
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    if (isRunning) return@Button
                    scope.launch {
                        isRunning = true
                        statusText = "正在启动本地流水线…"
                        val r = pipeline.translatePage(
                            bitmap = sampleBitmap,
                            settings = settings,
                            useCache = false,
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
                        statusText = r.warning
                            ?: "完成 · 检测 ${t.detectMs}ms / OCR ${t.ocrMs}ms / 翻译 ${t.translateMs}ms · ${t.bubbleCount} 处"
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = !isRunning,
                shape = RoundedCornerShape(12.dp)
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        color = cs.onPrimary,
                        modifier = Modifier.height(16.dp).width(16.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("翻译中")
                } else {
                    Text("运行本地翻译")
                }
            }
            OutlinedButton(onClick = { imagePicker.launch("image/*") }, shape = RoundedCornerShape(12.dp)) {
                Text("选图")
            }
            if (result != null) {
                OutlinedButton(onClick = { showOverlay = !showOverlay }, shape = RoundedCornerShape(12.dp)) {
                    Text(if (showOverlay) "原图" else "译文")
                }
            }
        }

        SectionCard(contentPadding = 14.dp) {
            Text(statusText, style = ty.bodySmall, color = cs.onSurfaceVariant)
        }

        if (result != null && result!!.bubbles.isNotEmpty()) {
            SectionCard {
                result!!.bubbles.forEachIndexed { idx, b ->
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            "#${b.id} · OCR ${(b.ocrConfidence * 100).toInt()}% · ${if (b.isFreeText) "自由文字" else "气泡"}",
                            style = ty.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                        Text(b.sourceText, style = ty.bodySmall, color = cs.onSurfaceVariant)
                        Text(b.translatedText, style = ty.bodyMedium.copy(fontWeight = FontWeight.Medium))
                    }
                    if (idx < result!!.bubbles.lastIndex) {
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, cs.outlineVariant)
                    }
                }
            }
        }

        Spacer(Modifier.height(92.dp))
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
