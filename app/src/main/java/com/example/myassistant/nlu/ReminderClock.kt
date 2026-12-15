package com.example.myassistant.nlu

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

internal data class ReminderClock(
    val hour: Int,
    val minute: Int,
    val period: String?,
    val day: String?,
) {
    val needsPeriod: Boolean get() = hour in 1..12 && period == null

    /** Infer only when one interpretation is still possible today. A future date requires a period. */
    fun resolveForToday(nowMillis: Long): ReminderClock {
        if (!needsPeriod || (day != null && day != "today")) return this
        val candidates = listOf("am", "pm").map { copy(period = it, day = "today") }
        return candidates.singleOrNull { it.triggerAt(nowMillis) != null } ?: this
    }

    fun triggerAt(nowMillis: Long): Long? {
        if (needsPeriod) return null
        val hour24 = when (period) {
            "am" -> hour % 12
            "pm" -> hour % 12 + 12
            else -> hour
        }
        val now = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault())
        val today = now.toLocalDate()
        val date = when (day) {
            null, "today" -> today
            "tomorrow" -> today.plusDays(1)
            else -> today.with(TemporalAdjusters.nextOrSame(weekdays[day] ?: return null))
        }
        var target = date.atTime(hour24, minute).atZone(now.zone)
        if (!target.isAfter(now)) {
            target = when (day) {
                null -> target.plusDays(1)
                in weekdays -> target.plusWeeks(1)
                else -> return null
            }
        }
        return target.takeIf { it.isAfter(now) }?.toInstant()?.toEpochMilli()
    }

    companion object {
        private val words = listOf("one", "two", "three", "four", "five", "six", "seven", "eight",
            "nine", "ten", "eleven", "twelve")
        private val spacedPeriod = Regex("""\b([ap])\s*\.?\s*m\b\.?""", RegexOption.IGNORE_CASE)
        private val dayPartMorning = Regex("""\b(?:in the morning|early morning|morning)\b""", RegexOption.IGNORE_CASE)
        private val dayPartEvening = Regex("""\b(?:in the afternoon|in the evening|at night|afternoon|evening|tonight|night)\b""", RegexOption.IGNORE_CASE)
        private val weekdays = DayOfWeek.values().associateBy { it.name.lowercase() }
        private val dayName = "today|tomorrow|" + weekdays.keys.joinToString("|")
        private val dayAtStart = Regex("""^(?:on )?($dayName) """)
        private val dayAtEnd = Regex(""" (?:on )?($dayName)$""")
        private val hourToken = """\d{1,2}|""" + words.joinToString("|")
        private val minutes = listOf("zero") + words + listOf(
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
        )
        private val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50)
        private val clock = Regex(
            """($hourToken)(?:(?:[: ](\d{2}))| o['’]?clock| ((?!am\b|pm\b)[a-z]+(?:[ -](?!am\b|pm\b)[a-z]+)?))? ?(am|pm)?""",
        )
        private val fraction = Regex("""(half past|quarter past|quarter to) ($hourToken|noon|midnight) ?(am|pm)?""")
        private val trailingTime = Regex("""^remind me to (.+?) ((?:(?:on )?(?:$dayName) )?at .+)$""")
        private val leadingTime = Regex("""^remind me (.+?) to (.+)$""")
        private val implicitTime = Regex("""^remind me to (.+?) ((?:(?:on )?(?:$dayName) )?(?:$hourToken|noon|midnight|half past|quarter (?:to|past))\b.*)$""")
        val dayToken = Regex("""\b(?:$dayName)\b""")

        fun normalizePeriod(text: String): String {
            var s = spacedPeriod.replace(text.trim().lowercase()) { "${it.groupValues[1].lowercase()}m" }
            s = s.replace(dayPartMorning, "am")
            s = s.replace(dayPartEvening, "pm")
            return s.replace(Regex("""\s+"""), " ").trim()
        }

        /** Only accept a complete period reply, never salvage "pm" from e.g. "not 7 pm". */
        fun extractPeriod(text: String): String? =
            normalizePeriod(text).removeSuffix(" please").takeIf { it == "am" || it == "pm" }

        private fun spokenMinute(text: String): Int? {
            minutes.indexOf(text).takeIf { it >= 0 }?.let { return it }
            val parts = text.split(' ', '-')
            val tensValue = tens[parts.first()] ?: return null
            if (parts.size == 1) return tensValue
            val units = minutes.indexOf(parts.last()).takeIf { it in 1..9 } ?: return null
            return tensValue + units
        }

        fun parse(text: String): ReminderClock? {
            val normalized = normalizePeriod(text)
            val before = dayAtStart.find(normalized)
            val after = dayAtEnd.find(normalized)
            if (before != null && after != null) return null
            val day = (before ?: after)?.groupValues?.get(1)
            val time = normalized.removePrefix(before?.value.orEmpty()).removeSuffix(after?.value.orEmpty())
                .removePrefix("at ")
            if (time == "noon") return ReminderClock(12, 0, "pm", day)
            if (time == "midnight") return ReminderClock(0, 0, null, day)
            fraction.matchEntire(time)?.let {
                val (part, token, period) = it.destructured
                val anchor = parse(token + " " + period) ?: return null
                val minute = if (part == "half past") 30 else if (part == "quarter past") 15 else 45
                if (part != "quarter to") return anchor.copy(minute = minute, day = day)
                val hour = if (anchor.hour == 1) 12 else (anchor.hour + 23) % 24
                val prior = if (anchor.hour != 12) anchor.period else when (anchor.period) {
                    "am" -> "pm"
                    "pm" -> "am"
                    else -> null
                }
                return ReminderClock(hour, minute, prior, day)
            }
            val (number, digits, spoken, period) = clock.matchEntire(time)?.destructured ?: return null
            val hour = number.toIntOrNull() ?: (words.indexOf(number) + 1)
            val minute = if (spoken.isEmpty()) digits.toIntOrNull() ?: 0 else spokenMinute(spoken) ?: return null
            if (hour !in 0..23 || minute !in 0..59 || (period.isNotEmpty() && hour !in 1..12)) return null
            return ReminderClock(hour, minute, period.ifEmpty { null }, day)
        }

        data class RequestParts(val task: String, val time: String, val clock: ReminderClock)

        /** Keep the literal time span for the same slot-grounding and policy checks as model output. */
        fun requestParts(text: String): RequestParts? {
            val leading = if (text.startsWith("remind me to ")) null else leadingTime.matchEntire(text)
            val trailing = trailingTime.matchEntire(text)
            val implicit = if (leading == null && trailing == null) implicitTime.matchEntire(text) else null
            val parts = (leading ?: trailing ?: implicit)?.groupValues ?: return null
            val task = parts[if (leading != null) 2 else 1]
            val time = parts[if (leading != null) 1 else 2]
            val parsed = parse(time) ?: return null
            if (implicit != null && time.matches(Regex("""($hourToken)"""))) return null
            if (dayToken.containsMatchIn(task) || ReminderParser.unsupportedSchedule(text)) return null
            return RequestParts(task, time, parsed)
        }

        fun requestClock(text: String): Pair<String, ReminderClock>? =
            requestParts(text)?.let { it.task to it.clock }

        fun ambiguousRequest(text: String): Pair<String, ReminderClock>? =
            requestClock(text)?.takeIf { it.second.needsPeriod }
    }
}
