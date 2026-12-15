package com.example.myassistant.voice

import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** First emitted wordpiece on the 10 ms frontend / 4x CTC subsampling time grid. */
internal data class IndicDecoded(val text: String, val firstTokenFrame: Int)

/** A narrow retry for a voiced beginning the dedicated recognizer did not represent. */
internal object IndicLeadingSpeechRecovery {
    private const val CTC_FRAME_SAMPLES = 640 // 40 ms at 16 kHz
    private const val MIN_GAP_FRAMES = 14
    private const val MIN_VOICED_PREFIX = 8
    private const val TRIM_FRAME_SAMPLES = 160
    private const val KEPT_LEADING_SAMPLES = 1_600 // 100 ms of context before detected audio

    suspend fun decode(samples: FloatArray, recognize: suspend (FloatArray) -> IndicDecoded): String? {
        val first = recognize(samples)
        currentCoroutineContext().ensureActive()
        if (!hasUnrecognizedLeadingSpeech(samples, first.firstTokenFrame)) return first.text
        if (normalized(first.text).length < MIN_SUFFIX_LENGTH) return null
        val trimmed = trimLeadingQuiet(samples) ?: return null
        return try {
            currentCoroutineContext().ensureActive()
            val retry = recognize(trimmed)
            currentCoroutineContext().ensureActive()
            if (!hasUnrecognizedLeadingSpeech(trimmed, retry.firstTokenFrame) &&
                restoresMissingPrefix(first.text, retry.text)
            ) retry.text else null
        } finally {
            trimmed.fill(0f)
        }
    }

    internal fun hasUnrecognizedLeadingSpeech(samples: FloatArray, firstTokenFrame: Int): Boolean {
        val completeFrames = samples.size / CTC_FRAME_SAMPLES
        if (firstTokenFrame !in MIN_GAP_FRAMES..completeFrames) return false
        val levels = DoubleArray(completeFrames) { frame ->
            rms(samples, frame * CTC_FRAME_SAMPLES, CTC_FRAME_SAMPLES)
        }
        val threshold = maxOf(0.014, (levels.maxOrNull() ?: 0.0) * 0.15)
        val onset = levels.indexOfFirst { it >= threshold }
        if (onset < 0 || firstTokenFrame - onset < MIN_GAP_FRAMES) return false
        return (onset until firstTokenFrame).count { levels[it] >= threshold } >= MIN_VOICED_PREFIX
    }

    internal fun trimLeadingQuiet(samples: FloatArray): FloatArray? {
        if (samples.size < TRIM_FRAME_SAMPLES) return null
        val floor = maxOf(0.013, rms(samples, 0, samples.size) * 0.30)
        for (offset in 0..samples.size - TRIM_FRAME_SAMPLES step TRIM_FRAME_SAMPLES) {
            if (rms(samples, offset, TRIM_FRAME_SAMPLES) < floor) continue
            val trim = offset - KEPT_LEADING_SAMPLES
            // No unbounded trimming on room noise, long pauses, or a faulty audio route.
            return if (trim in TRIM_FRAME_SAMPLES..16_000) samples.copyOfRange(trim, samples.size) else null
        }
        return null
    }

    private const val MIN_SUFFIX_LENGTH = 6
    private fun normalized(text: String) = text.lowercase().filterNot {
        it.isWhitespace() || Character.getType(it) in 20..24
    }

    internal fun restoresMissingPrefix(original: String, retry: String): Boolean {
        val before = normalized(original)
        val after = normalized(retry)
        val additional = after.length - before.length
        if (before.length < MIN_SUFFIX_LENGTH || additional !in 3..40 || !after.endsWith(before)) return false
        // Indic subwords can legitimately join across the cut. For mixed turns also
        // preserve English/numeric tokens: never merge a name or prepend digits to a time.
        val tokens = latinOrNumber.findAll(original.lowercase()).map { it.value }.toList()
        if (tokens.isEmpty()) return true
        return latinOrNumber.findAll(retry.lowercase()).map { it.value }.toList().takeLast(tokens.size) == tokens
    }

    // Keep time, decimal and signed values intact even when punctuation is ignored above.
    private val latinOrNumber = Regex("""[+-]?\p{N}+(?:[.,:/-]\p{N}+)+|[+-]?[a-z\p{N}]+""")

    private fun rms(samples: FloatArray, start: Int, count: Int): Double {
        var energy = 0.0
        for (i in start until start + count) {
            val value = samples[i].toDouble()
            energy += value * value
        }
        return sqrt(energy / count)
    }
}
