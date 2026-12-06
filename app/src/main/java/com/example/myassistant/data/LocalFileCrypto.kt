package com.example.myassistant.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Transparent at-rest AES-256-GCM encryption for local user data files (`memory.md`,
 * `chat_history.json`) backed by `AndroidKeyStore`.
 *
 * - Reads both encrypted (`MYA1` header) and legacy plaintext UTF-8 files so existing user data
 *   migrates seamlessly on the next write.
 * - Falls back cleanly to UTF-8 plaintext when running in plain JVM unit tests where the
 *   `AndroidKeyStore` provider is unavailable.
 */
internal object LocalFileCrypto {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "myassistant_local_data_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12
    private val MAGIC = byteArrayOf('M'.code.toByte(), 'Y'.code.toByte(), 'A'.code.toByte(), '1'.code.toByte())

    private val keystoreAvailable: Boolean by lazy {
        runCatching { KeyStore.getInstance(KEYSTORE_PROVIDER) }.isSuccess
    }

    fun encryptToBytes(plaintext: String): ByteArray {
        val raw = plaintext.toByteArray(Charsets.UTF_8)
        if (!keystoreAvailable) return raw
        val key = getOrCreateKey() ?: return raw
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(raw)
            ByteArray(MAGIC.size + iv.size + encrypted.size).apply {
                System.arraycopy(MAGIC, 0, this, 0, MAGIC.size)
                System.arraycopy(iv, 0, this, MAGIC.size, iv.size)
                System.arraycopy(encrypted, 0, this, MAGIC.size + iv.size, encrypted.size)
            }
        }.getOrElse { raw }
    }

    fun decryptFromBytes(bytes: ByteArray): String {
        if (!hasMagicHeader(bytes)) {
            return bytes.toString(Charsets.UTF_8)
        }
        if (bytes.size <= MAGIC.size + GCM_IV_BYTES) {
            throw IOException("Truncated encrypted file")
        }
        val key = getOrCreateKey() ?: throw IOException("AndroidKeyStore key unavailable")
        val iv = bytes.copyOfRange(MAGIC.size, MAGIC.size + GCM_IV_BYTES)
        val ciphertext = bytes.copyOfRange(MAGIC.size + GCM_IV_BYTES, bytes.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
    }

    fun atomicMoveWithFallback(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun hasMagicHeader(bytes: ByteArray): Boolean {
        if (bytes.size < MAGIC.size) return false
        for (i in MAGIC.indices) {
            if (bytes[i] != MAGIC[i]) return false
        }
        return true
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            generator.init(spec)
            generator.generateKey()
        }
    }.getOrNull()
}
