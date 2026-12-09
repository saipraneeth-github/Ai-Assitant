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
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import com.example.myassistant.core.WakeCommandCapture
import com.example.myassistant.service.VoiceForegroundService
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Speech-to-text engine tuned for responsive conversational AI:
 * - Both modes use Android's on-device recognizer and can retry with an installed regional variant.
 * - Requests top-3 hypotheses and picks the highest-confidence non-blank transcript.
 * - Streams normalized microphone energy (0f..1f) for a live voice-reactive AI orb.
 */
class AndroidSttEngine(
    private val context: Context,
    private val localSpeech: suspend (Locale, (Float) -> Unit) -> SttResult? = { _, _ -> null },
    private val englishCommandSpeech: suspend ((Float) -> Unit) -> SttResult? = { null },
    private val stitchDictation: suspend () -> Boolean = { false },
    private val speechLocale: suspend () -> Locale = { Locale.getDefault() },
    private val onListenStart: () -> Unit = {},
    private val onListenEnd: () -> Unit = {},
    private val offlineSpeech: (suspend (Locale, Boolean, (String) -> Unit, (Float) -> Unit) -> SttResult?)? = null,
    private val preferLocalModel: suspend () -> Boolean = { false },
    private val finishOfflineSpeech: () -> Unit = {},
) : SttEngine {
    private val active = AtomicReference<Job?>()
    private val activeSession = AtomicReference<SpeechSession?>()
    private var nextSegment = 0L

    override suspend fun listen(): SttResult = listen({}, {})

    override suspend fun listen(onPartial: (String) -> Unit): SttResult =
        listen(confirmation = false, onPartial = onPartial, onRmsChanged = {})

    override suspend fun listen(
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
    ): SttResult = listen(confirmation = false, onPartial = onPartial, onRmsChanged = onRmsChanged)

    override suspend fun listenForConfirmation(): SttResult = listen(confirmation = true)

    suspend fun listenForReminderReply(waitingForTime: Boolean): SttResult =
        withTimeoutOrNull(14_000L) {
            val hints = if (waitingForTime) emptyList()
            else listOf("close", "close it", "postpone", "snooze", "dismiss")
            listen(confirmation = false, replyHints = hints)
        } ?: SttResult.Failure(SttFailure.TIMEOUT)

    /** Interpreter capture (T-079): listens in an explicit locale instead of the assistant preference. */
    suspend fun listenIn(
        locale: Locale,
        onPartial: (String) -> Unit = {},
        onRmsChanged: (Float) -> Unit = {},
    ): SttResult = listen(
        confirmation = false,
        localeOverride = locale,
        onPartial = onPartial,
        onRmsChanged = onRmsChanged,
    )

    private suspend fun listen(
        confirmation: Boolean,
        localeOverride: Locale? = null,
        onPartial: (String) -> Unit = {},
        onRmsChanged: (Float) -> Unit = {},
        replyHints: List<String>? = null,
    ): SttResult = VoiceForegroundService.withMicrophone {
        val job = currentCoroutineContext().job
        active.set(job)
        onListenStart()
        try {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                Log.w(TAG, "listen blocked: RECORD_AUDIO not granted")
                return@withMicrophone SttResult.Failure(SttFailure.NO_PERMISSION)
            }
            VoiceForegroundService.ensureStarted(context)
            val requested = localeOverride ?: speechLocale()
            val shortEnglishReply = confirmation || replyHints != null
            val locale = if (shortEnglishReply && requested.language != "en") Locale.forLanguageTag("en-IN") else requested
            val wakeCommand = currentCoroutineContext()[WakeCommandCapture.Key] != null
            val canTryEnglishCommand = !shortEnglishReply && locale.language == "en" && localeOverride == null
            var priorLocalFailure: SttResult.Failure? = null
            if (!shortEnglishReply) {
                if (wakeCommand && canTryEnglishCommand) {
                    val local = englishCommandSpeech(onRmsChanged)
                    if (local is SttResult.Text || (local is SttResult.Failure && local.reason == SttFailure.NO_PERMISSION)) {
                        return@withMicrophone local
                    }
                    if (local is SttResult.Failure) priorLocalFailure = local
                }
                val indic = localSpeech(locale, onRmsChanged)
                if (indic is SttResult.Text || (indic is SttResult.Failure && indic.reason == SttFailure.NO_PERMISSION)) {
                    return@withMicrophone indic
                }
                if (indic is SttResult.Failure && priorLocalFailure == null) priorLocalFailure = indic
            }
            // Only bypass Android's on-device SpeechRecognizer up front when the device has NO
            // platform on-device recognizer. When Android on-device recognition IS available,
            // EXTRA_PREFER_OFFLINE=true runs 100% offline with live partials and far better
            // full-sentence accuracy than Moonshine/Whisper-tiny; offlineSpeech remains the fallback.
            val indicLocaleRun = !shortEnglishReply && !wakeCommand && locale.language in setOf("te", "or")
            val androidOnDeviceReady = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            if (localeOverride == null && replyHints == null && !wakeCommand && !indicLocaleRun &&
                preferLocalModel() && !androidOnDeviceReady
            ) {
                offlineSpeech?.invoke(locale, confirmation, onPartial, onRmsChanged)?.let { local ->
                    if (local is SttResult.Text ||
                        (local is SttResult.Failure && local.reason in setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT, SttFailure.NO_PERMISSION))
                    ) {
                        return@withMicrophone local
                    }
                }
                if (canTryEnglishCommand) {
                    englishCommandSpeech(onRmsChanged)?.let { return@withMicrophone it }
                }
            }
            if (!shortEnglishReply && canTryEnglishCommand && !wakeCommand && !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                val local = englishCommandSpeech(onRmsChanged)
                if (local is SttResult.Text || (local is SttResult.Failure && local.reason == SttFailure.NO_PERMISSION)) {
                    return@withMicrophone local
                }
                if (local is SttResult.Failure && priorLocalFailure == null) priorLocalFailure = local
            }
            val interpreter = localeOverride != null
            val primary = runSession(confirmation, locale, interpreter, onPartial, onRmsChanged, replyHints)
            if (primary is SttResult.Text) return@withMicrophone primary
            if (confirmation && primary is SttResult.Failure && primary.reason in setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT)) {
                offlineSpeech?.invoke(locale, true, onPartial, onRmsChanged)?.let { if (it is SttResult.Text) return@withMicrophone it }
                if (locale.language == "en") {
                    englishCommandSpeech(onRmsChanged)?.let { if (it is SttResult.Text) return@withMicrophone it }
                }
            }
            if (!primary.needsRegionalFallback()) {
                if (!wakeCommand && primary is SttResult.Failure &&
                    primary.reason in setOf(SttFailure.BUSY, SttFailure.UNAVAILABLE, SttFailure.OTHER)
                ) {
                    offlineSpeech?.invoke(locale, confirmation, onPartial, onRmsChanged)?.let { return@withMicrophone it }
                    if (canTryEnglishCommand) {
                        englishCommandSpeech(onRmsChanged)?.let { return@withMicrophone it }
                    }
                }
                return@withMicrophone priorLocalFailure?.takeIf { primary is SttResult.Failure && primary.reason == SttFailure.UNAVAILABLE } ?: primary
            }

            // Before waiting 5s on a regional Android SpeechRecognizer fallback (which often misses
            // speech on some devices), use our installed on-device Silero VAD + Whisper/Moonshine ASR.
            if (localeOverride == null && replyHints == null && !wakeCommand && priorLocalFailure == null) {
                offlineSpeech?.invoke(locale, confirmation, onPartial, onRmsChanged)?.let { local ->
                    if (local is SttResult.Text ||
                        (local is SttResult.Failure && local.reason in setOf(SttFailure.NO_MATCH, SttFailure.TIMEOUT, SttFailure.NO_PERMISSION))
                    ) {
                        return@withMicrophone local
                    }
                }
            }

            val englishFallback = offlineEnglishFallback(locale)
            if (englishFallback != null) {
                onPartial("")
                val fallback = runSession(confirmation, englishFallback, interpreter, onPartial, onRmsChanged, replyHints)
                if (fallback is SttResult.Text) return@withMicrophone fallback
                if (!fallback.needsRegionalFallback()) {
                    if (canTryEnglishCommand && !wakeCommand) {
                        englishCommandSpeech(onRmsChanged)?.let { return@withMicrophone it }
                    }
                    return@withMicrophone fallback
                }
            }

            val alternative = installedAlternative(locale, englishFallback)
            if (alternative != null) {
                onPartial("")
                val altResult = runSession(confirmation, alternative, interpreter, onPartial, onRmsChanged, replyHints)
                if (altResult is SttResult.Text || !altResult.needsRegionalFallback()) return@withMicrophone altResult
            }

            if (canTryEnglishCommand && !wakeCommand) {
                englishCommandSpeech(onRmsChanged)?.let { return@withMicrophone it }
            }
            priorLocalFailure ?: primary
        } catch (e: SecurityException) {
            Log.e(TAG, "listen permission denied", e)
            SttResult.Failure(SttFailure.NO_PERMISSION)
        } catch (e: IllegalStateException) {
            Log.e(TAG, "listen unavailable: ${e.message}", e)
            SttResult.Failure(SttFailure.UNAVAILABLE)
        } finally {
            activeSession.set(null)
            active.compareAndSet(job, null)
            onListenEnd()
            VoiceForegroundService.stopIfRunning(context)
        }
    }

    private suspend fun installedAlternative(locale: Locale, alreadyTried: Locale?): Locale? {
        if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) return null
        val recognizer = runCatching { VoiceForegroundService.newOfflineRecognizer(context) }.getOrNull() ?: return null
        try {
            val request = recognitionIntent(false, locale, interpreter = true)
            return withTimeoutOrNull(1_500L) {
                suspendCancellableCoroutine { continuation ->
                    try {
                        recognizer.checkRecognitionSupport(request, context.mainExecutor, object : RecognitionSupportCallback {
                            override fun onSupportResult(support: RecognitionSupport) {
                                if (continuation.isActive) {
                                    continuation.resume(alternativeSpeechLocale(locale, support.installedOnDeviceLanguages, alreadyTried))
                                }
                            }

                            override fun onError(error: Int) {
                                if (continuation.isActive) continuation.resume(null)
                            }
                        })
                    } catch (_: RuntimeException) {
                        continuation.resume(null)
                    }
                }
            }
        } finally {
            recognizer.destroy()
        }
    }

    private suspend fun runSession(
        confirmation: Boolean,
        locale: Locale,
        interpreter: Boolean,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
        replyHints: List<String>?,
    ): SttResult {
        val wakeCommand = currentCoroutineContext()[WakeCommandCapture.Key] != null
        val session = SpeechSession(stitch = !wakeCommand && !confirmation && !interpreter && replyHints == null && stitchDictation()) { confirm ->
            recognize(confirm, locale, interpreter, replyHints)
        }
        activeSession.set(session)
        return session.listen(confirmation, onPartial, onRmsChanged)
    }

    override fun finishListening() {
        activeSession.get()?.finishNow()
        finishOfflineSpeech()
    }

    override fun cancel() {
        active.get()?.cancel()
    }

    @SuppressLint("MissingPermission") // Permission is checked before each arm.
    private fun recognize(
        confirmation: Boolean,
        locale: Locale,
        interpreter: Boolean,
        replyHints: List<String>?,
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

        val id = ++nextSegment
        val rec = try {
            VoiceForegroundService.newOfflineRecognizer(context, allowOnlineFallback = true)
        } catch (e: SecurityException) {
            Log.e(TAG, "segment=$id permission denied", e)
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
            return@callbackFlow
        } catch (e: RuntimeException) {
            Log.e(TAG, "segment=$id recognizer creation failed: ${e.message}", e)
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
        var lastRmsEmitMs = 0L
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
                Log.i("MyAssistant", "recognizer=ready mode=stt locale=${locale.toLanguageTag()}")
                Log.d(TAG, "segment=$id readyAtMs=$now armToReadyMs=${now - armedAt}")
                trySend(RecognitionEvent.Ready)
            }

            override fun onBeginningOfSpeech() = noteSpeech()

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults.bestTranscript() ?: return
                if (!heardPartial) {
                    heardPartial = true
                    Log.d(TAG, "segment=$id firstPartialAtMs=${SystemClock.elapsedRealtime()}")
                }
                noteSpeech()
                trySend(RecognitionEvent.Partial(text))
            }

            override fun onEndOfSpeech() {
                Log.d(TAG, "segment=$id speechEndedAtMs=${SystemClock.elapsedRealtime()}")
            }

            override fun onError(error: Int) {
                Log.i("MyAssistant", "recognizer=ended mode=stt status=error code=$error speech_started=$started")
                finish(mapError(error))
            }

            override fun onResults(results: Bundle?) {
                val text = results.bestTranscript()
                Log.i("MyAssistant", "recognizer=ended mode=stt status=result usable=${text != null}")
                finish(if (text == null) RecognitionEvent.Error(SttFailure.NO_MATCH) else RecognitionEvent.Final(text))
            }

            override fun onRmsChanged(rmsdB: Float) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastRmsEmitMs < 45L) return
                lastRmsEmitMs = now
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                trySend(RecognitionEvent.Rms(normalized))
            }

            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

        try {
            rec.setRecognitionListener(listener)
            rec.startListening(recognitionIntent(confirmation, locale, interpreter, replyHints))
        } catch (e: SecurityException) {
            Log.e(TAG, "segment=$id startListening permission denied", e)
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
        } catch (e: RuntimeException) {
            Log.e(TAG, "segment=$id startListening failed: ${e.message}", e)
            finish(RecognitionEvent.Error(SttFailure.OTHER, retryable = true))
        }
        awaitClose {
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
    }.buffer(64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private fun recognitionIntent(
        confirmation: Boolean,
        locale: Locale,
        interpreter: Boolean,
        replyHints: List<String>? = null,
    ) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, if (confirmation) 2 else 3)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (!confirmation && replyHints == null) {
                // Offline on-device SpeechRecognizer endpoints aggressively on short pauses;
                // allow natural pauses between clauses so complete sentences are captured.
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_400L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1_500L)
            }
            if (replyHints != null) {
                if (Build.VERSION.SDK_INT >= 33 && replyHints.isNotEmpty()) {
                    putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(replyHints))
                }
                return@apply
            }
            if (interpreter) return@apply
            if (!confirmation) {
                if (Build.VERSION.SDK_INT >= 33) {
                    putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
                    putStringArrayListExtra(
                        RecognizerIntent.EXTRA_BIASING_STRINGS,
                        arrayListOf(
                            "MyAssistant", "Gemma", "WhatsApp", "Spotify", "Hyderabad",
                            "timer", "alarm", "remind me", "remember that", "summarize",
                        ),
                    )
                }
            } else if (Build.VERSION.SDK_INT >= 33) {
                putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, arrayListOf("yes", "no", "cancel", "confirm"))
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

    private companion object {
        const val TAG = "AndroidSttEngine"
    }
}

private fun SttResult.needsRegionalFallback(): Boolean =
    this is SttResult.Failure && (reason == SttFailure.UNAVAILABLE || reason == SttFailure.NETWORK)

// Some on-device services time out when asked about an unavailable regional English model.
// Arm US English directly once before probing for any other installed regional variants.
internal fun offlineEnglishFallback(requested: Locale): Locale? =
    Locale.US.takeIf { requested.language == it.language && requested != it }

internal fun alternativeSpeechLocale(requested: Locale, installedTags: List<String>, alreadyTried: Locale? = null): Locale? {
    val alternatives = installedTags.map(Locale::forLanguageTag).filter { candidate ->
        candidate != requested && candidate != alreadyTried && candidate.language == requested.language &&
            (requested.script.isEmpty() || candidate.script.isEmpty() || requested.script == candidate.script)
    }
    return alternatives.firstOrNull { it == Locale.getDefault() } ?: alternatives.firstOrNull()
}
