package com.example.myassistant.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import com.example.myassistant.core.SttFailure
import com.example.myassistant.core.SttResult
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Uses the installed Moonshine English model for voice commands on the phone. */
internal class EnglishCommandSpeechRecognizer(context: Context) {
    private val directory = context.filesDir.resolve("wake-word/command-en")
    private val microphone = CommandAudioCapture(context)

    fun isInstalled(): Boolean = listOf(ENCODER, DECODER, TOKENIZER).all {
        directory.resolve(it).let { file -> file.isFile && file.length() > 0 }
    }

    suspend fun listen(onRms: (Float) -> Unit): SttResult? = withContext(Dispatchers.IO) {
        if (!isInstalled()) return@withContext null
        try {
            val audio = microphone.record(
                onRms, voiceThreshold = 0.003f, retainEndSilenceMs = 220, startTimeoutMs = 9_000,
            )
            if (audio == null) {
                Log.i("MyAssistant", "command_capture backend=local status=no_speech")
                return@withContext SttResult.Failure(SttFailure.NO_MATCH)
            }
            val text = withModel(directory) { it.transcribe(audio) }
            Log.i("MyAssistant", "command_capture backend=local status=result usable=${text.isNotBlank()}")
            if (text.isBlank()) SttResult.Failure(SttFailure.NO_MATCH) else SttResult.Text(text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            SttResult.Failure(SttFailure.NO_PERMISSION)
        } catch (e: Exception) {
            Log.i("MyAssistant", "command_capture backend=local status=error type=${e.javaClass.simpleName}")
            SttResult.Failure(SttFailure.OTHER)
        } catch (_: LinkageError) {
            SttResult.Failure(SttFailure.UNAVAILABLE)
        }
    }

    internal suspend fun transcribe(samples: FloatArray): String = withContext(Dispatchers.IO) {
        withModel(directory) { model -> model.transcribe(samples) }
    }

    private suspend fun <T> withModel(directory: File, block: suspend (Model) -> T): T {
        val vocabulary = JSONObject(directory.resolve(TOKENIZER).readText()).getJSONObject("model").getJSONObject("vocab")
        val tokens = Array(vocabulary.length()) { "" }
        for (piece in vocabulary.keys()) tokens[vocabulary.getInt(piece)] = piece
        val env = OrtEnvironment.getEnvironment()
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            options.setInterOpNumThreads(1)
            env.createSession(directory.resolve(ENCODER).path, options).use { encoder ->
                env.createSession(directory.resolve(DECODER).path, options).use { decoder ->
                    block(Model(env, encoder, decoder, tokens))
                }
            }
        }
    }

    private class Model(
        private val env: OrtEnvironment,
        private val encoder: OrtSession,
        private val decoder: OrtSession,
        private val tokens: Array<String>,
    ) {
        suspend fun transcribe(samples: FloatArray): String {
            val peak = samples.maxOfOrNull { abs(it) } ?: return ""
            if (peak == 0f) return ""
            val gain = (0.25f / peak).coerceIn(1f, 5f)
            val waveform = FloatArray(maxOf(samples.size, 8_000))
            for (index in samples.indices) waveform[index] = samples[index] * gain
            val first = recognize(waveform)
            if (first.isNotBlank()) return first
            val padding = 1_600
            val padded = FloatArray(waveform.size + padding * 2)
            waveform.copyInto(padded, destinationOffset = padding)
            return recognize(padded)
        }

        private suspend fun recognize(waveform: FloatArray): String {
            val shape = longArrayOf(1, waveform.size.toLong())
            return OnnxTensor.createTensor(env, FloatBuffer.wrap(waveform), shape).use { input ->
                encoder.run(mapOf("input_values" to input)).use { encoded ->
                    decode(encoded[0] as OnnxTensor)
                }
            }
        }

        private suspend fun decode(encoded: OnnxTensor): String {
            val ids = LongArray(MAX_TOKENS)
            ids[0] = START_TOKEN.toLong()
            val text = StringBuilder()
            for (length in 1 until ids.size) {
                currentCoroutineContext().ensureActive()
                val token = nextToken(encoded, ids, length)
                if (token == END_TOKEN) return text.toString().replace('\u2581', ' ').trim()
                val piece = tokens.getOrNull(token).orEmpty()
                if (piece.isEmpty() || piece.startsWith("<")) return ""
                ids[length] = token.toLong()
                text.append(piece)
            }
            return ""
        }

        private fun nextToken(encoded: OnnxTensor, ids: LongArray, length: Int): Int =
            OnnxTensor.createTensor(env, LongBuffer.wrap(ids, 0, length), longArrayOf(1, length.toLong())).use { input ->
                decoder.run(mapOf("input_ids" to input, "encoder_hidden_states" to encoded), setOf("logits")).use { output ->
                    val logits = output[0] as OnnxTensor
                    val scores = logits.floatBuffer
                    val classes = logits.info.shape.last().toInt()
                    val offset = scores.limit() - classes
                    var best = 0
                    for (candidate in 1 until classes) {
                        if (scores[offset + candidate] > scores[offset + best]) best = candidate
                    }
                    best
                }
            }
    }

    private companion object {
        const val ENCODER = "encoder_model_int8.onnx"
        const val DECODER = "decoder_model_int8.onnx"
        const val TOKENIZER = "tokenizer.json"
        const val START_TOKEN = 1
        const val END_TOKEN = 2
        const val MAX_TOKENS = 48
    }
}
