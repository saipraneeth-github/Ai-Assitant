package com.example.myassistant.nlu

/** Pure parser for call phrases (no Android types). */
object CallParser {
    private val verb = Regex("""^(?:call|phone|dial)\b""")
    private val pattern = Regex("""^(?:call|phone|dial)(?:\s+to)?\s+(.+)$""")

    /** True if the utterance is a call request (even with no name, e.g. bare "call"). */
    fun isCallPhrase(text: String): Boolean = verb.containsMatchIn(text.trim())

    /** The spoken name/number, or null when absent ("call") or not a call phrase. */
    fun parse(text: String): String? {
        val name = pattern.find(text.trim())?.groupValues?.get(1)?.trim() ?: return null
        if (name.equals("to", ignoreCase = true)) return null
        return name.takeIf { it.isNotEmpty() }
    }
}
