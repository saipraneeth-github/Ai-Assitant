package com.example.myassistant.web

import org.junit.Assert.assertEquals
import org.junit.Test

/** T-054: sentence splitting must survive abbreviations, acronyms, initials, and decimals. */
class SentenceSplitterTest {

    @Test
    fun simple_sentences() {
        assertEquals(
            listOf("The rain stopped.", "The sun came out."),
            SentenceSplitter.split("The rain stopped. The sun came out."),
        )
    }

    @Test
    fun abbreviations_do_not_split() {
        assertEquals(
            listOf("Dr. Sharma reviewed the report.", "He approved it."),
            SentenceSplitter.split("Dr. Sharma reviewed the report. He approved it."),
        )
        assertEquals(
            listOf("Mr. and Mrs. Iyer arrived.", "They stayed for lunch."),
            SentenceSplitter.split("Mr. and Mrs. Iyer arrived. They stayed for lunch."),
        )
        assertEquals(
            listOf("The pump costs Rs. 900 crore.", "Work starts in February."),
            SentenceSplitter.split("The pump costs Rs. 900 crore. Work starts in February."),
        )
    }

    @Test
    fun dotted_acronyms_and_initials_do_not_split() {
        assertEquals(
            listOf("The U.S. and U.K. teams agreed.", "Work starts Monday."),
            SentenceSplitter.split("The U.S. and U.K. teams agreed. Work starts Monday."),
        )
        assertEquals(
            listOf("Prof. Anil Kumar led the study.", "It ran for years."),
            SentenceSplitter.split("Prof. Anil Kumar led the study. It ran for years."),
        )
        assertEquals(
            listOf("The letters of J. R. R. Tolkien were published.", "Fans were delighted."),
            SentenceSplitter.split("The letters of J. R. R. Tolkien were published. Fans were delighted."),
        )
    }

    @Test
    fun eg_and_ie_do_not_split() {
        assertEquals(
            listOf("Use a citrus fruit, e.g. a lime.", "Stir well."),
            SentenceSplitter.split("Use a citrus fruit, e.g. a lime. Stir well."),
        )
    }

    @Test
    fun decimals_do_not_split() {
        assertEquals(
            listOf("The barrier rises 1.8 metres.", "It cost 900 crore."),
            SentenceSplitter.split("The barrier rises 1.8 metres. It cost 900 crore."),
        )
        assertEquals(
            listOf("Pi is roughly 3.14159 in these calculations.", "Engineers round it."),
            SentenceSplitter.split("Pi is roughly 3.14159 in these calculations. Engineers round it."),
        )
    }

    @Test
    fun question_and_exclamation_are_strong_terminators() {
        assertEquals(
            listOf("Is it ready?", "Yes!", "Ship it."),
            SentenceSplitter.split("Is it ready? Yes! Ship it."),
        )
    }

    @Test
    fun ellipsis_before_capital_splits() {
        assertEquals(
            listOf("He paused...", "Then he spoke."),
            SentenceSplitter.split("He paused... Then he spoke."),
        )
    }

    @Test
    fun closing_quote_stays_with_sentence() {
        assertEquals(
            listOf("She said, \"Stop.\"", "Then she left."),
            SentenceSplitter.split("She said, \"Stop.\" Then she left."),
        )
    }

    @Test
    fun newlines_separate_sentences() {
        assertEquals(
            listOf("First line.", "Second line."),
            SentenceSplitter.split("First line.\nSecond line."),
        )
    }

    @Test
    fun empty_and_whitespace_input() {
        assertEquals(emptyList<String>(), SentenceSplitter.split(""))
        assertEquals(emptyList<String>(), SentenceSplitter.split("   \n  "))
    }

    @Test
    fun single_sentence_without_terminator() {
        assertEquals(
            listOf("One line without a period"),
            SentenceSplitter.split("One line without a period"),
        )
    }
}
