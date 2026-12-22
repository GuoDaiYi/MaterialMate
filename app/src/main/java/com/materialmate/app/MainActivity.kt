package com.materialmate.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.materialmate.app.data.settings.ThemeMode
import com.materialmate.app.ui.MaterialMateApp
import com.materialmate.app.ui.theme.MaterialMateTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as MaterialMateApplication).container

        setContent {
            val themeMode by container.settingsRepository.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)

            MaterialMateTheme(mode = themeMode) {
                MaterialMateApp(
                    container = container,
                    themeMode = themeMode,
                    onThemeModeChange = { target ->
                        lifecycleScope.launch {
                            container.settingsRepository.setThemeMode(target)
                        }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Continues an update install after the user returns from Android's
        // "install unknown apps" permission screen.
        (application as MaterialMateApplication).container.updateManager.onAppResumed()
    }
}
