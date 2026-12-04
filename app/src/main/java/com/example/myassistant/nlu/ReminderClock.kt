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
        private val clock = Regex(
            """(?:(today|tomorrow) )?(?:at )?(\d{1,2}|${words.joinToString("|")})(?::(\d{2}))? ?(am|pm)?(?: (today|tomorrow))?""",
        )
        private val named = Regex("""(?:(today|tomorrow) )?(?:at )?(noon|midnight)(?: (today|tomorrow))?""")
        private val trailingTime = Regex("""^remind me to (.+?) ((?:(?:today|tomorrow) )?at .+)$""")
        private val leadingTime = Regex("""^remind me ((?:(?:today|tomorrow) )?at .+?) to (.+)$""")
        private val spacedPeriod = Regex("""\b([ap])\s+m\b""")

        fun normalizePeriod(text: String): String = spacedPeriod.replace(text, "$1m")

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

        fun requestClock(text: String): Pair<String, ReminderClock>? {
            val trailing = trailingTime.matchEntire(text)
            val leading = leadingTime.matchEntire(text)
            val task = trailing?.groupValues?.get(1) ?: leading?.groupValues?.get(2) ?: return null
            val time = trailing?.groupValues?.get(2) ?: leading?.groupValues?.get(1) ?: return null
            val clock = parse(time) ?: return null
            return task to clock
        }

        fun ambiguousRequest(text: String): Pair<String, ReminderClock>? =
            requestClock(text)?.takeIf { it.second.needsPeriod }
    }
}
