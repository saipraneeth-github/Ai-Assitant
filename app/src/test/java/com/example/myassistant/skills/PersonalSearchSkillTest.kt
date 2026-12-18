package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.NoteEntity
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.testLocalFileCipher
import com.example.myassistant.data.ReminderEntity
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalSearchSkillTest {
    private val dir = Files.createTempDirectory("memory-test").toFile()
    private val memory = PersonalMemoryStore(dir, testLocalFileCipher)
    private val notes = TestNoteDao()
    private val reminders = TestReminderDao()

    @After fun tearDown() {
        dir.walkBottomUp().forEach { it.delete() }
    }

    private suspend fun seed() {
        notes.insert(NoteEntity(text = "Bike warranty ends in March", createdAt = 1_000))
        notes.insert(NoteEntity(text = "Grocery budget is 2000 rupees", createdAt = 2_000))
        reminders.insert(ReminderEntity(text = "Check the bike warranty", triggerAt = 5_000))
        memory.remember("The bike service is on Friday")
    }

    private fun skill(llm: LlmEngine? = null, modelAvailable: Boolean = false) =
        PersonalSearchSkill(notes, reminders, memory, llm, { modelAvailable })

    @Test fun recall_works_without_any_model_and_shows_timestamps() = runTest {
        seed()
        val search = skill()
        val utterance = Utterance("What did I say about the bike?")
        val match = search.match(utterance)
        assertNotNull(match)
        val response = search.run(stubContext, utterance, match!!)
        assertTrue(response.keyPoints.any { it.startsWith("[note ·") && it.contains("Bike warranty") })
        assertTrue(response.keyPoints.any { it.startsWith("[reminder ·") && it.contains("bike warranty") })
        assertTrue(response.keyPoints.any { it.startsWith("[memory ·") && it.contains("bike service") })
        assertTrue(response.display.contains("delete my last note"))
    }

    @Test fun only_a_user_requested_search_can_retrieve_personal_content() = runTest {
        seed()
        val registry = LocalToolRegistry(phoneSkillDelegation(listOf(skill())))
        val proposal = """{"intent":"phone_skill","skill":"personal_search","command":"search my notes for bike"}"""
        for (question in listOf("Check which places are worth visiting with friends", "Search my notes for car")) {
            assertNull(registry.dispatch(proposal, stubContext, Utterance(question), question))
        }
        val request = "Search my notes for bike"
        val result = checkNotNull(registry.dispatch(proposal, stubContext, Utterance(request), request))
        assertTrue(result.keyPoints.single().contains("Bike warranty"))
        val search = skill()
        val memoryOnly = Utterance("What did I say about Friday?")
        val response = search.run(stubContext, memoryOnly, checkNotNull(search.match(memoryOnly)))
        assertTrue(response.display.contains("bike service"))
        assertTrue(!response.display.contains("delete my last note"))
    }

    @Test fun memory_scope_never_returns_a_note_or_reminder() = runTest {
        seed()
        val search = skill()
        for (text in listOf("Search my memory for bike", "Ask my memory about bike")) {
            val u = Utterance(text)
            val response = search.run(stubContext, u, checkNotNull(search.match(u)))
            assertTrue(response.keyPoints.single().startsWith("[memory"))
        }
        val restricted = PersonalSearchSkill(notes, reminders, memory, permittedSources = { setOf("note") })
        val u = Utterance("Search my memory for bike")
        val response = restricted.run(stubContext, u, checkNotNull(restricted.match(u)))
        assertTrue(response.keyPoints.isEmpty())
        assertTrue(response.spoken.contains("settings"))
    }

    @Test fun search_my_notes_for_warranty_matches() = runTest {
        seed()
        val search = skill()
        val utterance = Utterance("Search my notes for warranty")
        val response = search.run(stubContext, utterance, search.match(utterance)!!)
        assertTrue(response.keyPoints.any { it.contains("Warranty") || it.contains("warranty") })
    }

    @Test fun ask_mode_passes_only_matched_excerpts_to_the_model() = runTest {
        seed()
        val llm = RecordingLlm("The bike warranty ends in March.")
        val search = skill(llm, modelAvailable = true)
        val utterance = Utterance("Ask my notes about the bike warranty")
        val response = search.run(stubContext, utterance, search.match(utterance)!!)
        assertEquals("The bike warranty ends in March.", response.spoken)
        assertEquals(AnswerOrigin.GEMMA, response.origin)
        val prompt = llm.prompts.single()
        assertTrue(prompt.contains("Bike warranty ends in March"))
        assertTrue(!prompt.contains("Grocery budget"))
    }

    @Test fun ask_mode_falls_back_to_matched_notes_when_model_unavailable() = runTest {
        seed()
        val search = skill(llm = null, modelAvailable = false)
        val utterance = Utterance("What do my notes say about the bike?")
        val response = search.run(stubContext, utterance, search.match(utterance)!!)
        assertTrue(response.display.contains("[note ·"))
        assertEquals(AnswerOrigin.LOCAL, response.origin)
    }

    @Test fun no_matches_is_handled() = runTest {
        seed()
        val search = skill()
        val utterance = Utterance("What did I say about the passport?")
        val response = search.run(stubContext, utterance, search.match(utterance)!!)
        assertTrue(response.spoken.contains("couldn't find anything"))
    }

    @Test fun unrelated_phrases_do_not_match() {
        val search = skill()
        assertNull(search.match(Utterance("read my notes")))
        assertNull(search.match(Utterance("what do you remember about bike")))
    }

    private class RecordingLlm(private val answer: String) : LlmEngine {
        val prompts = mutableListOf<String>()
        override val isLoaded: Boolean = true
        override suspend fun load() = Unit
        override fun generateStream(prompt: String, maxTokens: Int): Flow<String> = flow {
            prompts += prompt
            emit(answer)
        }
        override fun unload() = Unit
    }
}
