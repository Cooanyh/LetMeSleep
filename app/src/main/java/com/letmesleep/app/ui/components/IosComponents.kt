package com.letmesleep.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.letmesleep.app.ui.theme.IosPalette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class StarSpec(
    val xFraction: Float,
    val yFraction: Float,
    val radiusDp: Float,
    val phaseOffset: Float
)

private val NOCTURNE_STARS = List(28) { idx ->
    val seed = (idx * 7919 + 104729)
    val xf = ((seed * 31) % 97) / 100f + 0.015f
    val yf = ((seed * 53) % 72) / 100f + 0.02f
    val r = if (idx % 5 == 0) 1.6f else if (idx % 2 == 0) 1.15f else 0.8f
    val phase = (idx * 0.41f) % (2f * PI.toFloat())
    StarSpec(xf, yf, r, phase)
}

/**
 * Deep-space celestial aurora backdrop with subtle twinkling stars.
 * Zero object allocations inside Canvas draw block.
 */
@Composable
fun NocturneAmbientBackdrop(
    accentColor: Color,
    secondaryColor: Color = IosPalette.AuroraViolet,
    modifier: Modifier = Modifier
) {
    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "backdrop_accent"
    )
    val animatedSecondary by animateColorAsState(
        targetValue = secondaryColor,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "backdrop_secondary"
    )

    val infinite = rememberInfiniteTransition(label = "nocturne_sky")
    val drift by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(22_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "aurora_drift"
    )
    val twinkle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(6_400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "star_twinkle"
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF050710),
                        Color(0xFF0A1022),
                        Color(0xFF05070E)
                    )
                )
            )

            val cx1 = size.width * (0.28f + 0.14f * cos(drift))
            val cy1 = size.height * (0.18f + 0.06f * sin(drift))
            val r1 = size.width * 0.92f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = 0.22f),
                        animatedAccent.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = Offset(cx1, cy1),
                    radius = r1
                ),
                center = Offset(cx1, cy1),
                radius = r1
            )

            val cx2 = size.width * (0.76f - 0.12f * sin(drift))
            val cy2 = size.height * (0.48f + 0.08f * cos(drift))
            val r2 = size.width * 0.78f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedSecondary.copy(alpha = 0.16f),
                        animatedSecondary.copy(alpha = 0.03f),
                        Color.Transparent
                    ),
                    center = Offset(cx2, cy2),
                    radius = r2
                ),
                center = Offset(cx2, cy2),
                radius = r2
            )

            for (star in NOCTURNE_STARS) {
                val alpha = 0.16f + 0.28f * ((sin(twinkle + star.phaseOffset) + 1f) * 0.5f)
                drawCircle(
                    color = Color.White.copy(alpha = alpha),
                    radius = star.radiusDp.dp.toPx(),
                    center = Offset(size.width * star.xFraction, size.height * star.yFraction)
                )
            }
        }
    }
}

fun Modifier.tactilePressScale(
    pressedScale: Float = 0.965f,
    enabled: Boolean = true
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 600f),
        label = "tactile_scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

@Composable
fun NocturnePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accentColor: Color = IosPalette.AccentBlue,
    secondaryColor: Color = IosPalette.AuroraIndigo,
    icon: ImageVector? = null
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 600f),
        label = "primary_btn_scale"
    )
    val animatedStart by animateColorAsState(
        targetValue = if (enabled) accentColor else IosPalette.ElevatedSurface,
        animationSpec = tween(220),
        label = "btn_start"
    )
    val animatedEnd by animateColorAsState(
        targetValue = if (enabled) secondaryColor else IosPalette.ElevatedSurface,
        animationSpec = tween(220),
        label = "btn_end"
    )

    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(
                brush = Brush.horizontalGradient(
                    colors = listOf(animatedStart, animatedEnd)
                )
            )
            .border(
                width = 0.75.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.06f))
                ),
                shape = shape
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(19.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) Color.White else IosPalette.LabelTertiary
            )
        }
    }
}

@Composable
fun NocturneGlassCard(
    modifier: Modifier = Modifier,
    cornerRadiusDp: Int = 20,
    surfaceColor: Color = IosPalette.GlassCardSurface,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadiusDp.dp)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = surfaceColor,
        border = BorderStroke(
            width = 0.75.dp,
            brush = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.14f),
                    Color.White.copy(alpha = 0.03f)
                )
            )
        )
    ) {
        Column(content = content)
    }
}

@Composable
fun IosGroupedSection(
    header: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (!header.isNullOrBlank() || headerAction != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!header.isNullOrBlank()) {
                    Text(
                        text = header,
                        style = MaterialTheme.typography.labelMedium,
                        color = IosPalette.LabelSecondary
                    )
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                headerAction?.invoke()
            }
        }
        NocturneGlassCard(cornerRadiusDp = 18, content = content)
        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = IosPalette.LabelTertiary,
                modifier = Modifier.padding(start = 14.dp, top = 6.dp, end = 14.dp)
            )
        }
    }
}

@Composable
fun IosInsetDivider(startPaddingDp: Int = 54) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startPaddingDp.dp),
        thickness = 0.5.dp,
        color = IosPalette.Separator
    )
}

@Composable
fun IosSettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = IosPalette.AccentBlue,
    valueText: String? = null,
    valueColor: Color = IosPalette.LabelSecondary,
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val rowModifier = modifier
        .fillMaxWidth()
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 16.dp, vertical = 12.dp)

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(iconTint, iconTint.copy(alpha = 0.72f))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(17.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = IosPalette.LabelPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = IosPalette.LabelSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        } else {
            if (!valueText.isNullOrBlank()) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showChevron) {
                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = IosPalette.LabelTertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun NocturneStepperRow(
    title: String,
    subtitle: String? = null,
    value: Int,
    unit: String = "分钟",
    minValue: Int = 0,
    maxValue: Int = 120,
    step: Int = 5,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = IosPalette.LabelPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = IosPalette.LabelSecondary
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(IosPalette.ElevatedSurface)
                    .border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable(enabled = value > minValue) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onValueChange((value - step).coerceAtLeast(minValue))
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Remove,
                    contentDescription = "减少",
                    tint = if (value > minValue) IosPalette.LabelPrimary else IosPalette.LabelTertiary,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = "$value $unit",
                style = MaterialTheme.typography.titleSmall,
                color = IosPalette.IceBlue,
                modifier = Modifier.width(64.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(IosPalette.ElevatedSurface)
                    .border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable(enabled = value < maxValue) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onValueChange((value + step).coerceAtMost(maxValue))
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "增加",
                    tint = if (value < maxValue) IosPalette.LabelPrimary else IosPalette.LabelTertiary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun NocturneQuickChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = IosPalette.AccentBlue
) {
    val haptics = LocalHapticFeedback.current
    val bgColor by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.22f) else IosPalette.GlassCardSurface,
        animationSpec = tween(180),
        label = "chip_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.10f),
        animationSpec = tween(180),
        label = "chip_border"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) IosPalette.LabelPrimary else IosPalette.LabelSecondary,
        animationSpec = tween(180),
        label = "chip_text"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "chip_scale"
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .border(0.75.dp, borderColor, RoundedCornerShape(50))
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor
        )
    }
}

@Composable
fun IosSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(IosPalette.GlassCardSurface)
            .border(0.75.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / options.size.coerceAtLeast(1)
        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f),
            label = "segmented_thumb"
        )

        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .height(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            IosPalette.SegmentedThumb,
                            IosPalette.SegmentedThumb.copy(alpha = 0.82f)
                        )
                    )
                )
                .border(
                    0.75.dp,
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.04f))
                    ),
                    RoundedCornerShape(9.dp)
                )
        )

        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(9.dp))
                        .clickable {
                            if (index != selectedIndex) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelect(index)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (index == selectedIndex) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (index == selectedIndex) IosPalette.LabelPrimary else IosPalette.LabelSecondary
                    )
                }
            }
        }
    }
}

@Composable
fun CompactStatusBadge(
    text: String,
    icon: ImageVector,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .clip(shape)
            .background(color.copy(alpha = 0.16f))
            .border(0.6.dp, color.copy(alpha = 0.30f), shape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = text,
            tint = color,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color
        )
    }
}

@Composable
fun PrecisionSleepDial(
    progress: Float,
    primaryLabel: String,
    secondaryLabel: String,
    tickCount: Int = 60,
    accentColor: Color = IosPalette.AccentBlue,
    interactive: Boolean = true,
    breathing: Boolean = false,
    badgeText: String? = null,
    onTapCenter: (() -> Unit)? = null,
    onDragProgress: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var lastTickIndex by remember { mutableIntStateOf(-1) }
    var isDragging by remember { mutableStateOf(false) }

    val clampedProgress = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clampedProgress,
        animationSpec = if (isDragging) snap() else spring(dampingRatio = 0.78f, stiffness = 320f),
        label = "dial_progress"
    )
    val animatedAccent by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(280, easing = FastOutSlowInEasing),
        label = "dial_accent"
    )
    val knobScale by animateFloatAsState(
        targetValue = if (isDragging) 1.28f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 500f),
        label = "knob_scale"
    )

    val infinite = rememberInfiniteTransition(label = "dial_ambient")
    val breathAlpha by infinite.animateFloat(
        initialValue = 0.05f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_alpha"
    )
    val orbitalDeg by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbital_deg"
    )

    Box(
        modifier = modifier.size(252.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .let { base ->
                    if (interactive && onDragProgress != null) {
                        base.pointerInput(tickCount) {
                            detectDragGestures(
                                onDragStart = { isDragging = true },
                                onDragEnd = { isDragging = false },
                                onDragCancel = { isDragging = false }
                            ) { change, _ ->
                                change.consume()
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val dx = change.position.x - cx
                                val dy = change.position.y - cy
                                val angleRad = atan2(dy.toDouble(), dx.toDouble())
                                var deg = Math.toDegrees(angleRad) + 90.0
                                if (deg < 0) deg += 360.0
                                val p = (deg / 360.0).toFloat().coerceIn(0f, 1f)
                                val currentTick = (p * tickCount).roundToInt()
                                if (currentTick != lastTickIndex) {
                                    lastTickIndex = currentTick
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onDragProgress(p)
                            }
                        }
                    } else {
                        base
                    }
                }
        ) {
            val strokePx = 15.dp.toPx()
            val outerRadius = (size.minDimension / 2f) - 20.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)

            // Recessed watch-face ambient glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = if (breathing) 0.14f else 0.08f),
                        Color(0xFF0A0F1F).copy(alpha = 0.65f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = outerRadius
                ),
                radius = outerRadius,
                center = center
            )

            // Precision watch-bezel ticks cleanly inside the ring; swept ticks illuminate
            val tickOuter = outerRadius - strokePx / 2f - 7.dp.toPx()
            for (i in 0 until tickCount) {
                val fraction = i.toFloat() / tickCount
                val isLit = fraction <= animatedProgress
                val isMajor = i % 5 == 0
                val angle = fraction * 2f * PI.toFloat() - (PI.toFloat() / 2f)
                val tickLen = if (isMajor) 7.dp.toPx() else 3.5.dp.toPx()
                val startR = tickOuter - tickLen
                val cosA = cos(angle)
                val sinA = sin(angle)
                val tickColor = when {
                    isLit && isMajor -> animatedAccent.copy(alpha = 0.90f)
                    isLit -> animatedAccent.copy(alpha = 0.45f)
                    isMajor -> IosPalette.LabelTertiary
                    else -> IosPalette.Separator
                }
                drawLine(
                    color = tickColor,
                    start = Offset(center.x + startR * cosA, center.y + startR * sinA),
                    end = Offset(center.x + tickOuter * cosA, center.y + tickOuter * sinA),
                    strokeWidth = if (isMajor) 1.6.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Inner hairline bezel ring
            drawCircle(
                color = Color.White.copy(alpha = 0.10f),
                radius = outerRadius - strokePx / 2f,
                center = center,
                style = Stroke(width = 0.6.dp.toPx())
            )

            // Dual breathing halo when active guard is running
            if (breathing) {
                drawCircle(
                    color = animatedAccent.copy(alpha = breathAlpha * 0.65f),
                    radius = outerRadius + 8.dp.toPx(),
                    center = center,
                    style = Stroke(width = 2.dp.toPx())
                )
                drawCircle(
                    color = animatedAccent.copy(alpha = breathAlpha),
                    radius = outerRadius,
                    center = center,
                    style = Stroke(width = strokePx + 12.dp.toPx())
                )
            }

            // Track ring
            drawCircle(
                color = Color(0xFF13192D),
                radius = outerRadius,
                center = center,
                style = Stroke(width = strokePx)
            )

            val sweep = (animatedProgress * 360f).coerceAtLeast(4f)
            val arcTopLeft = Offset(center.x - outerRadius, center.y - outerRadius)
            val arcSize = Size(outerRadius * 2f, outerRadius * 2f)

            // Soft glow under active arc
            drawArc(
                color = animatedAccent.copy(alpha = 0.24f),
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx + 6.dp.toPx(), cap = StrokeCap.Round)
            )

            // Active gradient arc
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = 0.72f),
                        animatedAccent,
                        IosPalette.IceBlue,
                        animatedAccent
                    ),
                    center = center
                ),
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            if (breathing) {
                val orbRad = Math.toRadians((-90f + orbitalDeg).toDouble())
                val orbCenter = Offset(
                    center.x + (outerRadius + 8.dp.toPx()) * cos(orbRad).toFloat(),
                    center.y + (outerRadius + 8.dp.toPx()) * sin(orbRad).toFloat()
                )
                drawCircle(
                    color = animatedAccent.copy(alpha = 0.40f),
                    radius = 5.dp.toPx(),
                    center = orbCenter
                )
                drawCircle(
                    color = Color.White,
                    radius = 2.2.dp.toPx(),
                    center = orbCenter
                )
            }

            // Machined draggable ceramic knob cap
            if (interactive) {
                val endRad = Math.toRadians((-90f + sweep).toDouble())
                val knobCenter = Offset(
                    center.x + outerRadius * cos(endRad).toFloat(),
                    center.y + outerRadius * sin(endRad).toFloat()
                )
                if (isDragging) {
                    drawCircle(
                        color = animatedAccent.copy(alpha = 0.28f),
                        radius = 16.dp.toPx(),
                        center = knobCenter
                    )
                }
                drawCircle(
                    color = Color.Black.copy(alpha = 0.45f),
                    radius = 11.dp.toPx() * knobScale,
                    center = knobCenter
                )
                drawCircle(
                    color = Color.White,
                    radius = 9.2.dp.toPx() * knobScale,
                    center = knobCenter
                )
                drawCircle(
                    color = animatedAccent,
                    radius = 3.8.dp.toPx() * knobScale,
                    center = knobCenter
                )
            }
        }

        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .let { if (onTapCenter != null) it.clickable(onClick = onTapCenter) else it }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (isDragging) {
                Text(
                    text = primaryLabel,
                    style = MaterialTheme.typography.displaySmall,
                    color = IosPalette.LabelPrimary
                )
            } else {
                AnimatedContent(
                    targetState = primaryLabel,
                    transitionSpec = {
                        (fadeIn(tween(160)) + scaleIn(initialScale = 0.96f, animationSpec = spring(0.85f, 450f)))
                            .togetherWith(fadeOut(tween(100)))
                    },
                    label = "dial_primary_text"
                ) { targetText ->
                    Text(
                        text = targetText,
                        style = MaterialTheme.typography.displaySmall,
                        color = IosPalette.LabelPrimary
                    )
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = secondaryLabel,
                style = MaterialTheme.typography.bodySmall,
                color = IosPalette.LabelSecondary
            )
            if (!badgeText.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(animatedAccent.copy(alpha = 0.18f))
                        .border(0.5.dp, animatedAccent.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = IosPalette.LabelPrimary
                    )
                }
            }
        }
    }
}
