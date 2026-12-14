package com.example.myassistant.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyOfflineDecodeGainTest {
    private fun uniform(raw: ShortArray): ShortArray? =
        LegacyOfflineDecodeGain.uniformCandidate(raw, LegacyOfflineDecodeGain.originalFrameBoost(raw))

    @Test
    fun softSpeechCanUseSteadyGainOnlyIfTheOriginalProductionInputAlreadyPassed() {
        val raw = ShortArray(16_384) { if (it < 512) 500 else 0 }
        val original = LegacyOfflineDecodeGain.originalFrameBoost(raw)
        assertTrue(!OfflineAsrEngine.hasSufficientSpeechEnergy(raw))
        assertTrue(OfflineAsrEngine.hasSufficientSpeechEnergy(original))
        val shaped = checkNotNull(LegacyOfflineDecodeGain.uniformCandidate(raw, original))
        assertEquals(1_000, shaped[0].toInt())
        assertTrue(OfflineAsrEngine.hasSufficientSpeechEnergy(shaped))
        assertNull(LegacyOfflineDecodeGain.uniformCandidate(raw, ShortArray(raw.size)))
    }

    @Test
    fun uniformGainRequiresExistingSpeechEnergyAndNeverTouchesSource() {
        val raw = ShortArray(3_072) { if (it % 2 == 0) 620 else -620 }
        val original = raw.copyOf()
        val normalized = checkNotNull(uniform(raw))
        assertTrue(normalized.indices.all { normalized[it] == (2 * original[it]).toShort() })
        assertArrayEquals(original, raw)
        assertNull(uniform(ShortArray(8_192)))
        assertNull(uniform(ShortArray(8_192) { 80 }))
        assertNull(uniform(ShortArray(160_001) { 600 }))
    }

    @Test
    fun gainCannotClipLargePeaksAndDoesNotBoostAlreadyLoudSpeech() {
        val raw = ShortArray(3_072) { if (it % 2 == 0) 17_000 else -17_000 }
        val normalized = checkNotNull(uniform(raw))
        assertTrue(normalized.maxOf { kotlin.math.abs(it.toInt()) } <= 26_000)
        assertNull(uniform(ShortArray(3_072) { 30_000 }))
    }

    @Test
    fun reconstructsOldPerFrameBoostForFallback() {
        val raw = ShortArray(AudioCaptureManager.DEFAULT_FRAME_SAMPLES * 2) {
            if (it < AudioCaptureManager.DEFAULT_FRAME_SAMPLES) 500 else 3_000
        }
        val expected = raw.copyOfRange(0, 512).let(AudioCaptureManager::boostLowLevelSpeech) +
            raw.copyOfRange(512, 1024).let(AudioCaptureManager::boostLowLevelSpeech)
        assertArrayEquals(expected, LegacyOfflineDecodeGain.originalFrameBoost(raw))
        assertEquals(500, raw[0].toInt())
    }
}
