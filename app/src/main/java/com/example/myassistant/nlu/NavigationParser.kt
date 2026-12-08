package com.example.myassistant.nlu

internal data class NavigationCommand(val destination: String, val app: String = "")

/** Pure parser for navigation and driving phrases (no Android types). Returns the destination, or null. */
object NavigationParser {
    private val pattern = Regex(
        """^(?!.*?\b(?:next|previous|last)\s+(?:song|track|music)$)(?:(?:navigate|directions|take me|get directions|show directions|start navigation)(?:\s+to)?\s+|(?:drive(?: me)?|head|route(?: me)?|go)\s+(?:to\s+|(?=(?:home|work)$)))(.+)$""",
    )
    private val openAndNavigate = Regex(
        """^(?:(?:please|could you|can you) )?(?:open|launch) (.+?) (?:and (?:then )?|then )(?:navigate(?: to)?|take me to|get directions to|show directions to|drive(?: me)? to|head to|route to) (.+)$""",
        RegexOption.IGNORE_CASE,
    )

    internal fun isAppHandoff(text: String): Boolean = openAndNavigate.matches(text.trim())

    internal fun command(text: String): NavigationCommand? {
        openAndNavigate.matchEntire(text.trim().trimEnd('?', '.', '!'))?.let {
            return NavigationCommand(it.groupValues[2].trim(), it.groupValues[1].trim())
        }
        return parse(text.lowercase())?.let(::NavigationCommand)
    }

    fun parse(text: String): String? {
        val destination = pattern.find(text.trim())?.groupValues?.get(1)?.trim() ?: return null
        // Bare preposition with no target must not treat "to" as a destination.
        if (destination.equals("to", ignoreCase = true)) return null
        return destination.takeIf { it.isNotEmpty() }
    }
}
