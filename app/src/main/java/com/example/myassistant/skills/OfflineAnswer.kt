package com.example.myassistant.skills

import android.util.Log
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Intelligent on-device AI brain powered by Gemma-4-E2B.
 * - Grounded in custom AI name, `files/memory.md`, live upcoming reminders, home city, and 10-turn
 *   conversation history (including previous web searches and tool outputs).
 * - Lookup requests use only the current user question. Personal context stays on the device.
 * - Tuned with anti-repetition and zero-filler rules for small 2B models.
 */
internal class OfflineAnswer(
    private val llm: LlmEngine,
    private val lookupsEnabled: suspend () -> Boolean = { true },
    private val lookup: suspend (SkillContext, Utterance) -> AssistantResponse,
    private val personalMemories: suspend () -> List<String> = { emptyList() },
    private val upcomingReminders: suspend () -> List<String> = { emptyList() },
    private val homeCity: suspend () -> String = { "" },
    private val assistantName: suspend () -> String = { "MyAssistant" },
    private val onStreamUpdate: (String) -> Unit = {},
    private val retrievePersonalContext: suspend (String) -> List<String> = { emptyList() },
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
        val hasHistory = recent.isNotEmpty()
        val need = KnowledgeNeed.detect(question.text, hasHistory = hasHistory)

        val name = safeLoad("") { assistantName().trim() }.ifEmpty { "MyAssistant" }
        val memories = safeLoad(emptyList()) { personalMemories() }.takeLast(12)
        val reminders = safeLoad(emptyList()) { upcomingReminders() }.take(6)
        val city = safeLoad("") { homeCity().trim() }
        val personalContext = safeLoad(emptyList()) { retrievePersonalContext(question.raw) }
        val nowStamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy HH:mm"))

        // STAGE 2: Always consult the AI model first (no pre-AI web bypass).
        val prompt = buildDialoguePrompt(name, nowStamp, city, memories, reminders, personalContext, question.raw)
        Log.i(TAG, "ai_stage=invoke modelLoaded=${llm.isLoaded} queryLen=${question.raw.length}")
        val result = try {
            if (!llm.isLoaded) {
                val loaded = withTimeoutOrNull(45_000L) {
                    llm.load()
                    true
                }
                if (loaded != true) {
                    Log.w(TAG, "ai_stage=load_timeout -> stage=3_web_fallback")
                    return fallbackToWeb(ctx, question, "The local model took too long to load. Try again.")
                }
            }
            withTimeoutOrNull(45_000) {
                val buffer = StringBuilder()
                llm.generateStream(prompt, maxTokens = 512).collect { delta ->
                    buffer.append(delta)
                    val trimmed = buffer.toString().trimStart()
                    val maybeCommand = (trimmed.length <= 10 && "NEED_WEB".startsWith(trimmed, ignoreCase = true)) ||
                        (trimmed.length <= 8 && "SEARCH:".startsWith(trimmed, ignoreCase = true)) ||
                        trimmed.startsWith("SEARCH:", ignoreCase = true)
                    if (!maybeCommand && trimmed.isNotEmpty()) {
                        onStreamUpdate(cleanOutput(trimmed))
                    }
                }
                buffer.toString().trim()
            }
        } catch (e: LlmException) {
            Log.w(TAG, "ai_stage=llm_exception msg=${e.message} -> stage=3_web_fallback")
            return fallbackToWeb(ctx, question, "The local model is unavailable right now. You can still use device commands.")
        } finally {
            onStreamUpdate("")
        }

        if (result == null) {
            Log.w(TAG, "ai_stage=gen_timeout -> stage=3_web_fallback")
            return fallbackToWeb(ctx, question, "The local model took too long. Try a shorter question.")
        }

        val cleaned = cleanOutput(result)
        val aiCannotAnswer = result.isBlank() ||
            result.equals("NEED_WEB", ignoreCase = true) ||
            result.startsWith("SEARCH:", ignoreCase = true) ||
            (!capabilityQuestion.containsMatchIn(question.text) && capabilityBoilerplate.containsMatchIn(cleaned)) ||
            (hedged.containsMatchIn(cleaned) && cleaned.length < 180)

        // STAGE 3: Delegate to Web Search ONLY when the AI reports it lacks data or cannot answer.
        if (aiCannotAnswer) {
            Log.i(TAG, "ai_stage=unable_to_answer -> stage=3_web_fallback")
            return fallbackToWeb(ctx, question, "I couldn't answer that offline. Web lookups are turned off.")
        }

        val query = if ((need == KnowledgeNeed.CHECK || hedged.containsMatchIn(cleaned)) && lookupsEnabled()) {
            WebQueryParser.lookupText(question.raw).takeIf { it.length in 1..400 }
        } else null

        Log.i(TAG, "ai_stage=answered_locally chars=${cleaned.length}")
        val spoken = if (question.text.contains("in detail")) cleaned.take(1_800) else brief(cleaned).take(1_800)
        if (cleaned.isNotBlank()) {
            currentCoroutineContext().ensureActive()
            if (recent.size >= MAX_CONTEXT_TURNS) recent.removeFirst()
            recent.addLast(Turn(question.raw.take(600), cleaned.take(800)))
        }
        return AssistantResponse(spoken, display = cleaned, lookupSuggestion = query, origin = AnswerOrigin.GEMMA)
    }

    private suspend fun fallbackToWeb(
        ctx: SkillContext,
        question: Utterance,
        offlineMessage: String,
    ): AssistantResponse = if (lookupsEnabled()) lookup(ctx, question) else AssistantResponse(offlineMessage)

    private suspend inline fun <T> safeLoad(default: T, block: suspend () -> T): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            default
        }

    private fun buildDialoguePrompt(
        name: String,
        nowStamp: String,
        city: String,
        memories: List<String>,
        reminders: List<String>,
        personalContext: List<String>,
        current: String,
    ): String = buildString {
        appendLine("System: You are $name, a fast, decisive on-device daily-driver and hands-free assistant.")
        appendLine("Core Rules:")
        appendLine("1. Answer directly and decisively in 2-3 crisp spoken-friendly sentences (unless asked 'in detail'). NEVER stall or ask follow-up permission/clarifying questions like 'Would you like me to review it?' or 'Shall I check?'.")
        appendLine("2. Never repeat your greeting or self-introduction unless the user explicitly asks who you are.")
        appendLine("3. Use User memory, Upcoming reminders, and Conversation History below to resolve references ('it', 'that', 'the car', 'commute', 'home', 'work').")
        appendLine("4. Only describe your local capabilities if the user explicitly asks what you can do. Otherwise NEVER list your features or ask 'What task should I handle?'.")
        appendLine("5. If you lack the data, or the question needs recent/current facts (2025/2026), live prices, news, or anything you cannot answer with certainty, reply with ONLY one line: NEED_WEB")
        appendLine("6. Output clean plain text only—no Markdown stars (**), no JSON, no internal metadata.")
        appendLine("Context: Today is $nowStamp." + if (city.isNotEmpty()) " User's city: $city." else "")
        if (memories.isNotEmpty()) {
            appendLine("User memory: " + memories.joinToString("; "))
        }
        if (reminders.isNotEmpty()) {
            appendLine("Upcoming reminders: " + reminders.joinToString("; "))
        }
        if (personalContext.isNotEmpty()) {
            appendLine("Relevant personal notes & past chats:")
            personalContext.forEach { appendLine("- $it") }
        }
        if (recent.isNotEmpty()) {
            appendLine("Recent conversation:")
            recent.takeLast(10).forEach { turn ->
                appendLine("User: ${turn.user}")
                appendLine("Assistant: ${turn.assistant.take(450)}")
            }
        }
        appendLine("Answer the current request using this local conversation context:")
        val history = JSONArray()
        recent.takeLast(6).forEach { turn ->
            history.put(JSONObject().put("user", turn.user).put("assistant", turn.assistant.take(450)))
        }
        append(JSONObject().put("current", current).put("recent", history))
    }

    private fun cleanOutput(raw: String): String = raw
        .replace(Regex("""['"]?now['"]?\s*:\s*[^\n]+""", RegexOption.IGNORE_CASE), "")
        .replace(markdown, "")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()

    private fun brief(text: String): String {
        val sentences = SentenceChunker(minChars = 1)
        return (sentences.feed(text) + listOfNotNull(sentences.flush())).take(3).joinToString(" ")
    }

    private companion object {
        const val TAG = "OfflineAnswer"
        const val MAX_CONTEXT_TURNS = 14
        val capabilityQuestion = Regex(
            """\b(?:what can you do|what do you do|your capabilities|how can you help|what features|what tasks? can you)\b""",
            RegexOption.IGNORE_CASE,
        )
        val capabilityBoilerplate = Regex(
            """\b(?:i can (?:check your calendar|set reminders|manage your (?:commute|shopping list)|handle calls)|what task should i handle|which task should i handle|what would you like to do next)\b""",
            RegexOption.IGNORE_CASE,
        )
        val hedged = Regex(
            """^\s*(?:i['’]m not (?:sure|certain)|i (?:am not (?:sure|certain)|don['’]t know)|as of my (?:last )?(?:knowledge|training))\b""",
            RegexOption.IGNORE_CASE,
        )
        val markdown = Regex("[*_#\u0060>]+")
    }
}

internal enum class KnowledgeNeed {
    LOCAL, CHECK, LIVE;

    companion object {
        private val creative = Regex("""^(?:please )?(?:write|compose|draft|rewrite|imagine|brainstorm|help me plan|plan)\b""")
        private val live = Regex(
            """\b(?:right now|currently open|open now|open until|live scores?|stock price|share price|fuel price|petrol price|diesel price|market news|stock market|nifty|sensex|flight status|train status|bus timings?|traffic right now|road closure|is it raining|weather forecast|cost of (?:the|that|a)|price of (?:the|that|a)|current (?:price|cost|weather|exchange rate|score|president|prime minister|ceo)|latest (?:news|scores?|results?|update|price|version)|today['’]?s (?:news|weather|scores?|price|exchange rate|market)|(?:news|market|price|scores?|weather|traffic)\b.*\btoday\b|who is the (?:president|prime minister|ceo) of|what happened today)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val check = Regex(
            """\b(?:near me|nearby|opening hours|ticket prices?|cost of living|release date)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val contextPronoun = Regex("""\b(?:it|that|this|those|these|they|them|he|she|above|earlier|previous)\b""", RegexOption.IGNORE_CASE)

        fun detect(normalizedQuestion: String, hasHistory: Boolean = false): KnowledgeNeed = when {
            creative.containsMatchIn(normalizedQuestion) -> LOCAL
            hasHistory && contextPronoun.containsMatchIn(normalizedQuestion) && !normalizedQuestion.contains("right now") -> LOCAL
            live.containsMatchIn(normalizedQuestion) -> LIVE
            check.containsMatchIn(normalizedQuestion) -> CHECK
            else -> LOCAL
        }
    }
}
