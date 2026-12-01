package com.example.myassistant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesCodecTest {
    @Test fun labels_are_normalized() {
        assertEquals("home", PlacesCodec.normalizeLabel("Home"))
        assertEquals("my gym", PlacesCodec.normalizeLabel("  My   Gym "))
        assertEquals("work-2", PlacesCodec.normalizeLabel("Work-2"))
    }

    @Test fun invalid_labels_are_rejected() {
        assertNull(PlacesCodec.normalizeLabel(""))
        assertNull(PlacesCodec.normalizeLabel("   "))
        assertNull(PlacesCodec.normalizeLabel("a".repeat(41)))
        assertNull(PlacesCodec.normalizeLabel("home@work"))
    }

    @Test fun encode_decode_round_trip() {
        val places = mapOf("home" to "12 MG Road, Hyderabad", "work" to "HITEC City")
        val decoded = PlacesCodec.decode(PlacesCodec.encode(places))
        assertEquals(places, decoded)
    }

    @Test fun decode_handles_null_blank_and_malformed() {
        assertTrue(PlacesCodec.decode(null).isEmpty())
        assertTrue(PlacesCodec.decode("  ").isEmpty())
        assertTrue(PlacesCodec.decode("not json").isEmpty())
        assertTrue(PlacesCodec.decode("{\"home\":\"\"}").isEmpty())
    }
}
