package com.mangalens.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mangalens.app.ui.theme.LocalMochiBackdrop
import com.mangalens.app.ui.theme.LocalMochiGlassEnabled
import com.mangalens.app.ui.theme.MochiBlurredBackdropLayer
import com.mangalens.app.ui.theme.MochiShapes
import com.mangalens.app.ui.theme.MotionTokens
import com.mangalens.app.ui.theme.mochiPressGlow
import com.mangalens.app.ui.theme.pressScale
import com.mangalens.app.ui.theme.rememberReduceMotion

/**
 * Colorful iOS 26 / Mochi rounded-superellipse leading icon tile.
 */
@Composable
fun MochiIconTile(
    icon: ImageVector,
    backgroundColor: Color,
    iconTint: Color = Color.White,
    size: Dp = 30.dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(MochiShapes.iconTile)
            .background(backgroundColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}

/**
 * iOS 26 / Mochi pill switch with spring sliding thumb, soft stretch, shadow, and haptics.
 */
@Composable
fun MochiSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val reduce = rememberReduceMotion()
    val trackW = 50.dp
    val trackH = 30.dp
    val thumbSize = 26.dp
    val pad = 2.dp
    val interaction = remember { MutableInteractionSource() }

    val trackColor by animateColorAsState(
        targetValue = if (checked) cs.primary else cs.surfaceContainerHigh,
        animationSpec = if (reduce) snap() else tween(180),
        label = "mochi_sw_track"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) trackW - thumbSize - pad else pad,
        animationSpec = if (reduce) snap() else MotionTokens.control(),
        label = "mochi_sw_thumb"
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (checked) 1f else 0.96f,
        animationSpec = if (reduce) snap() else MotionTokens.bounce(),
        label = "mochi_sw_scale"
    )

    Box(
        modifier = modifier
            .size(width = trackW, height = trackH)
            .graphicsLayer { alpha = if (enabled) 1f else 0.42f }
            .clip(CircleShape)
            .background(trackColor)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(thumbSize)
                .graphicsLayer {
                    scaleX = thumbScale
                    scaleY = thumbScale
                }
                .shadow(3.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

/**
 * Standard Mochi grouped list row (minHeight 52dp, optional icon tile, subtitle, trailing slot, chevron, press glow).
 */
@Composable
fun MochiListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    value: String? = null,
    chevron: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val isDark = cs.background.red < 0.25f
    val interaction = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(
                if (onClick != null) {
                    Modifier
                        .mochiPressGlow(interaction, glowColor = if (isDark) Color.White else cs.primary, maxAlpha = 0.08f)
                        .pressScale(interaction, pressedScale = 0.985f)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = onClick
                        )
                } else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = ty.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = ty.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = value,
                style = ty.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        }
        if (chevron) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant.copy(alpha = 0.58f),
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

/**
 * Large collapsing iOS 26 / Mochi top navigation chrome:
 * Displays a crisp compact blurred glass bar with centered title once scrolled past threshold.
 */
@Composable
fun MochiCompactFloatingTopBar(
    title: String,
    visible: Boolean,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val ty = MaterialTheme.typography
    val isDark = cs.background.red < 0.25f
    val glassEnabled = LocalMochiGlassEnabled.current
    val backdrop = LocalMochiBackdrop.current
    val reduce = rememberReduceMotion()
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (reduce) snap() else tween(180),
        label = "topbar_alpha"
    )
    if (alpha <= 0.01f) return

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { this.alpha = alpha }
    ) {
        MochiBlurredBackdropLayer(
            backdrop = backdrop,
            isDark = isDark,
            enabled = glassEnabled,
            blurRadius = 24.dp,
            tintColor = if (isDark) Color(0xBD000000) else Color(0xCCF2F2F7),
            fadeTopToBottom = true,
            modifier = Modifier
                .fillMaxWidth()
                .height(86.dp)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 20.dp)
        ) {
            Text(
                text = title,
                style = ty.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = cs.onBackground,
                modifier = Modifier.align(Alignment.Center)
            )
            if (trailing != null) {
                Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                    trailing()
                }
            }
        }
    }
}
