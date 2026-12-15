package com.letmesleep.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.unit.dp
import com.letmesleep.app.feature.diagnostics.DiagnosticsScreen
import com.letmesleep.app.feature.home.HomeScreen
import com.letmesleep.app.feature.inbox.InboxScreen
import com.letmesleep.app.feature.policy.PolicyScreen
import com.letmesleep.app.feature.report.BriefingScreen
import com.letmesleep.app.feature.settings.SettingsScreen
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

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(IosPalette.Black)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .hazeSource(state = hazeState)
                            .statusBarsPadding()
                    ) {
                        val contentModifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .padding(bottom = 84.dp)

                        Crossfade(
                            targetState = selectedTab to showDiagnostics,
                            animationSpec = tween(160),
                            label = "main_tab_crossfade"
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
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = listOf(
        NavTabItem("首页", Icons.Default.Bedtime),
        NavTabItem("消息", Icons.Default.Email),
        NavTabItem("规则", Icons.AutoMirrored.Filled.Rule),
        NavTabItem("简报", Icons.Default.Summarize),
        NavTabItem("设置", Icons.Default.Settings)
    )

    val shape = RoundedCornerShape(28.dp)
    val glassStyle = HazeStyle(
        backgroundColor = Color(0xFF1C1C1E),
        tint = HazeTint(Color(0xFF1C1C1E).copy(alpha = 0.68f)),
        blurRadius = 24.dp,
        noiseFactor = 0.04f
    )
    val topLitBorder = BorderStroke(
        width = 0.75.dp,
        brush = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.05f))
        )
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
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
                animationSpec = spring(dampingRatio = 0.80f, stiffness = 420f),
                label = "nav_pill_offset"
            )

            Box(
                modifier = Modifier
                    .offset(x = pillOffset)
                    .width(tabWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(22.dp))
                    .background(IosPalette.AccentBlue.copy(alpha = 0.16f))
                    .border(0.5.dp, IosPalette.AccentBlue.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = index == selectedTab
                    val tint by animateColorAsState(
                        targetValue = if (selected) IosPalette.AccentBlue else IosPalette.LabelSecondary,
                        animationSpec = tween(180),
                        label = "nav_tint_$index"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.08f else 1f,
                        animationSpec = spring(dampingRatio = 0.55f, stiffness = 480f),
                        label = "nav_scale_$index"
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(22.dp))
                            .clickable { onSelectTab(index) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    scaleX = iconScale
                                    scaleY = iconScale
                                }
                        )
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
