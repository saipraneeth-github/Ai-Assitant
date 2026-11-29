package com.example.myassistant.nlu

/** A parsed SMS request: recipient name and an optional dictated body. */
data class SmsCommand(val name: String, val body: String?)

/** Pure parser for SMS phrases (no Android types). */
object SmsParser {
    private val verb = Regex("""^(?:text|message|sms)\b""")
    private val pattern = Regex("""^(?:text|message|sms)(?:\s+to)?\s+(.+?)(?:\s+saying\s+(.+))?$""")

    fun isSmsPhrase(text: String): Boolean = verb.containsMatchIn(text.trim())

    fun parse(text: String): SmsCommand? {
        val m = pattern.find(text.trim()) ?: return null
        val name = m.groupValues[1].trim()
        if (name.isEmpty() || name.equals("to", ignoreCase = true)) return null
        val body = m.groupValues[2].trim().takeIf { it.isNotEmpty() }
        return SmsCommand(name, body)
    }
}
