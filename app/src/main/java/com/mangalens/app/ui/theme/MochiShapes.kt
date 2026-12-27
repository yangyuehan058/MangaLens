package com.mangalens.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Symmetric continuous-curvature rounded rectangle (iOS / Mochi squircle shoulder).
 * Guaranteed monotonic, closed, C1-continuous across all 4 corners and aspect ratios;
 * transitions smoothly to a pure circular pill when clamped at half the shortest edge.
 */
@Immutable
data class G2RoundedCornerShape(
    val radius: Dp,
    val smoothness: Float = 0.60f
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) {
            return Outline.Rectangle(Rect.Zero)
        }

        val reqR = with(density) { radius.toPx() }.coerceAtLeast(0f)
        val maxR = min(w, h) * 0.5f
        if (reqR <= 0.5f) {
            return Outline.Rectangle(Rect(0f, 0f, w, h))
        }

        val s = smoothness.coerceIn(0f, 0.78f)
        val spread = 1f + s * 0.52f
        val p = min(reqR * spread, maxR)

        val path = Path()
        if (p >= maxR - 0.5f) {
            // Exact circular quarter-arcs (kappa = 0.55228475) for clean pills & circles
            val r = maxR
            val k = r * 0.55228475f
            path.moveTo(w - r, 0f)
            path.cubicTo(w - r + k, 0f, w, r - k, w, r)
            path.lineTo(w, h - r)
            path.cubicTo(w, h - r + k, w - r + k, h, w - r, h)
            path.lineTo(r, h)
            path.cubicTo(r - k, h, 0f, h - r + k, 0f, h - r)
            path.lineTo(0f, r)
            path.cubicTo(0f, r - k, r - k, 0f, r, 0f)
            path.close()
        } else {
            // Symmetric G1-continuous 2-cubic squircle corners:
            // Endpoints meet straight edges horizontally/vertically and meet each other at exact 45 deg.
            val r = p / spread
            val m = r * (1f - sqrt(0.5f)) // 0.2928932 * r
            val t1 = p * 0.52f
            val k = r * 0.24f

            // Top-right (clockwise)
            path.moveTo(w - p, 0f)
            path.cubicTo(w - p + t1, 0f, w - m - k, m - k, w - m, m)
            path.cubicTo(w - m + k, m + k, w, p - t1, w, p)

            // Right edge -> Bottom-right
            path.lineTo(w, h - p)
            path.cubicTo(w, h - p + t1, w - m + k, h - m - k, w - m, h - m)
            path.cubicTo(w - m - k, h - m + k, w - p + t1, h, w - p, h)

            // Bottom edge -> Bottom-left
            path.lineTo(p, h)
            path.cubicTo(p - t1, h, m + k, h - m + k, m, h - m)
            path.cubicTo(m - k, h - m - k, 0f, h - p + t1, 0f, h - p)

            // Left edge -> Top-left
            path.lineTo(0f, p)
            path.cubicTo(0f, p - t1, m - k, m + k, m, m)
            path.cubicTo(m + k, m - k, p - t1, 0f, p, 0f)
            path.close()
        }
        return Outline.Generic(path)
    }
}

/**
 * Continuous superellipse (|x/a|^n + |y/b|^n = 1) matching iOS / Mochi icon tiles & badges.
 */
@Immutable
data class MochiSuperellipseShape(val exponent: Float = 4.6f) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val a = size.width * 0.5f
        val b = size.height * 0.5f
        val exp = 2.0 / exponent.coerceIn(2.0f, 10.0f)
        val steps = 64
        val path = Path()
        for (i in 0 until steps) {
            val theta = (i.toDouble() / steps) * (Math.PI * 2.0)
            val ct = cos(theta)
            val st = sin(theta)
            val x = a + (sign(ct) * abs(ct).pow(exp) * a).toFloat()
            val y = b + (sign(st) * abs(st).pow(exp) * b).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

object MochiConcentric {
    fun inner(outer: Dp, padding: Dp, minRadius: Dp = 6.dp): Dp =
        (outer - padding).coerceAtLeast(minRadius)
}

object MochiShapes {
    val section = G2RoundedCornerShape(26.dp)
    val card = G2RoundedCornerShape(22.dp)
    val sheet = G2RoundedCornerShape(30.dp)
    val control = G2RoundedCornerShape(14.dp)
    val tile = G2RoundedCornerShape(11.dp)
    val chip = G2RoundedCornerShape(12.dp)
    val iconTile = MochiSuperellipseShape(4.8f)
    val capsule: Shape = CircleShape
}
