package com.letmesleep.app.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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

@Composable
fun IosGroupedSection(
    header: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (!header.isNullOrBlank()) {
            Text(
                text = header,
                style = MaterialTheme.typography.labelMedium,
                color = IosPalette.LabelSecondary,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = IosPalette.GroupedSurface
        ) {
            Column(content = content)
        }
        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = IosPalette.LabelTertiary,
                modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 16.dp)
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
                    .size(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(iconTint),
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
                    maxLines = 2,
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
fun IosSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(IosPalette.GroupedSurface)
            .padding(3.dp)
    ) {
        val segmentWidth = maxWidth / options.size.coerceAtLeast(1)
        val thumbOffset by animateDpAsState(
            targetValue = segmentWidth * selectedIndex,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
            label = "segmented_thumb"
        )

        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(segmentWidth)
                .height(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(IosPalette.SegmentedThumb)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelect(index) },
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
    onTapCenter: (() -> Unit)? = null,
    onDragProgress: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var lastTickIndex by remember { mutableIntStateOf(-1) }
    val clampedProgress = progress.coerceIn(0f, 1f)

    Box(
        modifier = modifier.size(236.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .let { base ->
                    if (interactive && onDragProgress != null) {
                        base.pointerInput(tickCount) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val dx = change.position.x - cx
                                val dy = change.position.y - cy
                                val angleRad = atan2(dy.toDouble(), dx.toDouble())
                                // Map -90 deg (12 o'clock) as 0f clockwise to 1f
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
            val strokePx = 14.dp.toPx()
            val outerRadius = (size.minDimension / 2f) - 18.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)

            // Precision watch-bezel ticks (every 5th tick emphasized per Dinggao spec)
            val tickOuter = outerRadius + 12.dp.toPx()
            for (i in 0 until tickCount) {
                val isMajor = i % 5 == 0
                val angle = (i.toFloat() / tickCount) * 2f * PI.toFloat() - (PI.toFloat() / 2f)
                val tickLen = if (isMajor) 8.dp.toPx() else 4.dp.toPx()
                val startR = tickOuter - tickLen
                val cosA = cos(angle)
                val sinA = sin(angle)
                drawLine(
                    color = if (isMajor) IosPalette.LabelTertiary else IosPalette.Separator,
                    start = Offset(center.x + startR * cosA, center.y + startR * sinA),
                    end = Offset(center.x + tickOuter * cosA, center.y + tickOuter * sinA),
                    strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Track ring
            drawCircle(
                color = IosPalette.GroupedSurface,
                radius = outerRadius,
                center = center,
                style = Stroke(width = strokePx)
            )

            // Active arc
            val sweep = (clampedProgress * 360f).coerceAtLeast(4f)
            drawArc(
                color = accentColor,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(center.x - outerRadius, center.y - outerRadius),
                size = Size(outerRadius * 2f, outerRadius * 2f),
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )

            // Draggable knob at end of arc
            if (interactive) {
                val endRad = Math.toRadians((-90f + sweep).toDouble())
                val knobX = center.x + outerRadius * cos(endRad).toFloat()
                val knobY = center.y + outerRadius * sin(endRad).toFloat()
                drawCircle(
                    color = Color.White,
                    radius = 9.dp.toPx(),
                    center = Offset(knobX, knobY)
                )
                drawCircle(
                    color = accentColor,
                    radius = 4.dp.toPx(),
                    center = Offset(knobX, knobY)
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
            Text(
                text = primaryLabel,
                style = MaterialTheme.typography.displaySmall,
                color = IosPalette.LabelPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = secondaryLabel,
                style = MaterialTheme.typography.bodySmall,
                color = IosPalette.LabelSecondary
            )
        }
    }
}
