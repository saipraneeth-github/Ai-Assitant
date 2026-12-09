package com.example.myassistant.llm

/**
 * Gate L (T-084): a debug-only feasibility probe that checks whether the side-loaded
 * `gemma-4-E2B-it.litertlm` bundle + `litertlm-android:0.18.0` actually accepts image input on the
 * target phone BEFORE any camera/screenshot Q&A or receipt-capture feature is built.
 *
 * The probe itself ([MultimodalGate]) talks to the real LiteRT-LM runtime and can only run on the
 * device. This file holds the pure outcome→verdict mapping so the decision logic is unit-tested
 * without Android. Multimodal input requires a vision-capable model and a configured
 * `visionBackend`; a text-only bundle rejects image content, which is exactly what Gate L detects.
 */
enum class GateLOutcome {
    /** The model produced a non-empty description of the test image. */
    ACCEPTED,

    /** The runtime/model rejected image content (no vision modality in this bundle). */
    REJECTED_UNSUPPORTED,

    /** Load or generation failed for a reason other than missing vision support. */
    MODEL_ERROR,

    /** The native LiteRT-LM runtime is unavailable on this device. */
    RUNTIME_UNAVAILABLE,

    /** The model file is not installed. */
    NO_MODEL,
}

data class GateLVerdict(
    val outcome: GateLOutcome,
    val headline: String,
    val detail: String,
    /** True only when image input is confirmed working; gates vision features. */
    val proceedWithVision: Boolean,
)

object GateL {
    fun classifyError(message: String?): GateLOutcome {
        val msg = message.orEmpty().lowercase()
        val visionWords = listOf("image", "vision", "modality", "multimodal", "unsupported", "content type")
        return if (visionWords.any { msg.contains(it) }) GateLOutcome.REJECTED_UNSUPPORTED else GateLOutcome.MODEL_ERROR
    }

    fun interpret(outcome: GateLOutcome): GateLVerdict = when (outcome) {
        GateLOutcome.ACCEPTED -> GateLVerdict(
            outcome,
            "Image input works",
            "The installed bundle accepted an image and described it. Camera/screenshot Q&A and " +
                "receipt capture can be built on this runtime. Record latency and RAM in docs/benchmarks.md.",
            proceedWithVision = true,
        )
        GateLOutcome.REJECTED_UNSUPPORTED -> GateLVerdict(
            outcome,
            "Image input not supported",
            "This bundle rejected image content. It is text-only (or the vision backend is unavailable). " +
                "Do not ship vision features on this model; a vision-capable bundle (e.g. Gemma 3n) is required.",
            proceedWithVision = false,
        )
        GateLOutcome.MODEL_ERROR -> GateLVerdict(
            outcome,
            "Probe inconclusive",
            "The model failed to load or generate for another reason. Re-run Gate L after confirming the " +
                "model file and free memory; vision support is not yet confirmed.",
            proceedWithVision = false,
        )
        GateLOutcome.RUNTIME_UNAVAILABLE -> GateLVerdict(
            outcome,
            "Runtime unavailable",
            "The native LiteRT-LM runtime could not be loaded on this device. Vision features stay disabled.",
            proceedWithVision = false,
        )
        GateLOutcome.NO_MODEL -> GateLVerdict(
            outcome,
            "No model installed",
            "Install gemma-4-E2B-it.litertlm (adb push) and re-run Gate L.",
            proceedWithVision = false,
        )
    }
}
