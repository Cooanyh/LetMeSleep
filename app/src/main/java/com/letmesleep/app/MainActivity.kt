package com.letmesleep.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.letmesleep.app.feature.diagnostics.DiagnosticsScreen
import com.letmesleep.app.feature.inbox.InboxScreen
import com.letmesleep.app.feature.policy.PolicyScreen
import com.letmesleep.app.feature.settings.SettingsScreen
import com.letmesleep.app.ui.theme.LetMeSleepTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext as LetMeSleepApp
        setContent {
            LetMeSleepTheme(darkTheme = true) {
                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Default.Build, contentDescription = "诊断") },
                                label = { Text("诊断") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                icon = { Icon(Icons.Default.Email, contentDescription = "消息") },
                                label = { Text("消息") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Default.Rule, contentDescription = "规则") },
                                label = { Text("规则") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 3,
                                onClick = { selectedTab = 3 },
                                icon = { Icon(Icons.Default.Settings, contentDescription = "设置") },
                                label = { Text("设置") }
                            )
                        }
                    }
                ) { innerPadding ->
                    when (selectedTab) {
                        0 -> DiagnosticsScreen(app.container, Modifier.padding(innerPadding))
                        1 -> InboxScreen(app.container, Modifier.padding(innerPadding))
                        2 -> PolicyScreen(app.container, Modifier.padding(innerPadding))
                        3 -> SettingsScreen(app.container, Modifier.padding(innerPadding))
                    }
                }
            }
        }
    }
}
