package com.snaphost.pro.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "snaphost_settings")

data class UserSettings(
    val isDarkTheme: Boolean = true,
    val spaFallbackEnabled: Boolean = true,
    val lastUpdateCheckMs: Long = 0L
)

class SettingsStore(private val context: Context) {

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("is_dark_theme")
        val SPA_FALLBACK = booleanPreferencesKey("spa_fallback_enabled")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check_ms")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            isDarkTheme = prefs[Keys.DARK_THEME] ?: true,
            spaFallbackEnabled = prefs[Keys.SPA_FALLBACK] ?: true,
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK] ?: 0L
        )
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = enabled
        }
    }

    suspend fun setSpaFallback(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SPA_FALLBACK] = enabled
        }
    }

    suspend fun setLastUpdateCheckMs(timestampMs: Long) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_UPDATE_CHECK] = timestampMs
        }
    }
}
