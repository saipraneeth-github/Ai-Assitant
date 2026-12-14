package com.example.myassistant.voice

/** Decode-only signal shaping. It must not turn below-floor input into recognized speech. */
internal object LegacyOfflineDecodeGain {
    private const val maxSamples = 160_000
    private const val clipCeiling = 26_000f

    fun uniformCandidate(raw: ShortArray, original: ShortArray): ShortArray? {
        if (raw.size != original.size || raw.size > maxSamples ||
            !OfflineAsrEngine.hasSufficientSpeechEnergy(original)) return null
        val peak = raw.maxOf { kotlin.math.abs(it.toInt()) }
        if (peak == 0) return null
        val gain = minOf(2f, clipCeiling / peak)
        if (gain < 1.05f) return null
        val normalized = ShortArray(raw.size) { (raw[it] * gain).toInt().toShort() }
        if (OfflineAsrEngine.hasSufficientSpeechEnergy(normalized)) return normalized
        normalized.fill(0)
        return null
    }

    fun originalFrameBoost(raw: ShortArray): ShortArray {
        val out = ShortArray(raw.size)
        val width = AudioCaptureManager.DEFAULT_FRAME_SAMPLES
        for (offset in raw.indices step width) {
            val frame = raw.copyOfRange(offset, minOf(offset + width, raw.size))
            AudioCaptureManager.boostLowLevelSpeech(frame).copyInto(out, destinationOffset = offset)
            frame.fill(0)
        }
        return out
    }
}
