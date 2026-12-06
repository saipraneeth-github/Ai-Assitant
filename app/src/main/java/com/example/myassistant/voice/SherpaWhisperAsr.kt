package com.example.myassistant.voice

import com.example.myassistant.core.AsrMode
import com.example.myassistant.core.SpeechRequest
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File

internal class SherpaWhisperAsr(directory: File, model: String = "tiny") : OfflineAsrBackend {
    override val name = "whisper-$model-int8"
    private val encoder = directory.resolve("$model-encoder.int8.onnx")
    private val decoder = directory.resolve("$model-decoder.int8.onnx")
    private val tokens = directory.resolve("$model-tokens.txt")

    override fun supports(languageCode: String): Boolean =
        encoder.length() > 0 && decoder.length() > 0 && tokens.length() > 0 &&
            android.os.Build.SUPPORTED_ABIS.firstOrNull() != "x86"

    override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String {
        val language = request.languageCode.substringBefore('-').lowercase()
        val whisper = OfflineWhisperModelConfig(
            encoder = encoder.path, decoder = decoder.path,
            language = language.takeUnless { it == "auto" || it == "unknown" }.orEmpty(),
            task = if (request.mode == AsrMode.TRANSLATE) "translate" else "transcribe",
        )
        return sherpaTranscribe(samples16k, OfflineModelConfig(
            whisper = whisper, modelType = "whisper", tokens = tokens.path, numThreads = 3,
        ))
    }
}
