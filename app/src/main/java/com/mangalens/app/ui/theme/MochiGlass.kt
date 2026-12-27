package com.mangalens.app.ui.theme

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Real multi-tier Liquid Glass & Backdrop material engine inspired by mochi-compose:
 * - API 33+ (Android 13+): Real RenderEffect GPU blur of live scrolling content + AGSL RuntimeShader
 *   Fresnel optical rim, subtle chromatic edge dispersion & directional studio key sheen
 * - API 31–32 (Android 12–12L): Real RenderEffect GPU blur + dual-stop specular hairline border
 * - API 26–30 (Android 8–11): Crisp translucent frosted glass fallback + specular top-lit rim
 */
@Stable
class MochiBackdropState internal constructor(
    val layer: GraphicsLayer
) {
    var sourceOriginInRoot by mutableStateOf(Offset.Zero)
    var hasRecorded by mutableStateOf(false)
}

@Composable
fun rememberMochiBackdrop(): MochiBackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { MochiBackdropState(layer) }
}

val LocalMochiBackdrop = compositionLocalOf<MochiBackdropState?> { null }
val LocalMochiGlassEnabled = compositionLocalOf { true }

/**
 * Records the scrolling root content layer into [backdrop].
 * Floating liquid-glass chrome MUST sit outside this subtree to prevent recursion.
 */
fun Modifier.mochiBackdropSource(backdrop: MochiBackdropState): Modifier = this
    .onGloballyPositioned { coords: LayoutCoordinates ->
        backdrop.sourceOriginInRoot = coords.positionInRoot()
    }
    .drawWithContent {
        backdrop.layer.record {
            this@drawWithContent.drawContent()
        }
        backdrop.hasRecorded = true
        drawLayer(backdrop.layer)
    }

private const val LIQUID_GLASS_RIM_AGSL = """
uniform float2 uSize;
uniform float uDark;
uniform float uCornerRadius;
uniform float uRimWidth;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

half4 main(float2 fragCoord) {
    float2 halfSize = max(uSize * 0.5, float2(1.0));
    float2 p = fragCoord - halfSize;
    float r = clamp(uCornerRadius, 1.0, min(halfSize.x, halfSize.y));
    float d = sdRoundedBox(p, halfSize, r);

    float2 uv = fragCoord / max(uSize, float2(1.0));
    float keyLight = pow(clamp(1.0 - (uv.x * 0.42 + uv.y * 0.96), 0.0, 1.0), 2.1);
    float bottomBounce = pow(clamp(uv.y * 0.85 + uv.x * 0.15, 0.0, 1.0), 3.0);

    float rimMask = smoothstep(-uRimWidth * 2.2, -0.35, d) * smoothstep(0.5, -0.1, d);
    float outerHighlight = smoothstep(-uRimWidth * 1.15, -0.15, d) * (0.45 + 0.55 * keyLight);

    // Subtle cool-warm Fresnel prismatic shift strictly along grazed edges
    float prismMix = clamp((uv.x - uv.y) * 0.5 + 0.5, 0.0, 1.0);
    half3 prism = mix(half3(0.72, 0.88, 1.0), half3(1.0, 0.88, 0.96), prismMix);
    half3 whiteCol = half3(1.0, 1.0, 1.0);

    half sheenAlpha = uDark > 0.5 ? (keyLight * 0.12 + bottomBounce * 0.06) : (keyLight * 0.26 + bottomBounce * 0.09);
    half rimAlpha = uDark > 0.5 ? (rimMask * 0.22 + outerHighlight * 0.34) : (rimMask * 0.24 + outerHighlight * 0.46);
    half3 col = mix(whiteCol, prism, 0.38 * rimMask);
    half a = clamp(sheenAlpha + rimAlpha, 0.0, 0.68);
    return half4(col * a, a);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createLiquidGlassShader(w: Float, h: Float, isDark: Boolean, cornerPx: Float, rimPx: Float): RuntimeShader =
    RuntimeShader(LIQUID_GLASS_RIM_AGSL).apply {
        setFloatUniform("uSize", w, h)
        setFloatUniform("uDark", if (isDark) 1f else 0f)
        setFloatUniform("uCornerRadius", cornerPx)
        setFloatUniform("uRimWidth", rimPx)
    }

/**
 * Genuine multi-layer Liquid Glass container:
 * Layer 1 (GPU): Blurred live slice of [backdrop] strictly clipped to [shape] (API 31+)
 * Layer 2 (Optics): Frosted luminance tint + AGSL Fresnel prismatic rim & studio sheen (API 33+)
 * Layer 3 (Content): Unblurred crisp foreground [content]
 */
@Composable
fun MochiGlassSurface(
    shape: Shape,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = LocalMochiGlassEnabled.current,
    backdrop: MochiBackdropState? = LocalMochiBackdrop.current,
    blurRadius: Dp = 24.dp,
    shadowElevation: Dp = 14.dp,
    tintColor: Color = if (isDark) Color(0x8A1C1C1E) else Color(0xB4FFFFFF),
    solidFallbackColor: Color = if (isDark) Color(0xEC1C1C1E) else Color(0xF2FFFFFF),
    rimCornerDp: Dp = 32.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val canBlur = enabled && backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var boxOrigin by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .shadow(
                elevation = shadowElevation,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (isDark) 0.55f else 0.16f),
                spotColor = Color.Black.copy(alpha = if (isDark) 0.65f else 0.22f)
            )
            .clip(shape)
            .onGloballyPositioned { boxOrigin = it.positionInRoot() }
    ) {
        // Layer 1: real GPU-blurred live backdrop slice (does NOT blur foreground content!)
        if (canBlur && backdrop != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        clip = true
                        val px = blurRadius.toPx().coerceAtLeast(1f)
                        renderEffect = RenderEffect.createBlurEffect(px, px, Shader.TileMode.CLAMP)
                            .asComposeRenderEffect()
                    }
                    .drawWithContent {
                        if (backdrop.hasRecorded) {
                            val relX = backdrop.sourceOriginInRoot.x - boxOrigin.x
                            val relY = backdrop.sourceOriginInRoot.y - boxOrigin.y
                            translate(left = relX, top = relY) {
                                drawLayer(backdrop.layer)
                            }
                        }
                    }
            )
        }

        // Layer 2: adaptive frosted tint + AGSL liquid-glass specular rim & caustic sheen
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithCache {
                    val outline = shape.createOutline(size, layoutDirection, this)
                    val path = Path().apply {
                        when (outline) {
                            is Outline.Generic -> addPath(outline.path)
                            is Outline.Rounded -> addRoundRect(outline.roundRect)
                            is Outline.Rectangle -> addRect(outline.rect)
                        }
                    }
                    val strokeW = 0.9.dp.toPx()
                    val topLightRim = Brush.linearGradient(
                        0f to Color.White.copy(alpha = if (isDark) 0.36f else 0.85f),
                        0.45f to Color.White.copy(alpha = if (isDark) 0.12f else 0.26f),
                        1f to Color.White.copy(alpha = if (isDark) 0.20f else 0.45f)
                    )
                    val shaderBrush = if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        runCatching {
                            val cornerPx = rimCornerDp.toPx().coerceAtMost(minOf(size.width, size.height) * 0.5f)
                            val rimPx = 1.65.dp.toPx()
                            ShaderBrush(createLiquidGlassShader(size.width, size.height, isDark, cornerPx, rimPx))
                        }.getOrNull()
                    } else null
                    val fillColor = if (canBlur) tintColor else solidFallbackColor
                    val fallbackSheen = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (isDark) 0.14f else 0.45f),
                        0.55f to Color.Transparent,
                        1f to Color.Black.copy(alpha = if (isDark) 0.14f else 0.03f)
                    )

                    onDrawBehind {
                        drawRect(color = fillColor)
                        if (shaderBrush != null) {
                            drawRect(brush = shaderBrush)
                        } else if (enabled) {
                            drawRect(brush = fallbackSheen)
                        }
                        drawPath(path = path, brush = topLightRim, style = Stroke(width = strokeW))
                    }
                }
        )

        // Layer 3: crisp foreground content
        content()
    }
}

/**
 * Progressive blurred top/bottom edge chrome backing floating nav titles and capsule bars.
 */
@Composable
fun MochiBlurredBackdropLayer(
    backdrop: MochiBackdropState?,
    isDark: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    blurRadius: Dp = 20.dp,
    tintColor: Color = if (isDark) Color(0x9E000000) else Color(0xBBF2F2F7),
    fadeTopToBottom: Boolean = true
) {
    val canBlur = enabled && backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var stripOrigin by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .onGloballyPositioned { stripOrigin = it.positionInRoot() }
            .graphicsLayer {
                clip = true
                if (canBlur) {
                    val px = blurRadius.toPx().coerceAtLeast(1f)
                    renderEffect = RenderEffect.createBlurEffect(px, px, Shader.TileMode.CLAMP)
                        .asComposeRenderEffect()
                }
            }
            .drawWithContent {
                if (canBlur && backdrop != null && backdrop.hasRecorded) {
                    val relX = backdrop.sourceOriginInRoot.x - stripOrigin.x
                    val relY = backdrop.sourceOriginInRoot.y - stripOrigin.y
                    translate(left = relX, top = relY) {
                        drawLayer(backdrop.layer)
                    }
                }
                drawContent()
            }
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawWithCache {
                    val stops = if (fadeTopToBottom) {
                        arrayOf(
                            0f to tintColor.copy(alpha = (tintColor.alpha * 1.15f).coerceAtMost(0.95f)),
                            0.60f to tintColor,
                            1f to Color.Transparent
                        )
                    } else {
                        arrayOf(
                            0f to Color.Transparent,
                            0.45f to tintColor,
                            1f to tintColor.copy(alpha = (tintColor.alpha * 1.15f).coerceAtMost(0.95f))
                        )
                    }
                    val brush = Brush.verticalGradient(colorStops = stops)
                    onDrawBehind { drawRect(brush = brush) }
                }
        )
    }
}

/**
 * Subtle radial fingertip press bloom inspired by mochi-compose's mochiPressGlow.
 */
fun Modifier.mochiPressGlow(
    interactionSource: InteractionSource,
    glowColor: Color = Color.White,
    maxAlpha: Float = 0.14f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val reduce = rememberReduceMotion()
    val alpha by animateFloatAsState(
        targetValue = if (pressed) maxAlpha else 0f,
        animationSpec = if (reduce) snap() else if (pressed) MotionTokens.pressDown() else MotionTokens.settle(),
        label = "mochi_glow_alpha"
    )
    this.drawWithContent {
        drawContent()
        if (alpha > 0.005f) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(glowColor.copy(alpha = alpha), Color.Transparent),
                    center = center,
                    radius = maxOf(size.width, size.height) * 0.72f
                )
            )
        }
    }
}
