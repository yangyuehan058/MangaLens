package com.mangalens.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.mangalens.app.ui.theme.G2RoundedCornerShape
import com.mangalens.app.ui.theme.MochiConcentric
import com.mangalens.app.ui.theme.MochiShapes
import com.mangalens.app.ui.theme.MotionTokens
import com.mangalens.app.ui.theme.rememberReduceMotion
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared editorial UI primitives inspired by Mihon / ReadYou / mochi-compose:
 * solid tonal geometry, concentric rounded corners, velocity-preserving spring motion,
 * drag-sliding segmented control with subtle jelly stretch, and structured task progress cards.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = title,
                style = ty.labelMedium,
                color = cs.primary
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun StatusBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun LeadingIconBox(
    icon: ImageVector,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.primary,
    size: Dp = 36.dp,
    cornerRadius: Dp = 11.dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

/**
 * Interactive segmented control supporting both tap AND press-and-drag sliding,
 * with dual-edge trailing lag (subtle jelly stretch), gentle press lift, haptics,
 * concentric radii, and full reduce-motion support.
 */
@Composable
fun SegmentedPillRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    subLabels: List<String?>? = null
) {
    if (labels.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val reduceMotion = rememberReduceMotion()
    val scope = rememberCoroutineScope()

    val count = labels.size
    val safeIndex = selectedIndex.coerceIn(0, count - 1)
    val outerCorner = 14.dp
    val trackPad = 3.dp
    val innerCorner = MochiConcentric.inner(outerCorner, trackPad)
    val outerShape = G2RoundedCornerShape(outerCorner)
    val innerShape = G2RoundedCornerShape(innerCorner)

    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestSafeIndex by rememberUpdatedState(safeIndex)

    // Leading & trailing edge animatables (in segment index units: 0..count-1)
    // Giving the edge facing the direction of travel a faster spring creates a restrained jelly stretch.
    val edgeLeft = remember { Animatable(safeIndex.toFloat()) }
    val edgeRight = remember { Animatable(safeIndex.toFloat()) }
    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var previewFloatIndex by remember { mutableFloatStateOf(safeIndex.toFloat()) }

    LaunchedEffect(safeIndex, isDragging, reduceMotion) {
        if (isDragging) return@LaunchedEffect
        val target = safeIndex.toFloat()
        previewFloatIndex = target
        if (reduceMotion) {
            edgeLeft.snapTo(target)
            edgeRight.snapTo(target)
            return@LaunchedEffect
        }
        val movingRight = target >= (edgeLeft.value + edgeRight.value) * 0.5f
        val fastSpec = MotionTokens.control<Float>()
        val trailSpec = MotionTokens.responseSpring<Float>(response = 0.40f, dampingRatio = 0.84f)
        launch { edgeLeft.animateTo(target, if (movingRight) trailSpec else fastSpec) }
        launch { edgeRight.animateTo(target, if (movingRight) fastSpec else trailSpec) }
    }

    val thumbScaleY by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) 1.07f else 1f,
        animationSpec = when {
            reduceMotion -> snap()
            isPressed -> MotionTokens.pressDown()
            else -> MotionTokens.pressRelease()
        },
        label = "seg_press_y"
    )
    val thumbScaleX by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) 1.025f else 1f,
        animationSpec = when {
            reduceMotion -> snap()
            isPressed -> MotionTokens.pressDown()
            else -> MotionTokens.pressRelease()
        },
        label = "seg_press_x"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(outerShape)
            .background(cs.surfaceContainer)
            .padding(trackPad)
            .pointerInput(count, reduceMotion) {
                val dragSlop = with(density) { 8.dp.toPx() }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val totalW = size.width.toFloat().coerceAtLeast(1f)
                    val segW = totalW / count
                    fun idxAt(x: Float): Int = ((x / segW).toInt()).coerceIn(0, count - 1)
                    fun floatAt(x: Float): Float = ((x / segW) - 0.5f).coerceIn(0f, (count - 1).toFloat())

                    isPressed = true
                    var lastHapticIdx = latestSafeIndex
                    var startedDrag = false
                    val downX = down.position.x

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                val endIdx = if (startedDrag) {
                                    previewFloatIndex.roundToInt().coerceIn(0, count - 1)
                                } else {
                                    idxAt(change.position.x)
                                }
                                if (endIdx != latestSafeIndex) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnSelect(endIdx)
                                }
                                break
                            }
                            if (!startedDrag && abs(change.position.x - downX) > dragSlop) {
                                startedDrag = true
                                isDragging = true
                            }
                            if (startedDrag) {
                                change.consume()
                                val f = floatAt(change.position.x)
                                previewFloatIndex = f
                                scope.launch {
                                    edgeLeft.snapTo(f)
                                    edgeRight.snapTo(f)
                                }
                                val hovered = f.roundToInt().coerceIn(0, count - 1)
                                if (hovered != lastHapticIdx) {
                                    lastHapticIdx = hovered
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }
                    } finally {
                        isPressed = false
                        isDragging = false
                    }
                }
            }
    ) {
        val segWidthPx = with(density) { (maxWidth / count).toPx() }
        val leftIdx = min(edgeLeft.value, edgeRight.value).coerceIn(-0.08f, (count - 1) + 0.08f)
        val rightIdx = max(edgeLeft.value, edgeRight.value).coerceIn(-0.08f, (count - 1) + 0.08f)
        val thumbSpanPx = ((rightIdx - leftIdx + 1f) * segWidthPx).coerceAtLeast(segWidthPx * 0.92f)
        val visualActiveIndex = if (isDragging) previewFloatIndex.roundToInt().coerceIn(0, count - 1) else safeIndex

        // Elevated sliding thumb with subtle rim & dual-edge stretch
        Box(
            modifier = Modifier
                .offset { IntOffset((leftIdx * segWidthPx).roundToInt(), 0) }
                .width(with(density) { thumbSpanPx.toDp() })
                .fillMaxHeight()
                .graphicsLayer {
                    scaleX = thumbScaleX
                    scaleY = thumbScaleY
                }
                .clip(innerShape)
                .background(if (cs.background.red < 0.25f) cs.surfaceContainerHighest else cs.surfaceContainerLowest)
                .border(0.6.dp, cs.outlineVariant, innerShape)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            labels.forEachIndexed { idx, label ->
                val isSelected = idx == visualActiveIndex
                val fg by animateColorAsState(
                    targetValue = if (isSelected) cs.primary else cs.onSurfaceVariant,
                    animationSpec = if (reduceMotion) snap() else tween(160),
                    label = "seg_fg"
                )
                val sub = subLabels?.getOrNull(idx)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (sub.isNullOrBlank()) {
                        Text(
                            text = label,
                            style = ty.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = label,
                                style = ty.labelSmall.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = sub,
                                style = ty.labelSmall.copy(fontWeight = FontWeight.Normal),
                                color = if (isSelected) cs.primary.copy(alpha = 0.85f) else cs.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Structured task progress card inspired by mochi-compose's MochiTaskProgressCard.
 * Supports determinate (0..1) and indeterminate (null) progress alongside live rate & action slot.
 */
@Composable
fun TaskProgressCard(
    title: String,
    progress: Float?,
    modifier: Modifier = Modifier,
    status: String? = null,
    rate: String? = null,
    action: (@Composable () -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val safeProgress = progress?.let { if (it.isNaN()) 0f else it.coerceIn(0f, 1f) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MochiShapes.card)
            .background(cs.surfaceContainer)
            .border(0.55.dp, cs.outlineVariant, MochiShapes.card)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = ty.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val detail = listOfNotNull(
                    status?.takeIf { it.isNotBlank() },
                    safeProgress?.let { "${(it * 100).toInt()}%" },
                    rate?.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        style = ty.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            action?.invoke()
        }

        if (safeProgress != null) {
            LinearProgressIndicator(
                progress = { safeProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape),
                color = cs.primary,
                trackColor = cs.surfaceContainerHighest
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape),
                color = cs.primary,
                trackColor = cs.surfaceContainerHighest
            )
        }
    }
}
