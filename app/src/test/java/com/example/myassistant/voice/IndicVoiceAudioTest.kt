package com.example.myassistant.voice

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicVoiceAudioTest {
    @Test fun playback_rate_scales_duration_without_changing_the_base_voice() {
        assertEquals(1.25, voiceStretch(1.25, 1f), 0.0001)
        assertEquals(1.25, voiceStretch(1.25, Float.NaN), 0.0001)
        assertEquals(2.5, voiceStretch(1.0, 0.6f) / voiceStretch(1.0, 1.5f), 0.0001)
    }

    @Test fun reconstructs_a_windowed_waveform_across_frames() {
        val size = 128
        val hop = 32
        val frames = 5
        val real = FloatArray((size / 2 + 1) * frames)
        val imaginary = FloatArray(real.size)
        for (bin in 0..size / 2) {
            for (frame in 0 until frames) {
                for (index in 0 until size) {
                    val angle = 2 * PI * bin * index / size
                    val signal = sin(2 * PI * 5 * (index + frame * hop) / size) / 2
                    val window = 0.5 - 0.5 * cos(2 * PI * index / size)
                    real[bin * frames + frame] += (cos(angle) * signal * window).toFloat()
                    imaginary[bin * frames + frame] -= (sin(angle) * signal * window).toFloat()
                }
            }
        }
        val samples = IndicVoiceAudio(size, hop, "center").pcm(real, imaginary, frames)
        assertEquals(hop * (frames - 1), samples.size)
        assertTrue(samples.indices.all { index ->
            val expected = sin(2 * PI * 5 * (index + size / 2) / size) / 2 * Short.MAX_VALUE
            abs(samples[index] - expected) < 2
        })
    }

    @Test fun amplify_speech_pcm_boosts_quiet_vocoder_audio_without_clipping() {
        val quiet = ShortArray(200) { i -> (sin(2 * PI * i / 20) * 3200).toInt().toShort() }
        val boosted = amplifySpeechPcm(quiet)
        val quietPeak = quiet.maxOf { abs(it.toInt()) }
        val boostedPeak = boosted.maxOf { abs(it.toInt()) }
        assertTrue(boostedPeak > quietPeak * 2)
        assertTrue(boostedPeak <= Short.MAX_VALUE)
    }
}
