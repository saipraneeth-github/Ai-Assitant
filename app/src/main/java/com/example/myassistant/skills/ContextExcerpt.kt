package com.example.myassistant.skills

import com.example.myassistant.data.LocalRecall

/** Preserve source wording and sentence order. Never synthesize facts or merge speakers. */
internal object ContextExcerpt {
    private val boundary = Regex("""(?<=[.!?;])\s+|\n+""")
    private val decision = Regex("""\b(decided|agreed|chosen|approved|assigned|deadline|due|scheduled|cancelled|confirmed|owner)\b""", RegexOption.IGNORE_CASE)
    private val date = Regex("""\b(?:\d{1,4}[-/:.]\d{1,2}|\d{1,2} (?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)|(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\w* \d{1,2})""", RegexOption.IGNORE_CASE)
    private val name = Regex("""\b[A-Z][a-z]+ [A-Z][a-z]+\b""")

    fun compact(text: String, wanted: Set<String>, limit: Int): String {
        if (text.length <= limit) return text
        val parts = text.split(boundary).filter { it.isNotBlank() }
        val ranked = parts.indices.sortedByDescending { index ->
            val part = parts[index]
            LocalRecall.terms(part).count { it in wanted } * 10 +
                (if (decision.containsMatchIn(part)) 6 else 0) +
                (if (date.containsMatchIn(part)) 4 else 0) +
                (if (name.containsMatchIn(part)) 2 else 0)
        }
        val chosen = mutableListOf<Int>()
        var remaining = limit
        for (i in ranked) {
            if (parts[i].length > remaining) {
                if (chosen.isEmpty()) return LocalRecall.excerpt(parts[i], wanted, limit)
                continue
            }
            chosen.add(i)
            remaining -= parts[i].length + 3
        }
        return chosen.sorted().joinToString(" … ") { parts[it] }
    }
}
