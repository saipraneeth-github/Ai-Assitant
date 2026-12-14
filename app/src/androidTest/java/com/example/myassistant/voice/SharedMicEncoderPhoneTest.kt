package com.example.myassistant.voice

import android.os.Bundle
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.BuildConfig
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.core.SpeechRequest
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Explicitly armed, one-shot microphone diagnostic. Never invokes a speech
 * session, cloud provider or action router. Captured PCM and decoded text stay in memory.
 * The host waits for mic_ready before speaker replay or the volunteer speech cue.
 */
@RunWith(AndroidJUnit4::class)
class SharedMicEncoderPhoneTest {
    @Test
    fun compares_encoders_on_one_capture_and_the_direct_fixture() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(BuildConfig.DEBUG && arguments.getString("runSharedMicEncoder") == "true")
        val id = requireNotNull(arguments.getString("fixture")).also {
            require(it.matches(Regex("[a-z0-9_-]{1,48}")))
        }
        val frames = requireNotNull(arguments.getString("frames")?.toIntOrNull()).also {
            require(it in 96..320)
        }
        val trialFirst = arguments.getString("trialFirst") == "true"
        val gainMode = arguments.getString("gainMode") ?: "models"
        require(gainMode in setOf("models", "agc_on", "agc_off"))
        val gainComparison = gainMode != "models"
        val pairedIndic = arguments.getString("pairedIndic") == "true"
        val comparison = arguments.getString("comparison") ?: "fp32_encoder"
        require(comparison in setOf("fp32_encoder", "parakeet", "shruti_te", "whisper_base", "whisper_gain_pair"))
        val compareWhisper = comparison == "whisper_base"
        val compareWhisperGain = comparison == "whisper_gain_pair"
        val whisperInput = arguments.getString("whisperPairedInput") ?: "primary"
        require(whisperInput in setOf("primary", "pre_boost", "whole"))
        require(!gainComparison || comparison == "fp32_encoder") { "Compare one factor at a time" }
        require(!pairedIndic || (comparison == "fp32_encoder" && !gainComparison))
        val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()
        val folder = app.cacheDir.resolve("shared-mic-bench")
        val specFile = folder.resolve("$id.json")
        require(specFile.isFile && specFile.length() in 2L..8_192L)
        val spec = JSONObject(specFile.readText())
        val reference = words(spec.getString("reference"))
        require(reference.isNotEmpty())
        val fields = spec.getJSONObject("fields")
        val terms = fields.keys().asSequence().take(16).associateWith { name ->
            require(name.matches(Regex("[a-z0-9_-]{1,32}")))
            val aliases = fields.getJSONArray(name)
            require(aliases.length() in 1..12)
            List(aliases.length()) { words(aliases.getString(it)).also { alias -> require(alias.isNotEmpty()) } }
        }
        val direct = if (pairedIndic) ShortArray(0) else {
            val source = folder.resolve("$id.pcm")
            require(source.isFile && source.length() in 3_200L..MAX_SAMPLES * 2L && source.length() % 2L == 0L)
            val raw = source.readBytes()
            val decoded = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { shorts ->
                ShortArray(shorts.remaining()).also { shorts.get(it) }
            }
            raw.fill(0)
            require(OfflineAsrEngine.hasSufficientSpeechEnergy(decoded))
            decoded
        }
        val teluguTrial = comparison == "shruti_te" || pairedIndic
        val request = SpeechRequest(languageCode = if (teluguTrial) "te-IN" else "en-IN", preferOffline = true)
        val engines = if (pairedIndic) {
            listOf("indic_conformer" to IndicTrial(app.filesDir.resolve("recognition")))
        } else if (teluguTrial) {
            listOf(
                "indic_conformer" to IndicTrial(app.filesDir.resolve("recognition")),
                comparison to ShrutiTeluguTrial(app.filesDir.resolve("asr/shruti-te-debug-trial")),
            )
        } else if (compareWhisperGain) {
            listOf("whisper_base" to SherpaWhisperAsr(app.filesDir.resolve("asr/sherpa-onnx-whisper-base"), "base"))
        } else buildList<OfflineAsrBackend> {
            add(MoonshineOnnxBackend(listOf(app.filesDir.resolve("asr/moonshine"))))
            if (!gainComparison) {
                add(if (compareWhisper) {
                    SherpaWhisperAsr(app.filesDir.resolve("asr/sherpa-onnx-whisper-base"), "base")
                } else if (comparison == "parakeet") {
                    ParakeetTrial(app.filesDir.resolve("asr/parakeet-en-debug-trial"))
                } else {
                    MoonshineOnnxBackend(listOf(app.filesDir.resolve("asr/moonshine-encoder-trial")),
                        MoonshinePrecision.FP32_ENCODER)
                })
            }
        }.mapIndexed { index, engine -> (if (index != 0) comparison else if (compareWhisper) "moonshine_int8" else "int8") to engine }
        val orderedEngines = if (trialFirst) engines.asReversed() else engines
        check(orderedEngines.all { (_, model) -> model.supports(request.languageCode) }) {
            "Stage both model packs for the selected comparison before arming the mic"
        }

        val collected = ShortArray(frames * FRAME_SAMPLES)
        val capturePreBoost = gainComparison || pairedIndic || compareWhisper || compareWhisperGain
        val preBoost = if (capturePreBoost) ShortArray(collected.size) else null
        var rawEndpoint: ShortArray? = null
        var uniformEndpoint: ShortArray? = null
        var endpointStart = -1
        var processorInfo: AudioCaptureManager.CaptureDiagnosticMetadata? = null
        var boostedFrames = 0
        var endpoint: ShortArray? = null
        var offset = 0
        var vadDone = false
        var speechStart = false
        var gated = 0
        val inst = InstrumentationRegistry.getInstrumentation()
        fun report(key: String, output: String) = inst.sendStatus(2, Bundle().apply { putString(key, output) })

        try {
            val audioCapture = app.container.stt.audioCapture
            check(audioCapture.isGateOpen) { "Wait until any app speech has stopped" }
            OnnxSileroVadScorer.openOrFallback(app.filesDir, app.assets).use { scorer ->
                val segmenter = VadSegmenter(
                    scorer = scorer,
                    speechThreshold = if (scorer.isSileroOnnx) 0.45f else 0.52f,
                    silenceDurationMs = request.silenceDurationMs,
                    minSpeechDurationMs = 160,
                    startTimeoutMs = request.startTimeoutMs,
                    maxUtteranceMs = request.maxUtteranceMs,
                )
                try {
                    withTimeout(15_000L) {
                        val onFrame: suspend (AudioCaptureManager.PcmFrame) -> Boolean = { frame ->
                            check(frame.samples.size == FRAME_SAMPLES)
                            if (offset == 0) report("mic_ready", id)
                            preBoost?.let { frame.samples.copyInto(it, destinationOffset = offset) }
                            val processed = if (capturePreBoost && !frame.gated) {
                                AudioCaptureManager.boostLowLevelSpeech(frame.samples.copyOf()).also {
                                    if (!it.contentEquals(frame.samples)) boostedFrames++
                                }
                            } else frame.samples
                            processed.copyInto(collected, destinationOffset = offset)
                            if (frame.gated) gated++
                            offset += FRAME_SAMPLES
                            if (!vadDone) when (val decision = segmenter.process(processed, frame.gated)) {
                                is VadSegmenter.Decision.SpeechStart -> {
                                    speechStart = true
                                    endpointStart = offset - decision.preRoll.size * FRAME_SAMPLES
                                }
                                is VadSegmenter.Decision.SpeechEnd -> {
                                    endpoint = decision.utterancePcm
                                    vadDone = true
                                }
                                VadSegmenter.Decision.StartTimeout -> vadDone = true
                                else -> Unit
                            }
                            offset < collected.size
                        }
                        if (capturePreBoost) {
                            audioCapture.capturePreBoostForDebug(pairedIndic || compareWhisper || compareWhisperGain || gainMode == "agc_on",
                                onMetadata = { processorInfo = it }, onFrame = onFrame)
                        } else {
                            audioCapture.captureFrames("qa_shared_mic", FRAME_SAMPLES,
                                useCommunicationSource = false, onFrame = onFrame)
                        }
                    }
                    if (!vadDone) endpoint = segmenter.forceCommit()
                    if (pairedIndic || compareWhisper || compareWhisperGain) {
                        check(offset == collected.size && gated == 0) { "Reject partial or gated paired capture" }
                        endpoint?.let { boosted ->
                            check(endpointStart >= 0 && endpointStart + boosted.size <= offset)
                            check(boosted.indices.all { boosted[it] == collected[endpointStart + it] })
                            rawEndpoint = checkNotNull(preBoost).copyOfRange(endpointStart, endpointStart + boosted.size)
                        }
                    }
                    report("mic_capture", JSONObject()
                        .put("case", id).put("samples", offset).put("gain_mode", gainMode)
                        .put("explicit_agc", processorInfo?.explicitAgcEnabled ?: JSONObject.NULL)
                        .put("route_type", processorInfo?.inputDeviceType ?: JSONObject.NULL)
                        .put("rate_hz", processorInfo?.sampleRate ?: JSONObject.NULL)
                        .put("boosted_frames", boostedFrames)
                        .put("pre_boost_peak_abs", preBoost?.maxOf { kotlin.math.abs(it.toInt()) } ?: JSONObject.NULL)
                        .put("endpoint_samples", endpoint?.size ?: 0).put("gated_frames", gated)
                        .put("vad_detected_speech", speechStart).put("vad", if (scorer.isSileroOnnx) "silero" else "energy")
                        .put("peak_abs", collected.maxOf { kotlin.math.abs(it.toInt()) })
                        .put("clipped_samples", collected.count { it == Short.MAX_VALUE || it == Short.MIN_VALUE })
                        .toString())
                } finally {
                    segmenter.reset()
                }
            }

            val buffers = if (pairedIndic) {
                val boosted = endpoint
                val rawSlice = rawEndpoint
                if (arguments.getString("expectSilence") == "true") {
                    check(!speechStart && boosted == null && rawSlice == null) { "Silence triggered VAD" }
                    emptyList()
                } else {
                    checkNotNull(boosted) { "No speech detected" }
                    checkNotNull(rawSlice)
                    val pair = listOf("mic_vad" to boosted, "mic_raw_vad" to rawSlice)
                    if (trialFirst) pair.reversed() else pair
                }
            } else if (compareWhisperGain) {
                val raw = rawEndpoint
                if (raw != null && OfflineAsrEngine.hasSufficientSpeechEnergy(raw)) {
                    val peak = raw.maxOf { kotlin.math.abs(it.toInt()) }
                    val gain = minOf(2f, 26_000f / peak.coerceAtLeast(1))
                    uniformEndpoint = ShortArray(raw.size) { (raw[it] * gain).toInt().toShort() }
                }
                listOfNotNull("direct" to direct, endpoint?.let { "mic_vad" to it },
                    raw?.let { "mic_pre_boost_vad" to it }, uniformEndpoint?.let { "mic_uniform_vad" to it })
                    .let { if (endpoint == null) it + ("mic_window" to collected) else it }
            } else if (compareWhisper) {
                // One captured pair per run keeps model lifetime bounded. Each model sees identical PCM.
                val pair = when (whisperInput) {
                    "pre_boost" -> rawEndpoint?.let { "mic_pre_boost_vad" to it }
                        ?: ("mic_pre_boost_window" to checkNotNull(preBoost))
                    "whole" -> "mic_window" to collected
                    else -> endpoint?.let { "mic_vad" to it } ?: ("mic_window" to collected)
                }
                listOf("direct" to direct, pair)
            } else listOfNotNull("direct" to direct, "mic_window" to collected,
                preBoost?.let { "mic_pre_boost_window" to it }, endpoint?.let { "mic_vad" to it },
                rawEndpoint?.let { "mic_pre_boost_vad" to it })
            for ((input, samples) in buffers) {
                for ((name, engine) in orderedEngines) {
                    val started = SystemClock.elapsedRealtime()
                    val sufficient = !(compareWhisper || compareWhisperGain) || OfflineAsrEngine.hasSufficientSpeechEnergy(samples)
                    val text = if (!sufficient) null
                        else engine.transcribe(samples, request)
                    val tokens = words(OfflineAsrEngine.sanitizeTranscript(text, request.languageCode,
                        samples.size / 16L).orEmpty())
                    val results = JSONObject()
                    for ((field, aliases) in terms) {
                        results.put(field, aliases.any { phrase -> containsPhrase(tokens, phrase) })
                    }
                    report("mic_score", JSONObject().put("case", id).put("input", input).put("gain_mode", gainMode)
                        .put("encoder", name).put("samples", samples.size)
                        .put("decode_ms", SystemClock.elapsedRealtime() - started)
                        .put("speech_energy_passed", if (compareWhisper || compareWhisperGain) sufficient else JSONObject.NULL)
                        .put("usable", tokens.isNotEmpty()).put("edits", distance(reference, tokens))
                        .put("reference_words", reference.size).put("fields", results).toString())
                }
            }
        } finally {
            direct.fill(0)
            collected.fill(0)
            preBoost?.fill(0)
            endpoint?.fill(0)
            rawEndpoint?.fill(0)
            uniformEndpoint?.fill(0)
        }
    }

    /** Alternative recognizer for this no-dispatch test only; never registered in Jarvis. */
    private class ParakeetTrial(dir: File) : OfflineAsrBackend {
        override val name = "parakeet"
        private val encoder = dir.resolve("encoder.int8.onnx")
        private val decoder = dir.resolve("decoder.int8.onnx")
        private val joiner = dir.resolve("joiner.int8.onnx")
        private val tokens = dir.resolve("tokens.txt")

        override fun supports(languageCode: String): Boolean =
            Locale.forLanguageTag(languageCode).language == "en" &&
                listOf(encoder, decoder, joiner, tokens).all { it.isFile && it.length() > 0L }

        override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String =
            sherpaTranscribe(samples16k, OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = encoder.path, decoder = decoder.path, joiner = joiner.path,
                ),
                tokens = tokens.path, modelType = "nemo_transducer", numThreads = 2,
            ))
    }

    /** Match the checked decoder used by Jarvis's dedicated Telugu preview. */
    private class IndicTrial(dir: File) : OfflineAsrBackend {
        private val delegate = IndicConformerOnnxBackend(dir)
        override val name = delegate.name

        override fun supports(languageCode: String): Boolean = delegate.supports(languageCode)
        override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String? =
            delegate.transcribeChecked(samples16k, request)
    }

    /** Load only in explicitly armed instrumentation; never register this in the main app. */
    private class ShrutiTeluguTrial(dir: File) : OfflineAsrBackend {
        override val name = "shruti_te"
        private val preprocessor = dir.resolve("preprocess.onnx")
        private val encoder = dir.resolve("encode.onnx")
        private val uncached = dir.resolve("uncached_decode.onnx")
        private val cached = dir.resolve("cached_decode.onnx")
        private val tokens = dir.resolve("tokens.txt")

        override fun supports(languageCode: String): Boolean =
            Locale.forLanguageTag(languageCode).language == "te" &&
                listOf(preprocessor, encoder, uncached, cached, tokens).all { it.isFile && it.length() > 0L }

        override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String =
            sherpaTranscribe(samples16k, OfflineModelConfig(
                moonshine = OfflineMoonshineModelConfig(
                    preprocessor = preprocessor.path, encoder = encoder.path,
                    uncachedDecoder = uncached.path, cachedDecoder = cached.path,
                ),
                tokens = tokens.path, numThreads = 2,
            ))
    }

    private fun words(text: String): List<String> =
        WORD.findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()

    private fun containsPhrase(heard: List<String>, phrase: List<String>): Boolean =
        (0..heard.size - phrase.size).any { start ->
            phrase.indices.all { heard[start + it] == phrase[it] }
        }

    private fun distance(reference: List<String>, hypothesis: List<String>): Int {
        var previous = IntArray(hypothesis.size + 1) { it }
        reference.forEachIndexed { i, expected ->
            val next = IntArray(hypothesis.size + 1)
            next[0] = i + 1
            hypothesis.forEachIndexed { j, heard ->
                next[j + 1] = minOf(previous[j + 1] + 1, next[j] + 1,
                    previous[j] + if (expected == heard) 0 else 1)
            }
            previous = next
        }
        return previous.last()
    }

    private companion object {
        const val FRAME_SAMPLES = AudioCaptureManager.DEFAULT_FRAME_SAMPLES
        const val MAX_SAMPLES = 160_000
        val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")
    }
}

