package com.snapforge.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.snapforge.studio.ui.SnapForgeAppShell
import com.snapforge.studio.ui.theme.SnapForgeTheme
import com.snapforge.studio.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by mainViewModel.settingsState.collectAsStateWithLifecycle()
            SnapForgeTheme(themeMode = settings.darkThemePreference) {
                SnapForgeAppShell(viewModel = mainViewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        mainViewModel.onAppResumed()
    }
}
