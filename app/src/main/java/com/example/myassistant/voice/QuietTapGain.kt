package com.example.myassistant.voice

import kotlin.math.abs

/** Condition a disposable detection frame. Keep original PCM for one uniform gain after speech. */
internal class QuietTapGain {
    private var floor = 0.00025f

    fun apply(samples: ShortArray) {
        if (samples.isEmpty()) return
        val rms = EnergyVadScorer.computeRawRms(samples)
        if (rms >= 0.004f) {
            AudioCaptureManager.boostLowLevelSpeech(samples)
            return
        }
        val threshold = maxOf(0.00055f, floor * 2.5f)
        // Follow persistent room noise slowly, and recover quickly in quieter gaps.
        floor += (rms - floor) * if (rms > floor) 0.025f else 0.20f
        if (rms < threshold) return
        val peak = samples.maxOf { abs(it.toInt()) }
        val gain = minOf(14f, 0.012f / rms, 26000f / peak)
        if (gain <= 1f) return
        for (i in samples.indices) samples[i] = (samples[i] * gain).toInt().toShort()
    }

    fun prepareDecode(samples: ShortArray) {
        // Only called after Silero has accepted a contiguous speech segment.
        val rms = EnergyVadScorer.computeRawRms(samples)
        if (rms < 0.00028f || rms >= 0.035f) return
        val peak = samples.maxOf { abs(it.toInt()) }
        if (peak < 70) return
        val gain = minOf(24f, 0.032f / rms, 26000f / peak)
        if (gain <= 1f) return
        for (i in samples.indices) samples[i] = (samples[i] * gain).toInt().toShort()
    }
}
