package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeatherParserTest {
    private fun p(s: String) = WeatherParser.parse(s)

    @Test fun bare_weather() {
        val q = p("weather")!!
        assertNull(q.city); assertEquals(false, q.tomorrow)
    }

    @Test fun whats_the_weather() {
        val q = p("what's the weather")!!
        assertNull(q.city)
    }

    @Test fun weather_in_city() {
        val q = p("weather in london")!!
        assertEquals("london", q.city)
    }

    @Test fun whats_the_weather_in_city() {
        val q = p("what's the weather in new york")!!
        assertEquals("new york", q.city)
    }

    @Test fun weather_tomorrow() {
        val q = p("weather tomorrow")!!
        assertNull(q.city); assertEquals(true, q.tomorrow)
    }

    @Test fun weather_in_city_tomorrow() {
        val q = p("weather in paris tomorrow")!!
        assertEquals("paris", q.city); assertEquals(true, q.tomorrow)
    }

    @Test fun weather_tomorrow_in_city() {
        val q = p("weather tomorrow in paris")!!
        assertEquals("paris", q.city); assertEquals(true, q.tomorrow)
    }

    @Test fun forecast_for_city() {
        val q = p("forecast for tokyo")!!
        assertEquals("tokyo", q.city)
    }

    @Test fun will_it_rain_tomorrow() {
        val q = p("will it rain tomorrow")!!
        assertNull(q.city); assertEquals(true, q.tomorrow)
    }

    @Test fun will_it_rain_in_city() {
        val q = p("will it rain in mumbai")!!
        assertEquals("mumbai", q.city)
    }

    @Test fun forecast_for_tomorrow_no_city() {
        val q = p("forecast for tomorrow")!!
        assertNull(q.city); assertEquals(true, q.tomorrow)
    }

    @Test fun how_is_the_weather_today() {
        assertEquals(WeatherQuery(null, false), p("how is the weather today"))
        assertEquals(WeatherQuery("pune", true), p("how's the weather in pune tomorrow"))
        assertNull(p("i wish we were done today"))
    }

    // negatives
    @Test fun not_weather() = assertNull(p("set a timer"))
    @Test fun note() = assertNull(p("note buy milk"))
    @Test fun random() = assertNull(p("hello there"))
}
