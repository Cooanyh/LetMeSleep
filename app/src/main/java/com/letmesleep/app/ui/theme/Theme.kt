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
    val Black = Color(0xFF000000)
    val GroupedSurface = Color(0xFF1C1C1E)
    val ElevatedSurface = Color(0xFF2C2C2E)
    val SegmentedThumb = Color(0xFF3A3A3C)
    val Separator = Color(0xFF545458).copy(alpha = 0.55f)

    val AccentBlue = Color(0xFF0A84FF)
    val IceBlue = Color(0xFF38BDF8)

    val LabelPrimary = Color(0xFFFFFFFF)
    val LabelSecondary = Color(0xFF98989F)
    val LabelTertiary = Color(0xFF636366)

    val Green = Color(0xFF30D158)
    val Amber = Color(0xFFFF9F0A)
    val Red = Color(0xFFFF453A)

    val WeChatGreen = Color(0xFF07C160)
    val QqBlue = Color(0xFF12B7F5)
}

private val IosDarkScheme = darkColorScheme(
    primary = IosPalette.AccentBlue,
    onPrimary = Color.White,
    primaryContainer = IosPalette.ElevatedSurface,
    onPrimaryContainer = IosPalette.AccentBlue,
    secondary = IosPalette.IceBlue,
    onSecondary = Color.Black,
    secondaryContainer = IosPalette.ElevatedSurface,
    onSecondaryContainer = IosPalette.IceBlue,
    background = IosPalette.Black,
    onBackground = IosPalette.LabelPrimary,
    surface = IosPalette.GroupedSurface,
    onSurface = IosPalette.LabelPrimary,
    surfaceVariant = IosPalette.ElevatedSurface,
    onSurfaceVariant = IosPalette.LabelSecondary,
    outline = IosPalette.Separator,
    error = IosPalette.Red,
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
