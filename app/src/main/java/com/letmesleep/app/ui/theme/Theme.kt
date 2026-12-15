package com.letmesleep.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object IosPalette {
    val ObsidianBase = Color(0xFF060812)
    val DeepNightSurface = Color(0xFF0E1324)
    val GlassCardSurface = Color(0xFF151B2E).copy(alpha = 0.78f)
    val GlassElevated = Color(0xFF1F2740).copy(alpha = 0.86f)
    val AuroraIndigo = Color(0xFF5E7CE2)
    val AuroraViolet = Color(0xFF8B5CF6)
    val VelvetIndigo = Color(0xFF4F5BD5)
    val MoonlightGold = Color(0xFFFFDE82)
    val MoonlightAmber = Color(0xFFFFB84D)
    val EmeraldGuard = Color(0xFF34D399)
    val WarmAmber = Color(0xFFFBBF24)
    val AlarmCoral = Color(0xFFFF4D5A)

    val Black = ObsidianBase
    val GroupedSurface = Color(0xFF131829).copy(alpha = 0.84f)
    val ElevatedSurface = Color(0xFF1E253D).copy(alpha = 0.92f)
    val SegmentedThumb = Color(0xFF283252)
    val Separator = Color(0xFF6B7AA8).copy(alpha = 0.24f)

    val AccentBlue = Color(0xFF4C8DFF)
    val IceBlue = Color(0xFF38BDF8)

    val LabelPrimary = Color(0xFFF4F6FF)
    val LabelSecondary = Color(0xFFA3ACC8)
    val LabelTertiary = Color(0xFF687394)

    val Green = EmeraldGuard
    val Amber = WarmAmber
    val Red = AlarmCoral

    val WeChatGreen = Color(0xFF07C160)
    val QqBlue = Color(0xFF12B7F5)
}

private val IosDarkScheme = darkColorScheme(
    primary = IosPalette.AccentBlue,
    onPrimary = Color.White,
    primaryContainer = IosPalette.GlassElevated,
    onPrimaryContainer = IosPalette.AccentBlue,
    secondary = IosPalette.IceBlue,
    onSecondary = Color.Black,
    secondaryContainer = IosPalette.GlassElevated,
    onSecondaryContainer = IosPalette.IceBlue,
    background = IosPalette.ObsidianBase,
    onBackground = IosPalette.LabelPrimary,
    surface = IosPalette.DeepNightSurface,
    onSurface = IosPalette.LabelPrimary,
    surfaceVariant = IosPalette.GlassElevated,
    onSurfaceVariant = IosPalette.LabelSecondary,
    outline = IosPalette.Separator,
    error = IosPalette.AlarmCoral,
    onError = Color.White,
    errorContainer = Color(0xFF3A1618),
    onErrorContainer = Color(0xFFFFB4AB)
)

val LetMeSleepTypography = Typography(
    displayLarge = TextStyle(
        fontSize = 54.sp,
        lineHeight = 60.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-1.2).sp,
        fontFeatureSettings = "tnum"
    ),
    displaySmall = TextStyle(
        fontSize = 42.sp,
        lineHeight = 48.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.8).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        fontFeatureSettings = "tnum"
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    )
)

@Composable
fun LetMeSleepTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = IosDarkScheme,
        typography = LetMeSleepTypography,
        content = content
    )
}
