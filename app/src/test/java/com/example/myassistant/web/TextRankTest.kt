package com.example.myassistant.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T-054 acceptance: deterministic output on a fixture; handles empty and 1-sentence input.
 * The fixture has a clear "hub" sentence (shares barrier/flood/monsoon with many others) and
 * one unrelated outlier (coffee) that must not win.
 */
class TextRankTest {

    private val fixture = listOf(
        "The city council approved the flood barrier project on Thursday.",
        "The flood barrier will protect six riverside wards from monsoon flooding.",
        "Engineers will raise the barrier by two metres before the next monsoon.",
        "The council said the project costs nine hundred crore rupees.",
        "Residents welcomed the decision after two years of flooding.",
        "The mayor promised quarterly progress reports on the barrier.",
        "A separate wetland study will report within six months.",
        "The cafe near the river serves excellent filter coffee.",
        "Cyclists asked for a new lane along the riverfront park.",
    )

    @Test
    fun empty_input_returns_empty() {
        assertEquals(emptyList<String>(), TextRank.topSentences("", 5))
        assertEquals(emptyList<String>(), TextRank.topSentences(emptyList(), 5))
        assertEquals(emptyList<TextRank.ScoredSentence>(), TextRank.score(emptyList()))
    }

    @Test
    fun single_sentence_returns_itself() {
        assertEquals(
            listOf("Only one sentence here."),
            TextRank.topSentences("Only one sentence here.", 5),
        )
    }

    @Test
    fun topN_larger_than_input_returns_all_in_order() {
        assertEquals(fixture, TextRank.topSentences(fixture, 100))
        assertEquals(fixture, TextRank.topSentences(fixture, fixture.size))
    }

    @Test
    fun topN_zero_or_negative_returns_empty() {
        assertEquals(emptyList<String>(), TextRank.topSentences(fixture, 0))
        assertEquals(emptyList<String>(), TextRank.topSentences(fixture, -1))
    }

    @Test
    fun hub_sentence_wins_and_outlier_loses() {
        val top3 = TextRank.topSentences(fixture, 3)
        assertEquals(3, top3.size)
        assertTrue("the hub sentence must be selected", top3.contains(fixture[1]))
        assertTrue("the coffee outlier must not be selected", !top3.contains(fixture[7]))
    }

    @Test
    fun result_is_in_original_document_order() {
        val top4 = TextRank.topSentences(fixture, 4)
        val indices = top4.map { fixture.indexOf(it) }
        assertEquals(indices.sorted(), indices)
        assertTrue("every result comes from the input", indices.all { it >= 0 })
    }

    @Test
    fun output_is_deterministic_across_runs() {
        val a = TextRank.topSentences(fixture, 3)
        val b = TextRank.topSentences(fixture, 3)
        assertEquals(a, b)
        val scoresA = TextRank.score(fixture)
        val scoresB = TextRank.score(fixture)
        assertEquals(scoresA, scoresB)
    }

    @Test
    fun scores_are_index_aligned_finite_and_non_negative() {
        val scores = TextRank.score(fixture)
        assertEquals(fixture.size, scores.size)
        for ((i, scored) in scores.withIndex()) {
            assertEquals(i, scored.index)
            assertEquals(fixture[i], scored.text)
            assertTrue("score must be finite", scored.score.isFinite())
            assertTrue("score must be non-negative", scored.score >= 0.0)
        }
    }

    @Test
    fun no_shared_words_falls_back_to_position_order() {
        // No edges in the graph → uniform PageRank → the position boost picks the first sentences.
        val sentences = listOf("Alpha beta.", "Gamma delta.", "Epsilon zeta.", "Eta theta.")
        assertEquals(listOf("Alpha beta.", "Gamma delta."), TextRank.topSentences(sentences, 2))
    }

    @Test
    fun splitter_integration_on_raw_text() {
        val text = fixture.joinToString(" ")
        val top3 = TextRank.topSentences(text, 3)
        assertEquals(3, top3.size)
        assertTrue(top3.contains(fixture[1]))
        // Same result whether we pass raw text or pre-split sentences:
        assertEquals(TextRank.topSentences(fixture, 3), top3)
    }
}
