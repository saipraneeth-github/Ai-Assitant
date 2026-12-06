package com.example.myassistant.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.SpeechPreferences
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** User settings persisted with DataStore (T-029). Values survive an app restart. */
class SettingsStore(private val context: Context) {

    suspend fun commandCorrections(): Map<String, String> =
        decodeCorrections(context.settingsDataStore.data.first()[CORRECTIONS])

    suspend fun updateCorrection(phrase: String, command: String?): Boolean {
        var changed = false
        edit { preferences ->
            val entries = decodeCorrections(preferences[CORRECTIONS]).toMutableMap()
            changed = when {
                command == null -> entries.remove(phrase) != null
                phrase in entries || entries.size < 64 -> { entries[phrase] = command; true }
                else -> false
            }
            if (changed) preferences[CORRECTIONS] = org.json.JSONObject(entries).toString()
        }
        return changed
    }

    private fun decodeCorrections(encoded: String?): Map<String, String> {
        val json = org.json.JSONObject(encoded ?: "{}")
        return json.keys().asSequence().associateWith { json.getString(it) }
    }

    val assistantName: Flow<String> = context.settingsDataStore.data
        .map { it[ASSISTANT_NAME]?.trim()?.takeIf { n -> n.isNotEmpty() } ?: DEFAULT_ASSISTANT_NAME }
        .catch { error -> if (error is IOException) emit(DEFAULT_ASSISTANT_NAME) else throw error }

    val internetLookups: Flow<InternetLookups> = context.settingsDataStore.data
        .map { InternetLookups.restore(it[INTERNET_LOOKUPS], it[MODE]) }
        .catch { error -> if (error is IOException) emit(InternetLookups.AUTO) else throw error }

    val homeCity: Flow<String> = context.settingsDataStore.data.map { it[HOME_CITY] ?: "" }

    val speechPreferences: Flow<SpeechPreferences> = context.settingsDataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }
        .map {
            SpeechPreferences(
                languageTag = it[SPEECH_LANGUAGE].orEmpty(),
                voiceId = it[TTS_VOICE].orEmpty(),
                stitchDictation = it[STITCH_DICTATION] ?: false,
                rate = it[SPEECH_RATE] ?: 1f,
            ).normalized()
        }
    val speechRate: Flow<Float> = speechPreferences.map { it.rate }
    val ttsVoice: Flow<String> = speechPreferences.map { it.voiceId }
    val geminiEnabled: Flow<Boolean> = context.settingsDataStore.data.map { it[GEMINI_ENABLED] ?: true }

    /** Keeps the local LLM loaded in RAM without idle or Android trim-memory eviction. Default true. */
    val unlockModelRam: Flow<Boolean> = context.settingsDataStore.data.map { it[UNLOCK_MODEL_RAM] ?: true }

    /** Keeps Voice Chat listening for follow-up turns after each spoken reply. Default true. */
    val continuousVoiceChat: Flow<Boolean> = context.settingsDataStore.data.map { it[CONTINUOUS_VOICE_CHAT] ?: true }

    /** Preferred music app for playback/search when no player is named (T-071). Empty = chooser. */
    val preferredMusicApp: Flow<String> = context.settingsDataStore.data.map { it[PREFERRED_MUSIC_APP] ?: "" }

    /** Global LLM idle-unload timeout in ms (D11). Default 10 minutes. */
    val idleTimeoutMs: Flow<Long> = context.settingsDataStore.data.map { it[IDLE_TIMEOUT_MS] ?: DEFAULT_IDLE_TIMEOUT_MS }

    suspend fun setAssistantName(name: String) {
        val clean = name.trim().take(32)
        edit { it[ASSISTANT_NAME] = clean.ifEmpty { DEFAULT_ASSISTANT_NAME } }
    }

    suspend fun setInternetLookups(setting: InternetLookups) = edit { it[INTERNET_LOOKUPS] = setting.name }
    suspend fun setHomeCity(city: String) = edit { it[HOME_CITY] = city }
    suspend fun setSpeechRate(rate: Float) = edit { it[SPEECH_RATE] = rate }
    suspend fun setTtsVoice(voice: String) = edit { it[TTS_VOICE] = voice }
    suspend fun setSpeechPreferences(preferences: SpeechPreferences) {
        val saved = preferences.normalized()
        edit {
            it[SPEECH_LANGUAGE] = saved.languageTag
            it[TTS_VOICE] = saved.voiceId
            it[SPEECH_RATE] = saved.rate
            it[STITCH_DICTATION] = saved.stitchDictation
        }
    }
    suspend fun setGeminiEnabled(enabled: Boolean) = edit { it[GEMINI_ENABLED] = enabled }
    suspend fun setUnlockModelRam(unlocked: Boolean) = edit { it[UNLOCK_MODEL_RAM] = unlocked }
    suspend fun setContinuousVoiceChat(enabled: Boolean) = edit { it[CONTINUOUS_VOICE_CHAT] = enabled }
    suspend fun setPreferredMusicApp(app: String) = edit { it[PREFERRED_MUSIC_APP] = app.trim().take(60) }
    suspend fun setIdleTimeoutMs(ms: Long) = edit { it[IDLE_TIMEOUT_MS] = ms }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }

    companion object {
        const val DEFAULT_ASSISTANT_NAME = "MyAssistant"

        /** 10 minutes (D11 global idle timeout). */
        const val DEFAULT_IDLE_TIMEOUT_MS = 10L * 60 * 1000

        private val ASSISTANT_NAME = stringPreferencesKey("assistant_name")
        private val MODE = stringPreferencesKey("mode")
        private val INTERNET_LOOKUPS = stringPreferencesKey("internet_lookups")
        private val HOME_CITY = stringPreferencesKey("home_city")
        private val CORRECTIONS = stringPreferencesKey("command_corrections")
        private val STITCH_DICTATION = booleanPreferencesKey("stitch_dictation")
        private val SPEECH_RATE = floatPreferencesKey("speech_rate")
        private val SPEECH_LANGUAGE = stringPreferencesKey("speech_language")
        private val TTS_VOICE = stringPreferencesKey("tts_voice")
        private val GEMINI_ENABLED = booleanPreferencesKey("gemini_enabled")
        private val PREFERRED_MUSIC_APP = stringPreferencesKey("preferred_music_app")
        private val IDLE_TIMEOUT_MS = longPreferencesKey("llm_idle_timeout_ms")
        private val UNLOCK_MODEL_RAM = booleanPreferencesKey("unlock_model_ram")
        private val CONTINUOUS_VOICE_CHAT = booleanPreferencesKey("continuous_voice_chat")
    }
}
