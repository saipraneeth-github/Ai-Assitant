package com.example.myassistant.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.myassistant.core.AssistantMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** User settings persisted with DataStore (T-029). Values survive an app restart. */
class SettingsStore(private val context: Context) {

    val mode: Flow<AssistantMode> = context.settingsDataStore.data.map { prefs ->
        runCatching { AssistantMode.valueOf(prefs[MODE] ?: AssistantMode.OFFLINE.name) }
            .getOrDefault(AssistantMode.OFFLINE)
    }
    val homeCity: Flow<String> = context.settingsDataStore.data.map { it[HOME_CITY] ?: "" }
    val speechRate: Flow<Float> = context.settingsDataStore.data.map { it[SPEECH_RATE] ?: 1.0f }
    val ttsVoice: Flow<String> = context.settingsDataStore.data.map { it[TTS_VOICE] ?: "" }
    val geminiEnabled: Flow<Boolean> = context.settingsDataStore.data.map { it[GEMINI_ENABLED] ?: true }

    /** Global LLM idle-unload timeout in ms (D11). Default 10 minutes. */
    val idleTimeoutMs: Flow<Long> = context.settingsDataStore.data.map { it[IDLE_TIMEOUT_MS] ?: DEFAULT_IDLE_TIMEOUT_MS }

    suspend fun setMode(mode: AssistantMode) = edit { it[MODE] = mode.name }
    suspend fun setHomeCity(city: String) = edit { it[HOME_CITY] = city }
    suspend fun setSpeechRate(rate: Float) = edit { it[SPEECH_RATE] = rate }
    suspend fun setTtsVoice(voice: String) = edit { it[TTS_VOICE] = voice }
    suspend fun setGeminiEnabled(enabled: Boolean) = edit { it[GEMINI_ENABLED] = enabled }
    suspend fun setIdleTimeoutMs(ms: Long) = edit { it[IDLE_TIMEOUT_MS] = ms }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }

    companion object {
        /** 10 minutes (D11 global idle timeout). */
        const val DEFAULT_IDLE_TIMEOUT_MS = 10L * 60 * 1000

        private val MODE = stringPreferencesKey("mode")
        private val HOME_CITY = stringPreferencesKey("home_city")
        private val SPEECH_RATE = floatPreferencesKey("speech_rate")
        private val TTS_VOICE = stringPreferencesKey("tts_voice")
        private val GEMINI_ENABLED = booleanPreferencesKey("gemini_enabled")
        private val IDLE_TIMEOUT_MS = longPreferencesKey("llm_idle_timeout_ms")
    }
}
