package com.example.myassistant.service

import android.content.Intent
import android.os.Bundle
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.AsrMode
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * System RecognitionService required by Android's Default Digital Assistant role.
 * Routes all system recognition requests through the single shared [com.example.myassistant.voice.UnifiedSpeechEngine]
 * instead of spawning a duplicate [SpeechRecognizer] instance.
 */
class AssistantRecognitionService : RecognitionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null
    private var readyForActiveTurn = false

    override fun onStartListening(intent: Intent, listener: Callback) {
        if (activeJob?.isActive == true) {
            runCatching { listener.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY) }
            return
        }
        val engine = (application as MyAssistantApp).container.stt
        val lang = intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)?.takeIf { it.isNotBlank() } ?: "auto"
        val preferOffline = intent.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        val wantsPartials = intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)

        readyForActiveTurn = false
        val requestedAt = SystemClock.elapsedRealtime()
        activeJob = scope.launch {
            try {
                val turn = engine.listenWithConfig(
                    request = SpeechRequest(
                        mode = AsrMode.CODEMIX,
                        languageCode = lang,
                        preferOffline = preferOffline,
                    ),
                    onMicReady = {
                        readyForActiveTurn = true
                        Log.i("AssistantRecognition", "mic_ready_ms=" + (SystemClock.elapsedRealtime() - requestedAt) + " tier=" + engine.activeTier.value)
                        runCatching { listener.readyForSpeech(Bundle()) }
                    },
                    onPartial = { partial ->
                        if (readyForActiveTurn && wantsPartials && partial.isNotBlank()) {
                            val b = Bundle().apply {
                                putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(partial))
                            }
                            runCatching { listener.partialResults(b) }
                        }
                    },
                    onRmsChanged = { level ->
                        if (readyForActiveTurn) runCatching { listener.rmsChanged(level * 12f - 2f) }
                    },
                )
                when (val res = turn.sttResult) {
                    is SttResult.Text -> {
                        val b = Bundle().apply {
                            putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(res.text))
                        }
                        runCatching { listener.results(b) }
                    }
                    is SttResult.Failure -> {
                        val code = when (res.reason) {
                            SttFailure.NO_PERMISSION -> SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                            SttFailure.NO_MATCH -> SpeechRecognizer.ERROR_NO_MATCH
                            SttFailure.TIMEOUT -> SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                            SttFailure.BUSY -> SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                            SttFailure.NETWORK -> SpeechRecognizer.ERROR_NETWORK
                            SttFailure.UNAVAILABLE -> SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                            SttFailure.OTHER -> SpeechRecognizer.ERROR_CLIENT
                        }
                        runCatching { listener.error(code) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: RemoteException) {
                // Caller disconnected.
            } catch (_: RuntimeException) {
                runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
            }
        }
    }

    override fun onStopListening(listener: Callback) {
        if (activeJob?.isActive != true) return
        if (readyForActiveTurn) {
            (application as? MyAssistantApp)?.container?.stt?.finishListening()
        } else {
            // Before ready we may still be queued behind a different mic owner.
            activeJob?.cancel()
            runCatching { listener.error(SpeechRecognizer.ERROR_NO_MATCH) }
        }
    }

    override fun onCancel(listener: Callback) {
        activeJob?.cancel()
    }

    override fun onDestroy() {
        activeJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}
