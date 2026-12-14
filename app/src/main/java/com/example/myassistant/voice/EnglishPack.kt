package com.example.myassistant.voice

import java.io.File
import java.io.InputStream
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest

internal enum class EnglishPackState { CHECKING, MISSING, READY, INCOMPLETE, FAILED }

/** Only private builds carry this pack. Never overwrite a sideloaded directory. */
internal object EnglishPack {
    const val PATH = "asr/sherpa-onnx-whisper-base"
    private val checksums = mapOf(
        "base-encoder.int8.onnx" to "0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11",
        "base-decoder.int8.onnx" to "9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d",
        "base-tokens.txt" to "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
    )

    fun prepare(
        files: File,
        bundled: Boolean,
        expected: Map<String, String> = checksums,
        open: (String) -> InputStream,
    ): EnglishPackState {
        val target = files.resolve(PATH)
        if (target.exists()) {
            return if (expected.keys.all { target.resolve(it).length() > 0 }) EnglishPackState.READY
            else EnglishPackState.INCOMPLETE
        }
        if (!bundled) return EnglishPackState.MISSING
        val staging = files.resolve("$PATH.installing")
        try {
            if (!staging.isDirectory && !staging.mkdirs()) return EnglishPackState.FAILED
            for ((name, hash) in expected) {
                val digest = MessageDigest.getInstance("SHA-256")
                DigestInputStream(open(name), digest).use { input ->
                    staging.resolve(name).outputStream().use { input.copyTo(it, 64 * 1024) }
                }
                if (digest.digest().toHexString() != hash) return EnglishPackState.FAILED
            }
            return if (!target.exists() && staging.renameTo(target)) EnglishPackState.READY
            else EnglishPackState.FAILED
        } catch (_: IOException) {
            return EnglishPackState.FAILED
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }
}
