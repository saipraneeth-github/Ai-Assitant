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
    fun distinct_names_survive_id_collisions_and_updates() = runTest {
        val dir = Files.createTempDirectory("names").toFile()
        try {
            val store = CustomRoutineStore(dir, testLocalFileCipher)
            suspend fun save(name: String) = store.save(name, listOf("mute"))
            val first = save("\u0c09\u0c26\u0c2f\u0c02")
            val second = save("\u0c30\u0c3e\u0c24\u0c4d\u0c30\u0c3f")
            assertTrue(first.id != second.id)
            assertEquals(first.id, save(first.name).id)
            assertEquals(2, store.list().size)
            assertTrue(store.delete(second.name))
            assertEquals(first, store.list().single())
            save("work day")
            save("work-day")
            assertEquals(3, store.list().size)
            assertNull(store.find("work"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun saves_finds_and_deletes_custom_voice_routines() = runTest {
        val dir: File = Files.createTempDirectory("custom-routines-test").toFile()
        try {
            val store = CustomRoutineStore(dir, testLocalFileCipher)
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
