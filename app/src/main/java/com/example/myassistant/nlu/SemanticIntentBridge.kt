package com.example.myassistant.nlu

import android.util.Log
import java.util.Locale
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Pluggable semantic similarity scorer for Stage 1.5.
 * Phase 1 uses zero-download concept-expanded token + character trigram TF-IDF cosine similarity.
 * Phase 2 can swap in a ~22 MB ONNX MiniLM sentence encoder without changing callers.
 */
interface SemanticScorer {
    fun score(query: String, candidate: String): Float
}

/**
 * Stage 1.5 Human-Like Semantic Middleware sitting between Stage 1 (exact regex rules)
 * and Stage 2 (Gemma-4-E2B).
 *
 * - Latency: < 5 ms, RAM: ~0 MB extra.
 * - Resolves short-term working memory follow-ups ("and storage?", "a bit more", "turn it back off").
 * - Matches human paraphrases ("my phone is dying" -> "battery level", "we ran out of milk" -> "add milk to my shopping list").
 * - Confidence-gated: high confidence + safe -> AutoExecute; medium or external -> ConfirmCommand; low -> null (escalate to Stage 2 AI).
 */
class SemanticIntentBridge(
    private val workingMemory: WorkingMemory = WorkingMemory(),
    private val prototypes: List<IntentPrototype> = IntentExemplars.all,
    private val autoThreshold: Float = 0.72f,
    private val confirmThreshold: Float = 0.60f,
    private val minMargin: Float = 0.08f,
    private val scorer: SemanticScorer? = null,
    private val embeddingEngine: SemanticEmbeddingEngine? = null,
) {
    sealed interface Resolution {
        val canonicalCommand: String
        val intentId: String
        val score: Float

        data class AutoExecute(
            override val canonicalCommand: String,
            override val intentId: String,
            override val score: Float,
        ) : Resolution

        data class ConfirmCommand(
            override val canonicalCommand: String,
            override val intentId: String,
            override val score: Float,
        ) : Resolution
    }

    private val idf: Map<String, Float> by lazy { buildIdf(prototypes) }
    private val corpus: List<IndexedExemplar> by lazy { buildIndex(prototypes) }
    private val neuralExemplars: List<FloatArray?> by lazy {
        val engine = embeddingEngine?.takeIf { it.isAvailable } ?: return@lazy emptyList()
        corpus.map { engine.embed(it.rawText) }
    }

    val activeBackend: String
        get() = if (embeddingEngine?.isAvailable == true) "${embeddingEngine.name} + TF-IDF" else "Fast TF-IDF (0 MB)"

    fun recordExecuted(skillId: String, canonicalCommand: String) {
        workingMemory.record(skillId, canonicalCommand)
    }

    fun clearWorkingMemory() = workingMemory.clear()

    fun resolve(rawInput: String): Resolution? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty() || trimmed.length > 180) return null

        // 1. Short-term working memory follow-ups ("and storage?", "a bit more", "reverse it")
        workingMemory.resolveFollowUp(trimmed)?.let { followUp ->
            Log.i(TAG, "stage=1.5_working_memory resolved='$followUp'")
            return Resolution.AutoExecute(followUp, "working_memory.followup", 1.0f)
        }

        // Guard: do not hijack open-ended knowledge / creative / web questions into device commands.
        if (openEndedQuestion.containsMatchIn(trimmed)) return null

        // 2. Direct deterministic slot builders for high-precision indirect templates (e.g. "we ran out of milk")
        for (proto in prototypes) {
            val built = proto.slotBuilder?.invoke(trimmed)
            if (built != null) {
                Log.i(TAG, "stage=1.5_slot_template intent=${proto.id} cmd='$built'")
                return if (proto.safeAutoRun) {
                    Resolution.AutoExecute(built, proto.id, 0.90f)
                } else {
                    Resolution.ConfirmCommand(built, proto.id, 0.90f)
                }
            }
        }

        // 3. Semantic similarity across all intent prototypes (Phase 2 ONNX Neural + Phase 1 TF-IDF hybrid)
        val queryVec = if (scorer == null) vectorize(trimmed, idf) else emptyMap()
        val queryNeural = if (scorer == null && embeddingEngine?.isAvailable == true) {
            embeddingEngine.embed(trimmed)
        } else null
        if (scorer == null && queryVec.isEmpty() && queryNeural == null) return null
        val cachedNeural = if (queryNeural != null) neuralExemplars else emptyList()

        val bestPerIntent = LinkedHashMap<String, Pair<IntentPrototype, Float>>()
        for (i in corpus.indices) {
            val entry = corpus[i]
            val sim = when {
                scorer != null -> scorer.score(trimmed, entry.rawText)
                queryNeural != null -> {
                    val exemplarNeural = cachedNeural.getOrNull(i)
                    val tfidfSim = cosine(queryVec, entry.vector)
                    if (exemplarNeural != null) {
                        val neuralSim = dotProduct(queryNeural, exemplarNeural).coerceIn(0f, 1f)
                        (0.75f * neuralSim) + (0.25f * tfidfSim)
                    } else tfidfSim
                }
                else -> cosine(queryVec, entry.vector)
            }
            val prev = bestPerIntent[entry.prototype.id]
            if (prev == null || sim > prev.second) {
                bestPerIntent[entry.prototype.id] = entry.prototype to sim
            }
        }

        val ranked = bestPerIntent.values.sortedByDescending { it.second }
        val top = ranked.firstOrNull() ?: return null
        val secondScore = ranked.getOrNull(1)?.second ?: 0f
        val (proto, topScore) = top
        val margin = topScore - secondScore

        if (topScore < confirmThreshold) return null

        val resolvedCmd = if (proto.slotBuilder != null) {
            proto.slotBuilder.invoke(trimmed) ?: return null
        } else {
            proto.canonicalCommand
        }

        return if (topScore >= autoThreshold && margin >= minMargin && proto.safeAutoRun) {
            Log.i(TAG, "stage=1.5_semantic decision=auto intent=${proto.id} score=${"%.2f".format(topScore)} margin=${"%.2f".format(margin)}")
            Resolution.AutoExecute(resolvedCmd, proto.id, topScore)
        } else {
            Log.i(TAG, "stage=1.5_semantic decision=confirm intent=${proto.id} score=${"%.2f".format(topScore)} margin=${"%.2f".format(margin)}")
            Resolution.ConfirmCommand(resolvedCmd, proto.id, topScore)
        }
    }

    private data class IndexedExemplar(
        val prototype: IntentPrototype,
        val rawText: String,
        val vector: Map<String, Float>,
    )

    private fun buildIdf(items: List<IntentPrototype>): Map<String, Float> {
        val docs = items.flatMap { it.exemplars + it.canonicalCommand }
        val docFreq = HashMap<String, Int>()
        for (doc in docs) {
            for (feat in extractFeatures(doc).keys) {
                docFreq[feat] = (docFreq[feat] ?: 0) + 1
            }
        }
        val n = docs.size.toFloat().coerceAtLeast(1f)
        return docFreq.mapValues { (_, df) -> (ln((n + 1f) / (df + 1f)) + 1f) }
    }

    private fun buildIndex(items: List<IntentPrototype>): List<IndexedExemplar> =
        items.flatMap { proto ->
            (proto.exemplars + proto.canonicalCommand).distinct().map { ex ->
                IndexedExemplar(proto, ex, vectorize(ex, idf))
            }
        }

    private fun vectorize(text: String, weights: Map<String, Float>): Map<String, Float> {
        val raw = extractFeatures(text)
        if (raw.isEmpty()) return emptyMap()
        val weighted = HashMap<String, Float>(raw.size)
        var normSq = 0f
        for ((k, tf) in raw) {
            val w = tf * (weights[k] ?: 1.0f)
            weighted[k] = w
            normSq += w * w
        }
        val norm = sqrt(normSq)
        if (norm <= 0f) return emptyMap()
        return weighted.mapValues { it.value / norm }
    }

    private fun extractFeatures(text: String): Map<String, Float> {
        val cleaned = text.lowercase(Locale.ROOT)
            .replace(nonWord, " ")
            .trim()
        if (cleaned.isEmpty()) return emptyMap()
        val tokens = cleaned.split(whitespace).filter { it.isNotEmpty() && it !in stopWords }
        if (tokens.isEmpty()) return emptyMap()

        val features = HashMap<String, Float>()
        for (tok in tokens) {
            val canonical = conceptMap[tok] ?: tok
            features["w:$canonical"] = (features["w:$canonical"] ?: 0f) + 2.2f
            // Character 3-grams capture typos, plurals, and STT glitches
            if (canonical.length >= 4) {
                val padded = "_${canonical}_"
                for (i in 0..(padded.length - 3)) {
                    val g = "g:${padded.substring(i, i + 3)}"
                    features[g] = (features[g] ?: 0f) + 0.55f
                }
            }
        }
        // Word bigrams boost phrase-level intent precision
        for (i in 0 until tokens.size - 1) {
            val a = conceptMap[tokens[i]] ?: tokens[i]
            val b = conceptMap[tokens[i + 1]] ?: tokens[i + 1]
            val bg = "b:${a}_$b"
            features[bg] = (features[bg] ?: 0f) + 1.8f
        }
        return features
    }

    private fun cosine(a: Map<String, Float>, b: Map<String, Float>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val (small, large) = if (a.size <= b.size) a to b else b to a
        var dot = 0f
        for ((k, v) in small) {
            large[k]?.let { dot += v * it }
        }
        return dot.coerceIn(0f, 1f)
    }

    private fun dotProduct(a: FloatArray, b: FloatArray): Float {
        val n = minOf(a.size, b.size)
        var sum = 0f
        for (i in 0 until n) sum += a[i] * b[i]
        return sum
    }

    private companion object {
        const val TAG = "SemanticIntentBridge"
        val nonWord = Regex("""[^a-z0-9'\s]""")
        val whitespace = Regex("""\s+""")
        val openEndedQuestion = Regex(
            """^(?:(?:please|can you|could you|would you)\s+)*(?:explain|define|compare|write|compose|draft|summarize|translate|brief\s+me|what\s+(?:is|are|was|were|happened)|who\s+(?:is|was)|why\s+(?:does|is|do)|how\s+(?:does|do|to|much|many)|tell\s+me\s+about|check\s+(?:for\s+)?(?:the\s+)?(?:price|rate|news|cost|score))\b""",
            RegexOption.IGNORE_CASE,
        )
        val stopWords = setOf(
            "the", "a", "an", "to", "of", "in", "on", "for", "at", "is", "are", "am", "be",
            "it", "this", "that", "my", "me", "i", "we", "you", "do", "does", "did", "can", "could", "please",
        )
        // Concept-synonym normalization so colloquial human speech converges to canonical concepts.
        val conceptMap = mapOf(
            "juice" to "battery",
            "dying" to "battery",
            "charge" to "battery",
            "charging" to "battery",
            "blinding" to "bright",
            "hurting" to "bright",
            "glare" to "bright",
            "torch" to "flashlight",
            "lamp" to "flashlight",
            "noisy" to "loud",
            "audibility" to "hear",
            "vehicle" to "car",
            "bike" to "car",
            "scooter" to "car",
            "pillar" to "parking",
            "basement" to "parking",
            "parked" to "parking",
            "petrol" to "fuel",
            "diesel" to "fuel",
            "gas" to "fuel",
            "bunk" to "station",
            "groceries" to "shopping",
            "grocery" to "shopping",
            "copied" to "clipboard",
            "pic" to "photo",
            "picture" to "photo",
            "selfie" to "photo",
            "notifications" to "dnd",
            "interruptions" to "dnd",
            "meeting" to "dnd",
            "space" to "storage",
            "disk" to "storage",
            "memory" to "storage",
        )
    }
}
