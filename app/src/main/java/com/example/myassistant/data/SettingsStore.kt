package com.example.myassistant.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.llm.BackendPreferences
import com.example.myassistant.llm.GpuGuard
import com.example.myassistant.llm.restoredBackend
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** An unavailable settings file must not turn network features back on. */
internal fun <T> Flow<Preferences>.readPrivacySetting(onIoFailure: T, read: (Preferences) -> T): Flow<T> =
    map(read).catch { error -> if (error is IOException) emit(onIoFailure) else throw error }

/** User settings persisted with DataStore (T-029). Values survive an app restart. */
class SettingsStore(private val context: Context) {

    private val safeData: Flow<Preferences> = context.settingsDataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }

    // Read the real store: an I/O error must never look like a missing GPU safety marker.
    internal val previewBackend by lazy {
        BackendPreferences(
            read = {
                val values = context.settingsDataStore.data.first()
                restoredBackend(values[REMEMBERED_BACKEND], values[GPU_STARTUP])
            },
            writePreference = { selected ->
                edit { prefs ->
                    if (selected == null) prefs.remove(REMEMBERED_BACKEND)
                    else prefs[REMEMBERED_BACKEND] = selected.name
                }
            },
            writeGuard = { guard ->
                edit { prefs ->
                    if (guard == GpuGuard.CLEAR) prefs.remove(GPU_STARTUP)
                    else prefs[GPU_STARTUP] = guard.name
                }
            },
        )
    }

    suspend fun commandCorrections(): Map<String, String> =
        decodeCorrections(safeData.first()[CORRECTIONS])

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

    private fun decodeCorrections(encoded: String?): Map<String, String> = runCatching {
        val json = org.json.JSONObject(encoded ?: "{}")
        json.keys().asSequence().associateWith { json.optString(it) }.filterValues { it.isNotEmpty() }
    }.getOrDefault(emptyMap())

    val defaultAssistantName = if (context.packageName == "com.example.myassistant.englishqa") {
        "Jarvis Preview"
    } else DEFAULT_ASSISTANT_NAME

    val assistantName: Flow<String> = safeData
        .map { it[ASSISTANT_NAME]?.trim()?.takeIf { n -> n.isNotEmpty() } ?: defaultAssistantName }

    val userDisplayName: Flow<String> = safeData
        .map { it[USER_DISPLAY_NAME]?.trim().orEmpty() }

    val internetLookups: Flow<InternetLookups> = context.settingsDataStore.data
        .readPrivacySetting(InternetLookups.OFF) { InternetLookups.restore(it[INTERNET_LOOKUPS], it[MODE]) }

    val homeCity: Flow<String> = safeData.map { it[HOME_CITY] ?: "" }

    val speechPreferences: Flow<SpeechPreferences> = safeData
        .map {
            SpeechPreferences(
                languageTag = it[SPEECH_LANGUAGE].orEmpty(),
                voiceId = it[TTS_VOICE].orEmpty(),
                stitchDictation = it[STITCH_DICTATION] ?: false,
                localVoicePreview = it[LOCAL_VOICE_PREVIEW] ?: false,
                rate = it[SPEECH_RATE] ?: 1f,
            ).normalized()
        }
    val speechRate: Flow<Float> = speechPreferences.map { it.rate }
    val ttsVoice: Flow<String> = speechPreferences.map { it.voiceId }
    val geminiEnabled: Flow<Boolean> = context.settingsDataStore.data
        .readPrivacySetting(false) { it[GEMINI_ENABLED] ?: true }

    /** Opt-in toggle to keep the local LLM resident in RAM across idle periods. Default false. */
    val unlockModelRam: Flow<Boolean> = safeData.map { it[UNLOCK_MODEL_RAM] ?: false }

    /** Keeps Voice Chat listening for follow-up turns after each spoken reply. Default true. */
    val continuousVoiceChat: Flow<Boolean> = safeData.map { it[CONTINUOUS_VOICE_CHAT] ?: true }
    val showQuickActions: Flow<Boolean> = safeData.map { it[SHOW_QUICK_ACTIONS] ?: true }
    val digestCalendar: Flow<Boolean> = safeData.map { it[DIGEST_CALENDAR] ?: false }
    suspend fun setDigestCalendar(enabled: Boolean) = edit { it[DIGEST_CALENDAR] = enabled }
    val dailyDigestEnabled: Flow<Boolean> = safeData.map { it[DAILY_DIGEST_ENABLED] ?: false }

    /** Preferred music app for playback/search when no player is named (T-071). Empty = chooser. */
    val preferredMusicApp: Flow<String> = safeData.map { it[PREFERRED_MUSIC_APP] ?: "" }

    /** Global LLM idle-unload timeout in ms (D11). Default 10 minutes. */
    val idleTimeoutMs: Flow<Long> = safeData.map { it[IDLE_TIMEOUT_MS] ?: DEFAULT_IDLE_TIMEOUT_MS }

    suspend fun setAssistantName(name: String) {
        val clean = name.trim().take(32)
        edit { it[ASSISTANT_NAME] = clean.ifEmpty { defaultAssistantName } }
    }

    suspend fun setUserDisplayName(name: String) {
        edit { it[USER_DISPLAY_NAME] = name.trim().take(32) }
    }

    suspend fun setInternetLookups(setting: InternetLookups) = edit { it[INTERNET_LOOKUPS] = setting.name }
    suspend fun setHomeCity(city: String) = edit { it[HOME_CITY] = city }
    suspend fun setSpeechRate(rate: Float) = edit { it[SPEECH_RATE] = rate }
    suspend fun setTtsVoice(voice: String) = edit { it[TTS_VOICE] = voice }
    internal suspend fun preferBundledEnglishIfUnset() {
        edit { prefs ->
            val language = SpeechPreferences(languageTag = prefs[SPEECH_LANGUAGE].orEmpty()).locale().language
            if (language == "en" && prefs[LOCAL_VOICE_PREVIEW] == null && prefs[STITCH_DICTATION] != true) {
                prefs[LOCAL_VOICE_PREVIEW] = true
            }
        }
    }

    suspend fun setSpeechPreferences(preferences: SpeechPreferences) {
        val saved = preferences.normalized()
        edit {
            it[SPEECH_LANGUAGE] = saved.languageTag
            it[TTS_VOICE] = saved.voiceId
            it[SPEECH_RATE] = saved.rate
            it[STITCH_DICTATION] = saved.stitchDictation
            it[LOCAL_VOICE_PREVIEW] = saved.localVoicePreview
        }
    }
    suspend fun setGeminiEnabled(enabled: Boolean) = edit { it[GEMINI_ENABLED] = enabled }
    suspend fun setUnlockModelRam(unlocked: Boolean) = edit { it[UNLOCK_MODEL_RAM] = unlocked }
    suspend fun setContinuousVoiceChat(enabled: Boolean) = edit { it[CONTINUOUS_VOICE_CHAT] = enabled }
    suspend fun setShowQuickActions(enabled: Boolean) = edit { it[SHOW_QUICK_ACTIONS] = enabled }
    suspend fun setDailyDigestEnabled(enabled: Boolean) = edit { it[DAILY_DIGEST_ENABLED] = enabled }
    suspend fun setPreferredMusicApp(app: String) = edit { it[PREFERRED_MUSIC_APP] = app.trim().take(60) }
    suspend fun setIdleTimeoutMs(ms: Long) = edit { it[IDLE_TIMEOUT_MS] = ms }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }

    companion object {
        const val DEFAULT_ASSISTANT_NAME = "MyAssistant"

        /** 10 minutes (D11 global idle timeout). */
        const val DEFAULT_IDLE_TIMEOUT_MS = 10L * 60 * 1000

        private val REMEMBERED_BACKEND = stringPreferencesKey("preview_remembered_text_backend")
        private val GPU_STARTUP = stringPreferencesKey("preview_gpu_startup_guard")
        private val ASSISTANT_NAME = stringPreferencesKey("assistant_name")
        private val USER_DISPLAY_NAME = stringPreferencesKey("user_display_name")
        private val MODE = stringPreferencesKey("mode")
        private val INTERNET_LOOKUPS = stringPreferencesKey("internet_lookups")
        private val HOME_CITY = stringPreferencesKey("home_city")
        private val CORRECTIONS = stringPreferencesKey("command_corrections")
        private val STITCH_DICTATION = booleanPreferencesKey("stitch_dictation")
        private val LOCAL_VOICE_PREVIEW = booleanPreferencesKey("local_voice_preview")
        private val SPEECH_RATE = floatPreferencesKey("speech_rate")
        private val SPEECH_LANGUAGE = stringPreferencesKey("speech_language")
        private val TTS_VOICE = stringPreferencesKey("tts_voice")
        private val GEMINI_ENABLED = booleanPreferencesKey("gemini_enabled")
        private val PREFERRED_MUSIC_APP = stringPreferencesKey("preferred_music_app")
        private val IDLE_TIMEOUT_MS = longPreferencesKey("llm_idle_timeout_ms")
        private val UNLOCK_MODEL_RAM = booleanPreferencesKey("unlock_model_ram")
        private val CONTINUOUS_VOICE_CHAT = booleanPreferencesKey("continuous_voice_chat")
        private val SHOW_QUICK_ACTIONS = booleanPreferencesKey("show_quick_actions")
        private val DIGEST_CALENDAR = booleanPreferencesKey("digest_calendar")
        private val DAILY_DIGEST_ENABLED = booleanPreferencesKey("daily_digest_enabled")
    }
}
