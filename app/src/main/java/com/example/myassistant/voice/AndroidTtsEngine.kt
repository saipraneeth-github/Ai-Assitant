package com.example.myassistant.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.myassistant.core.SpeechPreferences
import com.example.myassistant.core.TtsEngine
import com.example.myassistant.service.VoiceForegroundService
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Serializes TTS playback, splits long replies into natural sentence chunks, and awaits `onDone`
 * on every chunk with generous timeouts so long spoken answers are never prematurely cut off.
 */
class AndroidTtsEngine(
    private val context: Context,
    private val speechPreferences: suspend () -> SpeechPreferences = { SpeechPreferences() },
    private val onPlaybackStart: () -> Unit = {},
    private val onPlaybackEnd: suspend () -> Unit = {},
) : TtsEngine {

    data class OfflineVoice(val id: String, val locale: Locale)
    private data class Configuration(
        val locale: Locale,
        val voiceId: String,
        val rate: Float,
        val allowDefaultLocale: Boolean = false,
        val audioUsage: Int = AudioAttributes.USAGE_MEDIA,
    )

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
        speakWith(text, Configuration(preferences.locale(), preferences.voiceId, preferences.rate, allowDefaultLocale = true))
    }

    override suspend fun speakForLive(text: String) {
        val preferences = speechPreferences().normalized()
        speakWith(
            text,
            Configuration(
                preferences.locale(),
                preferences.voiceId,
                preferences.rate,
                allowDefaultLocale = true,
                audioUsage = AudioAttributes.USAGE_VOICE_COMMUNICATION,
            ),
        )
    }

    /** Interpreter playback (T-079): speaks in an explicit locale with any usable installed voice. */
    suspend fun speakIn(text: String, locale: Locale): Boolean {
        val preferences = speechPreferences().normalized()
        return speakWith(text, Configuration(locale, voiceId = "", rate = preferences.rate))
    }

    suspend fun speakReminder(text: String): Boolean {
        val preferences = speechPreferences().normalized()
        return speakWith(text, Configuration(
            preferences.locale(), preferences.voiceId, preferences.rate,
            audioUsage = AudioAttributes.USAGE_ALARM,
        ))
    }

    private suspend fun speakWith(text: String, configuration: Configuration): Boolean {
        if (text.isBlank()) return false
        return VoiceForegroundService.withPlayback {
            mutex.withLock {
                val engine = ensureReady() ?: return@withLock false
                if (!configurePlayback(engine, configuration)) return@withLock false
                val chunks = chunkText(text)
                val audioManager = context.getSystemService(AudioManager::class.java)
                val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(configuration.audioUsage)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener {}
                    .build()
                val focusGranted = runCatching {
                    audioManager?.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                }.getOrDefault(false)
                onPlaybackStart()
                try {
                    for (chunk in chunks) {
                        if (!speakChunk(engine, chunk, configuration.rate)) {
                            configured = null
                            return@withLock false
                        }
                    }
                    true
                } finally {
                    withContext(NonCancellable) {
                        onPlaybackEnd()
                        if (focusGranted) {
                            runCatching { audioManager?.abandonAudioFocusRequest(focusRequest) }
                        }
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
            Log.w(TAG, "TTS setup failed (${e.javaClass.simpleName})")
            return null
        } finally {
            if (tts !== candidate) runCatching { candidate.shutdown() }
        }
    }

    private fun configurePlayback(engine: TextToSpeech, configuration: Configuration): Boolean {
        if (configured == configuration) return true
        configured = null
        return try {
            engine.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(configuration.audioUsage)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
            val voices = installedVoices(engine, configuration.locale)
            val ordered = voices.sortedBy { it.name != configuration.voiceId }
            val defaultLocale = Locale.getDefault()
            val voiceSelected = ordered.any { engine.setVoice(it) == TextToSpeech.SUCCESS } ||
                (configuration.allowDefaultLocale && defaultLocale.language != configuration.locale.language &&
                    installedVoices(engine, defaultLocale).any { engine.setVoice(it) == TextToSpeech.SUCCESS })
            if (!voiceSelected) {
                Log.w(TAG, "No usable TTS voice for locale")
                false
            } else {
                if (engine.setSpeechRate(configuration.rate) != TextToSpeech.SUCCESS) {
                    engine.setSpeechRate(1f)
                }
                configured = configuration
                true
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "TTS configuration failed (${e.javaClass.simpleName})")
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
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty()

    private suspend fun speakChunk(engine: TextToSpeech, text: String, rate: Float): Boolean {
        val current = Playback("utt_${utteranceCounter++}")
        playback = current
        var finished = false
        try {
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            val result = runCatching { engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, current.id) }
                .getOrDefault(TextToSpeech.ERROR)
            if (result != TextToSpeech.SUCCESS) return false
            // Generous per-chunk timeout so slow speech rates or long sentences never clip mid-utterance.
            val timeoutMs = maxOf(30_000L, 8_000L + (text.length * 145L / minOf(rate, 1f)).toLong())
            val callback = withTimeoutOrNull(timeoutMs) { current.finished.await() }
            if (callback == null) Log.w(TAG, "utterance=${current.id} timed out")
            finished = callback == true && !current.stopRequested
            return finished
        } finally {
            playback = null
            if (!finished) runCatching { engine.stop() }
        }
    }

    /** Packs sentences into natural ~500-char chunks (below Android's max speech input limit). */
    private fun chunkText(text: String): List<String> {
        val engineMax = runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(4000).coerceAtLeast(1000)
        val chunkLimit = minOf(engineMax, 550)
        if (text.length <= chunkLimit) return listOf(text)

        val sentences = text.split(Regex("(?<=[.!?।\\n])\\s+")).filter { it.isNotBlank() }
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (sentence in sentences) {
            if (sentence.length > chunkLimit) {
                if (current.isNotEmpty()) {
                    chunks.add(current.toString().trim())
                    current.clear()
                }
                var start = 0
                while (start < sentence.length) {
                    val end = minOf(start + chunkLimit, sentence.length)
                    chunks.add(sentence.substring(start, end).trim())
                    start = end
                }
                continue
            }
            if (current.length + sentence.length + 1 > chunkLimit && current.isNotEmpty()) {
                chunks.add(current.toString().trim())
                current.clear()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence)
        }
        if (current.isNotEmpty()) chunks.add(current.toString().trim())
        return chunks
    }

    private companion object {
        const val TAG = "AndroidTtsEngine"
    }
}
