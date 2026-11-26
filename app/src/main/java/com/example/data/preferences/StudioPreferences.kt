package com.example.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore by preferencesDataStore(name = "bukhori_studio_prefs")

class StudioPreferences(private val context: Context) {

    val darkModeFlow: Flow<Boolean> = context.studioDataStore.data.map { prefs ->
        prefs[KEY_DARK_MODE] ?: true
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.studioDataStore.edit { prefs ->
            prefs[KEY_DARK_MODE] = enabled
        }
    }

    private companion object {
        val KEY_DARK_MODE = booleanPreferencesKey("dark_mode_enabled")
    }
}
