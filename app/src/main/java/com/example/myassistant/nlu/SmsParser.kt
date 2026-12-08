package com.example.myassistant.nlu

/** A parsed SMS request: recipient name and an optional dictated body. */
data class SmsCommand(val name: String, val body: String?, val send: Boolean = false)

/** Pure parser for SMS phrases (no Android types). */
object SmsParser {
    private const val DIRECT = """send\s+(?:an?\s+)?(?:sms|message|msg|text(?:\s+message)?)\s+to"""
    private const val POLITE = """(?:(?:please|could you|can you|would you)\s+)*"""
    private val verb = Regex("""^$POLITE(?:text|message|msg|sms|$DIRECT)\b""", RegexOption.IGNORE_CASE)
    private val pattern = Regex(
        """^$POLITE($DIRECT|(?:text|message|msg|sms)(?:\s+to)?)\s+(.+?)(?:(?:\s+(?:saying|that says)\s+|:\s*)(.+))?$""",
        RegexOption.IGNORE_CASE,
    )

    fun isSmsPhrase(text: String): Boolean = verb.containsMatchIn(text.trim())

    fun parse(text: String): SmsCommand? {
        val m = pattern.find(text.trim()) ?: return null
        val name = m.groupValues[2].trim()
        if (name.isEmpty() || name.equals("to", ignoreCase = true)) return null
        val body = m.groupValues[3].trim().takeIf { it.isNotEmpty() }
        return SmsCommand(name, body, send = m.groupValues[1].startsWith("send", ignoreCase = true))
    }
}
