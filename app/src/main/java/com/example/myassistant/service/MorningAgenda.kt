package com.example.myassistant.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import com.example.myassistant.data.ReminderEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal object MorningAgenda {
    private val important = Regex("""\b(urgent|important|deadline|critical|must)\b""", RegexOption.IGNORE_CASE)
    fun focus(items: List<ReminderEntity>, now: Long, end: Long): ReminderEntity? =
        items.filter { !it.fired && it.triggerAt in now until end }
            .minWithOrNull(compareByDescending<ReminderEntity> { important.containsMatchIn(it.text) }.thenBy { it.triggerAt })

    fun nextMeeting(context: Context, now: Long, end: Long): Long? {
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            Instances.query(context.contentResolver,
                arrayOf(Instances.BEGIN, Events.ALL_DAY, Events.STATUS, Events.AVAILABILITY), now, end
            )?.use { rows ->
                var next = end
                while (rows.moveToNext()) {
                    val start = rows.getLong(0)
                    if (start in now until next && rows.getInt(1) == 0 && rows.getInt(2) != Events.STATUS_CANCELED &&
                        rows.getInt(3) != Events.AVAILABILITY_FREE) next = start
                }
                next.takeIf { it < end }
            }
        } catch (_: RuntimeException) { null }
    }

    fun compose(reminders: List<ReminderEntity>, notes: Int, meeting: Long?, now: Long, end: Long, zone: ZoneId): String? {
        val clock = DateTimeFormatter.ofPattern("h:mm a").withZone(zone)
        val lines = mutableListOf<String>()
        meeting?.let { lines.add("Next calendar event at " + clock.format(Instant.ofEpochMilli(it)) + ".") }
        focus(reminders, now, end)?.let {
            val label = if (important.containsMatchIn(it.text)) "Priority reminder" else "Next reminder"
            lines.add("$label at " + clock.format(Instant.ofEpochMilli(it.triggerAt)) + ".")
        }
        if (reminders.isNotEmpty()) lines.add("Pending reminders: " + reminders.size + ".")
        if (notes > 0) lines.add("Saved notes: $notes.")
        return lines.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }
}
