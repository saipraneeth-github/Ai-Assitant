package com.example.myassistant.nlu

/** A web query with a routing score: explicit search verbs 0.7, question forms 0.3. */
data class WebQuery(val query: String, val score: Float)

/** Pure parser for web-search phrases (no Android types). */
object WebQueryParser {
    private val strong = Regex(
        """^(?:search the web for|search online for|search for|search|look up|find online)\s+(.+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val news = Regex("""^(?:latest news on|news on)\s+.+$""", RegexOption.IGNORE_CASE)
    private val weak = Regex(
        """^(?:tell me about|who is|who['’]s|what is|what['’]s|what are)\s+(.+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val whitespace = Regex("""\s+""")

    fun parse(text: String): WebQuery? {
        val t = text.trim().replace(whitespace, " ")
        strong.find(t)?.let { return WebQuery(it.groupValues[1].trim(), 0.7f) }
        if (news.matches(t)) return WebQuery(t, 0.7f)
        weak.find(t)?.let { return WebQuery(it.groupValues[1].trim(), 0.3f) }
        return null
    }

    fun lookupText(text: String): String =
        (parse(text)?.query ?: text.trim().replace(whitespace, " ")).trimEnd('?', '!').trimEnd()
}
