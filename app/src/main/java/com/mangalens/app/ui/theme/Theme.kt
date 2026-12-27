package com.mangalens.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangalens.app.core.ThemeMode

// Editorial Paper & Ink palette inspired by Mihon / Kotatsu / ReadYou
// Light: Warm archival paper + slate ink blue
private val PaperBg = Color(0xFFFAF9F6)
private val PaperSurfaceLow = Color(0xFFF3F1EC)
private val PaperSurface = Color(0xFFECE9E2)
private val PaperSurfaceHigh = Color(0xFFE4E0D8)
private val InkText = Color(0xFF1C1B19)
private val InkMuted = Color(0xFF66625B)
private val InkOutline = Color(0xFFD5D0C7)
private val SlateBlue = Color(0xFF2B4C7E)
private val SlateBlueContainer = Color(0xFFDCE5F2)
private val SlateBlueOnContainer = Color(0xFF162C4E)

// Dark: Warm charcoal (not neon navy) + muted mist blue
private val CharcoalBg = Color(0xFF121211)
private val CharcoalSurfaceLow = Color(0xFF1A1A18)
private val CharcoalSurface = Color(0xFF21211F)
private val CharcoalSurfaceHigh = Color(0xFF2B2B28)
private val PaperText = Color(0xFFEAE7E1)
private val PaperMuted = Color(0xFF9C978E)
private val CharcoalOutline = Color(0xFF34332F)
private val MistBlue = Color(0xFF9BB6DE)
private val MistBlueContainer = Color(0xFF273850)
private val MistBlueOnContainer = Color(0xFFDCE7F7)

val StatusOkLight = Color(0xFF2A6F4E)
val StatusOkDark = Color(0xFF7AC69E)
val StatusOkBgLight = Color(0xFFDCEEE4)
val StatusOkBgDark = Color(0xFF1F382B)
val StatusWarnLight = Color(0xFF9A6700)
val StatusWarnDark = Color(0xFFE2B761)
val StatusWarnBgLight = Color(0xFFF6EBD0)
val StatusWarnBgDark = Color(0xFF3A301A)
val StatusDangerLight = Color(0xFFB33A3A)
val StatusDangerDark = Color(0xFFE58B8B)

private val LightColors = lightColorScheme(
    primary = SlateBlue,
    onPrimary = Color.White,
    primaryContainer = SlateBlueContainer,
    onPrimaryContainer = SlateBlueOnContainer,
    secondary = Color(0xFF55606E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4E8EE),
    onSecondaryContainer = Color(0xFF1F2733),
    background = PaperBg,
    onBackground = InkText,
    surface = PaperBg,
    onSurface = InkText,
    surfaceVariant = PaperSurface,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = PaperSurfaceLow,
    surfaceContainer = PaperSurface,
    surfaceContainerHigh = PaperSurfaceHigh,
    surfaceContainerHighest = Color(0xFFDDD8CF),
    outline = Color(0xFF8C867C),
    outlineVariant = InkOutline,
    error = StatusDangerLight,
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = MistBlue,
    onPrimary = Color(0xFF132640),
    primaryContainer = MistBlueContainer,
    onPrimaryContainer = MistBlueOnContainer,
    secondary = Color(0xFFB6C0CF),
    onSecondary = Color(0xFF222A36),
    secondaryContainer = Color(0xFF2C313A),
    onSecondaryContainer = Color(0xFFDCE2EC),
    background = CharcoalBg,
    onBackground = PaperText,
    surface = CharcoalBg,
    onSurface = PaperText,
    surfaceVariant = CharcoalSurface,
    onSurfaceVariant = PaperMuted,
    surfaceContainerLowest = Color(0xFF0C0C0B),
    surfaceContainerLow = CharcoalSurfaceLow,
    surfaceContainer = CharcoalSurface,
    surfaceContainerHigh = CharcoalSurfaceHigh,
    surfaceContainerHighest = Color(0xFF363532),
    outline = Color(0xFF6E6B64),
    outlineVariant = CharcoalOutline,
    error = StatusDangerDark,
    onError = Color(0xFF421414)
)

private val EditorialTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun MangaLensTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = EditorialTypography,
        content = content
    )
}

/**
 * Clean flat Material 3 tonal section card with concentric-friendly radius and restrained hairline stroke.
 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = MotionTokens.CardCorner,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    bordered: Boolean = true,
    contentPadding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        tonalElevation = 0.dp,
        border = if (bordered) {
            androidx.compose.foundation.BorderStroke(0.65.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f))
        } else null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}
