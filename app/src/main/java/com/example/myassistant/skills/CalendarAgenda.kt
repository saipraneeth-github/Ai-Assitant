package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class AgendaEntry(
    val start: Long,
    val end: Long,
    val title: String,
    val allDay: Boolean,
    val busy: Boolean,
)

/** Android stores all-day dates at UTC midnight. Timed meetings follow the local calendar. */
internal class AgendaRange(date: LocalDate, private val zone: ZoneId) {
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val utcStart = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val utcEnd = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun includes(event: AgendaEntry): Boolean {
        val from = if (event.allDay) utcStart else start
        val limit = if (event.allDay) utcEnd else end
        return event.start in from until limit || (event.start < from && event.end > from)
    }

    fun describe(day: String, events: List<AgendaEntry>): AssistantResponse {
        val clock = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()).withZone(zone)
        var busyUntil = Long.MIN_VALUE
        var conflict = false
        val lines = events.filter(::includes)
            .sortedWith(compareByDescending<AgendaEntry> { it.allDay }.thenBy { it.start })
            .map { event ->
                val time = when {
                    event.allDay -> "All day"
                    event.start < start -> "From the previous day"
                    else -> clock.format(Instant.ofEpochMilli(event.start))
                }
                val timed = event.busy && !event.allDay && event.end > event.start
                val overlaps = timed && event.start < busyUntil
                if (timed) busyUntil = maxOf(busyUntil, event.end)
                if (overlaps) conflict = true
                "$time - ${event.title}" + if (overlaps) " (overlap)" else ""
            }
        if (lines.isEmpty()) return AssistantResponse("Your visible calendars have no events for $day.")
        val alert = if (conflict) " Some timed events overlap." else ""
        return AssistantResponse(
            "On your calendar for $day.$alert ${lines.take(3).joinToString(". ")}.",
            display = "Calendar for $day.$alert",
            keyPoints = lines.take(20),
        )
    }
}
