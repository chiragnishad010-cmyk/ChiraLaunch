package com.chira.launch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.chira.launch.data.LauncherSettings
import com.chira.launch.ui.navigation.ChiraNavHost
import com.chira.launch.ui.theme.ChiraLaunchTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as ChiraApplication
        setContent {
            val settings by app.settingsRepository.settingsFlow.collectAsState(initial = LauncherSettings())
            ChiraLaunchTheme(darkTheme = settings.darkTheme) {
                ChiraNavHost(
                    app = app,
                    settings = settings,
                    onToggleTheme = { enabled ->
                        app.appScope.launch { app.settingsRepository.setDarkTheme(enabled) }
                    }
                )
            }
        }
    }
}
