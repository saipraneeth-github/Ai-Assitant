package com.example.myassistant.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactMatcherTest {
    private val mom = Contact("Mom", listOf(ContactNumber("111", "mobile"), ContactNumber("222", "home")))
    private val mona = Contact("Mona", listOf(ContactNumber("333", "mobile")))
    private val bob = Contact("Bob", listOf(ContactNumber("444", "work")))
    private val contacts = listOf(mom, mona, bob)

    @Test fun exact_match_scores_1() {
        val r = ContactMatcher.rank("mom", contacts)
        assertEquals("Mom", r[0].contact.name)
        assertEquals(1.0f, r[0].score)
    }

    @Test fun contains_scores_0_7() {
        val r = ContactMatcher.rank("mon", contacts)   // Mona contains "mon"
        assertEquals("Mona", r[0].contact.name)
        assertEquals(0.7f, r[0].score)
    }

    @Test fun levenshtein_1_scores_0_5() {
        val r = ContactMatcher.rank("momm", listOf(mom)) // "momm" vs "mom" distance 1
        assertEquals(0.5f, r[0].score)
    }

    @Test fun levenshtein_2_scores_0_4() {
        val r = ContactMatcher.rank("mona", listOf(mom)) // "mona" vs "mom" distance 2
        assertEquals(0.4f, r[0].score)
    }

    @Test fun levenshtein_3_excluded() {
        val r = ContactMatcher.rank("xyzw", listOf(bob)) // far from "bob"
        assertTrue(r.isEmpty())
    }

    @Test fun returns_top_3() {
        val many = listOf(
            Contact("Ann", listOf(ContactNumber("1", "mobile"))),
            Contact("Anna", listOf(ContactNumber("2", "mobile"))),
            Contact("Annie", listOf(ContactNumber("3", "mobile"))),
            Contact("Anne", listOf(ContactNumber("4", "mobile"))),
        )
        val r = ContactMatcher.rank("ann", many)
        assertEquals(3, r.size)
        assertEquals("Ann", r[0].contact.name) // exact first
    }

    @Test fun mobile_preferred() {
        val n = ContactMatcher.preferredNumber(mom)!!
        assertEquals("111", n.number)
        assertEquals("mobile", n.type)
    }

    @Test fun falls_back_to_first_number() {
        val n = ContactMatcher.preferredNumber(bob)!!
        assertEquals("444", n.number)
    }

    @Test fun normalize_strips_punctuation() {
        assertEquals("dr smith", ContactMatcher.normalize("Dr. Smith!"))
    }

    @Test fun empty_query_returns_empty() {
        assertTrue(ContactMatcher.rank("", contacts).isEmpty())
    }

    @Test fun levenshtein_known_values() {
        assertEquals(0, ContactMatcher.levenshtein("kitten", "kitten"))
        assertEquals(3, ContactMatcher.levenshtein("kitten", "sitting"))
        assertEquals(1, ContactMatcher.levenshtein("mom", "momm"))
    }

    @Test fun case_insensitive() {
        val r = ContactMatcher.rank("MOM", contacts)
        assertEquals(1.0f, r[0].score)
    }
}
