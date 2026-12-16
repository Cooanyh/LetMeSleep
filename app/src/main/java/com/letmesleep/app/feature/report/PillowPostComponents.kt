package com.letmesleep.app.feature.report

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.HistoryEdu
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.North
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.letmesleep.app.data.db.BriefingBookmarkEntity
import com.letmesleep.app.domain.briefing.BriefingArticle
import com.letmesleep.app.domain.briefing.BriefingEditionResolver
import com.letmesleep.app.domain.briefing.BriefingEventTimeline
import com.letmesleep.app.domain.briefing.BriefingGenerationSource
import com.letmesleep.app.domain.briefing.BriefingGenerationState
import com.letmesleep.app.domain.briefing.BriefingGuardNote
import com.letmesleep.app.domain.briefing.BriefingIssue
import com.letmesleep.app.domain.briefing.BriefingReadingMode
import com.letmesleep.app.domain.briefing.BriefingShortNewsItem
import com.letmesleep.app.domain.briefing.BriefingThemeMode
import com.letmesleep.app.domain.briefing.BriefingTodoItem
import com.letmesleep.app.domain.briefing.ChineseHeadlineFormatter
import com.letmesleep.app.domain.briefing.EventChangeKind
import com.letmesleep.app.domain.briefing.EventProgressionAnalyzer
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.ui.components.UiFormatters
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class BriefingTocEntry(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    val level: Int = 0,
    val itemIndex: Int
)

/**
 * Width-aware smart Chinese headline renderer without multi-pass SubcomposeLayout cost.
 */
@Composable
fun SmartNewspaperHeadline(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val availDp = maxWidth.value
        val formatted = remember(text, availDp, fontScale, style.fontSize.value) {
            val charWidthDp = (style.fontSize.value * fontScale * 1.05f).coerceAtLeast(12f)
            val unitsPerLine = (availDp / charWidthDp).toInt().coerceIn(6, 36)
            ChineseHeadlineFormatter.formatBalancedHeadline(text, unitsPerLine)
        }
        Text(
            text = formatted,
            style = style,
            color = color
        )
    }
}

@Composable
fun NewspaperDoubleRule(
    palette: PillowPostPalette,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.6.dp, color = palette.ruleHeavy)
        Spacer(modifier = Modifier.height(2.5.dp))
        HorizontalDivider(thickness = 0.6.dp, color = palette.ruleHairline)
    }
}

@Composable
fun NewspaperSectionHeader(
    title: String,
    palette: PillowPostPalette,
    modifier: Modifier = Modifier,
    kickerRight: String? = null
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(thickness = 1.dp, color = palette.ruleHeavy.copy(alpha = 0.72f))
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 3.dp, height = 14.dp)
                        .background(palette.accentCrimson)
                )
                Text(
                    text = title,
                    style = PillowPostTypography.sectionHeader,
                    color = palette.inkPrimary
                )
            }
            if (!kickerRight.isNullOrBlank()) {
                Text(
                    text = kickerRight,
                    style = PillowPostTypography.caption,
                    color = palette.inkMuted
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
    }
}

@Composable
fun MastheadOrnament(
    restMode: RestMode,
    palette: PillowPostPalette,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(width = 128.dp, height = 18.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val lineColor = palette.ruleHairline
        val accent = palette.accentGold
        val gap = 22.dp.toPx()
        val strokeThin = 0.8.dp.toPx()
        val strokeAccent = 1.3.dp.toPx()

        drawLine(lineColor, Offset(0f, cy), Offset(cx - gap, cy), strokeWidth = strokeThin)
        drawLine(lineColor, Offset(cx + gap, cy), Offset(size.width, cy), strokeWidth = strokeThin)

        if (restMode == RestMode.NIGHT) {
            // Unmistakable crescent moon formed cleanly with two arcs + two crisp 4-point stars
            val r = 6.2.dp.toPx()
            val moonCx = cx - 4.dp.toPx()
            val crescent = Path().apply {
                moveTo(moonCx + r * 0.25f, cy - r * 0.92f)
                cubicTo(
                    moonCx - r * 0.95f, cy - r * 0.75f,
                    moonCx - r * 0.95f, cy + r * 0.75f,
                    moonCx + r * 0.25f, cy + r * 0.92f
                )
                cubicTo(
                    moonCx - r * 0.25f, cy + r * 0.50f,
                    moonCx - r * 0.25f, cy - r * 0.50f,
                    moonCx + r * 0.25f, cy - r * 0.92f
                )
                close()
            }
            drawPath(crescent, color = accent)

            fun drawDiamondStar(sx: Float, sy: Float, arm: Float) {
                val star = Path().apply {
                    moveTo(sx, sy - arm)
                    lineTo(sx + arm * 0.3f, sy - arm * 0.3f)
                    lineTo(sx + arm, sy)
                    lineTo(sx + arm * 0.3f, sy + arm * 0.3f)
                    lineTo(sx, sy + arm)
                    lineTo(sx - arm * 0.3f, sy + arm * 0.3f)
                    lineTo(sx - arm, sy)
                    lineTo(sx - arm * 0.3f, sy - arm * 0.3f)
                    close()
                }
                drawPath(star, color = accent)
            }
            drawDiamondStar(cx + 6.5.dp.toPx(), cy - 2.5.dp.toPx(), 2.8.dp.toPx())
            drawDiamondStar(cx + 11.5.dp.toPx(), cy + 2.5.dp.toPx(), 1.8.dp.toPx())
        } else {
            val halfHorizon = 10.dp.toPx()
            val horizonY = cy + 3.dp.toPx()
            val sunR = 4.6.dp.toPx()
            drawLine(accent, Offset(cx - halfHorizon, horizonY), Offset(cx + halfHorizon, horizonY), strokeWidth = strokeAccent, cap = StrokeCap.Round)
            drawArc(
                color = accent,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(cx - sunR, horizonY - sunR),
                size = androidx.compose.ui.geometry.Size(sunR * 2f, sunR * 2f),
                style = Stroke(width = strokeAccent, cap = StrokeCap.Round)
            )
            // Three gentle sun rays above the dome
            for (angleDeg in listOf(-45.0, 0.0, 45.0)) {
                val rad = Math.toRadians(angleDeg - 90.0)
                val x1 = cx + (sunR + 2.dp.toPx()) * kotlin.math.cos(rad).toFloat()
                val y1 = horizonY + (sunR + 2.dp.toPx()) * kotlin.math.sin(rad).toFloat()
                val x2 = cx + (sunR + 4.3.dp.toPx()) * kotlin.math.cos(rad).toFloat()
                val y2 = horizonY + (sunR + 4.3.dp.toPx()) * kotlin.math.sin(rad).toFloat()
                drawLine(accent, Offset(x1, y1), Offset(x2, y2), strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
fun PillowPostMasthead(
    issue: BriefingIssue,
    palette: PillowPostPalette,
    themeMode: BriefingThemeMode,
    readingMode: BriefingReadingMode,
    isImmersiveMode: Boolean,
    canRegenerateAi: Boolean,
    onOpenArchive: () -> Unit,
    onOpenToc: () -> Unit,
    onOpenAboutIssue: () -> Unit,
    onToggleImmersiveMode: () -> Unit,
    onSelectReadingMode: (BriefingReadingMode) -> Unit,
    onToggleIssueBookmark: () -> Unit,
    onSelectTheme: (BriefingThemeMode) -> Unit,
    onRegenerateAi: () -> Unit,
    onOpenGuardAudit: () -> Unit,
    onOpenSamplePreview: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showMoreMenu by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val dateLine = remember(issue.publicationDateIso) {
        BriefingEditionResolver.formatChinesePublicationDate(issue.publicationDateIso)
    }
    val issueNumLabel = remember(issue.issueNumber) {
        BriefingEditionResolver.formatIssueNumber(issue.issueNumber)
    }
    val rangeLabel = remember(issue.restStartAtMillis, issue.restEndAtMillis) {
        BriefingEditionResolver.formatRestRange(issue.restStartAtMillis, issue.restEndAtMillis, zone)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!isImmersiveMode) {
            // Minimal editorial top utility bar (avoids duplicating sample preview notice)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (issue.isSyntheticPreview) "示例刊号" else "私人刊物",
                    style = PillowPostTypography.caption,
                    color = palette.inkMuted
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .sizeIn(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenToc)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = "本期目录",
                            tint = palette.inkSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "目录",
                            style = PillowPostTypography.metadata,
                            color = palette.inkSecondary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .sizeIn(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenArchive)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.HistoryEdu,
                            contentDescription = "历史报刊",
                            tint = palette.inkSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "历史报刊",
                            style = PillowPostTypography.metadata,
                            color = palette.inkSecondary
                        )
                    }

                    if (!issue.isSyntheticPreview) {
                        IconButton(
                            onClick = onToggleIssueBookmark,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (issue.isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                contentDescription = "收藏整期",
                                tint = if (issue.isBookmarked) palette.accentCrimson else palette.inkMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreHoriz,
                                contentDescription = "更多选项",
                                tint = palette.inkSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            shape = RoundedCornerShape(14.dp),
                            containerColor = palette.paperElevated
                        ) {
                            DropdownMenuItem(
                                text = { Text("本期目录", color = palette.inkPrimary, style = PillowPostTypography.bodyCompact) },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenToc()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("关于本期（出刊信息）", color = palette.inkPrimary, style = PillowPostTypography.bodyCompact) },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenAboutIssue()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("沉浸阅读", color = palette.inkPrimary, style = PillowPostTypography.bodyCompact) },
                                onClick = {
                                    showMoreMenu = false
                                    onToggleImmersiveMode()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("值守报告", color = palette.inkPrimary, style = PillowPostTypography.bodyCompact) },
                                onClick = {
                                    showMoreMenu = false
                                    onOpenGuardAudit()
                                }
                            )
                            if (canRegenerateAi && !issue.isSyntheticPreview) {
                                DropdownMenuItem(
                                    text = { Text("重新由 AI 编排本期", color = palette.accentCrimson, style = PillowPostTypography.bodyCompact) },
                                    onClick = {
                                        showMoreMenu = false
                                        onRegenerateAi()
                                    }
                                )
                            }
                            if (onOpenSamplePreview != null && !issue.isSyntheticPreview) {
                                DropdownMenuItem(
                                    text = { Text("预览创刊样报（示例）", color = palette.inkSecondary, style = PillowPostTypography.bodyCompact) },
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenSamplePreview()
                                    }
                                )
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
                            BriefingThemeMode.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = "版面主题：${mode.label}",
                                                color = if (mode == themeMode) palette.accentCrimson else palette.inkPrimary,
                                                style = PillowPostTypography.bodyCompact
                                            )
                                            if (mode == themeMode) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = palette.accentCrimson,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onSelectTheme(mode)
                                    }
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(3.dp))
        }
        NewspaperDoubleRule(palette = palette)
        Spacer(modifier = Modifier.height(6.dp))

        MastheadOrnament(restMode = issue.restMode, palette = palette)
        Spacer(modifier = Modifier.height(3.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Spacer(modifier = Modifier.width(34.dp))
            Text(
                text = "枕  边  报",
                style = PillowPostTypography.masthead,
                color = palette.inkPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.width(8.dp))
            // Restrained editorial seal cleanly separated to the right of the masthead
            Box(
                modifier = Modifier
                    .border(0.9.dp, palette.accentCrimson.copy(alpha = 0.78f), RoundedCornerShape(2.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = if (issue.restMode == RestMode.NIGHT) "夜刊" else "憩刊",
                    style = PillowPostTypography.caption.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
                    color = palette.accentCrimson
                )
            }
        }
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = "THE PILLOW POST",
            style = PillowPostTypography.mastheadEnglish,
            color = palette.inkMuted,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(5.dp))
        HorizontalDivider(thickness = 0.6.dp, color = palette.ruleHairline)
        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = dateLine,
                style = PillowPostTypography.caption,
                color = palette.inkSecondary
            )
            Text(
                text = issueNumLabel,
                style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                color = palette.inkPrimary
            )
        }
        Spacer(modifier = Modifier.height(1.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = issue.editionLabel,
                style = PillowPostTypography.caption,
                color = palette.inkMuted
            )
            Text(
                text = rangeLabel,
                style = PillowPostTypography.caption,
                color = palette.inkMuted
            )
        }

        Spacer(modifier = Modifier.height(5.dp))
        NewspaperDoubleRule(palette = palette)
        Spacer(modifier = Modifier.height(6.dp))

        // Three-way newspaper reading mode switcher (速读 | 标准 | 详读)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BriefingReadingMode.entries.forEach { mode ->
                    val selected = mode == readingMode
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clickable { onSelectReadingMode(mode) }
                            .padding(vertical = 2.dp, horizontal = 2.dp)
                    ) {
                        Text(
                            text = mode.label,
                            style = PillowPostTypography.caption.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (selected) palette.accentCrimson else palette.inkMuted
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .size(width = 22.dp, height = 1.6.dp)
                                .background(if (selected) palette.accentCrimson else Color.Transparent)
                        )
                    }
                }
            }

            if (isImmersiveMode) {
                Text(
                    text = "退出沉浸",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                    color = palette.accentCrimson,
                    modifier = Modifier.clickable(onClick = onToggleImmersiveMode)
                )
            } else {
                Text(
                    text = when (readingMode) {
                        BriefingReadingMode.QUICK -> "重点速览 · 不遗漏急事"
                        BriefingReadingMode.STANDARD -> "日常标准排版"
                        BriefingReadingMode.DEEP -> "完整进展 · 详尽核对"
                    },
                    style = PillowPostTypography.caption,
                    color = palette.inkMuted
                )
            }
        }
    }
}

@Composable
fun EditorialStatusNotices(
    issue: BriefingIssue,
    isHistoricalDefault: Boolean,
    canUpgradeWithAi: Boolean,
    palette: PillowPostPalette,
    onUpgradeWithAi: () -> Unit,
    onExitPreview: (() -> Unit)? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (issue.isSyntheticPreview && onExitPreview != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.urgentBg)
                    .border(0.6.dp, palette.accentCrimson.copy(alpha = 0.35f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "样报预览（示例数据，未入库）",
                    style = PillowPostTypography.caption,
                    color = palette.accentCrimson,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "退出预览",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accentCrimson,
                    modifier = Modifier
                        .clickable(onClick = onExitPreview)
                        .padding(start = 10.dp)
                )
            }
        }

        if (isHistoricalDefault && !issue.isSyntheticPreview) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.paperSurface)
                    .border(0.5.dp, palette.ruleHairline)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "今日尚无新休，以下为最近一期往期刊物（${issue.publicationDateIso}）",
                    style = PillowPostTypography.caption,
                    color = palette.inkSecondary
                )
            }
        }

        AnimatedVisibility(
            visible = issue.generationState == BriefingGenerationState.AI_GENERATING,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.paperSurface)
                    .border(0.5.dp, palette.accentGold.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(palette.accentGold, RoundedCornerShape(1.dp))
                )
                Text(
                    text = "${issue.greetingText}，你的枕边报正在由 AI 编辑排版，先行呈现本地整理版。",
                    style = PillowPostTypography.caption,
                    color = palette.inkSecondary
                )
            }
        }

        if (issue.content.editorialNotice != null && issue.generationState != BriefingGenerationState.AI_GENERATING) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.paperSurface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = issue.content.editorialNotice,
                    style = PillowPostTypography.caption,
                    color = palette.inkMuted,
                    modifier = Modifier.weight(1f)
                )
                if (canUpgradeWithAi && !issue.isSyntheticPreview &&
                    issue.generationSource != BriefingGenerationSource.AI
                ) {
                    Row(
                        modifier = Modifier
                            .clickable(onClick = onUpgradeWithAi)
                            .padding(start = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = palette.accentCrimson,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "AI 编排",
                            style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accentCrimson
                        )
                    }
                }
            }
        }

        if (issue.content.guardNote.hasCoverageGaps) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .background(palette.urgentBg)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(palette.accentCrimson)
                )
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "监听覆盖提示",
                        style = PillowPostTypography.kicker,
                        color = palette.accentCrimson
                    )
                    val gapLine = UiFormatters.sanitizeGapCause(
                        issue.content.guardNote.coverageGapSummaries.firstOrNull()
                            ?: "休息期间通知监听曾出现中断，部分时段的消息可能未被完整收录。"
                    )
                        .let { raw ->
                            // Strip redundant middle details in top banner; full details live in Guard Note below
                            val idx = raw.indexOf("（")
                            if (idx > 0) raw.substring(0, idx) + "，该时段消息可能未被完整收录。" else raw
                        }
                    Text(
                        text = gapLine,
                        style = PillowPostTypography.caption,
                        color = palette.inkPrimary
                    )
                }
            }
        }
    }
}

@Composable
fun EditorialIntroBlock(
    headline: String,
    introduction: String,
    hasLeadArticles: Boolean,
    overviewMetricsLine: String? = null,
    urgentAlertLabel: String? = null,
    onUrgentAlertClick: (() -> Unit)? = null,
    palette: PillowPostPalette
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "本期导读",
                style = PillowPostTypography.kicker,
                color = palette.accentCrimson
            )
            if (!overviewMetricsLine.isNullOrBlank()) {
                Text(
                    text = overviewMetricsLine,
                    style = PillowPostTypography.caption,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
        if (!hasLeadArticles) {
            SmartNewspaperHeadline(
                text = headline,
                style = PillowPostTypography.leadHeadline,
                color = palette.inkPrimary
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .padding(vertical = 3.dp)
                    .width(2.5.dp)
                    .fillMaxHeight()
                    .background(palette.accentGold.copy(alpha = 0.72f))
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = introduction,
                style = PillowPostTypography.intro,
                color = palette.inkSecondary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!urgentAlertLabel.isNullOrBlank() && onUrgentAlertClick != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onUrgentAlertClick)
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "· $urgentAlertLabel",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accentCrimson,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "定位阅读 ›",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                    color = palette.accentCrimson,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LeadStoryBlock(
    article: BriefingArticle,
    bookmark: BriefingBookmarkEntity?,
    palette: PillowPostPalette,
    readingMode: BriefingReadingMode = BriefingReadingMode.STANDARD,
    hasTimeline: Boolean = false,
    laterFollowUpTarget: Pair<String, Int?>? = null,
    onJumpToTimeline: (() -> Unit)? = null,
    onJumpToPriorIssue: ((String) -> Unit)? = null,
    onOpenDetail: () -> Unit,
    onToggleBookmark: () -> Unit
) {
    val showActionPrompt = !article.nextAction.isNullOrBlank() || !article.latestStatus.isNullOrBlank()
    val kickerText = buildString {
        append("【")
        if (article.isFollowUpArticle) append("后续报道 · ")
        append(article.category)
        article.changeLabel?.takeIf { it.isNotBlank() && it != "新增" }?.let { ch ->
            append(" · ")
            append(ch)
        }
        append("】")
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail)
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = kickerText,
                style = PillowPostTypography.kicker,
                color = if (article.isUrgent || article.isFollowUpArticle) palette.accentCrimson else palette.accentGold
            )
            if (article.isUrgent) {
                Text(
                    text = "重点关注",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accentCrimson,
                    modifier = Modifier
                        .background(palette.urgentBg)
                        .border(0.6.dp, palette.accentCrimson.copy(alpha = 0.5f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            } else if (article.isCancelledOrResolved) {
                Text(
                    text = "已完结/取消",
                    style = PillowPostTypography.caption,
                    color = palette.accentSage
                )
            }
        }

        SmartNewspaperHeadline(
            text = article.title,
            style = PillowPostTypography.leadHeadline,
            color = if (article.isUrgent) palette.accentCrimson else palette.inkPrimary
        )

        article.subtitle?.let { sanitizeLegacyTechnicalParagraph(it) }?.takeIf { it.isNotBlank() }?.let { sub ->
            Text(
                text = sub,
                style = PillowPostTypography.subHeadline,
                color = palette.inkSecondary
            )
        }

        article.leadText?.let { sanitizeLegacyTechnicalParagraph(it) }?.takeIf { it.isNotBlank() }?.let { lead ->
            Text(
                text = lead,
                style = PillowPostTypography.body.copy(fontWeight = FontWeight.Medium),
                color = palette.inkPrimary
            )
        }

        val displayParagraphs = remember(article.paragraphs) {
            sanitizeArticleParagraphs(article.paragraphs)
        }
        displayParagraphs.forEach { displayPara ->
            Text(
                text = displayPara,
                style = PillowPostTypography.body,
                color = palette.inkPrimary
            )
        }

        if (readingMode == BriefingReadingMode.DEEP && !article.evidenceAttributionNote.isNullOrBlank()) {
            Text(
                text = article.evidenceAttributionNote,
                style = PillowPostTypography.caption,
                color = palette.accentGold
            )
        }

        if (showActionPrompt) {
            val isMutedPrompt = article.isCancelledOrResolved || article.deadlinePassedUnconfirmed
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(vertical = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(
                            when {
                                article.isCancelledOrResolved -> palette.ruleHairline
                                article.deadlinePassedUnconfirmed -> palette.accentGold
                                else -> palette.accentCrimson
                            }
                        )
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = when {
                            article.isCancelledOrResolved -> "最新确认"
                            article.deadlinePassedUnconfirmed -> "状态待确认"
                            else -> "需你处理"
                        },
                        style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isMutedPrompt) palette.inkSecondary else palette.accentCrimson
                    )
                    val actionLine = article.nextAction?.takeIf { it.isNotBlank() } ?: article.latestStatus.orEmpty()
                    if (actionLine.isNotBlank()) {
                        Text(
                            text = actionLine,
                            style = PillowPostTypography.bodyCompact,
                            color = if (isMutedPrompt) palette.inkSecondary else palette.inkPrimary
                        )
                    }
                }
            }
        }

        if (article.isFollowUpArticle && article.priorSessionId != null && onJumpToPriorIssue != null) {
            val issueRef = article.priorIssueNumber?.let {
                "查看前期报道（${BriefingEditionResolver.formatShortIssueNumber(it)}） ›"
            } ?: "查看前期报道 ›"
            Text(
                text = issueRef,
                style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                color = palette.accentGold,
                modifier = Modifier
                    .clickable { onJumpToPriorIssue(article.priorSessionId) }
                    .padding(vertical = 2.dp)
            )
        }

        if (laterFollowUpTarget != null && onJumpToPriorIssue != null) {
            val laterNumText = laterFollowUpTarget.second?.let {
                "（前往${BriefingEditionResolver.formatShortIssueNumber(it)}查看）"
            }.orEmpty()
            Text(
                text = "此事项已有后续进展$laterNumText ›",
                style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                color = palette.accentCrimson,
                modifier = Modifier
                    .clickable { onJumpToPriorIssue(laterFollowUpTarget.first) }
                    .padding(vertical = 2.dp)
            )
        }

        if (article.uncertainties.isNotEmpty()) {
            Text(
                text = "待确认细节：${article.uncertainties.joinToString("；")}",
                style = PillowPostTypography.caption.copy(fontStyle = FontStyle.Italic),
                color = palette.inkMuted
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val metaLine = listOf(
                article.sourceLabel,
                if (article.timeLabel.isNotBlank()) "${article.timeLabel}更新" else ""
            ).filter { it.isNotBlank() }.joinToString(" · ")
            Text(
                text = metaLine,
                style = PillowPostTypography.caption,
                color = palette.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        ArticleActionFooter(
            viewableCount = article.effectiveViewableCount(),
            totalRelatedCount = article.effectiveRelatedCount(),
            purgedCount = article.purgedEvidenceCount,
            hasTimeline = hasTimeline,
            isBookmarked = bookmark?.isBookmarked == true,
            isHandled = bookmark?.isHandled == true || article.isCancelledOrResolved,
            palette = palette,
            onJumpToTimeline = onJumpToTimeline,
            onOpenDetail = onOpenDetail,
            onToggleBookmark = onToggleBookmark
        )
    }
}

@Composable
fun EventTimelineBlock(
    sessionKey: String,
    timeline: BriefingEventTimeline,
    palette: PillowPostPalette,
    forceExpanded: Boolean = false,
    onOpenEvidence: () -> Unit
) {
    var userExpanded by rememberSaveable(sessionKey, timeline.eventId) {
        mutableStateOf(timeline.isExpandedByDefault)
    }
    val expanded = forceExpanded || userExpanded
    val summaryText = timeline.collapsedSummary.ifBlank {
        "事件进展 · ${timeline.steps.size}次更新\n${timeline.finalEffectiveStatus}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.paperSurface)
            .border(0.5.dp, palette.ruleHairline)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !forceExpanded) { userExpanded = !userExpanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = timeline.title,
                style = PillowPostTypography.subHeadline.copy(fontWeight = FontWeight.SemiBold),
                color = palette.inkPrimary,
                modifier = Modifier.weight(1f)
            )
            if (!forceExpanded) {
                Text(
                    text = if (expanded) "收起 ▴" else "展开详情 ▾",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                    color = palette.accentCrimson,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }

        if (!expanded) {
            Text(
                text = summaryText,
                style = PillowPostTypography.caption,
                color = palette.inkSecondary
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                timeline.steps.forEach { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = step.timeLabel,
                            style = PillowPostTypography.caption.copy(
                                fontWeight = if (step.isLatestEffective) FontWeight.Bold else FontWeight.Normal
                            ),
                            color = if (step.isLatestEffective) palette.accentCrimson else palette.inkMuted,
                            modifier = Modifier.width(62.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = step.description,
                                style = PillowPostTypography.bodyCompact.copy(
                                    textDecoration = if (step.isSuperseded) TextDecoration.LineThrough else TextDecoration.None
                                ),
                                color = when {
                                    step.isLatestEffective -> palette.inkPrimary
                                    step.isSuperseded -> palette.inkMuted
                                    else -> palette.inkSecondary
                                }
                            )
                            val tag = when {
                                step.isSuperseded -> step.supersededTargetLabel ?: "已被新通知替代"
                                step.changeKind == EventChangeKind.SUPPLEMENT -> "补充要求（仍有效）"
                                step.changeKind == EventChangeKind.CONFLICT -> "存在前后冲突，请核对原文"
                                step.changeKind == EventChangeKind.RESTORED -> "已恢复执行"
                                step.changeKind == EventChangeKind.UNCONFIRMED -> "待进一步确认"
                                else -> null
                            }
                            if (!tag.isNullOrBlank()) {
                                Text(
                                    text = tag,
                                    style = PillowPostTypography.caption.copy(fontSize = 11.sp),
                                    color = when {
                                        step.changeKind == EventChangeKind.CONFLICT -> palette.accentCrimson
                                        step.isSuperseded -> palette.inkMuted
                                        else -> palette.accentSage
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenEvidence),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "最终状态：${timeline.finalEffectiveStatus}",
                style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                color = when {
                    timeline.isCancelled -> palette.inkMuted
                    timeline.isResolved -> palette.accentSage
                    timeline.hasConflict -> palette.accentCrimson
                    else -> palette.inkPrimary
                },
                modifier = Modifier.weight(1f)
            )
            if (timeline.evidenceIds.isNotEmpty()) {
                Text(
                    text = "消息依据 ›",
                    style = PillowPostTypography.caption,
                    color = palette.accentCrimson,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

@Composable
fun SectionArticleBlock(
    article: BriefingArticle,
    bookmark: BriefingBookmarkEntity?,
    palette: PillowPostPalette,
    readingMode: BriefingReadingMode = BriefingReadingMode.STANDARD,
    hasTimeline: Boolean = false,
    laterFollowUpTarget: Pair<String, Int?>? = null,
    onJumpToTimeline: (() -> Unit)? = null,
    onJumpToPriorIssue: ((String) -> Unit)? = null,
    onOpenDetail: () -> Unit,
    onToggleBookmark: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail)
            .padding(vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val prefixParts = buildList {
                if (article.isFollowUpArticle) add("后续报道")
                article.changeLabel?.takeIf { it.isNotBlank() && it != "新增" }?.let { add(it) }
            }
            val sourcePrefix = if (prefixParts.isNotEmpty()) "【${prefixParts.joinToString(" · ")}】 " else ""
            Text(
                text = "$sourcePrefix${listOf(article.sourceLabel, article.timeLabel).filter { it.isNotBlank() }.joinToString(" · ")}",
                style = PillowPostTypography.caption,
                color = if (article.isFollowUpArticle) palette.accentCrimson else palette.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            article.deadlineLabel?.let { dl ->
                Text(
                    text = if (article.deadlinePassedUnconfirmed) "$dl（已过待确认）" else "截止 $dl",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = if (article.deadlinePassedUnconfirmed) palette.accentGold else palette.accentCrimson,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }

        SmartNewspaperHeadline(
            text = article.title,
            style = PillowPostTypography.articleHeadline,
            color = palette.inkPrimary
        )

        val displayParagraphs = remember(article.paragraphs) {
            sanitizeArticleParagraphs(article.paragraphs)
        }
        displayParagraphs.forEach { displayPara ->
            Text(
                text = displayPara,
                style = PillowPostTypography.body,
                color = palette.inkSecondary
            )
        }

        if (readingMode == BriefingReadingMode.DEEP && !article.evidenceAttributionNote.isNullOrBlank()) {
            Text(
                text = article.evidenceAttributionNote,
                style = PillowPostTypography.caption,
                color = palette.accentGold
            )
        }

        val actionOrStatus = article.nextAction?.takeIf { it.isNotBlank() } ?: article.latestStatus?.takeIf { it.isNotBlank() }
        if (!actionOrStatus.isNullOrBlank()) {
            Text(
                text = actionOrStatus,
                style = PillowPostTypography.bodyCompact.copy(fontWeight = FontWeight.Medium),
                color = if (article.isCancelledOrResolved) palette.inkMuted else palette.inkPrimary
            )
        }

        if (article.isFollowUpArticle && article.priorSessionId != null && onJumpToPriorIssue != null) {
            val issueRef = article.priorIssueNumber?.let {
                "查看前期报道（${BriefingEditionResolver.formatShortIssueNumber(it)}） ›"
            } ?: "查看前期报道 ›"
            Text(
                text = issueRef,
                style = PillowPostTypography.caption,
                color = palette.accentGold,
                modifier = Modifier.clickable { onJumpToPriorIssue(article.priorSessionId) }
            )
        }

        if (laterFollowUpTarget != null && onJumpToPriorIssue != null) {
            val laterNumText = laterFollowUpTarget.second?.let {
                "（前往${BriefingEditionResolver.formatShortIssueNumber(it)}查看）"
            }.orEmpty()
            Text(
                text = "此事项已有后续进展$laterNumText ›",
                style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                color = palette.accentCrimson,
                modifier = Modifier.clickable { onJumpToPriorIssue(laterFollowUpTarget.first) }
            )
        }

        ArticleActionFooter(
            viewableCount = article.effectiveViewableCount(),
            totalRelatedCount = article.effectiveRelatedCount(),
            purgedCount = article.purgedEvidenceCount,
            hasTimeline = hasTimeline,
            isBookmarked = bookmark?.isBookmarked == true,
            isHandled = bookmark?.isHandled == true || article.isCancelledOrResolved,
            palette = palette,
            onJumpToTimeline = onJumpToTimeline,
            onOpenDetail = onOpenDetail,
            onToggleBookmark = onToggleBookmark
        )
    }
}

internal fun sanitizeLegacyTechnicalParagraph(raw: String): String {
    val cleaned = raw
        .replace(Regex("""[（(][^）)]*(?:evidenceIds|resolutionEvidenceIds|schemaVersion|matchedEventId)[^）)]*[）)]"""), "")
        .replace(Regex("""本地兜底分析\s*(?:[（(][\s\S]*?[）)])?"""), "")
        .replace(Regex("""AI\s*请求异常\s*[:：]?[\s\S]*"""), "")
        .replace(Regex("""\b[A-Za-z0-9_$.]*Exception\b"""), "")
        .trim()
        .trim('：', ':', '（', '(', '）', ')')
        .trim()
    return if (cleaned.isBlank() ||
        cleaned == "本地兜底分析" ||
        cleaned.contains("resolutionEvidenceIds")
    ) {
        ""
    } else {
        cleaned
    }
}

internal fun sanitizeArticleParagraphs(paragraphs: List<String>): List<String> {
    if (paragraphs.isEmpty()) return emptyList()
    val cleaned = paragraphs.mapNotNull { para ->
        sanitizeLegacyTechnicalParagraph(para).takeIf { it.isNotBlank() }
    }
    return cleaned.ifEmpty {
        listOf("该事件已由本地规则整理，详情可查看下方原始消息。")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArticleActionFooter(
    viewableCount: Int,
    totalRelatedCount: Int,
    purgedCount: Int,
    hasTimeline: Boolean,
    isBookmarked: Boolean,
    isHandled: Boolean,
    palette: PillowPostPalette,
    onJumpToTimeline: (() -> Unit)?,
    onOpenDetail: () -> Unit,
    onToggleBookmark: () -> Unit
) {
    val evidenceLabel = when {
        viewableCount > 0 && purgedCount > 0 -> "查看消息依据（可查$viewableCount/共$totalRelatedCount）"
        viewableCount > 0 -> "查看消息依据（$viewableCount）"
        purgedCount > 0 -> "消息依据已清理（$purgedCount）"
        else -> "查看详情"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        FlowRow(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .sizeIn(minHeight = 48.dp)
                    .clickable(onClick = onOpenDetail)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "$evidenceLabel ›",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                    color = palette.accentCrimson
                )
            }
            if (hasTimeline && onJumpToTimeline != null) {
                Box(
                    modifier = Modifier
                        .sizeIn(minHeight = 48.dp)
                        .clickable(onClick = onJumpToTimeline)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "查看事件进展",
                        style = PillowPostTypography.caption,
                        color = palette.inkSecondary
                    )
                }
            }
            if (isHandled) {
                Box(
                    modifier = Modifier.sizeIn(minHeight = 48.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "✓ 已处理",
                        style = PillowPostTypography.caption,
                        color = palette.accentSage
                    )
                }
            }
        }

        IconButton(
            onClick = onToggleBookmark,
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                contentDescription = "收藏报道",
                tint = if (isBookmarked) palette.accentCrimson else palette.inkMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun ShortNewsDispatchItem(
    item: BriefingShortNewsItem,
    palette: PillowPostPalette,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.source,
                style = PillowPostTypography.subHeadline.copy(fontWeight = FontWeight.SemiBold),
                color = palette.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (item.timeLabel.isNotBlank()) {
                    Text(
                        text = item.timeLabel,
                        style = PillowPostTypography.caption,
                        color = palette.inkMuted
                    )
                }
                if (item.evidenceIds.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = palette.inkMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
        Text(
            text = item.summary,
            style = PillowPostTypography.bodyCompact,
            color = palette.inkSecondary
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgendaTodoRow(
    todo: BriefingTodoItem,
    isHandled: Boolean,
    isFollowed: Boolean = false,
    referenceNowMillis: Long = System.currentTimeMillis(),
    palette: PillowPostPalette,
    onOpenEvidence: () -> Unit,
    onToggleHandled: () -> Unit,
    onToggleFollowUp: () -> Unit
) {
    val deadlinePassedLive = !isHandled && (
        todo.deadlinePassedUnconfirmed ||
            EventProgressionAnalyzer.isDeadlinePassed(todo.deadlineAtIso, referenceNowMillis)
        )
    val effectiveTag = if (deadlinePassedLive) "截止已过" else todo.urgencyTag
    val effectiveSummary = if (deadlinePassedLive && !todo.latestEffectiveSummary.contains("待确认")) {
        "截止时间已过，处理状态待确认"
    } else {
        todo.latestEffectiveSummary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenEvidence)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = effectiveTag,
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = when {
                        isHandled -> palette.inkMuted
                        deadlinePassedLive -> palette.accentGold
                        todo.isUrgent -> palette.accentCrimson
                        else -> palette.inkSecondary
                    },
                    modifier = Modifier
                        .border(
                            width = 0.6.dp,
                            color = when {
                                isHandled -> palette.ruleHairline
                                deadlinePassedLive -> palette.accentGold.copy(alpha = 0.6f)
                                todo.isUrgent -> palette.accentCrimson.copy(alpha = 0.6f)
                                else -> palette.ruleHairline
                            },
                            shape = RoundedCornerShape(3.dp)
                        )
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
                Text(
                    text = todo.title,
                    style = PillowPostTypography.subHeadline.copy(
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (isHandled) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    color = if (isHandled) palette.inkMuted else palette.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            todo.deadlineLabel?.let { dl ->
                Text(
                    text = dl,
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                    color = when {
                        isHandled -> palette.inkMuted
                        deadlinePassedLive -> palette.accentGold
                        else -> palette.accentCrimson
                    },
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }

        Text(
            text = "${todo.sourceLabel} · $effectiveSummary",
            style = PillowPostTypography.caption,
            color = palette.inkSecondary
        )

        todo.wakeRecordLabel?.let { wake ->
            Text(
                text = wake,
                style = PillowPostTypography.caption,
                color = palette.accentGold
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
        ) {
            Box(
                modifier = Modifier
                    .sizeIn(minHeight = 48.dp)
                    .clickable(onClick = onToggleHandled)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = if (isHandled) "✓ 已标记处理" else "标记已处理",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                    color = if (isHandled) palette.accentSage else palette.inkPrimary
                )
            }
            if (!isHandled) {
                Box(
                    modifier = Modifier
                        .sizeIn(minHeight = 48.dp)
                        .clickable(onClick = onToggleFollowUp)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = if (isFollowed) "✓ 已持续关注（点击取消）" else "加入持续关注",
                        style = PillowPostTypography.caption,
                        color = if (isFollowed) palette.accentGold else palette.inkSecondary
                    )
                }
            }
            if (todo.evidenceIds.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .sizeIn(minHeight = 48.dp)
                        .clickable(onClick = onOpenEvidence)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "查看消息依据",
                        style = PillowPostTypography.caption,
                        color = palette.accentCrimson
                    )
                }
            }
        }
    }
}

@Composable
fun GuardDispatchNoteBlock(
    guardNote: BriefingGuardNote,
    palette: PillowPostPalette
) {
    val noteShape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(noteShape)
            .background(palette.paperSurface, noteShape)
            .border(0.5.dp, palette.ruleHairline, noteShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "值守手记",
            style = PillowPostTypography.kicker,
            color = palette.inkMuted
        )
        Text(
            text = guardNote.summarySentence,
            style = PillowPostTypography.bodyCompact,
            color = palette.inkPrimary
        )
        if (guardNote.coverageGapSummaries.isNotEmpty()) {
            guardNote.coverageGapSummaries.forEach { gap ->
                val cleanGap = UiFormatters.sanitizeGapCause(gap)
                Text(
                    text = "· $cleanGap",
                    style = PillowPostTypography.caption,
                    color = palette.accentCrimson
                )
            }
        }
        Text(
            text = guardNote.honestyFootnote,
            style = PillowPostTypography.caption,
            color = palette.inkMuted
        )
    }
}

@Composable
fun PillowPostColophon(
    issueNumber: Int,
    closingNote: String,
    isSyntheticPreview: Boolean,
    palette: PillowPostPalette,
    onOpenGuardAudit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        NewspaperDoubleRule(palette = palette)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "枕边报 · ${BriefingEditionResolver.formatShortIssueNumber(issueNumber)}",
            style = PillowPostTypography.metadata.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp),
            color = palette.inkPrimary
        )
        Text(
            text = "由 LetMeSleep 为你整理",
            style = PillowPostTypography.caption,
            color = palette.inkMuted
        )
        Text(
            text = closingNote,
            style = PillowPostTypography.subHeadline.copy(fontStyle = FontStyle.Italic),
            color = palette.inkSecondary,
            textAlign = TextAlign.Center
        )
        if (!isSyntheticPreview) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "查看本期值守报告与执行明细 ›",
                style = PillowPostTypography.caption,
                color = palette.inkMuted,
                modifier = Modifier
                    .clickable(onClick = onOpenGuardAudit)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        NewspaperDoubleRule(palette = palette)
    }
}

@Composable
fun QuietEditionBlock(
    palette: PillowPostPalette
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.WbSunny,
            contentDescription = null,
            tint = palette.accentGold,
            modifier = Modifier.size(28.dp)
        )
        Text(
            text = "纸短情安，余白留给你自己",
            style = PillowPostTypography.subHeadline,
            color = palette.inkSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun PreLaunchEditionView(
    palette: PillowPostPalette,
    themeMode: BriefingThemeMode,
    onSelectTheme: (BriefingThemeMode) -> Unit,
    onOpenSamplePreview: () -> Unit,
    onOpenArchive: () -> Unit,
    modifier: Modifier = Modifier
) {
    val grainBrush = rememberCachedPaperGrainBrush(palette.isNightInk)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.paperBg)
            .background(grainBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "创刊号待印",
                    style = PillowPostTypography.metadata,
                    color = palette.inkMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (palette.isNightInk) "日间纸张" else "夜间油墨",
                        style = PillowPostTypography.metadata,
                        color = palette.inkSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                onSelectTheme(
                                    if (palette.isNightInk) BriefingThemeMode.DAY_PAPER else BriefingThemeMode.NIGHT_INK
                                )
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    Text(
                        text = "历史报刊",
                        style = PillowPostTypography.metadata,
                        color = palette.inkSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenArchive)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            NewspaperDoubleRule(palette = palette)
            Spacer(modifier = Modifier.height(22.dp))
            MastheadOrnament(restMode = RestMode.NIGHT, palette = palette)
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "枕  边  报",
                style = PillowPostTypography.masthead,
                color = palette.inkPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "THE PILLOW POST",
                style = PillowPostTypography.mastheadEnglish,
                color = palette.inkMuted
            )
            Spacer(modifier = Modifier.height(22.dp))
            NewspaperDoubleRule(palette = palette)

            Spacer(modifier = Modifier.weight(0.6f))

            Column(
                modifier = Modifier.widthIn(max = 480.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "你睡着时发生的事情，醒来后，一报读完。",
                    style = PillowPostTypography.subHeadline,
                    color = palette.accentCrimson,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "你的第一期枕边报，将在下一次休息结束时送达。",
                    style = PillowPostTypography.articleHeadline,
                    color = palette.inkPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "在「睡眠」标签页开启夜间睡眠或小憩值守。休息结束后，这里会自动为你排版呈阅私人报纸。",
                    style = PillowPostTypography.bodyCompact,
                    color = palette.inkSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                val ctaShape = RoundedCornerShape(12.dp)
                Box(
                    modifier = Modifier
                        .clip(ctaShape)
                        .background(palette.paperSurface, ctaShape)
                        .border(0.8.dp, palette.inkPrimary.copy(alpha = 0.72f), ctaShape)
                        .clickable(onClick = onOpenSamplePreview)
                        .padding(horizontal = 22.dp, vertical = 11.dp)
                ) {
                    Text(
                        text = "预览创刊样报",
                        style = PillowPostTypography.metadata.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.inkPrimary
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))
            NewspaperDoubleRule(palette = palette)
        }
    }
}

/**
 * Pure reusable newspaper canvas rendering a [BriefingIssue].
 * Used both in live BriefingScreen and in the full suite of Compose Previews.
 */
@Composable
fun PillowPostNewspaperContent(
    issue: BriefingIssue,
    palette: PillowPostPalette,
    themeMode: BriefingThemeMode,
    readingMode: BriefingReadingMode = BriefingReadingMode.STANDARD,
    isImmersiveMode: Boolean = false,
    bookmarks: Map<String, BriefingBookmarkEntity> = emptyMap(),
    handledEventIds: Set<String> = emptySet(),
    activeFollowUpEventIds: Set<String> = emptySet(),
    laterFollowUpTargets: Map<String, Pair<String, Int?>> = emptyMap(),
    isHistoricalDefault: Boolean = false,
    canUpgradeWithAi: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    onOpenArchive: () -> Unit = {},
    onOpenToc: (List<BriefingTocEntry>) -> Unit = {},
    onOpenAboutIssue: () -> Unit = {},
    onToggleImmersiveMode: () -> Unit = {},
    onImmersiveNavHiddenChange: (Boolean) -> Unit = {},
    onSelectReadingMode: (BriefingReadingMode) -> Unit = {},
    onToggleIssueBookmark: () -> Unit = {},
    onSelectTheme: (BriefingThemeMode) -> Unit = {},
    onRegenerateAi: () -> Unit = {},
    onOpenGuardAudit: () -> Unit = {},
    onOpenSamplePreview: (() -> Unit)? = null,
    onJumpToPriorIssue: ((String) -> Unit)? = null,
    onOpenArticleDetail: (BriefingArticle) -> Unit = {},
    onToggleArticleBookmark: (BriefingArticle) -> Unit = {},
    onOpenShortNewsDetail: (BriefingShortNewsItem) -> Unit = {},
    onOpenTodoEvidence: (BriefingTodoItem) -> Unit = {},
    onToggleTodoHandled: (BriefingTodoItem) -> Unit = {},
    onAddTodoFollowUp: (BriefingTodoItem) -> Unit = {},
    onExitPreview: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val grainBrush = rememberCachedPaperGrainBrush(palette.isNightInk)
    val content = issue.content
    val scrollScope = rememberCoroutineScope()
    val metrics = remember(content) { content.resolvedOverviewMetrics() }
    val overviewLine = remember(metrics, content.isQuietEdition) {
        if (content.isQuietEdition && metrics.capturedMessageCount == 0 && metrics.articleCount == 0) {
            null
        } else {
            buildList {
                add("收录 ${metrics.capturedMessageCount} 条消息")
                if (metrics.articleCount > 0) add("${metrics.articleCount} 篇报道")
                if (metrics.shortNewsCount > 0) add("${metrics.shortNewsCount} 则短讯")
                if (metrics.todoCount > 0) add("${metrics.todoCount} 项待办")
            }.joinToString(" · ")
        }
    }
    val timelineEventIds = remember(content.timelines) {
        content.timelines.map { it.eventId }.toSet()
    }
    val referenceNowMillis = remember(issue.sessionId, issue.updatedAtMillis) {
        System.currentTimeMillis()
    }
    var isProgrammaticScroll by remember { mutableStateOf(false) }

    // Smooth anti-flicker directional bottom-nav visibility during reading
    LaunchedEffect(listState, isImmersiveMode) {
        if (isImmersiveMode) {
            onImmersiveNavHiddenChange(true)
            return@LaunchedEffect
        }
        onImmersiveNavHiddenChange(false)
        var lastIndex = listState.firstVisibleItemIndex
        var lastOffset = listState.firstVisibleItemScrollOffset
        var navHidden = false
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (idx, off) ->
                if (isProgrammaticScroll) {
                    lastIndex = idx
                    lastOffset = off
                    return@collect
                }
                val movingDown = idx > lastIndex || (idx == lastIndex && off - lastOffset > 80)
                val movingUp = idx < lastIndex || (idx == lastIndex && lastOffset - off > 80)
                if (idx <= 0 && off < 120) {
                    if (navHidden) {
                        navHidden = false
                        onImmersiveNavHiddenChange(false)
                    }
                } else if (movingDown && idx >= 2 && !navHidden) {
                    navHidden = true
                    onImmersiveNavHiddenChange(true)
                } else if (movingUp && navHidden) {
                    navHidden = false
                    onImmersiveNavHiddenChange(false)
                }
                lastIndex = idx
                lastOffset = off
            }
    }

    val currentImmersive by rememberUpdatedState(isImmersiveMode)
    val showFloatingControls by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex >= 1 || currentImmersive }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.paperBg)
            .background(grainBrush),
        contentAlignment = Alignment.TopCenter
    ) {
        val isWide = maxWidth >= 600.dp
        val horizontalPad = if (isWide) 28.dp else 18.dp

        val hasNotices = issue.isSyntheticPreview ||
            isHistoricalDefault ||
            issue.generationState == BriefingGenerationState.AI_GENERATING ||
            content.editorialNotice != null ||
            content.guardNote.hasCoverageGaps

        val tocEntries = remember(issue, readingMode, isWide, hasNotices) {
            buildBriefingTocEntries(
                issue = issue,
                readingMode = readingMode,
                isWide = isWide,
                hasNotices = hasNotices
            )
        }
        val leadStartIndex = 2 + (if (hasNotices) 1 else 0) + (if (content.isQuietEdition) 1 else 0) +
            (if (content.leadArticles.isNotEmpty()) 1 else 0)
        val timelineHeaderIndex = leadStartIndex + content.leadArticles.size

        val quickArticles = remember(content) {
            content.leadArticles + content.sections.flatMap { it.articles }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            item(key = "masthead:${issue.sessionId}") {
                PillowPostMasthead(
                    issue = issue,
                    palette = palette,
                    themeMode = themeMode,
                    readingMode = readingMode,
                    isImmersiveMode = isImmersiveMode,
                    canRegenerateAi = canUpgradeWithAi,
                    onOpenArchive = onOpenArchive,
                    onOpenToc = { onOpenToc(tocEntries) },
                    onOpenAboutIssue = onOpenAboutIssue,
                    onToggleImmersiveMode = onToggleImmersiveMode,
                    onSelectReadingMode = onSelectReadingMode,
                    onToggleIssueBookmark = onToggleIssueBookmark,
                    onSelectTheme = onSelectTheme,
                    onRegenerateAi = onRegenerateAi,
                    onOpenGuardAudit = onOpenGuardAudit,
                    onOpenSamplePreview = onOpenSamplePreview
                )
            }

            if (hasNotices) {
                item(key = "notices:${issue.sessionId}") {
                    EditorialStatusNotices(
                        issue = issue,
                        isHistoricalDefault = isHistoricalDefault,
                        canUpgradeWithAi = canUpgradeWithAi,
                        palette = palette,
                        onUpgradeWithAi = onRegenerateAi,
                        onExitPreview = onExitPreview
                    )
                }
            }

            item(key = "intro:${issue.sessionId}") {
                val alert = content.urgentAlert
                val targetIdx = remember(alert, readingMode, tocEntries) {
                    if (alert == null) null
                    else tocEntries.firstOrNull { it.key == "art:${alert.targetArticleId}" }?.itemIndex
                        ?: tocEntries.firstOrNull()?.itemIndex
                }
                EditorialIntroBlock(
                    headline = content.headline,
                    introduction = content.introduction,
                    hasLeadArticles = content.leadArticles.isNotEmpty() || readingMode == BriefingReadingMode.QUICK,
                    overviewMetricsLine = overviewLine,
                    urgentAlertLabel = alert?.label,
                    onUrgentAlertClick = if (targetIdx != null) {
                        {
                            scrollScope.launch {
                                isProgrammaticScroll = true
                                listState.animateScrollToItem(targetIdx)
                                isProgrammaticScroll = false
                            }
                        }
                    } else null,
                    palette = palette
                )
            }

            if (content.isQuietEdition) {
                item(key = "quiet:${issue.sessionId}") {
                    QuietEditionBlock(palette = palette)
                }
            }

            if (readingMode == BriefingReadingMode.QUICK) {
                if (quickArticles.isNotEmpty()) {
                    item(key = "quick_hdr:${issue.sessionId}") {
                        NewspaperSectionHeader(
                            title = "本期要点",
                            kickerRight = "QUICK READ",
                            palette = palette
                        )
                    }
                    items(
                        items = quickArticles,
                        key = { "quick_art:${issue.sessionId}:${it.articleId}" }
                    ) { article ->
                        val laterTarget = article.eventIds.firstNotNullOfOrNull { laterFollowUpTargets[it] }
                        Column {
                            QuickReadArticleRow(
                                article = article,
                                laterFollowUpTarget = laterTarget,
                                palette = palette,
                                onJumpToLater = { sid -> onJumpToPriorIssue?.invoke(sid) },
                                onOpenDetail = { onOpenArticleDetail(article) }
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
                        }
                    }
                }
            } else {
                if (content.leadArticles.isNotEmpty()) {
                    item(key = "lead_header:${issue.sessionId}") {
                        NewspaperSectionHeader(
                            title = "头版头条",
                            kickerRight = "LEAD STORY",
                            palette = palette
                        )
                    }
                    items(
                        items = content.leadArticles,
                        key = { "lead:${issue.sessionId}:${it.articleId}" }
                    ) { article ->
                        val tlIdx = content.timelines.indexOfFirst { it.eventId in article.eventIds }
                        val laterTarget = article.eventIds.firstNotNullOfOrNull { laterFollowUpTargets[it] }
                        LeadStoryBlock(
                            article = article,
                            bookmark = bookmarks[article.articleId],
                            palette = palette,
                            readingMode = readingMode,
                            hasTimeline = tlIdx >= 0,
                            laterFollowUpTarget = laterTarget,
                            onJumpToTimeline = if (tlIdx >= 0) {
                                {
                                    val jumpTarget = timelineHeaderIndex + 1 + tlIdx
                                    scrollScope.launch {
                                        isProgrammaticScroll = true
                                        listState.animateScrollToItem(jumpTarget)
                                        isProgrammaticScroll = false
                                    }
                                }
                            } else null,
                            onJumpToPriorIssue = onJumpToPriorIssue,
                            onOpenDetail = { onOpenArticleDetail(article) },
                            onToggleBookmark = { onToggleArticleBookmark(article) }
                        )
                    }
                }

                if (content.timelines.isNotEmpty()) {
                    item(key = "timeline_header:${issue.sessionId}") {
                        NewspaperSectionHeader(
                            title = "事件追踪",
                            kickerRight = "UPDATES",
                            palette = palette
                        )
                    }
                    items(
                        items = content.timelines,
                        key = { "timeline:${issue.sessionId}:${it.eventId}" }
                    ) { timeline ->
                        EventTimelineBlock(
                            sessionKey = issue.sessionId,
                            timeline = timeline,
                            palette = palette,
                            forceExpanded = readingMode == BriefingReadingMode.DEEP,
                            onOpenEvidence = {
                                val syntheticArticle = BriefingArticle(
                                    articleId = "timeline:${timeline.eventId}",
                                    title = timeline.title,
                                    category = "事件追踪",
                                    sourceLabel = timeline.sourceLabel,
                                    latestStatus = timeline.finalEffectiveStatus,
                                    isCancelledOrResolved = timeline.isCancelled || timeline.isResolved,
                                    totalRelatedMessageCount = timeline.evidenceIds.size,
                                    viewableEvidenceCount = timeline.evidenceIds.size,
                                    eventIds = listOf(timeline.eventId),
                                    evidenceIds = timeline.evidenceIds
                                )
                                onOpenArticleDetail(syntheticArticle)
                            }
                        )
                    }
                }

                content.sections.forEach { section ->
                    item(key = "sec_hdr:${issue.sessionId}:${section.sectionId}") {
                        NewspaperSectionHeader(
                            title = section.title,
                            palette = palette
                        )
                    }
                    if (isWide && section.articles.size >= 2) {
                        val pairs = section.articles.chunked(2)
                        items(
                            items = pairs,
                            key = { pair -> "sec_row:${issue.sessionId}:${section.sectionId}:${pair.first().articleId}" }
                        ) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                pair.forEach { article ->
                                    val tlIdx = content.timelines.indexOfFirst { it.eventId in article.eventIds }
                                    val laterTarget = article.eventIds.firstNotNullOfOrNull { laterFollowUpTargets[it] }
                                    Box(modifier = Modifier.weight(1f)) {
                                        SectionArticleBlock(
                                            article = article,
                                            bookmark = bookmarks[article.articleId],
                                            palette = palette,
                                            readingMode = readingMode,
                                            hasTimeline = article.eventIds.any { it in timelineEventIds },
                                            laterFollowUpTarget = laterTarget,
                                            onJumpToTimeline = if (tlIdx >= 0) {
                                                {
                                                    scrollScope.launch {
                                                        isProgrammaticScroll = true
                                                        listState.animateScrollToItem(timelineHeaderIndex + 1 + tlIdx)
                                                        isProgrammaticScroll = false
                                                    }
                                                }
                                            } else null,
                                            onJumpToPriorIssue = onJumpToPriorIssue,
                                            onOpenDetail = { onOpenArticleDetail(article) },
                                            onToggleBookmark = { onToggleArticleBookmark(article) }
                                        )
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        items(
                            items = section.articles,
                            key = { "sec_art:${issue.sessionId}:${section.sectionId}:${it.articleId}" }
                        ) { article ->
                            val tlIdx = content.timelines.indexOfFirst { it.eventId in article.eventIds }
                            val laterTarget = article.eventIds.firstNotNullOfOrNull { laterFollowUpTargets[it] }
                            Column {
                                SectionArticleBlock(
                                    article = article,
                                    bookmark = bookmarks[article.articleId],
                                    palette = palette,
                                    readingMode = readingMode,
                                    hasTimeline = article.eventIds.any { it in timelineEventIds },
                                    laterFollowUpTarget = laterTarget,
                                    onJumpToTimeline = if (tlIdx >= 0) {
                                        {
                                            scrollScope.launch {
                                                isProgrammaticScroll = true
                                                listState.animateScrollToItem(timelineHeaderIndex + 1 + tlIdx)
                                                isProgrammaticScroll = false
                                            }
                                        }
                                    } else null,
                                    onJumpToPriorIssue = onJumpToPriorIssue,
                                    onOpenDetail = { onOpenArticleDetail(article) },
                                    onToggleBookmark = { onToggleArticleBookmark(article) }
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
                            }
                        }
                    }
                }

                if (content.shortNews.isNotEmpty()) {
                    item(key = "short_hdr:${issue.sessionId}") {
                        NewspaperSectionHeader(
                            title = "消息短讯",
                            kickerRight = "DISPATCHES",
                            palette = palette
                        )
                    }
                    if (isWide && content.shortNews.size >= 2) {
                        val pairs = content.shortNews.chunked(2)
                        items(
                            items = pairs,
                            key = { pair -> "short_pair:${issue.sessionId}:${pair.first().id}" }
                        ) { pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                pair.forEach { item ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        ShortNewsDispatchItem(
                                            item = item,
                                            palette = palette,
                                            onClick = { onOpenShortNewsDetail(item) }
                                        )
                                    }
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    } else {
                        items(
                            items = content.shortNews,
                            key = { "short:${issue.sessionId}:${it.id}" }
                        ) { item ->
                            Column {
                                ShortNewsDispatchItem(
                                    item = item,
                                    palette = palette,
                                    onClick = { onOpenShortNewsDetail(item) }
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
                            }
                        }
                    }
                }
            }

            if (content.todos.isNotEmpty()) {
                item(key = "todo_hdr:${issue.sessionId}") {
                    NewspaperSectionHeader(
                        title = "待办与日程",
                        kickerRight = "AGENDA",
                        palette = palette
                    )
                }
                items(
                    items = content.todos,
                    key = { "todo:${issue.sessionId}:${it.eventId}" }
                ) { todo ->
                    val handled = (bookmarks["ev:${todo.eventId}"]?.isHandled == true) ||
                        todo.eventId in handledEventIds ||
                        todo.status in setOf("RESOLVED", "CANCELLED")
                    Column {
                        AgendaTodoRow(
                            todo = todo,
                            isHandled = handled,
                            isFollowed = todo.eventId in activeFollowUpEventIds,
                            referenceNowMillis = referenceNowMillis,
                            palette = palette,
                            onOpenEvidence = { onOpenTodoEvidence(todo) },
                            onToggleHandled = { onToggleTodoHandled(todo) },
                            onToggleFollowUp = { onAddTodoFollowUp(todo) }
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
                    }
                }
            }

            item(key = "guard_note:${issue.sessionId}") {
                GuardDispatchNoteBlock(
                    guardNote = content.guardNote,
                    palette = palette
                )
            }

            item(key = "colophon:${issue.sessionId}") {
                PillowPostColophon(
                    issueNumber = issue.issueNumber,
                    closingNote = content.closingNote,
                    isSyntheticPreview = issue.isSyntheticPreview,
                    palette = palette,
                    onOpenGuardAudit = onOpenGuardAudit
                )
            }
        }

        // Lightweight floating reading tools (TOC / Top / Exit Immersive)
        AnimatedVisibility(
            visible = showFloatingControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 14.dp, bottom = 14.dp)
        ) {
            Row(
                modifier = Modifier
                    .background(palette.paperElevated.copy(alpha = 0.94f), RoundedCornerShape(20.dp))
                    .border(0.7.dp, palette.ruleHairline, RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "目录",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.inkPrimary,
                    modifier = Modifier.clickable { onOpenToc(tocEntries) }
                )
                Row(
                    modifier = Modifier.clickable {
                        scrollScope.launch {
                            isProgrammaticScroll = true
                            listState.animateScrollToItem(0)
                            isProgrammaticScroll = false
                        }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.North,
                        contentDescription = "回顶部",
                        tint = palette.inkSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "顶部",
                        style = PillowPostTypography.caption,
                        color = palette.inkSecondary
                    )
                }
                if (isImmersiveMode) {
                    Text(
                        text = "退出沉浸",
                        style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accentCrimson,
                        modifier = Modifier.clickable(onClick = onToggleImmersiveMode)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickReadArticleRow(
    article: BriefingArticle,
    laterFollowUpTarget: Pair<String, Int?>?,
    palette: PillowPostPalette,
    onJumpToLater: (String) -> Unit,
    onOpenDetail: () -> Unit
) {
    val oneLineConclusion = remember(article) {
        article.leadText?.let { sanitizeLegacyTechnicalParagraph(it) }?.takeIf { it.isNotBlank() }
            ?: article.subtitle?.let { sanitizeLegacyTechnicalParagraph(it) }?.takeIf { it.isNotBlank() }
            ?: article.nextAction?.takeIf { it.isNotBlank() }
            ?: article.latestStatus?.takeIf { it.isNotBlank() }
            ?: article.paragraphs.firstNotNullOfOrNull { sanitizeLegacyTechnicalParagraph(it).takeIf { p -> p.isNotBlank() } }?.take(68)
            ?: "该事件已由本地规则整理，点击查看详情。"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tagText = buildString {
                append(article.category)
                article.changeLabel?.takeIf { it.isNotBlank() && it != "新增" }?.let { append(" · $it") }
            }
            Text(
                text = "【$tagText】${if (article.sourceLabel.isNotBlank()) " ${article.sourceLabel}" else ""}",
                style = PillowPostTypography.caption,
                color = if (article.isUrgent) palette.accentCrimson else palette.accentGold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            article.deadlineLabel?.let { dl ->
                Text(
                    text = if (article.deadlinePassedUnconfirmed) "$dl（待确认）" else "截止 $dl",
                    style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = if (article.deadlinePassedUnconfirmed) palette.accentGold else palette.accentCrimson,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
        SmartNewspaperHeadline(
            text = article.title,
            style = PillowPostTypography.subHeadline.copy(fontWeight = FontWeight.Bold),
            color = if (article.isUrgent) palette.accentCrimson else palette.inkPrimary
        )
        if (oneLineConclusion.isNotBlank()) {
            Text(
                text = oneLineConclusion,
                style = PillowPostTypography.bodyCompact,
                color = palette.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (laterFollowUpTarget != null) {
            Text(
                text = "此事项已有后续进展 ›",
                style = PillowPostTypography.caption.copy(fontWeight = FontWeight.Medium),
                color = palette.accentCrimson,
                modifier = Modifier.clickable { onJumpToLater(laterFollowUpTarget.first) }
            )
        }
    }
}

internal fun buildBriefingTocEntries(
    issue: BriefingIssue,
    readingMode: BriefingReadingMode,
    isWide: Boolean,
    hasNotices: Boolean
): List<BriefingTocEntry> {
    val content = issue.content
    val entries = mutableListOf<BriefingTocEntry>()
    var idx = 0
    idx++ // masthead
    if (hasNotices) idx++
    entries += BriefingTocEntry("intro", "本期导读", content.headline, level = 0, itemIndex = idx)
    idx++ // intro
    if (content.isQuietEdition) idx++

    if (readingMode == BriefingReadingMode.QUICK) {
        val quickArticles = content.leadArticles + content.sections.flatMap { it.articles }
        if (quickArticles.isNotEmpty()) {
            entries += BriefingTocEntry("quick_hdr", "本期要点（${quickArticles.size}）", null, level = 0, itemIndex = idx)
            idx++
            quickArticles.forEach { a ->
                entries += BriefingTocEntry("art:${a.articleId}", a.title, a.category, level = 1, itemIndex = idx)
                idx++
            }
        }
    } else {
        if (content.leadArticles.isNotEmpty()) {
            entries += BriefingTocEntry("lead_hdr", "头版头条（${content.leadArticles.size}）", null, level = 0, itemIndex = idx)
            idx++
            content.leadArticles.forEach { a ->
                entries += BriefingTocEntry("art:${a.articleId}", a.title, a.category, level = 1, itemIndex = idx)
                idx++
            }
        }
        if (content.timelines.isNotEmpty()) {
            entries += BriefingTocEntry("tl_hdr", "事件追踪（${content.timelines.size}）", null, level = 0, itemIndex = idx)
            idx += 1 + content.timelines.size
        }
        content.sections.forEach { sec ->
            entries += BriefingTocEntry("sec:${sec.sectionId}", "${sec.title}（${sec.articles.size}）", null, level = 0, itemIndex = idx)
            idx++
            if (isWide && sec.articles.size >= 2) {
                sec.articles.chunked(2).forEach { pair ->
                    pair.forEach { a ->
                        entries += BriefingTocEntry("art:${a.articleId}", a.title, sec.title, level = 1, itemIndex = idx)
                    }
                    idx++
                }
            } else {
                sec.articles.forEach { a ->
                    entries += BriefingTocEntry("art:${a.articleId}", a.title, sec.title, level = 1, itemIndex = idx)
                    idx++
                }
            }
        }
        if (content.shortNews.isNotEmpty()) {
            entries += BriefingTocEntry("short_hdr", "消息短讯（${content.shortNews.size}）", null, level = 0, itemIndex = idx)
            idx++
            idx += if (isWide && content.shortNews.size >= 2) content.shortNews.chunked(2).size else content.shortNews.size
        }
    }

    if (content.todos.isNotEmpty()) {
        entries += BriefingTocEntry("todo_hdr", "待办与日程（${content.todos.size}）", null, level = 0, itemIndex = idx)
        idx += 1 + content.todos.size
    }
    entries += BriefingTocEntry("guard_note", "值守手记", null, level = 0, itemIndex = idx)
    return entries
}

@Composable
internal fun BriefingTocSheetContent(
    issue: BriefingIssue,
    entries: List<BriefingTocEntry>,
    palette: PillowPostPalette,
    onSelectEntry: (BriefingTocEntry) -> Unit,
    onJumpToTop: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "本期目录 · ${BriefingEditionResolver.formatShortIssueNumber(issue.issueNumber)}",
                style = PillowPostTypography.sectionHeader,
                color = palette.inkPrimary,
                modifier = Modifier.align(Alignment.CenterStart)
            )
            Text(
                text = "完成",
                style = PillowPostTypography.metadata.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accentCrimson,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClose)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }
        NewspaperDoubleRule(palette = palette)
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item(key = "toc_top") {
                Text(
                    text = "↑ 返回报头顶部",
                    style = PillowPostTypography.bodyCompact.copy(fontWeight = FontWeight.Medium),
                    color = palette.accentCrimson,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onJumpToTop)
                        .padding(horizontal = 4.dp, vertical = 9.dp)
                )
                HorizontalDivider(thickness = 0.5.dp, color = palette.ruleHairline)
            }
            items(entries, key = { it.key }) { entry ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectEntry(entry) }
                        .padding(
                            start = if (entry.level > 0) 14.dp else 4.dp,
                            end = 4.dp,
                            top = 8.dp,
                            bottom = 8.dp
                        )
                ) {
                    Text(
                        text = if (entry.level == 0) entry.title else "· ${entry.title}",
                        style = if (entry.level == 0) {
                            PillowPostTypography.subHeadline.copy(fontWeight = FontWeight.SemiBold)
                        } else {
                            PillowPostTypography.bodyCompact
                        },
                        color = if (entry.level == 0) palette.inkPrimary else palette.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalDivider(thickness = 0.4.dp, color = palette.ruleHairline.copy(alpha = 0.6f))
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}

@Composable
internal fun AboutIssueSheetContent(
    issue: BriefingIssue,
    palette: PillowPostPalette,
    onClose: () -> Unit
) {
    val zone = ZoneId.systemDefault()
    val fmt = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm") }
    val restStartText = remember(issue.restStartAtMillis) {
        Instant.ofEpochMilli(issue.restStartAtMillis).atZone(zone).format(fmt)
    }
    val restEndText = remember(issue.restEndAtMillis) {
        Instant.ofEpochMilli(issue.restEndAtMillis).atZone(zone).format(fmt)
    }
    val generatedText = remember(issue.generatedAtMillis) {
        Instant.ofEpochMilli(issue.generatedAtMillis).atZone(zone).format(fmt)
    }
    val metrics = remember(issue.content) { issue.content.resolvedOverviewMetrics() }
    val durationText = remember(issue.content.guardNote.restDurationMillis) {
        UiFormatters.formatDurationChinese(issue.content.guardNote.restDurationMillis)
    }
    val editSourceText = when (issue.generationSource) {
        BriefingGenerationSource.AI -> "AI 辅助编辑（已通过事实验证）"
        BriefingGenerationSource.LOCAL_FALLBACK -> "AI 请求或验证异常，已降级为本地整理"
        BriefingGenerationSource.LOCAL -> "纯本地规则整理"
    }
    val validationText = issue.content.validationScopeSummary
        ?: when (issue.generationSource) {
            BriefingGenerationSource.AI -> "已核验会话边界、合法证据白名单与本地截止/取消真相。"
            BriefingGenerationSource.LOCAL_FALLBACK -> "AI 草稿未采纳，改由纯本地规则核对事件时间线与待办后生成。"
            BriefingGenerationSource.LOCAL -> "未向云端发送任何消息，仅由本地规则核对本会话消息与事件。"
        }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "关于本期 · 出刊信息",
                style = PillowPostTypography.sectionHeader,
                color = palette.inkPrimary
            )
            Text(
                text = "完成",
                style = PillowPostTypography.metadata.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accentCrimson,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClose)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }
        NewspaperDoubleRule(palette = palette)

        val rows = listOf(
            "刊期与版别" to "${BriefingEditionResolver.formatIssueNumber(issue.issueNumber)} · ${issue.editionLabel}",
            "休息起止" to "$restStartText 至 $restEndText",
            "持续时长" to durationText,
            "出刊时间" to if (issue.isSyntheticPreview) "示例预览（未实际出刊）" else generatedText,
            "收录消息" to "${metrics.capturedMessageCount} 条（仅计本应用可读的通知投递）",
            "独立事件" to "${metrics.organizedEventCount} 件",
            "篇目统计" to "正式报道 ${metrics.articleCount} 篇 · 消息短讯 ${metrics.shortNewsCount} 则 · 待办 ${metrics.todoCount} 项",
            "编辑方式" to editSourceText,
            "是否降级" to if (issue.generationSource == BriefingGenerationSource.LOCAL_FALLBACK || issue.content.guardNote.aiFallbackUsed) "存在降级回退" else "未发生降级",
            "校验范围" to validationText,
            "覆盖说明" to issue.content.guardNote.honestyFootnote
        )

        val infoCardShape = RoundedCornerShape(12.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(infoCardShape)
                .background(palette.paperSurface, infoCardShape)
                .border(0.5.dp, palette.ruleHairline, infoCardShape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            rows.forEach { (k, v) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = k,
                        style = PillowPostTypography.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.inkMuted,
                        modifier = Modifier.width(68.dp)
                    )
                    Text(
                        text = v,
                        style = PillowPostTypography.bodyCompact,
                        color = palette.inkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
    }
}

// =========================================================================
// Compose Previews covering all required visual states (synthetic fixtures)
// =========================================================================

@Preview(name = "1. 白天完整报纸 (390dp)", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun PreviewDayFullNewspaper() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fullNightIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER
        )
    }
}

@Preview(name = "2. 夜间油墨完整报纸 (390dp)", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun PreviewNightFullNewspaper() {
    PillowPostTheme(BriefingThemeMode.NIGHT_INK) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fullNightIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.NIGHT_INK
        )
    }
}

@Preview(name = "3. 小憩快报 (360dp)", widthDp = 360, heightDp = 800, showBackground = true)
@Composable
private fun PreviewNapBriefing() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.napIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER
        )
    }
}

@Preview(name = "4. 重大头条 (430dp)", widthDp = 430, heightDp = 860, showBackground = true)
@Composable
private fun PreviewUrgentHeadline() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.urgentHeadlineIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER
        )
    }
}

@Preview(name = "5. 多篇分类报道 (平板双栏 720dp)", widthDp = 720, heightDp = 900, showBackground = true)
@Composable
private fun PreviewTabletTwoColumn() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fullNightIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER
        )
    }
}

@Preview(name = "6. 少量消息", widthDp = 390, heightDp = 780, showBackground = true)
@Composable
private fun PreviewFewMessages() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fewMessagesIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER
        )
    }
}

@Preview(name = "7. 无消息空白刊", widthDp = 390, heightDp = 780, showBackground = true)
@Composable
private fun PreviewQuietEdition() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.quietIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER
        )
    }
}

@Preview(name = "8. 监听存在缺口", widthDp = 390, heightDp = 820, showBackground = true)
@Composable
private fun PreviewCoverageGap() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fullNightIssue(hasGaps = true),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER
        )
    }
}

@Preview(name = "9. AI 生成中", widthDp = 390, heightDp = 820, showBackground = true)
@Composable
private fun PreviewAiGenerating() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fullNightIssue(isGenerating = true),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER
        )
    }
}

@Preview(name = "10. AI 本地降级", widthDp = 390, heightDp = 820, showBackground = true)
@Composable
private fun PreviewLocalFallback() {
    PillowPostTheme(BriefingThemeMode.NIGHT_INK) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fullNightIssue(isFallback = true),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.NIGHT_INK,
            canUpgradeWithAi = true
        )
    }
}

@Preview(name = "11. 首次使用创刊前夕", widthDp = 390, heightDp = 780, showBackground = true)
@Composable
private fun PreviewPreLaunch() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PreLaunchEditionView(
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER,
            onSelectTheme = {},
            onOpenSamplePreview = {},
            onOpenArchive = {}
        )
    }
}

@Preview(name = "12. 窄屏首屏与大字体适配 (360dp, fontScale 1.3)", widthDp = 360, heightDp = 800, fontScale = 1.3f, showBackground = true)
@Composable
private fun PreviewNarrowLargeFontNightIssue() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fullNightIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER
        )
    }
}

@Preview(name = "13. 速读模式 (390dp)", widthDp = 390, heightDp = 800, showBackground = true)
@Composable
private fun PreviewQuickReadingMode() {
    PillowPostTheme(BriefingThemeMode.DAY_PAPER) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fullNightIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.DAY_PAPER,
            readingMode = BriefingReadingMode.QUICK
        )
    }
}

@Preview(name = "14. 详读模式 (390dp)", widthDp = 390, heightDp = 844, showBackground = true)
@Composable
private fun PreviewDeepReadingMode() {
    PillowPostTheme(BriefingThemeMode.NIGHT_INK) {
        PillowPostNewspaperContent(
            issue = BriefingPreviewFixtures.fullNightIssue(),
            palette = LocalPillowPostPalette.current,
            themeMode = BriefingThemeMode.NIGHT_INK,
            readingMode = BriefingReadingMode.DEEP
        )
    }
}
