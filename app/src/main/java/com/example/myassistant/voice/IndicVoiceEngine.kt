package com.example.myassistant.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.audiofx.LoudnessEnhancer
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.Random
import kotlin.math.ceil
import kotlin.math.exp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Plays voice packs staged under the application's private files/voices directory. */
internal class IndicVoiceEngine(
    private val directory: File,
    private val audioSink: (suspend (ShortArray, Int) -> Boolean)? = null,
) {
    private val mutex = Mutex()

    fun isInstalled(language: String): Boolean {
        if (language !in SUPPORTED_LANGUAGES) return false
        val pack = directory.resolve(language)
        return pack.resolve("config.json").isFile && GRAPH_NAMES.all { pack.resolve("onnx/$it.onnx").isFile }
    }

    suspend fun speak(text: String, language: String, rate: Float = 1f): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!isInstalled(language) || text.isBlank()) return@withLock false
            try {
                val pack = directory.resolve(language)
                val config = JSONObject(pack.resolve("config.json").readText())
                require(config.getString("language") == language)
                val tokenizer = IndicVoiceText(config.getJSONObject("vocab"), language)
                val chunks = tokenizer.encode(text)
                if (chunks.isEmpty()) return@withLock false
                val environment = OrtEnvironment.getEnvironment()
                OrtSession.SessionOptions().use { options ->
                    options.setIntraOpNumThreads(2)
                    options.setInterOpNumThreads(1)
                    environment.createSession(pack.resolve("onnx/text_encoder.onnx").path, options).use { encoder ->
                        environment.createSession(pack.resolve("onnx/flow_decoder.onnx").path, options).use { decoder ->
                            environment.createSession(pack.resolve("onnx/vocoder.onnx").path, options).use { vocoder ->
                                val model = IndicVoiceSynthesis(config, environment, encoder, decoder, vocoder, rate)
                                for (tokens in chunks) {
                                    currentCoroutineContext().ensureActive()
                                    val samples = model.synthesize(tokens)
                                    val rendered = audioSink?.invoke(samples, model.sampleRate) ?: play(samples, model.sampleRate)
                                    if (!rendered) return@withLock false
                                    if (chunks.size > 1) delay(120)
                                }
                            }
                        }
                    }
                }
                true
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            } catch (_: LinkageError) {
                false
            }
        }
    }

    private suspend fun play(rawSamples: ShortArray, sampleRate: Int): Boolean {
        if (rawSamples.isEmpty()) return false
        val samples = amplifySpeechPcm(rawSamples)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setSampleRate(sampleRate).build(),
            )
            .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        val enhancer = run {
            var created: LoudnessEnhancer? = null
            try {
                created = LoudnessEnhancer(track.audioSessionId)
                created.setTargetGain(800) // +8 dB hardware loudness boost for vocoder TTS clarity on speakerphone
                created.enabled = true
                created
            } catch (_: Exception) {
                runCatching { created?.release() }
                null
            }
        }
        try {
            track.setVolume(AudioTrack.getMaxVolume())
            if (track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING) != samples.size) return false
            track.play()
            val durationMs = samples.size * 1_000L / sampleRate
            return withTimeoutOrNull(durationMs + 2_000) {
                while (track.playbackHeadPosition < samples.size) delay(20)
                true
            } ?: false
        } finally {
            runCatching { enhancer?.release() }
            runCatching { track.stop() }
            track.release()
        }
    }

    private companion object {
        val SUPPORTED_LANGUAGES = setOf("or", "bn", "hi", "te", "ta", "kn", "en", "ml")
        val GRAPH_NAMES = listOf("text_encoder", "flow_decoder", "vocoder")
    }
}

/**
 * Normalizes and boosts low-amplitude neural vocoder speech up to ~90% full-scale while
 * soft-limiting peaks so translated Indic speech sounds clear and loud on device speakers.
 */
internal fun amplifySpeechPcm(samples: ShortArray): ShortArray {
    if (samples.isEmpty()) return samples
    var peak = 0
    var sumSq = 0.0
    for (s in samples) {
        val v = kotlin.math.abs(s.toInt())
        if (v > peak) peak = v
        val f = s / 32768.0
        sumSq += f * f
    }
    if (peak < 64) return samples
    val rms = kotlin.math.sqrt(sumSq / samples.size)
    val peakGain = (0.92 * Short.MAX_VALUE) / peak
    val rmsGain = if (rms > 1e-4) 0.24 / rms else peakGain
    val gain = maxOf(peakGain, minOf(rmsGain, peakGain * 1.8)).coerceIn(1.0, 6.0)
    return ShortArray(samples.size) { i ->
        val scaled = (samples[i] / 32768.0) * gain
        val limited = if (kotlin.math.abs(scaled) > 0.85) {
            kotlin.math.tanh(scaled)
        } else {
            scaled
        }
        (limited.coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
    }
}

internal fun voiceStretch(base: Double, rate: Float): Double =
    base / (if (rate.isFinite()) rate.coerceIn(0.6f, 1.5f) else 1f)

/** Android port of the published Indic Tiny TTS ONNX inference stages. */
private class IndicVoiceSynthesis(
    config: JSONObject,
    private val environment: OrtEnvironment,
    private val encoder: OrtSession,
    private val decoder: OrtSession,
    private val vocoder: OrtSession,
    rate: Float,
) {
    val sampleRate = config.getInt("sample_rate")
    private val features = config.getJSONObject("model_cfg").getInt("n_feats")
    private val melStats = config.getJSONArray("mel_stats")
    private val mean = melStats.getDouble(0).toFloat()
    private val deviation = melStats.getDouble(1).toFloat()
    private val synthesis = config.getJSONObject("synthesis")
    private val steps = synthesis.getInt("n_timesteps").also { require(it in 1..20) }
    private val temperature = synthesis.getDouble("temperature").toFloat()
    private val voice = config.getJSONObject("voices").getString(config.getString("default_voice"))
    private val stretch = voiceStretch(synthesis.getJSONObject("length_scale").optDouble(voice, 1.0), rate)
    private val ids = config.getJSONObject("ids")
    private val language = ids.getLong("language")
    private val speaker = ids.getJSONObject("speakers").getLong(voice)
    private val style = ids.getJSONObject("styles").getLong(synthesis.getString("style"))
    private val head = config.getJSONObject("vocoder").getJSONObject("head")
    private val audio = IndicVoiceAudio(head.getInt("n_fft"), head.getInt("hop_length"), head.getString("padding"))

    suspend fun synthesize(tokens: LongArray): ShortArray {
        val tokenCount = tokens.size
        val (tokenMel, logDuration, conditioning) = encode(tokens)
        val ends = DoubleArray(tokenCount)
        var duration = 0.0
        for (index in ends.indices) {
            duration += ceil(exp(logDuration[index].toDouble())) * stretch
            ends[index] = duration
        }
        // Compress the complete alignment if a slower rate would exceed the decoder cap.
        if (duration > 2400.0) {
            val factor = 2400.0 / duration
            for (index in ends.indices) ends[index] *= factor
        }
        val frames = duration.toInt().coerceIn(5, 2400)
        val paddedFrames = (frames + 1) / 2 * 2
        val frameTokens = IntArray(frames)
        var token = 0
        for (frame in frameTokens.indices) {
            while (token < tokenCount - 1 && ends[token] <= frame) token++
            frameTokens[frame] = token
        }
        val expanded = FloatArray(features * paddedFrames)
        for (channel in 0 until features) {
            for (frame in 0 until frames) {
                expanded[channel * paddedFrames + frame] = tokenMel[channel * tokenCount + frameTokens[frame]]
            }
        }

        val generated = decode(expanded, conditioning, frames, paddedFrames)
        val mel = FloatArray(features * frames) { index ->
            generated[(index / frames) * paddedFrames + index % frames] * deviation + mean
        }
        currentCoroutineContext().ensureActive()
        val (real, imaginary) = runGraph(vocoder) {
            floats("mel", mel, 1, features.toLong(), frames.toLong())
        }
        return audio.pcm(real, imaginary, frames)
    }

    private fun encode(tokens: LongArray) = runGraph(encoder) {
        longs("tokens", tokens, 1, tokens.size.toLong())
        longs("token_lengths", longArrayOf(tokens.size.toLong()), 1)
        longs("language", longArrayOf(language), 1)
        longs("speaker", longArrayOf(speaker), 1)
        longs("style", longArrayOf(style), 1)
    }

    private suspend fun decode(mean: FloatArray, conditioning: FloatArray, frames: Int, paddedFrames: Int): FloatArray {
        val mask = FloatArray(paddedFrames) { if (it < frames) 1f else 0f }
        val random = Random()
        val value = FloatArray(mean.size) { random.nextGaussian().toFloat() * temperature }
        val shape = paddedFrames.toLong()
        repeat(steps) { step ->
            currentCoroutineContext().ensureActive()
            val (velocity) = runGraph(decoder) {
                floats("x", value, 1, features.toLong(), shape)
                floats("mask", mask, 1, 1, shape)
                floats("mu", mean, 1, features.toLong(), shape)
                floats("t", floatArrayOf(step.toFloat() / steps), 1)
                floats("cond", conditioning, 1, conditioning.size.toLong())
            }
            for (index in value.indices) value[index] += velocity[index] / steps
        }
        return value
    }

    private fun runGraph(session: OrtSession, fill: InputTensors.() -> Unit): List<FloatArray> =
        InputTensors(environment).use { inputs ->
            inputs.fill()
            session.run(inputs.tensors).use { result ->
                List(result.size()) { index ->
                    val buffer = (result[index] as OnnxTensor).floatBuffer
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
            }
        }

    private class InputTensors(private val environment: OrtEnvironment) : AutoCloseable {
        val tensors = linkedMapOf<String, OnnxTensor>()

        fun floats(name: String, values: FloatArray, vararg shape: Long) {
            tensors[name] = OnnxTensor.createTensor(environment, FloatBuffer.wrap(values), shape)
        }

        fun longs(name: String, values: LongArray, vararg shape: Long) {
            tensors[name] = OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape)
        }

        override fun close() {
            tensors.values.forEach(OnnxTensor::close)
        }
    }
}
