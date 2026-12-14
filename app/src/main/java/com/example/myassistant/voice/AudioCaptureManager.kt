package com.example.myassistant.voice

import com.example.myassistant.core.CaptureCue
import com.example.myassistant.core.CaptureStage
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.myassistant.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Single authoritative audio capture owner for the entire application.
 *
 * Guarantees:
 * - Only one [AudioRecord] instance can exist at any time (enforced via [audioMutex]).
 * - Non-blocking read loop + cancellation hook so cancelling a turn ALWAYS stops [AudioRecord]
 *   immediately and NEVER deadlocks [audioMutex].
 * - Captures 16 kHz mono PCM with the selected speech or communication profile.
 * - Enforces an atomic [audioGate] (instant mute/unmute during TTS playback).
 * - Exposes real-time normalized RMS audio level (`0f..1f`) via [audioLevel].
 */
class AudioCaptureManager(private val context: Context) {

    data class PcmFrame(
        val samples: ShortArray,
        val rms: Float,
        val gated: Boolean,
    )

    private val audioMutex = Mutex()
    private val audioGate = AtomicBoolean(true)

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _isCapturing = MutableStateFlow(false)
    val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

    @Volatile
    var aecAttached: Boolean = false
        private set

    @Volatile
    var nsAttached: Boolean = false
        private set

    val isGateOpen: Boolean
        get() = audioGate.get()

    /** Immediately mutes incoming PCM frames (e.g., while TTS is speaking or in cooldown). */
    fun muteGate() {
        if (audioGate.compareAndSet(true, false)) {
            _audioLevel.value = 0f
            Log.d(TAG, "audioGate=MUTED")
        }
    }

    internal fun updateExternalLevel(level: Float) {
        _audioLevel.value = if (isGateOpen) level.coerceIn(0f, 1f) else 0f
    }

    /** Re-opens incoming PCM frames for VAD/ASR. */
    fun unmuteGate() {
        if (audioGate.compareAndSet(false, true)) {
            Log.d(TAG, "audioGate=OPEN")
        }
    }

    /**
     * Serializes exclusive microphone ownership for external fallbacks (such as Android
     * [android.speech.SpeechRecognizer]) AFTER ensuring no [AudioRecord] is active.
     */
    suspend fun <T> withExclusiveAudioRelease(mode: String, block: suspend () -> T): T =
        audioMutex.withLock {
            Log.i(TAG, "exclusive_audio acquired mode=$mode")
            try {
                block()
            } finally {
                _audioLevel.value = 0f
                Log.i(TAG, "exclusive_audio released mode=$mode")
            }
        }

    /**
     * Opens a single 16 kHz mono 16-bit PCM capture session on [Dispatchers.IO], streaming fixed-size
     * [frameSamples] chunks into [onFrame] until [onFrame] returns `false` or the coroutine is cancelled.
     */
    @SuppressLint("MissingPermission")
    suspend fun captureFrames(
        mode: String,
        frameSamples: Int = DEFAULT_FRAME_SAMPLES,
        requestAudioFocus: Boolean = true,
        useCommunicationSource: Boolean = true,
        bypassGate: Boolean = false,
        applyFrameBoost: Boolean = true,
        onFrame: suspend (PcmFrame) -> Boolean,
    ) = captureFramesInternal(mode, frameSamples, requestAudioFocus, useCommunicationSource,
        bypassGate, enableAgc = true, applyFrameBoost = applyFrameBoost, onFrame = onFrame)

    internal data class CaptureDiagnosticMetadata(
        val explicitAgcEnabled: Boolean,
        val inputDeviceType: Int?,
        val sampleRate: Int,
    )

    /** One-shot debug capture for instrumentation, before Jarvis's frame-by-frame boost. */
    internal suspend fun capturePreBoostForDebug(
        enableAgc: Boolean,
        onMetadata: (CaptureDiagnosticMetadata) -> Unit,
        onFrame: suspend (PcmFrame) -> Boolean,
    ) {
        check(BuildConfig.DEBUG)
        captureFramesInternal(
            "qa_gain_compare", DEFAULT_FRAME_SAMPLES, requestAudioFocus = true,
            useCommunicationSource = false, bypassGate = false, enableAgc = enableAgc,
            applyFrameBoost = false, onMetadata = onMetadata, onFrame = onFrame,
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun captureFramesInternal(
        mode: String,
        frameSamples: Int,
        requestAudioFocus: Boolean,
        useCommunicationSource: Boolean,
        bypassGate: Boolean,
        enableAgc: Boolean,
        applyFrameBoost: Boolean,
        onMetadata: ((CaptureDiagnosticMetadata) -> Unit)? = null,
        onFrame: suspend (PcmFrame) -> Boolean,
    ) = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("RECORD_AUDIO permission required")
        }

        audioMutex.withLock {
            coroutineContext[CaptureCue]?.update(CaptureStage.PREPARING)
            val minBufferBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            check(minBufferBytes > 0) { "Invalid AudioRecord minBufferSize: $minBufferBytes" }
            val bufferBytes = maxOf(minBufferBytes * 2, frameSamples * Short.SIZE_BYTES * 8)

            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val focusLost = AtomicBoolean(false)
            var focusRequest: AudioFocusRequest? = null
            val source = if (useCommunicationSource) MediaRecorder.AudioSource.VOICE_COMMUNICATION
                else MediaRecorder.AudioSource.VOICE_RECOGNITION
            val recorder = AudioRecord(
                source,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes,
            )

            var aec: AcousticEchoCanceler? = null
            var ns: NoiseSuppressor? = null
            var agc: AutomaticGainControl? = null
            // Cancellation is checked every <=8ms via ensureActive() in the non-blocking read loop;
            // stopping/releasing AudioRecord exclusively in finally avoids native use-after-release races.

            try {
                check(recorder.state == AudioRecord.STATE_INITIALIZED) {
                    "AudioRecord failed to initialize (state=${recorder.state})"
                }
                if (requestAudioFocus) {
                    focusRequest = requestVoiceAudioFocus(audioManager, focusLost)
                        ?: throw IllegalStateException("Audio focus denied by system (mode=${audioManager.mode})")
                }
                val sessionId = recorder.audioSessionId
                if (enableAgc) agc = attachAgc(sessionId)
                if (useCommunicationSource) {
                    aec = attachAec(sessionId)
                    ns = attachNs(sessionId)
                }
                aecAttached = aec?.enabled == true
                nsAttached = ns?.enabled == true

                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    "AudioRecord failed to start recording"
                }
                _isCapturing.value = true
                Log.i(
                    TAG,
                    "pcm=started mode=$mode source=$source rate=$SAMPLE_RATE frame=$frameSamples aec=$aecAttached ns=$nsAttached",
                )

                val readBuffer = ShortArray(frameSamples)
                var emptyReads = 0
                var reportMetadata = onMetadata != null
                while (true) {
                    currentCoroutineContext().ensureActive()
                    var filled = 0
                    while (filled < frameSamples) {
                        currentCoroutineContext().ensureActive()
                        check(!focusLost.get()) { "Microphone audio focus lost" }
                        val read = recorder.read(
                            readBuffer,
                            filled,
                            frameSamples - filled,
                            AudioRecord.READ_NON_BLOCKING,
                        )
                        if (read < 0) {
                            throw IllegalStateException("AudioRecord.read failed with code=$read")
                        }
                        if (read == 0) {
                            emptyReads++
                            if (emptyReads > 250) {
                                throw IllegalStateException("AudioRecord stalled (no PCM frames for 2s)")
                            }
                            delay(8)
                            continue
                        }
                        emptyReads = 0
                        filled += read
                    }

                    if (reportMetadata) {
                        reportMetadata = false
                        onMetadata?.invoke(CaptureDiagnosticMetadata(
                            explicitAgcEnabled = runCatching { agc?.enabled == true }.getOrDefault(false),
                            inputDeviceType = recorder.routedDevice?.type,
                            sampleRate = recorder.sampleRate,
                        ))
                    }
                    val gateOpen = bypassGate || audioGate.get()
                    val frameCopy = if (gateOpen) {
                        readBuffer.copyOf().also { if (applyFrameBoost) boostLowLevelSpeech(it) }
                    } else ShortArray(frameSamples)
                    val rms = if (gateOpen) computeNormalizedRms(frameCopy) else 0f
                    _audioLevel.value = rms

                    coroutineContext[CaptureCue]?.frame(frameCopy.size, !gateOpen)
                    val shouldContinue = onFrame(PcmFrame(frameCopy, rms, gated = !gateOpen))
                    if (!shouldContinue) break
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                coroutineContext[CaptureCue]?.update(CaptureStage.PROCESSING)
                _isCapturing.value = false
                _audioLevel.value = 0f
                aecAttached = false
                nsAttached = false
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                runCatching { agc?.release() }
                try {
                    if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        runCatching { recorder.stop() }
                    }
                } finally {
                    runCatching { recorder.release() }
                    focusRequest?.let { request ->
                        runCatching { audioManager.abandonAudioFocusRequest(request) }
                    }
                    Log.i(TAG, "pcm=released mode=$mode")
                }
            }
        }
    }

    private fun attachAec(sessionId: Int): AcousticEchoCanceler? {
        if (!AcousticEchoCanceler.isAvailable()) return null
        var effect: AcousticEchoCanceler? = null
        return try {
            effect = AcousticEchoCanceler.create(sessionId)
            effect?.apply { enabled = true }
        } catch (_: Exception) {
            runCatching { effect?.release() }
            null
        }
    }

    private fun attachNs(sessionId: Int): NoiseSuppressor? {
        if (!NoiseSuppressor.isAvailable()) return null
        var effect: NoiseSuppressor? = null
        return try {
            effect = NoiseSuppressor.create(sessionId)
            effect?.apply { enabled = true }
        } catch (_: Exception) {
            runCatching { effect?.release() }
            null
        }
    }

    private fun attachAgc(sessionId: Int): AutomaticGainControl? {
        if (!AutomaticGainControl.isAvailable()) return null
        var effect: AutomaticGainControl? = null
        return try {
            effect = AutomaticGainControl.create(sessionId)
            effect?.apply { enabled = true }
        } catch (_: Exception) {
            runCatching { effect?.release() }
            null
        }
    }

    private fun requestVoiceAudioFocus(audioManager: AudioManager, focusLost: AtomicBoolean): AudioFocusRequest? = runCatching {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change ->
                // Transient ducking or brief system chimes must not abort active voice capture.
                if (change == AudioManager.AUDIOFOCUS_LOSS) {
                    focusLost.set(true)
                }
            }
            .setAcceptsDelayedFocusGain(false)
            .build()
        req.takeIf { audioManager.requestAudioFocus(it) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED }
    }.getOrNull()

    companion object {
        private const val TAG = "AudioCaptureManager"
        const val SAMPLE_RATE = 16_000
        /** 32 ms at 16 kHz = 512 samples (exact frame size required by Silero VAD v5 at 16 kHz). */
        const val DEFAULT_FRAME_SAMPLES = 512

        /**
         * Gently boosts quiet conversational speech (e.g., softer English input in Interpreter)
         * while leaving near-silence noise floor and normal/loud speech untouched.
         */
        internal fun boostLowLevelSpeech(samples: ShortArray): ShortArray {
            if (samples.isEmpty()) return samples
            var sumSq = 0.0
            var peak = 0
            for (sample in samples) {
                val n = sample / 32768.0
                sumSq += n * n
                val abs = kotlin.math.abs(sample.toInt())
                if (abs > peak) peak = abs
            }
            val rms = sqrt(sumSq / samples.size).toFloat()
            // Only boost quiet speech above ambient floor (0.004) and below normal level (0.065).
            if (rms !in 0.004f..0.065f || peak <= 0) return samples
            val desiredGain = (0.085f / rms).coerceIn(1.0f, 2.4f)
            val safeMaxGain = (26_000f / peak).coerceAtLeast(1.0f)
            val gain = minOf(desiredGain, safeMaxGain)
            if (gain <= 1.05f) return samples
            for (i in samples.indices) {
                val scaled = (samples[i] * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                samples[i] = scaled.toShort()
            }
            return samples
        }

        internal fun computeNormalizedRms(samples: ShortArray): Float {
            if (samples.isEmpty()) return 0f
            var sumSq = 0.0
            for (s in samples) {
                val n = s / 32768.0
                sumSq += n * n
            }
            val rms = sqrt(sumSq / samples.size).toFloat()
            return (rms * 6.5f).coerceIn(0f, 1f)
        }
    }
}
