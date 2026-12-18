package com.example.myassistant.data

import com.example.myassistant.nlu.SemanticEmbeddingEngine
import kotlin.math.ln
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * On-device "Second Brain" Hybrid Semantic RAG index over all user personal data:
 * Notes, Pending Reminders, Encrypted Personal Memories, Saved Chats, Shopping/To-Do Lists,
 * Saved Places, and Chunked Personal Documents / Private Lens captures.
 *
 * Scoring fuses three signals with zero cloud dependency:
 * 1. **BM25 lexical relevance** with light stemming and concept-synonym query expansion.
 * 2. **Neural cosine similarity** via [SemanticEmbeddingEngine] (`OnnxSemanticScorer`) when an
 *    ONNX MiniLM/BGE pack is installed — with cached document embeddings so each query only
 *    embeds the user's question once.
 * 3. **14-day recency boost** for fresher notes, reminders, documents, and chats.
 */
class PersonalKnowledgeIndex(
    private val loadNotes: suspend () -> List<NoteEntity> = { emptyList() },
    private val loadReminders: suspend () -> List<ReminderEntity> = { emptyList() },
    private val loadMemories: suspend () -> List<String> = { emptyList() },
    private val loadChats: suspend () -> List<SavedChatSession> = { emptyList() },
    private val loadLists: suspend () -> List<ListItemEntity> = { emptyList() },
    private val loadPlaces: suspend () -> Map<String, String> = { emptyMap() },
    private val loadDocuments: suspend () -> List<PersonalDocument> = { emptyList() },
    private val embeddingEngine: SemanticEmbeddingEngine? = null,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    data class RetrievedItem(
        val source: String,
        val text: String,
        val score: Double,
        val timestampMs: Long = 0L,
    )

    data class IndexStats(
        val totalChunks: Int,
        val notes: Int,
        val reminders: Int,
        val memories: Int,
        val chats: Int,
        val lists: Int,
        val places: Int,
        val documents: Int,
        val neuralEnabled: Boolean,
    )

    private data class IndexedDoc(
        val source: String,
        val text: String,
        val terms: List<String>,
        val termFreq: Map<String, Int>,
        val timestampMs: Long,
        val embedding: FloatArray? = null,
    )

    private val cacheLock = Mutex()
    @Volatile
    private var cachedAtMs: Long = 0L
    @Volatile
    private var generation: Long = 0L
    private var cachedScope: Set<String>? = null
    private var cachedDocs: List<IndexedDoc> = emptyList()
    private var cachedStats: IndexStats = IndexStats(0, 0, 0, 0, 0, 0, 0, 0, false)

    /** Forces the next query to rebuild the in-memory corpus and neural vectors. */
    fun invalidate() {
        generation++
        cachedAtMs = 0L
    }

    /** Returns live Second Brain corpus counts and whether neural ONNX embeddings are active. */
    suspend fun stats(): IndexStats {
        ensureLoaded()
        return cachedStats
    }

    /**
     * Retrieves the top [limit] personal items semantically or lexically matching [query],
     * staying within [maxTotalChars] total excerpt text.
     */
    suspend fun search(
        query: String,
        limit: Int = 5,
        maxTotalChars: Int = 1_200,
        minScore: Double = 0.45,
        allowedSources: Set<String>? = null,
    ): List<RetrievedItem> = ranked(query, limit, maxTotalChars, minScore, implicit = false, allowedSources = allowedSources)

    private suspend fun ranked(
        query: String, limit: Int, maxTotalChars: Int, minScore: Double, implicit: Boolean,
        allowedSources: Set<String>? = null,
    ): List<RetrievedItem> {
        val rawTerms = tokenize(query)
        val expandedTerms = expandSynonyms(rawTerms)
        if (expandedTerms.isEmpty()) return emptyList()

        // OfflineAnswer already reads fresh saved facts, reminders and only the active chat.
        // Explicit personal search can still find all sources.
        val scope = if (implicit) {
            val safe = setOf("note", "List", "Place", "Document")
            allowedSources?.intersect(safe) ?: safe
        } else allowedSources?.toSet()
        if (scope != null && scope.isEmpty()) return emptyList()
        val corpus = ensureLoaded(scope)
        val docs = if (scope == null) corpus else corpus.filter { it.source in scope }
        if (docs.isEmpty()) return emptyList()

        val queryEmbedding = withContext(Dispatchers.Default) {
            val engine = embeddingEngine
            if (engine != null && engine.isAvailable) engine.embed(query) else null
        }

        val now = clockMs()
        val avgLen = docs.sumOf { it.terms.size }.toDouble() / docs.size.coerceAtLeast(1)
        val docFreq = HashMap<String, Int>(expandedTerms.size)
        val uniqueTerms = expandedTerms.distinct()
        for (term in uniqueTerms) {
            var df = 0
            for (doc in docs) {
                if (doc.terms.any { tokenMatches(term, it) }) df++
            }
            docFreq[term] = df
        }

        val rawTermSet = rawTerms.toSet()
        val labels = LocalRecall.labels(query)
        val scored = ArrayList<RetrievedItem>(docs.size)
        val n = docs.size.toDouble()

        for (doc in docs) {
            // A partial lexical/embedding hit cannot substitute a different labelled item.
            if (!LocalRecall.matchesLabels(doc.text, labels)) continue
            var bm25 = 0.0
            var matchedRawTerms = 0
            val dl = doc.terms.size.toDouble()
            for (term in uniqueTerms) {
                val tf = doc.terms.count { tokenMatches(term, it) }
                if (tf == 0) continue
                val isRaw = term in rawTermSet
                if (isRaw) matchedRawTerms++
                val df = docFreq[term] ?: 0
                val idf = ln(1.0 + (n - df + 0.5) / (df + 0.5))
                val denom = tf + K1 * (1.0 - B + B * (dl / avgLen.coerceAtLeast(1.0)))
                val termWeight = if (isRaw) 1.0 else SYNONYM_TERM_WEIGHT
                bm25 += idf * ((tf * (K1 + 1.0)) / denom) * termWeight
            }

            var neuralScore = 0.0
            if (queryEmbedding != null && doc.embedding != null) {
                val cos = dotProduct(queryEmbedding, doc.embedding).toDouble()
                if (cos >= MIN_NEURAL_COSINE) {
                    neuralScore = ((cos - MIN_NEURAL_COSINE) / (1.0 - MIN_NEURAL_COSINE)) * NEURAL_SCORE_SCALE
                }
            }

            val coverageBonus = if (matchedRawTerms > 0 && rawTermSet.isNotEmpty()) {
                (matchedRawTerms.toDouble() / rawTermSet.size.toDouble()) * 0.85
            } else {
                0.0
            }
            val baseScore = bm25 + coverageBonus + neuralScore
            if (baseScore <= 0.0) continue

            // Gentle recency boost for fresher notes/reminders/documents/chats (up to +15% within 14 days).
            val ageDays = if (doc.timestampMs > 0L && now >= doc.timestampMs) {
                (now - doc.timestampMs).toDouble() / 86_400_000.0
            } else {
                30.0
            }
            val recencyFactor = 1.0 + 0.15 * ((14.0 - ageDays).coerceIn(0.0, 14.0) / 14.0)
            val finalScore = baseScore * recencyFactor
            if (finalScore >= minScore) {
                scored.add(RetrievedItem(doc.source, doc.text, finalScore, doc.timestampMs))
            }
        }

        scored.sortByDescending { it.score }

        val out = ArrayList<RetrievedItem>(limit)
        var chars = 0
        val seenText = HashSet<String>()
        for (item in scored) {
            if (out.size >= limit) break
            val norm = item.text.lowercase()
            if (!seenText.add(norm)) continue
            if (chars + item.text.length > maxTotalChars && out.isNotEmpty()) continue
            out.add(item)
            chars += item.text.length
        }
        return out
    }

    /** Formats top personal hits into compact single-line strings ready for Gemma prompt grounding. */
    suspend fun formatForGemma(query: String, limit: Int = 4, maxTotalChars: Int = 900, allowedSources: Set<String>? = null): List<String> {
        if (tokenize(query).size < 2 && query.trim().length < 12) return emptyList()
        return ranked(query, limit, maxTotalChars, minScore = 0.55, implicit = true, allowedSources = allowedSources)
            .map { "[${it.source}] ${it.text.replace(Regex("\\s+"), " ").take(220)}" }
    }

    private suspend fun ensureLoaded(scope: Set<String>? = null): List<IndexedDoc> = cacheLock.withLock {
        fun includes(source: String) = scope == null || source in scope
        val now = clockMs()
        val startGen = generation
        if (cachedScope == scope && cachedAtMs > 0L && (now - cachedAtMs) < CACHE_TTL_MS && cachedDocs.isNotEmpty()) {
            return cachedDocs
        }
        val notes = if (includes("note")) loadSafely(emptyList()) { loadNotes() } else emptyList()
        val reminders = if (includes("reminder")) loadSafely(emptyList()) { loadReminders() } else emptyList()
        val memories = if (includes("memory")) loadSafely(emptyList()) { loadMemories() } else emptyList()
        val chats = if (includes("Past chat (you)") || includes("Past chat (assistant)")) loadSafely(emptyList()) { loadChats() } else emptyList()
        val lists = if (includes("List")) loadSafely(emptyList()) { loadLists() } else emptyList()
        val places = if (includes("Place")) loadSafely(emptyMap()) { loadPlaces() } else emptyMap()
        val documents = if (includes("Document")) loadSafely(emptyList()) { loadDocuments() } else emptyList()

        val engine = embeddingEngine?.takeIf { it.isAvailable }
        val built = withContext(Dispatchers.Default) {
            val docs = ArrayList<IndexedDoc>(64)
            notes.forEach { note ->
                addDoc(docs, "note", note.text, note.createdAt, engine)
            }
            reminders.forEach { reminder ->
                addDoc(docs, "reminder", reminder.text, reminder.triggerAt, engine)
            }
            memories.forEach { fact ->
                addDoc(docs, "memory", fact, 0L, engine)
            }
            lists.groupBy { it.listName.trim().ifBlank { "General" } }.forEach { (listName, items) ->
                val activeItems = items.filter { !it.done }.map { it.text.trim() }.filter { it.isNotEmpty() }
                if (activeItems.isNotEmpty()) {
                    addDoc(docs, "List", "$listName list: ${activeItems.joinToString(", ")}", 0L, engine)
                }
            }
            places.forEach { (label, address) ->
                val cleanAddr = address.trim()
                if (cleanAddr.isNotEmpty()) {
                    addDoc(docs, "Place", "Saved place $label: $cleanAddr", 0L, engine)
                }
            }
            documents.forEach { doc ->
                // Leave room for the stored title plus the part label in the 420-character excerpt.
                val chunks = PersonalDocumentStore.chunkText(doc.text, maxChunkChars = 400 - doc.title.length.coerceAtMost(120))
                chunks.forEachIndexed { idx, chunk ->
                    val prefix = if (chunks.size > 1) "${doc.title} (part ${idx + 1}): " else "${doc.title}: "
                    addDoc(docs, "Document", prefix + chunk, doc.createdAtMs, engine)
                }
            }
            chats.take(25).forEach { session ->
                session.messages.takeLast(12).forEach { msg ->
                    if (msg.text.length >= 12) {
                        val role = if (msg.isUser) "Past chat (you)" else "Past chat (assistant)"
                        if (includes(role)) addDoc(docs, role, msg.text, msg.timestampMs, engine)
                    }
                }
            }
            docs
        }

        cachedScope = scope
        cachedDocs = built
        cachedAtMs = if (generation == startGen) now else 0L
        if (scope == null) cachedStats = IndexStats(
            totalChunks = built.size,
            notes = notes.size,
            reminders = reminders.size,
            memories = memories.size,
            chats = chats.size,
            lists = lists.count { !it.done },
            places = places.size,
            documents = documents.size,
            neuralEnabled = engine != null,
        )
        return built
    }

    private suspend inline fun <T> loadSafely(default: T, block: suspend () -> T): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            default
        }

    private fun addDoc(
        out: MutableList<IndexedDoc>,
        source: String,
        raw: String,
        timestampMs: Long,
        engine: SemanticEmbeddingEngine?,
    ) {
        val clean = raw.replace('\n', ' ').replace(Regex("""\s+"""), " ").trim().take(420)
        if (clean.length < 2) return
        val terms = tokenize(clean)
        if (terms.isEmpty()) return
        val freq = HashMap<String, Int>(terms.size)
        for (t in terms) freq[t] = (freq[t] ?: 0) + 1
        val vector = if (engine != null && out.size < MAX_NEURAL_EMBEDDED_DOCS) {
            engine.embed(clean)
        } else {
            null
        }
        out.add(IndexedDoc(source, clean, terms, freq, timestampMs, vector))
    }

    companion object {
        private const val K1 = 1.5
        private const val B = 0.75
        private const val CACHE_TTL_MS = 15_000L
        private const val SYNONYM_TERM_WEIGHT = 0.55
        private const val MIN_NEURAL_COSINE = 0.38
        private const val NEURAL_SCORE_SCALE = 3.2
        private const val MAX_NEURAL_EMBEDDED_DOCS = 240

        private val STOP_WORDS = setOf(
            "the", "and", "for", "that", "this", "with", "from", "your", "have", "about",
            "what", "when", "where", "which", "who", "how", "did", "does", "was", "were",
            "are", "can", "could", "would", "should", "will", "just", "into", "onto", "over",
            "please", "tell", "show", "find", "check", "saved", "noted", "my", "me", "you",
            "our", "their", "them", "they", "here", "there", "been", "being", "some", "any",
        )

        /** Lightweight zero-RAM concept groups so queries match semantically related personal records even without ONNX. */
        private val SYNONYM_GROUPS = listOf(
            setOf("car", "vehicle", "vehicl", "park", "garage", "garag", "spot", "level", "pillar"),
            setOf("doctor", "clinic", "hospital", "hospit", "medical", "medic", "dentist", "prescription", "prescript", "health"),
            setOf("flight", "airport", "board", "pnr", "ticket", "travel", "trip", "hotel"),
            setOf("money", "budget", "expense", "expens", "cost", "invoice", "invoic", "receipt", "bill", "paid", "price"),
            setOf("password", "wifi", "pin", "code", "login", "passcode", "passcod", "key"),
            setOf("home", "house", "hous", "address", "apartment", "apart", "flat", "location", "locat"),
            setOf("work", "office", "offic", "meet", "client", "project", "deadline", "deadlin"),
            setOf("grocery", "groceri", "shop", "buy", "milk", "list", "supermarket"),
            setOf("passport", "aadhaar", "license", "document", "pdf", "id", "drawer"),
        )

        internal fun tokenize(text: String): List<String> =
            text.lowercase()
                .split(Regex("""[^\p{L}\p{M}\p{N}]+"""))
                .map { stem(it) }
                .filter { it.length >= 2 && it.any(Char::isLetterOrDigit) && it !in STOP_WORDS }

        internal fun expandSynonyms(terms: List<String>): List<String> {
            if (terms.isEmpty()) return emptyList()
            val out = ArrayList<String>(terms.size + 6)
            out.addAll(terms)
            for (term in terms) {
                for (group in SYNONYM_GROUPS) {
                    if (term in group) {
                        for (syn in group) {
                            if (syn != term) out.add(syn)
                        }
                    }
                }
            }
            return out
        }

        private fun dotProduct(a: FloatArray, b: FloatArray): Float {
            val len = minOf(a.size, b.size)
            var sum = 0f
            for (i in 0 until len) sum += a[i] * b[i]
            return sum
        }

        private fun tokenMatches(queryToken: String, docToken: String): Boolean {
            if (queryToken == docToken) return true
            if (queryToken.length >= 4 && docToken.startsWith(queryToken)) return true
            if (docToken.length >= 4 && queryToken.startsWith(docToken)) return true
            return false
        }

        private fun stem(word: String): String = when {
            word.length > 5 && word.endsWith("ing") -> word.dropLast(3)
            word.length > 4 && word.endsWith("ed") -> word.dropLast(2)
            word.length > 4 && word.endsWith("es") -> word.dropLast(2)
            word.length > 3 && word.endsWith("s") && !word.endsWith("ss") -> word.dropLast(1)
            else -> word
        }
    }
}
