package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.PersonalKnowledgeIndex
import com.example.myassistant.data.SavedChatMessage
import com.example.myassistant.data.SavedChatSession
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueHistoryTest {
    @Test fun long_chat_preserves_references_and_resets_on_switch() = runTest {
        val prompts = mutableListOf<String>()
        val engine = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int) =
                flowOf("Fixture answer.").also { prompts.add(prompt) }
        }
        val local = OfflineAnswer(engine, lookupsEnabled = { false }, lookup = { _, _ -> error("web") })
        local.hydrateContext(listOf(
            "Our first stop is Pune, second stop is Vizag on 17 July." to "Train 915.",
            "Show my reminders" to "Private stop reminder.",
        ) + (1..10).map { "Other subject $it" to "Unrelated $it." })
        val question = "Which stop was second?"
        local.answer(stubContext, Utterance(question))
        val first = JSONObject(prompts.single().substringAfterLast('\n'))
        assertEquals(0, first.getJSONArray("recent").length()) // all six recent turns are unrelated
        val old = first.getJSONArray("older")
        assertEquals(1, old.length())
        assertTrue(old.getJSONObject(0).getString("user").contains("Vizag on 17 July"))
        assertEquals("Train 915.", old.getJSONObject(0).getString("assistant"))
        assertFalse(prompts.single().contains("Private stop reminder"))
        local.recordTurn("Correction: the second stop is Kochi.", "Updated.")
        local.answer(stubContext, Utterance(question))
        assertTrue(prompts.last().indexOf("Kochi") > prompts.last().indexOf("Vizag"))
        local.hydrateContext(listOf("Another chat" to "No trip here."))
        local.answer(stubContext, Utterance(question))
        assertFalse(prompts.last().contains("Vizag"))
        assertFalse(prompts.last().contains("Kochi"))
        local.clearContext()
        local.answer(stubContext, Utterance(question))
        val clean = JSONObject(prompts.last().substringAfterLast('\n'))
        assertEquals(0, clean.getJSONArray("older").length())
        assertEquals(0, clean.getJSONArray("recent").length())
    }

    @Test fun quoted_reuse_is_bounded_and_does_not_retain_old_or_hidden_content() {
        val history = DialogueHistory()
        repeat(60) { history.add("Topic $it \"test\"\n", "Line $it " + "x".repeat(300), it == 59) }
        val text = "Topic \"test\"\n{bad JSON}"
        val payload = history.payload(text, false)
        assertEquals(payload, history.payload(text, false))
        val json = JSONObject(payload)
        assertEquals(text, json.getString("current"))
        assertTrue(json.getJSONArray("older").length() in 1..3)
        assertTrue(json.getJSONArray("older").toString().length <= 642)
        assertFalse(payload.contains("Topic 0 "))
        assertFalse(payload.contains("Topic 59 "))
        assertTrue(history.payload(text, true).contains("Topic 59 "))
    }

    @Test fun implicit_grounding_excludes_cached_facts_and_other_chats_but_explicit_search_keeps_them() = runTest {
        val index = PersonalKnowledgeIndex(
            loadMemories = { listOf("Trip stop old fact 215") },
            loadChats = { listOf(SavedChatSession("c1", "Loop", 1, 2,
                listOf(SavedChatMessage(true, "Trip stop other chat 310", origin = AnswerOrigin.LOCAL)))) },
        )
        assertEquals(2, index.search("trip stop").size)
        assertTrue(index.formatForGemma("trip stop").isEmpty())
    }

    @Test fun compact_history_retains_a_middle_match_and_limits_the_escaped_window() {
        val history = DialogueHistory()
        val old = "Background ".repeat(19) + "Cedar locker P-14 on 22 May " + "filler ".repeat(28)
        history.add(old, "Local itinerary.", false)
        repeat(6) { n -> history.add("Question $n " + "ab ".repeat(175), "Answer $n " + "xy ".repeat(120), false) }
        val current = "Which Cedar locker did we select? \"Keep the date.\""
        val json = JSONObject(history.payload(current, false))
        assertEquals(current, json.getString("current"))
        assertTrue(json.getJSONArray("older").getJSONObject(0).getString("user").contains("Cedar locker P-14 on 22 May"))
        assertEquals(0, json.getJSONArray("recent").length())
        val window = JSONObject(history.payload("Question about ab", false)).getJSONArray("recent")
        assertTrue(window.toString().length <= 2402)
        assertTrue(window.getJSONObject(window.length() - 1).getString("assistant").startsWith("Answer 5"))
        assertTrue(window.length() < 6)
        history.clear()
        assertFalse(history.payload(current, false).contains("P-14"))
    }

    @Test fun identical_older_extracts_are_not_repeated_and_the_current_request_stays_verbatim() {
        val history = DialogueHistory()
        repeat(8) { n ->
            history.add("Tamarind meeting", "Room 814", false)
            history.add("Session $n", "End", false)
        }
        val question = "What room for Tamarind? \n \"Check\""
        val parsed = JSONObject(history.payload(question, false))
        assertEquals(1, parsed.getJSONArray("older").length())
        assertEquals(question, parsed.getString("current"))
    }

    @Test fun unrelated_or_repeated_personal_grounding_does_not_pad_local_prompt() = runTest {
        val prompts = mutableListOf<String>()
        val engine = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int) =
                flowOf("Synthetic response.").also { prompts.add(prompt) }
        }
        val local = OfflineAnswer(
            engine, lookup = { _, _ -> error("No remote calls") }, lookupsEnabled = { false },
            personalMemories = { listOf("Bike warranty 784.", "Bike paint 287.") },
            retrievePersonalContext = { listOf("[note] Bike warranty 784.", "[note] Bike warranty 971.") },
        )
        local.answer(stubContext, Utterance("When is my bike warranty?"))
        val prompt = prompts.single()
        assertEquals(1, Regex("784").findAll(prompt).count())
        assertTrue(prompt.contains("971"))
        assertFalse(prompt.contains("287"))
        assertTrue(prompt.contains("NEED_WEB"))
    }

    @Test fun a_follow_up_keeps_only_the_current_topic_and_switches_without_old_turns() {
        val history = DialogueHistory()
        history.add("Explain Saturn", "A gas giant with rings.", false)
        assertTrue(history.payload("What are its rings made of?", false).contains("Saturn"))
        history.add("What are its rings made of?", "Mostly ice.", false)
        assertTrue(history.payload("Tell me more", false).contains("Saturn"))
        val fresh = history.payload("Explain sourdough", false)
        assertFalse(fresh.contains("Saturn"))
        assertFalse(fresh.contains("Mostly ice"))
        history.add("Explain sourdough", "Bread made with a starter.", false)
        val follow = history.payload("How does it work?", false)
        assertTrue(follow.contains("starter"))
        assertFalse(follow.contains("Saturn"))
        assertFalse(history.payload("What about Jupiter?", false).contains("starter"))
        assertFalse(history.payload("New topic: sourdough", false).contains("starter"))
        history.add("New topic: sourdough", "Fresh answer", false)
        assertFalse(history.payload("Tell me more about sourdough", false).contains("starter"))
    }

    @Test fun recent_labels_also_exclude_other_projects() {
        val history = DialogueHistory()
        history.add("Project B deadline", "Monday", false)
        assertFalse(history.payload("Project A deadline?", false).contains("Monday"))
        assertTrue(history.payload("Project B deadline?", false).contains("Monday"))
    }

    @Test fun older_label_must_be_adjacent_in_one_message_not_split_between_speakers() {
        val history = DialogueHistory()
        history.add("Project B has a deadline", "It is Monday.", false)
        history.add("Project", "A deadline is pending.", false)
        repeat(6) { history.add("Other question $it", "Answer $it", false) }
        val json = JSONObject(history.payload("What is the Project A deadline?", false))
        assertEquals(0, json.getJSONArray("older").length())
    }
}
