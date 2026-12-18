package com.example.myassistant.voice

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.myassistant.service.VoiceForegroundService
import com.example.myassistant.core.AsrMode
import com.example.myassistant.core.AsrTier
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.SpeechTurnResult
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import com.example.myassistant.core.VoiceState
import com.example.myassistant.core.VoiceStateMachine
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Recognition for the Live Interpreter, reminder replies and system RecognitionService.
 *
 * 3-Tier Hybrid ASR with automatic mid-session failover:
 * - Tier 1 (Primary Online Streaming): Sarvam AI `Saaras V4` WebSocket streaming (`codemix`, `translate`, `transcribe`, `auto` lang ID, Keyterm Prompting).
 * - Tier 2 (Offline On-Device):
 *   - For Indic languages with installed `IndicConformer` ONNX packs (`te`, `or`, etc.): runs ONNX directly on trimmed VAD-segmented PCM.
 *   - Sherpa Qwen3-ASR and Moonshine decode buffered audio from installed local packs.
 * - Tier 3 (Emergency Fallback): Android `SpeechRecognizer` only when neither PCM route is available at preflight.
 */
class UnifiedSpeechEngine(
    private val context: Context,
    val stateMachine: VoiceStateMachine,
    val audioCapture: AudioCaptureManager,
    private val vadFactory: () -> VadFrameScorer,
    private val tier1Client: SaarasV4WebSocketClient?,
    private val tier2Offline: OfflineAsrEngine?,
    private val tier3Fallback: EmergencyAndroidSttFallback?,
    private val isOnline: () -> Boolean,
    private val keytermProvider: () -> List<String> = { emptyList() },
    private val speechLocale: suspend () -> Locale = { Locale.getDefault() },
    private val onStartForegroundMic: suspend () -> Unit = {},
    private val onStopForegroundMic: () -> Unit = {},
) : SttEngine {

    private val activeJob = AtomicReference<Job?>()
    private val finishRequested = AtomicBoolean(false)
    private val ttsEpoch = AtomicLong(0L)

    val voiceState: StateFlow<VoiceState> = stateMachine.state
    val audioLevel: StateFlow<Float> = audioCapture.audioLevel

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _isSpeechActive = MutableStateFlow(false)
    val isSpeechActive: StateFlow<Boolean> = _isSpeechActive.asStateFlow()

    private val _activeTier = MutableStateFlow(AsrTier.NONE)
    val activeTier: StateFlow<AsrTier> = _activeTier.asStateFlow()

    private val _detectedLanguage = MutableStateFlow<String?>(null)
    val detectedLanguage: StateFlow<String?> = _detectedLanguage.asStateFlow()

    /** Clears any pending TTS cooldown and opens the mic gate before starting capture. */
    internal fun prepareForListen() {
        ttsEpoch.incrementAndGet()
        audioCapture.unmuteGate()
    }

    /** Decodes the complete local interruption captured continuously during Live Voice. */
    internal suspend fun transcribeInterruption(samples16k: ShortArray): SttResult? {
        val tag = speechLocale().toLanguageTag()
        val engine = tier2Offline?.takeIf { it.hasModelFor(tag) } ?: return null
        val text = engine.transcribe(
            samples16k,
            SpeechRequest(
                mode = AsrMode.CODEMIX,
                languageCode = tag,
                preferOffline = true,
            ),
        ) ?: return null
        return SttResult.Text(text)
    }

    /** Called when TTS starts speaking: gates the mic immediately and moves state to SPEAKING. */
    fun onTtsStart() {
        ttsEpoch.incrementAndGet()
        audioCapture.muteGate()
        stateMachine.transitionTo(VoiceState.SPEAKING, "tts_start")
    }

    /** Called when TTS ends: holds audioGate closed through acoustic decay cooldown before reopening. */
    suspend fun onTtsComplete(cooldownMs: Long = DEFAULT_COOLDOWN_MS) {
        val epoch = ttsEpoch.get()
        if (stateMachine.current == VoiceState.SPEAKING) {
            stateMachine.transitionTo(VoiceState.COOLDOWN, "tts_done")
        }
        if (cooldownMs > 0L) delay(cooldownMs)
        // Skip unmute/IDLE reset if a new listening turn or TTS utterance started during cooldown.
        if (ttsEpoch.get() == epoch) {
            audioCapture.unmuteGate()
            if (stateMachine.current == VoiceState.COOLDOWN) {
                stateMachine.transitionTo(VoiceState.IDLE, "cooldown_done")
            }
        }
    }

    override suspend fun listen(): SttResult = listen({}, {})

    override suspend fun listen(onPartial: (String) -> Unit): SttResult =
        listen(onPartial, {})

    override suspend fun listen(
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
    ): SttResult {
        return listenWithConfig(
            request = SpeechRequest(
                mode = AsrMode.CODEMIX,
                languageCode = "auto",
            ),
            onPartial = onPartial,
            onRmsChanged = onRmsChanged,
        ).sttResult
    }

    override suspend fun listenForConfirmation(): SttResult =
        listenWithConfig(
            request = SpeechRequest(
                mode = AsrMode.TRANSCRIBE,
                languageCode = "en-IN",
                silenceDurationMs = 650,
                startTimeoutMs = 4_500,
                maxUtteranceMs = 4_500,
                confirmation = true,
                keyterms = listOf("yes", "no", "cancel", "confirm", "stop", "send", "call"),
            ),
        ).sttResult

    suspend fun listenForReminderReply(waitingForTime: Boolean): SttResult {
        val locale = speechLocale()
        // The reminder reply parser accepts English commands and times.
        return listenWithConfig(
            SpeechRequest(
                mode = AsrMode.TRANSCRIBE,
                languageCode = if (locale.language == "en") locale.toLanguageTag() else "en-IN",
                maxUtteranceMs = 14_000,
                keyterms = if (waitingForTime) emptyList() else listOf("close", "postpone", "snooze", "dismiss"),
            ),
        ).sttResult
    }

    /** Explicit locale capture (e.g., Live Interpreter). */
    suspend fun listenIn(
        locale: Locale,
        onPartial: (String) -> Unit = {},
        onRmsChanged: (Float) -> Unit = {},
        mode: AsrMode = AsrMode.TRANSCRIBE,
    ): SttResult = VoiceForegroundService.withMicrophone {
        listenUnderAudioLock(
            request = SpeechRequest(
                mode = mode,
                languageCode = locale.toLanguageTag(),
                preferOffline = true,
                silenceDurationMs = 2_400,
                startTimeoutMs = 12_000,
                maxUtteranceMs = 30_000,
            ),
            onPartial = onPartial,
            onRmsChanged = onRmsChanged,
            readiness = null,
            interpreter = true,
        ).sttResult
    }

    /**
     * Runs Tier-2 offline Silero VAD + ONNX ASR (Whisper / Moonshine / IndicConformer) directly
     * while the caller already holds [VoiceForegroundService.withMicrophone]. Returns `null` if no
     * offline ONNX model is installed for [locale].
     */
    internal suspend fun listenOfflineAlreadyLocked(
        locale: Locale,
        confirmation: Boolean,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
    ): SttResult? {
        val tag = locale.toLanguageTag().ifBlank { "en-IN" }
        if (tier2Offline?.hasModelFor(tag) != true) return null
        finishRequested.set(false)
        _partialTranscript.value = ""
        _isSpeechActive.value = false
        _activeTier.value = AsrTier.OFFLINE_ONNX
        Log.i(TAG, "offline_mic start lang=$tag confirmation=$confirmation")
        return try {
            val turn = runPcmVadSession(
                request = SpeechRequest(
                    mode = AsrMode.CODEMIX,
                    languageCode = tag,
                    preferOffline = true,
                    silenceDurationMs = if (confirmation) 800 else LocalVoiceChatPolicy.PAUSE_MS,
                    startTimeoutMs = if (confirmation) 6_000 else 9_000,
                    maxUtteranceMs = if (confirmation) 7_000 else 25_000,
                    confirmation = confirmation,
                ),
                useTier1 = false,
                offlineLanguage = tag,
                onPartial = onPartial,
                onRmsChanged = onRmsChanged,
                legacyOfflineFallback = !confirmation,
            )
            val result = turn.sttResult
            val status = when (result) {
                is SttResult.Text -> "recognized"
                is SttResult.Failure -> result.reason.name
            }
            Log.i(TAG, "offline_mic done lang=$tag status=$status")
            result
        } finally {
            _isSpeechActive.value = false
            onRmsChanged(0f)
        }
    }

    /**
     * Full-featured speech turn entry point for Assistant, AI Chats, Interpreter, and Diagnostics.
     */
    suspend fun listenWithConfig(
        request: SpeechRequest,
        onPartial: (String) -> Unit = {},
        onRmsChanged: (Float) -> Unit = {},
        onMicReady: (() -> Unit)? = null,
    ): SpeechTurnResult = VoiceForegroundService.withMicrophone {
        listenUnderAudioLock(request, onPartial, onRmsChanged, onMicReady?.let(::MicReadySignal))
    }

    private suspend fun listenUnderAudioLock(
        request: SpeechRequest,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
        readiness: MicReadySignal?,
        interpreter: Boolean = false,
    ): SpeechTurnResult {
        val startedAt = SystemClock.elapsedRealtime()
        val job = currentCoroutineContext().job
        activeJob.set(job)
        finishRequested.set(false)
        _partialTranscript.value = ""
        _isSpeechActive.value = false
        _detectedLanguage.value = null

        _activeTier.value = AsrTier.NONE
        try {
            prepareForListen()
            val offlineLanguage = if (request.languageCode in setOf("auto", "unknown")) {
                speechLocale().toLanguageTag()
            } else request.languageCode
            onStartForegroundMic()
            stateMachine.transitionTo(VoiceState.ACTIVE_LISTENING, "listen_start")
            val canUseTier1 = !request.preferOffline && tier1Client?.isConfigured() == true && isOnline()
            // An auto-detect decoder claiming every locale must not shadow the requested
            // language. Choose exactly one route before listening; never re-arm on a miss.
            val requireIndic = interpreter && needsInterpreterPack(offlineLanguage)
            val canUseTier2 = if (requireIndic) {
                tier2Offline?.hasLocalVoiceChatModel(offlineLanguage, LocalVoiceChatModel.INDIC_DEDICATED) == true
            } else tier2Offline?.hasModelFor(offlineLanguage) == true
            if (canUseTier1 || canUseTier2) {
                val pcmResult = runPcmVadSession(
                    request = request,
                    useTier1 = canUseTier1,
                    offlineLanguage = offlineLanguage,
                    onPartial = onPartial,
                    onRmsChanged = onRmsChanged,
                    readiness = readiness,
                    dedicatedIndic = requireIndic,
                )
                // A rejected utterance belongs to this turn. Tier 3 cannot re-decode that PCM.
                return pcmResult.copy(latencyMs = SystemClock.elapsedRealtime() - startedAt)
            }

            // Tier 3 is selected before any PCM recording starts.
            if (tier3Fallback != null && !finishRequested.get()) {
                return runAndroidFallback(
                    request.copy(languageCode = offlineLanguage), onPartial, onRmsChanged, startedAt, readiness,
                )
            }

            return SpeechTurnResult(
                sttResult = SttResult.Failure(
                    if (finishRequested.get()) SttFailure.NO_MATCH else SttFailure.UNAVAILABLE,
                ),
                tier = AsrTier.NONE,
                latencyMs = SystemClock.elapsedRealtime() - startedAt,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            return SpeechTurnResult(
                sttResult = SttResult.Failure(SttFailure.NO_PERMISSION),
                tier = _activeTier.value,
                latencyMs = SystemClock.elapsedRealtime() - startedAt,
            )
        } catch (e: Exception) {
            Log.e(TAG, "listenWithConfig failed: ${e.javaClass.simpleName}")
            return SpeechTurnResult(
                sttResult = SttResult.Failure(SttFailure.OTHER),
                tier = _activeTier.value,
                latencyMs = SystemClock.elapsedRealtime() - startedAt,
            )
        } finally {
            withContext(NonCancellable) {
                _isSpeechActive.value = false
                onRmsChanged(0f)
                if (stateMachine.current == VoiceState.ACTIVE_LISTENING) {
                    stateMachine.transitionTo(VoiceState.IDLE, "listen_complete")
                }
                onStopForegroundMic()
                activeJob.compareAndSet(job, null)
            }
        }
    }

    private suspend fun runAndroidFallback(
        request: SpeechRequest,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
        startedAt: Long,
        readiness: MicReadySignal?,
    ): SpeechTurnResult {
        _activeTier.value = AsrTier.ANDROID_FALLBACK
        val fallbackLocale = resolveFallbackLocale(request.languageCode)
        Log.i(TAG, "asr=android_on_device lang=${fallbackLocale.toLanguageTag()}")
        val keyterms = withContext(Dispatchers.IO) { keytermProvider() } + request.keyterms
        val fallback = tier3Fallback ?: return SpeechTurnResult(
            sttResult = SttResult.Failure(SttFailure.UNAVAILABLE),
            tier = AsrTier.NONE,
            latencyMs = SystemClock.elapsedRealtime() - startedAt,
        )
        val sttRes = audioCapture.withExclusiveAudioRelease("tier3_android_stt") {
            fallback.listen(
                locale = fallbackLocale,
                confirmation = request.confirmation,
                keyterms = keyterms,
                onPartial = { text ->
                    _partialTranscript.value = text
                    onPartial(text)
                },
                onRmsChanged = { level ->
                    audioCapture.updateExternalLevel(level)
                    onRmsChanged(level)
                },
                stitchDictation = !request.preferOffline && isOnline(),
                onMicReady = {
                    if (!finishRequested.get()) readiness?.onPlatformReady()
                },
            )
        }
        return SpeechTurnResult(
            sttResult = sttRes,
            tier = AsrTier.ANDROID_FALLBACK,
            detectedLanguage = fallbackLocale.toLanguageTag(),
            latencyMs = SystemClock.elapsedRealtime() - startedAt,
        )
    }

    /**
     * Runs a single AudioCaptureManager + VadSegmenter session, streaming to Tier 1 if available
     * and automatically failing over to Tier 2 on the already-captured PCM buffer if Tier 1 drops.
     * Only preflight (neither tier available) may select Android instead of opening PCM.
     */
    private suspend fun runPcmVadSession(
        request: SpeechRequest,
        useTier1: Boolean,
        offlineLanguage: String,
        onPartial: (String) -> Unit,
        onRmsChanged: (Float) -> Unit,
        readiness: MicReadySignal? = null,
        legacyOfflineFallback: Boolean = false,
        dedicatedIndic: Boolean = false,
    ): SpeechTurnResult = coroutineScope {
        val conditionEnglishInput = legacyOfflineFallback && !useTier1 && request.preferOffline &&
            !request.confirmation && request.mode == AsrMode.CODEMIX &&
            offlineLanguage.substringBefore('-').substringBefore('_').equals("en", ignoreCase = true)
        val scorer = withContext(Dispatchers.IO) { vadFactory() }
        val vad = VadSegmenter(
            scorer = scorer,
            speechThreshold = if (scorer.isSileroOnnx) 0.45f else 0.52f,
            silenceDurationMs = request.silenceDurationMs,
            minSpeechDurationMs = if (request.confirmation) 96 else 160,
            startTimeoutMs = request.startTimeoutMs,
            maxUtteranceMs = request.maxUtteranceMs,
        )

        var wsSession: StreamingAsrSession? = null
        var wsCollector: Job? = null
        val wsFinalDeferred = CompletableDeferred<SaarasStreamEvent.Final?>()
        var tier1Active = false
        var capturedPcm: ShortArray? = null

        try {
            if (useTier1 && tier1Client != null) {
                val session = tier1Client.openSession(request, withContext(Dispatchers.IO) { keytermProvider() })
                wsSession = session
                tier1Active = true
                _activeTier.value = AsrTier.SARVAM_SAARAS_V4
                Log.i(TAG, "asr=tier1_saaras_v4 mode=${request.mode.wireValue} lang=${request.languageCode}")
                wsCollector = launch {
                    if (!session.awaitReady(timeoutMs = 2500L)) {
                        wsFinalDeferred.complete(null)
                        session.close()
                        return@launch
                    }
                    session.events.collect { ev ->
                        when (ev) {
                            is SaarasStreamEvent.Partial -> {
                                _partialTranscript.value = ev.text
                                ev.detectedLanguage?.let { _detectedLanguage.value = it }
                                onPartial(ev.text)
                            }
                            is SaarasStreamEvent.Final -> {
                                ev.detectedLanguage?.let { _detectedLanguage.value = it }
                                wsFinalDeferred.complete(ev)
                            }
                            is SaarasStreamEvent.Failure -> {
                                if (ev.isFatal) {
                                    Log.w(TAG, "tier1_fatal code=${ev.code}; seamless failover to tier2")
                                    wsFinalDeferred.complete(null)
                                }
                            }
                            SaarasStreamEvent.SessionBegin -> Unit
                        }
                    }
                    if (!wsFinalDeferred.isCompleted) wsFinalDeferred.complete(null)
                }
            }

            if (!tier1Active) {
                _activeTier.value = AsrTier.OFFLINE_ONNX
            }

            var timedOut = false
            val useBtCommunicationMic = (context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager)
                ?.mode == android.media.AudioManager.MODE_IN_COMMUNICATION

            audioCapture.captureFrames(
                mode = "unified_stt",
                useCommunicationSource = useBtCommunicationMic,
                applyFrameBoost = !conditionEnglishInput,
            ) { frame ->
                val detectionPcm = if (conditionEnglishInput && !frame.gated)
                    AudioCaptureManager.boostLowLevelSpeech(frame.samples.copyOf()) else frame.samples
                val displayRms = if (conditionEnglishInput && !frame.gated)
                    AudioCaptureManager.computeNormalizedRms(detectionPcm) else frame.rms
                withContext(Dispatchers.Main.immediate) {
                    if (!finishRequested.get()) readiness?.onPcmFrame(frame.samples.size, frame.gated)
                    onRmsChanged(displayRms)
                }
                if (finishRequested.get()) {
                    capturedPcm = vad.forceCommit()
                    if (capturedPcm != null && tier1Active) wsSession?.sendSpeechEnd()
                    return@captureFrames false
                }
                when (val decision = vad.process(detectionPcm, gated = frame.gated, retainedFrame = frame.samples)) {
                    VadSegmenter.Decision.WaitingForSpeech -> true
                    is VadSegmenter.Decision.SpeechStart -> {
                        _isSpeechActive.value = true
                        if (tier1Active && wsSession?.isFailed == false) {
                            wsSession.sendSpeechStart()
                            for (pre in decision.preRoll) {
                                if (!wsSession.sendPcmChunk(pre)) {
                                    tier1Active = false
                                    _activeTier.value = AsrTier.OFFLINE_ONNX
                                    break
                                }
                            }
                        }
                        true
                    }
                    VadSegmenter.Decision.SpeechContinue -> {
                        if (tier1Active && wsSession?.isFailed == false) {
                            if (!wsSession.sendPcmChunk(frame.samples)) {
                                tier1Active = false
                                _activeTier.value = AsrTier.OFFLINE_ONNX
                            }
                        }
                        true
                    }
                    is VadSegmenter.Decision.SpeechEnd -> {
                        _isSpeechActive.value = false
                        capturedPcm = decision.utterancePcm
                        if (tier1Active && wsSession?.isFailed == false) {
                            wsSession.sendSpeechEnd()
                        }
                        false
                    }
                    VadSegmenter.Decision.StartTimeout -> {
                        timedOut = true
                        false
                    }
                }
            }

            if (timedOut && capturedPcm == null) {
                return@coroutineScope SpeechTurnResult(
                    sttResult = SttResult.Failure(SttFailure.TIMEOUT),
                    tier = _activeTier.value,
                )
            }

            if (tier1Active && wsSession != null && !wsSession.isFailed) {
                val finalEvent = withTimeoutOrNull(3_000L) { wsFinalDeferred.await() }
                if (finalEvent != null && finalEvent.text.isNotBlank()) {
                    _partialTranscript.value = finalEvent.text
                    return@coroutineScope SpeechTurnResult(
                        sttResult = SttResult.Text(finalEvent.text),
                        tier = AsrTier.SARVAM_SAARAS_V4,
                        detectedLanguage = finalEvent.detectedLanguage ?: _detectedLanguage.value,
                    )
                }
                Log.w(TAG, "tier1_no_final; auto-failover to Tier 2 on buffered PCM")
            }

            val pcm = capturedPcm
            if (pcm != null && tier2Offline?.hasModelFor(offlineLanguage) == true) {
                _activeTier.value = AsrTier.OFFLINE_ONNX
                val localRequest = request.copy(languageCode = offlineLanguage)
                val text = if (dedicatedIndic) {
                    // Use the checked Indic decoder, including bounded leading-speech recovery.
                    tier2Offline.transcribeLocalVoiceChat(pcm, localRequest)
                } else if (conditionEnglishInput) {
                    val original = LegacyOfflineDecodeGain.originalFrameBoost(pcm)
                    try {
                        val uniform = LegacyOfflineDecodeGain.uniformCandidate(pcm, original)
                        val shaped = uniform?.let { input ->
                            try { tier2Offline.transcribeUniformEnglishFallback(input, localRequest) }
                            finally { input.fill(0) }
                        }
                        if (!shaped.isNullOrBlank()) shaped else tier2Offline.transcribe(original, localRequest)
                    } finally { original.fill(0) }
                } else tier2Offline.transcribe(pcm, localRequest)
                if (!text.isNullOrBlank()) {
                    _partialTranscript.value = text
                    return@coroutineScope SpeechTurnResult(
                        sttResult = SttResult.Text(text),
                        tier = AsrTier.OFFLINE_ONNX,
                        detectedLanguage = null,
                    )
                }
                return@coroutineScope SpeechTurnResult(
                    sttResult = SttResult.Failure(SttFailure.NO_MATCH),
                    tier = AsrTier.OFFLINE_ONNX,
                )
            }

            // No decoder for this recording. Never substitute a second recording or report
            // silence: a no-match could trigger the live-mode timeout retry upstream.
            return@coroutineScope SpeechTurnResult(
                sttResult = SttResult.Failure(SttFailure.UNAVAILABLE),
                tier = _activeTier.value,
            )
        } finally {
            capturedPcm?.fill(0)
            wsCollector?.cancel()
            wsSession?.close()
            scorer.close()
        }
    }

    override fun finishListening() {
        finishRequested.set(true)
        tier3Fallback?.finishListening()
    }

    override fun cancel() {
        activeJob.get()?.cancel()
    }

    private fun resolveFallbackLocale(languageCode: String): Locale =
        if (languageCode.isBlank() || languageCode.equals("auto", true) || languageCode.equals("unknown", true)) {
            Locale.forLanguageTag("en-IN")
        } else {
            Locale.forLanguageTag(languageCode)
        }

    companion object {
        internal fun needsInterpreterPack(languageTag: String): Boolean =
            Locale.forLanguageTag(languageTag).language in setOf("te", "or")

        private const val TAG = "UnifiedSpeechEngine"
        const val DEFAULT_COOLDOWN_MS = 280L

    }
}
