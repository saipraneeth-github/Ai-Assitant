package com.example.myassistant.nlu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteParserTest {
    @Test fun last_note_and_plural_have_different_read_limits() {
        assertEquals(1, p("what was my last note")?.readLimit)
        assertEquals(1, p("read my note")?.readLimit)
        assertEquals(5, p("show my notes")?.readLimit)
    }

    private fun p(s: String) = NoteParser.parse(s)

    @Test fun note_buy_milk() = assertEquals(NoteCommand(NoteCommand.Op.ADD, "buy milk"), p("note buy milk"))
    @Test fun take_a_note() = assertEquals(NoteCommand(NoteCommand.Op.ADD, "call the bank tomorrow"), p("take a note call the bank tomorrow"))
    @Test fun make_a_note() = assertEquals(NoteCommand(NoteCommand.Op.ADD, "idea"), p("make a note idea"))
    @Test fun note_that_routes_to_note() = assertEquals(NoteCommand.Op.ADD, p("note that i need to call mom")?.op)
    @Test fun read_my_notes() = assertEquals(NoteCommand.Op.READ, p("read my notes")?.op)
    @Test fun show_notes() = assertEquals(NoteCommand.Op.READ, p("show my notes")?.op)
    @Test fun read_singular() = assertEquals(NoteCommand.Op.READ, p("read my note")?.op)
    @Test fun delete_last() = assertEquals(NoteCommand.Op.DELETE_LAST, p("delete my last note")?.op)
    @Test fun delete_last_no_my() = assertEquals(NoteCommand.Op.DELETE_LAST, p("delete last note")?.op)

    @Test fun raw_note_body_keeps_mixed_case_spacing_and_punctuation() {
        assertEquals(
            NoteCommand(NoteCommand.Op.ADD, "Buy  AA batteries, not AAA!"),
            p("Jot down Buy  AA batteries, not AAA!"),
        )
        assertEquals(NoteCommand(NoteCommand.Op.ADD, "Line One\nLine TWO"), p("Take  a note Line One\nLine TWO"))
        assertEquals(NoteCommand(NoteCommand.Op.ADD, "Buy batteries!"), p("Note, Buy batteries!"))
    }

    // negatives
    @Test fun bare_note() = assertNull(p("note"))
    @Test fun call_not_note() = assertNull(p("call mom"))
    @Test fun reminder_not_note() = assertNull(p("remind me to call mom"))
    @Test fun question_not_note() = assertNull(p("what is a note"))
}
