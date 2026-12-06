package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationParserTest {
    @Test fun open_maps_and_navigate_with_destination() {
        assertEquals(
            NavigationCommand("Madhapur", "Maps"),
            NavigationParser.command("Open Maps and navigate to Madhapur."),
        )
    }

    @Test fun navigate_to() = assertEquals("the airport", NavigationParser.parse("navigate to the airport"))
    @Test fun directions_to() = assertEquals("home", NavigationParser.parse("directions to home"))
    @Test fun take_me_to() = assertEquals("work", NavigationParser.parse("take me to work"))
    @Test fun get_directions_to() = assertEquals("central park", NavigationParser.parse("get directions to central park"))
    @Test fun navigate_without_to() = assertEquals("the station", NavigationParser.parse("navigate the station"))
    @Test fun drive_home() = assertEquals("home", NavigationParser.parse("drive home"))
    @Test fun drive_me_to_work() = assertEquals("work", NavigationParser.parse("drive me to work"))
    @Test fun head_to_airport() = assertEquals("the airport", NavigationParser.parse("head to the airport"))
    @Test fun open_google_maps_and_drive() = assertEquals(
        NavigationCommand("the airport", "Google Maps"),
        NavigationParser.command("Open Google Maps and drive to the airport."),
    )

    @Test fun not_navigation() = assertNull(NavigationParser.parse("set a timer"))
    @Test fun open_app_not_navigation() = assertNull(NavigationParser.parse("open spotify"))
    @Test fun empty_destination() = assertNull(NavigationParser.parse("navigate to"))
}
