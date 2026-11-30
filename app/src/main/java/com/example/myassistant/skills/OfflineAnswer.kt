package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal class OfflineAnswer(
    private val llm: LlmEngine,
    private val lookup: suspend (SkillContext, Utterance) -> AssistantResponse,
) {
    suspend fun answer(ctx: SkillContext, question: Utterance): AssistantResponse {
        if (question.raw.length > 1_200) return AssistantResponse("Try a shorter question.")
        if (freshData.containsMatchIn(question.text)) return lookup(ctx, question)
        val result = try {
            withTimeoutOrNull(18_000) {
                llm.generate("$answerInstructions\n${JSONObject().put("question", question.raw)}", maxTokens = 240).trim()
            }
        } catch (_: LlmException) {
            return AssistantResponse("The local model is unavailable right now. You can still use device commands.")
        }
        if (result == null) return AssistantResponse("The local model took too long. Try a shorter question.")
        if (result.isBlank() || result.startsWith("NEED_WEB", ignoreCase = true)) return lookup(ctx, question)
        return AssistantResponse(result)
    }

    private companion object {
        val freshData = Regex(
            """\b(?:right now|live scores?|stock price|current (?:price|weather|exchange rate|score|president|prime minister|ceo)|latest (?:news|score|results?|update|price|version)|today['’]?s (?:news|weather|score|price)|(?:price|score|weather) today)\b""",
        )
        val answerInstructions = """
            You are the conversational part of an offline personal assistant. Answer the user's
            question directly and concisely. Help with explanations, writing, and ordinary questions.
            You cannot access apps, private data, the internet, or perform any action. Never claim you did.
            If a factual answer requires recent data or you do not know it, return exactly NEED_WEB.
            For other limitations, explain them briefly. Output plain text, never JSON or tool calls.
        """.trimIndent()
    }
}
