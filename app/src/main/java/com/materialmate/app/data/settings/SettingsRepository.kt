package com.materialmate.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.materialmate.app.data.update.UpdatePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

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

enum class AppLanguage {
    SYSTEM,
    ZH,
    EN
}

class SettingsRepository(private val context: Context) : UpdatePreferences {

    private val themeKey = stringPreferencesKey("theme_mode")
    private val languageKey = stringPreferencesKey("app_language")
    private val dynamicColorKey = booleanPreferencesKey("dynamic_color_enabled")
    private val autoUpdateKey = booleanPreferencesKey("auto_update_enabled")
    private val wifiOnlyAutoDownloadKey = booleanPreferencesKey("auto_update_wifi_only")
    private val onboardingCompletedKey = booleanPreferencesKey("onboarding_completed")

    private val safePreferences = context.settingsDataStore.data.catch { error ->
        if (error is IOException) {
            emit(androidx.datastore.preferences.core.emptyPreferences())
        } else {
            throw error
        }
    }

    val themeMode: Flow<ThemeMode> = safePreferences.map { preferences ->
        val value = preferences[themeKey]
        ThemeMode.entries.firstOrNull { it.name == value } ?: ThemeMode.SYSTEM
    }.distinctUntilChanged()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { preferences ->
            preferences[themeKey] = mode.name
        }
    }

    val appLanguage: Flow<AppLanguage> = safePreferences.map { preferences ->
        val value = preferences[languageKey]
        AppLanguage.entries.firstOrNull { it.name == value } ?: AppLanguage.SYSTEM
    }.distinctUntilChanged()

    suspend fun setAppLanguage(language: AppLanguage) {
        context.settingsDataStore.edit { preferences ->
            preferences[languageKey] = language.name
        }
    }

    /** Material You dynamic color (Android 12+); defaults to false to preserve the signature Pine Green palette. */
    val dynamicColorEnabled: Flow<Boolean> = safePreferences
        .map { preferences -> preferences[dynamicColorKey] ?: false }
        .distinctUntilChanged()

    suspend fun setDynamicColorEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[dynamicColorKey] = enabled
        }
    }

    /** Automatic updates are opt-in: an existing installation stays offline until the user enables it. */
    override val autoUpdateEnabled: Flow<Boolean> = safePreferences
        .map { preferences -> preferences[autoUpdateKey] ?: false }
        .distinctUntilChanged()

    override suspend fun setAutoUpdateEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[autoUpdateKey] = enabled
        }
    }

    /** Defaults to true so automatic downloads never surprise users on cellular data. */
    override val wifiOnlyAutoDownload: Flow<Boolean> = safePreferences
        .map { preferences -> preferences[wifiOnlyAutoDownloadKey] ?: true }
        .distinctUntilChanged()

    override suspend fun setWifiOnlyAutoDownload(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[wifiOnlyAutoDownloadKey] = enabled
        }
    }

    /** First-run tutorial flag: defaults to false so new installs see the guide once. */
    val onboardingCompleted: Flow<Boolean> = safePreferences
        .map { preferences -> preferences[onboardingCompletedKey] ?: false }
        .distinctUntilChanged()

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[onboardingCompletedKey] = completed
        }
    }
}
