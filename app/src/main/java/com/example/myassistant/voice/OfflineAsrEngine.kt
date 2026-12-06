package com.example.myassistant.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import com.example.myassistant.core.AsrMode
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.CallParser
import com.example.myassistant.nlu.DeviceParser
import com.example.myassistant.nlu.MediaParser
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Pluggable offline ONNX ASR backend contract for Tier 2 (e.g., Moonshine ONNX, IndicConformer ONNX,
 * or Sherpa-ONNX / Qwen3-ASR / Whisper ONNX models staged in app-private storage).
 */
interface OfflineAsrBackend {
    val name: String
    fun supports(languageCode: String): Boolean
    suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String?
}

/**
 * Tier-2 on-device offline ASR engine operating directly on 16 kHz PCM already captured by
 * [AudioCaptureManager] + [VadSegmenter] (zero duplicate AudioRecord instances).
 *
 * Discovers installed local ONNX models automatically:
 * 1. IndicConformer ONNX packs (`files/recognition/<lang>/{nemo80.onnx, model.int8.onnx, vocab.txt}`)
 *    for Telugu (`te`), Odia (`or`), Hindi (`hi`), etc.
 * 2. Moonshine Voice ONNX (`files/wake-word/command-en/` or `files/asr/moonshine/`).
 * 3. Any additional registered Sherpa-ONNX / Whisper / Qwen3-ASR ONNX backend.
 */
class OfflineAsrEngine(
    private val filesDir: File,
    private val extraBackends: List<OfflineAsrBackend> = emptyList(),
) {
    private val inferenceLock = Mutex()
    private val indicBackend = IndicConformerOnnxBackend(filesDir.resolve("recognition"))
    private val moonshineBackend = MoonshineOnnxBackend(
        listOf(
            filesDir.resolve("asr/moonshine"),
            filesDir.resolve("wake-word/command-en"),
        ),
    )

    private val qwenBackend = SherpaQwenAsr(filesDir.resolve("asr/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25"))

    private val whisperBaseBackend = SherpaWhisperAsr(filesDir.resolve("asr/sherpa-onnx-whisper-base"), "base")
    private val whisperBackend = SherpaWhisperAsr(filesDir.resolve("asr/sherpa-onnx-whisper-tiny"))

    private val backends: List<OfflineAsrBackend>
        get() = extraBackends + listOf(indicBackend, qwenBackend, moonshineBackend, whisperBaseBackend, whisperBackend)

    fun hasModelFor(languageCode: String): Boolean =
        backends.any { it.supports(languageCode) }

    suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String? =
        transcribe(samples16k, request, skipMoonshine = false)

    internal suspend fun recoverEnglishCommand(samples: FloatArray): String? {
        val pcm = ShortArray(samples.size) { (samples[it] * 32768f).toInt().toShort() }
        return transcribe(pcm, SpeechRequest(languageCode = "en"), skipMoonshine = true)
    }

    private suspend fun transcribe(
        samples16k: ShortArray,
        request: SpeechRequest,
        skipMoonshine: Boolean,
    ): String? =
        withContext(Dispatchers.IO) {
            if (samples16k.size < MIN_SAMPLES) return@withContext null
            inferenceLock.withLock {
                var commandModelText: String? = null
                for (target in backends) {
                    if (skipMoonshine && target === moonshineBackend) continue
                    if (!target.supports(request.languageCode)) continue
                    currentCoroutineContext().ensureActive()
                    val text = try {
                        Log.i(TAG, "offline_asr start backend=${target.name} samples=${samples16k.size}")
                        target.transcribe(samples16k, request)?.trim()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "offline_asr failed backend=${target.name} type=${e.javaClass.simpleName}")
                        null
                    } catch (e: LinkageError) {
                        Log.w(TAG, "offline_asr native runtime unavailable backend=${target.name}")
                        null
                    }
                    Log.i(TAG, "offline_asr done backend=${target.name} usable=${!text.isNullOrEmpty()}")
                    if (text.isNullOrEmpty()) continue
                    if (target === moonshineBackend &&
                        (whisperBaseBackend.supports(request.languageCode) || whisperBackend.supports(request.languageCode))) {
                        val words = Utterance(text).text
                        val tokenCount = if (words.isEmpty()) 0 else words.split(' ').size
                        val directCommand = request.mode == AsrMode.CODEMIX &&
                            (CallParser.parse(words) != null || DeviceParser.parse(words) != null ||
                                MediaParser.parse(words) != null)
                        val shortYesNo = tokenCount in 1..4 &&
                            (com.example.myassistant.core.YesNo.isYes(words) || com.example.myassistant.core.YesNo.isNo(words))
                        val shortClip = samples16k.size <= 38_400 && tokenCount in 1..3
                        if (!directCommand && !request.confirmation && !shortYesNo && !shortClip) {
                            commandModelText = text
                            continue
                        }
                    }
                    return@withLock text
                }
                commandModelText
            }
        }

    companion object {
        private const val TAG = "OfflineAsrEngine"
        private const val MIN_SAMPLES = 1_600 // 100ms at 16 kHz
    }
}

/**
 * On-device AI4Bharat IndicConformer ONNX backend (Telugu, Odia, Hindi, etc.).
 */
internal class IndicConformerOnnxBackend(private val rootDir: File) : OfflineAsrBackend {
    override val name: String = "indic-conformer-onnx"

    private fun langPrefix(languageCode: String): String =
        languageCode.trim().lowercase().substringBefore('-').substringBefore('_')

    override fun supports(languageCode: String): Boolean {
        val code = langPrefix(languageCode)
        if (code.isEmpty() || code == "en" || code == "auto" || code == "unknown") return false
        val dir = rootDir.resolve(code)
        return REQUIRED_FILES.all { dir.resolve(it).let { f -> f.isFile && f.length() > 0L } }
    }

    override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String? {
        val code = langPrefix(request.languageCode)
        if (!supports(code)) return null
        val pack = rootDir.resolve(code)
        val floats = FloatArray(samples16k.size) { samples16k[it] / 32768f }
        val vocab = pack.resolve("vocab.txt").readLines(Charsets.UTF_8).associate { line ->
            val sep = line.lastIndexOf(' ')
            line.substring(sep + 1).toInt() to line.substring(0, sep)
        }
        val env = OrtEnvironment.getEnvironment()
        return OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(2)
            opts.setInterOpNumThreads(1)
            val shape = longArrayOf(1, floats.size.toLong())
            val lenBuf = LongBuffer.wrap(longArrayOf(floats.size.toLong()))
            env.createSession(pack.resolve("nemo80.onnx").path, opts).use { frontend ->
                OnnxTensor.createTensor(env, FloatBuffer.wrap(floats), shape).use { wave ->
                    OnnxTensor.createTensor(env, lenBuf, longArrayOf(1)).use { length ->
                        frontend.run(mapOf("waveforms" to wave, "waveforms_lens" to length)).use { features ->
                            currentCoroutineContext().ensureActive()
                            val audio = features.get("features").get() as OnnxTensor
                            val featLen = features.get("features_lens").get() as OnnxTensor
                            val frameCount = (featLen.longBuffer.get(0).toInt() + 3) / 4
                            env.createSession(pack.resolve("model.int8.onnx").path, opts).use { encoder ->
                                encoder.run(
                                    mapOf("audio_signal" to audio, "length" to featLen),
                                    setOf("logprobs"),
                                ).use { result ->
                                    val scores = result[0] as OnnxTensor
                                    val outShape = scores.info.shape
                                    val classes = outShape[2].toInt()
                                    val probs = scores.floatBuffer
                                    val bestTokens = IntArray(minOf(frameCount, outShape[1].toInt())) { fi ->
                                        val offset = fi * classes
                                        var best = 0
                                        for (t in 1 until classes) {
                                            if (probs.get(offset + t) > probs.get(offset + best)) best = t
                                        }
                                        best
                                    }
                                    val blank = vocab.entries.single { it.value == "<blk>" }.key
                                    decodeCtcTokens(bestTokens, vocab, blank)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        private val REQUIRED_FILES = listOf("nemo80.onnx", "model.int8.onnx", "vocab.txt")

        internal fun decodeCtcTokens(tokens: IntArray, vocab: Map<Int, String>, blank: Int): String =
            buildString {
                var prev = blank
                for (token in tokens) {
                    if (token != prev && token != blank) {
                        val piece = vocab[token]
                        if (piece != null && piece != "<unk>") append(piece)
                    }
                    prev = token
                }
            }.replace('\u2581', ' ').trim()
    }
}

/**
 * On-device Moonshine ONNX backend for low-latency offline English / auto commands.
 */
internal class MoonshineOnnxBackend(private val candidateDirs: List<File>) : OfflineAsrBackend {
    override val name: String = "moonshine-onnx"

    private fun activeDir(): File? = candidateDirs.firstOrNull { dir ->
        REQUIRED_FILES.all { dir.resolve(it).let { f -> f.isFile && f.length() > 0L } }
    }

    override fun supports(languageCode: String): Boolean {
        val code = languageCode.trim().lowercase().substringBefore('-').substringBefore('_')
        return (code.isEmpty() || code == "en" || code == "auto" || code == "unknown") && activeDir() != null
    }

    override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String? {
        val dir = activeDir() ?: return null
        val floats = FloatArray(samples16k.size) { samples16k[it] / 32768f }
        val waveform = normalizeMoonshineWaveform(floats) ?: return null

        val vocabObj = JSONObject(dir.resolve(TOKENIZER).readText())
            .getJSONObject("model")
            .getJSONObject("vocab")
        val tokens = Array(vocabObj.length()) { "" }
        for (piece in vocabObj.keys()) tokens[vocabObj.getInt(piece)] = piece

        val env = OrtEnvironment.getEnvironment()
        return OrtSession.SessionOptions().use { opts ->
            opts.setIntraOpNumThreads(2)
            opts.setInterOpNumThreads(1)
            env.createSession(dir.resolve(ENCODER).path, opts).use { encoder ->
                env.createSession(dir.resolve(DECODER).path, opts).use { decoder ->
                    val limit = moonshineTokenLimit(waveform.size, MAX_TOKENS)
                    suspend fun recognize(audio: FloatArray): String {
                        val shape = longArrayOf(1, audio.size.toLong())
                        return OnnxTensor.createTensor(env, FloatBuffer.wrap(audio), shape).use { input ->
                            encoder.run(mapOf("input_values" to input)).use { encoded ->
                                decodeGreedy(env, decoder, encoded[0] as OnnxTensor, tokens, limit)
                            }
                        }
                    }
                    val first = recognize(waveform)
                    if (first.isNotBlank()) first else {
                        val padded = FloatArray(waveform.size + 3_200)
                        waveform.copyInto(padded, destinationOffset = 1_600)
                        recognize(padded)
                    }
                }
            }
        }
    }

    private suspend fun decodeGreedy(
        env: OrtEnvironment,
        decoder: OrtSession,
        encoded: OnnxTensor,
        tokens: Array<String>,
        tokenLimit: Int,
    ): String {
        val ids = LongArray(tokenLimit)
        ids[0] = START_TOKEN.toLong()
        val out = StringBuilder()
        var lastToken = -1
        var repeatCount = 0
        for (len in 1 until ids.size) {
            currentCoroutineContext().ensureActive()
            val next = OnnxTensor.createTensor(env, LongBuffer.wrap(ids, 0, len), longArrayOf(1, len.toLong())).use { inp ->
                decoder.run(
                    mapOf("input_ids" to inp, "encoder_hidden_states" to encoded),
                ).use { res ->
                    val logits = res[0] as OnnxTensor
                    val vocabSize = logits.info.shape.last().toInt()
                    val buf = logits.floatBuffer
                    val offset = (len - 1) * vocabSize
                    var best = 0
                    for (t in 1 until vocabSize) {
                        if (buf.get(offset + t) > buf.get(offset + best)) best = t
                    }
                    best
                }
            }
            if (next == END_TOKEN) break
            val piece = tokens.getOrNull(next).orEmpty()
            if (piece.isEmpty() || piece.startsWith("<")) break
            repeatCount = if (next == lastToken) repeatCount + 1 else 1
            lastToken = next
            if (repeatCount >= 4) return ""
            ids[len] = next.toLong()
            out.append(piece)
        }
        return out.toString().replace('\u2581', ' ').trim()
    }

    companion object {
        private const val ENCODER = "encoder_model_int8.onnx"
        private const val DECODER = "decoder_model_int8.onnx"
        private const val TOKENIZER = "tokenizer.json"
        private val REQUIRED_FILES = listOf(ENCODER, DECODER, TOKENIZER)
        private const val START_TOKEN = 1
        private const val END_TOKEN = 2
        private const val MAX_TOKENS = 48
    }
}
