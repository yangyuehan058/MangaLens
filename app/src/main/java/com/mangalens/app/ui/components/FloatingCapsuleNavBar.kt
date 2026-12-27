package com.mangalens.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.mangalens.app.ui.theme.MotionTokens
import com.mangalens.app.ui.theme.pressScale
import com.mangalens.app.ui.theme.rememberReduceMotion
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class CapsuleNavItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

/**
 * Floating capsule navigation bar inspired by mochi-compose & Material 3 Expressive:
 * - Soft scroll-edge scrim fade underneath so scrolling content dissolves gently
 * - Dual-edge spring-animated pill indicator (subtle trailing stretch)
 * - Scroll-to-collapse compact mode for more reading room on long pages
 * - Tap active tab to scroll back to top
 * - Honors system reduce-motion settings
 */
@Composable
fun FloatingCapsuleNavBar(
    items: List<CapsuleNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onReselect: (Int) -> Unit = {},
    collapsed: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val reduceMotion = rememberReduceMotion()
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    val barHeight by animateDpAsState(
        targetValue = if (collapsed) 50.dp else 62.dp,
        animationSpec = if (reduceMotion) snap() else MotionTokens.settle(),
        label = "capsule_height"
    )
    val horizPad by animateDpAsState(
        targetValue = if (collapsed) 52.dp else 20.dp,
        animationSpec = if (reduceMotion) snap() else MotionTokens.settle(),
        label = "capsule_hpad"
    )

    val edgeLeft = remember { Animatable(safeIndex.toFloat()) }
    val edgeRight = remember { Animatable(safeIndex.toFloat()) }
    LaunchedEffect(safeIndex, reduceMotion) {
        val target = safeIndex.toFloat()
        if (reduceMotion) {
            edgeLeft.snapTo(target)
            edgeRight.snapTo(target)
            return@LaunchedEffect
        }
        val movingRight = target >= (edgeLeft.value + edgeRight.value) * 0.5f
        val fastSpec = MotionTokens.control<Float>()
        val trailSpec = MotionTokens.responseSpring<Float>(response = 0.42f, dampingRatio = 0.84f)
        launch { edgeLeft.animateTo(target, if (movingRight) trailSpec else fastSpec) }
        launch { edgeRight.animateTo(target, if (movingRight) fastSpec else trailSpec) }
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter
    ) {
        // Soft bottom scroll-edge fade (universal low-cost alternative to heavy live capture blur)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.55f to cs.background.copy(alpha = 0.72f),
                        1f to cs.background.copy(alpha = 0.96f)
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = horizPad, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight),
                shape = CircleShape,
                color = cs.surfaceContainerHigh.copy(alpha = 0.94f),
                shadowElevation = if (collapsed) 8.dp else 14.dp,
                border = BorderStroke(0.75.dp, cs.outlineVariant.copy(alpha = 0.88f))
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(5.dp)
                ) {
                    val tabWidthPx = with(density) { (maxWidth / items.size).toPx() }
                    val leftIdx = min(edgeLeft.value, edgeRight.value)
                    val rightIdx = max(edgeLeft.value, edgeRight.value)
                    val spanPx = ((rightIdx - leftIdx + 1f) * tabWidthPx).coerceAtLeast(tabWidthPx * 0.9f)

                    // Sliding pill with trailing stretch
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((leftIdx * tabWidthPx).roundToInt(), 0) }
                            .width(with(density) { spanPx.toDp() })
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(cs.primaryContainer)
                    )

                    Row(modifier = Modifier.fillMaxSize()) {
                        items.forEachIndexed { idx, item ->
                            val selected = idx == safeIndex
                            val tint by animateColorAsState(
                                targetValue = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                animationSpec = if (reduceMotion) snap() else tween(180),
                                label = "tab_tint"
                            )
                            val iconScale by animateFloatAsState(
                                targetValue = if (selected) 1.08f else 0.96f,
                                animationSpec = if (reduceMotion) snap() else MotionTokens.bounce(),
                                label = "tab_scale"
                            )
                            val interaction = remember { MutableInteractionSource() }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .pressScale(interaction, pressedScale = 0.92f)
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = interaction,
                                        indication = null
                                    ) {
                                        if (!selected) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSelect(idx)
                                        } else {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onReselect(idx)
                                        }
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    tint = tint,
                                    modifier = Modifier
                                        .size(if (collapsed) 20.dp else 21.dp)
                                        .graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        }
                                )
                                AnimatedVisibility(
                                    visible = !collapsed,
                                    enter = if (reduceMotion) fadeIn(snap()) else (fadeIn(tween(140)) + expandVertically(MotionTokens.quickSettle())),
                                    exit = if (reduceMotion) fadeOut(snap()) else (fadeOut(tween(100)) + shrinkVertically(MotionTokens.quickSettle()))
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = item.label,
                                            style = ty.labelSmall.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                            ),
                                            color = tint,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
