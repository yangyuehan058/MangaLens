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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.mangalens.app.ui.theme.LocalMochiBackdrop
import com.mangalens.app.ui.theme.LocalMochiGlassEnabled
import com.mangalens.app.ui.theme.MochiGlassSurface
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
 * Mochi / iOS 26 Liquid Glass Floating Capsule Tab Bar:
 * - Real GPU-blurred live backdrop slice (API 31+) + AGSL Fresnel optical rim & caustic sheen (API 33+)
 * - Luminous translucent active glass pill with dual-edge spring trailing stretch
 * - Scroll-to-collapse compact mode + reselect-to-top
 * - Graceful tonal frosted fallback on Android 8–11 or when glass material is disabled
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
    val isDark = cs.background.red < 0.25f
    val glassEnabled = LocalMochiGlassEnabled.current
    val backdrop = LocalMochiBackdrop.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val reduceMotion = rememberReduceMotion()
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    val barHeight by animateDpAsState(
        targetValue = if (collapsed) 50.dp else 64.dp,
        animationSpec = if (reduceMotion) snap() else MotionTokens.settle(),
        label = "capsule_height"
    )
    val horizPad by animateDpAsState(
        targetValue = if (collapsed) 54.dp else 18.dp,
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
        // Gentle scroll-edge scrim fade directly below capsule
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(86.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.60f to cs.background.copy(alpha = 0.55f),
                        1f to cs.background.copy(alpha = 0.86f)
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
            MochiGlassSurface(
                shape = CircleShape,
                isDark = isDark,
                enabled = glassEnabled,
                backdrop = backdrop,
                blurRadius = 24.dp,
                shadowElevation = if (collapsed) 10.dp else 18.dp,
                tintColor = if (isDark) Color(0x881C1C1E) else Color(0xAFFFFFFF),
                solidFallbackColor = if (isDark) Color(0xF21C1C1E) else Color(0xF6FFFFFF),
                rimCornerDp = barHeight * 0.5f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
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

                    // Luminous liquid-glass active indicator pill
                    val activePillFill = when {
                        glassEnabled && isDark -> Color(0x3DFFFFFF)
                        glassEnabled && !isDark -> Color(0xD8FFFFFF)
                        isDark -> cs.primaryContainer
                        else -> cs.primaryContainer
                    }
                    val activePillStroke = if (isDark) Color(0x45FFFFFF) else Color(0x380A66FF)
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((leftIdx * tabWidthPx).roundToInt(), 0) }
                            .width(with(density) { spanPx.toDp() })
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(activePillFill)
                            .border(0.65.dp, activePillStroke, CircleShape)
                    )

                    Row(modifier = Modifier.fillMaxSize()) {
                        items.forEachIndexed { idx, item ->
                            val selected = idx == safeIndex
                            val targetTint = if (selected) {
                                if (isDark) Color(0xFF5CB0FF) else cs.primary
                            } else {
                                if (isDark) Color(0xB8EBEBF5) else Color(0x9E3C3C43)
                            }
                            val tint by animateColorAsState(
                                targetValue = targetTint,
                                animationSpec = if (reduceMotion) snap() else tween(170),
                                label = "tab_tint"
                            )
                            val iconScale by animateFloatAsState(
                                targetValue = if (selected) 1.09f else 0.96f,
                                animationSpec = if (reduceMotion) snap() else MotionTokens.bounce(),
                                label = "tab_scale"
                            )
                            val interaction = remember { MutableInteractionSource() }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .pressScale(interaction, pressedScale = 0.91f)
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = interaction,
                                        indication = null
                                    ) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (!selected) onSelect(idx) else onReselect(idx)
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    tint = tint,
                                    modifier = Modifier
                                        .size(if (collapsed) 20.dp else 22.dp)
                                        .graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        }
                                )
                                AnimatedVisibility(
                                    visible = !collapsed,
                                    enter = if (reduceMotion) fadeIn(snap()) else (fadeIn(tween(140)) + expandVertically(MotionTokens.quickSettle())),
                                    exit = if (reduceMotion) fadeOut(snap()) else (fadeOut(tween(90)) + shrinkVertically(MotionTokens.quickSettle()))
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Spacer(Modifier.height(1.5.dp))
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
