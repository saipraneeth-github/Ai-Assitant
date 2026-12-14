package com.example.myassistant.data

import javax.crypto.KeyGenerator

/** Explicit test-only key. Production always uses AndroidKeyStore. */
internal val testLocalFileCipher: LocalFileCipher = KeyGenerator.getInstance("AES").run {
    init(256)
    val key = generateKey()
    LocalFileCipher { key }
}
