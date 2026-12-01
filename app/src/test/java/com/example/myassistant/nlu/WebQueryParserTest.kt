package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebQueryParserTest {
    @Test fun search_for() {
        val q = WebQueryParser.parse("search for electric cars")!!
        assertEquals("electric cars", q.query); assertEquals(0.7f, q.score)
    }

    @Test fun look_up() {
        val q = WebQueryParser.parse("look up the eiffel tower")!!
        assertEquals("the eiffel tower", q.query); assertEquals(0.7f, q.score)
    }

    @Test fun latest_news_on() {
        val q = WebQueryParser.parse("latest news on spacex")!!
        assertEquals("latest news on spacex", q.query); assertEquals(0.7f, q.score)
    }

    @Test fun who_is() {
        val q = WebQueryParser.parse("who is the prime minister of canada")!!
        assertEquals("the prime minister of canada", q.query); assertEquals(0.3f, q.score)
    }

    @Test fun what_is() {
        val q = WebQueryParser.parse("what is a black hole")!!
        assertEquals("a black hole", q.query); assertEquals(0.3f, q.score)
    }

    @Test fun tell_me_about() {
        val q = WebQueryParser.parse("tell me about quantum computing")!!
        assertEquals("quantum computing", q.query); assertEquals(0.3f, q.score)
    }

    @Test fun what_is_a_timer_routes_web_low_score() {
        val q = WebQueryParser.parse("what is a timer")!!
        assertEquals(0.3f, q.score)   // timer skill needs a duration, so this falls to web
    }

    // negatives
    @Test fun set_a_timer_not_web() = assertNull(WebQueryParser.parse("set a timer for 5 minutes"))
    @Test fun call_not_web() = assertNull(WebQueryParser.parse("call mom"))
    @Test fun bare_search() = assertNull(WebQueryParser.parse("search"))
    @Test fun gibberish() = assertNull(WebQueryParser.parse("hello there"))
}
