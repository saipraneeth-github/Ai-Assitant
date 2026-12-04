package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsParserTest {
    @Test fun explicit_send_keeps_original_message_text() {
        val command = SmsParser.parse("Send an SMS to Mom: Meet at Gate B.")!!
        assertTrue(command.send)
        assertEquals("Mom", command.name)
        assertEquals("Meet at Gate B.", command.body)
        assertFalse(SmsParser.parse("Text Mom saying hello")!!.send)
        assertNull(WhatsAppParser.parse("Send a text to Mom saying I'm on WhatsApp"))
        assertTrue(WhatsAppParser.parse("Send a text to Mom on WhatsApp saying Hi")!!.draft)
    }
    @Test fun text_with_body() {
        val c = SmsParser.parse("text mom saying i'm running late")!!
        assertEquals("mom", c.name)
        assertEquals("i'm running late", c.body)
    }

    @Test fun message_no_body() {
        val c = SmsParser.parse("message john")!!
        assertEquals("john", c.name)
        assertNull(c.body)
    }

    @Test fun text_to_name() {
        val c = SmsParser.parse("text to mom")!!
        assertEquals("mom", c.name)
        assertNull(c.body)
    }

    @Test fun sms_with_body() {
        val c = SmsParser.parse("sms alice saying hello there")!!
        assertEquals("alice", c.name)
        assertEquals("hello there", c.body)
    }

    @Test fun bare_text_is_phrase_but_no_parse() {
        assertTrue(SmsParser.isSmsPhrase("text"))
        assertNull(SmsParser.parse("text"))
    }

    @Test fun text_name_is_phrase() = assertTrue(SmsParser.isSmsPhrase("text mom"))

    @Test fun not_sms() {
        assertFalse(SmsParser.isSmsPhrase("call mom"))
        assertNull(SmsParser.parse("call mom"))
    }

    @Test fun note_not_sms() = assertFalse(SmsParser.isSmsPhrase("note text mom"))
}
