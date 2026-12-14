package com.example.myassistant.nlu

import java.time.DateTimeException
import java.time.LocalDate
import java.time.Month
import java.util.Locale

/** Recognize only complete weekday questions; a date mentioned in another task is not a match. */
internal object CalendarWeekdayQuery {
    sealed interface Result {
        data class Date(val value: LocalDate) : Result
        data object InvalidDate : Result
        data object AmbiguousDate : Result
    }

    private val months = buildMap {
        for (month in Month.entries) {
            val name = month.name.lowercase(Locale.ROOT)
            put(name, month.value)
            put(name.take(3), month.value)
        }
        put("sept", Month.SEPTEMBER.value)
    }
    private val month = "(?:${months.keys.joinToString("|")})"
    private const val day = "[0-9]{1,2}(?:st|nd|rd|th)?"
    private const val year = "[0-9]{4}"
    private val monthFirst = Regex("""($month) ($day) ($year)""")
    private val dayFirst = Regex("""(?:the )?($day)(?: of)? ($month) ($year)""")
    private val yearFirst = Regex("""($year) ($month) ($day)""")
    private val iso = Regex("""($year)-([0-9]{2})-([0-9]{2})""")
    private val numeric = Regex("""([0-9]{1,2})([/-])([0-9]{1,2})\2($year)""")
    private val date = "(?<date>(?:$year $month $day|$month $day $year|(?:the )?$day(?: of)? $month $year|" +
        "$year-[0-9]{2}-[0-9]{2}|[0-9]{1,2}(?:/[0-9]{1,2}/|-[0-9]{1,2}-)$year))"
    private const val weekday = "(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)"
    private const val dayQuestion = "(?:what|which) (?:calendar day|weekday|day(?: of the week)?)"
    private const val shortQuestion = "what(?:'s| is| was) the (?:day(?: of the week)?|weekday)"
    private val questions = listOf(
        Regex("""$dayQuestion (?:is|was|will be) (?:on )?$date"""),
        Regex("""$dayQuestion (?:did|does|will) $date (?:fall on|land on|be)"""),
        Regex("""$shortQuestion (?:on|for|of) $date"""),
        Regex("""(?:on |in )?$date (?:$shortQuestion|$dayQuestion (?:was|is|will be) it)"""),
        Regex("""(?:was|is) $date (?:a )?$weekday"""),
        Regex("""will $date be (?:a )?$weekday"""),
        Regex("""(?:did|does|will) $date (?:fall|land) on (?:a )?$weekday"""),
        Regex("""(?:on )?$date (?:was|is) (?:a )?$weekday (?:right|correct)"""),
        Regex("""(?:on )?$date you said (?:the day|it) was (?:a )?$weekday but it was (?:a )?$weekday(?: (?:right|correct))?"""),
    )

    fun match(raw: String): Result? {
        val text = raw.lowercase(Locale.ROOT).replace('’', '\'')
            .replace(Regex("[,.]"), " ")
            .replace(Regex("""\s+"""), " ")
            .trim().trimEnd('?', '!').trimEnd()
        val value = questions.firstNotNullOfOrNull { it.matchEntire(text)?.groups?.get("date")?.value }
            ?: return null
        return parse(value)
    }

    private fun parse(value: String): Result {
        monthFirst.matchEntire(value)?.destructured?.let { (m, d, y) ->
            return makeDate(y.toInt(), months.getValue(m), dayNumber(d))
        }
        dayFirst.matchEntire(value)?.destructured?.let { (d, m, y) ->
            return makeDate(y.toInt(), months.getValue(m), dayNumber(d))
        }
        yearFirst.matchEntire(value)?.destructured?.let { (y, m, d) ->
            return makeDate(y.toInt(), months.getValue(m), dayNumber(d))
        }
        iso.matchEntire(value)?.destructured?.let { (y, m, d) ->
            return makeDate(y.toInt(), m.toInt(), d.toInt())
        }
        numeric.matchEntire(value)?.destructured?.let { (first, _, second, year) ->
            val a = first.toInt()
            val b = second.toInt()
            val y = year.toInt()
            val monthDay = makeDate(y, a, b)
            val dayMonth = makeDate(y, b, a)
            return when {
                monthDay is Result.Date && dayMonth is Result.Date && monthDay != dayMonth -> Result.AmbiguousDate
                monthDay is Result.Date -> monthDay
                else -> dayMonth
            }
        }
        return Result.InvalidDate
    }

    private fun dayNumber(value: String) = value.takeWhile { it in '0'..'9' }.toInt()

    private fun makeDate(year: Int, month: Int, day: Int): Result =
        if (year == 0) Result.InvalidDate else try {
            Result.Date(LocalDate.of(year, month, day))
        } catch (_: DateTimeException) {
            Result.InvalidDate
        }
}
