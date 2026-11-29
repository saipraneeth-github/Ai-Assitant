package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallParserTest {
    @Test fun call_name() = assertEquals("mom", CallParser.parse("call mom"))
    @Test fun phone_name() = assertEquals("dr smith", CallParser.parse("phone dr smith"))
    @Test fun dial_number() = assertEquals("911", CallParser.parse("dial 911"))
    @Test fun call_to_name() = assertEquals("mom", CallParser.parse("call to mom"))

    @Test fun bare_call_is_phrase_but_no_name() {
        assertTrue(CallParser.isCallPhrase("call"))
        assertNull(CallParser.parse("call"))
    }

    @Test fun call_with_name_is_phrase() = assertTrue(CallParser.isCallPhrase("call mom"))

    @Test fun not_a_call() {
        assertFalse(CallParser.isCallPhrase("set a timer"))
        assertNull(CallParser.parse("set a timer"))
    }

    @Test fun note_not_call() = assertFalse(CallParser.isCallPhrase("note call mom"))
    @Test fun call_to_nothing() = assertNull(CallParser.parse("call to"))
}
