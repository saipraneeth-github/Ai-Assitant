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
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.WakeCommandCapture
import com.example.myassistant.service.VoiceForegroundService
import com.example.myassistant.skills.CalculatorSkill
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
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
            var triedEnglish = false
            var triedOffline = false
            suspend fun englishOnce(): SttResult? {
                if (triedEnglish) return null
                triedEnglish = true
                return englishCommandSpeech(onRmsChanged)
            }
            suspend fun offlineOnce(): SttResult? {
                if (triedOffline) return null
                triedOffline = true
                return offlineSpeech?.invoke(locale, confirmation, onPartial, onRmsChanged)
            }
            // Local providers use null for a missing pack before capture. A non-null failure
            // may have come from decoding an already recorded utterance, even UNAVAILABLE.
            // A local Indic pack records just one phrase. Prefer the existing Android
            // multi-segment session when selected and available, never re-arm after capture.
            val androidOnDeviceReady = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            val useAndroidDictation = !shortEnglishReply && !wakeCommand && localeOverride == null &&
                androidOnDeviceReady && stitchDictation()
            if (!shortEnglishReply && !useAndroidDictation) {
                if (wakeCommand && canTryEnglishCommand) {
                    englishOnce()?.let { return@withMicrophone it }
                }
                localSpeech(locale, onRmsChanged)?.let { return@withMicrophone it }
            }
            // Only bypass Android's on-device SpeechRecognizer up front when the device has NO
            // platform on-device recognizer. When Android on-device recognition IS available,
            // EXTRA_PREFER_OFFLINE=true runs 100% offline with live partials and far better
            // full-sentence accuracy than Moonshine/Whisper-tiny; offlineSpeech remains the fallback.
            val indicLocaleRun = !shortEnglishReply && !wakeCommand && locale.language in setOf("te", "or")
            if (localeOverride == null && replyHints == null && !wakeCommand && !indicLocaleRun &&
                preferLocalModel() && !androidOnDeviceReady
            ) {
                offlineOnce()?.let { return@withMicrophone it }
            }
            if (canTryEnglishCommand && !wakeCommand && !androidOnDeviceReady) {
                englishOnce()?.let { return@withMicrophone it }
            }
            val interpreter = localeOverride != null
            val primary = runSession(confirmation, locale, interpreter, onPartial, onRmsChanged, replyHints)
            // Confirmation re-prompts belong to the orchestrator, not another silent recording.
            if (!primary.setupFailed) return@withMicrophone primary.result
            if (!primary.needsRegionalFallback()) {
                if (!wakeCommand) {
                    offlineOnce()?.let { return@withMicrophone it }
                    if (canTryEnglishCommand) {
                        englishOnce()?.let { return@withMicrophone it }
                    }
                }
                return@withMicrophone primary.result
            }

            // Before waiting 5s on a regional Android SpeechRecognizer fallback (which often misses
            // speech on some devices), use our installed on-device Silero VAD + Whisper/Moonshine ASR.
            if (localeOverride == null && replyHints == null && !wakeCommand) {
                offlineOnce()?.let { return@withMicrophone it }
            }

            val englishFallback = offlineEnglishFallback(locale)
            if (englishFallback != null) {
                onPartial("")
                val fallback = runSession(confirmation, englishFallback, interpreter, onPartial, onRmsChanged, replyHints)
                if (!fallback.setupFailed) return@withMicrophone fallback.result
                if (!fallback.needsRegionalFallback()) {
                    if (canTryEnglishCommand && !wakeCommand) {
                        englishOnce()?.let { return@withMicrophone it }
                    }
                    return@withMicrophone fallback.result
                }
            }

            val alternative = installedAlternative(locale, englishFallback)
            if (alternative != null) {
                onPartial("")
                val altResult = runSession(confirmation, alternative, interpreter, onPartial, onRmsChanged, replyHints)
                if (!altResult.needsRegionalFallback()) return@withMicrophone altResult.result
            }

            if (canTryEnglishCommand && !wakeCommand) {
                englishOnce()?.let { return@withMicrophone it }
            }
            primary.result
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            Log.e(TAG, "listen permission denied")
            SttResult.Failure(SttFailure.NO_PERMISSION)
        } catch (_: IllegalStateException) {
            Log.e(TAG, "listen unavailable")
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
    ): RecognitionAttempt {
        val wakeCommand = currentCoroutineContext()[WakeCommandCapture.Key] != null
        val session = SpeechSession(stitch = !wakeCommand && !confirmation && !interpreter && replyHints == null && stitchDictation()) { confirm ->
            recognize(confirm, locale, interpreter, replyHints)
        }
        activeSession.set(session)
        return session.listenAttempt(confirmation, onPartial, onRmsChanged)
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
            VoiceForegroundService.newOfflineRecognizer(context)
        } catch (e: SecurityException) {
            Log.e(TAG, "segment=$id permission denied")
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
            return@callbackFlow
        } catch (e: RuntimeException) {
            Log.e(TAG, "segment=$id recognizer creation failed: ${e.javaClass.simpleName}")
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
                setup.markCapture()
                if (ready || started) return
                ready = true
                val now = SystemClock.elapsedRealtime()
                Log.i("MyAssistant", "recognizer=ready mode=stt locale=${locale.toLanguageTag()}")
                Log.d(TAG, "segment=$id readyAtMs=$now armToReadyMs=${now - armedAt}")
                trySend(RecognitionEvent.Ready)
            }

            override fun onBeginningOfSpeech() {
                setup.markCapture()
                noteSpeech()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                setup.markCapture()
                val text = partialResults.bestTranscript() ?: return
                if (!heardPartial) {
                    heardPartial = true
                    Log.d(TAG, "segment=$id firstPartialAtMs=${SystemClock.elapsedRealtime()}")
                }
                noteSpeech()
                trySend(RecognitionEvent.Partial(text))
            }

            override fun onEndOfSpeech() {
                setup.markCapture()
                Log.d(TAG, "segment=$id speechEndedAtMs=${SystemClock.elapsedRealtime()}")
            }

            override fun onError(error: Int) {
                Log.i("MyAssistant", "recognizer=ended mode=stt status=error code=$error speech_started=$started")
                finish(setup.error(error))
            }

            override fun onResults(results: Bundle?) {
                val text = results.bestTranscript(
                    preferStructuredMath = !confirmation && !interpreter && replyHints == null && locale.language == "en",
                )
                Log.i("MyAssistant", "recognizer=ended mode=stt status=result usable=${text != null}")
                finish(if (text == null) RecognitionEvent.Error(SttFailure.NO_MATCH) else RecognitionEvent.Final(text))
            }

            override fun onRmsChanged(rmsdB: Float) {
                setup.markCapture()
                val now = SystemClock.elapsedRealtime()
                if (now - lastRmsEmitMs < 45L) return
                lastRmsEmitMs = now
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                trySend(RecognitionEvent.Rms(normalized))
            }

            override fun onBufferReceived(buffer: ByteArray?) = setup.markCapture()
            override fun onEvent(eventType: Int, params: Bundle?) {}
        }

        try {
            rec.setRecognitionListener(listener)
            rec.startListening(recognitionIntent(confirmation, locale, interpreter, replyHints))
        } catch (e: SecurityException) {
            Log.e(TAG, "segment=$id startListening permission denied")
            finish(RecognitionEvent.Error(SttFailure.NO_PERMISSION))
        } catch (e: RuntimeException) {
            Log.e(TAG, "segment=$id startListening failed: ${e.javaClass.simpleName}")
            finish(RecognitionEvent.Error(SttFailure.OTHER))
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
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2_700L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2_300L)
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
                            "Hey Jarvis", "Jarvis", "MyAssistant", "Gemma", "WhatsApp", "Spotify", "Hyderabad",
                            "timer", "alarm", "remind me", "remember that", "summarize",
                        ),
                    )
                }
            } else if (Build.VERSION.SDK_INT >= 33) {
                putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, arrayListOf("yes", "no", "cancel", "confirm"))
            }
        }

    private fun Bundle?.bestTranscript(preferStructuredMath: Boolean = false): String? {
        val candidates = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return null
        val scores = this.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
        return bestRecognitionTranscript(candidates, scores, preferStructuredMath)
    }

    private companion object {
        const val TAG = "AndroidSttEngine"
    }
}

private val arithmeticRecognizer = CalculatorSkill()

/**
 * A close confidence alternative can repair a muddled question lead-in, but only when the
 * arithmetic expression agrees exactly. Never invent text, swap operands, change another
 * intent into a calculation or reinterpret dictation/approval questions.
 */
internal fun bestRecognitionTranscript(
    candidates: List<String?>,
    scores: FloatArray?,
    preferStructuredMath: Boolean,
): String? {
    val viable = candidates.mapIndexedNotNull { index, item ->
        item?.trim()?.takeIf { it.isNotBlank() }?.let { index to it }
    }
    val first = viable.firstOrNull() ?: return null
    if (scores == null || scores.size != candidates.size) return first.second
    val ranked = viable.filter { scores[it.first] in 0f..1f }.sortedByDescending { scores[it.first] }
    val primary = ranked.firstOrNull() ?: return first.second
    if (!preferStructuredMath) return primary.second
    fun expression(text: String) =
        arithmeticRecognizer.match(Utterance(text))?.slots?.get("expression")?.filterNot(Char::isWhitespace)
    val primaryMatch = arithmeticRecognizer.match(Utterance(primary.second))
    if (primaryMatch == null || primaryMatch.slots.containsKey("expression")) return primary.second
    val words = primary.second.split(Regex("""\s+"""))
    val suffixMath = (1..minOf(4, words.lastIndex)).firstNotNullOfOrNull { drop ->
        expression(words.drop(drop).joinToString(" "))
    } ?: return primary.second
    return ranked.drop(1).firstOrNull { (index, text) ->
        scores[primary.first] - scores[index] <= 0.1f && expression(text) == suffixMath
    }?.second ?: primary.second
}

internal fun RecognitionAttempt.needsRegionalFallback(): Boolean =
    setupFailed && (result as? SttResult.Failure)?.reason == SttFailure.UNAVAILABLE

/**
 * One guard per platform listener. Latch on the callback side, before a bounded RMS queue
 * can evict the speech event. Silence or missing callbacks never prove initialization failed.
 */
internal class RecognitionSetupGuard {
    private var captureObserved = false

    fun markCapture() {
        captureObserved = true
    }

    fun error(code: Int): RecognitionEvent.Error = when (code) {
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
            RecognitionEvent.Error(SttFailure.UNAVAILABLE, setupFailure = !captureObserved)
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            RecognitionEvent.Error(SttFailure.BUSY, retryable = !captureObserved, setupFailure = !captureObserved)
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> RecognitionEvent.Error(SttFailure.BUSY)
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> RecognitionEvent.Error(SttFailure.NO_PERMISSION)
        SpeechRecognizer.ERROR_NO_MATCH -> RecognitionEvent.Error(SttFailure.NO_MATCH)
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> RecognitionEvent.Error(SttFailure.TIMEOUT)
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            RecognitionEvent.Error(SttFailure.NETWORK)
        // Includes client, server, audio and unknown errors, even before a ready callback.
        else -> RecognitionEvent.Error(SttFailure.OTHER)
    }
}

// After a confirmed setup failure only, try US English before probing other installed variants.
internal fun offlineEnglishFallback(requested: Locale): Locale? =
    Locale.US.takeIf { requested.language == it.language && requested != it }

internal fun alternativeSpeechLocale(requested: Locale, installedTags: List<String>, alreadyTried: Locale? = null): Locale? {
    val alternatives = installedTags.map(Locale::forLanguageTag).filter { candidate ->
        candidate != requested && candidate != alreadyTried && candidate.language == requested.language &&
            (requested.script.isEmpty() || candidate.script.isEmpty() || requested.script == candidate.script)
    }
    return alternatives.firstOrNull { it == Locale.getDefault() } ?: alternatives.firstOrNull()
}
