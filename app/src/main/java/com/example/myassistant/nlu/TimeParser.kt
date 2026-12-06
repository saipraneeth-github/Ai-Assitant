package com.example.myassistant.nlu

/** A clock time parsed from speech. [hour] is 0–23, [dayOffset] is 0 (today) or 1 (tomorrow). */
data class ParsedTime(val hour: Int, val minute: Int, val dayOffset: Int = 0)

/**
 * Pure clock-time parser (no Android types), unit-tested on the JVM.
 * Handles "6:30", "6 30 pm", "7 am", "half past six", "quarter to eight", "tomorrow at 7",
 * "noon", "midnight", and word times like "six thirty".
 *
 * It deliberately does NOT parse relative durations ("in 5 minutes") — that is ReminderSkill's job.
 */
object TimeParser {

    private val hourWords = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
    )
    private val minuteWords = mapOf(
        "five" to 5, "ten" to 10, "fifteen" to 15, "twenty" to 20,
        "thirty" to 30, "forty" to 40,
    )

    private val colonPattern = Regex("""\b(\d{1,2}):(\d{2})\b""")
    private val spacedPattern = Regex("""\b(\d{1,2})\s+(\d{2})\s*(am|pm)\b""")
    private val ampmPattern = Regex("""\b(\d{1,2})\s*(am|pm)\b""")
    private val atPattern = Regex("""\bat\s+(\d{1,2})\b""")
    private val halfPast = Regex("""\bhalf\s+past\s+(\w+)\b""")
    private val quarterPast = Regex("""\bquarter\s+past\s+(\w+)\b""")
    private val quarterTo = Regex("""\bquarter\s+to\s+(\w+)\b""")
    private val wordTime = Regex(
        """\b(one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)\s+(thirty|fifteen|twenty|forty|five|ten)\b""",
    )
    private val meridiemPattern = Regex("""\b(am|pm)\b""")
    private val tomorrowPattern = Regex("""\btomorrow\b""")
    private val noonPattern = Regex("""\bnoon\b""")
    private val midnightPattern = Regex("""\bmidnight\b""")

    fun parse(text: String): ParsedTime? {
        val t = ReminderClock.normalizePeriod(text.lowercase())
        val dayOffset = if (tomorrowPattern.containsMatchIn(t)) 1 else 0
        val meridiem = meridiemPattern.find(t)?.groupValues?.get(1)

        fun result(hour: Int, minute: Int): ParsedTime? {
            if (hour !in 0..23 || minute !in 0..59) return null
            return ParsedTime(to24(hour, meridiem), minute, dayOffset)
        }

        if (noonPattern.containsMatchIn(t)) return ParsedTime(12, 0, dayOffset)
        if (midnightPattern.containsMatchIn(t)) return ParsedTime(0, 0, dayOffset)

        colonPattern.find(t)?.let { m ->
            return result(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        spacedPattern.find(t)?.let { m ->
            return result(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        halfPast.find(t)?.let { m ->
            val h = wordOrDigitHour(m.groupValues[1]) ?: return null
            return result(h, 30)
        }
        quarterPast.find(t)?.let { m ->
            val h = wordOrDigitHour(m.groupValues[1]) ?: return null
            return result(h, 15)
        }
        quarterTo.find(t)?.let { m ->
            val h = wordOrDigitHour(m.groupValues[1]) ?: return null
            return result(if (h == 1) 12 else h - 1, 45)
        }
        wordTime.find(t)?.let { m ->
            val h = hourWords[m.groupValues[1]] ?: return null
            val min = minuteWords[m.groupValues[2]] ?: return null
            return result(h, min)
        }
        ampmPattern.find(t)?.let { m ->
            return result(m.groupValues[1].toInt(), 0)
        }
        atPattern.find(t)?.let { m ->
            return result(m.groupValues[1].toInt(), 0)
        }
        return null
    }

    private fun wordOrDigitHour(s: String): Int? = hourWords[s] ?: s.toIntOrNull()

    private fun to24(hour: Int, meridiem: String?): Int = when {
        meridiem == "pm" && hour < 12 -> hour + 12
        meridiem == "am" && hour == 12 -> 0
        else -> hour
    }
}
