package com.example.myassistant.llm

import java.io.File
import java.security.MessageDigest

/**
 * Pure, Android-free helpers behind [ModelManager] (T-051) so they can be unit-tested on the JVM.
 * Keeping the logic here means the checksum / resume / keep-alive rules are verifiable without a
 * device, while [ModelManager] handles the Android I/O around them.
 */
object ModelManagerLogic {

    /** Streaming SHA-256 of a file as lowercase hex, or null if it is missing/unreadable. */
    fun sha256Hex(file: File): String? {
        if (!file.isFile) return null
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().toHex()
        } catch (e: Exception) {
            null
        }
    }

    /** SHA-256 of a byte array as lowercase hex. */
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    /** HTTP Range header to resume after [existingBytes]; null when starting from scratch. */
    fun resumeRangeHeader(existingBytes: Long): String? =
        if (existingBytes > 0) "bytes=$existingBytes-" else null

    /**
     * True when a model idle since [lastUsedMs] should be unloaded at [nowMs].
     * [keepAliveMinutes] `< 0` = never auto-unload; `0` = unload as soon as idle.
     */
    fun isIdleExpired(lastUsedMs: Long, nowMs: Long, keepAliveMinutes: Int): Boolean {
        if (keepAliveMinutes < 0) return false
        return (nowMs - lastUsedMs) >= keepAliveMinutes * 60_000L
    }

    /** Enough free space for [neededBytes] plus [headroomBytes] of slack (default 256 MB)? */
    fun hasSpace(
        freeBytes: Long,
        neededBytes: Long,
        headroomBytes: Long = 256L * 1024 * 1024,
    ): Boolean = freeBytes >= neededBytes + headroomBytes

    /**
     * Integrity check used after a download. A size mismatch always fails. When no SHA-256 is
     * published ([expectedSha256] null) the size check is the only guarantee; otherwise the hashes
     * must match (case-insensitive).
     */
    fun verifyIntegrity(
        expectedSha256: String?,
        actualSha256: String?,
        expectedSize: Long,
        actualSize: Long,
    ): Boolean {
        if (actualSize != expectedSize) return false
        if (expectedSha256 == null) return true
        return actualSha256?.equals(expectedSha256, ignoreCase = true) == true
    }

    private fun ByteArray.toHex(): String = joinToString("") { b -> "%02x".format(b.toInt() and 0xff) }
}
