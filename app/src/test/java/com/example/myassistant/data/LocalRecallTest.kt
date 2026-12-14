package com.example.myassistant.data

import com.example.myassistant.ui.editMessage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalRecallTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun relevance_beats_recency_and_preserves_telugu_vowels() {
        val facts = listOf("Bike warranty until March", "Warranty contract", "రాము likes tea", "రామ likes oats") +
            (1..25).map { "Noise $it" }
        assertEquals("Bike warranty until March", LocalRecall.facts("My bike warranty?", facts).first())
        assertEquals(listOf("రాము likes tea"), LocalRecall.facts("రాము", facts))
        assertTrue(LocalRecall.facts("Explain volcanic eruptions", facts).isEmpty())
    }

    @Test fun a_shifted_or_edited_entry_cannot_be_deleted_or_replaced_by_a_stale_selection() = runBlocking {
        val store = PersonalMemoryStore(folder.root, testLocalFileCipher)
        store.remember("First")
        store.remember("My bike has a warranty")
        store.remember("Third")
        val selection = store.all()[1]
        assertEquals(listOf(selection), store.recall("bike warranty"))
        assertTrue(store.deleteAt(0, "First"))
        assertFalse(store.deleteAt(1, selection))
        assertFalse(store.replaceAt(1, "Wrong", selection))
        assertTrue(store.replaceAt(0, "Bike warranty ended", selection))
        assertFalse(store.deleteAt(0, selection))
        assertEquals(listOf("Bike warranty ended", "Third"), store.all())
        assertTrue(store.deleteAt(0, "Bike warranty ended"))
        val reopened = PersonalMemoryStore(folder.root, testLocalFileCipher)
        assertTrue(reopened.recall("bike warranty").isEmpty())
        assertEquals(listOf("Third"), reopened.all())
    }

    @Test fun explicit_and_passive_writes_share_conservative_identity_without_rewriting_duplicates() = runBlocking {
        val store = PersonalMemoryStore(folder.root, testLocalFileCipher)
        store.remember("Caf\u00e9 quota: 1.5 kg.")
        val file = folder.root.resolve("memory.md")
        val before = file.readBytes()
        store.remember("  CAFE\u0301   quota: 1.5 kg! ")
        assertFalse(store.rememberIfNew("CAF\u00c9 quota: 1.5 kg"))
        assertTrue(before.contentEquals(file.readBytes()))
        assertTrue(store.rememberIfNew("Caf\u00e9 quota: 15 kg."))
        store.remember("Caf\u00e9 quota: -1.5 kg.")
        store.remember("Caf\u00e9 quota: 1.5 kg on Fridays.")
        store.remember("Caf\u00e9 quota: not 1.5 kg.")
        store.remember("Cafe quota: 1.5 kg.")
        assertEquals(6, PersonalMemoryStore(folder.root, testLocalFileCipher).all().size)
        val saved = store.all()
        assertFalse(store.replaceAt(1, saved[0].uppercase(), saved[1]))
        assertEquals(saved, store.all())
        assertTrue(store.replaceAt(1, "Caf\u00e9 quota: 12 kg.", saved[1]))
    }

    @Test fun explicit_recall_uses_whole_terms_and_grounding_drops_weaker_partial_matches() {
        val entries = listOf("Asha bike warranty: 18 June", "Bike service", "Natasha warranty", "Ashan trip")
        assertEquals(listOf(entries.first()), LocalRecall.recall("Asha", entries, 5))
        assertEquals(listOf(entries.first()), LocalRecall.facts("When is Asha's bike warranty?", entries))
        assertEquals(listOf(entries.last()), LocalRecall.recall("", entries, 1))
        assertTrue(LocalRecall.recall("car", listOf("Scarlet room"), 5).isEmpty())
        assertEquals(listOf("Unit 1.5"), LocalRecall.recall("1.5", listOf("Unit 1.5", "Unit 15", "Unit -1.5"), 5))
        val long = "Background ".repeat(25) + "Salem locker ZP-46 on 19 May " + "padding ".repeat(30)
        val excerpt = LocalRecall.facts("Which Salem locker?", listOf(long)).single()
        assertTrue(excerpt.length <= 220)
        assertTrue(excerpt.contains("Salem locker ZP-46 on 19 May"))
    }

    @Test fun duplicate_at_capacity_neither_evicts_nor_reorders_an_existing_record() = runBlocking {
        val store = PersonalMemoryStore(folder.root, testLocalFileCipher)
        val existing = (1..80).map { "Synthetic item $it" }
        folder.root.resolve("memory.md").writeBytes(testLocalFileCipher.encryptToBytes(
            existing.joinToString("\n") { "- $it" },
        ))
        store.remember("SYNTHETIC ITEM 49.")
        assertEquals(existing, store.all())
    }

    @Test fun adjacent_identifier_is_required_even_when_only_false_matches_exist() = runBlocking {
        val a = "Project A deadline is Tuesday."
        val decoys = listOf("Project B has a deadline.", "A deadline for Project B", "Project Avalon is late.")
        for (query in listOf("Project A", "project a", "Project-A")) {
            assertEquals(listOf(a), LocalRecall.recall(query, listOf(a) + decoys, 5))
            assertEquals(listOf(a), LocalRecall.facts(query, listOf(a) + decoys))
            assertTrue(LocalRecall.recall(query, decoys, 5).isEmpty())
            assertTrue(LocalRecall.facts(query, decoys).isEmpty())
        }
        assertTrue(LocalRecall.facts("Which project a deadline?", decoys).isEmpty())
        assertTrue(LocalRecall.facts("Which Section I?", listOf("Section II is open.")).isEmpty())
        assertEquals(listOf("Yellow bike"), LocalRecall.facts("I need a bike", listOf("Yellow bike")))
        assertEquals(listOf("A bike is blue"), LocalRecall.recall("a bike", listOf("A bike is blue"), 1))
        val normal = listOf("Meeting schedule approved.")
        assertEquals(normal, LocalRecall.recall("schedule a meeting", normal, 5))
        assertEquals(normal, LocalRecall.facts("schedule a meeting", normal))
        assertTrue(LocalRecall.labels("set a reminder").isEmpty())
        assertTrue(LocalRecall.labels("read a book").isEmpty())
        assertTrue(LocalRecall.labels("saved a note").isEmpty())
        assertEquals(listOf("hangar a is open"), LocalRecall.facts("Hangar A", listOf("hangar a is open", "Hangar B")))
        val index = PersonalKnowledgeIndex(loadMemories = { listOf(a) + decoys })
        assertEquals(listOf(a), index.search("project a").map { it.text })
        assertTrue(PersonalKnowledgeIndex(loadMemories = { decoys }).search("project a").isEmpty())
    }

    @Test fun duplicate_edit_shows_specific_feedback_while_stale_selection_takes_precedence() = runBlocking {
        val store = PersonalMemoryStore(folder.root, testLocalFileCipher)
        store.remember("Project A")
        store.remember("Project B")
        val saved = folder.root.resolve("memory.md").readBytes()
        val duplicate = store.replaceAtResult(1, "project  A.", "Project B")
        assertEquals(MemoryEditResult.DUPLICATE, duplicate)
        assertEquals("This fact is already saved.", duplicate.editMessage())
        val stale = store.replaceAtResult(1, "Project A", "Old selection")
        assertEquals(MemoryEditResult.STALE, stale)
        assertEquals("Saved facts changed. Review the refreshed list and try again.", stale.editMessage())
        assertFalse(store.replaceAt(1, "Project A", "Project B"))
        assertTrue(saved.contentEquals(folder.root.resolve("memory.md").readBytes()))
        assertEquals(MemoryEditResult.SAVED, store.replaceAtResult(1, "Project C", "Project B"))
        assertEquals(listOf("Project A", "Project C"), store.all())
    }
}
