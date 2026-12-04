package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.jarvisPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "jarvis_prefs")

data class JarvisSettings(
    val voiceReplyEnabled: Boolean = true,
    val acousticFocusGuard: Boolean = true,
    val hudGridVisible: Boolean = true,
    val userCallsign: String = "Sir"
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val VOICE_REPLY = booleanPreferencesKey("voice_reply_enabled")
        val ACOUSTIC_GUARD = booleanPreferencesKey("acoustic_focus_guard")
        val HUD_GRID = booleanPreferencesKey("hud_grid_visible")
        val CALLSIGN = stringPreferencesKey("user_callsign")
    }

    val settings: Flow<JarvisSettings> = context.applicationContext.jarvisPrefsDataStore.data.map { prefs ->
        JarvisSettings(
            voiceReplyEnabled = prefs[Keys.VOICE_REPLY] ?: true,
            acousticFocusGuard = prefs[Keys.ACOUSTIC_GUARD] ?: true,
            hudGridVisible = prefs[Keys.HUD_GRID] ?: true,
            userCallsign = prefs[Keys.CALLSIGN]?.takeIf { it.isNotBlank() } ?: "Sir"
        )
    }

    suspend fun setVoiceReplyEnabled(enabled: Boolean) {
        context.applicationContext.jarvisPrefsDataStore.edit { it[Keys.VOICE_REPLY] = enabled }
    }

    suspend fun setAcousticFocusGuard(enabled: Boolean) {
        context.applicationContext.jarvisPrefsDataStore.edit { it[Keys.ACOUSTIC_GUARD] = enabled }
    }

    suspend fun setHudGridVisible(visible: Boolean) {
        context.applicationContext.jarvisPrefsDataStore.edit { it[Keys.HUD_GRID] = visible }
    }

    suspend fun setUserCallsign(callsign: String) {
        val clean = callsign.trim().take(24).ifEmpty { "Sir" }
        context.applicationContext.jarvisPrefsDataStore.edit { it[Keys.CALLSIGN] = clean }
    }
}
