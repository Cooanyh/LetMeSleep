package com.letmesleep.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.letmesleep.app.ui.theme.LetMeSleepPalette

enum class PillTone {
    HEALTHY,
    WARNING,
    ERROR,
    INFO,
    NEUTRAL
}

@Composable
fun TwilightBackground(
    accentColor: Color = LetMeSleepPalette.MoonlightGold,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(500),
        label = "twilight_accent"
    )
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        LetMeSleepPalette.Midnight,
                        LetMeSleepPalette.DeepSky,
                        Color(0xFF05080F)
                    )
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = 0.14f),
                        animatedAccent.copy(alpha = 0.04f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.12f),
                    radius = size.width * 0.85f
                ),
                center = Offset(size.width * 0.5f, size.height * 0.12f),
                radius = size.width * 0.85f
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = LetMeSleepPalette.HairlineBorder,
    containerColor: Color = LetMeSleepPalette.GlassSurface.copy(alpha = 0.88f),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    icon: ImageVector,
    tone: PillTone,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val (bg, fg, border) = when (tone) {
        PillTone.HEALTHY -> Triple(
            LetMeSleepPalette.HealthyEmeraldSoft,
            LetMeSleepPalette.HealthyEmerald,
            LetMeSleepPalette.HealthyEmerald.copy(alpha = 0.35f)
        )
        PillTone.WARNING -> Triple(
            LetMeSleepPalette.WarningAmberSoft,
            LetMeSleepPalette.WarningAmber,
            LetMeSleepPalette.WarningAmber.copy(alpha = 0.35f)
        )
        PillTone.ERROR -> Triple(
            LetMeSleepPalette.CoralErrorSoft,
            LetMeSleepPalette.CoralError,
            LetMeSleepPalette.CoralError.copy(alpha = 0.35f)
        )
        PillTone.INFO -> Triple(
            LetMeSleepPalette.DawnTealSoft,
            LetMeSleepPalette.DawnTeal,
            LetMeSleepPalette.DawnTeal.copy(alpha = 0.35f)
        )
        PillTone.NEUTRAL -> Triple(
            LetMeSleepPalette.GlassSurfaceElevated,
            LetMeSleepPalette.TextSecondary,
            LetMeSleepPalette.HairlineBorder
        )
    }

    val shape = RoundedCornerShape(50)
    val baseMod = modifier
        .clip(shape)
        .background(bg)
        .border(1.dp, border, shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 10.dp, vertical = 5.dp)

    Row(
        modifier = baseMod,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = text,
            tint = fg,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = fg
        )
    }
}

@Composable
fun SegmentedPillSelector(
    options: List<String>,
    selectedIndex: Int,
    accentColor: Color,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val containerShape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(LetMeSleepPalette.DeepSky.copy(alpha = 0.85f))
            .border(1.dp, LetMeSleepPalette.HairlineBorder, containerShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val bg by animateColorAsState(
                targetValue = if (selected) accentColor else Color.Transparent,
                animationSpec = tween(220),
                label = "seg_bg_$index"
            )
            val fg by animateColorAsState(
                targetValue = if (selected) Color(0xFF0B101B) else LetMeSleepPalette.TextSecondary,
                animationSpec = tween(220),
                label = "seg_fg_$index"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(bg)
                    .clickable { onSelect(index) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = fg
                )
            }
        }
    }
}

@Composable
fun AmbientRestOrb(
    isNight: Boolean,
    isActive: Boolean,
    primaryText: String,
    secondaryText: String,
    modifier: Modifier = Modifier
) {
    val accent = if (isNight) LetMeSleepPalette.MoonlightGold else LetMeSleepPalette.DawnTeal
    val transition = rememberInfiniteTransition(label = "orb_pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 2600 else 4200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_scale"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(136.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val baseRadius = size.minDimension * 0.36f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isActive) 0.28f else 0.16f),
                            accent.copy(alpha = 0.03f),
                            Color.Transparent
                        )
                    ),
                    radius = (size.minDimension * 0.5f) * pulse
                )
                drawCircle(
                    color = accent.copy(alpha = if (isActive) 0.55f else 0.28f),
                    radius = baseRadius * pulse,
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = LetMeSleepPalette.GlassSurfaceElevated.copy(alpha = 0.9f),
                    radius = baseRadius * 0.88f
                )
            }
            Icon(
                imageVector = if (isNight) Icons.Default.Bedtime else Icons.Default.WbTwilight,
                contentDescription = if (isNight) "夜间睡眠" else "短时小憩",
                tint = accent,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = primaryText,
            style = MaterialTheme.typography.displaySmall,
            color = LetMeSleepPalette.TextPrimary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = secondaryText,
            style = MaterialTheme.typography.bodySmall,
            color = LetMeSleepPalette.TextSecondary
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = LetMeSleepPalette.TextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = LetMeSleepPalette.TextSecondary
                )
            }
        }
        if (action != null) {
            Spacer(modifier = Modifier.width(8.dp))
            action()
        }
    }
}

@Composable
fun SourceAvatarBadge(
    letter: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.18f))
            .border(1.dp, color.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = letter,
            style = MaterialTheme.typography.labelLarge,
            color = color
        )
    }
}
