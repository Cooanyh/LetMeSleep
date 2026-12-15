package com.letmesleep.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.letmesleep.app.ui.theme.IosPalette
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class StarSpec(
    val xFraction: Float,
    val yFraction: Float,
    val radiusDp: Float,
    val phaseOffset: Float,
    val isGold: Boolean,
    val isFourPoint: Boolean
)

private val NOCTURNE_STARS = List(30) { idx ->
    val seed = (idx * 7919 + 104729)
    val xf = ((seed * 31) % 97) / 100f + 0.015f
    val yf = ((seed * 53) % 72) / 100f + 0.02f
    val r = if (idx % 6 == 0) 2.2f else if (idx % 2 == 0) 1.15f else 0.8f
    val phase = (idx * 0.41f) % (2f * PI.toFloat())
    StarSpec(
        xFraction = xf,
        yFraction = yf,
        radiusDp = r,
        phaseOffset = phase,
        isGold = idx % 5 == 0,
        isFourPoint = idx % 7 == 0
    )
}

/**
 * Deep-space celestial aurora backdrop with subtle twinkling stars & moonlight sparkles.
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
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "backdrop_accent"
    )
    val animatedSecondary by animateColorAsState(
        targetValue = secondaryColor,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "backdrop_secondary"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val skyBrush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF050710),
                        Color(0xFF0A1024),
                        Color(0xFF05070E)
                    )
                )
                val c1 = Offset(size.width * 0.28f, size.height * 0.18f)
                val r1 = size.width * 0.92f
                val aurora1 = Brush.radialGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = 0.22f),
                        animatedAccent.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = c1,
                    radius = r1
                )
                val c2 = Offset(size.width * 0.76f, size.height * 0.48f)
                val r2 = size.width * 0.78f
                val aurora2 = Brush.radialGradient(
                    colors = listOf(
                        animatedSecondary.copy(alpha = 0.16f),
                        animatedSecondary.copy(alpha = 0.03f),
                        Color.Transparent
                    ),
                    center = c2,
                    radius = r2
                )

                onDrawBehind {
                    drawRect(brush = skyBrush)
                    drawCircle(brush = aurora1, center = c1, radius = r1)
                    drawCircle(brush = aurora2, center = c2, radius = r2)
                    for (star in NOCTURNE_STARS) {
                        val alpha = 0.24f + (star.phaseOffset / (2f * PI.toFloat())) * 0.24f
                        val center = Offset(size.width * star.xFraction, size.height * star.yFraction)
                        val starColor = (if (star.isGold) IosPalette.MoonlightGold else Color.White).copy(alpha = alpha)
                        if (star.isFourPoint) {
                            val arm = (star.radiusDp * 2.2f).dp.toPx()
                            val stroke = 1.dp.toPx()
                            drawLine(
                                color = starColor,
                                start = Offset(center.x - arm, center.y),
                                end = Offset(center.x + arm, center.y),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                            drawLine(
                                color = starColor,
                                start = Offset(center.x, center.y - arm),
                                end = Offset(center.x, center.y + arm),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                        } else {
                            drawCircle(
                                color = starColor,
                                radius = star.radiusDp.dp.toPx(),
                                center = center
                            )
                        }
                    }
                }
            }
    )
}

/**
 * One-shot staggered entrance animation for list/card sections.
 */
@Composable
fun NocturneStaggerItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val delayMs = (index.coerceIn(0, 8) * 38L)
        if (delayMs > 0L) delay(delayMs)
        visible = true
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "stagger_alpha"
    )
    val offsetY by animateDpAsState(
        targetValue = if (visible) 0.dp else 14.dp,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f),
        label = "stagger_y"
    )
    Box(
        modifier = modifier.graphicsLayer {
            this.alpha = alpha
            this.translationY = offsetY.toPx()
        }
    ) {
        content()
    }
}

/**
 * Per-character rolling digit transition for clocks & counters.
 */
@Composable
fun RollingClockText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        text.forEachIndexed { idx, ch ->
            AnimatedContent(
                targetState = ch,
                transitionSpec = {
                    (slideInVertically(spring(0.80f, 450f)) { it / 2 } + fadeIn(tween(150)))
                        .togetherWith(slideOutVertically(tween(130)) { -it / 2 } + fadeOut(tween(110)))
                },
                label = "rolling_char_$idx"
            ) { targetChar ->
                Text(
                    text = targetChar.toString(),
                    style = style,
                    color = color
                )
            }
        }
    }
}

/**
 * Smoothly animated integer counter for dashboard & briefing cards.
 */
@Composable
fun AnimatedIntCounter(
    targetValue: Int,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    val animated by animateIntAsState(
        targetValue = targetValue,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "int_counter"
    )
    Text(
        text = animated.toString(),
        style = style,
        color = color,
        modifier = modifier
    )
}

/**
 * Smooth 180-degree rotating chevron for accordion sections.
 */
@Composable
fun RotatingChevron(
    expanded: Boolean,
    tint: Color = IosPalette.LabelSecondary,
    modifier: Modifier = Modifier
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "chevron_rot"
    )
    Icon(
        imageVector = Icons.Default.ExpandMore,
        contentDescription = if (expanded) "收起" else "展开",
        tint = tint,
        modifier = modifier.graphicsLayer { rotationZ = rotation }
    )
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
    this.graphicsLayer {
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
                    listOf(Color.White.copy(alpha = 0.36f), Color.White.copy(alpha = 0.06f))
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
                    Color.White.copy(alpha = 0.15f),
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
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 550f),
        label = "row_press_scale"
    )

    val rowModifier = modifier
        .fillMaxWidth()
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .let {
            if (onClick != null) {
                it.clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = onClick
                )
            } else {
                it
            }
        }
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
    val minusInteraction = remember { MutableInteractionSource() }
    val minusPressed by minusInteraction.collectIsPressedAsState()
    val minusScale by animateFloatAsState(
        targetValue = if (minusPressed && value > minValue) 0.88f else 1f,
        animationSpec = spring(0.55f, 600f),
        label = "minus_scale"
    )
    val plusInteraction = remember { MutableInteractionSource() }
    val plusPressed by plusInteraction.collectIsPressedAsState()
    val plusScale by animateFloatAsState(
        targetValue = if (plusPressed && value < maxValue) 0.88f else 1f,
        animationSpec = spring(0.55f, 600f),
        label = "plus_scale"
    )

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
                    .graphicsLayer {
                        scaleX = minusScale
                        scaleY = minusScale
                    }
                    .clip(CircleShape)
                    .background(IosPalette.ElevatedSurface)
                    .border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable(
                        enabled = value > minValue,
                        interactionSource = minusInteraction,
                        indication = null
                    ) {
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
                textAlign = TextAlign.Center
            )
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .graphicsLayer {
                        scaleX = plusScale
                        scaleY = plusScale
                    }
                    .clip(CircleShape)
                    .background(IosPalette.ElevatedSurface)
                    .border(0.5.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                    .clickable(
                        enabled = value < maxValue,
                        interactionSource = plusInteraction,
                        indication = null
                    ) {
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
    cardinalLabels: List<String> = emptyList(),
    onTapCenter: (() -> Unit)? = null,
    onDragProgress: ((Float) -> Unit)? = null,
    onDragFinished: (() -> Unit)? = null,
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

    val breathAlphaState: androidx.compose.runtime.State<Float>?
    val orbitalDegState: androidx.compose.runtime.State<Float>?
    if (breathing) {
        val infinite = rememberInfiniteTransition(label = "dial_ambient")
        breathAlphaState = infinite.animateFloat(
            initialValue = 0.05f,
            targetValue = 0.22f,
            animationSpec = infiniteRepeatable(
                animation = tween(2600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "breath_alpha"
        )
        orbitalDegState = infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(14_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orbital_deg"
        )
    } else {
        breathAlphaState = null
        orbitalDegState = null
    }

    Box(
        modifier = modifier.size(252.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .let { base ->
                    if (interactive && onDragProgress != null) {
                        base.pointerInput(tickCount) {
                            detectDragGestures(
                                onDragStart = { isDragging = true },
                                onDragEnd = {
                                    isDragging = false
                                    onDragFinished?.invoke()
                                },
                                onDragCancel = {
                                    isDragging = false
                                    onDragFinished?.invoke()
                                }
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
                .drawWithCache {
                    val strokePx = 15.dp.toPx()
                    val outerRadius = (size.minDimension / 2f) - 20.dp.toPx()
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val tickOuter = outerRadius - strokePx / 2f - 7.dp.toPx()

                    val tickStarts = Array(tickCount) { i ->
                        val fraction = i.toFloat() / tickCount
                        val isMajor = i % 5 == 0
                        val angle = fraction * 2f * PI.toFloat() - (PI.toFloat() / 2f)
                        val tickLen = if (isMajor) 7.dp.toPx() else 3.5.dp.toPx()
                        val startR = tickOuter - tickLen
                        Offset(center.x + startR * cos(angle), center.y + startR * sin(angle))
                    }
                    val tickEnds = Array(tickCount) { i ->
                        val fraction = i.toFloat() / tickCount
                        val angle = fraction * 2f * PI.toFloat() - (PI.toFloat() / 2f)
                        Offset(center.x + tickOuter * cos(angle), center.y + tickOuter * sin(angle))
                    }

                    val bgBrush = Brush.radialGradient(
                        colors = listOf(
                            animatedAccent.copy(alpha = if (breathing) 0.14f else 0.08f),
                            Color(0xFF0A0F1F).copy(alpha = 0.68f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = outerRadius
                    )
                    val arcBrush = Brush.sweepGradient(
                        colors = listOf(
                            IosPalette.VelvetIndigo,
                            animatedAccent,
                            IosPalette.IceBlue,
                            IosPalette.MoonlightGold.copy(alpha = 0.85f),
                            animatedAccent
                        ),
                        center = center
                    )
                    val orbBrush = Brush.sweepGradient(
                        colors = listOf(
                            Color.Transparent,
                            animatedAccent.copy(alpha = 0.55f),
                            IosPalette.MoonlightGold.copy(alpha = 0.85f)
                        ),
                        center = center
                    )

                    val hairlineStroke = Stroke(width = 0.6.dp.toPx())
                    val trackStroke = Stroke(width = strokePx)
                    val glowStroke = Stroke(width = strokePx + 6.dp.toPx(), cap = StrokeCap.Round)
                    val arcStroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                    val breathOuterStroke = Stroke(width = 2.dp.toPx())
                    val breathInnerStroke = Stroke(width = strokePx + 12.dp.toPx())
                    val orbStroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)

                    val arcTopLeft = Offset(center.x - outerRadius, center.y - outerRadius)
                    val arcSize = Size(outerRadius * 2f, outerRadius * 2f)
                    val trackR = outerRadius + 8.dp.toPx()
                    val orbTopLeft = Offset(center.x - trackR, center.y - trackR)
                    val orbSize = Size(trackR * 2f, trackR * 2f)

                    val majorTickWidth = 1.6.dp.toPx()
                    val minorTickWidth = 1.dp.toPx()
                    val litMajorColor = animatedAccent.copy(alpha = 0.92f)
                    val litMinorColor = animatedAccent.copy(alpha = 0.45f)

                    onDrawBehind {
                        drawCircle(brush = bgBrush, radius = outerRadius, center = center)

                        for (i in 0 until tickCount) {
                            val fraction = i.toFloat() / tickCount
                            val isLit = fraction <= animatedProgress
                            val isMajor = i % 5 == 0
                            val tickColor = when {
                                isLit && isMajor -> litMajorColor
                                isLit -> litMinorColor
                                isMajor -> IosPalette.LabelTertiary
                                else -> IosPalette.Separator
                            }
                            drawLine(
                                color = tickColor,
                                start = tickStarts[i],
                                end = tickEnds[i],
                                strokeWidth = if (isMajor) majorTickWidth else minorTickWidth,
                                cap = StrokeCap.Round
                            )
                        }

                        drawCircle(
                            color = Color.White.copy(alpha = 0.10f),
                            radius = outerRadius - strokePx / 2f,
                            center = center,
                            style = hairlineStroke
                        )

                        if (breathing) {
                            val breathAlpha = breathAlphaState?.value ?: 0f
                            drawCircle(
                                color = animatedAccent.copy(alpha = breathAlpha * 0.65f),
                                radius = trackR,
                                center = center,
                                style = breathOuterStroke
                            )
                            drawCircle(
                                color = animatedAccent.copy(alpha = breathAlpha),
                                radius = outerRadius,
                                center = center,
                                style = breathInnerStroke
                            )
                        }

                        drawCircle(
                            color = Color(0xFF13192D),
                            radius = outerRadius,
                            center = center,
                            style = trackStroke
                        )

                        val sweep = (animatedProgress * 360f).coerceAtLeast(4f)
                        drawArc(
                            color = animatedAccent.copy(alpha = 0.24f),
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = glowStroke
                        )
                        drawArc(
                            brush = arcBrush,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = arcStroke
                        )

                        if (breathing) {
                            val orbitalDeg = orbitalDegState?.value ?: 0f
                            drawArc(
                                brush = orbBrush,
                                startAngle = -90f + orbitalDeg - 22f,
                                sweepAngle = 22f,
                                useCenter = false,
                                topLeft = orbTopLeft,
                                size = orbSize,
                                style = orbStroke
                            )
                            val orbRad = Math.toRadians((-90f + orbitalDeg).toDouble())
                            val orbCenter = Offset(
                                center.x + trackR * cos(orbRad).toFloat(),
                                center.y + trackR * sin(orbRad).toFloat()
                            )
                            drawCircle(
                                color = IosPalette.MoonlightGold.copy(alpha = 0.45f),
                                radius = 5.5.dp.toPx(),
                                center = orbCenter
                            )
                            drawCircle(
                                color = Color.White,
                                radius = 2.4.dp.toPx(),
                                center = orbCenter
                            )
                        }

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
                }
        )

        if (cardinalLabels.size == 4) {
            val labelStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
            Text(
                text = cardinalLabels[0],
                style = labelStyle,
                color = IosPalette.LabelTertiary,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 42.dp)
            )
            Text(
                text = cardinalLabels[1],
                style = labelStyle,
                color = IosPalette.LabelTertiary,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 42.dp)
            )
            Text(
                text = cardinalLabels[2],
                style = labelStyle,
                color = IosPalette.LabelTertiary,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 42.dp)
            )
            Text(
                text = cardinalLabels[3],
                style = labelStyle,
                color = IosPalette.LabelTertiary,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 42.dp)
            )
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
                RollingClockText(
                    text = primaryLabel,
                    style = MaterialTheme.typography.displaySmall,
                    color = IosPalette.LabelPrimary
                )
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
