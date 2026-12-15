package com.letmesleep.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.platform.LocalHapticFeedback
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
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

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
                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                var showDiagnostics by rememberSaveable { mutableStateOf(false) }
                val hazeState = rememberHazeState()

                val activeSession by app.container.database.restSessionDao()
                    .observeActiveSession()
                    .collectAsState(initial = null)
                val gaps by app.container.database.coverageGapDao()
                    .observeRecent()
                    .collectAsState(initial = emptyList())

                val (backdropAccent, backdropSecondary) = when {
                    activeSession?.guardMode == GuardMode.REAL.name ->
                        IosPalette.EmeraldGuard to IosPalette.AccentBlue
                    activeSession != null ->
                        IosPalette.IceBlue to IosPalette.AuroraIndigo
                    selectedTab == 1 ->
                        IosPalette.IceBlue to IosPalette.AuroraIndigo
                    selectedTab == 2 ->
                        IosPalette.AuroraViolet to IosPalette.AccentBlue
                    selectedTab == 3 ->
                        IosPalette.AuroraIndigo to IosPalette.IceBlue
                    selectedTab == 4 ->
                        IosPalette.AccentBlue to IosPalette.AuroraIndigo
                    else ->
                        IosPalette.AccentBlue to IosPalette.AuroraViolet
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(IosPalette.ObsidianBase)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .hazeSource(state = hazeState)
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

                        AnimatedContent(
                            targetState = selectedTab to showDiagnostics,
                            transitionSpec = {
                                val (_, initialDiag) = initialState
                                val (targetTab, targetDiag) = targetState
                                val (initialTab, _) = initialState
                                when {
                                    targetDiag && !initialDiag -> {
                                        (slideInVertically(spring(0.85f, 380f)) { it / 6 } + fadeIn(tween(220)))
                                            .togetherWith(fadeOut(tween(150)))
                                    }
                                    !targetDiag && initialDiag -> {
                                        fadeIn(tween(200))
                                            .togetherWith(slideOutVertically(tween(200)) { it / 6 } + fadeOut(tween(160)))
                                    }
                                    else -> {
                                        val dir = if (targetTab >= initialTab) 1 else -1
                                        (slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { dir * it / 14 } +
                                            fadeIn(tween(200)) +
                                            scaleIn(initialScale = 0.985f, animationSpec = tween(220)))
                                            .togetherWith(
                                                slideOutHorizontally(tween(170)) { -dir * it / 18 } + fadeOut(tween(140))
                                            )
                                    }
                                }
                            },
                            label = "main_tab_motion"
                        ) { (tab, diag) ->
                            when (tab) {
                                0 -> if (diag) {
                                    DiagnosticsScreen(
                                        container = app.container,
                                        onBack = { showDiagnostics = false },
                                        modifier = contentModifier
                                    )
                                } else {
                                    HomeScreen(
                                        container = app.container,
                                        onOpenDiagnostics = { showDiagnostics = true },
                                        onOpenBriefing = { selectedTab = 3 },
                                        onOpenSettings = { selectedTab = 4 },
                                        modifier = contentModifier
                                    )
                                }
                                1 -> InboxScreen(app.container, contentModifier)
                                2 -> PolicyScreen(app.container, contentModifier)
                                3 -> BriefingScreen(app.container, contentModifier)
                                4 -> SettingsScreen(app.container, contentModifier)
                            }
                        }
                    }

                    IosHazeFloatingTabBar(
                        hazeState = hazeState,
                        selectedTab = selectedTab,
                        isGuardActive = activeSession != null,
                        hasCoverageGap = gaps.isNotEmpty(),
                        onSelectTab = { idx ->
                            selectedTab = idx
                            if (idx != 0) showDiagnostics = false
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
private fun IosHazeFloatingTabBar(
    hazeState: HazeState,
    selectedTab: Int,
    isGuardActive: Boolean,
    hasCoverageGap: Boolean,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val tabs = listOf(
        NavTabItem("首页", Icons.Default.Bedtime),
        NavTabItem("消息", Icons.Default.Email),
        NavTabItem("规则", Icons.AutoMirrored.Filled.Rule),
        NavTabItem("简报", Icons.Default.Summarize),
        NavTabItem("设置", Icons.Default.Settings)
    )

    val shape = RoundedCornerShape(28.dp)
    val glassStyle = HazeStyle(
        backgroundColor = Color(0xFF101628),
        tint = HazeTint(Color(0xFF101628).copy(alpha = 0.62f)),
        blurRadius = 26.dp,
        noiseFactor = 0.04f
    )
    val topLitBorder = BorderStroke(
        width = 0.75.dp,
        brush = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.04f))
        )
    )

    val infinite = rememberInfiniteTransition(label = "tab_pulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tab_dot_pulse"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(66.dp)
            .clip(shape)
            .hazeEffect(state = hazeState, style = glassStyle),
        shape = shape,
        color = Color.Transparent,
        border = topLitBorder
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            val tabWidth = maxWidth / tabs.size
            val pillOffset by animateDpAsState(
                targetValue = tabWidth * selectedTab,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                label = "nav_pill_offset"
            )

            Box(
                modifier = Modifier
                    .offset(x = pillOffset)
                    .width(tabWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                IosPalette.AccentBlue.copy(alpha = 0.24f),
                                IosPalette.AuroraIndigo.copy(alpha = 0.14f)
                            )
                        )
                    )
                    .border(0.75.dp, IosPalette.AccentBlue.copy(alpha = 0.36f), RoundedCornerShape(22.dp))
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = index == selectedTab
                    val tint by animateColorAsState(
                        targetValue = if (selected) Color.White else IosPalette.LabelSecondary,
                        animationSpec = tween(180),
                        label = "nav_tint_$index"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.10f else 1f,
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
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 5.dp, y = (-2).dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(IosPalette.Green.copy(alpha = pulseAlpha))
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
