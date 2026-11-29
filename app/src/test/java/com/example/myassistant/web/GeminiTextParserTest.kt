package com.example.myassistant.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure tests for the SUMMARY / KEY POINTS text format (no org.json; runs on the JVM). */
class GeminiTextParserTest {

    @Test fun standard_format() {
        val text = "SUMMARY: Spain won Euro 2024. It was their fourth title.\n" +
            "KEY POINTS:\n- Spain beat England 2-1\n- Record fourth title\n- Final played in Berlin"
        val (summary, points) = GeminiResponseParser.parseFormattedText(text)
        assertEquals("Spain won Euro 2024. It was their fourth title.", summary)
        assertEquals(listOf("Spain beat England 2-1", "Record fourth title", "Final played in Berlin"), points)
    }

    @Test fun missing_summary_label_uses_first_paragraph() {
        val text = "Spain won Euro 2024, defeating England 2-1.\n- Record fourth title\n- Final in Berlin"
        val (summary, points) = GeminiResponseParser.parseFormattedText(text)
        assertEquals("Spain won Euro 2024, defeating England 2-1.", summary)
        assertEquals(2, points.size)
    }

    @Test fun star_and_dot_bullets() {
        val text = "SUMMARY: A short answer.\nKEY POINTS:\n* first point\n• second point\n3. third point"
        val (_, points) = GeminiResponseParser.parseFormattedText(text)
        assertEquals(listOf("first point", "second point", "third point"), points)
    }

    @Test fun numbered_bullets_with_paren() {
        val text = "SUMMARY: Answer.\nKEY POINTS:\n1) one\n2) two"
        val (_, points) = GeminiResponseParser.parseFormattedText(text)
        assertEquals(listOf("one", "two"), points)
    }

    @Test fun caps_key_points_at_five() {
        val text = "SUMMARY: Answer.\nKEY POINTS:\n- a\n- b\n- c\n- d\n- e\n- f"
        val (_, points) = GeminiResponseParser.parseFormattedText(text)
        assertEquals(5, points.size)
    }

    @Test fun multiline_summary_joined() {
        val text = "SUMMARY: First sentence.\nSecond sentence.\nKEY POINTS:\n- a point"
        val (summary, points) = GeminiResponseParser.parseFormattedText(text)
        assertEquals("First sentence. Second sentence.", summary)
        assertEquals(listOf("a point"), points)
    }

    @Test fun extra_whitespace_tolerated() {
        val text = "  SUMMARY:   An answer.  \n  KEY POINTS:  \n  -   spaced point  "
        val (summary, points) = GeminiResponseParser.parseFormattedText(text)
        assertEquals("An answer.", summary)
        assertEquals(listOf("spaced point"), points)
    }

    @Test fun empty_text() {
        val (summary, points) = GeminiResponseParser.parseFormattedText("")
        assertTrue(summary.isEmpty())
        assertTrue(points.isEmpty())
    }

    @Test fun no_key_points_section() {
        val (summary, points) = GeminiResponseParser.parseFormattedText("SUMMARY: Just a summary.")
        assertEquals("Just a summary.", summary)
        assertTrue(points.isEmpty())
    }
}
