package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.appPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bussid_importer_prefs"
)

/**
 * Lightweight DataStore preference helper for client-only UI settings (defaulting to dark mode).
 */
class ThemePreferences(private val context: Context) {
    private val darkThemeKey = booleanPreferencesKey("dark_theme_enabled")

    val isDarkTheme: Flow<Boolean> = context.appPreferencesDataStore.data.map { prefs ->
        prefs[darkThemeKey] ?: true
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.appPreferencesDataStore.edit { prefs ->
            prefs[darkThemeKey] = enabled
        }
    }
}
