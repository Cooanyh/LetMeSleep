package com.letmesleep.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.graphics.Color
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
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials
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
                            .padding(bottom = 86.dp)

                        when (selectedTab) {
                            0 -> if (showDiagnostics) {
                                DiagnosticsScreen(
                                    container = app.container,
                                    onBack = { showDiagnostics = false },
                                    modifier = contentModifier
                                )
                            } else {
                                HomeScreen(
                                    container = app.container,
                                    onOpenDiagnostics = { showDiagnostics = true },
                                    modifier = contentModifier
                                )
                            }
                            1 -> InboxScreen(app.container, contentModifier)
                            2 -> PolicyScreen(app.container, contentModifier)
                            3 -> BriefingScreen(app.container, contentModifier)
                            4 -> SettingsScreen(app.container, contentModifier)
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

@OptIn(ExperimentalHazeMaterialsApi::class)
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
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .hazeEffect(state = hazeState, style = HazeMaterials.ultraThin()),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(0.5.dp, IosPalette.Separator)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == selectedTab
                val tint = if (selected) IosPalette.AccentBlue else IosPalette.LabelSecondary

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(if (selected) IosPalette.AccentBlue.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { onSelectTab(index) }
                        .padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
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
