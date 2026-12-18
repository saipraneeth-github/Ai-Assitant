package com.example.myassistant.core

import org.junit.Assert.*
import org.junit.Test

class IndianEnglishSpeechTest {
    @Test fun currency_before_the_amount_preserves_decimal_and_does_not_rewrite_unrelated_words() {
        val speech = IndianEnglishSpeech()
        for (word in listOf("lac", "lack", "lock", "luck", "lakh", "black")) {
            assertEquals("How many rupees are there in one lakh?", speech.repair("How many rupees are there in one $word?"))
        }
        assertEquals("How many rupees in 2.5 crore?", speech.repair("How many rupees in 2.5 crows?"))
        for (text in listOf("How many locks are there?", "What is the price of one lock?",
            "What does one crow eat?", "Send ten rupees in one lock", "What is one lakh rupees?",
            "How many rupees for one black coffee?", "How many black cars are there?")) {
            assertEquals(text, speech.repair(text))
        }
    }

    @Test fun regional_terms_respect_amounts_and_scope() {
        val voice = IndianEnglishSpeech()
        assertEquals("What is 2.75 lakh rupees in dollars?", voice.repair("What is 2.75 lacks rupees in dollars?"))
        assertEquals("Explain GST on two crore rupees", voice.repair("Explain G S T on two crows rupees"))
        assertEquals("Check the weather in New Delhi", voice.repair("Check the weather in New Deli"))
        assertEquals("What is UPI?", voice.repair("What is U P I?"))
        for (raw in listOf("How many crows are there?", "Call New Deli", "Note two lacks rupees",
            "Send two lacks rupees", "Translate what is U P I", "What is the spelling of lakh?", "Who lacks time?")) {
            assertEquals(raw, voice.repair(raw))
        }
    }

    @Test fun propose_is_valid_unless_a_user_corrects_the_same_definition_question() {
        val speech = IndianEnglishSpeech()
        val question = "What does it mean to propose a meeting?"
        val edit = question.replace("propose", "prepone")
        assertEquals(question, speech.repair(question))
        speech.learn(question, edit)
        assertEquals(edit, speech.repair(question))
        assertEquals("How to propose a meeting?", speech.repair("How to propose a meeting?"))
    }

    @Test fun corrections_learn_only_known_single_word_edits_with_the_same_neighbours() {
        val speech = IndianEnglishSpeech()
        val heard = "What is the weather in Poona today?"
        val revised = heard.replace("Poona", "Pune")
        speech.learn(heard, revised)
        assertEquals(revised, speech.repair(heard))
        assertEquals("What is the weather in Poona tomorrow?", speech.repair("What is the weather in Poona tomorrow?"))
        speech.learn("What is the school between two towns?", "Call a number")
        assertEquals("What is the school between two towns?", speech.repair("What is the school between two towns?"))
        speech.clear()
        assertEquals(heard, speech.repair(heard))
    }
}
