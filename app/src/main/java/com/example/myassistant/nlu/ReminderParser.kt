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
    private val prefix = Regex("""^remind me\s+""")
    private val relative = Regex("""\bin\s+(\d+(?:\.\d+)?\s*(?:seconds?|secs?|minutes?|mins?|hours?|hrs?))\b""")

    // Time tokens stripped from the phrase to isolate the reminder text.
    private val atTime = Regex("""\bat\s+\d{1,2}(?::\d{2})?\s*(?:am|pm)?\b""")
    private val ampmTime = Regex("""\b\d{1,2}(?::\d{2})?\s*(?:am|pm)\b""")
    private val colonTime = Regex("""\b\d{1,2}:\d{2}\b""")
    private val wordTime = Regex("""\b(?:noon|midnight|half\s+past\s+\w+|quarter\s+(?:past|to)\s+\w+)\b""")
    private val tomorrow = Regex("""\btomorrow\b""")

    fun parse(text: String, nowMillis: Long): ReminderCommand? {
        val t = text.trim()
        if (!prefix.containsMatchIn(t)) return null
        val rest = t.replaceFirst(prefix, "")

        val rel = relative.find(rest)
        val triggerAt: Long = if (rel != null) {
            val secs = DurationParser.parseSeconds(rel.groupValues[1]) ?: return null
            nowMillis + secs * 1000L
        } else {
            val parsed = TimeParser.parse(rest) ?: return null
            nextOccurrence(parsed, nowMillis)
        }

        var cleaned = rest
        if (rel != null) cleaned = cleaned.replace(relative, " ")
        cleaned = cleaned.replace(tomorrow, " ")
        cleaned = cleaned.replace(atTime, " ")
        cleaned = cleaned.replace(ampmTime, " ")
        cleaned = cleaned.replace(colonTime, " ")
        cleaned = cleaned.replace(wordTime, " ")
        cleaned = cleaned.replace(Regex("""\s+"""), " ").trim()
        cleaned = cleaned.removePrefix("to ").trim()

        if (cleaned.isEmpty()) return null
        return ReminderCommand(cleaned, triggerAt)
    }

    private fun nextOccurrence(p: ParsedTime, nowMillis: Long): Long {
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        var target = now.toLocalDate().plusDays(p.dayOffset.toLong()).atTime(p.hour, p.minute).atZone(zone)
        if (p.dayOffset == 0 && !target.isAfter(now)) target = target.plusDays(1)
        return target.toInstant().toEpochMilli()
    }
}
