package com.example.myassistant.nlu

/** A web query with a routing score: explicit search verbs 0.7, question forms 0.3. */
data class WebQuery(val query: String, val score: Float)

/** Pure parser for web-search phrases (no Android types). */
object WebQueryParser {
    private val strong = Regex("""^(?:search the web for|search online for|search for|search|look up|latest news on|news on)\s+(.+)$""")
    private val weak = Regex("""^(?:tell me about|who is|who's|what is|what's|what are)\s+(.+)$""")

    fun parse(text: String): WebQuery? {
        val t = text.trim()
        strong.find(t)?.let { return WebQuery(it.groupValues[1].trim(), 0.7f) }
        weak.find(t)?.let { return WebQuery(it.groupValues[1].trim(), 0.3f) }
        return null
    }
}
