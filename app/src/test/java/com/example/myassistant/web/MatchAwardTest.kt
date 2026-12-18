package com.example.myassistant.web

import com.example.myassistant.core.CricketQuery
import com.example.myassistant.core.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MatchAwardTest {
    private val fixture = "India vs Sri Lanka second ODI on 16 December 2026"
    private val query = "$fixture player of the match"
    private val source = Source("IND vs SL 2nd ODI December 16, 2026", "https://example.org/report")
    private val award = "Alex Smith was named Player of the Match."

    @Test fun dateSurvivesOnlySameMatchFollowUp() {
        assertEquals("16 December 2026", CricketQuery.previousDate(fixture, "who won POTM in the second ODI"))
        assertNull(CricketQuery.previousDate(fixture, "POTM in first ODI"))
        assertNull(CricketQuery.previousDate(fixture, "POTM yesterday"))
        assertEquals("2026-12-16", CricketQuery.dateKey("16th Dec 2026"))
    }

    @Test fun requiresAnExplicitAwardForTheRequestedFixture() {
        val result = MatchAward.extract(query, listOf(source to "Joe Green scored 94. $award"))
        assertEquals("Alex Smith was Player of the Match.", result?.summary)
        assertNull(MatchAward.extract(query, listOf(source to "Joe Green scored 94.")))
        assertNull(MatchAward.extract(query, listOf(source to award, source to "Player of the Match: Joe Green.")))
        for (wrong in listOf("16" to "18", "2026" to "2025", "SL" to "AUS", "2nd" to "1st")) {
            assertNull(MatchAward.extract(query, listOf(source.copy(title = source.title.replace(wrong.first, wrong.second)) to award)))
        }
    }
}
