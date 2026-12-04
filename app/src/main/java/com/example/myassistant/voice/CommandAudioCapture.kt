package com.example.myassistant.voice

import android.content.Context
import android.media.AudioRecord
import com.example.myassistant.service.VoiceForegroundService
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class CommandAudioCapture(private val context: Context) {
    suspend fun record(
        onRms: (Float) -> Unit,
        voiceThreshold: Float = 0.012f,
        retainEndSilenceMs: Int = 800,
        startTimeoutMs: Int = 6_000,
    ): FloatArray? =
        VoiceForegroundService.withPcmRecorder(context, SAMPLE_RATE, FRAME_SAMPLES, "stt") { recorder ->
            readUtterance(recorder, onRms, voiceThreshold, retainEndSilenceMs, startTimeoutMs)
        }

    private suspend fun readUtterance(
        recorder: AudioRecord,
        onRms: (Float) -> Unit,
        voiceThreshold: Float,
        retainEndSilenceMs: Int,
        startTimeoutMs: Int,
    ): FloatArray? {
        val frame = ShortArray(FRAME_SAMPLES)
        val samples = FloatArray(SAMPLE_RATE * 12)
        val preRoll = ArrayDeque<FloatArray>(10)
        var written = 0
        var quietSamples = 0
        var waitedSamples = 0
        var voiceSamples = 0
        val startTimeoutSamples = startTimeoutMs * (SAMPLE_RATE / 1000)
        while (written <= samples.size - frame.size && waitedSamples < startTimeoutSamples) {
            currentCoroutineContext().ensureActive()
            val count = recorder.read(frame, 0, frame.size, AudioRecord.READ_BLOCKING)
            check(count > 0)
            var energy = 0f
            val normalized = FloatArray(count) { index ->
                val sample = frame[index] / 32768f
                energy += sample * sample
                sample
            }
            val rms = sqrt(energy / count)
            currentCoroutineContext().ensureActive()
            onRms((rms * 8).coerceAtMost(1f))
            val voiced = rms >= voiceThreshold
            if (written == 0 && !voiced) {
                if (preRoll.size == 10) preRoll.removeFirst()
                preRoll.addLast(normalized)
                waitedSamples += count
                continue
            }
            while (preRoll.isNotEmpty()) {
                val previous = preRoll.removeFirst()
                previous.copyInto(samples, written)
                written += previous.size
            }
            normalized.copyInto(samples, written)
            written += count
            if (voiced) voiceSamples += count
            quietSamples = if (voiced) 0 else quietSamples + count
            if (quietSamples >= SAMPLE_RATE * 4 / 5) {
                if (voiceSamples >= SAMPLE_RATE / 10) break
                waitedSamples += written
                written = 0
                quietSamples = 0
                voiceSamples = 0
            }
        }
        val retainEndSilenceSamples = retainEndSilenceMs * (SAMPLE_RATE / 1000)
        val end = written - (quietSamples - retainEndSilenceSamples).coerceAtLeast(0)
        return if (voiceSamples >= SAMPLE_RATE / 10) samples.copyOf(end) else null
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val FRAME_SAMPLES = SAMPLE_RATE / 50
    }
}
