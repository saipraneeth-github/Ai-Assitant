package com.example.myassistant.nlu

internal data class NavigationCommand(val destination: String, val app: String = "", val trafficOnly: Boolean = false)

/** Pure parser for navigation and driving phrases (no Android types). Returns the destination, or null. */
object NavigationParser {
    private val pattern = Regex(
        """^(?!.*?\b(?:next|previous|last)\s+(?:song|track|music)$)(?:(?:navigate|directions|take me|get directions|show directions|start navigation)(?:\s+to)?\s+|(?:drive(?: me)?|head|route(?: me)?|go)\s+(?:to\s+|(?=(?:home|work)$))|(?:find\s+(?:the\s+)?)?(?:nearest|closest|nearby)\s+)(.+)$""",
    )
    private val openAndNavigate = Regex(
        """^(?:(?:please|could you|can you) )?(?:open|launch) (.+?) (?:and (?:then )?|then )(?:navigate(?: to)?|take me to|get directions to|show directions to|drive(?: me)? to|head to|route to) (.+)$""",
        RegexOption.IGNORE_CASE,
    )

    internal fun isAppHandoff(text: String): Boolean = openAndNavigate.matches(text.trim())

    private val trafficPattern = Regex(
        """^(?:(?:please|could you|can you)\s+)?(?:check|how is|how's|whats|what's|is there|any)?\s*(?:live\s+|heavy\s+)?traffic(?:\s+(?:ahead|on the way|condition|report|status))?(?:\s+(?:to|towards|for|on|in)\s+(.+?))?$""",
        RegexOption.IGNORE_CASE,
    )

    internal fun command(text: String): NavigationCommand? {
        val cleaned = text.trim().trimEnd('?', '.', '!')
        openAndNavigate.matchEntire(cleaned)?.let {
            return NavigationCommand(it.groupValues[2].trim(), it.groupValues[1].trim())
        }
        trafficPattern.matchEntire(cleaned)?.let { m ->
            if (cleaned.contains("traffic", ignoreCase = true)) {
                val target = m.groupValues[1].trim()
                return NavigationCommand(target, "Google Maps", trafficOnly = true)
            }
        }
        return parse(cleaned.lowercase())?.let(::NavigationCommand)
    }

    fun parse(text: String): String? {
        val request = text.trim().lowercase().trimEnd('?', '.', '!').removeSuffix(" please")
            .replace(Regex("""^(?:(?:please|could you|can you|would you)\s+)+"""), "")
        val destination = pattern.find(request)?.groupValues?.get(1)?.trim() ?: return null
        // Bare preposition with no target must not treat "to" as a destination.
        if (destination.equals("to", ignoreCase = true)) return null
        return destination.takeIf { it.isNotEmpty() }
    }
}
