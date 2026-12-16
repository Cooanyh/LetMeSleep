package com.letmesleep.app.feature.report

import android.graphics.Bitmap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.letmesleep.app.domain.briefing.BriefingThemeMode

@Immutable
data class PillowPostPalette(
    val isNightInk: Boolean,
    val paperBg: Color,
    val paperSurface: Color,
    val paperElevated: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val accentCrimson: Color,
    val accentGold: Color,
    val accentSage: Color,
    val ruleHeavy: Color,
    val ruleHairline: Color,
    val chipBg: Color,
    val urgentBg: Color
)

val DayPaperPalette = PillowPostPalette(
    isNightInk = false,
    paperBg = Color(0xFFF5F0E6),
    paperSurface = Color(0xFFEDE6D7),
    paperElevated = Color(0xFFFAF6ED),
    inkPrimary = Color(0xFF24211D),
    inkSecondary = Color(0xFF5A544C),
    inkMuted = Color(0xFF777069),
    accentCrimson = Color(0xFF922F2F),
    accentGold = Color(0xFF8B673C),
    accentSage = Color(0xFF3B6645),
    ruleHeavy = Color(0xFF2C2824),
    ruleHairline = Color(0xFFCEC5B6),
    chipBg = Color(0xFFE6DEC9),
    urgentBg = Color(0xFF922F2F).copy(alpha = 0.08f)
)

val NightInkPalette = PillowPostPalette(
    isNightInk = true,
    paperBg = Color(0xFF161412),
    paperSurface = Color(0xFF1E1B18),
    paperElevated = Color(0xFF25211D),
    inkPrimary = Color(0xFFECE5D8),
    inkSecondary = Color(0xFFB5ACA1),
    inkMuted = Color(0xFF857D74),
    accentCrimson = Color(0xFFC96E5B),
    accentGold = Color(0xFFC89B6E),
    accentSage = Color(0xFF6EA67B),
    ruleHeavy = Color(0xFF595047),
    ruleHairline = Color(0xFF332D27),
    chipBg = Color(0xFF28231E),
    urgentBg = Color(0xFFC96E5B).copy(alpha = 0.12f)
)

object PillowPostTypography {
    val masthead = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 46.sp,
        letterSpacing = 6.sp
    )
    val mastheadEnglish = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 3.2.sp
    )
    val leadHeadline = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 29.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.2).sp
    )
    val articleHeadline = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 30.sp
    )
    val subHeadline = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    )
    val sectionHeader = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 1.6.sp
    )
    val kicker = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 1.sp
    )
    val intro = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 28.sp
    )
    val body = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 27.sp
    )
    val bodyCompact = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 23.sp
    )
    val metadata = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontFeatureSettings = "tnum"
    )
    val caption = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum"
    )
}

val LocalPillowPostPalette = staticCompositionLocalOf { DayPaperPalette }

@Composable
fun resolvePillowPostPalette(themeMode: BriefingThemeMode): PillowPostPalette {
    val systemDark = isSystemInDarkTheme()
    val useNightInk = when (themeMode) {
        BriefingThemeMode.FOLLOW_SYSTEM -> systemDark
        BriefingThemeMode.DAY_PAPER -> false
        BriefingThemeMode.NIGHT_INK -> true
    }
    return if (useNightInk) NightInkPalette else DayPaperPalette
}

@Composable
fun PillowPostTheme(
    themeMode: BriefingThemeMode = BriefingThemeMode.FOLLOW_SYSTEM,
    content: @Composable () -> Unit
) {
    val palette = resolvePillowPostPalette(themeMode)
    CompositionLocalProvider(LocalPillowPostPalette provides palette, content = content)
}

/**
 * Generates and caches a tiny 96x96 paper grain tile once per theme mode
 * so subtle newsprint fiber adds tactile warmth without per-frame overhead.
 */
@Composable
fun rememberCachedPaperGrainBrush(isNightInk: Boolean): ShaderBrush {
    return remember(isNightInk) {
        val tile = buildPaperGrainTile(isNightInk)
        ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
    }
}

private fun buildPaperGrainTile(isNightInk: Boolean): ImageBitmap {
    val size = 96
    val pixels = IntArray(size * size)
    var seed = if (isNightInk) 0x51A7F3 else 0x39B2D1
    val darkDot = if (isNightInk) 0x08FFFFFF else 0x07000000
    val lightDot = if (isNightInk) 0x05000000 else 0x08FFFFFF
    for (i in pixels.indices) {
        seed = seed * 1664525 + 1013904223
        val v = (seed ushr 24) and 0xFF
        pixels[i] = when {
            v < 18 -> darkDot
            v > 238 -> lightDot
            else -> 0x00000000
        }
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}
