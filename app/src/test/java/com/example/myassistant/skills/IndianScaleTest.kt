package com.example.myassistant.skills

import com.example.myassistant.core.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class IndianScaleTest {
    @Test fun live_voice_amounts_use_calculator_without_llm_or_web() = runTest {
        val router = SkillRouter(listOf(CalculatorSkill()), offlineAnswer = { _, _ -> error("Unexpected model call") })
        val speech = IndianEnglishSpeech()
        suspend fun ask(raw: String) = router.handle(stubContext, Utterance(speech.repair(raw))).spoken
        assertEquals("1 lakh equals 100,000 rupees.", ask("How many rupees are there in one black?"))
        assertEquals("1 crore equals 10,000,000, or 100 lakh.", ask("And how many in one crore?"))
        assertEquals("1 crore equals 10,000,000, or 100 lakh.", ask("and how many get one crore."))
        assertEquals("1 crore equals 100 lakh.", ask("How many lakhs are in one crore?"))
        assertEquals("2.5 crore equals 25 million.", ask("Convert 2.5 crore to million"))
        assertEquals("1 lakh equals 0.01 crore.", ask("What is one lakh in crore?"))
        for (q in listOf("How much is one crore in dollars?", "Pay one lakh", "What is my income?",
            "How many rupees in one black coffee?", "What is 1,23 crore?")) assertNull(q, IndianScale.answer(q))
    }
}
