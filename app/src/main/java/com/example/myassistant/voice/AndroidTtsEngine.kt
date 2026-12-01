package com.example.myassistant.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.core.TtsEngine
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Serializes playback and waits for the callback for the specific utterance being spoken. */
class AndroidTtsEngine(
    private val context: Context,
    private val speechPreferences: suspend () -> SpeechPreferences = { SpeechPreferences() },
) : TtsEngine {

    data class OfflineVoice(val id: String, val locale: Locale)
    private data class Configuration(val locale: Locale, val voiceId: String, val rate: Float)

    private val mutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var configured: Configuration? = null
    private var utteranceCounter = 0L

    private class Playback(val id: String) {
        val finished = CompletableDeferred<Boolean>()
        var stopRequested = false // Only read and written on the main thread.
    }

    @Volatile
    private var playback: Playback? = null

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) {
            val current = playback?.takeIf { it.id == utteranceId } ?: return
            val completedAt = SystemClock.elapsedRealtime()
            if (current.finished.complete(true)) {
                Log.d(TAG, "utterance=$utteranceId completedAtMs=$completedAt")
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = fail(utteranceId)
        override fun onError(utteranceId: String?, errorCode: Int) = fail(utteranceId)
        override fun onStop(utteranceId: String?, interrupted: Boolean) = fail(utteranceId)

        private fun fail(utteranceId: String?) {
            playback?.takeIf { it.id == utteranceId }?.finished?.complete(false)
        }
    }

    override suspend fun speak(text: String) {
        val preferences = speechPreferences().normalized()
        speakWith(text, Configuration(preferences.locale(), preferences.voiceId, preferences.rate))
    }

    /** Interpreter playback (T-079): speaks in an explicit locale with any installed offline voice. */
    suspend fun speakIn(text: String, locale: Locale) {
        val preferences = speechPreferences().normalized()
        speakWith(text, Configuration(locale, voiceId = "", rate = preferences.rate))
    }

    private suspend fun speakWith(text: String, configuration: Configuration) {
        if (text.isBlank()) return
        withContext(Dispatchers.Main.immediate) {
            mutex.withLock {
                val engine = ensureReady() ?: return@withLock
                if (!configurePlayback(engine, configuration)) return@withLock
                for (chunk in chunkText(text)) {
                    if (!speakChunk(engine, chunk, configuration.rate)) {
                        configured = null
                        break
                    }
                }
            }
        }
    }

    suspend fun offlineVoices(locale: Locale): List<OfflineVoice> = withContext(Dispatchers.Main.immediate) {
        mutex.withLock {
            val engine = ensureReady() ?: return@withLock emptyList()
            configured = null
            runCatching { installedVoices(engine, locale).map { OfflineVoice(it.name, it.locale) } }.getOrDefault(emptyList())
        }
    }

    override fun stop() {
        val current = playback ?: return
        val stopCurrent = Runnable {
            if (playback === current) {
                current.stopRequested = true
                current.finished.complete(false)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) stopCurrent.run()
        else mainHandler.post(stopCurrent)
    }

    private suspend fun ensureReady(): TextToSpeech? {
        tts?.let { return it }
        val initialized = CompletableDeferred<Int>()
        val candidate = runCatching {
            TextToSpeech(context.applicationContext) { initialized.complete(it) }
        }.getOrNull() ?: return null
        try {
            val status = withTimeoutOrNull(5_000) { initialized.await() }
            if (status != TextToSpeech.SUCCESS) {
                Log.w(TAG, "TTS init failed or timed out")
                return null
            }
            if (candidate.setOnUtteranceProgressListener(progressListener) != TextToSpeech.SUCCESS) return null
            tts = candidate
            return candidate
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Log.w(TAG, "TTS setup failed (" + e.javaClass.simpleName + ")")
            return null
        } finally {
            if (tts !== candidate) runCatching { candidate.shutdown() }
        }
    }

    private fun configurePlayback(engine: TextToSpeech, configuration: Configuration): Boolean {
        if (configured == configuration) return true
        configured = null
        return try {
            val voices = installedVoices(engine, configuration.locale)
            val ordered = voices.sortedBy { it.name != configuration.voiceId }
            val selected = ordered.firstOrNull { engine.setVoice(it) == TextToSpeech.SUCCESS } ?: run {
                if (engine.setLanguage(configuration.locale) >= TextToSpeech.LANG_AVAILABLE) {
                    engine.voice?.takeIf { isOfflineVoice(it, configuration.locale) }
                } else null
            }
            if (selected == null) {
                Log.w(TAG, "No usable installed offline TTS voice")
                false
            } else if (engine.setSpeechRate(configuration.rate) != TextToSpeech.SUCCESS) {
                Log.w(TAG, "TTS rejected the configured speech rate")
                engine.setSpeechRate(1f) == TextToSpeech.SUCCESS
            } else {
                if (configuration.voiceId.isEmpty() || selected.name == configuration.voiceId) {
                    configured = configuration
                }
                true
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "TTS configuration failed (" + e.javaClass.simpleName + ")")
            false
        }
    }

    private fun installedVoices(engine: TextToSpeech, locale: Locale): List<Voice> {
        val defaultVoice = engine.defaultVoice
        val offline = engine.voices.orEmpty().filter { isOfflineVoice(it, locale) }
        return offline.sortedWith(
            compareBy<Voice> { it.locale.country != locale.country }.thenBy { it != defaultVoice }.thenBy { it.name },
        )
    }

    private fun isOfflineVoice(voice: Voice, locale: Locale): Boolean =
        voice.locale.language == locale.language && !voice.isNetworkConnectionRequired &&
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features

    private suspend fun speakChunk(engine: TextToSpeech, text: String, rate: Float): Boolean {
        val current = Playback("utt_" + utteranceCounter++)
        playback = current
        var finished = false
        try {
            val result = runCatching { engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, current.id) }
                .getOrDefault(TextToSpeech.ERROR)
            if (result != TextToSpeech.SUCCESS) return false
            val timeoutMs = maxOf(20_000L, 5_000L + (text.length * 110L / minOf(rate, 1f)).toLong())
            val callback = withTimeoutOrNull(timeoutMs) { current.finished.await() }
            if (callback == null) Log.w(TAG, "utterance=" + current.id + " timed out")
            finished = callback == true && !current.stopRequested
            return finished
        } finally {
            playback = null
            if (!finished) runCatching { engine.stop() }
        }
    }

    /** Greedily packs sentences into chunks no longer than the engine's max input length. */
    private fun chunkText(text: String): List<String> {
        val max = runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(4000).coerceAtLeast(1000)
        if (text.length <= max) return listOf(text)

        val sentences = text.split(Regex("(?<=[.!?])\\s+"))
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (sentence in sentences) {
            if (sentence.length > max) {
                if (current.isNotEmpty()) {
                    chunks.add(current.toString())
                    current.clear()
                }
                var start = 0
                while (start < sentence.length) {
                    val end = minOf(start + max, sentence.length)
                    chunks.add(sentence.substring(start, end))
                    start = end
                }
                continue
            }
            if (current.length + sentence.length + 1 > max && current.isNotEmpty()) {
                chunks.add(current.toString())
                current.clear()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence)
        }
        if (current.isNotEmpty()) chunks.add(current.toString())
        return chunks
    }

    private companion object {
        const val TAG = "AndroidTtsEngine"
    }
}
