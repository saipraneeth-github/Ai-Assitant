package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import com.example.myassistant.core.SentenceChunker
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.WebQueryParser
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Context-aware, token-streaming local AI responder powered by on-device Gemma.
 * Grounded in the custom assistant name, saved `memory.md`, home city, current date/time, and
 * multi-turn chat history so conversations feel personal and improve after every chat.
 */
internal class OfflineAnswer(
    private val llm: LlmEngine,
    private val lookupsEnabled: suspend () -> Boolean = { true },
    private val lookup: suspend (SkillContext, Utterance) -> AssistantResponse,
    private val personalMemories: suspend () -> List<String> = { emptyList() },
    private val homeCity: suspend () -> String = { "" },
    private val assistantName: suspend () -> String = { "MyAssistant" },
    private val onStreamUpdate: (String) -> Unit = {},
) {
    private data class Turn(val user: String, val assistant: String)

    private val recent = ArrayDeque<Turn>()

    fun clearContext() = recent.clear()

    /**
     * Records a completed turn from any skill (e.g. WebSkill, WeatherSkill, Contacts) so Gemma
     * remembers web searches and device actions on follow-up questions in the same chat.
     */
    fun recordTurn(user: String, assistant: String) {
        val u = user.trim().take(600)
        val a = assistant.trim().take(1_000)
        if (u.isEmpty() || a.isEmpty()) return
        if (recent.lastOrNull()?.let { it.user == u && it.assistant == a } == true) return
        if (recent.size >= MAX_CONTEXT_TURNS) recent.removeFirst()
        recent.addLast(Turn(u, a))
    }

    /** Restores multi-turn context when the user reopens a previous chat session. */
    fun hydrateContext(turns: List<Pair<String, String>>) {
        recent.clear()
        turns.takeLast(MAX_CONTEXT_TURNS).forEach { (user, assistant) ->
            recent.addLast(Turn(user.take(600), assistant.take(800)))
        }
    }

    suspend fun answer(ctx: SkillContext, question: Utterance): AssistantResponse {
        if (question.raw.length > 1_200) return AssistantResponse("Try a shorter question.")
        val need = KnowledgeNeed.detect(question.text)
        if (need == KnowledgeNeed.LIVE) return lookup(ctx, question)

        val name = runCatching { assistantName().trim() }.getOrDefault("").ifEmpty { "MyAssistant" }
        val memories = runCatching { personalMemories() }.getOrDefault(emptyList()).takeLast(12)
        val city = runCatching { homeCity().trim() }.getOrDefault("")
        val nowStamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy HH:mm"))

        val context = JSONArray(recent.map { JSONObject().put("user", it.user).put("assistant", it.assistant) })
        val payload = JSONObject()
            .put("now", nowStamp)
            .apply {
                if (city.isNotEmpty()) put("home_city", city)
                if (memories.isNotEmpty()) put("saved_memory", JSONArray(memories))
            }
            .put("recent", context)
            .put("current", question.raw)

        val instructions = buildInstructions(name)
        val result = try {
            withTimeoutOrNull(25_000) {
                val buffer = StringBuilder()
                llm.generateStream("$instructions\n$payload", maxTokens = 512).collect { delta ->
                    buffer.append(delta)
                    val current = buffer.toString()
                    val trimmed = current.trimStart()
                    val maybeSentinel = trimmed.length <= 10 &&
                        "NEED_WEB".startsWith(trimmed, ignoreCase = true)
                    if (!maybeSentinel && trimmed.isNotEmpty()) {
                        onStreamUpdate(trimmed)
                    }
                }
                buffer.toString().trim()
            }
        } catch (_: LlmException) {
            return AssistantResponse("The local model is unavailable right now. You can still use device commands.")
        } finally {
            onStreamUpdate("")
        }

        if (result == null) return AssistantResponse("The local model took too long. Try a shorter question.")
        if (result.isBlank() || result.equals("NEED_WEB", ignoreCase = true)) return lookup(ctx, question)

        val query = if ((need == KnowledgeNeed.CHECK || hedged.containsMatchIn(result)) && lookupsEnabled()) {
            WebQueryParser.lookupText(question.raw).takeIf { it.length in 1..400 }
        } else null

        val plain = result.replace(markdown, "").trim()
        val spoken = if (need == KnowledgeNeed.CHECK) brief(plain) else plain.take(1_800)
        if (plain.isNotBlank()) {
            currentCoroutineContext().ensureActive()
            if (recent.size >= MAX_CONTEXT_TURNS) recent.removeFirst()
            recent.addLast(Turn(question.raw.take(600), result.take(800)))
        }
        return AssistantResponse(spoken, display = result, lookupSuggestion = query, origin = AnswerOrigin.GEMMA)
    }

    private fun brief(text: String): String {
        val sentences = SentenceChunker(minChars = 1)
        return (sentences.feed(text) + listOfNotNull(sentences.flush())).take(3).joinToString(" ")
    }

    private fun buildInstructions(name: String): String = """
        You are $name, a thoughtful, warm, on-device personal AI running privately on the user's phone.
        Respond naturally and concisely—like a smart human collaborator, not a stiff robot.
        Use `now`, `home_city`, `saved_memory`, and `recent` turns whenever they make your answer more personal or resolve a follow-up.
        Help with thinking through ideas, explanations, planning, and writing.
        Device actions (contacts, opening apps, calls, reminders, web search) are handled by built-in tools; never claim you lack device access if the user asks about capabilities.
        If a factual question clearly needs live or recent internet data you don't know, return exactly NEED_WEB.
        Output clean, conversational plain text (never JSON or tool calls).
    """.trimIndent()

    private companion object {
        const val MAX_CONTEXT_TURNS = 6
        val hedged = Regex(
            """^\s*(?:i['’]m not (?:sure|certain)|i (?:am not (?:sure|certain)|don['’]t know)|as of my (?:last )?(?:knowledge|training))\b""",
            RegexOption.IGNORE_CASE,
        )
        val detail = Regex("""\b(?:in detail|step by step|full explanation)\b""")
        val markdown = Regex("[*_#\u0060>]+")
    }
}

internal enum class KnowledgeNeed {
    LOCAL, CHECK, LIVE;

    companion object {
        private val creative = Regex("""^(?:please )?(?:write|compose|draft|rewrite|imagine|brainstorm|help me plan|plan)\b""")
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
