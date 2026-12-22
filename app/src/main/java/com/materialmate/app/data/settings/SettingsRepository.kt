package com.materialmate.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.materialmate.app.data.update.UpdatePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "materialmate_settings")

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK;

    fun next(): ThemeMode = when (this) {
        SYSTEM -> LIGHT
        LIGHT -> DARK
        DARK -> SYSTEM
    }
}

class SettingsRepository(private val context: Context) : UpdatePreferences {

    private val themeKey = stringPreferencesKey("theme_mode")
    private val autoUpdateKey = booleanPreferencesKey("auto_update_enabled")

    val themeMode: Flow<ThemeMode> = context.settingsDataStore.data.map { preferences ->
        val value = preferences[themeKey]
        ThemeMode.entries.firstOrNull { it.name == value } ?: ThemeMode.SYSTEM
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { preferences ->
            preferences[themeKey] = mode.name
        }
    }

    /** Automatic updates are opt-in: an existing installation stays offline until the user enables it. */
    override val autoUpdateEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { preferences -> preferences[autoUpdateKey] ?: false }
        .distinctUntilChanged()

    override suspend fun setAutoUpdateEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[autoUpdateKey] = enabled
        }
    }
}
