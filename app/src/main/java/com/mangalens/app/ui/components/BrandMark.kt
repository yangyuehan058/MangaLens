package com.mangalens.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Vector brand mark matching the adaptive launcher icon:
 * archival slate-ink tile + warm paper speech bubble + vermilion decode lens.
 * Supports animated lensProgress (0f..1f) for splash and onboarding transitions.
 */
@Composable
fun BrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    lensProgress: Float = 1f,
    bubbleScale: Float = 1f,
    showContainer: Boolean = true
) {
    val tileColor = Color(0xFF26446E)
    val tileInner = Color(0xFF2E4F7D)
    val paperWhite = Color(0xFFFAF9F6)
    val accentVermilion = Color(0xFFD96B43)

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val s = minOf(w, h) / 108f

        if (showContainer) {
            drawRoundRect(
                color = tileColor,
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(24f * s, 24f * s)
            )
            drawCircle(
                color = tileInner,
                radius = 40f * s,
                center = Offset(w * 0.5f, h * 0.5f)
            )
        }

        // Speech bubble body
        val cx = w * 0.5f
        val cy = h * 0.52f
        val bs = bubbleScale.coerceIn(0.01f, 1.3f)

        fun sx(x: Float) = cx + (x - 54f) * s * bs
        fun sy(y: Float) = cy + (y - 54f) * s * bs

        val bubblePath = Path().apply {
            val l = sx(22f); val t = sy(28f); val r = sx(86f); val b = sy(70f)
            val rad = 11f * s * bs
            moveTo(l + rad, t)
            lineTo(r - rad, t)
            quadraticTo(r, t, r, t + rad)
            lineTo(r, b - rad)
            quadraticTo(r, b, r - rad, b)
            lineTo(sx(48f), b)
            lineTo(sx(35f), sy(81f))
            quadraticTo(sx(33f), sy(82.2f), sx(33f), sy(79.5f))
            lineTo(sx(33f), b)
            lineTo(l + rad, b)
            quadraticTo(l, b, l, b - rad)
            lineTo(l, t + rad)
            quadraticTo(l, t, l + rad, t)
            close()
        }
        drawPath(bubblePath, color = paperWhite)

        // Original text bars
        val barAlpha = bs.coerceIn(0f, 1f)
        drawRoundRect(
            color = tileColor.copy(alpha = barAlpha),
            topLeft = Offset(sx(31f), sy(41.5f)),
            size = Size(23f * s * bs, 5.8f * s * bs),
            cornerRadius = CornerRadius(3f * s * bs, 3f * s * bs)
        )
        drawRoundRect(
            color = tileColor.copy(alpha = 0.52f * barAlpha),
            topLeft = Offset(sx(31f), sy(52f)),
            size = Size(16.5f * s * bs, 5.8f * s * bs),
            cornerRadius = CornerRadius(3f * s * bs, 3f * s * bs)
        )

        // Animated vermilion lens mark sliding in softly from the right
        val lp = lensProgress.coerceIn(0f, 1f)
        if (lp > 0.01f) {
            val lcx = sx(68f + (1f - lp) * 10f)
            val lcy = sy(49f)
            val lr = 9.2f * s * bs * (0.6f + 0.4f * lp)
            drawCircle(
                color = accentVermilion.copy(alpha = lp),
                radius = lr,
                center = Offset(lcx, lcy)
            )
            // Crisp four-point star decode sparkle
            val starR = lr * 0.60f
            val innerR = starR * 0.24f
            val star = Path().apply {
                moveTo(lcx, lcy - starR)
                quadraticTo(lcx + innerR, lcy - innerR, lcx + starR, lcy)
                quadraticTo(lcx + innerR, lcy + innerR, lcx, lcy + starR)
                quadraticTo(lcx - innerR, lcy + innerR, lcx - starR, lcy)
                quadraticTo(lcx - innerR, lcy - innerR, lcx, lcy - starR)
                close()
            }
            drawPath(star, color = paperWhite.copy(alpha = lp))
        }
    }
}
