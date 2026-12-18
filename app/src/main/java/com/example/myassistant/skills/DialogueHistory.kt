package com.example.myassistant.skills

import com.example.myassistant.data.LocalRecall
import org.json.JSONObject

/**
 * Local-answer context only, never a source for tools, facts or web requests.
 * Reuse only quoted, immutable turn fragments. This is not a native KV cache:
 * today's time, permissions, facts, retrieved text and the question are always rebuilt.
 */
internal class DialogueHistory {
    private data class Turn(val user: String, val answer: String, val reminder: Boolean, val topic: Long) {
        val terms = topicTerms("$user $answer")
        val json = pair(user, answer)
    }

    // Keep bounded source text until we know the query. Eager head/tail clipping loses middle names.
    private class Extract(val user: String, val answer: String, val reminder: Boolean) {
        val terms = topicTerms("$user $answer")

        fun render(wanted: Set<String>) = pair(
            ContextExcerpt.compact(user, wanted, 150),
            ContextExcerpt.compact(answer, wanted, 100),
        )
    }

    // A topic is a contiguous chain of related turns, reconstructed on chat restore.
    // Only an explicit reference or a shared subject may carry the chain forward.
    private var topic = 0L

    private fun continues(question: String, terms: Set<String>): Boolean {
        val last = recent.lastOrNull() ?: return false
        val labels = LocalRecall.labels(question)
        if (labels.isNotEmpty()) return LocalRecall.matchesLabels(last.user, labels) ||
            LocalRecall.matchesLabels(last.answer, labels)
        val normalized = LocalRecall.identity(question)
        if (newSubject.containsMatchIn(normalized)) return false
        return reference.containsMatchIn(normalized) ||
            recent.any { it.topic == topic && it.terms.any(terms::contains) }
    }

    private val recent = ArrayDeque<Turn>()
    private val older = ArrayDeque<Extract>()

    @Synchronized fun isNotEmpty() = recent.isNotEmpty()

    @Synchronized fun clear() {
        topic = 0L
        recent.clear()
        older.clear()
    }

    @Synchronized fun add(user: String, answer: String, reminder: Boolean) {
        val question = user.trim().take(600)
        val reply = answer.trim().take(400)
        if (question.isEmpty() || reply.isEmpty()) return
        if (newSubject.containsMatchIn(LocalRecall.identity(question))) clear()
        if (recent.lastOrNull()?.let { it.user == question && it.answer == reply } == true) return
        if (!continues(question, topicTerms(question))) topic++
        if (recent.size == RECENT_TURNS) {
            val old = recent.removeFirst()
            if (older.size == OLDER_TURNS) older.removeFirst()
            older.addLast(Extract(old.user, old.answer, old.reminder))
        }
        recent.addLast(Turn(question, reply, reminder, topic))
    }

    @Synchronized fun payload(current: String, includeReminders: Boolean): String {
        if (newSubject.containsMatchIn(LocalRecall.identity(current))) {
            return """{"older":[],"recent":[],"current":${JSONObject.quote(current)}}"""
        }
        val wanted = topicTerms(current)
        val continueTopic = continues(current, wanted)
        val required = LocalRecall.labels(current)
        val candidates = older.withIndex().filter { includeReminders || !it.value.reminder }
            .filter { LocalRecall.matchesLabels(it.value.user, required) || LocalRecall.matchesLabels(it.value.answer, required) }
            .map { it to it.value.terms.count(wanted::contains) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<IndexedValue<Extract>, Int>> { it.second }
                .thenByDescending { it.first.index })
        val summary = mutableListOf<Pair<Int, String>>()
        val seen = mutableSetOf<String>()
        var free = OLDER_CHARS
        for ((entry, _) in candidates) {
            val json = entry.value.render(wanted)
            val cost = json.length + 1
            if (cost > free || !seen.add(json)) continue
            summary.add(entry.index to json)
            free -= cost
            if (summary.size == 3) break
        }
        val notes = summary.sortedBy { it.first }.joinToString(",", "[", "]") { it.second }

        // Account for JSON escaping. Keep the latest complete pairs before spending space on
        // earlier ones; compact the overflow rather than truncating the current request or JSON.
        val window = ArrayDeque<String>()
        free = RECENT_CHARS
        for (turn in recent.asReversed()) {
            if (!(continueTopic && turn.topic == topic) && turn.terms.none(wanted::contains)) continue
            if (turn.reminder && !includeReminders) continue
            if (!LocalRecall.matchesLabels(turn.user, required) && !LocalRecall.matchesLabels(turn.answer, required)) continue
            val json = if (turn.json.length + 1 <= free) turn.json else pair(
                ContextExcerpt.compact(turn.user, wanted, 150), ContextExcerpt.compact(turn.answer, wanted, 100),
            )
            if (json.length + 1 > free) break
            window.addFirst(json)
            free -= json.length + 1
        }
        val turns = window.joinToString(",", "[", "]")
        return """{"older":$notes,"recent":$turns,"current":${JSONObject.quote(current)}}"""
    }

    companion object {
        private val generic = setOf(
            "explain", "describe", "define", "summarize", "work", "works", "more", "again",
            "another", "example", "examples", "its", "they", "them", "there", "their", "also",
            "would", "could", "should", "some", "new", "tell", "make", "help", "like", "than",
            "different", "change", "changes", "cost", "price", "much", "capital", "called", "say",
        )
        private fun topicTerms(text: String) = LocalRecall.terms(text) - generic
        private val newSubject = Regex("""^(?:new topic|change (?:the )?subject|unrelated question|switch topics)\b""")
        private val reference = Regex(
            """^(?:why|how so|go on|continue|tell me more|elaborate|what else|what about (?:at|in|during|after|before) .+|explain further)$""" +
                """|^(?:what if|(?:give|show)(?: me)? (?:an?|another) (?:example|analogy)|use .+ as an example|explain (?:how|what) changes|summarize (?:the|your) (?:answer|explanation|response))\b""" +
                """|\b(?:its|their|them|they|those|these|he|she|him|his|her|previous|earlier|above)\b""" +
                """|\b(?:explain|shorten|summarize|make|repeat|compare|expand|about|does|did|can|would|will|why is|where is|how is|how big is|what is) (?:it|that|this)\b""" +
                """|\b(?:it|that)\s*[?.!]*$""",
        )

        private fun pair(user: String, answer: String) =
            JSONObject().put("user", user).put("assistant", answer).toString()

        private const val RECENT_TURNS = 6
        private const val OLDER_TURNS = 24
        private const val RECENT_CHARS = 2_400
        private const val OLDER_CHARS = 640
        const val MAX_TURNS = RECENT_TURNS + OLDER_TURNS
    }
}
