package com.example.myassistant.nlu

import com.example.myassistant.skills.DurationParser

/** A parsed reminder: the thing to be reminded of, and when (epoch millis). */
data class ReminderCommand(val text: String, val triggerAtEpochMs: Long)

/**
 * Pure parser for "remind me ." phrases (no Android types). [nowMillis] is injected for testability.
 * Supports relative ("in 20 minutes") and absolute ("at 6 pm", "tomorrow at 9 am") times, in either order:
 *   "remind me to stretch in 20 minutes" / "remind me in 20 minutes to stretch"
 *   "remind me to call dad at 6 pm"      / "remind me at 6 pm to call dad"
 * A time is required in v1; "remind me to X" with no time returns null.
 */
object ReminderParser {
    private val prefix = Regex("""^(?:(?:please|can you|could you|would you)\s+)*(?:remind me|nudge me|(?:set|create|add) (?:a )?reminder(?: (?:for|to))?)\s*\b""")
    private val relative = Regex("""(?=\bin\s+(.+?)(?=\s+to\s+|$))""")

    // Never treat an unsupported date or recurrence as part of a task and fire a one-off today.
    private val unsupported = Regex(
        """\b(?:every(?:day)?|each|daily|nightly|hourly|weekly|monthly|yearly|annually|recurring|repeat(?:ing)?|weekdays?|weekends?|(?:mon|tues|wednes|thurs|fri|satur|sun)days|mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun|yesterday|day after tomorrow|(?:next|this|last) (?:\w+day|week|month|year)|(?:in|after) \w+ (?:days?|weeks?|months?|years?)|\d{1,4}[-/]\d{1,2}(?:[-/]\d{1,4})?|\d{1,2}(?:st|nd|rd|th)|jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\b""",
    )

    internal fun unsupportedSchedule(request: String): Boolean = unsupported.containsMatchIn(request)

    internal fun normalizeRequest(text: String): String? {
        val normalized = text.trim().lowercase()
        val match = prefix.find(normalized) ?: return null
        return "remind me " + normalized.substring(match.range.last + 1).trim()
            .let { rest ->
                if (rest.isEmpty() || rest.startsWith("to ") || rest.startsWith("in ") ||
                    rest.startsWith("at ") || ReminderClock.parse(rest.substringBefore(" to ")) != null
                ) rest else "to $rest"
            }
    }

    internal fun relativeSeconds(text: String): Int? =
        DurationParser.parseExactSeconds(text.trim().removePrefix("in ").removePrefix("for "))
            ?.takeIf { it in 1..2_592_000 }

    fun parse(text: String, nowMillis: Long): ReminderCommand? {
        val request = normalizeRequest(text) ?: return null
        if (unsupportedSchedule(request)) return null
        ReminderClock.requestClock(request)?.let { (task, clock) ->
            return clock.triggerAt(nowMillis)?.let { ReminderCommand(task, it) }
        }
        val rest = request.removePrefix("remind me ")
        if (timeOnly(rest) != null || ReminderClock.dayToken.containsMatchIn(rest)) return null

        // Only consume a complete duration. In particular, never find a shorter clock in
        // "six forty five PM", an invalid time, or the unparsed part of a dated request.
        val (range, seconds) = relative.findAll(rest).firstNotNullOfOrNull { match ->
            val duration = match.groups[1] ?: return@firstNotNullOfOrNull null
            relativeSeconds(duration.value)?.let { (match.range.first..duration.range.last) to it }
        } ?: return null
        val task = rest.replaceRange(range, " ").trim().removePrefix("to ").trim()
        if (missingTask(task) || ReminderClock.requestParts("remind me to $task") != null) return null
        return ReminderCommand(task, nowMillis + seconds * 1000L)
    }

    internal fun timeOnly(text: String): String? {
        val value = text.removePrefix("to ").trim()
        return value.takeIf { ReminderClock.parse(it) != null || relativeSeconds(it) != null }
    }

    internal fun missingTask(text: String): Boolean =
        text.isBlank() || text.trim().lowercase() in setOf("to", "reminder") || timeOnly(text.lowercase()) != null
}
