package com.example.myassistant.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class IndicSpeechRecognizer(private val context: Context) {
    private val directory = context.filesDir.resolve("recognition")
    private val commandAudio = CommandAudioCapture(context)
    private val turnLock = Mutex()

    fun isInstalled(language: String): Boolean {
        if (language !in SUPPORTED_LANGUAGES) return false
        val pack = directory.resolve(language)
        return listOf("nemo80.onnx", "model.int8.onnx", "vocab.txt").all {
            pack.resolve(it).let { file -> file.isFile && file.length() > 0 }
        }
    }

    suspend fun listen(language: String, onRms: (Float) -> Unit): SttResult = withContext(Dispatchers.IO) {
        turnLock.withLock {
            if (!isInstalled(language)) return@withLock SttResult.Failure(SttFailure.UNAVAILABLE)
            try {
                val samples = commandAudio.record(onRms) ?: return@withLock SttResult.Failure(SttFailure.NO_MATCH)
                val text = try {
                    if (language == "te") {
                        val pcm = ShortArray(samples.size) { (samples[it] * 32768f).toInt().coerceIn(-32768, 32767).toShort() }
                        try {
                            IndicConformerOnnxBackend(directory).transcribeChecked(
                                pcm, com.example.myassistant.core.SpeechRequest(languageCode = language, preferOffline = true),
                            ).orEmpty()
                        } finally {
                            pcm.fill(0)
                        }
                    } else transcribe(language, samples)
                } finally {
                    samples.fill(0f)
                }
                if (text.isEmpty()) SttResult.Failure(SttFailure.NO_MATCH) else SttResult.Text(text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                SttResult.Failure(SttFailure.NO_PERMISSION)
            } catch (_: Exception) {
                SttResult.Failure(SttFailure.OTHER)
            } catch (_: LinkageError) {
                SttResult.Failure(SttFailure.UNAVAILABLE)
            }
        }
    }

    internal suspend fun transcribe(language: String, samples: FloatArray): String = withContext(Dispatchers.IO) {
        require(language in SUPPORTED_LANGUAGES)
        val pack = directory.resolve(language)
        val vocabulary = pack.resolve("vocab.txt").readLines(Charsets.UTF_8).associate { line ->
            val separator = line.lastIndexOf(' ')
            line.substring(separator + 1).toInt() to line.substring(0, separator)
        }
        val environment = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            options.setInterOpNumThreads(1)
            val waveformShape = longArrayOf(1, samples.size.toLong())
            val sampleCount = LongBuffer.wrap(longArrayOf(samples.size.toLong()))
            environment.createSession(pack.resolve("nemo80.onnx").path, options).use { frontend ->
                OnnxTensor.createTensor(environment, FloatBuffer.wrap(samples), waveformShape).use { waveform ->
                    OnnxTensor.createTensor(environment, sampleCount, longArrayOf(1)).use { length ->
                        frontend.run(mapOf("waveforms" to waveform, "waveforms_lens" to length)).use { features ->
                            decode(pack.resolve("model.int8.onnx").path, environment, options, features, vocabulary)
                        }
                    }
                }
            }
        }
    }

    private suspend fun decode(
        modelPath: String,
        environment: OrtEnvironment,
        options: OrtSession.SessionOptions,
        features: OrtSession.Result,
        vocabulary: Map<Int, String>,
    ): String {
        currentCoroutineContext().ensureActive()
        val audio = features.get("features").get() as OnnxTensor
        val length = features.get("features_lens").get() as OnnxTensor
        val frameCount = (length.longBuffer.get(0).toInt() + 3) / 4
        return environment.createSession(modelPath, options).use { encoder ->
            currentCoroutineContext().ensureActive()
            encoder.run(mapOf("audio_signal" to audio, "length" to length), setOf("logprobs")).use { result ->
                currentCoroutineContext().ensureActive()
                val scores = result[0] as OnnxTensor
                val shape = scores.info.shape
                check(shape.size == 3 && shape[0] == 1L)
                val classes = shape[2].toInt()
                val probabilities = scores.floatBuffer
                val bestTokens = IntArray(minOf(frameCount, shape[1].toInt())) { frameIndex ->
                    val offset = frameIndex * classes
                    var best = 0
                    for (token in 1 until classes) {
                        if (probabilities.get(offset + token) > probabilities.get(offset + best)) best = token
                    }
                    best
                }
                val blank = vocabulary.entries.single { it.value == "<blk>" }.key
                decodeIndicTokens(bestTokens, vocabulary, blank)
            }
        }
    }

    companion object {
        private val SUPPORTED_LANGUAGES = setOf("te", "or")
    }
}

internal fun decodeIndicTokens(tokens: IntArray, vocabulary: Map<Int, String>, blank: Int): String =
    buildString {
        var previous = blank
        for (token in tokens) {
            if (token != previous && token != blank) {
                val piece = vocabulary[token]
                if (piece != null && piece != "<unk>") append(piece)
            }
            previous = token
        }
    }.replace('\u2581', ' ').trim()
