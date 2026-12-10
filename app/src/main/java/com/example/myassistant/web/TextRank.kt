package com.example.myassistant.web

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Extractive summarizer (T-054): TextRank over a sentence-similarity graph, with optional
 * query-relevance boosting so factual answers (prices, dates, scores, headlines) beat
 * generic SEO boilerplate paragraphs.
 *
 * Pure Kotlin — no LLM, no dependencies.
 */
object TextRank {

    /** One sentence with its final (boosted) score; [index] is the position in the document. */
    data class ScoredSentence(val index: Int, val text: String, val score: Double)

    private const val DAMPING = 0.85
    private const val MAX_ITERATIONS = 30
    private const val EPSILON = 1e-6

    private val WORD = Regex("[\\p{L}\\p{N}]+")
    private val WHITESPACE = Regex("\\s+")
    private val NUMERIC_DATA = Regex("""(?:[₹$€£¥]\s*\d|\d[\d,.]*\s*(?:%|rs\.?|inr|usd|eur|gbp|gram|gm|kg|km|°c|°f|am|pm)\b)""", RegexOption.IGNORE_CASE)
    private val NUMERIC_QUERY = Regex("""\b(?:price|prices|rate|rates|cost|how much|how many|score|scores|weather|temperature|exchange|total|percent|percentage|stats?|today|current|latest|date|time|when)\b""", RegexOption.IGNORE_CASE)

    private val STOPWORDS = setOf(
        "a", "an", "the", "is", "are", "was", "were", "be", "been", "being", "am",
        "do", "does", "did", "have", "has", "had", "will", "would", "can", "could",
        "shall", "should", "may", "might", "must", "of", "in", "on", "at", "to",
        "for", "with", "by", "from", "up", "down", "out", "off", "over", "under",
        "again", "then", "once", "here", "there", "when", "where", "why", "how",
        "all", "any", "both", "each", "few", "more", "most", "other", "some",
        "such", "nor", "not", "only", "own", "same", "so", "than", "too", "very",
        "and", "but", "or", "as", "if", "while", "although", "because", "until",
        "against", "between", "through", "during", "before", "after", "above",
        "below", "this", "that", "these", "those", "i", "you", "he", "she", "it",
        "we", "they", "me", "him", "her", "us", "them", "my", "your", "his",
        "its", "our", "their", "what", "which", "who", "whom", "whose", "also",
        "just", "about", "into", "onto", "upon", "per", "via", "said", "says",
    )

    /** Top-N sentences in original document order. Empty input or topN <= 0 → empty list. */
    fun topSentences(text: String, topN: Int): List<String> = topSentences(SentenceSplitter.split(text), topN)

    /** Overload for pre-split sentences (T-055 already has them). */
    fun topSentences(sentences: List<String>, topN: Int, query: String? = null): List<String> {
        if (sentences.isEmpty() || topN <= 0) return emptyList()
        if (sentences.size <= topN) return sentences.toList()
        return score(sentences, query)
            .sortedByDescending { it.score } // stable: ties keep document order
            .take(topN)
            .sortedBy { it.index }
            .map { it.text }
    }

    /** Per-sentence scores, index-aligned with [sentences]. Deterministic. */
    fun score(sentences: List<String>): List<ScoredSentence> = score(sentences, query = null)

    /** Query-aware per-sentence scores, index-aligned with [sentences]. Deterministic. */
    fun score(sentences: List<String>, query: String?): List<ScoredSentence> {
        val n = sentences.size
        if (n == 0) return emptyList()

        val tokens = sentences.map { tokenize(it) }
        val df = HashMap<String, Int>()
        for (sentenceTokens in tokens) {
            for (word in sentenceTokens.toSet()) df[word] = (df[word] ?: 0) + 1
        }
        // TF-IDF vectors in token insertion order (LinkedHashMap) → deterministic dot products.
        val vectors = tokens.map { sentenceTokens ->
            val tf = LinkedHashMap<String, Int>()
            for (word in sentenceTokens) tf[word] = (tf[word] ?: 0) + 1
            val vector = LinkedHashMap<String, Double>()
            for ((word, count) in tf) {
                val idf = ln(n.toDouble() / (df[word] ?: 1))
                if (idf > 0.0) vector[word] = count * idf
            }
            vector
        }
        val norms = vectors.map { v -> sqrt(v.values.sumOf { it * it }) }

        // Similarity graph (cosine; 0 on the diagonal or when either norm is 0).
        val w = Array(n) { DoubleArray(n) }
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val similarity = cosine(vectors[i], vectors[j], norms[i], norms[j])
                w[i][j] = similarity
                w[j][i] = similarity
            }
        }
        val rowSum = DoubleArray(n) { i -> w[i].sum() }

        // PageRank with uniform redistribution of dangling-node mass.
        var scores = DoubleArray(n) { 1.0 / n }
        for (iteration in 0 until MAX_ITERATIONS) {
            val dangling = (0 until n).filter { rowSum[it] == 0.0 }.sumOf { scores[it] }
            val next = DoubleArray(n)
            for (i in 0 until n) {
                var incoming = 0.0
                for (j in 0 until n) {
                    if (rowSum[j] > 0.0) incoming += w[j][i] / rowSum[j] * scores[j]
                }
                next[i] = (1.0 - DAMPING) / n + DAMPING * (incoming + dangling / n)
            }
            val delta = (0 until n).maxOf { abs(next[it] - scores[it]) }
            scores = next
            if (delta < EPSILON) break
        }

        val queryTerms = query?.takeIf { it.isNotBlank() }?.let { tokenize(it).toSet() }.orEmpty()
        val wantsNumeric = query != null && NUMERIC_QUERY.containsMatchIn(query)

        return sentences.mapIndexed { i, text ->
            val queryBoost = if (queryTerms.isEmpty()) {
                1.0
            } else {
                val matched = tokens[i].toSet().count { it in queryTerms }
                val ratio = matched.toDouble() / queryTerms.size.toDouble()
                val numericBoost = if (wantsNumeric && NUMERIC_DATA.containsMatchIn(text)) 1.65 else 1.0
                (1.0 + 2.0 * ratio + 0.35 * matched) * numericBoost
            }
            ScoredSentence(i, text, scores[i] * boost(sentences[i], i) * queryBoost)
        }
    }

    private fun cosine(a: Map<String, Double>, b: Map<String, Double>, normA: Double, normB: Double): Double {
        if (normA == 0.0 || normB == 0.0) return 0.0
        val (small, large) = if (a.size <= b.size) a to b else b to a
        var dot = 0.0
        for ((word, weight) in small) {
            val other = large[word]
            if (other != null) dot += weight * other
        }
        return dot / (normA * normB)
    }

    /** Small multiplicative boosts so structure dominates: position, digits, capitalized entities. */
    private fun boost(sentence: String, index: Int): Double {
        var factor = when (index) {
            0 -> 1.20
            1 -> 1.10
            2 -> 1.05
            else -> 1.0
        }
        if (sentence.any { it.isDigit() }) factor *= 1.05
        val entities = WHITESPACE.split(sentence.trim())
            .drop(1) // the first word is capitalized by sentence start, not by being a name
            .count { it.length >= 2 && it[0].isUpperCase() && it.any { c -> c.isLetter() } }
        factor *= 1.0 + 0.02 * minOf(entities, 3)
        return factor
    }

    private fun tokenize(sentence: String): List<String> =
        WORD.findAll(sentence.lowercase())
            .map { it.value }
            .filter { it.length >= 2 && it !in STOPWORDS }
            .toList()
}
