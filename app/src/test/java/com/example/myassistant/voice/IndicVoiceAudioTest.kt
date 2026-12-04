package com.example.myassistant.voice

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicVoiceAudioTest {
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
}
