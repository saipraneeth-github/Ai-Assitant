package com.example.myassistant.nlu

/** Pure parser for navigation phrases (no Android types). Returns the destination, or null. */
object NavigationParser {
    private val pattern = Regex("""^(?:navigate|directions|take me|get directions)(?:\s+to)?\s+(.+)$""")

    fun parse(text: String): String? {
        val destination = pattern.find(text.trim())?.groupValues?.get(1)?.trim() ?: return null
        // "navigate to" with nothing after must not treat the word "to" as a destination.
        if (destination.equals("to", ignoreCase = true)) return null
        return destination.takeIf { it.isNotEmpty() }
    }
}
