package com.example.myassistant.voice

import com.example.myassistant.core.SpeechRequest
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineQwen3AsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import java.io.File

internal class SherpaQwenAsr(private val dir: File) : OfflineAsrBackend {
    override val name = "sherpa_qwen3_asr"
    private val encoder = dir.resolve("encoder.int8.onnx")
    private val decoder = dir.resolve("decoder.int8.onnx")
    private val frontend = dir.resolve("conv_frontend.onnx")
    private val tokenizer = dir.resolve("tokenizer")

    override fun supports(languageCode: String): Boolean =
        listOf(frontend, encoder, decoder).all { it.isFile && it.length() > 0L } && tokenizer.isDirectory &&
            android.os.Build.SUPPORTED_ABIS.firstOrNull() != "x86"

    override suspend fun transcribe(samples16k: ShortArray, request: SpeechRequest): String {
        val config = OfflineQwen3AsrModelConfig(
            convFrontend = frontend.path, encoder = encoder.path,
            decoder = decoder.path, tokenizer = tokenizer.path,
        )
        return sherpaTranscribe(samples16k, OfflineModelConfig(qwen3Asr = config, numThreads = 3))
    }
}

internal fun sherpaTranscribe(samples: ShortArray, config: OfflineModelConfig): String {
    val recognizer = OfflineRecognizer(config = OfflineRecognizerConfig(modelConfig = config))
    try {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(FloatArray(samples.size) { samples[it] / 32768f }, 16000)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
    } finally {
        recognizer.release()
    }
}
