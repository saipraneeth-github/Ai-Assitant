package com.example.myassistant.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Speech-to-text using the platform [SpeechRecognizer].
 *
 * Verified against developer.android.com (2026-11-28):
 *  - `createOnDeviceSpeechRecognizer` / `isOnDeviceRecognitionAvailable` are API **31** (not 33),
 *    so with minSdk 31 no SDK_INT guard is needed — we only check availability.
 *  - All SpeechRecognizer calls must happen on the **main thread**; [listen] wraps them in
 *    `withContext(Dispatchers.Main)` and lifecycle calls are posted to the main looper.
 *
 * Falls back to the default recognizer (which may use the network) and sets [usingCloudRecognizer]
 * so the UI can warn the user.
 */
class AndroidSttEngine(private val context: Context) : SttEngine {

    /** True when the on-device recognizer was unavailable and we fell back to the default one. */
    @Volatile
    var usingCloudRecognizer: Boolean = false
        private set

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var recognizer: SpeechRecognizer? = null

    // RECORD_AUDIO is checked manually below; lint can't see the guard across the lambda boundary.
    @SuppressLint("MissingPermission")
    override suspend fun listen(): SttResult = withContext(Dispatchers.Main) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext SttResult.Failure(SttFailure.NO_PERMISSION)
        }

        suspendCancellableCoroutine<SttResult> { cont ->
            val onDevice = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            usingCloudRecognizer = !onDevice
            val rec = try {
                when {
                    onDevice -> SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                    SpeechRecognizer.isRecognitionAvailable(context) -> SpeechRecognizer.createSpeechRecognizer(context)
                    else -> null
                }
            } catch (e: Exception) {
                Log.e(TAG, "createRecognizer failed: ${e.javaClass.simpleName}")
                null
            }
            if (rec == null) {
                if (cont.isActive) cont.resume(SttResult.Failure(SttFailure.UNAVAILABLE))
                return@suspendCancellableCoroutine
            }
            recognizer = rec

            fun finish(result: SttResult) {
                destroyOnMain(rec)
                if (recognizer === rec) recognizer = null
                if (cont.isActive) cont.resume(result)
            }

            rec.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onError(error: Int) {
                    finish(SttResult.Failure(mapError(error)))
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    finish(
                        if (text.isNullOrBlank()) SttResult.Failure(SttFailure.NO_MATCH)
                        else SttResult.Text(text),
                    )
                }
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }

            cont.invokeOnCancellation { destroyOnMain(rec) }
            rec.startListening(intent)
        }
    }

    override fun cancel() {
        val rec = recognizer ?: return
        recognizer = null
        mainHandler.post {
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
    }

    private fun destroyOnMain(rec: SpeechRecognizer) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { rec.destroy() }
        } else {
            mainHandler.post { runCatching { rec.destroy() } }
        }
    }

    private fun mapError(error: Int): SttFailure = when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SttFailure.NO_PERMISSION
        SpeechRecognizer.ERROR_NO_MATCH -> SttFailure.NO_MATCH
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SttFailure.TIMEOUT
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> SttFailure.BUSY
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> SttFailure.NETWORK
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> SttFailure.NETWORK
        else -> SttFailure.OTHER
    }

    private companion object {
        const val TAG = "AndroidSttEngine"
    }
}
