package com.example.myassistant.voice

import com.example.myassistant.core.AsrMode
import com.example.myassistant.core.SpeechRequest
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class SherpaWhisperAsr(directory: File, private val model: String = "tiny") : OfflineAsrBackend {
    override val name = "whisper-$model-int8"
    private val encoder = directory.resolve("$model-encoder.int8.onnx")
    private val decoder = directory.resolve("$model-decoder.int8.onnx")
    private val tokens = directory.resolve("$model-tokens.txt")

    override fun supports(languageCode: String): Boolean =
        encoder.length() > 0 && decoder.length() > 0 && tokens.length() > 0 &&
            android.os.Build.SUPPORTED_ABIS.firstOrNull() != "x86"

    override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String {
        val language = whisperLanguage(request.languageCode)
        val whisper = OfflineWhisperModelConfig(
            encoder = encoder.path, decoder = decoder.path,
            language = language.takeUnless { it == "auto" || it == "unknown" }.orEmpty(),
            task = if (request.mode == AsrMode.TRANSLATE) "translate" else "transcribe",
        )
        val config = OfflineModelConfig(
            whisper = whisper, modelType = "whisper", tokens = tokens.path, numThreads = 3,
        )
        return decodeWhisperTurn(samples16k, request, model) { pcm, tailFrames ->
            val effective = if (tailFrames == null) config else {
                config.copy(whisper = whisper.copy(tailPaddings = tailFrames))
            }
            sherpaTranscribe(pcm, effective)
        }
    }
}

private const val SHORT_ENGLISH_MAX_SAMPLES = 40_000 // 2.5 seconds at 16 kHz
private const val SHORT_TAIL_FRAMES = 100 // One second of native Whisper feature padding.
private const val LATEST_RETRY_START_MS = 1_200L
private const val RETRY_RESULT_DEADLINE_MS = 2_500L

private fun whisperLanguage(tag: String): String =
    tag.trim().substringBefore('-').substringBefore('_').lowercase(Locale.ROOT)

/**
 * Keep the normal decoder result unless it is unusable. The pinned Sherpa Tiny can
 * hit its token limit on short English speech with the default encoder feature tail.
 * Retry at most once with a shorter native tail; do not change or reacquire the PCM.
 */
internal suspend fun decodeWhisperTurn(
    samples: ShortArray,
    request: SpeechRequest,
    model: String,
    nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    decode: (ShortArray, Int?) -> String,
): String {
    val started = nowMs()
    suspend fun runDecode(pcm: ShortArray, tailFrames: Int? = null): String {
        currentCoroutineContext().ensureActive()
        val text = decode(pcm, tailFrames)
        currentCoroutineContext().ensureActive()
        return text
    }
    val shortEnglishTiny = model == "tiny" && !request.confirmation && request.mode == AsrMode.CODEMIX &&
        whisperLanguage(request.languageCode) == "en" && samples.size <= SHORT_ENGLISH_MAX_SAMPLES &&
        OfflineAsrEngine.hasSufficientSpeechEnergy(samples)
    // On short native turns synthetic silence can turn an otherwise correct word into a different,
    // usable-looking command. Prefer the original capture; fall back only when it is unusable.
    val prepared = if (shortEnglishTiny) samples else prepareWhisperWaveform(samples)
    val first = runDecode(prepared)
    val standard = if (first.isBlank() && prepared !== samples) runDecode(samples) else first
    if (!shortEnglishTiny || nowMs() - started >= LATEST_RETRY_START_MS) return standard
    fun usable(text: String): Boolean =
        OfflineAsrEngine.sanitizeTranscript(text, request.languageCode, samples.size / 16L) != null
    if (usable(standard)) return standard

    // Native decode is synchronous and cannot be safely interrupted. Never detach it:
    // bound admission and discard a result that completed after the turn's retry budget.
    val alternative = runDecode(samples, SHORT_TAIL_FRAMES)
    return if (nowMs() - started < RETRY_RESULT_DEADLINE_MS && usable(alternative)) alternative else standard
}

/** Restore acoustic context on short, tightly trimmed speech without normalizing silence. */
internal fun prepareWhisperWaveform(samples: ShortArray): ShortArray {
    if (samples.size > 48_000 || !OfflineAsrEngine.hasSufficientSpeechEnergy(samples)) return samples
    val peak = samples.maxOf { abs(it.toInt()) }
    val rms = sqrt(samples.sumOf { sample -> sample.toDouble() * sample } / samples.size)
    val gain = (1_640.0 / rms).coerceIn(1.0, minOf(3.0, (26_000.0 / peak).coerceAtLeast(1.0)))
    val leadingSilence = 2_560 // 160 ms at 16 kHz
    val trailingSilence = 5_120 // 320 ms
    val out = ShortArray(samples.size + leadingSilence + trailingSilence)
    for (index in samples.indices) {
        out[index + leadingSilence] = (samples[index] * gain).toInt().toShort()
    }
    return out
}
