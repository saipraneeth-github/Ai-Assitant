package com.example.myassistant.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import com.example.myassistant.BuildConfig
import com.example.myassistant.core.AsrMode
import com.example.myassistant.core.SpeechRequest
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.CallParser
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

    // Deliberately not bundled or considered in release builds. Stage a complete paired pack
    // to compare the higher-precision acoustic encoder on one local English turn at a time.
    private val englishEncoderTrial = if (BuildConfig.DEBUG) MoonshineOnnxBackend(
        listOf(filesDir.resolve("asr/moonshine-encoder-trial")),
        precision = MoonshinePrecision.FP32_ENCODER,
    ) else null

    private val qwenBackend = SherpaQwenAsr(filesDir.resolve("asr/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25"))

    private val whisperBaseBackend = SherpaWhisperAsr(filesDir.resolve(EnglishPack.PATH), "base")
    private val whisperBackend = SherpaWhisperAsr(filesDir.resolve("asr/sherpa-onnx-whisper-tiny"))

    private val backends: List<OfflineAsrBackend>
        get() = extraBackends + listOf(indicBackend, qwenBackend, whisperBaseBackend, whisperBackend, moonshineBackend)

    fun hasModelFor(languageCode: String): Boolean =
        backends.any { it.supports(languageCode) }

    suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String? =
        transcribe(samples16k, request, skipMoonshine = false)

    /** One guarded trial of the existing Whisper Base on uniformly conditioned PCM. */
    internal suspend fun transcribeUniformEnglishFallback(samples16k: ShortArray, request: SpeechRequest): String? =
        transcribe(samples16k, request, skipMoonshine = true, primaryOnly = whisperBaseBackend)

    internal fun hasLocalVoiceChatModel(language: String, model: LocalVoiceChatModel): Boolean = when (model) {
        LocalVoiceChatModel.ENGLISH_GENERAL -> hasModelFor(language)
        LocalVoiceChatModel.INDIC_DEDICATED -> indicBackend.supports(language)
    }

    /** An explicitly selected Indic preview must not fall through to a different model. */
    internal suspend fun transcribeLocalVoiceChat(samples16k: ShortArray, request: SpeechRequest): String? =
        when (LocalVoiceChatPolicy.modelFor(request.languageCode)) {
            LocalVoiceChatModel.ENGLISH_GENERAL -> transcribe(samples16k, request)
            LocalVoiceChatModel.INDIC_DEDICATED ->
                transcribe(samples16k, request, skipMoonshine = true, primaryOnly = indicBackend)
            null -> null
        }

    internal suspend fun recoverEnglishCommand(samples: FloatArray): String? {
        val pcm = ShortArray(samples.size) { (samples[it] * 32768f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort() }
        return try {
            transcribe(pcm, SpeechRequest(languageCode = "en"), skipMoonshine = true)
        } finally {
            pcm.fill(0)
        }
    }

    private suspend fun transcribe(
        samples16k: ShortArray,
        request: SpeechRequest,
        skipMoonshine: Boolean,
        primaryOnly: OfflineAsrBackend? = null,
    ): String? =
        withContext(Dispatchers.IO) {
            if (!hasSufficientSpeechEnergy(samples16k)) {
                Log.i(TAG, "offline_asr skipped: insufficient speech energy samples=${samples16k.size}")
                return@withContext null
            }
            val durationMs = samples16k.size * 1000L / 16_000L
            inferenceLock.withLock {
                val ordered = when {
                    primaryOnly != null -> listOf(primaryOnly)
                    request.confirmation && !skipMoonshine ->
                        extraBackends + listOf(indicBackend, moonshineBackend, qwenBackend, whisperBaseBackend, whisperBackend)
                    prefersEnglishSpeechModel(request, durationMs, skipMoonshine) ->
                        extraBackends + listOfNotNull(englishEncoderTrial, moonshineBackend,
                            qwenBackend, whisperBaseBackend, whisperBackend)
                    else -> backends
                }
                suspend fun decode(target: OfflineAsrBackend): String? {
                    if (!target.supports(request.languageCode)) return null
                    currentCoroutineContext().ensureActive()
                    val pack = when {
                        target === englishEncoderTrial -> " pack=english_encoder_trial"
                        target === moonshineBackend -> " pack=${moonshineBackend.diagnosticPackSlot()}"
                        else -> ""
                    }
                    var failure: String? = null
                    val raw = try {
                        Log.i(TAG, "offline_asr start backend=${target.name} samples=${samples16k.size}$pack")
                        val decoded = if (primaryOnly === indicBackend && target === indicBackend) {
                            indicBackend.transcribeChecked(samples16k, request)
                        } else {
                            target.transcribe(samples16k, request)
                        }
                        decoded?.trim()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failure = "decoder_error"
                        Log.w(TAG, "offline_asr failed backend=${target.name}$pack type=${e.javaClass.simpleName}")
                        null
                    } catch (_: LinkageError) {
                        failure = "native_unavailable"
                        Log.w(TAG, "offline_asr native runtime unavailable backend=${target.name}$pack")
                        null
                    }
                    val cleaned = sanitizeTranscript(raw, request.languageCode, durationMs, request.confirmation)
                    val status = failure ?: when {
                        raw.isNullOrBlank() -> "blank"
                        cleaned.isNullOrEmpty() -> "rejected"
                        else -> "usable"
                    }
                    // Metadata only: never log a transcript, asset filename, or directory.
                    Log.i(TAG, "offline_asr done backend=${target.name} usable=${!cleaned.isNullOrEmpty()} status=$status$pack")
                    return cleaned
                }

                val checkCommandDecoder = !skipMoonshine && !request.confirmation &&
                    request.mode == AsrMode.CODEMIX && durationMs <= SHORT_COMMAND_MS &&
                    request.languageCode.substringBefore('-').substringBefore('_').equals("en", true)
                var attemptedMoonshine = false
                for (target in ordered) {
                    if (skipMoonshine && target === moonshineBackend) continue
                    if (target === moonshineBackend) attemptedMoonshine = true
                    val cleaned = decode(target) ?: continue
                    // Compare only when the general decoder independently heard a short call
                    // to a named person. The call skill confirms that recipient before dialing.
                    // Never change a number or a device/media target with another hypothesis.
                    if (checkCommandDecoder && !attemptedMoonshine &&
                        target !== englishEncoderTrial && target !in extraBackends && namedCall(cleaned)
                    ) {
                        return@withLock preserveCommandTranscript(cleaned, decode(moonshineBackend))
                    }
                    return@withLock cleaned
                }
                null
            }
        }

    companion object {
        private const val TAG = "OfflineAsrEngine"
        private const val MIN_SAMPLES = 1_600 // 100ms at 16 kHz
        private const val MIN_PEAK_AMPLITUDE = 450
        private const val MIN_RMS_SPEECH = 0.0035f
        private const val SHORT_COMMAND_MS = 4_500L
        private const val MAX_ENGLISH_PRIMARY_MS = 10_000L

        /** Compact English decoder first for short conversational turns; other paths stay unchanged. */
        internal fun prefersEnglishSpeechModel(request: SpeechRequest, durationMs: Long, skipMoonshine: Boolean): Boolean =
            !skipMoonshine && !request.confirmation && request.mode == AsrMode.CODEMIX &&
                durationMs in 1..MAX_ENGLISH_PRIMARY_MS &&
                request.languageCode.substringBefore('-').substringBefore('_').equals("en", ignoreCase = true)

        private fun namedCall(text: String): Boolean =
            CallParser.parse(Utterance(text).text)?.let { name ->
                name.any(Char::isLetter) && name.none(Char::isDigit)
            } == true

        internal fun preserveCommandTranscript(general: String, command: String?): String {
            if (!namedCall(general)) return general
            return command?.takeIf(::namedCall) ?: general
        }

        private val BRACKET_TAG_REGEX = Regex("""\([^)]{1,48}\)|\[[^\]]{1,48}\]|<[^>]{1,48}>|[♪♫]+""")
        private val PHANTOM_HALLUCINATIONS = setOf(
            "thank you", "thanks", "thank you very much", "thanks for watching",
            "thank you for watching", "thank you for listening", "please subscribe",
            "subscribe", "like and subscribe", "you", "bye", "bye bye", "goodbye",
            "okay", "ok", "so", "hmm", "hm", "uh", "um", "oh", "ah", "mb", "the",
            "i'm sorry", "im sorry", "silence", "blank audio", "inaudible",
            "subtitles by", "subtitle by", "amara org", "mbc", "mbc news",
        )

        /** Rejects silent or near-floor PCM buffers before Whisper/Moonshine can hallucinate on them. */
        internal fun hasSufficientSpeechEnergy(samples16k: ShortArray): Boolean {
            if (samples16k.size < MIN_SAMPLES) return false
            var sumSq = 0.0
            var peak = 0
            for (s in samples16k) {
                val abs = kotlin.math.abs(s.toInt())
                if (abs > peak) peak = abs
                val n = s / 32768.0
                sumSq += n * n
            }
            if (peak < MIN_PEAK_AMPLITUDE) return false
            val rms = kotlin.math.sqrt(sumSq / samples16k.size).toFloat()
            return rms >= MIN_RMS_SPEECH
        }

        /**
         * Strips non-speech tags and rejects classic Whisper/Moonshine offline hallucinations:
         * phantom sign-offs on short clips, 3x+ n-gram repetition loops, and non-Latin gibberish
         * when English was requested.
         */
        internal fun sanitizeTranscript(
            raw: String?,
            languageCode: String,
            durationMs: Long,
            confirmation: Boolean = false,
        ): String? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw
                .replace(BRACKET_TAG_REGEX, " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (cleaned.isEmpty()) return null
            val normalized = Utterance(cleaned).text
            if (normalized.isEmpty()) return null

            // Allow short yes/no confirmations through without hallucination filtering.
            if (confirmation) return cleaned

            if (normalized in PHANTOM_HALLUCINATIONS && durationMs < 2_500L) return null
            if (normalized.startsWith("subtitles by ") || normalized.startsWith("subtitle by ") ||
                normalized.contains("amara.org")
            ) return null

            // Reject 3x+ consecutive n-gram repetition loops (e.g. "you you you", "the end the end the end").
            val words = normalized.split(' ').filter { it.isNotEmpty() }
            if (hasRepetitionLoop(words)) return null

            // Reject non-Latin script hallucinations when English was explicitly requested.
            val lang = languageCode.trim().lowercase().substringBefore('-').substringBefore('_')
            if (lang == "en") {
                val letters = cleaned.filter { it.isLetter() }
                if (letters.isNotEmpty()) {
                    val latin = letters.count { it.code in 0x0041..0x024F }
                    if (latin.toFloat() / letters.length < 0.5f) return null
                }
            }
            return cleaned
        }

        private fun hasRepetitionLoop(words: List<String>): Boolean {
            if (words.size < 3) return false
            for (n in 1..3) {
                if (words.size < n * 3) continue
                var i = 0
                while (i + n * 3 <= words.size) {
                    val a = words.subList(i, i + n)
                    val b = words.subList(i + n, i + n * 2)
                    val c = words.subList(i + n * 2, i + n * 3)
                    if (a == b && b == c) return true
                    i++
                }
            }
            return false
        }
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

    override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String? =
        transcribe(samples16k, request, checkLeadingSpeech = false)

    suspend fun transcribeChecked(samples16k: ShortArray, request: SpeechRequest): String? =
        transcribe(samples16k, request, checkLeadingSpeech = true)

    private suspend fun transcribe(
        samples16k: ShortArray,
        request: SpeechRequest,
        checkLeadingSpeech: Boolean,
    ): String? {
        val code = langPrefix(request.languageCode)
        if (!supports(code)) return null
        val pack = rootDir.resolve(code)
        val floats = FloatArray(samples16k.size) { samples16k[it] / 32768f }
        val vocab = pack.resolve("vocab.txt").readLines(Charsets.UTF_8).associate { line ->
            val sep = line.lastIndexOf(' ')
            line.substring(sep + 1).toInt() to line.substring(0, sep)
        }
        val blank = vocab.entries.single { it.value == "<blk>" }.key
        val env = OrtEnvironment.getEnvironment()
        return try {
            OrtSession.SessionOptions().use { opts ->
                opts.setIntraOpNumThreads(2)
                opts.setInterOpNumThreads(1)
                env.createSession(pack.resolve("nemo80.onnx").path, opts).use { frontend ->
                    env.createSession(pack.resolve("model.int8.onnx").path, opts).use { encoder ->
                        suspend fun recognize(samples: FloatArray): IndicDecoded {
                            currentCoroutineContext().ensureActive()
                            val shape = longArrayOf(1, samples.size.toLong())
                            val lenBuf = LongBuffer.wrap(longArrayOf(samples.size.toLong()))
                            return OnnxTensor.createTensor(env, FloatBuffer.wrap(samples), shape).use { wave ->
                                OnnxTensor.createTensor(env, lenBuf, longArrayOf(1)).use { length ->
                                    frontend.run(mapOf("waveforms" to wave, "waveforms_lens" to length)).use { features ->
                                        currentCoroutineContext().ensureActive()
                                        val audio = features.get("features").get() as OnnxTensor
                                        val featLen = features.get("features_lens").get() as OnnxTensor
                                        val frameCount = (featLen.longBuffer.get(0).toInt() + 3) / 4
                                        encoder.run(
                                            mapOf("audio_signal" to audio, "length" to featLen),
                                            setOf("logprobs"),
                                        ).use { result ->
                                            val scores = result[0] as OnnxTensor
                                            val shapeOut = scores.info.shape
                                            val classes = shapeOut[2].toInt()
                                            val probs = scores.floatBuffer
                                            val bestTokens = IntArray(minOf(frameCount, shapeOut[1].toInt())) { frame ->
                                                val offset = frame * classes
                                                var best = 0
                                                for (t in 1 until classes) {
                                                    if (probs.get(offset + t) > probs.get(offset + best)) best = t
                                                }
                                                best
                                            }
                                            val first = bestTokens.indexOfFirst { token ->
                                                token != blank && vocab[token]?.let { it.isNotBlank() && it != "<unk>" } == true
                                            }
                                            IndicDecoded(decodeCtcTokens(bestTokens, vocab, blank), first)
                                        }
                                    }
                                }
                            }
                        }
                        if (checkLeadingSpeech) IndicLeadingSpeechRecovery.decode(floats, ::recognize)
                        else recognize(floats).text
                    }
                }
            }
        } finally {
            floats.fill(0f)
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
internal enum class MoonshinePrecision(val encoderFile: String) {
    INT8("encoder_model_int8.onnx"),
    FP32_ENCODER("encoder_model.onnx"),
}

internal class MoonshineOnnxBackend(
    private val candidateDirs: List<File>,
    private val precision: MoonshinePrecision = MoonshinePrecision.INT8,
) : OfflineAsrBackend {
    override val name: String = "moonshine-onnx"

    private fun activeDir(): File? = candidateDirs.firstOrNull { dir ->
        listOf(precision.encoderFile, DECODER, TOKENIZER).all {
            dir.resolve(it).let { file -> file.isFile && file.length() > 0L }
        }
    }

    /** Identify the known priority slots without disclosing a filesystem path or file contents. */
    internal fun diagnosticPackSlot(): String {
        val selected = activeDir() ?: return "missing"
        return when (candidateDirs.indexOf(selected)) {
            0 -> "optional_english"
            1 -> "wake_command"
            else -> "other_local"
        }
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
            env.createSession(dir.resolve(precision.encoderFile).path, opts).use { encoder ->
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

        private const val DECODER = "decoder_model_int8.onnx"
        private const val TOKENIZER = "tokenizer.json"
        private const val START_TOKEN = 1
        private const val END_TOKEN = 2
        private const val MAX_TOKENS = 96
    }
}
