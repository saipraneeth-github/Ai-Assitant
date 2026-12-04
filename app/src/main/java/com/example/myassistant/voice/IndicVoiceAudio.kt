package com.example.myassistant.voice

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Inverts the vocoder's real and imaginary frequency bins with a periodic Hann window. */
internal class IndicVoiceAudio(private val fftSize: Int, private val hop: Int, private val padding: String) {
    init {
        require(fftSize in 128..2048 && Integer.bitCount(fftSize) == 1)
        require(hop in 1..fftSize && padding in setOf("same", "center"))
    }

    private val half = fftSize / 2
    private val window = DoubleArray(fftSize) { 0.5 - 0.5 * cos(2 * PI * it / fftSize) }
    private val cosines = DoubleArray(half) { cos(2 * PI * it / fftSize) }
    private val sines = DoubleArray(half) { sin(2 * PI * it / fftSize) }
    private val reversed = IntArray(fftSize) {
        Integer.reverse(it) ushr (32 - Integer.numberOfTrailingZeros(fftSize))
    }

    fun pcm(real: FloatArray, imaginary: FloatArray, frames: Int): ShortArray {
        require(real.size == (half + 1) * frames && real.size == imaginary.size)
        val length = fftSize + hop * (frames - 1)
        val samples = DoubleArray(length)
        val weights = DoubleArray(length)
        val re = DoubleArray(fftSize)
        val im = DoubleArray(fftSize)
        for (frame in 0 until frames) {
            for (bin in 0..half) {
                val value = bin * frames + frame
                re[reversed[bin]] = real[value].toDouble()
                im[reversed[bin]] = if (bin == 0 || bin == half) 0.0 else imaginary[value].toDouble()
                if (bin in 1 until half) {
                    val mirror = reversed[fftSize - bin]
                    re[mirror] = real[value].toDouble()
                    im[mirror] = -imaginary[value].toDouble()
                }
            }
            inverseButterflies(re, im)
            val start = frame * hop
            for (index in window.indices) {
                samples[start + index] += re[index] * window[index] / fftSize
                weights[start + index] += window[index] * window[index]
            }
        }
        val pad = if (padding == "center") half else (fftSize - hop) / 2
        return ShortArray(length - 2 * pad) { index ->
            val source = index + pad
            val value = samples[source] / weights[source].coerceAtLeast(1e-11)
            (value.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
    }

    private fun inverseButterflies(re: DoubleArray, im: DoubleArray) {
        var span = 2
        while (span <= fftSize) {
            val offset = span / 2
            for (start in 0 until fftSize step span) {
                for (index in 0 until offset) {
                    val left = start + index
                    val right = left + offset
                    val angle = index * (fftSize / span)
                    val real = re[right] * cosines[angle] - im[right] * sines[angle]
                    val imaginary = re[right] * sines[angle] + im[right] * cosines[angle]
                    re[right] = re[left] - real
                    im[right] = im[left] - imaginary
                    re[left] += real
                    im[left] += imaginary
                }
            }
            span *= 2
        }
    }
}
