package com.example.myassistant.skills

import com.example.myassistant.core.FakeLlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import com.example.myassistant.data.NoteEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WriteAssistSkillTest {
    @Test fun draft_and_rewrite_pass_raw_payloads_and_never_send() = runTest {
        val input = "Deploy v1.2.RC to Test.User@Example.invalid,  Ref AbC-X!\nLine TWO."
        var seen = ""
        val engine = object : com.example.myassistant.core.LlmEngine by FakeLlmEngine(emptyList()) {
            override suspend fun generate(prompt: String, maxTokens: Int): String {
                seen = prompt
                return "Synthetic draft"
            }
        }
        val recorder = RecordingSkill("note")
        val assist = WriteAssistSkill(engine, notes, recorder) { true }
        for (prefix in listOf("Draft a reply saying: ", "REWRITE this Professionally, ")) {
            val u = Utterance(prefix + input)
            val response = assist.run(stubContext, u, checkNotNull(assist.match(u)))
            assertTrue(seen.contains("<text>\n$input\n</text>"))
            assertNull(response.pending)
            assertTrue(recorder.calls.isEmpty())
        }
    }

    private val notes = TestNoteDao()

    private fun skill(output: String, recorder: RecordingSkill = RecordingSkill("note"), modelAvailable: Boolean = true) =
        WriteAssistSkill(FakeLlmEngine(listOf(output)), notes, recorder, { modelAvailable })

    @Test fun rewrite_politely_produces_a_reviewable_draft_and_sends_nothing() = runTest {
        val assist = skill("Could you please send the report?")
        val utterance = Utterance("Rewrite this politely: send the report")
        val match = assist.match(utterance)
        assertNotNull(match)
        val response = assist.run(stubContext, utterance, match!!)
        assertEquals("Could you please send the report?", response.display)
        assertNull(response.pending)
        assertTrue(response.keyPoints.any { it.contains("Nothing was sent") })
    }

    @Test fun draft_a_short_reply_saying() = runTest {
        val assist = skill("I'll be a little late, sorry!")
        val utterance = Utterance("Draft a short reply saying I will be late")
        val response = assist.run(stubContext, utterance, assist.match(utterance)!!)
        assertEquals("I'll be a little late, sorry!", response.display)
        assertNull(response.pending)
    }

    @Test fun clean_up_last_note_confirms_then_saves_a_new_note_keeps_original() = runTest {
        notes.insert(NoteEntity(text = "buy milk and egss", createdAt = 1_000))
        val recorder = RecordingSkill("note")
        val assist = skill("Buy milk and eggs.", recorder)
        val utterance = Utterance("Clean up my last note")
        val response = assist.run(stubContext, utterance, assist.match(utterance)!!)
        assertTrue(response.spoken.contains("Save it as a new note?"))
        assertTrue(recorder.calls.isEmpty())
        assertEquals(1, notes.rows.size)
        response.pending!!.onReply(Utterance("yes"))
        assertEquals("Buy milk and eggs.", recorder.calls.single().slots["text"])
        assertEquals("add", recorder.calls.single().slots["op"])
        assertEquals(1, notes.rows.size) // original preserved; the recorder stands in for NotesSkill
    }

    @Test fun clean_up_with_no_notes_is_handled() = runTest {
        val assist = skill("unused")
        val utterance = Utterance("Clean up my last note")
        val response = assist.run(stubContext, utterance, assist.match(utterance)!!)
        assertTrue(response.spoken.contains("no notes"))
    }

    @Test fun missing_model_returns_install_hint() = runTest {
        val assist = skill("unused", modelAvailable = false)
        val utterance = Utterance("Rewrite this politely: send the report")
        val response = assist.run(stubContext, utterance, assist.match(utterance)!!)
        assertTrue(response.spoken.contains("isn't installed"))
    }

    @Test fun sanitizes_markdown_fences_and_draft_labels() = runTest {
        val assist = skill("```\nDraft: Could you please send it?\n```")
        val utterance = Utterance("Rewrite this politely: send it")
        val response = assist.run(stubContext, utterance, assist.match(utterance)!!)
        assertEquals("Could you please send it?", response.display)
    }

    @Test fun empty_model_output_fails_gracefully() = runTest {
        val assist = skill("")
        val utterance = Utterance("Draft a short reply saying I will be late")
        val response = assist.run(stubContext, utterance, assist.match(utterance)!!)
        assertTrue(response.spoken.contains("couldn't produce a draft"))
    }

    @Test fun unrelated_phrases_do_not_match() {
        val assist = skill("unused")
        assertNull(assist.match(Utterance("read my notes")))
        assertNull(assist.match(Utterance("rewrite the essay")))
    }
}
