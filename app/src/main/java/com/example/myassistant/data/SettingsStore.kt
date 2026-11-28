package com.example.myassistant.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.myassistant.core.AssistantMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** User settings persisted with DataStore (T-029). Values survive an app restart. */
class SettingsStore(private val context: Context) {

    val mode: Flow<AssistantMode> = context.settingsDataStore.data.map { prefs ->
        runCatching { AssistantMode.valueOf(prefs[MODE] ?: AssistantMode.ONLINE.name) }
            .getOrDefault(AssistantMode.ONLINE)
    }
    val homeCity: Flow<String> = context.settingsDataStore.data.map { it[HOME_CITY] ?: "" }
    val speechRate: Flow<Float> = context.settingsDataStore.data.map { it[SPEECH_RATE] ?: 1.0f }
    val ttsVoice: Flow<String> = context.settingsDataStore.data.map { it[TTS_VOICE] ?: "" }
    val geminiEnabled: Flow<Boolean> = context.settingsDataStore.data.map { it[GEMINI_ENABLED] ?: true }

    suspend fun setMode(mode: AssistantMode) = edit { it[MODE] = mode.name }
    suspend fun setHomeCity(city: String) = edit { it[HOME_CITY] = city }
    suspend fun setSpeechRate(rate: Float) = edit { it[SPEECH_RATE] = rate }
    suspend fun setTtsVoice(voice: String) = edit { it[TTS_VOICE] = voice }
    suspend fun setGeminiEnabled(enabled: Boolean) = edit { it[GEMINI_ENABLED] = enabled }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }

    companion object {
        private val MODE = stringPreferencesKey("mode")
        private val HOME_CITY = stringPreferencesKey("home_city")
        private val SPEECH_RATE = floatPreferencesKey("speech_rate")
        private val TTS_VOICE = stringPreferencesKey("tts_voice")
        private val GEMINI_ENABLED = booleanPreferencesKey("gemini_enabled")
    }
}
