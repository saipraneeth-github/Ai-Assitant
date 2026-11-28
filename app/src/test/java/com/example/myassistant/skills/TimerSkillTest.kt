package com.example.myassistant.skills

import com.example.myassistant.core.Utterance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimerSkillTest {
    private val skill = TimerSkill()
    private fun secs(s: String) = skill.match(Utterance(s))?.slots?.get("seconds")?.toInt()

    @Test fun five_minutes() = assertEquals(300, secs("Set a timer for 5 minutes"))
    @Test fun hour_and_half() = assertEquals(5400, secs("timer 1 hour 30 minutes"))
    @Test fun seconds() = assertEquals(45, secs("start a 45 second timer"))
    @Test fun half_hour() = assertEquals(1800, secs("half an hour timer"))
    @Test fun words() = assertEquals(600, secs("set a timer for ten minutes"))
    @Test fun article() = assertEquals(60, secs("timer for a minute"))
    @Test fun decimal() = assertEquals(5400, secs("timer for 1.5 hours"))
    @Test fun case_and_punctuation() = assertEquals(120, secs("Set a Timer for 2 minutes!"))

    // negatives
    @Test fun no_duration_means_no_match() = assertNull(secs("what is a timer"))
    @Test fun no_timer_word() = assertNull(secs("remind me in 5 minutes"))
    @Test fun unrelated() = assertNull(secs("call mom"))

    @Test fun format_duration() {
        assertEquals("1 hour 30 minutes", formatDuration(5400))
        assertEquals("45 seconds", formatDuration(45))
    }
}
