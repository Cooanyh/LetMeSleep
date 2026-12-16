package com.letmesleep.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class IosColorTokens(
    val isDark: Boolean,
    val systemBackground: Color,
    val secondaryGroupedBackground: Color,
    val tertiaryGroupedBackground: Color,
    val elevatedBackground: Color,
    val barBackground: Color,
    val separator: Color,
    val labelPrimary: Color,
    val labelSecondary: Color,
    val labelTertiary: Color,
    val accentBlue: Color,
    val sleepIndigo: Color,
    val napTeal: Color,
    val green: Color,
    val orange: Color,
    val red: Color,
    val switchOffTrack: Color,
    val segmentedBackground: Color,
    val segmentedThumb: Color,
    val weChatGreen: Color,
    val qqBlue: Color
)

val IosLightTokens = IosColorTokens(
    isDark = false,
    systemBackground = Color(0xFFF2F2F7),
    secondaryGroupedBackground = Color(0xFFFFFFFF),
    tertiaryGroupedBackground = Color(0xFFEFEFF4),
    elevatedBackground = Color(0xFFFFFFFF),
    barBackground = Color(0xFFF9F9F9).copy(alpha = 0.94f),
    separator = Color(0xFF3C3C43).copy(alpha = 0.18f),
    labelPrimary = Color(0xFF000000),
    labelSecondary = Color(0xFF6C6C70),
    labelTertiary = Color(0xFFAEAEB2),
    accentBlue = Color(0xFF007AFF),
    sleepIndigo = Color(0xFF5856D6),
    napTeal = Color(0xFF32ADE6),
    green = Color(0xFF34C759),
    orange = Color(0xFFFF9500),
    red = Color(0xFFFF3B30),
    switchOffTrack = Color(0xFFE5E5EA),
    segmentedBackground = Color(0xFF767680).copy(alpha = 0.12f),
    segmentedThumb = Color(0xFFFFFFFF),
    weChatGreen = Color(0xFF07C160),
    qqBlue = Color(0xFF12B7F5)
)

val IosDarkTokens = IosColorTokens(
    isDark = true,
    systemBackground = Color(0xFF000000),
    secondaryGroupedBackground = Color(0xFF1C1C1E),
    tertiaryGroupedBackground = Color(0xFF2C2C2E),
    elevatedBackground = Color(0xFF1C1C1E),
    barBackground = Color(0xFF161618).copy(alpha = 0.92f),
    separator = Color(0xFF545458).copy(alpha = 0.55f),
    labelPrimary = Color(0xFFFFFFFF),
    labelSecondary = Color(0xFF98989F),
    labelTertiary = Color(0xFF636366),
    accentBlue = Color(0xFF0A84FF),
    sleepIndigo = Color(0xFF5E5CE6),
    napTeal = Color(0xFF64D2FF),
    green = Color(0xFF30D158),
    orange = Color(0xFFFF9F0A),
    red = Color(0xFFFF453A),
    switchOffTrack = Color(0xFF39393D),
    segmentedBackground = Color(0xFF767680).copy(alpha = 0.24f),
    segmentedThumb = Color(0xFF636366),
    weChatGreen = Color(0xFF07C160),
    qqBlue = Color(0xFF12B7F5)
)

val LocalIosColors = staticCompositionLocalOf { IosDarkTokens }

object IosTheme {
    val colors: IosColorTokens
        @Composable get() = LocalIosColors.current
}

private val MaterialLightScheme = lightColorScheme(
    primary = IosLightTokens.accentBlue,
    onPrimary = Color.White,
    primaryContainer = IosLightTokens.tertiaryGroupedBackground,
    onPrimaryContainer = IosLightTokens.accentBlue,
    secondary = IosLightTokens.sleepIndigo,
    onSecondary = Color.White,
    background = IosLightTokens.systemBackground,
    onBackground = IosLightTokens.labelPrimary,
    surface = IosLightTokens.secondaryGroupedBackground,
    onSurface = IosLightTokens.labelPrimary,
    surfaceVariant = IosLightTokens.tertiaryGroupedBackground,
    onSurfaceVariant = IosLightTokens.labelSecondary,
    outline = IosLightTokens.separator,
    error = IosLightTokens.red,
    onError = Color.White
)

private val MaterialDarkScheme = darkColorScheme(
    primary = IosDarkTokens.accentBlue,
    onPrimary = Color.White,
    primaryContainer = IosDarkTokens.tertiaryGroupedBackground,
    onPrimaryContainer = IosDarkTokens.accentBlue,
    secondary = IosDarkTokens.sleepIndigo,
    onSecondary = Color.White,
    background = IosDarkTokens.systemBackground,
    onBackground = IosDarkTokens.labelPrimary,
    surface = IosDarkTokens.secondaryGroupedBackground,
    onSurface = IosDarkTokens.labelPrimary,
    surfaceVariant = IosDarkTokens.tertiaryGroupedBackground,
    onSurfaceVariant = IosDarkTokens.labelSecondary,
    outline = IosDarkTokens.separator,
    error = IosDarkTokens.red,
    onError = Color.White
)

val LetMeSleepTypography = Typography(
    displayLarge = TextStyle(
        fontSize = 62.sp,
        lineHeight = 68.sp,
        fontWeight = FontWeight.Light,
        letterSpacing = (-1.5).sp,
        fontFeatureSettings = "tnum"
    ),
    displaySmall = TextStyle(
        fontSize = 38.sp,
        lineHeight = 44.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.8).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleSmall = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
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
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
    labelMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 17.sp,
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
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val tokens = if (darkTheme) IosDarkTokens else IosLightTokens
    val scheme = if (darkTheme) MaterialDarkScheme else MaterialLightScheme
    CompositionLocalProvider(LocalIosColors provides tokens) {
        MaterialTheme(
            colorScheme = scheme,
            typography = LetMeSleepTypography,
            content = content
        )
    }
}
