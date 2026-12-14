package com.example.myassistant.voice

import android.content.res.AssetManager
import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import kotlin.math.sqrt

/**
 * Speech frame probability scorer contract.
 * Implemented by [OnnxSileroVadScorer] (on-device Silero VAD ONNX model) with a zero-setup
 * [EnergyVadScorer] fallback when `files/vad/silero_vad.onnx` has not been pushed yet.
 */
interface VadFrameScorer : AutoCloseable {
    val isSileroOnnx: Boolean
    fun score(frame512: ShortArray): Float
    fun reset()
    override fun close() {}
}

class OnnxSileroVadScorer private constructor(private val vad: Vad) : VadFrameScorer {
    override val isSileroOnnx = true
    override fun score(frame512: ShortArray): Float =
        vad.compute(FloatArray(frame512.size) { frame512[it] / 32768f })

    override fun reset() = vad.reset()
    override fun close() = vad.release()

    companion object {
        const val RELATIVE_PATH = "vad/silero_vad.onnx"

        fun openOrFallback(filesDir: File, assets: AssetManager? = null): VadFrameScorer {
            val file = filesDir.resolve(RELATIVE_PATH)
            val assetManager = if (file.isFile) null else assets ?: return EnergyVadScorer()
            val model = if (assetManager == null) file.path else "silero_vad.onnx"
            return try {
                val config = VadModelConfig(sileroVadModelConfig = SileroVadModelConfig(model = model))
                OnnxSileroVadScorer(Vad(assetManager = assetManager, config = config)).also { Log.i("SileroVad", "backend=sherpa") }
            } catch (e: IllegalArgumentException) {
                Log.w("SileroVad", "model initialization failed")
                EnergyVadScorer()
            } catch (e: LinkageError) {
                Log.w("SileroVad", "native runtime unavailable")
                EnergyVadScorer()
            }
        }
    }
}

/**
 * Adaptive noise-floor energy VAD fallback when `silero_vad.onnx` is not installed.
 * Calibrated for natural phone-mic levels so soft speech onsets are never clipped.
 */
class EnergyVadScorer(
    private val minSpeechRms: Float = 0.0045f,
) : VadFrameScorer {
    override val isSileroOnnx: Boolean = false
    private var noiseFloor = 0.002f

    override fun reset() {
        noiseFloor = 0.002f
    }

    override fun score(frame512: ShortArray): Float {
        val rms = computeRawRms(frame512)
        val threshold = maxOf(minSpeechRms, noiseFloor * 2.2f)
        if (rms < threshold) {
            noiseFloor = noiseFloor * 0.96f + rms * 0.04f
            return (rms / threshold * 0.45f).coerceIn(0f, 0.45f)
        }
        // Slowly track stationary ambient noise (e.g., fan/traffic above 0.0045) so the gate cannot lock open.
        if (rms < threshold * 1.6f) {
            noiseFloor = (noiseFloor * 0.992f + rms * 0.008f).coerceAtMost(0.025f)
        }
        val excess = (rms - threshold) / maxOf(threshold, 0.01f)
        return (0.55f + excess * 0.45f).coerceIn(0.55f, 1f)
    }

    companion object {
        internal fun computeRawRms(samples: ShortArray): Float {
            if (samples.isEmpty()) return 0f
            var sum = 0.0
            for (s in samples) {
                val f = s / 32768.0
                sum += f * f
            }
            return sqrt(sum / samples.size).toFloat()
        }

        internal fun frameProbability(samples: ShortArray): Float =
            (computeRawRms(samples) / 0.02f).coerceIn(0f, 1f)
    }
}

/**
 * Pure-Kotlin, deterministic VAD utterance segmenter operating on 32 ms (512-sample) 16 kHz frames.
 * Trims excess trailing silence down to [retainEndSilenceMs] so offline ASR models never hallucinate
 * on long trailing quiet segments.
 */
class VadSegmenter(
    private val scorer: VadFrameScorer,
    private val speechThreshold: Float = 0.35f,
    private val silenceDurationMs: Int = 1_500,
    private val retainEndSilenceMs: Int = 250,
    private val minSpeechDurationMs: Int = 96,
    private val startTimeoutMs: Int = 10_000,
    private val maxUtteranceMs: Int = 30_000,
    private val preRollFrames: Int = 12, // ~384ms pre-roll
    private val frameDurationMs: Int = 32,
) {
    sealed interface Decision {
        data object WaitingForSpeech : Decision
        data class SpeechStart(val preRoll: List<ShortArray>) : Decision
        data object SpeechContinue : Decision
        data class SpeechEnd(val utterancePcm: ShortArray) : Decision
        data object StartTimeout : Decision
    }

    private val preRoll = ArrayDeque<ShortArray>(preRollFrames + 1)
    private val utteranceFrames = mutableListOf<ShortArray>()
    private var inSpeech = false
    private var consecutiveSpeechMs = 0
    private var silenceMs = 0
    private var waitedMs = 0
    private var utteranceMs = 0

    val isSpeechActive: Boolean
        get() = inSpeech

    fun reset() {
        scorer.reset()
        preRoll.clear()
        utteranceFrames.clear()
        inSpeech = false
        consecutiveSpeechMs = 0
        silenceMs = 0
        waitedMs = 0
        utteranceMs = 0
    }

    /** Forces early end-of-utterance commit (e.g., when user taps "Send" / "Done"). */
    fun forceCommit(): ShortArray? {
        if (utteranceFrames.isEmpty()) return null
        return flattenTrimmed(utteranceFrames, silenceMs).also { reset() }
    }

    fun process(frame: ShortArray, gated: Boolean = false, retainedFrame: ShortArray = frame): Decision {
        if (gated) {
            return if (inSpeech) Decision.SpeechContinue else Decision.WaitingForSpeech
        }

        val prob = scorer.score(frame)
        val voiced = prob >= speechThreshold

        if (!inSpeech) {
            if (preRoll.size >= preRollFrames) preRoll.removeFirst()
            preRoll.addLast(retainedFrame)

            if (voiced) {
                consecutiveSpeechMs += frameDurationMs
                if (consecutiveSpeechMs >= minSpeechDurationMs) {
                    inSpeech = true
                    silenceMs = 0
                    val roll = preRoll.toList()
                    preRoll.clear()
                    utteranceFrames.addAll(roll)
                    utteranceMs = roll.size * frameDurationMs
                    return Decision.SpeechStart(roll)
                }
            } else {
                consecutiveSpeechMs = 0
            }

            waitedMs += frameDurationMs
            // A quiet onset may only clear the gate on the last eligible frame.
            // Complete that contiguous run, not another listening window. The first
            // quiet frame expires it; the normal minimum voiced duration still applies.
            return if (waitedMs >= startTimeoutMs && !voiced) Decision.StartTimeout else Decision.WaitingForSpeech
        }

        utteranceFrames.add(retainedFrame)
        utteranceMs += frameDurationMs

        if (voiced) {
            silenceMs = 0
        } else {
            silenceMs += frameDurationMs
        }

        if (silenceMs >= silenceDurationMs || utteranceMs >= maxUtteranceMs) {
            val pcm = flattenTrimmed(utteranceFrames, silenceMs)
            reset()
            return Decision.SpeechEnd(pcm)
        }
        return Decision.SpeechContinue
    }

    private fun flattenTrimmed(frames: List<ShortArray>, trailingSilenceMs: Int): ShortArray {
        val excessSilenceMs = (trailingSilenceMs - retainEndSilenceMs).coerceAtLeast(0)
        val dropFrames = (excessSilenceMs / frameDurationMs).coerceAtMost((frames.size - 1).coerceAtLeast(0))
        val keepCount = (frames.size - dropFrames).coerceAtLeast(1)
        val kept = frames.subList(0, keepCount)
        val total = kept.sumOf { it.size }
        val out = ShortArray(total)
        var pos = 0
        for (f in kept) {
            f.copyInto(out, pos)
            pos += f.size
        }
        return out
    }
}
