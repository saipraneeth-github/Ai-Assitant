package com.example.myassistant.data

import java.text.Normalizer

/** Local lexical matching only. Retain vowel signs and other combining marks in Indian names. */
internal object LocalRecall {
    private val word = Regex("""[+-]?\p{N}+(?:[.,:/-]\p{N}+)*|[\p{L}\p{M}\p{N}]+""")
    private val whitespace = Regex("""[\s\p{Z}]+""")
    private val filler = setOf(
        "a", "an", "and", "about", "are", "at", "be", "by", "can", "did", "do", "does", "for",
        "from", "give", "have", "how", "i", "in", "is", "it", "me", "my", "of", "on", "our",
        "please", "remember", "show", "tell", "that", "the", "this", "to", "us", "was", "we",
        "were", "what", "when", "where", "which", "who", "why", "will", "with", "you", "your",
    )

    // Only presentation differences. Never drop internal punctuation, signs, negation or vowel marks.
    fun identity(text: String): String {
        val clean = Normalizer.normalize(text, Normalizer.Form.NFC).trim().lowercase().replace(whitespace, " ")
        return clean.trimEnd('.', '!', '?').trimEnd().ifEmpty { clean }
    }

    fun terms(text: String): Set<String> = word.findAll(Normalizer.normalize(text, Normalizer.Form.NFC))
        .map { it.value.lowercase() }.filterNot { it in filler }.toSet()

    // A one-letter suffix can be a label even when Android normalized it to lowercase.
    // Keep it attached to its actual head: "Project B has a deadline" is not "Project A".
    private val label = Regex("""(?<![\p{L}\p{M}\p{N}])([\p{L}\p{M}\p{N}]{2,})[\p{Z}\t-]+([A-Za-z])(?![\p{L}\p{M}\p{N}])""")
    // Voice queries arrive lowercased. Only known label heads may bind a lowercase
    // letter; an ordinary article in "schedule a meeting" is not an identifier.
    private val labelHeads = setOf(
        "project", "plan", "phase", "team", "option", "section", "group", "class",
        "room", "block", "unit", "gate", "zone", "route", "line", "version", "grade",
    )

    fun labels(text: String): Set<String> = adjacentLabels(text, query = true)

    private fun adjacentLabels(text: String, query: Boolean): Set<String> =
        label.findAll(Normalizer.normalize(text, Normalizer.Form.NFC)).mapNotNull {
            val head = it.groupValues[1].lowercase()
            val suffix = it.groupValues[2].single()
            val explicit = suffix.isUpperCase() && suffix != 'I' && head !in filler
            if (!query || head in labelHeads || explicit) "$head ${suffix.lowercaseChar()}" else null
        }.toSet()

    fun matchesLabels(text: String, required: Set<String>): Boolean =
        required.isEmpty() || adjacentLabels(text, query = false).containsAll(required)

    /** Explicit recall needs all the requested words; never match a short name inside another word. */
    fun recall(keyword: String, entries: List<String>, limit: Int): List<String> {
        val wanted = terms(keyword)
        val required = labels(keyword)
        return entries.asReversed().asSequence()
            .filter {
                when {
                    keyword.isBlank() -> true
                    wanted.isEmpty() -> identity(it) == identity(keyword)
                    else -> matchesLabels(it, required) && terms(it).containsAll(wanted)
                }
            }
            .distinctBy(::identity)
            .take(limit.coerceAtLeast(0)).toList()
    }

    /** Prefer full matches to incidental ones. Recency breaks ties, never rewrites a fact. */
    fun facts(query: String, entries: List<String>): List<String> {
        val wanted = terms(query)
        if (wanted.isEmpty()) return emptyList()
        val required = labels(query)
        val matches = entries.asReversed().distinctBy(::identity)
            .filter { matchesLabels(it, required) }
            .map { it to terms(it).count(wanted::contains) }
        val best = matches.maxOfOrNull { it.second } ?: return emptyList()
        if (best == 0) return emptyList()
        return matches.filter { it.second == best }.take(4).map { excerpt(it.first, wanted, 220) }
    }

    /** For a long record select a continuous passage near a matching word, not two spliced claims. */
    fun excerpt(text: String, wanted: Set<String>, limit: Int): String {
        if (text.length <= limit) return text
        val matches = word.findAll(text).filter { it.value.lowercase() in wanted }.map { it.range.first }.toList()
        val focus = matches.getOrNull(matches.size / 2) ?: 0
        val width = limit - 6 // room for omission marks at both ends
        val start = (focus - width / 3).coerceIn(0, text.length - width)
        val end = start + width
        var first = if (start == 0) 0 else text.indexOf(' ', start).takeIf { it in start until focus }?.plus(1) ?: start
        var last = if (end == text.length) end else text.lastIndexOf(' ', end).takeIf { it > focus } ?: end
        if (text[first].isLowSurrogate()) first++
        if (text[last - 1].isHighSurrogate()) last--
        val body = text.substring(first, last).trim()
        return (if (first > 0) "… " else "") + body + (if (last < text.length) " …" else "")
    }
}
