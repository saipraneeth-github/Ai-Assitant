package com.example.myassistant.ui

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.Spoken
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceIssueTest {
    @Test fun resolved_voice_cards_disappear_without_altering_chat_history() {
        val failure = TranscriptEntry(TranscriptEntry.Kind.RESPONDED, Spoken.NEED_MIC)
        val question = TranscriptEntry(TranscriptEntry.Kind.HEARD, "Hello")
        val history = listOf(failure, failure, question)
        assertEquals(listOf(question), visibleChatEntries(history, false))
        assertEquals(3, history.size)
        assertEquals(listOf(failure), visibleChatEntries(history.take(2), false))
        assertEquals(emptyList<TranscriptEntry>(), visibleChatEntries(history.take(2), true))
        val retry = failure.copy(text = Spoken.DIDNT_CATCH)
        assertEquals(listOf(retry), visibleChatEntries(listOf(failure, retry), true))
    }

    @Test fun only_plain_local_voice_failures_offer_recovery() {
        for (message in listOf(Spoken.STT_UNAVAILABLE, Spoken.NEED_MIC, Spoken.DIDNT_CATCH)) {
            val issue = TranscriptEntry(TranscriptEntry.Kind.RESPONDED, message)
            assertNotNull(voiceIssue(issue))
            assertNull(voiceIssue(issue.copy(kind = TranscriptEntry.Kind.HEARD)))
            assertNull(voiceIssue(issue.copy(origin = AnswerOrigin.GEMMA)))
            assertNull(voiceIssue(issue.copy(lookupSuggestion = "example")))
        }
    }
}
