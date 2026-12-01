package com.example.myassistant.nlu

internal data class WhatsAppCommand(val recipient: String, val draft: Boolean, val body: String = "")

internal object WhatsAppParser {
    private const val APP = "whats\\s*app"
    private val chat = Regex(
        """^(?:open\s+$APP\s+and\s+(?:then\s+)?search(?:\s+for)?|open\s+(?:a\s+)?$APP\s+chat\s+with|(?:find|search(?:\s+for)?)\s+(.+?)\s+(?:in|on)\s+$APP|open\s+$APP\s+(?:with|for))\b\s*(.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val send = listOf(
        """^(?:send\s+(?:a\s+)?$APP(?:\s+(?:message|text|msg))?|(?:message|text)\s+(?:on\s+)?$APP|$APP\s+(?:message|text|msg))(?:\s+(?:to\s+)?(.+))?$""",
        """^(?:send\s+(?:a\s+)?(?:message|text|msg)\s+to\s+|(?:message|text)\s+)(.+?)\s+(?:on|in|via)\s+$APP(.*)$""",
        """^send\s+(.+?)\s+(?:a\s+)?$APP\s+(?:message|text|msg)(.*)$""",
        """^$APP\s+(?:to\s+)?(.+)$""",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }
    private val bodySeparator = Regex("""\s+(?:saying|that says|with the message|with message)\s+|:\s*""", RegexOption.IGNORE_CASE)
    private val combinedSearch = Regex("""^open\s+$APP\s+and\s+then\s+search\b""", RegexOption.IGNORE_CASE)
    private val then = Regex("""\b(?:and then|then)\b""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): WhatsAppCommand? {
        val text = raw.trim()
        chat.matchEntire(text)?.let { match ->
            val recipient = match.groupValues[1].ifBlank { match.groupValues[2] }.trim().trimEnd('.', '?', '!')
            return WhatsAppCommand(recipient, draft = false)
        }
        for (pattern in send) {
            val match = pattern.matchEntire(text) ?: continue
            val payload = match.groupValues.drop(1).joinToString("")
            val parts = bodySeparator.split(payload, limit = 2)
            val recipient = parts.first().trim().trimEnd('.', '?', '!')
            return WhatsAppCommand(recipient.takeUnless { it.equals("to", ignoreCase = true) }.orEmpty(),
                true, parts.getOrElse(1) { "" }.trim())
        }
        return null
    }

    fun isCombinedSearch(raw: String): Boolean = combinedSearch.containsMatchIn(raw.trim()) &&
        !then.containsMatchIn(combinedSearch.replaceFirst(raw.trim(), ""))
}
