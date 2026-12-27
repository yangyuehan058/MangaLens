package com.mangalens.app.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.PI

/**
 * Shared spring motion & concentric geometry tokens inspired by mochi-compose's spring system.
 * Response is expressed in seconds; stiffness = (2π / response)² at unit mass.
 */
object MotionTokens {
    fun <T> responseSpring(
        response: Float,
        dampingRatio: Float,
        visibilityThreshold: T? = null
    ): SpringSpec<T> {
        val omega = (2.0 * PI / response.toDouble())
        val stiffness = (omega * omega).toFloat()
        return spring(
            dampingRatio = dampingRatio,
            stiffness = stiffness,
            visibilityThreshold = visibilityThreshold
        )
    }

    // Core semantic motion tiers
    fun <T> page(): SpringSpec<T> = responseSpring(response = 0.40f, dampingRatio = 1.00f)
    fun <T> present(): SpringSpec<T> = responseSpring(response = 0.38f, dampingRatio = 0.86f)
    fun <T> pop(): SpringSpec<T> = responseSpring(response = 0.34f, dampingRatio = 0.78f)
    fun <T> control(): SpringSpec<T> = responseSpring(response = 0.32f, dampingRatio = 0.86f)
    fun <T> settle(): SpringSpec<T> = responseSpring(response = 0.26f, dampingRatio = 1.00f)
    fun <T> quickSettle(): SpringSpec<T> = responseSpring(response = 0.16f, dampingRatio = 1.00f)
    fun <T> bounce(): SpringSpec<T> = responseSpring(response = 0.34f, dampingRatio = 0.58f)
    fun <T> pressDown(): SpringSpec<T> = responseSpring(response = 0.18f, dampingRatio = 0.72f)
    fun <T> pressRelease(): SpringSpec<T> = responseSpring(response = 0.36f, dampingRatio = 0.64f)

    // Concentric corner geometry tokens
    val CardCorner = 22.dp
    val SheetCorner = 26.dp
    val InnerCorner = 12.dp
    val ControlCorner = 13.dp
    val PillMinHeight = 44.dp
}

/**
 * Checks Android's system animator duration scale so users with reduced-motion enabled
 * get crisp zero-latency snaps instead of spring oscillations.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale <= 0.01f
        }.getOrDefault(false)
    }
}

/**
 * Gentle tactile press scale that preserves readability and follows system reduce-motion settings.
 */
fun Modifier.pressScale(
    interactionSource: InteractionSource,
    pressedScale: Float = 0.968f
): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val reduce = rememberReduceMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = when {
            reduce -> snap()
            pressed -> MotionTokens.pressDown()
            else -> MotionTokens.pressRelease()
        },
        label = "press_scale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
