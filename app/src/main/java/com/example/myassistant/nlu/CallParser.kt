package com.example.myassistant.nlu

/** Pure parser for call phrases (no Android types). */
object CallParser {
    private val polite = Regex("""^(?:(?:please|could you|can you|would you)\s+)+""", RegexOption.IGNORE_CASE)
    private val verb = Regex("""^(?:call|phone|dial|ring|make a call(?:\s+to)?|give\s+.+?\s+a call)\b""", RegexOption.IGNORE_CASE)
    private val pattern = Regex("""^(?:call|phone|dial|ring|make a call(?:\s+to)?)(?:\s+to)?\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val giveCall = Regex("""^give\s+(.+?)\s+a\s+call$""", RegexOption.IGNORE_CASE)

    private fun strip(text: String): String = text.trim().replaceFirst(polite, "").trim()

    /** True if the utterance is a call request (even with no name, e.g. bare "call"). */
    fun isCallPhrase(text: String): Boolean = verb.containsMatchIn(strip(text))

    /** The spoken name/number, or null when absent ("call") or not a call phrase. */
    fun parse(text: String): String? {
        val cleaned = strip(text)
        giveCall.matchEntire(cleaned)?.let { m ->
            return m.groupValues[1].trim().takeIf { it.isNotEmpty() }
        }
        val name = pattern.find(cleaned)?.groupValues?.get(1)?.trim() ?: return null
        if (name.equals("to", ignoreCase = true)) return null
        return name.takeIf { it.isNotEmpty() }
    }
}
