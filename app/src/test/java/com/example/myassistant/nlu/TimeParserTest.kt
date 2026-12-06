package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 12 positive clock-time phrases + negatives (T-021 acceptance). */
class TimeParserTest {
    private fun p(s: String) = TimeParser.parse(s)

    @Test fun colon() = assertEquals(ParsedTime(6, 30), p("6:30"))
    @Test fun spaced_pm() = assertEquals(ParsedTime(18, 30), p("6 30 pm"))
    @Test fun am() = assertEquals(ParsedTime(7, 0), p("7 am"))
    @Test fun half_past_word() = assertEquals(ParsedTime(6, 30), p("half past six"))
    @Test fun tomorrow_at() = assertEquals(ParsedTime(7, 0, 1), p("tomorrow at 7"))
    @Test fun colon_am() = assertEquals(ParsedTime(6, 30), p("6:30 am"))
    @Test fun pm() = assertEquals(ParsedTime(19, 0), p("7 pm"))
    @Test fun wake_me_phrase() = assertEquals(ParsedTime(6, 30), p("wake me at 6:30 am"))
    @Test fun alarm_phrase() = assertEquals(ParsedTime(19, 0), p("set an alarm for 7 pm"))
    @Test fun noon() = assertEquals(ParsedTime(12, 0), p("noon"))
    @Test fun midnight() = assertEquals(ParsedTime(0, 0), p("midnight"))
    @Test fun quarter_past() = assertEquals(ParsedTime(7, 15), p("quarter past seven"))

    // extras
    @Test fun quarter_to() = assertEquals(ParsedTime(7, 45), p("quarter to eight"))
    @Test fun word_time() = assertEquals(ParsedTime(6, 30), p("six thirty"))
    @Test fun half_past_pm() = assertEquals(ParsedTime(18, 30), p("half past six pm"))
    @Test fun twelve_am() = assertEquals(ParsedTime(0, 0), p("12 am"))
    @Test fun twelve_pm() = assertEquals(ParsedTime(12, 0), p("12 pm"))
    @Test fun dotted_and_spaced_meridiem() {
        assertEquals(ParsedTime(7, 0), p("7 a.m."))
        assertEquals(ParsedTime(7, 0), p("7 a m"))
        assertEquals(ParsedTime(19, 0), p("7 p.m."))
        assertEquals(ParsedTime(19, 0), p("7 p m"))
        assertEquals(ParsedTime(18, 0), p("6 in the evening"))
        assertEquals(ParsedTime(8, 0), p("8 in the morning"))
        assertEquals(ParsedTime(21, 0), p("9 tonight"))
    }

    // negatives: must not parse durations or unrelated text
    @Test fun duration_not_a_time() = assertNull(p("remind me in 5 minutes"))
    @Test fun unrelated() = assertNull(p("call mom"))
    @Test fun question() = assertNull(p("what is a timer"))
}
