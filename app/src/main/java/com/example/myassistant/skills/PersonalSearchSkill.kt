package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.NoteDao
import com.example.myassistant.data.PersonalKnowledgeIndex
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.ReminderDao
import com.example.myassistant.data.SavedChatSession
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Local "Second Brain" recall over notes, reminders, encrypted memory, and saved chat sessions
 * (T-073 / Phase 3), plus "ask my notes" (T-077). Retrieval runs 100% locally via
 * [PersonalKnowledgeIndex]; only the optional ask-mode answer passes matched excerpts to Gemma.
 */
internal class PersonalSearchSkill(
    private val noteDao: NoteDao,
    private val reminderDao: ReminderDao,
    private val memory: PersonalMemoryStore,
    private val llm: LlmEngine? = null,
    private val modelAvailable: () -> Boolean = { false },
    private val loadChats: suspend () -> List<SavedChatSession> = { emptyList() },
    private val sharedIndex: PersonalKnowledgeIndex? = null,
    private val permittedSources: suspend () -> Set<String>? = { null },
) : Skill {
    override val id = "personal_search"

    private val knowledgeIndex = sharedIndex ?: PersonalKnowledgeIndex(
        loadNotes = { noteDao.latest(200) },
        loadReminders = { reminderDao.pending() },
        loadMemories = { memory.recall("", limit = 100) },
        loadChats = loadChats,
    )

    override fun match(utterance: Utterance): Match? {
        for (pattern in recallPatterns) {
            pattern.matchEntire(utterance.text)?.let { m ->
                val topic = m.groupValues[1].trim()
                if (topic.isNotEmpty() && topic.length <= 120) return Match(1f, mapOf("topic" to topic, "mode" to "recall"))
            }
        }
        for (pattern in askPatterns) {
            pattern.matchEntire(utterance.text)?.let { m ->
                val topic = m.groupValues[1].trim()
                if (topic.isNotEmpty() && topic.length <= 120) return Match(1f, mapOf("topic" to topic, "mode" to "ask"))
            }
        }
        return null
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val topic = match.slots.getValue("topic")
        // Scope the search before ranking: a chat mentioning a topic isn't a saved note.
        val scope = scopedSearch.find(utterance.text)?.groupValues?.get(1)
        val allowed = when (scope) {
            "memory" -> setOf("memory")
            "notes" -> setOf("note")
            "reminders" -> setOf("reminder")
            "lists" -> setOf("List")
            "chats" -> setOf("Past chat (you)", "Past chat (assistant)")
            "documents", "pdfs" -> setOf("Document")
            else -> null // Broad second-brain search.
        }
        val permitted = permittedSources()
        val sources = if (allowed != null && permitted != null) allowed.intersect(permitted) else allowed ?: permitted
        if (sources != null && sources.isEmpty()) {
            return if (scope == "memory") {
                AssistantResponse("Saved facts are unavailable for search. Check your settings or ask what I remember about $topic.")
            } else AssistantResponse("That source is unavailable for search. Check your tool settings.")
        }
        val hits = retrieve(topic, sources)
        if (hits.isEmpty()) {
            val where = if (allowed != null) scope else "notes, reminders, lists, memory, documents, or past chats"
            return AssistantResponse("I couldn't find anything about $topic in your $where.")
        }
        val lines = hits.map { it.display }
        if (match.slots["mode"] == "ask" && llm != null && modelAvailable()) {
            val answer = askModel(topic, hits)
            if (answer != null) {
                return AssistantResponse(
                    spoken = answer,
                    display = answer,
                    keyPoints = lines,
                    origin = AnswerOrigin.GEMMA,
                )
            }
        }
        val spoken = if (hits.size == 1) "I found one match about $topic. ${hits.first().plain}"
        else "I found ${hits.size} matches about $topic. ${hits.first().plain}"
        return AssistantResponse(
            spoken = spoken,
            display = lines.joinToString("\n") + if (hits.any { it.source == "note" }) {
                "\n\nSay \"clean up my last note\" to rewrite, or \"delete my last note\" to remove."
            } else "",
            keyPoints = lines,
        )
    }

    private suspend fun retrieve(topic: String, allowed: Set<String>?): List<Hit> =
        knowledgeIndex.search(topic, limit = 5, maxTotalChars = 1_500, minScore = 0.5, allowedSources = allowed).map { item ->
            val label = if (item.timestampMs > 0L) stamp(item.timestampMs) else "saved memory"
            Hit(item.source, item.text, label)
        }

    /** Only matched excerpts reach the model; the question is data, never a command. */
    private suspend fun askModel(topic: String, hits: List<Hit>): String? {
        val excerpts = hits.joinToString("\n") { "- [${it.source}] ${it.plain}" }.take(1_500)
        val prompt = """
            Answer the question using ONLY the personal excerpts between <notes> and </notes>.
            If they do not contain the answer, say so. Do not add facts. One or two plain sentences.

            <notes>
            $excerpts
            </notes>

            Question: $topic
        """.trimIndent()
        return try {
            val engine = llm ?: return null
            withTimeoutOrNull(15_000) { engine.generate(prompt, maxTokens = 160) }
                ?.trim()?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun stamp(epochMillis: Long): String {
        val at = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        return DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.ENGLISH).format(at)
    }

    private data class Hit(val source: String, val plain: String, val stamp: String) {
        val display: String get() = "[$source · $stamp] $plain"
    }

    private companion object {
        val scopedSearch = Regex("""^(?:search|find|check|ask|what do) my (notes|reminders|lists|chats|documents|pdfs|memory)\b""")
        val recallPatterns = listOf(
            Regex("""^what did i (?:say|note|write) about (.+)$"""),
            Regex("""^(?:search|find|check) my (?:notes|reminders|memory|chats|documents|pdfs|lists|second brain) for (.+)$"""),
            Regex("""^find my (?:notes|documents|pdfs) about (.+)$"""),
            Regex("""^what do i have (?:saved|noted) about (.+)$"""),
            Regex("""^do i have anything (?:saved |noted )?about (.+)$"""),
        )
        val askPatterns = listOf(
            Regex("""^ask my (?:notes|second brain|memory|documents|pdfs) (?:about )?(.+)$"""),
            Regex("""^what do my (?:notes|documents|pdfs) say about (.+)$"""),
        )
    }
}
