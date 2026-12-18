package com.example.myassistant.llm

/**
 * A side-loaded on-device model (ARCHITECTURE §4.2, D11). v1 has no in-app download: the owner
 * `adb push`es the file into the models directory. [sha256] is null when the source publishes no
 * checksum, in which case [ModelManager.verify] falls back to "exists and size > 0".
 */
data class ModelInfo(
    val id: String,
    val fileName: String,
    val sha256: String? = null,
)

/**
 * The models v1 knows about. File names follow the LiteRT community release and the Gallery
 * allowlist. Gate L verifies loading the E2B bundle in MyAssistant on the target phone.
 */
object ModelCatalog {
    /** Owner's target model (D10). */
    // Reference revision 6e5c4f1e395deb959c494953478fa5cec4b8008f, litert-community/gemma-4-E2B-it-litert-lm.
    val E2B = ModelInfo(
        id = "gemma-4-e2b-it",
        fileName = "gemma-4-E2B-it.litertlm",
        sha256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
    )

    /** Low-memory fallback. */
    val GEMMA3_1B = ModelInfo(id = "gemma3-1b-it", fileName = "gemma3-1b-it-int4.litertlm")

    val DEFAULT = E2B

    val all = listOf(E2B, GEMMA3_1B)

    fun byId(id: String): ModelInfo? = all.firstOrNull { it.id == id }
}
