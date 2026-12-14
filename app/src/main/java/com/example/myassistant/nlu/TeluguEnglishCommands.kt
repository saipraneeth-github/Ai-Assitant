package com.example.myassistant.nlu

/**
 * Small Telugu/English grammar for device opening and song lookup only.
 * Keep the app/title in the user's words; never infer a different verb, app, or title.
 */
internal object TeluguEnglishCommands {
    private const val BORROWED_OPEN = """(?:open|ఓపెన్|ఓపను)"""
    private const val DO = """(?:chey(?:y?i|y?andi)?|చేయి|చెయ్యి|చేయండి|చెయ్యండి)"""
    private const val NATIVE_OPEN = """(?:తెరువు|తెరవండి)"""
    private const val SONG = """(?:song|track|paata|pata|పాట|సాంగ్)"""
    private const val FIND = """(?:vetuku|vetakandi|వెతుకు|వెతకండి|(?:search|సెర్చ్)\s+$DO)"""
    private const val PLEASE = """(?:\s+(?:please|ప్లీజ్))?"""

    private val openAfterTarget = Regex("""(.+?)\s+(?:$BORROWED_OPEN\s+$DO|$NATIVE_OPEN)$PLEASE""", RegexOption.IGNORE_CASE)
    private val openBeforeTarget = Regex("""$BORROWED_OPEN\s+(.+?)\s+$DO$PLEASE""", RegexOption.IGNORE_CASE)
    private val searchAfterTitle = Regex("""(?:(.+?)\s+)?$SONG\s+$FIND$PLEASE""", RegexOption.IGNORE_CASE)
    private val unsafePayload = Regex(
        """(?:https?://|://|^\s*(?:don['’]?t|do\s+not|never|not|no|remind\s+me|open|launch|search\s+for|వద్దు|వద్దని)\b|\b(?:and\s+then|then\s+open|then\s+play)\b|(?:వద్దు|వద్దని)\s*$)""",
        RegexOption.IGNORE_CASE,
    )

    fun appTarget(text: String): String? {
        val match = openAfterTarget.matchEntire(text) ?: openBeforeTarget.matchEntire(text) ?: return null
        val target = explicitPayload(match.groupValues[1]) ?: return null
        return when (target) {
            "సెట్టింగ్స్", "సెట్టింగులు" -> "settings" // Android's canonical system app name.
            else -> target
        }
    }

    /** Null = not a Telugu lookup. Empty = lookup intent with no named song. */
    fun songTitle(text: String): String? {
        val match = searchAfterTitle.matchEntire(text) ?: return null
        val title = match.groupValues[1].trim()
        return if (title.isEmpty()) "" else explicitPayload(title)
    }

    private fun explicitPayload(raw: String): String? = raw.trim().takeIf {
        it.length in 1..120 && it.any(Char::isLetter) && it.none(Char::isISOControl) &&
            !unsafePayload.containsMatchIn(it)
    }
}
