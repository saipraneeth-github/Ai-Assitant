package com.example.myassistant.data

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomRoutineStoreTest {

    @Test
    fun saves_finds_and_deletes_custom_voice_routines() = runTest {
        val dir: File = Files.createTempDirectory("custom-routines-test").toFile()
        try {
            val store = CustomRoutineStore(dir)
            val saved = store.save("Study Mode", listOf("mute", "set a timer for 45 minutes"))
            assertEquals("study_mode", saved.id)
            assertEquals(2, saved.steps.size)

            val found = store.find("study mode")
            assertNotNull(found)
            assertEquals("Study Mode", found?.name)

            assertTrue(store.delete("Study Mode"))
            assertNull(store.find("study mode"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
