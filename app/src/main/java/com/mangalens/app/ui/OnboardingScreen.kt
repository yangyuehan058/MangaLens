package com.mangalens.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.mangalens.app.ui.components.BrandMark
import com.mangalens.app.ui.theme.MotionTokens
import com.mangalens.app.ui.theme.SectionCard
import com.mangalens.app.ui.theme.rememberReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun OnboardingScreen(
    hasOverlayPermission: Boolean,
    hasInstalledModel: Boolean,
    onRequestOverlayPermission: () -> Unit,
    onOpenModelHubAfterFinish: () -> Unit,
    onFinish: () -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val reduceMotion = rememberReduceMotion()

    Surface(modifier = Modifier.fillMaxSize(), color = cs.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrandMark(size = 24.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("漫译", style = ty.titleMedium, color = cs.onBackground)
                }
                TextButton(onClick = onFinish) {
                    Text("跳过", color = cs.onSurfaceVariant)
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { page ->
                val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                val clamped = abs(pageOffset).coerceIn(0f, 1f)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = 1f - clamped * 0.65f
                            val scale = 0.92f + (1f - clamped) * 0.08f
                            scaleX = scale
                            scaleY = scale
                            translationX = -pageOffset * 48f
                        }
                ) {
                    when (page) {
                        0 -> IntroPage(isVisible = pagerState.currentPage == 0)
                        1 -> SetupPage(
                            hasOverlayPermission = hasOverlayPermission,
                            hasInstalledModel = hasInstalledModel,
                            onRequestOverlayPermission = onRequestOverlayPermission,
                            onOpenModelHub = onOpenModelHubAfterFinish
                        )
                        2 -> GesturesPage()
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    repeat(3) { idx ->
                        val active = pagerState.currentPage == idx
                        val dotWidth by animateDpAsState(
                            targetValue = if (active) 24.dp else 7.dp,
                            animationSpec = if (reduceMotion) snap() else MotionTokens.bounce(),
                            label = "dot_width"
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(6.dp)
                                .width(dotWidth)
                                .clip(CircleShape)
                                .background(if (active) cs.primary else cs.outlineVariant)
                        )
                    }
                }

                Button(
                    onClick = {
                        if (pagerState.currentPage < 2) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        } else {
                            onFinish()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(if (pagerState.currentPage < 2) "继续" else "开始使用", style = ty.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun IntroPage(isVisible: Boolean) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val reduceMotion = rememberReduceMotion()
    val infinite = rememberInfiniteTransition(label = "intro_breathe")
    val breathScale by infinite.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_scale"
    )
    val lensAnim = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val textOffset = remember { Animatable(24f) }

    LaunchedEffect(isVisible) {
        if (isVisible) {
            lensAnim.snapTo(0f)
            textAlpha.snapTo(0f)
            textOffset.snapTo(24f)
            launch { lensAnim.animateTo(1f, tween(520, easing = FastOutSlowInEasing)) }
            delay(120)
            launch { textAlpha.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }
            launch { textOffset.animateTo(0f, tween(480, easing = FastOutSlowInEasing)) }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center
    ) {
        BrandMark(
            size = 76.dp,
            bubbleScale = breathScale,
            lensProgress = lensAnim.value
        )
        Spacer(Modifier.height(28.dp))
        Text(
            "离线看生肉，\n双击就地译。",
            style = ty.headlineLarge,
            modifier = Modifier.graphicsLayer {
                alpha = textAlpha.value
                translationY = textOffset.value
            }
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "识别与翻译全在手机本地完成，不上传任何画面。\n支持韩漫、日漫、英漫气泡检测与多语种自动识别，按题材切换自然汉化风格。",
            style = ty.bodyLarge,
            color = cs.onSurfaceVariant,
            modifier = Modifier.graphicsLayer {
                alpha = textAlpha.value
                translationY = textOffset.value * 0.8f
            }
        )
    }
}

@Composable
private fun SetupPage(
    hasOverlayPermission: Boolean,
    hasInstalledModel: Boolean,
    onRequestOverlayPermission: () -> Unit,
    onOpenModelHub: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val reduceMotion = rememberReduceMotion()

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center
    ) {
        Text("准备工作", style = ty.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "完成下面两项，即可在任意阅读器上启用悬浮翻译。",
            style = ty.bodyMedium,
            color = cs.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        SectionCard {
            CheckListItem(
                title = "悬浮窗权限",
                subtitle = "用于显示「译」按钮和译文覆盖层",
                done = hasOverlayPermission,
                actionLabel = "开启",
                onClick = onRequestOverlayPermission
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, cs.outlineVariant)
            CheckListItem(
                title = "本地翻译模型",
                subtitle = if (hasInstalledModel) "已就绪" else "推荐腾讯混元 Hy-MT3 1.8B，也支持导入本地 .gguf",
                done = hasInstalledModel,
                actionLabel = "前往",
                onClick = onOpenModelHub
            )
        }
    }
}

@Composable
private fun GesturesPage() {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val reduceMotion = rememberReduceMotion()

    // Looping double-tap visual demo (compact tactile miniature!)
    var demoTranslated by remember { mutableStateOf(false) }
    val rippleScale = remember { Animatable(0.4f) }
    val rippleAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            demoTranslated = false
            delay(1000)
            repeat(2) {
                rippleScale.snapTo(0.4f)
                rippleAlpha.snapTo(0.55f)
                launch { rippleScale.animateTo(1.85f, tween(340)) }
                rippleAlpha.animateTo(0f, tween(340))
            }
            demoTranslated = true
            delay(2000)
        }
    }

    val bubbleAlpha by animateFloatAsState(
        targetValue = if (demoTranslated) 1f else 0f,
        animationSpec = tween(280),
        label = "demo_bubble"
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center
    ) {
        // Miniature interactive gesture stage
        SectionCard(
            containerColor = cs.surfaceContainer,
            contentPadding = 16.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
            ) {
                // Simulated comic speech bubble
                Surface(
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLowest
                ) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            "선배님, 잠깐만요…",
                            style = ty.bodyMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.graphicsLayer { alpha = 1f - bubbleAlpha }
                        )
                        Text(
                            "前辈，等一下嘛…",
                            style = ty.bodyMedium,
                            color = cs.onSurface,
                            modifier = Modifier.graphicsLayer { alpha = bubbleAlpha }
                        )
                    }
                }

                // Simulated floating orb + double-tap ripple
                Box(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .graphicsLayer {
                                scaleX = rippleScale.value
                                scaleY = rippleScale.value
                                alpha = rippleAlpha.value
                            }
                            .clip(CircleShape)
                            .background(cs.primary)
                    )
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(if (demoTranslated) cs.primary else Color(0xFF232321)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (demoTranslated) "✓" else "译",
                            color = Color.White,
                            style = ty.titleSmall
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Text("手势说明", style = ty.headlineMedium)
        Spacer(Modifier.height(16.dp))
        SectionCard {
            GestureItem("双击悬浮球", "隐藏按钮 → 截屏 → 原地覆盖译文。长页自动分批先显。")
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, cs.outlineVariant)
            GestureItem("单击悬浮球", "已有译文时一键切换原图；否则展开风格与模式菜单。")
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, cs.outlineVariant)
            GestureItem("长按译文气泡", "查看 OCR 原文、单独重译，或写入术语表固定称谓。")
        }
    }
}

@Composable
private fun CheckListItem(
    title: String,
    subtitle: String,
    done: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val reduceMotion = rememberReduceMotion()
    val iconScale by animateFloatAsState(
        targetValue = if (done) 1.08f else 1f,
        animationSpec = if (reduceMotion) snap() else MotionTokens.bounce(),
        label = "check_scale"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !done) { onClick() }
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (done) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (done) cs.primary else cs.onSurfaceVariant,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                }
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = ty.titleSmall)
            Text(subtitle, style = ty.bodySmall, color = cs.onSurfaceVariant)
        }
        if (!done) {
            Spacer(Modifier.width(8.dp))
            Text(actionLabel, style = ty.labelLarge, color = cs.primary)
        }
    }
}

@Composable
private fun GestureItem(title: String, body: String) {
    val ty = MaterialTheme.typography
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(title, style = ty.titleSmall)
        Spacer(Modifier.height(3.dp))
        Text(body, style = ty.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
