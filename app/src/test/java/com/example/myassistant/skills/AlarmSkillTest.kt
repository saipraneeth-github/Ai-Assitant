package com.example.myassistant.skills

import com.example.myassistant.core.Utterance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlarmSkillTest {
    @Test fun a_question_about_a_missed_alarm_never_sets_another_alarm() {
        val question = com.example.myassistant.core.Utterance("Why didn't the 10:30 alarm go off?")
        org.junit.Assert.assertNull(AlarmSkill().match(question))
        org.junit.Assert.assertTrue(ReminderStatusSkill.isStatusQuestion(question.text))
    }

    private val skill = AlarmSkill()
    private fun slots(s: String) = skill.match(Utterance(s))?.slots

    @Test fun wake_me() {
        val s = slots("wake me at 6:30 am")
        assertEquals("6", s?.get("hour"))
        assertEquals("30", s?.get("minute"))
    }

    @Test fun set_alarm_pm() {
        val s = slots("set an alarm for 7 pm")
        assertEquals("19", s?.get("hour"))
        assertEquals("0", s?.get("minute"))
    }

    @Test fun tomorrow_offset() {
        val s = slots("set an alarm for tomorrow at 7")
        assertEquals("7", s?.get("hour"))
        assertEquals("1", s?.get("dayOffset"))
    }

    // negatives: no alarm keyword, or no parseable time
    @Test fun no_keyword() = assertNull(slots("6:30 am"))
    @Test fun no_time() = assertNull(slots("set an alarm"))
    @Test fun not_a_timer() = assertNull(slots("set a timer for 5 minutes"))

    @Test fun format_clock() {
        assertEquals("6:30 AM", formatClock(6, 30))
        assertEquals("7 PM", formatClock(19, 0))
        assertEquals("12 AM", formatClock(0, 0))
        assertEquals("12 PM", formatClock(12, 0))
    }
}
