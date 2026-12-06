package com.example.myassistant.nlu

import com.example.myassistant.skills.DurationParser
import java.time.Instant
import java.time.ZoneId

/** A parsed reminder: the thing to be reminded of, and when (epoch millis). */
data class ReminderCommand(val text: String, val triggerAtEpochMs: Long)

/**
 * Pure parser for "remind me …" phrases (no Android types). [nowMillis] is injected for testability.
 * Supports relative ("in 20 minutes") and absolute ("at 6 pm", "tomorrow at 9") times, in either order:
 *   "remind me to stretch in 20 minutes" / "remind me in 20 minutes to stretch"
 *   "remind me to call dad at 6 pm"      / "remind me at 6 pm to call dad"
 * A time is required in v1; "remind me to X" with no time returns null.
 */
object ReminderParser {
    private val prefix = Regex("""^(?:(?:please|can you|could you|would you)\s+)*(?:remind me|nudge me|(?:set|create|add) (?:a )?reminder(?: (?:for|to))?)\s*\b""")
    private val relative = Regex("""(?=\bin\s+(.+?)(?=\s+to\s+|$))""")

    // Time tokens stripped from the phrase to isolate the reminder text.
    private val atTime = Regex("""\bat\s+\d{1,2}(?::\d{2})?\s*(?:(?:[ap]\s*\.?\s*m\.?|am|pm)|in the (?:morning|afternoon|evening)|at night|tonight)?\b""")
    private val ampmTime = Regex("""\b\d{1,2}(?::\d{2})?\s*(?:[ap]\s*\.?\s*m\.?|am|pm)\b""")
    private val dayPartTime = Regex("""\b(?:in the (?:morning|afternoon|evening)|at night|tonight)\b""")
    private val colonTime = Regex("""\b\d{1,2}:\d{2}\b""")
    private val wordTime = Regex("""\b(?:noon|midnight|half\s+past\s+\w+|quarter\s+(?:past|to)\s+\w+)\b""")
    private val tomorrow = Regex("""\btomorrow\b""")

    internal fun normalizeRequest(text: String): String? {
        val match = prefix.find(text.trim()) ?: return null
        return "remind me " + text.trim().substring(match.range.last + 1).trim()
            .let { rest ->
                if (rest.isEmpty() || rest.startsWith("to ") || rest.startsWith("in ") ||
                    rest.startsWith("at ") || rest.startsWith("tomorrow at ")
                ) rest else "to $rest"
            }
    }

    internal fun relativeSeconds(text: String): Int? =
        DurationParser.parseExactSeconds(text.trim().removePrefix("in ").removePrefix("for "))
            ?.takeIf { it in 1..2_592_000 }

    fun parse(text: String, nowMillis: Long): ReminderCommand? {
        val request = normalizeRequest(text) ?: return null
        ReminderClock.requestClock(request)?.let { (task, clock) ->
            if (!clock.needsPeriod) {
                return clock.triggerAt(nowMillis)?.let { ReminderCommand(task, it) }
            }
        }
        val rest = request.removePrefix("remind me ")
        if (timeOnly(rest) != null) return null

        val relativeTime = relative.findAll(rest).firstNotNullOfOrNull { match ->
            val duration = match.groups[1] ?: return@firstNotNullOfOrNull null
            relativeSeconds(duration.value)?.let { (match.range.first..duration.range.last) to it }
        }
        val triggerAt: Long = if (relativeTime != null) {
            val (_, secs) = relativeTime
            nowMillis + secs * 1000L
        } else {
            val parsed = TimeParser.parse(rest) ?: return null
            nextOccurrence(parsed, nowMillis)
        }

        var cleaned = rest
        if (relativeTime != null) cleaned = cleaned.replaceRange(relativeTime.first, " ")
        cleaned = cleaned.replace(tomorrow, " ")
        cleaned = cleaned.replace(atTime, " ")
        cleaned = cleaned.replace(ampmTime, " ")
        cleaned = cleaned.replace(dayPartTime, " ")
        cleaned = cleaned.replace(colonTime, " ")
        cleaned = cleaned.replace(wordTime, " ")
        cleaned = cleaned.replace(Regex("""\s+"""), " ").trim()
        cleaned = cleaned.removePrefix("to ").trim()

        if (cleaned.isEmpty() || cleaned == "to") return null
        return ReminderCommand(cleaned, triggerAt)
    }

    internal fun timeOnly(text: String): String? {
        val value = text.removePrefix("to ").trim()
        return value.takeIf { ReminderClock.parse(it) != null || relativeSeconds(it) != null }
    }

    internal fun missingTask(text: String): Boolean =
        text.isBlank() || text.trim().lowercase() in setOf("to", "reminder") || timeOnly(text.lowercase()) != null

    private fun nextOccurrence(p: ParsedTime, nowMillis: Long): Long {
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        var target = now.toLocalDate().plusDays(p.dayOffset.toLong()).atTime(p.hour, p.minute).atZone(zone)
        if (p.dayOffset == 0 && !target.isAfter(now)) target = target.plusDays(1)
        return target.toInstant().toEpochMilli()
    }
}
