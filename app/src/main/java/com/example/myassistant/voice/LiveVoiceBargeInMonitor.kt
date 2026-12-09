package com.example.myassistant.voice

import android.util.Log
import kotlinx.coroutines.CancellationException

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
        const val DEFAULT_CONSECUTIVE_FRAMES = 6
        const val DEFAULT_WARMUP_FRAMES = 14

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
 * while TTS is speaking, returning `true` immediately when the user interrupts (barge-in).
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
     * @return `true` if barge-in speech was detected; `false` if monitoring could not start or ended cleanly.
     */
    suspend fun monitorUntilBargeIn(onLevel: (Float) -> Unit = {}): Boolean {
        var triggered = false
        val vad = runCatching { vadFactory() }.getOrNull() ?: return false
        try {
            var detector: BargeInDetector? = null
            audioCapture.captureFrames(
                mode = "live_barge_in",
                requestAudioFocus = false,
                useCommunicationSource = true,
                bypassGate = true,
            ) { frame ->
                val activeDetector = detector ?: (
                    if (audioCapture.aecAttached) BargeInDetector() else BargeInDetector.withoutAec()
                    ).also {
                    detector = it
                    Log.i(TAG, "barge_in_monitor active aec=${audioCapture.aecAttached} silero=${vad.isSileroOnnx}")
                }
                val prob = vad.score(frame.samples)
                onLevel(frame.rms)
                if (activeDetector.feed(prob, frame.rms)) {
                    triggered = true
                    Log.i(TAG, "barge_in_detected prob=${"%.2f".format(prob)} rms=${"%.2f".format(frame.rms)}")
                    false
                } else {
                    true
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            Log.w(TAG, "barge_in_monitor skipped: missing RECORD_AUDIO permission")
            return false
        } catch (e: Exception) {
            Log.w(TAG, "barge_in_monitor stopped (${e.javaClass.simpleName}): ${e.message}")
            return false
        } finally {
            runCatching { vad.close() }
            onLevel(0f)
        }
        return triggered
    }

    private companion object {
        const val TAG = "LiveVoiceBargeIn"
    }
}
