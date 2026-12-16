package com.letmesleep.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.letmesleep.app.ui.theme.IosTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.abs

@Composable
fun <T> IosWheelPicker(
    items: List<T>,
    selectedIndex: Int,
    onSelectedIndexChanged: (Int) -> Unit,
    labelProvider: (T) -> String,
    modifier: Modifier = Modifier
) {
    val colors = IosTheme.colors
    val haptics = LocalHapticFeedback.current
    val itemHeightDp = 40.dp
    val visibleCount = 5
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)

    val centerIndex by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
            layoutInfo.visibleItemsInfo.minByOrNull { item ->
                abs((item.offset + item.size / 2) - viewportCenter)
            }?.index ?: selectedIndex
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { centerIndex }
            .distinctUntilChanged()
            .map { it.coerceIn(0, (items.size - 1).coerceAtLeast(0)) }
            .collect { idx ->
                if (idx != selectedIndex) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelectedIndexChanged(idx)
                }
            }
    }

    Box(
        modifier = modifier.height(itemHeightDp * visibleCount),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(itemHeightDp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.tertiaryGroupedBackground)
        )

        LazyColumn(
            state = listState,
            flingBehavior = flingBehavior,
            contentPadding = PaddingValues(vertical = itemHeightDp * 2),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(items.size) { index ->
                val distance = abs(index - centerIndex)
                val alpha = when (distance) {
                    0 -> 1f
                    1 -> 0.55f
                    else -> 0.25f
                }
                val scale = if (distance == 0) 1.06f else 0.94f
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeightDp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = labelProvider(items[index]),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 20.sp,
                            fontWeight = if (distance == 0) FontWeight.SemiBold else FontWeight.Normal,
                            fontFeatureSettings = "tnum"
                        ),
                        color = colors.labelPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.graphicsLayer {
                            this.alpha = alpha
                            scaleX = scale
                            scaleY = scale
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosTimeWheelPickerSheet(
    title: String,
    initialHour: Int,
    initialMinute: Int,
    showNaturalWakeOption: Boolean = false,
    onSelectNaturalWake: (() -> Unit)? = null,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = IosTheme.colors
    val hours = remember { (0..23).toList() }
    val minutes = remember { (0..59).toList() }
    var pickedHour by remember { mutableIntStateOf(initialHour.coerceIn(0, 23)) }
    var pickedMinute by remember { mutableIntStateOf(initialMinute.coerceIn(0, 59)) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.elevatedBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IosSheetHeader(
                title = title,
                onCancel = onDismiss,
                confirmText = "确定",
                onConfirm = { onConfirm(pickedHour, pickedMinute) }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                IosWheelPicker(
                    items = hours,
                    selectedIndex = pickedHour,
                    onSelectedIndexChanged = { pickedHour = hours[it] },
                    labelProvider = { "%02d".format(it) },
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = ":",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.labelPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                IosWheelPicker(
                    items = minutes,
                    selectedIndex = pickedMinute,
                    onSelectedIndexChanged = { pickedMinute = minutes[it] },
                    labelProvider = { "%02d".format(it) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (showNaturalWakeOption && onSelectNaturalWake != null) {
                IosCard(
                    cornerRadiusDp = 12,
                    backgroundColor = colors.tertiaryGroupedBackground
                ) {
                    IosActionRow(
                        text = "切换为自然醒（最长安全守护 12 小时）",
                        textColor = colors.sleepIndigo,
                        onClick = onSelectNaturalWake
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IosDurationWheelPickerSheet(
    title: String,
    initialMinutes: Int,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
    maxMinutes: Int = 90
) {
    val colors = IosTheme.colors
    val clampedInitial = initialMinutes.coerceIn(5, maxMinutes)
    val options = remember(maxMinutes, clampedInitial) {
        (5..maxMinutes step 5).toList().let { base ->
            if (clampedInitial in base) base else (base + clampedInitial).sorted()
        }
    }
    var pickedIdx by remember {
        mutableIntStateOf(options.indexOf(clampedInitial).coerceAtLeast(0))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.elevatedBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IosSheetHeader(
                title = title,
                onCancel = onDismiss,
                confirmText = "确定",
                onConfirm = { onConfirm(options[pickedIdx]) }
            )

            IosWheelPicker(
                items = options,
                selectedIndex = pickedIdx,
                onSelectedIndexChanged = { pickedIdx = it },
                labelProvider = { "$it 分钟" },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
