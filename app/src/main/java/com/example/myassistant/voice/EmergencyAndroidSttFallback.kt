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
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

/**
 * Tier-3 Emergency Fallback ONLY: single-instance Android [SpeechRecognizer] used ONLY when
 * Tier 1 (Sarvam Saaras V4) is unavailable/offline AND Tier 2 (Offline ONNX ASR) has no model
 * installed for the requested language.
 *
 * Caller MUST invoke this inside [AudioCaptureManager.withExclusiveAudioRelease] so [AudioRecord]
 * is 100% stopped and released before Android's recognizer touches the microphone.
 */
class EmergencyAndroidSttFallback(
    private val context: Context,
    private val isOnline: () -> Boolean = { false },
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
        allowOnline: Boolean = true,
    ): SttResult = withContext(Dispatchers.Main.immediate) {
        val stitchSpeech = !confirmation && allowOnline && isOnline()
        val session = SpeechSession(stitch = stitchSpeech) { confirm ->
            recognize(confirm, locale, keyterms, allowOnline = false, allowNetworkFallback = allowOnline)
        }
        activeSession.set(session)
        try {
            val primary = session.listen(confirmation, onPartial, onRmsChanged)
            if (primary is SttResult.Failure &&
                (primary.reason == SttFailure.UNAVAILABLE || primary.reason == SttFailure.NETWORK)
            ) {
                if (allowOnline && isOnline() && SpeechRecognizer.isRecognitionAvailable(context)) {
                    val onlineSession = SpeechSession(stitch = !confirmation) { confirm ->
                        recognize(confirm, locale, keyterms, allowOnline = true, allowNetworkFallback = true)
                    }
                    onPartial("")
                    activeSession.set(onlineSession)
                    val onlineRes = onlineSession.listen(confirmation, onPartial, onRmsChanged)
                    if (onlineRes is SttResult.Text) return@withContext onlineRes
                }
                val enFallback = offlineEnglishFallback(locale)
                if (enFallback != null) {
                    val retrySession = SpeechSession(stitch = stitchSpeech) { confirm ->
                        recognize(confirm, enFallback, keyterms, allowOnline = false, allowNetworkFallback = allowOnline)
                    }
                    onPartial("")
                    activeSession.set(retrySession)
                    return@withContext retrySession.listen(confirmation, onPartial, onRmsChanged)
                }
            }
            primary
        } finally {
            activeSession.set(null)
        }
    }

    @SuppressLint("MissingPermission")
    private fun recognize(
        confirmation: Boolean,
        locale: Locale,
        keyterms: List<String>,
        allowOnline: Boolean,
        allowNetworkFallback: Boolean = true,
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
            when {
                allowOnline && SpeechRecognizer.isRecognitionAvailable(context) ->
                    SpeechRecognizer.createSpeechRecognizer(context)
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context) ->
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                allowNetworkFallback && isOnline() && SpeechRecognizer.isRecognitionAvailable(context) ->
                    SpeechRecognizer.createSpeechRecognizer(context)
                else -> null
            }
        } catch (_: SecurityException) {
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
            return@callbackFlow
        } catch (e: RuntimeException) {
            Log.w(TAG, "emergency recognizer creation failed (${e.javaClass.simpleName})")
            finish(RecognitionEvent.Error(SttFailure.OTHER, retryable = true))
            return@callbackFlow
        }

        if (rec == null) {
            finish(RecognitionEvent.Error(SttFailure.UNAVAILABLE))
            return@callbackFlow
        }

        var started = false
        var ready = false
        var lastRmsEmitMs = 0L

        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (ready || started) return
                ready = true
                Log.i(TAG, "tier3=ready locale=${locale.toLanguageTag()}")
                trySend(RecognitionEvent.Ready)
            }

            override fun onBeginningOfSpeech() {
                if (!started) {
                    started = true
                    trySend(RecognitionEvent.SpeechStarted)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults.bestTranscript() ?: return
                if (!started) {
                    started = true
                    trySend(RecognitionEvent.SpeechStarted)
                }
                trySend(RecognitionEvent.Partial(text))
            }

            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                Log.i(TAG, "tier3=error code=$error")
                finish(mapError(error))
            }

            override fun onResults(results: Bundle?) {
                val text = results.bestTranscript()
                finish(if (text == null) RecognitionEvent.Error(SttFailure.NO_MATCH) else RecognitionEvent.Final(text))
            }

            override fun onRmsChanged(rmsdB: Float) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastRmsEmitMs < 45L) return
                lastRmsEmitMs = now
                trySend(RecognitionEvent.Rms(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)))
            }

            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

        try {
            rec.setRecognitionListener(listener)
            rec.startListening(buildIntent(confirmation, locale, keyterms, allowOnline))
        } catch (_: SecurityException) {
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
        } catch (e: RuntimeException) {
            Log.w(TAG, "tier3=start_failed (${e.javaClass.simpleName})")
            finish(RecognitionEvent.Error(SttFailure.OTHER, retryable = true))
        }

        awaitClose {
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
    }.buffer(64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private fun buildIntent(confirmation: Boolean, locale: Locale, keyterms: List<String>, allowOnline: Boolean = false) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !allowOnline)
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

    private fun mapError(error: Int): RecognitionEvent.Error = when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> RecognitionEvent.Error(SttFailure.NO_PERMISSION)
        SpeechRecognizer.ERROR_NO_MATCH -> RecognitionEvent.Error(SttFailure.NO_MATCH)
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> RecognitionEvent.Error(SttFailure.TIMEOUT)
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            RecognitionEvent.Error(SttFailure.UNAVAILABLE)
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS ->
            RecognitionEvent.Error(SttFailure.BUSY, retryable = true)
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            RecognitionEvent.Error(SttFailure.NETWORK)
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
        SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_AUDIO ->
            RecognitionEvent.Error(SttFailure.OTHER, retryable = true)
        else -> RecognitionEvent.Error(SttFailure.OTHER)
    }

    companion object {
        private const val TAG = "EmergencyAndroidStt"
    }
}
