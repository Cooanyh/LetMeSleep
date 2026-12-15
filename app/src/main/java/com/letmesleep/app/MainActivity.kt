package com.letmesleep.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.letmesleep.app.feature.diagnostics.DiagnosticsScreen
import com.letmesleep.app.ui.theme.LetMeSleepTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext as LetMeSleepApp
        setContent {
            LetMeSleepTheme(darkTheme = true) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    DiagnosticsScreen(container = app.container)
                }
            }
        }
    }
}
