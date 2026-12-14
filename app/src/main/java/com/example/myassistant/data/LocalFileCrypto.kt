package com.example.myassistant.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Ciphertext could not be safely read or written. Do not replace the original file. */
internal class LocalDataUnavailableException(cause: Exception) :
    IOException("Encrypted app storage is unavailable.", cause)

/**
 * AES-256-GCM for app-private user files. Existing UTF-8 files remain readable and are encrypted
 * on the next successful write. No plaintext output is possible if encryption fails.
 */
internal class LocalFileCipher(private val loadKey: (createIfMissing: Boolean) -> SecretKey) {
    fun encryptToBytes(plaintext: String): ByteArray = withCipher {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, loadKey(true))
        val iv = cipher.iv
        if (iv.size != GCM_IV_BYTES) throw GeneralSecurityException("Unexpected IV size")
        MAGIC + iv + cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
    }

    fun decryptFromBytes(bytes: ByteArray): String {
        if (bytes.size < MAGIC.size || MAGIC.indices.any { bytes[it] != MAGIC[it] }) {
            return bytes.toString(Charsets.UTF_8)
        }
        return withCipher {
            if (bytes.size < MAGIC.size + GCM_IV_BYTES + GCM_TAG_BITS / 8) {
                throw IOException("Truncated encrypted file")
            }
            val iv = bytes.copyOfRange(MAGIC.size, MAGIC.size + GCM_IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            // Never generate a replacement key while trying to read existing ciphertext.
            cipher.init(Cipher.DECRYPT_MODE, loadKey(false), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(bytes, MAGIC.size + GCM_IV_BYTES, bytes.size - MAGIC.size - GCM_IV_BYTES)
                .toString(Charsets.UTF_8)
        }
    }

    private inline fun <T> withCipher(block: () -> T): T = try {
        block()
    } catch (error: GeneralSecurityException) {
        throw LocalDataUnavailableException(error)
    } catch (error: IOException) {
        throw LocalDataUnavailableException(error)
    } catch (error: RuntimeException) {
        // AndroidKeyStore can also report provider, key access and state errors as runtime errors.
        throw LocalDataUnavailableException(error)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val GCM_IV_BYTES = 12
        val MAGIC = byteArrayOf('M'.code.toByte(), 'Y'.code.toByte(), 'A'.code.toByte(), '1'.code.toByte())
    }
}

internal object LocalFileCrypto {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "myassistant_local_data_v1"

    val cipher = LocalFileCipher(::loadKey)

    fun atomicMoveWithFallback(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    @Synchronized
    private fun loadKey(createIfMissing: Boolean): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null)
        if (existing != null) {
            return existing as? SecretKey ?: throw GeneralSecurityException("Unexpected key type")
        }
        if (!createIfMissing || ks.containsAlias(KEY_ALIAS)) {
            throw GeneralSecurityException("AndroidKeyStore key unavailable")
        }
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
        return generator.generateKey()
    }
}
