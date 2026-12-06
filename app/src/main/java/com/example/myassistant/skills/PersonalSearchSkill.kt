package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.NoteDao
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.ReminderDao
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Local keyword recall over notes, reminders, and saved memory (T-073), plus "ask my notes"
 * (T-077). Retrieval is pure Kotlin keyword scoring and works with the model unloaded; only the
 * optional ask-mode answer passes matched excerpts to the local LLM. Nothing is sent anywhere.
 * Results show source timestamps and point at the existing rewrite/delete commands.
 */
internal class PersonalSearchSkill(
    private val noteDao: NoteDao,
    private val reminderDao: ReminderDao,
    private val memory: PersonalMemoryStore,
    private val llm: LlmEngine? = null,
    private val modelAvailable: () -> Boolean = { false },
) : Skill {
    override val id = "personal_search"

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
        val hits = retrieve(topic)
        if (hits.isEmpty()) {
            return AssistantResponse("I couldn't find anything about $topic in your notes, reminders, or memory.")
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
            display = (lines + "" + "Say \"clean up my last note\" to rewrite, or \"delete my last note\" to remove.").joinToString("\n"),
            keyPoints = lines,
        )
    }

    private suspend fun retrieve(topic: String): List<Hit> {
        val tokens = tokenize(topic)
        if (tokens.isEmpty()) return emptyList()
        val hits = mutableListOf<Hit>()
        for (note in noteDao.latest(200)) {
            val score = score(tokens, note.text)
            if (score > 0) hits += Hit(score, note.createdAt, "note", note.text, stamp(note.createdAt))
        }
        for (reminder in reminderDao.pending()) {
            val score = score(tokens, reminder.text)
            if (score > 0) hits += Hit(score, reminder.triggerAt, "reminder", reminder.text, stamp(reminder.triggerAt))
        }
        for (entry in memory.recall("", limit = 100)) {
            val score = score(tokens, entry)
            if (score > 0) hits += Hit(score, 0L, "memory", entry, "saved memory")
        }
        return hits.sortedWith(compareByDescending<Hit> { it.score }.thenByDescending { it.at }).take(5)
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

    private data class Hit(val score: Int, val at: Long, val source: String, val plain: String, val stamp: String) {
        val display: String get() = "[$source · $stamp] $plain"
    }

    private companion object {
        val recallPatterns = listOf(
            Regex("""^what did i (?:say|note|write) about (.+)$"""),
            Regex("""^(?:search|find|check) my (?:notes|reminders|memory) for (.+)$"""),
            Regex("""^find my notes about (.+)$"""),
            Regex("""^what do i have (?:saved|noted) about (.+)$"""),
        )
        val askPatterns = listOf(
            Regex("""^ask my notes (?:about )?(.+)$"""),
            Regex("""^what do my notes say about (.+)$"""),
        )
        val stopWords = setOf(
            "a", "an", "the", "my", "me", "i", "about", "for", "in", "on", "at", "to", "of",
            "did", "say", "what", "search", "notes", "note", "find", "ask", "do", "does", "is",
            "are", "was", "were", "tell", "show", "and", "or", "with", "have", "saved", "noted",
        )

        fun tokenize(topic: String): List<String> =
            topic.lowercase().split(Regex("""[^a-z0-9]+""")).filter { it.length >= 2 && it !in stopWords }.distinct()

        fun score(tokens: List<String>, text: String): Int {
            val lower = text.lowercase()
            return tokens.count { token -> Regex("""\b${Regex.escape(token)}\b""").containsMatchIn(lower) }
        }
    }
}
