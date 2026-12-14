package com.example.myassistant.nlu

import java.time.Instant
import java.time.ZoneId

internal data class ReminderClock(
    val hour: Int,
    val minute: Int,
    val period: String?,
    val day: String?,
) {
    val needsPeriod: Boolean get() = hour in 1..12 && period == null

    fun triggerAt(nowMillis: Long): Long? {
        if (needsPeriod) return null
        val hour24 = when (period) {
            "am" -> hour % 12
            "pm" -> hour % 12 + 12
            else -> hour
        }
        val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault())
        var target = now.toLocalDate().atTime(hour24, minute).atZone(now.zone)
        if (day == "tomorrow" || (day == null && !target.isAfter(now))) target = target.plusDays(1)
        return target.takeIf { it.isAfter(now) }?.toInstant()?.toEpochMilli()
    }

    companion object {
        private val words = listOf("one", "two", "three", "four", "five", "six", "seven", "eight",
            "nine", "ten", "eleven", "twelve")
        private val spacedPeriod = Regex("""\b([ap])\s*\.?\s*m\b\.?""", RegexOption.IGNORE_CASE)
        private val dayPartMorning = Regex("""\b(?:in the morning|early morning|morning)\b""", RegexOption.IGNORE_CASE)
        private val dayPartEvening = Regex("""\b(?:in the afternoon|in the evening|at night|afternoon|evening|tonight|night)\b""", RegexOption.IGNORE_CASE)
        private val clock = Regex(
            """(?:(today|tomorrow) )?(?:at )?(\d{1,2}|${words.joinToString("|")})(?::(\d{2}))? ?(am|pm)?(?: (today|tomorrow))?""",
        )
        private val named = Regex("""(?:(today|tomorrow) )?(?:at )?(noon|midnight)(?: (today|tomorrow))?""")
        private val trailingTime = Regex("""^remind me to (.+?) ((?:(?:today|tomorrow) )?at .+)$""")
        private val leadingTime = Regex("""^remind me ((?:(?:today|tomorrow) )?at .+?) to (.+)$""")

        fun normalizePeriod(text: String): String {
            var s = spacedPeriod.replace(text.trim().lowercase()) { "${it.groupValues[1].lowercase()}m" }
            s = s.replace(dayPartMorning, "am")
            s = s.replace(dayPartEvening, "pm")
            return s.replace(Regex("""\s+"""), " ").trim()
        }

        /** Extracts an explicit "am" or "pm" from short or conversational replies ("p.m.", "in the evening", "7 pm"). */
        fun extractPeriod(text: String): String? {
            val normalized = normalizePeriod(text)
            val hasAm = Regex("""\bam\b|\d+\s*am\b""").containsMatchIn(normalized)
            val hasPm = Regex("""\bpm\b|\d+\s*pm\b""").containsMatchIn(normalized)
            return when {
                hasAm && !hasPm -> "am"
                hasPm && !hasAm -> "pm"
                else -> null
            }
        }

        fun parse(text: String): ReminderClock? {
            val normalized = normalizePeriod(text)
            named.matchEntire(normalized)?.let {
                val (before, name, after) = it.destructured
                if (before.isNotEmpty() && after.isNotEmpty()) return null
                return ReminderClock(if (name == "noon") 12 else 0, 0, if (name == "noon") "pm" else "am",
                    before.ifEmpty { after }.ifEmpty { null })
            }
            val (before, number, minutes, period, after) = clock.matchEntire(normalized)?.destructured ?: return null
            if (before.isNotEmpty() && after.isNotEmpty()) return null
            val hour = number.toIntOrNull() ?: (words.indexOf(number) + 1)
            val minute = minutes.toIntOrNull() ?: 0
            if (hour !in 0..23 || minute !in 0..59 || (period.isNotEmpty() && hour !in 1..12)) return null
            return ReminderClock(hour, minute, period.ifEmpty { null }, before.ifEmpty { after }.ifEmpty { null })
        }

        data class RequestParts(val task: String, val time: String, val clock: ReminderClock)

        /** Keep the literal time span for the same slot-grounding and policy checks as model output. */
        fun requestParts(text: String): RequestParts? {
            val trailing = trailingTime.matchEntire(text)
            val leading = leadingTime.matchEntire(text)
            val task = trailing?.groupValues?.get(1) ?: leading?.groupValues?.get(2) ?: return null
            val time = trailing?.groupValues?.get(2) ?: leading?.groupValues?.get(1) ?: return null
            return RequestParts(task, time, parse(time) ?: return null)
        }

        fun requestClock(text: String): Pair<String, ReminderClock>? =
            requestParts(text)?.let { it.task to it.clock }

        fun ambiguousRequest(text: String): Pair<String, ReminderClock>? =
            requestClock(text)?.takeIf { it.second.needsPeriod }
    }
}
