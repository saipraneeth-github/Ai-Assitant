package com.example.myassistant.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PersonalMemoryManagerTest {
    @get:Rule val folder = TemporaryFolder()

    private fun seeded() = PersonalMemoryStore(folder.root, testLocalFileCipher).apply {
        runBlocking {
            remember("First fact")
            remember("Second fact")
            remember("Third fact")
        }
    }

    @Test fun all_returns_file_order_oldest_first() = runBlocking {
        assertEquals(listOf("First fact", "Second fact", "Third fact"), seeded().all())
    }

    @Test fun replace_at_edits_one_entry_and_persists() = runBlocking {
        val store = seeded()
        assertTrue(store.replaceAt(1, "Second fact, edited"))
        assertEquals(listOf("First fact", "Second fact, edited", "Third fact"), store.all())
        // Survives reopening the store (persistence across restart).
        assertEquals(listOf("First fact", "Second fact, edited", "Third fact"), PersonalMemoryStore(folder.root, testLocalFileCipher).all())
    }

    @Test fun replace_at_sanitizes_newlines_and_rejects_blank() = runBlocking {
        val store = seeded()
        assertTrue(store.replaceAt(0, "Line one\nLine two"))
        assertEquals("Line one Line two", store.all()[0])
        assertFalse(store.replaceAt(0, "   "))
        assertEquals("Line one Line two", store.all()[0])
    }

    @Test fun delete_at_removes_one_entry_and_shifts() = runBlocking {
        val store = seeded()
        assertTrue(store.deleteAt(1))
        assertEquals(listOf("First fact", "Third fact"), store.all())
        assertTrue(store.deleteAt(0))
        assertEquals(listOf("Third fact"), PersonalMemoryStore(folder.root, testLocalFileCipher).all())
    }

    @Test fun out_of_range_indices_are_rejected() = runBlocking {
        val store = seeded()
        assertFalse(store.replaceAt(9, "nope"))
        assertFalse(store.deleteAt(-1))
        assertFalse(store.deleteAt(3))
        assertEquals(3, store.all().size)
    }

    @Test fun delete_last_entry_leaves_empty_file() = runBlocking {
        val store = PersonalMemoryStore(folder.root, testLocalFileCipher).apply { runBlocking { remember("Only") } }
        assertTrue(store.deleteAt(0))
        assertTrue(store.all().isEmpty())
        assertTrue(PersonalMemoryStore(folder.root, testLocalFileCipher).recall().isEmpty())
    }

    @Test fun edits_do_not_disturb_recall_order() = runBlocking {
        val store = seeded()
        store.replaceAt(0, "Updated first")
        // recall is newest-first.
        assertEquals(listOf("Third fact", "Second fact", "Updated first"), store.recall())
    }
}
