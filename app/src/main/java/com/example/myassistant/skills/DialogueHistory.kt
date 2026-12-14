package com.example.myassistant.skills

import com.example.myassistant.data.LocalRecall
import org.json.JSONObject

/**
 * Local-answer context only, never a source for tools, facts or web requests.
 * Reuse only quoted, immutable turn fragments. This is not a native KV cache:
 * today's time, permissions, facts, retrieved text and the question are always rebuilt.
 */
internal class DialogueHistory {
    private data class Turn(val user: String, val answer: String, val reminder: Boolean) {
        val json = pair(user, answer)
    }

    // Keep bounded source text until we know the query. Eager head/tail clipping loses middle names.
    private class Extract(val user: String, val answer: String, val reminder: Boolean) {
        val terms = LocalRecall.terms("$user $answer")

        fun render(wanted: Set<String>) = pair(
            LocalRecall.excerpt(user, wanted, 150),
            LocalRecall.excerpt(answer, wanted, 100),
        )
    }

    private val recent = ArrayDeque<Turn>()
    private val older = ArrayDeque<Extract>()

    @Synchronized fun isNotEmpty() = recent.isNotEmpty()

    @Synchronized fun clear() {
        recent.clear()
        older.clear()
    }

    @Synchronized fun add(user: String, answer: String, reminder: Boolean) {
        val question = user.trim().take(600)
        val reply = answer.trim().take(400)
        if (question.isEmpty() || reply.isEmpty()) return
        if (recent.lastOrNull()?.let { it.user == question && it.answer == reply } == true) return
        if (recent.size == RECENT_TURNS) {
            val old = recent.removeFirst()
            if (older.size == OLDER_TURNS) older.removeFirst()
            older.addLast(Extract(old.user, old.answer, old.reminder))
        }
        recent.addLast(Turn(question, reply, reminder))
    }

    @Synchronized fun payload(current: String, includeReminders: Boolean): String {
        val wanted = LocalRecall.terms(current)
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
            if (turn.reminder && !includeReminders) continue
            val json = if (turn.json.length + 1 <= free) turn.json else pair(
                LocalRecall.excerpt(turn.user, wanted, 150), LocalRecall.excerpt(turn.answer, wanted, 100),
            )
            if (json.length + 1 > free) break
            window.addFirst(json)
            free -= json.length + 1
        }
        val turns = window.joinToString(",", "[", "]")
        return """{"older":$notes,"recent":$turns,"current":${JSONObject.quote(current)}}"""
    }

    companion object {
        private fun pair(user: String, answer: String) =
            JSONObject().put("user", user).put("assistant", answer).toString()

        private const val RECENT_TURNS = 6
        private const val OLDER_TURNS = 24
        private const val RECENT_CHARS = 2_400
        private const val OLDER_CHARS = 640
        const val MAX_TURNS = RECENT_TURNS + OLDER_TURNS
    }
}
