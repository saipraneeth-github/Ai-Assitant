package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import com.example.myassistant.core.SentenceChunker
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.WebQueryParser
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal class OfflineAnswer(
    private val llm: LlmEngine,
    private val lookupsEnabled: suspend () -> Boolean = { true },
    private val lookup: suspend (SkillContext, Utterance) -> AssistantResponse,
) {
    suspend fun answer(ctx: SkillContext, question: Utterance): AssistantResponse {
        if (question.raw.length > 1_200) return AssistantResponse("Try a shorter question.")
        val need = KnowledgeNeed.detect(question.text)
        if (need == KnowledgeNeed.LIVE) return lookup(ctx, question)
        val result = try {
            withTimeoutOrNull(18_000) {
                llm.generate("$answerInstructions\n${JSONObject().put("question", question.raw)}", maxTokens = 240).trim()
            }
        } catch (_: LlmException) {
            return AssistantResponse("The local model is unavailable right now. You can still use device commands.")
        }
        if (result == null) return AssistantResponse("The local model took too long. Try a shorter question.")
        if (result.isBlank() || result.equals("NEED_WEB", ignoreCase = true)) return lookup(ctx, question)
        val query = if ((need == KnowledgeNeed.CHECK || hedged.containsMatchIn(result)) && lookupsEnabled()) {
            WebQueryParser.lookupText(question.raw).takeIf { it.length in 1..400 }
        } else null
        val plain = result.replace(markdown, "").trim()
        val spoken = if (detail.containsMatchIn(question.text)) plain else brief(plain)
        return AssistantResponse(spoken, display = result, lookupSuggestion = query, origin = AnswerOrigin.GEMMA)
    }

    private fun brief(text: String): String {
        val sentences = SentenceChunker(minChars = 1)
        return (sentences.feed(text) + listOfNotNull(sentences.flush())).take(3).joinToString(" ")
    }

    private companion object {
        val hedged = Regex(
            """^\s*(?:i['’]m not (?:sure|certain)|i (?:am not (?:sure|certain)|don['’]t know)|as of my (?:last )?(?:knowledge|training))\b""",
            RegexOption.IGNORE_CASE,
        )
        val detail = Regex("""\b(?:in detail|step by step|full explanation)\b""")
        val markdown = Regex("[*_#\u0060>]+")
        val answerInstructions = """
            You are the conversational part of an offline personal assistant. Answer the user's
            question directly and concisely. Help with explanations, writing, and ordinary questions.
            You cannot access apps, private data, the internet, or perform any action. Never claim you did.
            If a factual answer requires recent data or you do not know it, return exactly NEED_WEB.
            For other limitations, explain them briefly. Output plain text, never JSON or tool calls.
        """.trimIndent()
    }
}

internal enum class KnowledgeNeed {
    LOCAL, CHECK, LIVE;

    companion object {
        private val creative = Regex("""^(?:please )?(?:write|compose|draft|rewrite|imagine|brainstorm)\b""")
        private val live = Regex(
            """\b(?:right now|currently open|open now|live scores?|stock price|share price|exchange rate today|flight status|traffic right now|current (?:price|weather|exchange rate|score|president|prime minister|ceo)|latest (?:news|scores?|results?|update|price|version)|today['’]?s (?:news|weather|scores?|price|exchange rate)|(?:price|scores?|weather|traffic) today|who is the (?:president|prime minister|ceo) of|what happened today)\b""",
        )
        private val check = Regex(
            """\b(?:near me|nearby|opening hours|ticket prices?|cost of living|release date)\b""",
        )

        fun detect(normalizedQuestion: String): KnowledgeNeed = when {
            creative.containsMatchIn(normalizedQuestion) -> LOCAL
            live.containsMatchIn(normalizedQuestion) -> LIVE
            check.containsMatchIn(normalizedQuestion) -> CHECK
            else -> LOCAL
        }
    }
}
