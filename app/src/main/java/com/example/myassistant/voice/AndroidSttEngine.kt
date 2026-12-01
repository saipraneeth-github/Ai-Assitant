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
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Opens a fresh on-device recognizer on the main thread for each segment. */
class AndroidSttEngine(
    private val context: Context,
    private val speechLocale: suspend () -> Locale = { Locale.getDefault() },
) : SttEngine {
    private val mutex = Mutex()
    private val active = AtomicReference<Job?>()
    private val activeSession = AtomicReference<SpeechSession?>()
    private var nextSegment = 0L

    override suspend fun listen(): SttResult = listen {}

    override suspend fun listen(onPartial: (String) -> Unit): SttResult = listen(confirmation = false, onPartial)

    override suspend fun listenForConfirmation(): SttResult = listen(confirmation = true)

    /** Interpreter capture (T-079): listens in an explicit locale instead of the assistant preference. */
    suspend fun listenIn(locale: Locale, onPartial: (String) -> Unit = {}): SttResult =
        listen(confirmation = false, localeOverride = locale, onPartial = onPartial)

    private suspend fun listen(
        confirmation: Boolean,
        localeOverride: Locale? = null,
        onPartial: (String) -> Unit = {},
    ): SttResult = withContext(Dispatchers.Main) {
        mutex.withLock {
            val job = currentCoroutineContext().job
            active.set(job)
            try {
                val locale = localeOverride ?: speechLocale()
                val session = SpeechSession { confirm -> recognize(confirm, locale) }
                activeSession.set(session)
                session.listen(confirmation, onPartial)
            } finally {
                activeSession.set(null)
                active.compareAndSet(job, null)
            }
        }
    }

    override fun finishListening() {
        activeSession.get()?.finishNow()
    }

    override fun cancel() {
        active.get()?.cancel()
    }

    @SuppressLint("MissingPermission") // Permission is checked before each arm.
    private fun recognize(confirmation: Boolean, locale: Locale) = callbackFlow {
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

        val id = ++nextSegment
        val rec = try {
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else null
        } catch (_: SecurityException) {
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
            return@callbackFlow
        } catch (e: RuntimeException) {
            Log.w(TAG, "segment=$id recognizer creation failed (" + e.javaClass.simpleName + ")")
            finish(RecognitionEvent.Error(SttFailure.OTHER, retryable = true))
            return@callbackFlow
        }
        if (rec == null) {
            finish(RecognitionEvent.Error(SttFailure.UNAVAILABLE))
            return@callbackFlow
        }

        var started = false
        var ready = false
        var heardPartial = false
        val armedAt = SystemClock.elapsedRealtime()
        fun noteSpeech() {
            if (started) return
            started = true
            trySend(RecognitionEvent.SpeechStarted)
        }

        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                if (ready || started) return
                ready = true
                val now = SystemClock.elapsedRealtime()
                Log.d(TAG, "segment=$id readyAtMs=$now armToReadyMs=" + (now - armedAt))
                trySend(RecognitionEvent.Ready)
            }

            override fun onBeginningOfSpeech() = noteSpeech()

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults.transcript() ?: return
                if (!heardPartial) {
                    heardPartial = true
                    Log.d(TAG, "segment=$id firstPartialAtMs=" + SystemClock.elapsedRealtime())
                }
                noteSpeech()
                trySend(RecognitionEvent.Partial(text))
            }

            override fun onEndOfSpeech() {
                Log.d(TAG, "segment=$id speechEndedAtMs=" + SystemClock.elapsedRealtime())
            }

            override fun onError(error: Int) {
                Log.d(TAG, "segment=$id error=$error")
                finish(mapError(error))
            }

            override fun onResults(results: Bundle?) {
                val text = results.transcript()
                finish(if (text == null) RecognitionEvent.Error(SttFailure.NO_MATCH) else RecognitionEvent.Final(text))
            }

            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

        try {
            rec.setRecognitionListener(listener)
            rec.startListening(recognitionIntent(confirmation, locale))
        } catch (_: SecurityException) {
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
        } catch (e: RuntimeException) {
            Log.w(TAG, "segment=$id start failed (" + e.javaClass.simpleName + ")")
            finish(RecognitionEvent.Error(SttFailure.OTHER, retryable = true))
        }
        awaitClose {
            // Awaited by SpeechSession before the next recognizer starts.
            runCatching { rec.destroy() }
        }
    }.buffer(64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private fun recognitionIntent(confirmation: Boolean, locale: Locale) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, !confirmation)
        if (!confirmation) {
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3_500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_500L)
        } else if (Build.VERSION.SDK_INT >= 33) {
            putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, arrayListOf("yes", "no", "cancel", "confirm"))
        }
    }

    private fun Bundle?.transcript(): String? =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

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

    private companion object {
        const val TAG = "AndroidSttEngine"
    }
}
