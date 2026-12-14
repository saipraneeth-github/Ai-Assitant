package com.example.myassistant.voice

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EnglishPackTest {
    @get:Rule val folder = TemporaryFolder()
    private val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val files = mapOf("encoder" to hash, "decoder" to hash)
    private val destination get() = folder.root.resolve(EnglishPack.PATH)

    @Test fun standard_build_keeps_platform_recognition() {
        assertEquals(EnglishPackState.MISSING, EnglishPack.prepare(folder.root, false, files) { error("unexpected read") })
        assertFalse(destination.exists())
    }

    @Test fun success_is_atomic_and_restart_reuses_the_files() {
        val result = EnglishPack.prepare(folder.root, true, files) {
            assertFalse(destination.exists())
            "abc".byteInputStream()
        }
        assertEquals(EnglishPackState.READY, result)
        assertEquals("abc", destination.resolve("decoder").readText())
        assertEquals(result, EnglishPack.prepare(folder.root, true, files) { error("second copy") })
    }

    @Test fun interrupted_or_corrupt_copy_can_be_retried() {
        assertEquals(EnglishPackState.FAILED, EnglishPack.prepare(folder.root, true, files) {
            if (it == "decoder") throw IOException()
            "abc".byteInputStream()
        })
        assertFalse(destination.exists())
        assertEquals(EnglishPackState.FAILED, EnglishPack.prepare(folder.root, true, files) { "bad".byteInputStream() })
        assertFalse(destination.exists())
        assertEquals(EnglishPackState.READY, EnglishPack.prepare(folder.root, true, files) { "abc".byteInputStream() })
    }

    @Test fun never_replace_partial_user_pack() {
        destination.mkdirs()
        destination.resolve("encoder").writeText("existing")
        assertEquals(EnglishPackState.INCOMPLETE, EnglishPack.prepare(folder.root, true, files) { error("overwrite") })
        assertEquals("existing", destination.resolve("encoder").readText())
    }
}
