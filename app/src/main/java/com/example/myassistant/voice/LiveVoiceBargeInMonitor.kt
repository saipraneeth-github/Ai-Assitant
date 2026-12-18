package com.example.myassistant.voice

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pure, deterministic speech-barge-in detector designed to run alongside TTS playback.
 *
 * Uses a short [warmupFrames] window so TTS playback onset and hardware AEC convergence
 * do not self-trigger, then requires [consecutiveFramesRequired] frames where BOTH the VAD
 * speech probability and normalized RMS exceed their thresholds before signaling barge-in.
 */
class BargeInDetector(
    private val speechProbThreshold: Float = DEFAULT_SPEECH_PROB_THRESHOLD,
    private val minRms: Float = DEFAULT_MIN_RMS,
    private val consecutiveFramesRequired: Int = DEFAULT_CONSECUTIVE_FRAMES,
    private val warmupFrames: Int = DEFAULT_WARMUP_FRAMES,
) {
    private var framesSeen = 0
    private var consecutiveSpeechFrames = 0

    fun reset() {
        framesSeen = 0
        consecutiveSpeechFrames = 0
    }

    /**
     * Evaluates a single 32 ms PCM frame.
     * @return `true` when sustained human speech is detected and TTS should be interrupted.
     */
    fun feed(vadProbability: Float, normalizedRms: Float): Boolean {
        framesSeen++
        if (framesSeen <= warmupFrames) {
            consecutiveSpeechFrames = 0
            return false
        }
        if (vadProbability >= speechProbThreshold && normalizedRms >= minRms) {
            consecutiveSpeechFrames++
            if (consecutiveSpeechFrames >= consecutiveFramesRequired) {
                return true
            }
        } else {
            consecutiveSpeechFrames = 0
        }
        return false
    }

    companion object {
        const val DEFAULT_SPEECH_PROB_THRESHOLD = 0.78f
        const val DEFAULT_MIN_RMS = 0.22f
        const val DEFAULT_CONSECUTIVE_FRAMES = 4
        const val DEFAULT_WARMUP_FRAMES = 3

        /** Stricter profile when hardware AcousticEchoCanceler is unavailable. */
        fun withoutAec(): BargeInDetector = BargeInDetector(
            speechProbThreshold = 0.85f,
            minRms = 0.26f,
            consecutiveFramesRequired = 7,
            warmupFrames = 14,
        )
    }
}

/**
 * Monitors microphone frames via [AudioCaptureManager] with `VOICE_COMMUNICATION` + hardware AEC
 * while TTS is speaking. Stops TTS on interruption, then keeps the same recorder running
 * until the utterance ends so the next recognizer receives its beginning as well as its tail.
 *
 * Always runs with `requestAudioFocus = false` so it never steals audio focus from TTS, and
 * `bypassGate = true` so it can inspect AEC-cleaned mic audio while the standard ASR gate is muted.
 */
class LiveVoiceBargeInMonitor(
    private val audioCapture: AudioCaptureManager,
    private val vadFactory: () -> VadFrameScorer,
) {
    /**
     * Suspends while monitoring for user speech interruption.
     * @return the captured interruption, or null if no interruption was accepted.
     */
    suspend fun captureInterruption(
        onLevel: (Float) -> Unit,
        onInterrupt: suspend () -> Boolean,
    ): ShortArray? {
        var completed: ShortArray? = null
        var vad: VadFrameScorer? = null
        try {
            val scorer = withContext(Dispatchers.IO) { vadFactory().also { vad = it } }
            var buffer: BargeInCaptureBuffer? = null
            audioCapture.captureFrames(
                mode = "live_barge_in",
                requestAudioFocus = false,
                useCommunicationSource = true,
                bypassGate = true,
            ) { frame ->
                val capture = buffer ?: BargeInCaptureBuffer(
                    if (audioCapture.aecAttached) BargeInDetector() else BargeInDetector.withoutAec(),
                ).also {
                    buffer = it
                    Log.i(TAG, "barge_in_monitor active aec=${audioCapture.aecAttached} silero=${scorer.isSileroOnnx}")
                }
                val prob = scorer.score(frame.samples)
                onLevel(frame.rms)
                when (val event = capture.feed(frame.samples, prob, frame.rms)) {
                    BargeInCaptureBuffer.Event.Continue -> true
                    BargeInCaptureBuffer.Event.Interrupted -> onInterrupt()
                    is BargeInCaptureBuffer.Event.Complete -> {
                        completed = event.pcm
                        false
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            Log.w(TAG, "barge_in_monitor skipped: missing RECORD_AUDIO permission")
            return null
        } catch (e: Exception) {
            Log.w(TAG, "barge_in_monitor stopped (${e.javaClass.simpleName})")
            return null
        } finally {
            runCatching { vad?.close() }
            onLevel(0f)
        }
        return completed
    }

    private companion object {
        const val TAG = "LiveVoiceBargeIn"
    }
}

/** Bounded, in-memory pre-roll and trailing-silence capture; it never writes audio to disk. */
internal class BargeInCaptureBuffer(private val detector: BargeInDetector) {
    sealed interface Event {
        data object Continue : Event
        data object Interrupted : Event
        data class Complete(val pcm: ShortArray) : Event
    }

    private val frames = ArrayDeque<ShortArray>()
    private var triggered = false
    private var silenceFrames = 0

    fun feed(pcm: ShortArray, probability: Float, rms: Float): Event {
        if (!triggered && frames.size >= PRE_ROLL_FRAMES) frames.removeFirst()
        frames.addLast(pcm)
        if (!triggered) {
            triggered = detector.feed(probability, rms)
            return if (triggered) Event.Interrupted else Event.Continue
        }
        if (probability >= 0.35f) silenceFrames = 0 else silenceFrames++
        if (silenceFrames < END_SILENCE_FRAMES && frames.size < MAX_FRAMES) return Event.Continue
        val keep = frames.size - (silenceFrames - RETAIN_SILENCE_FRAMES).coerceAtLeast(0)
        var offset = 0
        val out = ShortArray(frames.take(keep).sumOf { it.size })
        repeat(keep) { frames.removeFirst().let { frame ->
            frame.copyInto(out, offset)
            offset += frame.size
        } }
        frames.clear()
        return Event.Complete(out)
    }

    private companion object {
        const val PRE_ROLL_FRAMES = 12
        const val END_SILENCE_FRAMES = LocalVoiceChatPolicy.PAUSE_MS / 32
        const val RETAIN_SILENCE_FRAMES = 7
        const val MAX_FRAMES = 750
    }
}
