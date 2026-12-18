package com.example.myassistant.voice

import android.content.Context
import android.util.Log
import com.example.myassistant.BuildConfig
import com.example.myassistant.MyAssistantApp
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class CommandAudioCapture(private val context: Context) {
    suspend fun record(
        onRms: (Float) -> Unit,
        voiceThreshold: Float = 0.012f,
        retainEndSilenceMs: Int = 800,
        startTimeoutMs: Int = 6_000,
        shouldFinish: () -> Boolean = { false },
    ): FloatArray? {
        val stt = (context.applicationContext as MyAssistantApp).container.stt
        stt.prepareForListen()
        val capture = stt.audioCapture
        val samples = FloatArray(SAMPLE_RATE * MAX_DURATION_SECONDS)
        val preRoll = ArrayDeque<FloatArray>(PRE_ROLL_FRAMES)
        var written = 0
        var quietSamples = 0
        var waitedSamples = 0
        var voiceSamples = 0
        var noiseFloor = voiceThreshold * 0.6f
        val startTimeoutSamples = startTimeoutMs * (SAMPLE_RATE / 1000)
        val endSilenceSamples = SAMPLE_RATE * END_SILENCE_MS / 1000
        capture.captureFrames("command_stt", FRAME_SAMPLES, useCommunicationSource = false) { pcm ->
            if (shouldFinish()) return@captureFrames false
            if (pcm.gated) return@captureFrames true
            val frame = pcm.samples
            val count = frame.size
            var energy = 0f
            val normalized = FloatArray(count) { index ->
                val sample = frame[index] / 32768f
                energy += sample * sample
                sample
            }
            val rms = sqrt(energy / count)
            currentCoroutineContext().ensureActive()
            onRms((rms * 8).coerceAtMost(1f))
            val activeThreshold = maxOf(voiceThreshold, noiseFloor * 2.4f)
            val voiced = rms >= activeThreshold
            if (!voiced) {
                noiseFloor = (noiseFloor * 0.94f + rms * 0.06f).coerceAtMost(0.025f)
            } else if (rms < activeThreshold * 1.6f) {
                noiseFloor = (noiseFloor * 0.992f + rms * 0.008f).coerceAtMost(0.025f)
            }
            if (written == 0 && !voiced) {
                if (preRoll.size == PRE_ROLL_FRAMES) preRoll.removeFirst()
                preRoll.addLast(normalized)
                waitedSamples += count
                return@captureFrames waitedSamples < startTimeoutSamples
            }
            while (preRoll.isNotEmpty() && written + preRoll.first().size <= samples.size) {
                val previous = preRoll.removeFirst()
                previous.copyInto(samples, written)
                written += previous.size
            }
            preRoll.clear()
            if (written + count <= samples.size) {
                normalized.copyInto(samples, written)
                written += count
            }
            if (voiced) voiceSamples += count
            quietSamples = if (voiced) 0 else quietSamples + count
            if (quietSamples >= endSilenceSamples) {
                if (voiceSamples >= SAMPLE_RATE / 10) return@captureFrames false
                waitedSamples += written
                written = 0
                quietSamples = 0
                voiceSamples = 0
            }
            written <= samples.size - FRAME_SAMPLES && waitedSamples < startTimeoutSamples
        }
        val retainEndSilenceSamples = retainEndSilenceMs * (SAMPLE_RATE / 1000)
        val end = (written - (quietSamples - retainEndSilenceSamples).coerceAtLeast(0)).coerceIn(0, written)
        if (BuildConfig.DEBUG) {
            val stop = when {
                waitedSamples >= startTimeoutSamples -> "start_timeout"
                quietSamples >= endSilenceSamples -> "silence"
                else -> "duration_limit"
            }
            Log.i("MyAssistant", "command_capture stop=$stop " +
                "captured_ms=${end / (SAMPLE_RATE / 1000)} voiced_ms=${voiceSamples / (SAMPLE_RATE / 1000)}")
        }
        return if (voiceSamples >= SAMPLE_RATE / 10) samples.copyOf(end) else null
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val FRAME_SAMPLES = SAMPLE_RATE / 50
        private const val PRE_ROLL_FRAMES = 18 // 360 ms pre-roll to avoid clipping soft onsets
        private const val END_SILENCE_MS = LocalVoiceChatPolicy.PAUSE_MS
        private const val MAX_DURATION_SECONDS = 12
    }
}
