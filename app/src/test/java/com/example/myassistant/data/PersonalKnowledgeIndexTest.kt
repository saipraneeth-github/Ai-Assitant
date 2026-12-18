package com.example.myassistant.data

import com.example.myassistant.core.AnswerOrigin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalKnowledgeIndexTest {

    @Test fun filtering_precedes_loading_and_a_narrow_cache_does_not_hide_other_sources() = runTest {
        var chats = 0
        var facts = 0
        var notes = 0
        val index = PersonalKnowledgeIndex(
            loadNotes = { notes++; listOf(NoteEntity(text = "Cedar station", createdAt = 1L)) },
            loadMemories = { facts++; listOf("Cedar station map") },
            loadChats = { chats++; emptyList() },
        )
        assertTrue(index.formatForGemma("Cedar station").isNotEmpty())
        assertEquals(0, chats)
        assertEquals(0, facts)
        assertEquals("memory", index.search("Cedar", allowedSources = setOf("memory")).single().source)
        assertEquals(1, notes)
        assertEquals(0, chats)
        assertEquals(1, index.stats().notes)
        assertEquals(1, chats)
        assertEquals(1, index.stats().memories)
    }

    @Test
    fun ranks_relevant_matches_across_notes_reminders_memory_and_chats() = runTest {
        val now = System.currentTimeMillis()
        val index = PersonalKnowledgeIndex(
            loadNotes = {
                listOf(
                    NoteEntity(id = 1, text = "Odisha winter trip train backup from Hyderabad with 5 friends", createdAt = now - 3_600_000),
                    NoteEntity(id = 2, text = "Buy milk and coffee beans", createdAt = now - 7_200_000),
                )
            },
            loadReminders = {
                listOf(
                    ReminderEntity(id = 1, text = "Book Odisha train tickets", triggerAt = now + 3_600_000, fired = false),
                )
            },
            loadMemories = {
                listOf("User lives in Visakhapatnam", "Prefer train plus scooty backup for Odisha trip")
            },
            loadChats = {
                listOf(
                    SavedChatSession(
                        id = "s1",
                        title = "Odisha planning",
                        createdAtMs = now - 86_400_000,
                        updatedAtMs = now - 86_400_000,
                        messages = listOf(
                            SavedChatMessage(
                                isUser = true,
                                text = "Compare road trip vs train backup for Odisha winter trip",
                                timestampMs = now - 86_400_000,
                                origin = AnswerOrigin.LOCAL,
                            ),
                        ),
                    ),
                )
            },
        )

        val hits = index.search("Odisha trip train backup", limit = 5)
        assertTrue("Expected at least 3 cross-source matches", hits.size >= 3)
        assertTrue(hits.none { it.text.contains("coffee beans") })
        assertTrue(hits.any { it.source == "note" })
        assertTrue(hits.any { it.source == "reminder" || it.source == "memory" || it.source == "chat" })
    }

    @Test
    fun supports_plural_and_prefix_stem_matching() = runTest {
        val index = PersonalKnowledgeIndex(
            loadNotes = { listOf(NoteEntity(id = 1, text = "System design interview preparation checklist", createdAt = 1_000L)) },
            loadReminders = { emptyList() },
            loadMemories = { emptyList() },
        )

        val hits = index.search("interviews prep")
        assertEquals(1, hits.size)
        assertEquals("note", hits.first().source)
    }

    @Test
    fun enforces_character_budget_for_gemma_grounding() = runTest {
        val longText = "Hyderabad system design architecture notes ".repeat(12).trim()
        val index = PersonalKnowledgeIndex(
            loadNotes = {
                (1..6).map { i -> NoteEntity(id = i.toLong(), text = "Entry $i: $longText", createdAt = i * 1_000L) }
            },
            loadReminders = { emptyList() },
            loadMemories = { emptyList() },
        )

        val formatted = index.formatForGemma("Hyderabad architecture", limit = 4, maxTotalChars = 500)
        assertTrue(formatted.isNotEmpty())
        assertTrue(formatted.size <= 3)
    }
}
