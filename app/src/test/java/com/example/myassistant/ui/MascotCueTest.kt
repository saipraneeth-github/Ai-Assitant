package com.example.myassistant.ui

import com.example.myassistant.core.AssistantState
import org.junit.Assert.assertEquals
import org.junit.Test

class MascotCueTest {
    @Test fun matches_activity_during_processing_and_speech() {
        for (state in listOf(AssistantState.THINKING, AssistantState.SPEAKING)) {
            assertEquals(MascotCue.CELEBRATE, mascotCue(state, "Thank you"))
            assertEquals(MascotCue.NAVIGATE, mascotCue(state, "Navigate home"))
            assertEquals(MascotCue.DOCUMENT, mascotCue(state, "Read this PDF"))
            assertEquals(MascotCue.MAIL, mascotCue(state, "Check my e-mails"))
            assertEquals(MascotCue.CLOCK, mascotCue(state, "Remind me to check email"))
            assertEquals(MascotCue.MUSIC, mascotCue(state, "play music"))
            assertEquals(MascotCue.SEARCH, mascotCue(state, "find my playlist"))
            assertEquals(MascotCue.NONE, mascotCue(state, "research musicals"))
        }
    }

    @Test fun clears_old_activity_when_listening_or_idle() {
        assertEquals(MascotCue.NONE, mascotCue(AssistantState.IDLE, "email"))
        assertEquals(MascotCue.NONE, mascotCue(AssistantState.LISTENING, "timer", true))
        assertEquals(MascotCue.RETRY, mascotCue(AssistantState.IDLE, "music", true))
    }
}
