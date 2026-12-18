package com.example.myassistant.llm

import com.example.myassistant.core.*
import com.example.myassistant.skills.OfflineAnswer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AnswerStyleTest {
    @Test fun styles_are_scoped_to_one_answer() = runTest {
        val used = mutableListOf<AnswerStyle>()
        val model = object : LlmEngine {
            override val isLoaded = true
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun generateStream(prompt: String, maxTokens: Int) = flow {
                val style = checkNotNull(currentCoroutineContext()[AnswerStyle])
                assertEquals(style.tokens, maxTokens)
                assertTrue(prompt.contains(style.instruction))
                used += style
                emit("One. Two. Three. Four.")
            }
        }
        val local = OfflineAnswer(model, lookup = { _, _ -> error("Unexpected web lookup") })
        for (text in listOf("Explain evaporation", "Explain evaporation step by step", "Write a poem about rain")) {
            local.answer(stubContext, Utterance(text))
            assertNull(currentCoroutineContext()[AnswerStyle])
        }
        assertEquals(listOf(AnswerStyle.concise, AnswerStyle.detailed, AnswerStyle.creative), used)
        assertTrue(AnswerStyle.grounded.temperature < AnswerStyle.concise.temperature)
    }
}
