package com.example.myassistant.skills

import com.example.myassistant.data.PersonalMemoryStore

/**
 * Lightweight, privacy-safe post-chat learner that extracts durable personal facts and preferences
 * from user messages and appends them (deduplicated) into `files/memory.md`.
 *
 * Runs locally without blocking the response and skips transient commands, passwords, or secrets.
 */
internal class MemoryLearner(private val store: PersonalMemoryStore) {

    suspend fun learnFromUserMessage(rawMessage: String): Boolean {
        val text = rawMessage.trim().replace(Regex("\\s+"), " ")
        if (text.length !in 10..260) return false
        if (text.endsWith("?")) return false
        if (sensitivePattern.containsMatchIn(text)) return false

        val candidate = extractFact(text) ?: return false
        return store.rememberIfNew(candidate)
    }

    private fun extractFact(text: String): String? {
        for (rule in rules) {
            val match = rule.regex.find(text) ?: continue
            val value = match.groupValues.getOrNull(1)?.trim()?.trimEnd('.', '!', ',') ?: continue
            if (value.length in 2..140) {
                return rule.format(value)
            }
        }
        return null
    }

    private data class Rule(val regex: Regex, val format: (String) -> String)

    private companion object {
        val sensitivePattern = Regex(
            """\b(?:password|passcode|pin|otp|cvv|card number|ssn|aadhaar|pan number|secret key|api key)\b""",
            RegexOption.IGNORE_CASE,
        )

        val rules = listOf(
            Rule(Regex("""\b(?:my name is|call me)\s+([A-Za-z][A-Za-z\s.'-]{1,40})""", RegexOption.IGNORE_CASE)) {
                "User's name is $it"
            },
            Rule(Regex("""\bi (?:live|stay|am based) in\s+([^.;!?]{2,60})""", RegexOption.IGNORE_CASE)) {
                "Lives in $it"
            },
            Rule(Regex("""\bi (?:work as|am a|am an)\s+([^.;!?]{3,70})""", RegexOption.IGNORE_CASE)) {
                "Works as / is $it"
            },
            Rule(Regex("""\bi(?:'m| am) (?:preparing for|studying|learning|building|working on)\s+([^.;!?]{3,100})""", RegexOption.IGNORE_CASE)) {
                "Currently working on / preparing for $it"
            },
            Rule(Regex("""\bi (?:prefer|like|love|enjoy)\s+([^.;!?]{3,90})""", RegexOption.IGNORE_CASE)) {
                "Prefers / likes $it"
            },
            Rule(Regex("""\bi (?:don't like|dislike|hate|avoid)\s+([^.;!?]{3,90})""", RegexOption.IGNORE_CASE)) {
                "Dislikes / avoids $it"
            },
            Rule(Regex("""\bmy (?:favorite|favourite)\s+([^.;!?]{4,90})""", RegexOption.IGNORE_CASE)) {
                "Favorite $it"
            },
            Rule(Regex("""\bmy goal is(?:\s+to)?\s+([^.;!?]{4,100})""", RegexOption.IGNORE_CASE)) {
                "Goal: $it"
            },
        )
    }
}
