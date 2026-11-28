package com.example.myassistant.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Direct tests of the pure duration parser (8 positive, 3 negative). */
class DurationParserTest {
    private fun secs(s: String) = DurationParser.parseSeconds(s.lowercase())

    @Test fun five_minutes() = assertEquals(300, secs("set a timer for 5 minutes"))
    @Test fun sums_units() = assertEquals(5400, secs("timer 1 hour 30 minutes"))
    @Test fun seconds() = assertEquals(45, secs("start a 45 second timer"))
    @Test fun half_hour() = assertEquals(1800, secs("half an hour timer"))
    @Test fun number_words() = assertEquals(600, secs("set a timer for ten minutes"))
    @Test fun article_a() = assertEquals(60, secs("timer for a minute"))
    @Test fun decimal_hours() = assertEquals(5400, secs("timer for 1.5 hours"))
    @Test fun ninety_seconds() = assertEquals(90, secs("timer for 90 seconds"))

    @Test fun no_duration() = assertNull(secs("what is a timer"))
    @Test fun no_unit() = assertNull(secs("timer for 5"))
    @Test fun unrelated() = assertNull(secs("call mom"))
}
