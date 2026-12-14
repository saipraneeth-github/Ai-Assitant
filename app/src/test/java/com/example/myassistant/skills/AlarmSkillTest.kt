package com.example.myassistant.skills

import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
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


    @Test fun dated_and_repeating_requests_never_reach_the_clock_handoff() = runTest {
        val alarms = mutableListOf<Pair<Int, Int>>()
        val router = SkillRouter(listOf(AlarmSkill { _, hour, minute -> alarms += hour to minute }))
        listOf(
            "set an alarm for tomorrow at 7 pm",
            "wake me at 7 am tomorrow",
            "set an alarm today at 7 am",
            "set an alarm on Friday at 9 pm",
            "set an alarm for January 12 at 6:30 am",
            "wake me at 6 am on 2027-01-12",
            "set an alarm for the 12th at 7 am",
            "set an alarm every day at 7 am",
        ).forEach { phrase ->
            val response = router.handle(stubContext, Utterance(phrase))
            assertTrue(phrase, response.spoken.startsWith("I didn't set an alarm."))
        }
        assertTrue(alarms.isEmpty())
    }

    @Test fun undated_clock_request_hands_off_once_without_claiming_it_was_set() = runTest {
        val alarms = mutableListOf<Pair<Int, Int>>()
        val router = SkillRouter(listOf(AlarmSkill { _, hour, minute -> alarms += hour to minute }))
        val response = router.handle(stubContext, Utterance("wake me at 6:30 am"))
        assertEquals(listOf(6 to 30), alarms)
        assertEquals("I sent the 6:30 AM alarm request to Clock.", response.spoken)
    }

    @Test fun a_model_rewrite_cannot_invent_an_alarm_or_strip_the_day() = runTest {
        val alarms = mutableListOf<Pair<Int, Int>>()
        val registry = LocalToolRegistry(phoneSkillDelegation(listOf(AlarmSkill { _, hour, minute ->
            alarms += hour to minute
        })))
        val proposal = """{"intent":"phone_skill","skill":"alarm","command":"set an alarm for 7 pm"}"""
        suspend fun dispatch(original: String) = registry.dispatch(
            proposal, stubContext, Utterance(original), original,
        )
        assertNull(dispatch("what time is my alarm"))
        assertNull(dispatch("set an alarm for tomorrow at 7 pm"))
        assertNull(dispatch("set an alarm for 8 pm"))
        assertTrue(alarms.isEmpty())
        assertTrue(dispatch("wake me at 7 pm")?.spoken.orEmpty().contains("7 PM"))
        assertEquals(listOf(19 to 0), alarms)
    }

    @Test fun clock_permission_failure_is_not_reported_as_an_alarm() = runTest {
        val router = SkillRouter(listOf(AlarmSkill { _, _, _ -> throw SecurityException() }))
        val result = router.handle(stubContext, Utterance("set an alarm for 6:30 am"))
        assertEquals("Android didn't let me send the alarm request to Clock.", result.spoken)
    }
    @Test fun format_clock() {
        assertEquals("6:30 AM", formatClock(6, 30))
        assertEquals("7 PM", formatClock(19, 0))
        assertEquals("12 AM", formatClock(0, 0))
        assertEquals("12 PM", formatClock(12, 0))
    }
}
