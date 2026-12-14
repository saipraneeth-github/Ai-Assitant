package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TeluguEnglishCommandTest {
    @Test fun recognizes_native_and_romanized_app_opening_without_guessing_the_app() {
        for (phrase in listOf("settings ఓపెన్ చెయ్యి", "settings open cheyyi", "calculator open cheyandi",
            "calculator తెరువు", "సెట్టింగ్స్ ఓపెన్ చేయండి")
        ) {
            val expected = if (phrase.startsWith("calculator")) "calculator" else "settings"
            assertEquals(DeviceCommand(DeviceAction.OPEN_APP, expected), DeviceParser.parse(phrase))
        }
    }

    @Test fun preserves_song_titles_and_only_searches() {
        assertEquals(MediaCommand(MediaAction.SEARCH, "Blue in Green", searchOnly = true),
            MediaParser.parse("Blue in Green పాట వెతుకు"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "Aagadu", "OpenTune Prototype", searchOnly = true),
            MediaParser.parse("Aagadu paata vetuku in OpenTune Prototype"))
        assertEquals(MediaCommand(MediaAction.SEARCH, "", searchOnly = true),
            MediaParser.parse("పాట వెతుకు"))
    }

    @Test fun does_not_turn_negative_requests_or_unrelated_text_into_commands() {
        assertNull(DeviceParser.parse("don't open settings"))
        assertNull(DeviceParser.parse("don't open the camera open cheyyi"))
        assertNull(DeviceParser.parse("settings ఓపెన్ వద్దు"))
        assertNull(DeviceParser.parse("https://example.com open cheyyi"))
        assertNull(MediaParser.parse("don't search for Blue in Green పాట వెతుకు"))
        assertNull(MediaParser.parse("remind me to find Blue in Green paata vetuku"))
    }
}
