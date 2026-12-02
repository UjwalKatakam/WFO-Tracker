package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.data.preferences.ThemeMode
import com.example.ui.screens.MainAppScaffold
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.WfoViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: WfoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            val uiState by viewModel.uiState.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (uiState.settings.themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> systemDark
            }
            MyApplicationTheme(darkTheme = darkTheme) {
                MainAppScaffold(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.checkStaleSession()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("show_arrival_prompt", false) == true) {
            intent.removeExtra("show_arrival_prompt")
            viewModel.openArrivalPrompt()
        }
        if (intent?.getBooleanExtra("show_departure_prompt", false) == true) {
            intent.removeExtra("show_departure_prompt")
            viewModel.openDeparturePrompt()
        }
        if (intent?.getBooleanExtra("request_punch_in", false) == true) {
            intent.removeExtra("request_punch_in")
            viewModel.requestPunchIn(applicationContext)
        }
    }
}

