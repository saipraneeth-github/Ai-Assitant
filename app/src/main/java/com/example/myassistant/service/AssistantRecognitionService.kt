package com.example.myassistant.service

import android.content.Intent
import android.os.Bundle
import android.os.RemoteException
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The assistant role requires a recognition service. Delegate to Android's on-device engine. */
class AssistantRecognitionService : RecognitionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: Job? = null
    private var active: SpeechRecognizer? = null

    override fun onStartListening(intent: Intent, listener: Callback) {
        if (session?.isCompleted == false) {
            runCatching { listener.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY) }
            return
        }
        session = scope.launch {
            VoiceForegroundService.withMicrophone { recognize(intent, listener) }
        }
    }

    private suspend fun recognize(intent: Intent, listener: Callback) {
        val finished = CompletableDeferred<() -> Unit>()
        fun deliver(block: () -> Unit) {
            if (finished.isCompleted) return
            try { block() } catch (_: RemoteException) { finished.complete {} }
        }
        val engine = runCatching { VoiceForegroundService.newOfflineRecognizer(this) }.getOrNull()
        if (engine == null) {
            deliver { listener.error(SpeechRecognizer.ERROR_CLIENT) }
            return
        }
        active = engine
        val terminal: () -> Unit = try {
            engine.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = deliver { listener.readyForSpeech(params ?: Bundle()) }
                override fun onBeginningOfSpeech() = deliver { listener.beginningOfSpeech() }
                override fun onRmsChanged(value: Float) = deliver { listener.rmsChanged(value) }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = deliver { listener.endOfSpeech() }
                override fun onPartialResults(results: Bundle?) = deliver { listener.partialResults(results ?: Bundle()) }
                override fun onResults(results: Bundle?) {
                    finished.complete { listener.results(results ?: Bundle()) }
                }
                override fun onError(error: Int) {
                    finished.complete { listener.error(error) }
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            engine.startListening(Intent(intent).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
            withTimeoutOrNull(15_000) { finished.await() } ?: { listener.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            { listener.error(SpeechRecognizer.ERROR_CLIENT) }
        } finally {
            active = null
            runCatching { engine.destroy() }
        }
        try { terminal() } catch (_: RemoteException) { }
    }

    override fun onStopListening(listener: Callback) {
        val engine = active
        if (engine != null) {
            runCatching { engine.stopListening() }
        } else {
            session?.cancel()
            runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
        }
    }
    override fun onCancel(listener: Callback) { session?.cancel() }
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
