package com.example.myassistant.service

import android.content.Intent
import android.os.Bundle
import android.os.RemoteException
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** The assistant role requires a recognition service. Delegate to Android's on-device engine. */
class AssistantRecognitionService : RecognitionService() {
    private var active: SpeechRecognizer? = null

    override fun onStartListening(intent: Intent, listener: Callback) {
        fun deliver(block: () -> Unit) {
            try { block() } catch (_: RemoteException) { release() }
        }
        try {
            if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                deliver { listener.error(SpeechRecognizer.ERROR_CLIENT) }
                return
            }
            val engine = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            active = engine
            engine.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = deliver { listener.readyForSpeech(params ?: Bundle()) }
                override fun onBeginningOfSpeech() = deliver { listener.beginningOfSpeech() }
                override fun onRmsChanged(value: Float) = deliver { listener.rmsChanged(value) }
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = deliver { listener.endOfSpeech() }
                override fun onPartialResults(results: Bundle?) = deliver { listener.partialResults(results ?: Bundle()) }
                override fun onResults(results: Bundle?) {
                    if (active !== engine) return
                    release()
                    deliver { listener.results(results ?: Bundle()) }
                }
                override fun onError(error: Int) {
                    if (active !== engine) return
                    release()
                    deliver { listener.error(error) }
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            engine.startListening(Intent(intent).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        } catch (_: RuntimeException) {
            release()
            deliver { listener.error(SpeechRecognizer.ERROR_CLIENT) }
        }
    }

    override fun onStopListening(listener: Callback) { active?.stopListening() }
    override fun onCancel(listener: Callback) = release()
    override fun onDestroy() { release(); super.onDestroy() }
    private fun release() {
        val engine = active
        active = null
        engine?.destroy()
    }
}
