package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.data.ReminderEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal const val WEEK_AHEAD = "the next seven days"

internal fun reminderAgenda(day: String, date: LocalDate, zone: ZoneId, reminders: List<ReminderEntity>): AssistantResponse {
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val week = day == WEEK_AHEAD
    val end = date.plusDays(if (week) 7 else 1).atStartOfDay(zone).toInstant().toEpochMilli()
    val clock = DateTimeFormatter.ofPattern(if (week) "EEE, MMM d, h:mm a" else "h:mm a").withZone(zone)
    val entries = reminders.filter { !it.fired && it.triggerAt >= start && it.triggerAt < end }
        .sortedBy { it.triggerAt }
        .map { "${clock.format(Instant.ofEpochMilli(it.triggerAt))} - ${it.text}" }
    val title = "Reminder agenda for $day"
    if (entries.isEmpty()) return AssistantResponse("You have no pending reminders for $day.", display = title)
    val rest = when {
        entries.size == 4 -> " One more is on screen."
        entries.size > 4 -> " The other ${entries.size - 3} are on screen."
        else -> ""
    }
    return AssistantResponse("Your reminders for $day. ${entries.take(3).joinToString(". ")}.$rest", display = title, keyPoints = entries)
}
