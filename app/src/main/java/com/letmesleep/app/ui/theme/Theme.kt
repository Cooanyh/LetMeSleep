package com.letmesleep.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object LetMeSleepPalette {
    val DeepSky = Color(0xFF070B14)
    val Midnight = Color(0xFF0D1424)
    val GlassSurface = Color(0xFF141D31)
    val GlassSurfaceElevated = Color(0xFF1B2640)
    val HairlineBorder = Color(0xFF283654)
    val HairlineHighlight = Color(0x33FFFFFF)

    val MoonlightGold = Color(0xFFE8C57B)
    val MoonlightGoldSoft = Color(0x26E8C57B)
    val DawnTeal = Color(0xFF5EEAD4)
    val DawnTealSoft = Color(0x265EEAD4)

    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    val HealthyEmerald = Color(0xFF4ADE80)
    val HealthyEmeraldSoft = Color(0x224ADE80)
    val WarningAmber = Color(0xFFFBBF24)
    val WarningAmberSoft = Color(0x22FBBF24)
    val CoralError = Color(0xFFF87171)
    val CoralErrorSoft = Color(0x24F87171)

    val WeChatGreen = Color(0xFF07C160)
    val QqBlue = Color(0xFF12B7F5)
}

private val NocturneColorScheme = darkColorScheme(
    primary = LetMeSleepPalette.MoonlightGold,
    onPrimary = Color(0xFF1A1407),
    primaryContainer = LetMeSleepPalette.GlassSurfaceElevated,
    onPrimaryContainer = LetMeSleepPalette.MoonlightGold,
    secondary = LetMeSleepPalette.DawnTeal,
    onSecondary = Color(0xFF05201C),
    secondaryContainer = LetMeSleepPalette.GlassSurfaceElevated,
    onSecondaryContainer = LetMeSleepPalette.DawnTeal,
    background = LetMeSleepPalette.DeepSky,
    onBackground = LetMeSleepPalette.TextPrimary,
    surface = LetMeSleepPalette.GlassSurface,
    onSurface = LetMeSleepPalette.TextPrimary,
    surfaceVariant = LetMeSleepPalette.GlassSurfaceElevated,
    onSurfaceVariant = LetMeSleepPalette.TextSecondary,
    outline = LetMeSleepPalette.HairlineBorder,
    error = LetMeSleepPalette.CoralError,
    onError = Color(0xFF2B0909),
    errorContainer = Color(0xFF3A1820),
    onErrorContainer = Color(0xFFFECACA)
)

val LetMeSleepTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 36.sp,
        lineHeight = 42.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Normal
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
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
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun LetMeSleepTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NocturneColorScheme,
        typography = LetMeSleepTypography,
        content = content
    )
}
