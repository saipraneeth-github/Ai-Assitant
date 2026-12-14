package com.example.myassistant.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import com.example.myassistant.service.VoiceForegroundService
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

/**
 * Uses Android's on-device [SpeechRecognizer] if no PCM decoder is available before capture.
 *
 * Caller MUST invoke this inside [AudioCaptureManager.withExclusiveAudioRelease] so [AudioRecord]
 * is 100% stopped and released before Android's recognizer touches the microphone.
 */
class EmergencyAndroidSttFallback(
    private val context: Context,
) {

    private val activeSession = AtomicReference<SpeechSession?>()

    fun finishListening() {
        activeSession.get()?.finishNow()
    }

    suspend fun listen(
        locale: Locale,
        confirmation: Boolean,
        keyterms: List<String>,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
        stitchDictation: Boolean = false,
        onMicReady: () -> Unit = {},
    ): SttResult = withContext(Dispatchers.Main.immediate) {
        val stitchSpeech = !confirmation && stitchDictation
        val session = SpeechSession(stitch = stitchSpeech) { confirm ->
            recognize(confirm, locale, keyterms, onMicReady)
        }
        activeSession.set(session)
        try {
            val primary = session.listenAttempt(confirmation, onPartial, onRmsChanged)
            if (primary.needsRegionalFallback()) {
                val enFallback = offlineEnglishFallback(locale)
                if (enFallback != null) {
                    val retrySession = SpeechSession(stitch = stitchSpeech) { confirm ->
                        recognize(confirm, enFallback, keyterms, onMicReady)
                    }
                    onPartial("")
                    activeSession.set(retrySession)
                    return@withContext retrySession.listen(confirmation, onPartial, onRmsChanged)
                }
            }
            primary.result
        } finally {
            activeSession.set(null)
        }
    }

    @SuppressLint("MissingPermission")
    private fun recognize(
        confirmation: Boolean,
        locale: Locale,
        keyterms: List<String>,
        onMicReady: () -> Unit,
    ) = callbackFlow {
        fun finish(event: RecognitionEvent) {
            trySend(event)
            close()
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
            return@callbackFlow
        }

        val rec = try {
            VoiceForegroundService.newOfflineRecognizer(context)
        } catch (e: SecurityException) {
            Log.e(TAG, "tier3 permission denied")
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
            return@callbackFlow
        } catch (e: RuntimeException) {
            Log.e(TAG, "tier3 recognizer creation failed: ${e.javaClass.simpleName}")
            finish(RecognitionEvent.Error(SttFailure.OTHER, retryable = true, setupFailure = true))
            return@callbackFlow
        }

        if (rec == null) {
            finish(RecognitionEvent.Error(SttFailure.UNAVAILABLE, setupFailure = true))
            return@callbackFlow
        }

        val setup = RecognitionSetupGuard()
        var started = false
        var ready = false
        var lastRmsEmitMs = 0L

        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                setup.markCapture()
                if (ready || started) return
                ready = true
                Log.i(TAG, "tier3=ready locale=${locale.toLanguageTag()}")
                if (trySend(RecognitionEvent.Ready).isSuccess) onMicReady()
            }

            override fun onBeginningOfSpeech() {
                setup.markCapture()
                if (!started) {
                    started = true
                    trySend(RecognitionEvent.SpeechStarted)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                setup.markCapture()
                val text = partialResults.bestTranscript() ?: return
                if (!started) {
                    started = true
                    trySend(RecognitionEvent.SpeechStarted)
                }
                trySend(RecognitionEvent.Partial(text))
            }

            override fun onEndOfSpeech() = setup.markCapture()

            override fun onError(error: Int) {
                Log.i(TAG, "tier3=error code=$error")
                finish(setup.error(error))
            }

            override fun onResults(results: Bundle?) {
                val text = results.bestTranscript()
                finish(if (text == null) RecognitionEvent.Error(SttFailure.NO_MATCH) else RecognitionEvent.Final(text))
            }

            override fun onRmsChanged(rmsdB: Float) {
                setup.markCapture()
                val now = SystemClock.elapsedRealtime()
                if (now - lastRmsEmitMs < 45L) return
                lastRmsEmitMs = now
                trySend(RecognitionEvent.Rms(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)))
            }

            override fun onBufferReceived(buffer: ByteArray?) = setup.markCapture()
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

        try {
            rec.setRecognitionListener(listener)
            rec.startListening(buildIntent(confirmation, locale, keyterms))
        } catch (e: SecurityException) {
            Log.e(TAG, "tier3 startListening permission denied")
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
        } catch (e: RuntimeException) {
            Log.e(TAG, "tier3 startListening failed: ${e.javaClass.simpleName}")
            finish(RecognitionEvent.Error(SttFailure.OTHER))
        }

        awaitClose {
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
    }.buffer(64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private fun buildIntent(confirmation: Boolean, locale: Locale, keyterms: List<String>) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, if (confirmation) 2 else 3)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, !confirmation)
            if (Build.VERSION.SDK_INT >= 33) {
                if (!confirmation) {
                    putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
                }
                val bias = if (confirmation) {
                    arrayListOf("yes", "no", "cancel", "confirm")
                } else {
                    ArrayList(keyterms.take(25))
                }
                if (bias.isNotEmpty()) {
                    putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, bias)
                }
            }
        }

    private fun Bundle?.bestTranscript(): String? {
        val candidates = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return null
        val scores = this.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
        if (scores != null && scores.size == candidates.size) {
            var bestText: String? = null
            var bestScore = Float.NEGATIVE_INFINITY
            for (i in candidates.indices) {
                val text = candidates[i]?.trim().orEmpty()
                if (text.isNotEmpty() && scores[i] > bestScore) {
                    bestScore = scores[i]
                    bestText = text
                }
            }
            if (bestText != null) return bestText
        }
        return candidates.firstOrNull { !it.isNullOrBlank() }?.trim()
    }

    companion object {
        private const val TAG = "EmergencyAndroidStt"
    }
}
