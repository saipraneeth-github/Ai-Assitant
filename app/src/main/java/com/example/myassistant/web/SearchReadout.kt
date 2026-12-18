package com.example.myassistant.web

import com.example.myassistant.core.Source

/** Read short search excerpts even when no local summarizer is installed. */
internal object SearchReadout {
    private val markup = Regex("""<[^>]{1,300}>""")
    private val links = Regex("""(?:https?://|www\.)\S+""", RegexOption.IGNORE_CASE)
    private val gaps = Regex("""[\s\p{Z}\p{Cc}\p{Cf}]+""")
    private val generic = Regex("""(?i)^(?:(?:latest|breaking|world|top|today's) )?(?:news|headlines|home|read more|click here)$""")

    private fun clean(value: String): String = value.take(1400)
        .replace(markup, " ").replace(links, " ")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
        .replace(gaps, " ").trim().trimEnd('.', '…', ' ')

    private fun clip(text: String, limit: Int): String {
        if (text.length <= limit) return text
        val end = text.lastIndexOf(' ', limit).takeIf { it >= limit / 2 } ?: limit
        return text.take(if (text[end - 1].isHighSurrogate()) end - 1 else end).trimEnd() + "…"
    }

    private val countOnly = Regex(
        """(?i)^(?:(?:i(?:'ve)? found|there are|here are|based on|from) )?(?:\d+|one|two|three|four|five) (?:web |search )?(?:sources?|results?|links?)(?: for you)?[.!:]?$""",
    )
    private val bullet = Regex("""(?i)^(?:(?:[-*•]+|\d{1,2}[.)])\s+|(?:(?:first|second|third|fourth)(?:ly| point)?|point (?:one|two|three|four|[1-4]))\s*[:,.–-]\s*)+""")
    private val tokens = Regex("""\p{L}+|\d+(?:[./:-]\d+)*""")
    private val filler = setOf("a", "an", "the", "by", "on", "at", "of", "is", "was", "has", "have", "in", "to", "for")
    private val numbers = Regex("""\d+(?:[./:-]\d+)*""")
    private val negative = Regex("""(?i)\b(?:not|never|no|without|cannot)\b|n't\b""")
    private val inlineIndex = Regex("""(?<=[.!?])\s+[1-4][.)]\s+(?=\p{L})""")

    private fun terms(line: String) = tokens.findAll(line.lowercase()).map { it.value }.toSet() - filler

    private fun repeated(a: String, b: String): Boolean {
        if (a.equals(b, ignoreCase = true)) return true
        if (numbers.findAll(a).map { it.value }.toList() != numbers.findAll(b).map { it.value }.toList() ||
            negative.containsMatchIn(a) != negative.containsMatchIn(b)
        ) return false
        val x = terms(a)
        val y = terms(b)
        if (x.size < 3 || y.size < 3) return false
        val overlap = x.intersect(y).size
        return overlap >= 0.85 * maxOf(x.size, y.size) || (overlap >= 4 && overlap == minOf(x.size, y.size))
    }

    fun isSourceCount(text: String) = countOnly.matches(clean(text))

    /** Keep speech short, omit markup and avoid repeating the answer as a bullet. */
    fun brief(summary: String, points: List<String>, query: String = ""): String {
        val facts = mutableListOf<String>()
        fun add(raw: String) {
            val line = clean(raw).replace("**", "").replace(bullet, "").trim()
            if (line.isBlank() || generic.matches(line) || countOnly.matches(line)) return
            if (line.none(Char::isLetterOrDigit) || !LookupEvidence.relevant(query, line)) return
            val fact = clip(line, 176).let { if (it.last() in ".!?…") it else "$it." }
            if (facts.none { repeated(it, fact) }) facts += fact
        }
        for (point in listOf(summary) + points) {
            if (facts.size == 4) break
            val body = point.replace("**", "").replace(bullet, "").replace(inlineIndex, " ")
            for (sentence in SentenceSplitter.split(body)) {
                if (facts.size == 4) break
                add(sentence)
            }
        }
        val speech = facts.joinToString(" ").ifEmpty { "These links have no readable preview." }
        // Preserve short, already clean provider replies exactly, including their punctuation.
        return if (points.isEmpty() && speech == "$summary.") summary else speech
    }

    fun cards(hits: List<WebHit>, query: String = ""): SearchResult {
        val seen = mutableSetOf<String>()
        val excerpts = hits.asSequence().mapNotNull { hit ->
            val title = clean(hit.title).takeUnless { generic.matches(it) }.orEmpty()
            val detail = clean(hit.snippet).takeUnless { generic.matches(it) }.orEmpty()
            val line = when {
                title.isBlank() -> detail
                detail.isBlank() || title.contains(detail, ignoreCase = true) -> title
                detail.startsWith(title, ignoreCase = true) -> detail
                else -> clip(title, 84).trimEnd('.', '!', '?') + " — " + detail
            }
            if (line.none(Char::isLetterOrDigit) || !seen.add(line.lowercase())) null
            else clip(line, 176).let { if (it.last() in ".!?…") it else "$it." }
        }.take(3).toList()
        val summary = brief("", excerpts, query)
        return SearchResult(
            summary = summary,
            keyPoints = hits.map { (it.title + "\n" + it.snippet).trimEnd() },
            sources = hits.map { Source(it.title, it.url) },
            snippetCards = true,
        )
    }
}
