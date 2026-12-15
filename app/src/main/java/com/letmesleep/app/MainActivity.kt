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
import com.letmesleep.app.ui.components.TwilightBackground
import com.letmesleep.app.ui.theme.LetMeSleepPalette
import com.letmesleep.app.ui.theme.LetMeSleepTheme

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

                TwilightBackground {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                    ) {
                        val contentModifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = 84.dp)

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

                        FloatingNavBar(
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
}

private data class NavTabItem(
    val label: String,
    val icon: ImageVector
)

@Composable
private fun FloatingNavBar(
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

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = LetMeSleepPalette.GlassSurface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, LetMeSleepPalette.HairlineBorder),
        shadowElevation = 12.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == selectedTab
                val pillBg = if (selected) LetMeSleepPalette.MoonlightGoldSoft else Color.Transparent
                val tint = if (selected) LetMeSleepPalette.MoonlightGold else LetMeSleepPalette.TextSecondary

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(pillBg)
                        .clickable { onSelectTab(index) }
                        .padding(vertical = 8.dp),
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
