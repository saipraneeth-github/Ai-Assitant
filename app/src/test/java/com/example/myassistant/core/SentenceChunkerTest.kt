package com.example.myassistant.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SentenceChunkerTest {
    private fun run(minChars: Int, vararg deltas: String): List<String> {
        val c = SentenceChunker(minChars)
        return deltas.flatMap { c.feed(it) } + listOfNotNull(c.flush())
    }

    @Test fun two_sentences() =
        assertEquals(listOf("Hello there.", "How are you today?"), run(5, "Hello there. How are you today? "))

    @Test fun split_across_deltas() =
        assertEquals(listOf("Hello there.", "How are you?"), run(5, "Hello ther", "e. How", " are you?\n"))

    @Test fun terminator_waits_for_next_char() {
        val c = SentenceChunker(5)
        assertEquals(emptyList<String>(), c.feed("Hello there."))
        assertEquals(listOf("Hello there."), c.feed(" Next"))
        assertEquals("Next", c.flush())
    }

    @Test fun abbreviation_and_decimal_not_split() =
        assertEquals(
            listOf("Dr. Smith arrived at 3.5 percent.", "Done now"),
            run(5, "Dr. Smith arrived at 3.5 percent. Done now"),
        )

    @Test fun short_sentence_merges_with_next() =
        assertEquals(listOf("Yes. That is correct and clear."), run(20, "Yes. That is correct and clear. "))

    @Test fun initials_not_split() =
        assertEquals(listOf("J. K. Rowling wrote it."), run(5, "J. K. Rowling wrote it. "))

    @Test fun newline_ends_sentence() =
        assertEquals(listOf("First line here", "Second line here"), run(5, "First line here\nSecond line here\n"))

    @Test fun empty_input() = assertEquals(emptyList<String>(), run(5, ""))
}
