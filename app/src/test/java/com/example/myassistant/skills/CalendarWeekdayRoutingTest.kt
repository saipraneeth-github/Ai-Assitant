package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.stubContext
import java.time.LocalDateTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalendarWeekdayRoutingTest {
    @Test
    fun explicit_weekday_requests_and_corrections_bypass_the_model() = runTest {
        val calls = mutableListOf<String>()
        val router = SkillRouter(
            skills = listOf(TimeDateSkill { LocalDateTime.of(2026, 1, 1, 12, 0) }),
            localFallback = { _, _ -> calls += "tools"; null },
            offlineAnswer = { _, _ -> calls += "model"; AssistantResponse("Model fallback") },
        )
        val examples = listOf(
            "In 2020, December 11th, what is the day?" to "December 11, 2020 was a Friday.",
            "On 2020 December 11th, you said the day was Tuesday but it was Friday, right?" to
                "December 11, 2020 was a Friday.",
            "What day of the week was 29 February 2024?" to "February 29, 2024 was a Thursday.",
            "What weekday is 2032-07-04?" to "July 4, 2032 falls on a Sunday.",
            "Did Apr. 17, 1987 fall on a Thursday?" to "April 17, 1987 was a Friday.",
            "Will August 31, 2099 be a Monday?" to "August 31, 2099 falls on a Monday.",
        )
        for ((question, expected) in examples) {
            assertEquals(question, expected, router.handle(stubContext, Utterance(question)).spoken)
        }
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun invalid_and_ambiguous_dates_do_not_fall_back_to_model() = runTest {
        val router = SkillRouter(
            listOf(TimeDateSkill()),
            offlineAnswer = { _, _ -> error("Calendar question reached the model") },
        )
        assertEquals("That isn't a valid calendar date. Please check the day, month, and year.",
            router.handle(stubContext, Utterance("What day was February 29, 1900?")).spoken)
        assertEquals("Which month do you mean? Please say the month by name.",
            router.handle(stubContext, Utterance("What day was 04/07/2032?")).spoken)
    }

    @Test
    fun time_date_does_not_claim_unrelated_dated_requests() {
        val skill = TimeDateSkill()
        listOf(
            "What happened on July 4, 2032?",
            "What day is my reminder on July 4, 2032?",
            "What day was the meeting on July 4, 2032?",
            "Tell me about December 11, 2020",
            "Was December 11, 2020 a holiday?",
            "What weekday was December 11, 2020 in this novel?",
            "Remind me on December 11, 2020",
            "Why is Friday called Friday?",
        ).forEach { assertNull(it, skill.match(Utterance(it))) }
    }
}
