package com.mangalens.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mangalens.app.core.ThemeMode

/**
 * Mochi / iOS 26 semantic palette:
 * - Light: Crisp cool grouped canvas (#F2F2F7) + elevated pure-white cards (#FFFFFF) + cobalt accent (#0A66FF)
 * - Dark (OLED Pure Black default): #000000 canvas + #1C1C1E elevated grouped cards + luminous #409CFF accent
 */
private val MochiBlueLight = Color(0xFF0A66FF)
private val MochiBlueContainerLight = Color(0xFFE5F0FF)
private val MochiBlueOnContainerLight = Color(0xFF0842A6)
private val MochiBlueDark = Color(0xFF409CFF)
private val MochiBlueContainerDark = Color(0xFF142A4A)
private val MochiBlueOnContainerDark = Color(0xFFD6E9FF)

// iOS 26 grouped surfaces
private val LightGroupedBg = Color(0xFFF2F2F7)
private val LightCard = Color(0xFFFFFFFF)
private val LightFill = Color(0xFFE9E9EE)
private val LightFillHigh = Color(0xFFDFDFE6)
private val LightLabel = Color(0xFF000000)
private val LightSecondaryLabel = Color(0xFF6C6C70)
private val LightSeparator = Color(0x283C3C43)

private val DarkOledBg = Color(0xFF000000)
private val DarkOledCard = Color(0xFF1C1C1E)
private val DarkOledFill = Color(0xFF2C2C2E)
private val DarkOledFillHigh = Color(0xFF3A3A3C)
private val DarkGraphiteBg = Color(0xFF0F1115)
private val DarkGraphiteCard = Color(0xFF191C22)
private val DarkGraphiteFill = Color(0xFF262A33)
private val DarkGraphiteFillHigh = Color(0xFF333844)
private val DarkLabel = Color(0xFFFFFFFF)
private val DarkSecondaryLabel = Color(0xFF98989F)
private val DarkSeparator = Color(0x2EEBEBF5)

// Status & icon-tile accent hues (restrained iOS 26 semantic palette)
val StatusOkLight = Color(0xFF1F8A4C)
val StatusOkDark = Color(0xFF32D74B)
val StatusOkBgLight = Color(0xFFE2F5EA)
val StatusOkBgDark = Color(0xFF183321)
val StatusWarnLight = Color(0xFFC26D00)
val StatusWarnDark = Color(0xFFFFB340)
val StatusWarnBgLight = Color(0xFFFFF1DC)
val StatusWarnBgDark = Color(0xFF3B2B14)
val StatusDangerLight = Color(0xFFD92D20)
val StatusDangerDark = Color(0xFFFF453A)

val TileBlue = Color(0xFF0A84FF)
val TileIndigo = Color(0xFF5E5CE6)
val TilePurple = Color(0xFFBF5AF2)
val TileTeal = Color(0xFF30B0C7)
val TileGreen = Color(0xFF30D158)
val TileOrange = Color(0xFFFF9F0A)
val TileRose = Color(0xFFFF375F)
val TileSlate = Color(0xFF636366)

private val MochiLightColors = lightColorScheme(
    primary = MochiBlueLight,
    onPrimary = Color.White,
    primaryContainer = MochiBlueContainerLight,
    onPrimaryContainer = MochiBlueOnContainerLight,
    secondary = Color(0xFF5A6577),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8ECF2),
    onSecondaryContainer = Color(0xFF1E293B),
    background = LightGroupedBg,
    onBackground = LightLabel,
    surface = LightGroupedBg,
    onSurface = LightLabel,
    surfaceVariant = LightFill,
    onSurfaceVariant = LightSecondaryLabel,
    surfaceContainerLowest = LightCard,
    surfaceContainerLow = LightCard,
    surfaceContainer = LightFill,
    surfaceContainerHigh = LightFillHigh,
    surfaceContainerHighest = Color(0xFFD4D4DC),
    outline = Color(0xFF8E8E93),
    outlineVariant = LightSeparator,
    error = StatusDangerLight,
    onError = Color.White
)

private fun buildDarkColors(pureBlack: Boolean) = darkColorScheme(
    primary = MochiBlueDark,
    onPrimary = Color(0xFF001C3D),
    primaryContainer = MochiBlueContainerDark,
    onPrimaryContainer = MochiBlueOnContainerDark,
    secondary = Color(0xFFAEAEB2),
    onSecondary = Color(0xFF1C1C1E),
    secondaryContainer = if (pureBlack) DarkOledFill else DarkGraphiteFill,
    onSecondaryContainer = Color(0xFFE5E5EA),
    background = if (pureBlack) DarkOledBg else DarkGraphiteBg,
    onBackground = DarkLabel,
    surface = if (pureBlack) DarkOledBg else DarkGraphiteBg,
    onSurface = DarkLabel,
    surfaceVariant = if (pureBlack) DarkOledFill else DarkGraphiteFill,
    onSurfaceVariant = DarkSecondaryLabel,
    surfaceContainerLowest = if (pureBlack) Color(0xFF0E0E10) else Color(0xFF14161B),
    surfaceContainerLow = if (pureBlack) DarkOledCard else DarkGraphiteCard,
    surfaceContainer = if (pureBlack) DarkOledFill else DarkGraphiteFill,
    surfaceContainerHigh = if (pureBlack) DarkOledFillHigh else DarkGraphiteFillHigh,
    surfaceContainerHighest = if (pureBlack) Color(0xFF48484A) else Color(0xFF404654),
    outline = Color(0xFF636366),
    outlineVariant = DarkSeparator,
    error = StatusDangerDark,
    onError = Color(0xFF3E0A07)
)

private val MochiTypography = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp),
    headlineMedium = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
    titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    labelSmall = TextStyle(fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun MangaLensTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    pureBlackDark: Boolean = true,
    glassMaterialEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(LocalMochiGlassEnabled provides glassMaterialEnabled) {
        MaterialTheme(
            colorScheme = if (dark) buildDarkColors(pureBlackDark) else MochiLightColors,
            typography = MochiTypography,
            content = content
        )
    }
}

/**
 * Mochi / iOS 26 elevated solid grouped section card with G2 continuous corners.
 * Pure solid tonal elevation over grouped canvas (no muddy borders or nested fake glass).
 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    shape: Shape = MochiShapes.section,
    cornerRadius: Dp? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    bordered: Boolean = false,
    contentPadding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val resolvedShape = cornerRadius?.let { G2RoundedCornerShape(it) } ?: shape
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = resolvedShape,
        color = containerColor,
        tonalElevation = 0.dp,
        border = if (bordered) {
            BorderStroke(0.55.dp, MaterialTheme.colorScheme.outlineVariant)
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
