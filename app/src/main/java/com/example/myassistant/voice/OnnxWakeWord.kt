package com.example.myassistant.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Compares openWakeWord audio embeddings with positive and near-miss pronunciation examples. */
internal class OnnxWakeWord private constructor(
    private val environment: OrtEnvironment,
    private val mel: OrtSession,
    private val embedding: OrtSession,
) : AutoCloseable {
    private lateinit var positives: List<FloatArray>
    private lateinit var negatives: List<FloatArray>

    fun matches(samples: ShortArray): Boolean {
        val query = features(samples) ?: return false
        val positive = positives.maxOf { similarity(query, it) }
        val negative = negatives.maxOf { similarity(query, it) }
        return positive >= MIN_SIMILARITY && positive - negative >= MIN_MARGIN
    }

    private fun features(samples: ShortArray): FloatArray? {
        val first = samples.indexOfFirst { abs(it.toInt()) >= TRIM_LEVEL }
        if (first < 0) return null
        val last = samples.indexOfLast { abs(it.toInt()) >= TRIM_LEVEL }
        val start = (first - TRIM_PADDING).coerceAtLeast(0)
        val end = (last + TRIM_PADDING + 1).coerceAtMost(samples.size)
        val count = end - start
        if (count > WINDOW_SAMPLES) return null

        val waveform = FloatArray(WINDOW_SAMPLES)
        val offset = (WINDOW_SAMPLES - count) / 2
        for (index in 0 until count) waveform[offset + index] = samples[start + index].toFloat()
        return OnnxTensor.createTensor(environment, FloatBuffer.wrap(waveform), longArrayOf(1, WINDOW_SAMPLES.toLong())).use { audio ->
            mel.run(mapOf("input" to audio)).use { result ->
                val spectrum = (result[0] as OnnxTensor).floatBuffer
                val windows = 1 + (spectrum.remaining() / MEL_BINS - MEL_WINDOW) / MEL_HOP
                val patchSize = MEL_WINDOW * MEL_BINS
                val patches = FloatArray(windows * patchSize) { index ->
                    val startBin = index / patchSize * MEL_HOP * MEL_BINS
                    spectrum[startBin + index % patchSize] / 10f + 2f
                }
                val shape = longArrayOf(windows.toLong(), MEL_WINDOW.toLong(), MEL_BINS.toLong(), 1)
                OnnxTensor.createTensor(environment, FloatBuffer.wrap(patches), shape).use { input ->
                    embedding.run(mapOf("input_1" to input)).use { output ->
                        val values = (output[0] as OnnxTensor).floatBuffer
                        val vector = FloatArray(values.remaining()).also { values.get(it) }
                        val norm = sqrt(similarity(vector, vector))
                        if (norm <= 0f || !norm.isFinite()) null else FloatArray(vector.size) { vector[it] / norm }
                    }
                }
            }
        }
    }

    private fun similarity(first: FloatArray, second: FloatArray): Float {
        var sum = 0f
        for (index in first.indices) sum += first[index] * second[index]
        return sum
    }

    private suspend fun loadExamples(directory: File): List<FloatArray> {
        val files = directory.listFiles().orEmpty().filter { it.extension == "wav" }.sortedBy { it.name }
        return files.mapNotNull {
            currentCoroutineContext().ensureActive()
            features(readReference(it))
        }.also { check(it.size >= 2) { "Wake phrase examples are missing" } }
    }

    override fun close() {
        try {
            embedding.close()
        } finally {
            mel.close()
        }
    }

    companion object {
        const val DIRECTORY = "wake-word"
        private const val MEL = "melspectrogram.onnx"
        private const val EMBEDDING = "embedding_model.onnx"
        private const val POSITIVE = "wake"
        private const val NEGATIVE = "near-miss"
        private const val MEL_BINS = 32
        private const val MEL_WINDOW = 76
        private const val MEL_HOP = 8
        private const val WINDOW_SAMPLES = 40_000
        private const val TRIM_LEVEL = 100
        private const val TRIM_PADDING = 1_280
        private const val MIN_SIMILARITY = 0.85f
        private const val MIN_MARGIN = 0.007f

        fun isInstalled(directory: File): Boolean =
            listOf(MEL, EMBEDDING).all { directory.resolve(it).isFile } &&
                listOf(POSITIVE, NEGATIVE).all { directory.resolve(it).list()?.isNotEmpty() == true }

        suspend fun open(directory: File): OnnxWakeWord {
            val environment = OrtEnvironment.getEnvironment()
            val detector = OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(1)
                options.setInterOpNumThreads(1)
                val mel = environment.createSession(directory.resolve(MEL).path, options)
                try {
                    OnnxWakeWord(environment, mel, environment.createSession(directory.resolve(EMBEDDING).path, options))
                } catch (e: Throwable) {
                    mel.close()
                    throw e
                }
            }
            try {
                detector.positives = detector.loadExamples(directory.resolve(POSITIVE))
                detector.negatives = detector.loadExamples(directory.resolve(NEGATIVE))
                return detector
            } catch (e: Throwable) {
                detector.close()
                throw e
            }
        }

        /** The installer provides mono PCM WAVs from Windows' offline voices. */
        private fun readReference(file: File): ShortArray {
            require(file.length() in 44..400_000)
            val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            check(data.int == 0x46464952) // RIFF
            data.int // RIFF size
            check(data.int == 0x45564157) // WAVE
            var rate = 0
            while (data.remaining() >= 8) {
                val tag = data.int
                val size = data.int
                check(size in 0..data.remaining())
                val offset = data.position()
                when (tag) {
                    0x20746D66 -> { // fmt
                        check(size >= 16 && data.short.toInt() == 1 && data.short.toInt() == 1)
                        rate = data.int
                        check(rate in 8_000..48_000 && data.getShort(offset + 14).toInt() == 16)
                    }
                    0x61746164 -> { // data
                        check(rate > 0 && size >= 4)
                        val input = ShortArray(size / 2) { data.short }
                        return resample(input, rate)
                    }
                }
                data.position(offset + size + (size and 1))
            }
            error("WAV audio chunk is missing")
        }

        private fun resample(input: ShortArray, rate: Int): ShortArray {
            if (rate == WakeWordAudio.SAMPLE_RATE) return input
            val ratio = rate.toDouble() / WakeWordAudio.SAMPLE_RATE
            return ShortArray((input.size / ratio).toInt()) { index ->
                val position = index * ratio
                val left = position.toInt()
                val right = (left + 1).coerceAtMost(input.lastIndex)
                val fraction = position - left
                (input[left] * (1 - fraction) + input[right] * fraction).toInt().toShort()
            }
        }
    }
}

/** Keep a short pre-roll and only run the model on a bounded candidate containing speech. */
internal class WakeWordAudio {
    private val samples = ShortArray(FRAME_SIZE * 85)
    private val preRoll = ShortArray(FRAME_SIZE * 5)
    private var preRollOffset = 0
    private var preRollLength = 0
    private var length = 0
    private var voicedFrames = 0
    private var quietFrames = 0
    private var lastCandidateEnd = 0
    private var noise = 0.001f

    fun accept(frame: ShortArray): ShortArray? {
        val rms = sqrt(frame.sumOf { it.toDouble() * it } / frame.size) / 32768
        val voiced = rms >= maxOf(0.003, noise * 3.0)
        if (length == 0 && !voiced) {
            noise = (noise * 0.95 + rms * 0.05).toFloat()
            frame.copyInto(preRoll, preRollOffset)
            preRollOffset = (preRollOffset + FRAME_SIZE) % preRoll.size
            preRollLength = minOf(preRollLength + FRAME_SIZE, preRoll.size)
            return null
        }
        if (length == 0) {
            val start = (preRollOffset + preRoll.size - preRollLength) % preRoll.size
            for (index in 0 until preRollLength) samples[index] = preRoll[(start + index) % preRoll.size]
            length = preRollLength
        }
        frame.copyInto(samples, length)
        length += FRAME_SIZE
        if (voiced) voicedFrames++
        quietFrames = if (voiced) 0 else quietFrames + 1
        val ended = quietFrames >= 31 || length == samples.size
        if (!ended && quietFrames != 10) return null

        val end = length - (quietFrames - 3).coerceAtLeast(0) * FRAME_SIZE
        val candidate = if (voicedFrames >= 5 && end > lastCandidateEnd) samples.copyOf(end) else null
        if (candidate != null) lastCandidateEnd = end
        if (ended) {
            length = 0
            voicedFrames = 0
            quietFrames = 0
            lastCandidateEnd = 0
            preRollLength = 0
            preRollOffset = 0
        }
        return candidate
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SIZE = 480
    }
}
