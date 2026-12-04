package com.example.myassistant.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactMatcherTest {
    private val mom = Contact("Mom", listOf(ContactNumber("111", "mobile"), ContactNumber("222", "home")))
    private val mona = Contact("Mona", listOf(ContactNumber("333", "mobile")))
    private val bob = Contact("Bob", listOf(ContactNumber("444", "work")))
    private val contacts = listOf(mom, mona, bob)

    @Test fun duplicate_call_names_require_an_unambiguous_choice() {
        val choices = ContactMatcher.rank("Mom", listOf(mom, mom.copy(numbers = bob.numbers)))
        assertEquals(null, ContactMatcher.chooseCallContact("Mom", choices))
        assertEquals(null, ContactMatcher.chooseCallContact("!", choices))
        assertEquals(null, ContactMatcher.chooseCallContact("third", choices))
        assertEquals(choices[1], ContactMatcher.chooseCallContact("option two", choices))
    }

    @Test fun exact_match_scores_1() {
        val r = ContactMatcher.rank("mom", contacts)
        assertEquals("Mom", r[0].contact.name)
        assertEquals(1.0f, r[0].score)
    }

    @Test fun duplicate_records_share_one_choice_but_different_numbers_remain() {
        val name = "Alex"
        val first = Contact(name, listOf(ContactNumber("01234 567890", "mobile", "+441234567890")))
        val duplicate = Contact(name, listOf(ContactNumber("+44 1234 567890", "home", "+441234567890")))
        val other = Contact(name, listOf(ContactNumber("01234 567891", "work", "+441234567891")))
        val choices = ContactMatcher.callChoices(ContactMatcher.rank(name, listOf(first, duplicate, other)))
        assertEquals(2, choices.size)
        assertEquals(other, ContactMatcher.chooseCallContact("ending in 7891", choices)?.contact)
    }

    @Test fun contains_scores_below_an_exact_match() {
        val r = ContactMatcher.rank("mon", contacts)   // Mona contains "mon"
        assertEquals("Mona", r[0].contact.name)
        assertEquals(0.78f, r[0].score)
    }

    @Test fun one_typo_scores_above_two() {
        val r = ContactMatcher.rank("momm", listOf(mom)) // "momm" vs "mom" distance 1
        assertEquals(0.6f, r[0].score)
    }

    @Test fun two_typos_still_match_a_long_enough_query() {
        val r = ContactMatcher.rank("mona", listOf(mom)) // "mona" vs "mom" distance 2
        assertEquals(0.45f, r[0].score)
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

    @Test fun nickname_can_match_exactly() {
        val contact = Contact("Maya Rao", emptyList(), aliases = listOf("Maya Home"))
        val result = ContactMatcher.rank("maya home", listOf(contact, mom)).single()
        assertEquals(contact, result.contact)
        assertEquals(1.0f, result.score)
    }
}
