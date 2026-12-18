package com.example.myassistant.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PersonalMemoryStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun saves_markdown_and_recalls_after_reopening() = runBlocking {
        val store = PersonalMemoryStore(folder.root, testLocalFileCipher)
        store.remember("My bike warranty ends in March.")
        store.remember("Vegetarian lunch\nwith Priya")
        val reopened = PersonalMemoryStore(folder.root, testLocalFileCipher)

        assertEquals(listOf("Vegetarian lunch with Priya", "My bike warranty ends in March."), reopened.recall())
        assertEquals(listOf("My bike warranty ends in March."), reopened.recall("BIKE"))
        assertTrue(testLocalFileCipher.decryptFromBytes(folder.root.resolve("memory.md").readBytes())
            .startsWith("# MyAssistant memory\n- "))
    }

    @Test fun explicit_save_reports_duplicates_after_reopen_and_clear_survives_restart() = runBlocking {
        val store = PersonalMemoryStore(folder.root, testLocalFileCipher)
        assertEquals(MemoryEditResult.SAVED, store.addResult("Project A is due Friday"))
        val reopened = PersonalMemoryStore(folder.root, testLocalFileCipher)
        assertEquals(MemoryEditResult.DUPLICATE, reopened.addResult("project a is due friday."))
        assertEquals(listOf("Project A is due Friday"), reopened.recall("Project A"))
        assertTrue(reopened.clear())
        assertTrue(PersonalMemoryStore(folder.root, testLocalFileCipher).all().isEmpty())
    }

    @Test fun clears_saved_and_partial_memory() = runBlocking {
        val store = PersonalMemoryStore(folder.root, testLocalFileCipher)
        store.remember("Only this entry")
        val partial = folder.root.resolve("memory.md.tmp")
        partial.writeText("Partial write")

        assertTrue(store.clear())
        assertFalse(partial.exists())
        assertTrue(PersonalMemoryStore(folder.root, testLocalFileCipher).recall().isEmpty())
        assertFalse(store.clear())
    }
}
