package com.letmesleep.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.letmesleep.app.domain.session.GuardMode
import com.letmesleep.app.feature.diagnostics.DiagnosticsScreen
import com.letmesleep.app.feature.home.HomeScreen
import com.letmesleep.app.feature.inbox.InboxScreen
import com.letmesleep.app.feature.policy.PolicyScreen
import com.letmesleep.app.feature.report.BriefingScreen
import com.letmesleep.app.feature.settings.SettingsScreen
import com.letmesleep.app.ui.components.NocturneAmbientBackdrop
import com.letmesleep.app.ui.theme.IosPalette
import com.letmesleep.app.ui.theme.LetMeSleepTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val app = applicationContext as LetMeSleepApp
        setContent {
            LetMeSleepTheme(darkTheme = true) {
                val scope = rememberCoroutineScope()
                val pagerState = rememberPagerState(initialPage = 0, pageCount = { 5 })
                var showDiagnostics by rememberSaveable { mutableStateOf(false) }

                val activeSession by app.container.database.restSessionDao()
                    .observeActiveSession()
                    .collectAsState(initial = null)
                val gaps by app.container.database.coverageGapDao()
                    .observeRecent()
                    .collectAsState(initial = emptyList())

                val currentPage by remember { derivedStateOf { pagerState.currentPage } }
                val (backdropAccent, backdropSecondary) = when {
                    activeSession?.guardMode == GuardMode.REAL.name ->
                        IosPalette.EmeraldGuard to IosPalette.AccentBlue
                    activeSession != null ->
                        IosPalette.IceBlue to IosPalette.AuroraIndigo
                    currentPage == 1 ->
                        IosPalette.IceBlue to IosPalette.AuroraIndigo
                    currentPage == 2 ->
                        IosPalette.AuroraViolet to IosPalette.AccentBlue
                    currentPage == 3 ->
                        IosPalette.AuroraIndigo to IosPalette.IceBlue
                    currentPage == 4 ->
                        IosPalette.AccentBlue to IosPalette.AuroraIndigo
                    else ->
                        IosPalette.AccentBlue to IosPalette.AuroraViolet
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(IosPalette.ObsidianBase)
                ) {
                    NocturneAmbientBackdrop(
                        accentColor = backdropAccent,
                        secondaryColor = backdropSecondary,
                        modifier = Modifier.fillMaxSize()
                    )

                    val contentModifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(bottom = 86.dp)

                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        val pageModifier = contentModifier.graphicsLayer {
                            val offset = abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                .coerceIn(0f, 1f)
                            val scale = 1f - 0.03f * offset
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - 0.22f * offset
                        }
                        when (page) {
                            0 -> HomeScreen(
                                container = app.container,
                                onOpenDiagnostics = { showDiagnostics = true },
                                onOpenBriefing = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(
                                            3,
                                            animationSpec = spring(dampingRatio = 0.86f, stiffness = 340f)
                                        )
                                    }
                                },
                                onOpenSettings = {
                                    scope.launch {
                                        pagerState.animateScrollToPage(
                                            4,
                                            animationSpec = spring(dampingRatio = 0.86f, stiffness = 340f)
                                        )
                                    }
                                },
                                modifier = pageModifier
                            )
                            1 -> InboxScreen(app.container, pageModifier)
                            2 -> PolicyScreen(app.container, pageModifier)
                            3 -> BriefingScreen(app.container, pageModifier)
                            4 -> SettingsScreen(app.container, pageModifier)
                        }
                    }

                    AnimatedVisibility(
                        visible = showDiagnostics,
                        enter = slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = 380f)) { it } + fadeIn(tween(180)),
                        exit = slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(160))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(IosPalette.ObsidianBase.copy(alpha = 0.96f))
                        ) {
                            DiagnosticsScreen(
                                container = app.container,
                                onBack = { showDiagnostics = false },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                                    .padding(bottom = 86.dp)
                            )
                        }
                    }

                    NocturneFloatingTabBar(
                        selectedTab = currentPage,
                        pagerFractionProvider = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                        isGuardActive = activeSession != null,
                        hasCoverageGap = gaps.isNotEmpty(),
                        onSelectTab = { idx ->
                            showDiagnostics = false
                            if (idx != currentPage) {
                                scope.launch {
                                    pagerState.animateScrollToPage(
                                        page = idx,
                                        animationSpec = spring(dampingRatio = 0.86f, stiffness = 340f)
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

private data class NavTabItem(
    val label: String,
    val icon: ImageVector
)

@Composable
private fun PulsingStatusDot(
    color: Color,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "tab_pulse")
    val alphaState = infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tab_dot_pulse"
    )
    Box(
        modifier = modifier
            .size(6.dp)
            .graphicsLayer { alpha = alphaState.value }
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun NocturneFloatingTabBar(
    selectedTab: Int,
    pagerFractionProvider: () -> Float,
    isGuardActive: Boolean,
    hasCoverageGap: Boolean,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val tabs = listOf(
        NavTabItem("首页", Icons.Default.Bedtime),
        NavTabItem("消息", Icons.Default.Email),
        NavTabItem("规则", Icons.AutoMirrored.Filled.Rule),
        NavTabItem("简报", Icons.Default.Summarize),
        NavTabItem("设置", Icons.Default.Settings)
    )

    val shape = RoundedCornerShape(28.dp)
    val topLitBorder = BorderStroke(
        width = 0.75.dp,
        brush = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.04f))
        )
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(66.dp),
        shape = shape,
        color = Color(0xFF0E1426).copy(alpha = 0.94f),
        shadowElevation = 12.dp,
        border = topLitBorder
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            val tabWidthPx = with(density) { (maxWidth / tabs.size).toPx() }
            val tabWidth = maxWidth / tabs.size
            val maxIndex = (tabs.size - 1).toFloat()

            Box(
                modifier = Modifier
                    .offset {
                        val clamped = pagerFractionProvider().coerceIn(0f, maxIndex)
                        IntOffset((tabWidthPx * clamped).roundToInt(), 0)
                    }
                    .width(tabWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val clamped = pagerFractionProvider().coerceIn(0f, maxIndex)
                        val dragFrac = abs(clamped - clamped.roundToInt())
                        scaleX = 1f + 0.20f * dragFrac
                    }
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                IosPalette.AccentBlue.copy(alpha = 0.28f),
                                IosPalette.AuroraIndigo.copy(alpha = 0.16f)
                            )
                        )
                    )
                    .border(0.75.dp, IosPalette.AccentBlue.copy(alpha = 0.44f), RoundedCornerShape(22.dp))
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = index == selectedTab
                    val tint by animateColorAsState(
                        targetValue = if (selected) Color.White else IosPalette.LabelSecondary,
                        animationSpec = tween(160),
                        label = "nav_tint_$index"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.12f else 1f,
                        animationSpec = spring(dampingRatio = 0.55f, stiffness = 480f),
                        label = "nav_scale_$index"
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(22.dp))
                            .clickable {
                                if (index != selectedTab) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onSelectTab(index)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) IosPalette.IceBlue else tint,
                                modifier = Modifier
                                    .size(20.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            if (index == 0 && isGuardActive) {
                                PulsingStatusDot(
                                    color = IosPalette.Green,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 5.dp, y = (-2).dp)
                                )
                            } else if (index == 1 && hasCoverageGap) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 5.dp, y = (-2).dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(IosPalette.Amber)
                                )
                            }
                        }
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = tint
                        )
                    }
                }
            }
        }
    }
}
