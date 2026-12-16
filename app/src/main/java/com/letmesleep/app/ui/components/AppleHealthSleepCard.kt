package com.letmesleep.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.letmesleep.app.ui.theme.IosTheme
import kotlin.math.roundToInt

/**
 * Apple Health inspired Sleep Schedule card for Idle Night/Nap setup.
 * Features big tabular wake/duration readout + interactive timeline slider + quick presets.
 */
@Composable
fun AppleHealthSleepCard(
    isNightMode: Boolean,
    bedtimeClock: String,
    wakePrimaryLabel: String,
    durationBadge: String,
    isNaturalWake: Boolean,
    nightWakeHour: Int,
    nightWakeMinute: Int,
    napDurationMin: Int,
    onTapTimeReadout: () -> Unit,
    onDragNightMinutes: (totalMinutesFrom4Am: Int) -> Unit,
    onSelectNightPreset: (hour: Int, minute: Int, naturalWake: Boolean) -> Unit,
    onDragNapMinutes: (minutes: Int) -> Unit,
    onSelectNapPreset: (minutes: Int) -> Unit,
    onDragFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IosTheme.colors
    val accent = if (isNightMode) colors.sleepIndigo else colors.napTeal
    val secondaryAccent = if (isNightMode) colors.accentBlue else colors.sleepIndigo

    IosCard(
        modifier = modifier,
        cornerRadiusDp = 18
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (isNightMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bedtime,
                                contentDescription = null,
                                tint = colors.sleepIndigo,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "入睡 · 现在",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.labelSecondary
                            )
                        }
                        Text(
                            text = bedtimeClock,
                            style = MaterialTheme.typography.displaySmall.copy(fontSize = 30.sp),
                            color = colors.labelSecondary
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onTapTimeReadout)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Alarm,
                                contentDescription = null,
                                tint = colors.orange,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = if (isNaturalWake) "结束方式" else "起床闹钟",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.labelSecondary
                            )
                        }
                        RollingClockText(
                            text = wakePrimaryLabel,
                            style = MaterialTheme.typography.displaySmall.copy(fontSize = 34.sp),
                            color = colors.accentBlue
                        )
                    }
                }

                // Dual-anchor Apple Health timeline slider (maps 04:00 -> 12:00 across track)
                val nightFraction = if (isNaturalWake) {
                    1f
                } else {
                    val totalMins = (nightWakeHour * 60 + nightWakeMinute)
                    val from4Am = ((totalMins - 4 * 60).let { if (it < 0) it + 24 * 60 else it }).coerceIn(0, 8 * 60)
                    from4Am / (8f * 60f)
                }

                AppleSleepTimelineTrack(
                    progress = nightFraction,
                    startLabel = "现在",
                    endLabel = durationBadge,
                    tickLabels = listOf("04:00", "06:00", "08:00", "10:00", "12:00"),
                    steps = 32, // 15-min steps across 8 hours (04:00 - 12:00)
                    startColor = accent,
                    endColor = secondaryAccent,
                    isDimmed = isNaturalWake,
                    onFractionChanged = { f ->
                        val stepIndex = (f * 32).roundToInt().coerceIn(0, 32)
                        onDragNightMinutes(stepIndex * 15)
                    },
                    onDragFinished = onDragFinished
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val presets = listOf(
                        Triple("06:30", 6, 30),
                        Triple("07:00", 7, 0),
                        Triple("07:30", 7, 30)
                    )
                    presets.forEach { (label, h, m) ->
                        val selected = !isNaturalWake && nightWakeHour == h && nightWakeMinute == m
                        IosFilterPill(
                            label = label,
                            selected = selected,
                            accentColor = colors.sleepIndigo,
                            onClick = { onSelectNightPreset(h, m, false) },
                            horizontalPaddingDp = 8,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    IosFilterPill(
                        label = "自然醒",
                        selected = isNaturalWake,
                        accentColor = colors.accentBlue,
                        onClick = { onSelectNightPreset(nightWakeHour, nightWakeMinute, true) },
                        horizontalPaddingDp = 8,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onTapTimeReadout)
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WbTwilight,
                                contentDescription = null,
                                tint = colors.napTeal,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "小憩时长",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.labelSecondary
                            )
                        }
                        RollingClockText(
                            text = wakePrimaryLabel,
                            style = MaterialTheme.typography.displaySmall.copy(fontSize = 34.sp),
                            color = colors.accentBlue
                        )
                    }

                    IosStatusPill(
                        text = durationBadge,
                        color = colors.napTeal,
                        icon = Icons.Default.Alarm
                    )
                }

                val napFraction = ((napDurationMin - 5).coerceIn(0, 85)) / 85f
                AppleSleepTimelineTrack(
                    progress = napFraction,
                    startLabel = "5分钟",
                    endLabel = "90分钟",
                    tickLabels = listOf("15m", "30m", "45m", "60m", "90m"),
                    steps = 17, // 5-min steps
                    startColor = colors.napTeal,
                    endColor = colors.accentBlue,
                    isDimmed = false,
                    onFractionChanged = { f ->
                        val stepIndex = (f * 17).roundToInt().coerceIn(0, 17)
                        onDragNapMinutes(5 + stepIndex * 5)
                    },
                    onDragFinished = onDragFinished
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(15, 20, 30, 45, 60).forEach { mins ->
                        IosFilterPill(
                            label = "${mins}分",
                            selected = napDurationMin == mins,
                            accentColor = colors.napTeal,
                            onClick = { onSelectNapPreset(mins) },
                            horizontalPaddingDp = 6,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppleSleepTimelineTrack(
    progress: Float,
    startLabel: String,
    endLabel: String,
    tickLabels: List<String>,
    steps: Int,
    startColor: Color,
    endColor: Color,
    isDimmed: Boolean,
    onFractionChanged: (Float) -> Unit,
    onDragFinished: () -> Unit
) {
    val colors = IosTheme.colors
    val haptics = LocalHapticFeedback.current
    var isDragging by remember { mutableStateOf(false) }
    var lastStep by remember { mutableIntStateOf(-1) }

    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0.06f, 1f),
        animationSpec = if (isDragging) snap() else spring(dampingRatio = 0.80f, stiffness = 360f),
        label = "apple_track_progress"
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.16f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "apple_thumb_scale"
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = startLabel,
                style = MaterialTheme.typography.labelSmall,
                color = colors.labelSecondary
            )
            Text(
                text = endLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (isDimmed) colors.labelSecondary else endColor
            )
        }

        val trackBg = colors.tertiaryGroupedBackground
        val tickColor = colors.labelTertiary.copy(alpha = 0.45f)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .pointerInput(steps) {
                    detectTapGestures { offset ->
                        val pad = 18.dp.toPx()
                        val usable = (size.width - pad * 2).coerceAtLeast(1f)
                        val f = ((offset.x - pad) / usable).coerceIn(0f, 1f)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onFractionChanged(f)
                        onDragFinished()
                    }
                }
                .pointerInput(steps) {
                    detectDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = {
                            isDragging = false
                            onDragFinished()
                        },
                        onDragCancel = {
                            isDragging = false
                            onDragFinished()
                        }
                    ) { change, _ ->
                        change.consume()
                        val pad = 18.dp.toPx()
                        val usable = (size.width - pad * 2).coerceAtLeast(1f)
                        val f = ((change.position.x - pad) / usable).coerceIn(0f, 1f)
                        val currentStep = (f * steps).roundToInt()
                        if (currentStep != lastStep) {
                            lastStep = currentStep
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onFractionChanged(f)
                    }
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val trackHeight = 28.dp.toPx()
                val cy = size.height / 2f
                val leftPad = 14.dp.toPx()
                val rightPad = size.width - 14.dp.toPx()
                val trackTop = cy - trackHeight / 2f
                val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

                // Track background
                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(0f, trackTop),
                    size = Size(size.width, trackHeight),
                    cornerRadius = corner
                )

                // Subtle hour tick marks along track
                val tickCount = 16
                for (i in 1 until tickCount) {
                    val tx = leftPad + (rightPad - leftPad) * (i / tickCount.toFloat())
                    val tickHalf = if (i % 4 == 0) 5.dp.toPx() else 2.5.dp.toPx()
                    drawLine(
                        color = tickColor,
                        start = Offset(tx, cy - tickHalf),
                        end = Offset(tx, cy + tickHalf),
                        strokeWidth = 1.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Active sleep span bar
                val endX = leftPad + (rightPad - leftPad) * animatedProgress
                val barStartX = leftPad - 10.dp.toPx()
                val barWidth = (endX - barStartX + 14.dp.toPx()).coerceAtLeast(trackHeight)
                val barBrush = Brush.horizontalGradient(
                    colors = if (isDimmed) {
                        listOf(startColor.copy(alpha = 0.40f), endColor.copy(alpha = 0.40f))
                    } else {
                        listOf(startColor, endColor)
                    },
                    startX = barStartX,
                    endX = barStartX + barWidth
                )
                drawRoundRect(
                    brush = barBrush,
                    topLeft = Offset(barStartX.coerceAtLeast(0f), trackTop),
                    size = Size(barWidth.coerceAtMost(size.width), trackHeight),
                    cornerRadius = corner
                )

                // Left bedtime anchor dot
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = 4.5.dp.toPx(),
                    center = Offset(leftPad, cy)
                )

                // Right draggable wake handle
                val thumbRadius = 12.dp.toPx() * thumbScale
                drawCircle(
                    color = Color.Black.copy(alpha = 0.16f),
                    radius = thumbRadius + 1.5.dp.toPx(),
                    center = Offset(endX, cy + 1.dp.toPx())
                )
                drawCircle(
                    color = Color.White,
                    radius = thumbRadius,
                    center = Offset(endX, cy)
                )
                drawCircle(
                    color = if (isDimmed) colors.labelSecondary else endColor,
                    radius = 4.2.dp.toPx() * thumbScale,
                    center = Offset(endX, cy)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            tickLabels.forEach { lbl ->
                Text(
                    text = lbl,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = colors.labelTertiary
                )
            }
        }
    }
}

/**
 * Apple Health inspired Active Guard card during an active sleep/nap session.
 */
@Composable
fun AppleActiveGuardCard(
    modeLabel: String,
    guardLabel: String,
    isReal: Boolean,
    sessionState: String = "ACTIVE",
    startClock: String,
    targetEndClock: String,
    elapsedClock: String,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val colors = IosTheme.colors
    val isDegraded = sessionState == "DEGRADED" || sessionState == "RECOVERING"
    val activeAccent by animateColorAsState(
        targetValue = when {
            sessionState == "DEGRADED" -> colors.red
            sessionState == "RECOVERING" -> colors.orange
            isReal -> colors.green
            else -> colors.accentBlue
        },
        animationSpec = tween(250),
        label = "active_guard_accent"
    )
    val stateSuffix = when (sessionState) {
        "DEGRADED" -> " · 已降级"
        "RECOVERING" -> " · 恢复中"
        else -> ""
    }
    val infinite = rememberInfiniteTransition(label = "guard_pulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_dot"
    )

    IosCard(
        modifier = modifier,
        cornerRadiusDp = 18
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(activeAccent.copy(alpha = pulseAlpha))
                    )
                    Text(
                        text = "$modeLabel · $guardLabel$stateSuffix",
                        style = MaterialTheme.typography.labelLarge,
                        color = activeAccent
                    )
                }
                Text(
                    text = "已守护 $elapsedClock",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.labelSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "目标唤醒",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.labelSecondary
                    )
                    RollingClockText(
                        text = targetEndClock,
                        style = MaterialTheme.typography.displaySmall,
                        color = colors.labelPrimary
                    )
                }
                Text(
                    text = "开始于 $startClock",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )
            }

            val trackBg = colors.tertiaryGroupedBackground
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
            ) {
                val r = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = r
                )
                val fillW = (size.width * progress.coerceIn(0.05f, 1f))
                drawRoundRect(
                    brush = Brush.horizontalGradient(listOf(colors.sleepIndigo, activeAccent)),
                    topLeft = Offset.Zero,
                    size = Size(fillW, size.height),
                    cornerRadius = r
                )
            }
        }
    }
}
