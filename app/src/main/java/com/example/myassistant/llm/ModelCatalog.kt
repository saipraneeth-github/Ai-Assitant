package com.example.myassistant.llm

/**
 * A downloadable on-device model (T-051). Metadata mirrors the Google AI Edge Gallery 1.0.23
 * allowlist saved at `docs/t050/gallery_allowlist_1_0_23.json`. Nothing here is bundled in the APK;
 * files are downloaded on request into `filesDir/models/`.
 *
 * UNVERIFIED: the download URLs point at Hugging Face, which is not reachable from the build
 * sandbox, so the exact URLs / gated status must be confirmed on-device by the owner. The download
 * mechanism itself (resume, checksum, progress) is independent of any one URL.
 */
data class ModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    /** Published SHA-256 of the file, or null when the source does not publish one. */
    val sha256: String? = null,
    /**
     * Minutes to keep the model loaded after last use (owner addition). `< 0` means "keep until an
     * explicit unload"; `0` means "unload as soon as it is idle". Default 2 matches T-052.
     */
    val keepAliveMinutes: Int = 2,
    val minDeviceRamGb: Int = 6,
    /** True when the download needs a Hugging Face access token (gated repo). UNVERIFIED per model. */
    val gated: Boolean = false,
)

/** Known models. The dev default is the fast 1B until D10's final default is settled. */
object ModelCatalog {

    /** Dev default (D10 provisional): ~6 s warm load, ~1.6–1.9 GB footprint. */
    const val DEFAULT_MODEL_ID = "gemma3-1b-it"

    val models: List<ModelSpec> = listOf(
        ModelSpec(
            id = "gemma3-1b-it",
            displayName = "Gemma3-1B-IT (int4)",
            fileName = "gemma3-1b-it-int4.litertlm",
            downloadUrl = hfResolve(
                repo = "litert-community/Gemma3-1B-IT",
                commit = "42d538a932e8d5b12e6b3b455f5572560bd60b2c",
                file = "gemma3-1b-it-int4.litertlm",
            ),
            sizeBytes = 584_417_280L,
            keepAliveMinutes = 2,
            minDeviceRamGb = 6,
            gated = true,
        ),
        ModelSpec(
            id = "gemma-4-e4b-it",
            displayName = "Gemma-4-E4B-it (quality)",
            fileName = "gemma-4-E4B-it.litertlm",
            downloadUrl = hfResolve(
                repo = "litert-community/gemma-4-E4B-it-litert-lm",
                commit = "28299f30ee4d43294517a4ac93abd6163412f07f",
                file = "gemma-4-E4B-it.litertlm",
            ),
            sizeBytes = 3_659_530_240L,
            keepAliveMinutes = 2,
            minDeviceRamGb = 12,
            gated = true,
        ),
        ModelSpec(
            id = "gemma-4-e2b-it",
            displayName = "Gemma-4-E2B-it (default candidate)",
            fileName = "gemma-4-E2B-it.litertlm",
            downloadUrl = hfResolve(
                repo = "litert-community/gemma-4-E2B-it-litert-lm",
                commit = "6e5c4f1e395deb959c494953478fa5cec4b8008f",
                file = "gemma-4-E2B-it.litertlm",
            ),
            sizeBytes = 2_588_147_712L,
            keepAliveMinutes = 2,
            minDeviceRamGb = 8,
            gated = true,
        ),
    )

    fun byId(id: String): ModelSpec? = models.firstOrNull { it.id == id }

    /** Standard Hugging Face "resolve" URL for a pinned commit. UNVERIFIED from the sandbox. */
    private fun hfResolve(repo: String, commit: String, file: String): String =
        "https://huggingface.co/$repo/resolve/$commit/$file"
}
