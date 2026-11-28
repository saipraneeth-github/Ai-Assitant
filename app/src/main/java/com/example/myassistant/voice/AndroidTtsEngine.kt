package com.example.myassistant.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.myassistant.core.TtsEngine
import java.util.Locale
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume

/**
 * Text-to-speech using the platform [TextToSpeech].
 *
 * Verified against developer.android.com (2026-11-28): `speak(CharSequence, queueMode, Bundle, utteranceId)`
 * (API 21), `setOnUtteranceProgressListener` (API 15), `getMaxSpeechInputLength()` (static).
 *
 * `speak()` suspends until the utterance finishes. Long text is split by sentence at the engine's
 * max input length. If TTS is unavailable, `speak()` returns without crashing.
 */
class AndroidTtsEngine(private val context: Context) : TtsEngine {

    private val mutex = Mutex()
    private var tts: TextToSpeech? = null
    private var ready = false
    private var utteranceCounter = 0

    @Volatile
    private var pendingUtterance: Pair<String, CancellableContinuation<Boolean>>? = null

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) = finish(utteranceId, true)
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = finish(utteranceId, false)
        override fun onError(utteranceId: String?, errorCode: Int) = finish(utteranceId, false)

        private fun finish(utteranceId: String?, ok: Boolean) {
            val pending = pendingUtterance ?: return
            if (pending.first == utteranceId) {
                pendingUtterance = null
                if (pending.second.isActive) pending.second.resume(ok)
            }
        }
    }

    override suspend fun speak(text: String) {
        if (text.isBlank()) return
        mutex.withLock {
            val engine = ensureReady() ?: return@withLock
            for (chunk in chunkText(text)) {
                val ok = speakChunk(engine, chunk)
                if (!ok) break
            }
        }
    }

    override fun stop() {
        runCatching { tts?.stop() }
        val pending = pendingUtterance
        pendingUtterance = null
        if (pending != null && pending.second.isActive) pending.second.resume(false)
    }

    /** Lazily initializes the engine and suspends until it is ready. Returns null if unavailable. */
    private suspend fun ensureReady(): TextToSpeech? {
        if (ready) return tts
        return suspendCancellableCoroutine<TextToSpeech?> { cont ->
            val engine = try {
                TextToSpeech(context.applicationContext) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        ready = true
                        // setLanguage returns Int, so Kotlin has no synthetic `language` property.
                        runCatching { tts?.setLanguage(Locale.getDefault()) }
                        tts?.setOnUtteranceProgressListener(progressListener)
                        if (cont.isActive) cont.resume(tts)
                    } else {
                        Log.e(TAG, "TTS init failed with status $status")
                        runCatching { tts?.shutdown() }
                        tts = null
                        ready = false
                        if (cont.isActive) cont.resume(null)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "TTS constructor failed: ${e.javaClass.simpleName}")
                if (cont.isActive) cont.resume(null)
                return@suspendCancellableCoroutine
            }
            tts = engine
            cont.invokeOnCancellation {
                runCatching { engine.shutdown() }
                tts = null
                ready = false
            }
        }
    }

    private suspend fun speakChunk(engine: TextToSpeech, text: String): Boolean =
        suspendCancellableCoroutine<Boolean> { cont ->
            val id = "utt_${utteranceCounter++}"
            pendingUtterance = id to cont
            val result = runCatching { engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) }
                .getOrDefault(TextToSpeech.ERROR)
            if (result != TextToSpeech.SUCCESS) {
                pendingUtterance = null
                if (cont.isActive) cont.resume(false)
            }
            cont.invokeOnCancellation {
                runCatching { engine.stop() }
                pendingUtterance = null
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
