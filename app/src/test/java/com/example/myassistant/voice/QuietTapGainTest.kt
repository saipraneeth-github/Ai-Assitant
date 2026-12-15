package com.example.myassistant.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietTapGainTest {
    private fun frame(level: Int) = ShortArray(512) { (if (it % 2 == 0) level else -level).toShort() }

    @Test fun quiet_onset_after_room_tone_is_audible_without_boosting_silence_or_normal_frames() {
        val gain = QuietTapGain()
        for (level in listOf(0, 4, 31000)) {
            assertArrayEquals(frame(level), frame(level).also(gain::apply))
        }
        val quiet = frame(45).also(gain::apply)
        assertTrue(quiet.first() > 300 && quiet.first() < 650)
        assertTrue(quiet[1].toInt() == -quiet.first())
    }

    @Test fun constant_low_noise_stops_getting_boosted_and_next_tap_starts_fresh() {
        val gain = QuietTapGain()
        repeat(40) { gain.apply(frame(65)) }
        assertArrayEquals(frame(65), frame(65).also(gain::apply))
        assertTrue(frame(65).also(QuietTapGain()::apply).first() > 65)
    }

    @Test fun decode_gain_preserves_word_levels_and_leaves_near_silence_alone() {
        val gain = QuietTapGain()
        val samples = frame(20) + frame(80)
        gain.prepareDecode(samples)
        assertTrue(samples[512] > 450)
        // Each Short is truncated independently, so 4 * floor(x) can differ from floor(4x) by 0..3.
        assertTrue(samples[512] - 4 * samples[0] in 0..3)
        assertArrayEquals(frame(6), frame(6).also(gain::prepareDecode))
    }
}
