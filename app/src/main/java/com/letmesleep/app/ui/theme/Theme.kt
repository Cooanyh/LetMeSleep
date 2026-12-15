package com.letmesleep.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val NightColors = darkColorScheme(
    primary = Color(0xFFE0B866),
    onPrimary = Color(0xFF1A2238),
    secondary = Color(0xFF8FB8DE),
    background = Color(0xFF0E1320),
    surface = Color(0xFF171E30),
    onBackground = Color(0xFFECEFF4),
    onSurface = Color(0xFFECEFF4),
    onSurfaceVariant = Color(0xFFAAB4C8),
    error = Color(0xFFE57373)
)

private val NapColors = lightColorScheme(
    primary = Color(0xFF28587B),
    onPrimary = Color.White,
    secondary = Color(0xFF4F8A8B),
    background = Color(0xFFF6F8FB),
    surface = Color.White,
    onBackground = Color(0xFF16202A),
    onSurface = Color(0xFF16202A),
    onSurfaceVariant = Color(0xFF536273),
    error = Color(0xFFC62828)
)

@Composable
fun LetMeSleepTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) NightColors else NapColors,
        content = content
    )
}
