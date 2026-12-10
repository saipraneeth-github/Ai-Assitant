package com.example.myassistant.skills

import android.util.Log
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.LlmException
import com.example.myassistant.core.SentenceChunker
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.YesNo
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
 * - Grounded in custom AI name, `files/memory.md`, live upcoming reminders, home city, and multi-turn
 *   conversation history (including previous web searches and device actions).
 * - Routes real-time/live information needs directly to web search when lookups are enabled,
 *   avoiding wasted 15-30s offline LLM refusals.
 * - Resolves conversational affirmations ("Yes, go ahead") and contextual follow-ups cleanly.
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
    private var pendingOfferQuery: String? = null

    fun hasContext(): Boolean = recent.isNotEmpty() || pendingOfferQuery != null

    fun clearContext() {
        recent.clear()
        pendingOfferQuery = null
    }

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
        pendingOfferQuery = null
        turns.takeLast(MAX_CONTEXT_TURNS).forEach { (user, assistant) ->
            recent.addLast(Turn(user.take(600), assistant.take(800)))
        }
    }

    suspend fun answer(ctx: SkillContext, question: Utterance): AssistantResponse {
        if (question.raw.length > 1_200) return AssistantResponse("Try a shorter question.")

        // Handle conversational follow-up replies ("Yes, go ahead", "Sure", "No thanks") cleanly
        // when we have active conversation context instead of stranding the user.
        if (hasContext() && YesNo.isStandaloneReply(question.text)) {
            if (YesNo.isNo(question.text)) {
                pendingOfferQuery = null
                val reply = "Okay, no problem."
                recordTurn(question.raw, reply)
                return AssistantResponse(reply, origin = AnswerOrigin.GEMMA)
            }
            if (YesNo.isYes(question.text)) {
                val offeredQuery = pendingOfferQuery ?: inferOfferQueryFromLastTurn()
                pendingOfferQuery = null
                if (offeredQuery != null && lookupsEnabled()) {
                    Log.i(TAG, "ai_stage=conversational_affirm_lookup queryLen=${offeredQuery.length}")
                    return lookup(ctx, Utterance(offeredQuery, question.origin))
                }
            }
        }

        val hasHistory = recent.isNotEmpty()
        val need = KnowledgeNeed.detect(question.text, hasHistory = hasHistory)

        // Fast architectural live-web routing: when the user asks for real-time/current information
        // and online lookups are enabled, go directly to web search instead of waiting 15-30s for
        // an offline 2B model to tell the user it lacks real-time access.
        if (need == KnowledgeNeed.LIVE && lookupsEnabled() && !personalDataHint.containsMatchIn(question.text)) {
            pendingOfferQuery = null
            val effectiveLookup = contextualizeLookup(question)
            Log.i(TAG, "ai_stage=direct_live_lookup queryLen=${effectiveLookup.raw.length}")
            return lookup(ctx, effectiveLookup)
        }

        val name = safeLoad("") { assistantName().trim() }.ifEmpty { "MyAssistant" }
        val memories = safeLoad(emptyList()) { personalMemories() }.takeLast(12)
        val reminders = safeLoad(emptyList()) { upcomingReminders() }.take(6)
        val city = safeLoad("") { homeCity().trim() }
        val personalContext = safeLoad(emptyList()) { retrievePersonalContext(question.raw) }
        val nowStamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEEE, MMM d, yyyy HH:mm"))

        val prompt = buildDialoguePrompt(name, nowStamp, city, memories, reminders, personalContext, question.raw)
        val tokenBudget = if (question.text.contains("in detail")) 512 else 256
        Log.i(TAG, "ai_stage=invoke modelLoaded=${llm.isLoaded} queryLen=${question.raw.length}")
        val result = try {
            if (!llm.isLoaded) {
                val loaded = withTimeoutOrNull(45_000L) {
                    llm.load()
                    true
                }
                if (loaded != true) {
                    Log.w(TAG, "ai_stage=load_timeout -> stage=3_web_fallback")
                    return fallbackToWeb(ctx, contextualizeLookup(question), "The local model took too long to load. Try again.")
                }
            }
            withTimeoutOrNull(35_000L) {
                val buffer = StringBuilder()
                llm.generateStream(prompt, maxTokens = tokenBudget).collect { delta ->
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
            return fallbackToWeb(ctx, contextualizeLookup(question), "The local model is unavailable right now. You can still use device commands.")
        } finally {
            onStreamUpdate("")
        }

        if (result == null) {
            Log.w(TAG, "ai_stage=gen_timeout -> stage=3_web_fallback")
            return fallbackToWeb(ctx, contextualizeLookup(question), "The local model took too long. Try a shorter question.")
        }

        val cleaned = cleanOutput(result)
        val aiCannotAnswer = result.isBlank() ||
            result.equals("NEED_WEB", ignoreCase = true) ||
            result.startsWith("SEARCH:", ignoreCase = true) ||
            (!capabilityQuestion.containsMatchIn(question.text) && capabilityBoilerplate.containsMatchIn(cleaned)) ||
            (!capabilityQuestion.containsMatchIn(question.text) && lackDataRefusal.containsMatchIn(cleaned)) ||
            (hedged.containsMatchIn(cleaned) && cleaned.length < 180)

        // STAGE 3: Delegate to Web Search whenever the AI signals it lacks data or cannot answer.
        if (aiCannotAnswer) {
            pendingOfferQuery = null
            Log.i(TAG, "ai_stage=unable_to_answer -> stage=3_web_fallback")
            return fallbackToWeb(ctx, contextualizeLookup(question), "I couldn't answer that offline. Web lookups are turned off.")
        }

        val query = if ((need == KnowledgeNeed.CHECK || hedged.containsMatchIn(cleaned)) && lookupsEnabled()) {
            WebQueryParser.lookupText(question.raw).takeIf { it.length in 1..400 }
        } else null

        pendingOfferQuery = query ?: extractOfferQuery(cleaned, question.raw)

        Log.i(TAG, "ai_stage=answered_locally chars=${cleaned.length}")
        val spoken = if (question.text.contains("in detail")) cleaned.take(1_800) else brief(cleaned).take(1_800)
        if (cleaned.isNotBlank()) {
            currentCoroutineContext().ensureActive()
            if (recent.size >= MAX_CONTEXT_TURNS) recent.removeFirst()
            recent.addLast(Turn(question.raw.take(600), cleaned.take(800)))
        }
        return AssistantResponse(spoken, display = cleaned, lookupSuggestion = query, origin = AnswerOrigin.GEMMA)
    }

    /**
     * Resolves short or context-dependent follow-up queries ("I need the 2 days price",
     * "What about yesterday?", "And in Mumbai?") against the preceding user turn so web search
     * receives a complete, self-contained query without any hardcoded topic rules.
     */
    internal fun contextualizeLookup(question: Utterance): Utterance {
        val raw = question.raw.trim()
        val prevUser = recent.lastOrNull()?.user?.trim().orEmpty()
        if (prevUser.isEmpty() || prevUser.equals(raw, ignoreCase = true)) return question
        if (!followUpReference.containsMatchIn(raw)) return question
        val currentTokens = contentTokens(raw)
        val prevTokens = contentTokens(prevUser)
        val missingTopicTerms = prevTokens.filter { it !in currentTokens }
        if (missingTopicTerms.isEmpty()) return question
        val anchored = "${WebQueryParser.lookupText(prevUser)} ${WebQueryParser.lookupText(raw)}"
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(360)
        return if (anchored.length > raw.length) Utterance(anchored, question.origin) else question
    }

    private fun inferOfferQueryFromLastTurn(): String? {
        val last = recent.lastOrNull() ?: return null
        return extractOfferQuery(last.assistant, last.user)
    }

    private fun extractOfferQuery(assistantText: String, userText: String): String? {
        val match = assistantOffer.find(assistantText) ?: return null
        val offeredSubject = match.groupValues.getOrNull(1)?.trim()
            ?.replace(Regex("""\b(?:if you (?:need|want|would like)|for you|right now).*$""", RegexOption.IGNORE_CASE), "")
            ?.trimEnd('.', '?', '!', ' ')
            ?.takeIf { it.length in 3..160 }
        return offeredSubject ?: WebQueryParser.lookupText(userText).takeIf { it.length in 3..200 }
    }

    private fun contentTokens(text: String): List<String> =
        Regex("[\\p{L}\\p{N}]+").findAll(text.lowercase())
            .map { it.value }
            .filter { it.length >= 3 && it !in queryStopWords }
            .distinct()
            .toList()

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
        appendLine("1. Answer directly and decisively in 2-3 crisp spoken-friendly sentences (unless asked 'in detail'). NEVER stall or ask follow-up permission/clarifying questions like 'Would you like me to check?' or 'Shall I look that up?'.")
        appendLine("2. Never repeat your greeting or self-introduction unless the user explicitly asks who you are.")
        appendLine("3. Use User memory, Upcoming reminders, and the 'recent' conversation array below to resolve follow-ups and references ('it', 'that', 'yes', 'go ahead').")
        appendLine("4. Only describe your local capabilities if the user explicitly asks what you can do.")
        appendLine("5. If you lack the data, or the question needs recent/current facts, live prices, news, or anything you cannot answer with certainty, reply with ONLY one line: NEED_WEB")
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
        appendLine("Answer the current request using this local conversation context:")
        val history = JSONArray()
        recent.takeLast(6).forEach { turn ->
            history.put(JSONObject().put("user", turn.user).put("assistant", turn.assistant.take(400)))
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
        val lackDataRefusal = Regex(
            """\b(?:i (?:do not|don['’]t) have access to|i (?:do not|don['’]t) have (?:\w+\s+){0,5}(?:readily available|real[- ]time|current|live|up[- ]to[- ]date|latest|recent)|cannot access (?:real[- ]time|live|current|the internet|web)|no access to (?:real[- ]time|live|current|the internet|news)|unable to (?:access|fetch|browse|check) (?:real[- ]time|live|current|the web|online)|my knowledge cutoff)\b""",
            RegexOption.IGNORE_CASE,
        )
        val hedged = Regex(
            """^\s*(?:i['’]m not (?:sure|certain)|i (?:am not (?:sure|certain)|don['’]t know)|as of my (?:last )?(?:knowledge|training))\b""",
            RegexOption.IGNORE_CASE,
        )
        val assistantOffer = Regex(
            """(?:i can (?:check|look up|search|find|fetch)(?:\s+for)?|would you like me to (?:check|look up|search|find)|shall i (?:check|look up|search|find))\s+([^.?!\n]{3,140})""",
            RegexOption.IGNORE_CASE,
        )
        val personalDataHint = Regex(
            """\b(?:my\s+(?:notes?|reminders?|calendar|schedule|list|shopping|groceries|messages?|memory|documents?))\b""",
            RegexOption.IGNORE_CASE,
        )
        val followUpReference = Regex(
            """(?:^\s*(?:what\s+about|how\s+about|and\s+in|and\s+(?:yesterday|tomorrow|today)|also)\b|\b(?:yesterday|tomorrow|last\s+\d+|past\s+\d+|\d+\s+days?)\b)""",
            RegexOption.IGNORE_CASE,
        )
        val queryStopWords = setOf(
            "the", "and", "for", "with", "from", "that", "this", "what", "when", "where",
            "which", "about", "need", "check", "give", "show", "tell", "can", "could",
            "would", "please", "today", "current", "latest", "now", "days", "day",
        )
        val markdown = Regex("[*_#\u0060>]+")
    }
}

internal enum class KnowledgeNeed {
    LOCAL, CHECK, LIVE;

    companion object {
        private val creative = Regex("""^(?:please )?(?:write|compose|draft|rewrite|imagine|brainstorm|help me plan|plan)\b""")
        private val live = Regex(
            """\b(?:right now|currently open|open now|open until|live scores?|stock price|share price|fuel price|petrol price|diesel price|gold (?:price|rate)|silver (?:price|rate)|market news|stock market|nifty|sensex|flight status|train status|bus timings?|traffic right now|road closure|is it raining|weather forecast|cost of (?:the|that|a)|price of (?:the|that|a|today)|current (?:price|prices|rate|rates|cost|weather|exchange rate|score|president|prime minister|ceo|news)|latest (?:news|scores?|results?|updates?|price|prices|rates?|version)|today['’]?s (?:news|weather|scores?|price|prices|rate|rates|gold|silver|exchange rate|market|headlines?)|(?:news|headlines?|market|price|prices|rate|rates|scores?|weather|traffic)\b.*\btoday\b|brief me (?:about|on) today['’]?s|(?:\d+|last|past)\s+days?\s+(?:price|prices|rate|rates)|who is the (?:president|prime minister|ceo) of|what happened today)\b""",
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
