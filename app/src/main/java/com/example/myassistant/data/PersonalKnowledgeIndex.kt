package com.example.myassistant.data

import kotlin.math.ln
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One retrieved personal-knowledge snippet returned by [PersonalKnowledgeIndex].
 */
data class KnowledgeSnippet(
    val source: String,
    val text: String,
    val timestampMs: Long,
    val score: Double,
)

/**
 * On-device "Second Brain" retriever (Phase 3 Personal RAG).
 *
 * Ranks local Notes, pending Reminders, encrypted Personal Memory, and encrypted saved Chat
 * sessions using lightweight BM25 + stem/prefix matching + recency weighting. Runs 100% offline
 * in pure Kotlin with strict character budgets so Gemma's context window stays fast and focused.
 */
class PersonalKnowledgeIndex(
    private val loadNotes: suspend () -> List<NoteEntity>,
    private val loadReminders: suspend () -> List<ReminderEntity>,
    private val loadMemories: suspend () -> List<String>,
    private val loadChats: suspend () -> List<SavedChatSession> = { emptyList() },
) {
    private data class Document(
        val source: String,
        val text: String,
        val timestampMs: Long,
        val tokens: List<String>,
    )

    @Volatile
    private var cachedDocs: List<Document> = emptyList()
    @Volatile
    private var cachedAtMs: Long = 0L

    fun invalidate() {
        cachedAtMs = 0L
    }

    suspend fun search(
        query: String,
        limit: Int = 5,
        maxTotalChars: Int = 1_200,
        minScore: Double = 0.65,
    ): List<KnowledgeSnippet> = withContext(Dispatchers.IO) {
        val queryTokens = tokenize(query)
        if (queryTokens.isEmpty()) return@withContext emptyList()

        val now = System.currentTimeMillis()
        val docs = if (now - cachedAtMs < CACHE_TTL_MS && cachedDocs.isNotEmpty()) {
            cachedDocs
        } else {
            buildList {
                runCatching { loadNotes() }.getOrDefault(emptyList()).forEach { note ->
                    val clean = note.text.trim()
                    if (clean.isNotEmpty()) add(Document("note", clean, note.createdAt, tokenize(clean)))
                }
                runCatching { loadReminders() }.getOrDefault(emptyList()).forEach { reminder ->
                    val clean = reminder.text.trim()
                    if (clean.isNotEmpty()) add(Document("reminder", clean, reminder.triggerAt, tokenize(clean)))
                }
                runCatching { loadMemories() }.getOrDefault(emptyList()).forEach { entry ->
                    val clean = entry.trim()
                    if (clean.isNotEmpty()) add(Document("memory", clean, 0L, tokenize(clean)))
                }
                runCatching { loadChats() }.getOrDefault(emptyList()).take(25).forEach { session ->
                    // Combine user + assistant turns from past chats so saved conversations are searchable.
                    val messages = session.messages.takeLast(12)
                    for (msg in messages) {
                        val clean = msg.text.trim()
                        if (clean.length < 12) continue
                        val snippet = if (clean.length <= 260) clean else clean.take(257).trimEnd() + "…"
                        add(Document("chat", snippet, msg.timestampMs, tokenize(snippet)))
                    }
                }
            }.also { loaded ->
                cachedDocs = loaded
                cachedAtMs = now
            }
        }
        if (docs.isEmpty()) return@withContext emptyList()

        rank(queryTokens, docs, limit = limit, maxTotalChars = maxTotalChars, minScore = minScore)
    }

    /** Formats top personal hits into compact single-line strings ready for Gemma prompt grounding. */
    suspend fun formatForGemma(
        query: String,
        limit: Int = 4,
        maxTotalChars: Int = 900,
    ): List<String> {
        // Fast-skip trivial greetings/small-talk so Gemma starts streaming with zero disk overhead.
        if (tokenize(query).size < 2 && query.trim().length < 12) return emptyList()
        return search(query, limit = limit, maxTotalChars = maxTotalChars, minScore = 1.0)
            .map { "[${it.source}] ${it.text.replace(Regex("\\s+"), " ").take(220)}" }
    }

    private fun rank(
        queryTokens: List<String>,
        docs: List<Document>,
        limit: Int,
        maxTotalChars: Int,
        minScore: Double,
    ): List<KnowledgeSnippet> {
        val totalDocs = docs.size.toDouble()
        val avgLen = docs.sumOf { it.tokens.size }.toDouble().coerceAtLeast(1.0) / totalDocs

        // Document frequency per query token (allowing prefix/stem overlap).
        val df = queryTokens.associateWith { q ->
            docs.count { doc -> doc.tokens.any { tokenMatches(q, it) } }.toDouble()
        }

        val now = System.currentTimeMillis()
        val scored = mutableListOf<KnowledgeSnippet>()
        val seenNormalized = mutableSetOf<String>()

        for (doc in docs) {
            if (doc.tokens.isEmpty()) continue
            var bm25 = 0.0
            var matchedTerms = 0
            for (q in queryTokens) {
                val tf = doc.tokens.count { tokenMatches(q, it) }.toDouble()
                if (tf <= 0.0) continue
                matchedTerms++
                val docFreq = df[q] ?: 0.0
                val idf = ln(((totalDocs - docFreq + 0.5) / (docFreq + 0.5)) + 1.0)
                val k1 = 1.2
                val b = 0.65
                val denom = tf + k1 * (1.0 - b + b * (doc.tokens.size / avgLen))
                bm25 += idf * ((tf * (k1 + 1.0)) / denom)
            }
            if (matchedTerms == 0) continue

            // Coverage bonus rewards matching multiple distinct query terms.
            val coverageBonus = (matchedTerms.toDouble() / queryTokens.size.toDouble()) * 0.85
            // Gentle recency boost for recent notes/reminders/chats (up to +0.25 within 14 days).
            val recencyBonus = if (doc.timestampMs > 0L) {
                val ageDays = ((now - doc.timestampMs).coerceAtLeast(0L)) / 86_400_000.0
                (0.25 / (1.0 + ageDays / 14.0))
            } else {
                0.15 // Explicit durable memory entries stay slightly favored.
            }
            val total = bm25 + coverageBonus + recencyBonus
            if (total < minScore) continue

            val dedupKey = doc.text.lowercase().replace(Regex("\\s+"), " ").take(120)
            if (seenNormalized.add(dedupKey)) {
                scored += KnowledgeSnippet(doc.source, doc.text, doc.timestampMs, total)
            }
        }

        val ordered = scored.sortedWith(
            compareByDescending<KnowledgeSnippet> { it.score }.thenByDescending { it.timestampMs },
        )
        val budgeted = mutableListOf<KnowledgeSnippet>()
        var usedChars = 0
        for (item in ordered) {
            if (budgeted.size >= limit) break
            if (usedChars + item.text.length > maxTotalChars && budgeted.isNotEmpty()) break
            budgeted += item
            usedChars += item.text.length
        }
        return budgeted
    }

    internal companion object {
        private const val CACHE_TTL_MS = 15_000L
        private val stopWords = setOf(
            "a", "an", "the", "my", "me", "i", "about", "for", "in", "on", "at", "to", "of",
            "did", "say", "what", "search", "notes", "note", "find", "ask", "do", "does", "is",
            "are", "was", "were", "tell", "show", "and", "or", "with", "have", "saved", "noted",
            "can", "you", "please", "from", "that", "this", "it", "any", "anything", "remember",
        )

        internal fun tokenize(text: String): List<String> = text
            .lowercase()
            .split(Regex("""[^\p{L}\p{N}]+"""))
            .map(::lightStem)
            .filter { it.length >= 2 && it !in stopWords }

        private fun lightStem(token: String): String = when {
            token.length > 5 && token.endsWith("ing") -> token.dropLast(3)
            token.length > 4 && token.endsWith("ed") -> token.dropLast(2)
            token.length > 4 && token.endsWith("es") -> token.dropLast(2)
            token.length > 3 && token.endsWith("s") && !token.endsWith("ss") -> token.dropLast(1)
            else -> token
        }

        private fun tokenMatches(queryToken: String, docToken: String): Boolean {
            if (queryToken == docToken) return true
            if (queryToken.length >= 4 && docToken.startsWith(queryToken)) return true
            if (docToken.length >= 4 && queryToken.startsWith(docToken)) return true
            return false
        }
    }
}
