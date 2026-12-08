package com.chira.launch

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.chira.launch.ui.navigation.ChiraNavHost
import com.chira.launch.ui.theme.ChiraLaunchTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as ChiraApplication
        setContent {
            var darkTheme by rememberSaveable { mutableStateOf(true) }
            ChiraLaunchTheme(darkTheme = darkTheme) {
                ChiraNavHost(
                    app = app,
                    darkTheme = darkTheme,
                    onToggleTheme = { darkTheme = it }
                )
            }
        }
    }
}
