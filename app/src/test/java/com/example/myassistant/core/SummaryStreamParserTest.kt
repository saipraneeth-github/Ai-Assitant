package com.example.myassistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SummaryStreamParserTest {
    private fun streamed(text: String, step: Int = 1): Pair<List<String>, SummaryStreamParser.Result> {
        val p = SummaryStreamParser()
        val spoken = mutableListOf<String>()
        text.chunked(step).forEach { spoken += p.feed(it) }
        val r = p.finish()
        spoken += r.remaining
        return spoken to r
    }

    private val full = "SUMMARY: The city approved a new budget on Monday. It raises spending by five percent.\n" +
        "KEY POINTS:\n- Budget approved Monday\n- Spending up five percent\n"

    @Test fun char_by_char_full_format() {
        val (spoken, r) = streamed(full, 1)
        assertEquals(listOf("The city approved a new budget on Monday.", "It raises spending by five percent."), spoken)
        assertEquals("The city approved a new budget on Monday. It raises spending by five percent.", r.summary)
        assertEquals(listOf("Budget approved Monday", "Spending up five percent"), r.keyPoints)
    }

    @Test fun same_result_with_big_chunks() {
        assertEquals(streamed(full, 1).first, streamed(full, 7).first)
        assertEquals(streamed(full, 1).second.keyPoints, streamed(full, 50).second.keyPoints)
    }

    @Test fun missing_summary_label_and_numbered_bullets() {
        val (spoken, r) = streamed(
            "The council met on Monday. It voted to approve the plan.\nKEY POINTS:\n1. Council met\n2) Plan approved", 5)
        assertEquals(2, spoken.size)
        assertEquals(listOf("Council met", "Plan approved"), r.keyPoints)
    }

    @Test fun key_points_never_spoken() {
        val (spoken, _) = streamed(full, 3)
        assertTrue(spoken.none { it.contains("KEY", ignoreCase = true) || it.startsWith("-") })
    }

    @Test fun summary_only_no_key_points() {
        val (spoken, r) = streamed("SUMMARY: Only a summary here that is fine.", 4)
        assertEquals(listOf("Only a summary here that is fine."), spoken)
        assertEquals(emptyList<String>(), r.keyPoints)
    }

    @Test fun partial_marker_is_held_back() {
        val p = SummaryStreamParser()
        assertEquals(listOf("One sentence goes here today."), p.feed("SUMMARY: One sentence goes here today.\nKE"))
        assertEquals(emptyList<String>(), p.feed("Y POINTS:\n- a"))
        assertEquals(listOf("a"), p.finish().keyPoints)
    }

    @Test fun empty_output() {
        val r = SummaryStreamParser().finish()
        assertEquals("", r.summary)
        assertEquals(emptyList<String>(), r.remaining)
    }
}
