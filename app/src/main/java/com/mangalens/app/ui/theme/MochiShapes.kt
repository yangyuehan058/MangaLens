package com.mangalens.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Immutable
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

/**
 * G2-style continuous-curvature rounded rectangle (Kyant / iOS 26 squircle shoulder).
 * Eliminates the abrupt curvature jump where a straight edge meets a circular arc.
 */
@Immutable
data class G2RoundedCornerShape(
    val radius: Dp,
    val smoothness: Float = 0.62f
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val w = size.width
        val h = size.height
        val r = with(density) { radius.toPx() }.coerceAtLeast(0f)
        val maxR = min(w, h) * 0.5f
        val effectiveR = r.coerceAtMost(maxR)
        if (effectiveR <= 0.5f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, 0f, w, h))
        }

        // Smooth shoulder pull: extends transition length along straight edge cleanly
        val s = smoothness.coerceIn(0f, 0.85f)
        val p = min(effectiveR * (1f + s * 0.58f), maxR)
        val c1 = p * 0.44f
        val c2 = effectiveR * 0.14f

        val path = Path().apply {
            // Start on top edge left of top-right corner
            moveTo(w - p, 0f)
            cubicTo(w - c1, 0f, w - c2, 0f, w - effectiveR * 0.24f, effectiveR * 0.24f)
            cubicTo(w, c2, w, c1, w, p)

            // Right edge -> bottom-right corner
            lineTo(w, h - p)
            cubicTo(w, h - c1, w, h - c2, w - effectiveR * 0.24f, h - effectiveR * 0.24f)
            cubicTo(w - c2, h, w - c1, h, w - p, h)

            // Bottom edge -> bottom-left corner
            lineTo(p, h)
            cubicTo(c1, h, c2, h, effectiveR * 0.24f, h - effectiveR * 0.24f)
            cubicTo(0f, h - c2, 0f, h - c1, 0f, h - p)

            // Left edge -> top-left corner
            lineTo(0f, p)
            cubicTo(0f, c1, 0f, c2, effectiveR * 0.24f, effectiveR * 0.24f)
            cubicTo(c2, 0f, c1, 0f, p, 0f)
            close()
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
