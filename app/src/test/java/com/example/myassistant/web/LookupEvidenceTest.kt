package com.example.myassistant.web

import org.junit.Assert.*
import org.junit.Test

class LookupEvidenceTest {
    @Test fun match_numbers_opponents_and_match_awards_are_not_interchangeable() {
        val question = "India vs Sri Lanka who won man of the match in second ODI?"
        val hits = listOf(
            WebHit("IND vs NZ 2nd ODI", "a", "Player of the Match"),
            WebHit("IND vs SL 1st ODI", "b", "Player of the Match"),
            WebHit("IND vs SL 2nd ODI", "c", "Player of the Series"),
            WebHit("IND vs SL second ODI", "d", "Player of the Match"),
        )
        assertEquals(listOf("d"), LookupEvidence.select(question, hits).map { it.url })
        assertFalse(LookupEvidence.answersFixture(question, "Player of the series went to someone else"))
        assertFalse(LookupEvidence.answersFixture(question, "Player of the Match in IND vs NZ"))
        assertTrue(LookupEvidence.answersFixture(question, "The player of the match was the opening bowler."))
    }

    @Test fun plain_single_reply_is_unchanged_and_inline_numbers_are_silent() {
        assertEquals("Timetable", SearchReadout.brief("Timetable", emptyList()))
        assertEquals("India won. Play ended.", SearchReadout.brief("1. India won. 2. Play ended.", emptyList()))
    }

    private val query = "India vs srilanka ODI match updates"

    @Test fun filter_before_limiting_sources() {
        val reports = listOf(
            WebHit("IND vs SL T20", "a", "Live score"),
            WebHit("India vs Australia ODI", "b", "Scorecard"),
            WebHit("India vs Sri Lanka", "c", "Tourism guide"),
            WebHit("India vs Sri Lanka ODI", "d", "India won by 5 runs"),
            WebHit("IND vs SL ODI", "e", "India won by 5 runs."),
            WebHit("IND v SL ODI", "f", "Toss delayed by rain"),
        )
        assertEquals(listOf("d", "f"), LookupEvidence.select(query, reports).map { it.url })
        assertTrue(LookupEvidence.select(query, reports.take(3)).isEmpty())
    }

    @Test fun natural_following_sentences_skip_repeats_and_unrelated_matches() {
        val speech = SearchReadout.brief("First, India won by 5 runs.", listOf(
            "Second point: India has won by 5 runs.", "Point three: Australia plays England tomorrow.",
            "Third, India won the T20.", "1. Subscribe now.", "Fourth, The first wicket fell early.",
        ), query)
        assertEquals("India won by 5 runs. The first wicket fell early.", speech)
    }

    @Test fun preserve_changed_numbers_and_meaningful_ordinals() {
        assertEquals("First innings ended at 210. Second innings ended at 201.",
            SearchReadout.brief("First innings ended at 210.", listOf("Second innings ended at 201.")))
    }
}
