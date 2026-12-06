package com.example.myassistant.core

/**
 * Output mode for Sarvam AI Saaras V4 streaming and unified speech requests.
 */
enum class AsrMode(val wireValue: String) {
    /** Natural Telugu/Hindi-English code-mixed speech (AI Chats, general voice). */
    CODEMIX("codemix"),

    /** Direct Indic-to-English translation (deterministic tool calling, Interpreter). */
    TRANSLATE("translate"),

    /** Clean formatted dictation in the spoken language. */
    TRANSCRIBE("transcribe"),
}

/**
 * Active ASR backend tier in the 3-tier hybrid speech architecture.
 */
enum class AsrTier {
    NONE,
    SARVAM_SAARAS_V4,
    OFFLINE_ONNX,
    ANDROID_FALLBACK,
}

/**
 * Caller-supplied configuration for a single speech recognition turn.
 */
data class SpeechRequest(
    val mode: AsrMode = AsrMode.CODEMIX,
    /** BCP-47 code (e.g. "te-IN", "en-IN", "hi-IN") or "auto" for automatic language ID. */
    val languageCode: String = "auto",
    val silenceDurationMs: Int = 1_600,
    val startTimeoutMs: Int = 10_000,
    val maxUtteranceMs: Int = 30_000,
    val confirmation: Boolean = false,
    val keyterms: List<String> = emptyList(),
    val preferOffline: Boolean = false,
)

/**
 * Rich result returned by [UnifiedSpeechEngine] alongside [SttResult] compatibility.
 */
data class SpeechTurnResult(
    val sttResult: SttResult,
    val tier: AsrTier,
    val detectedLanguage: String? = null,
    val latencyMs: Long = 0L,
)
