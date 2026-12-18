package com.example.myassistant.skills

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import androidx.core.content.ContextCompat
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.YesNo
import com.example.myassistant.nlu.ReminderClock
import com.example.myassistant.nlu.ReminderParser
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class CalendarSkill(
    private val interceptEvent: ((String, Long, Int) -> AssistantResponse)? = null,
    private val now: () -> Long = System::currentTimeMillis,
) : Skill {
    override val id = "create_calendar_event"

    private data class Calendar(val id: Long, val label: String, val primary: Boolean)
    private data class Event(val title: String, val start: Long, val minutes: Int) {
        val end: Long get() = start + minutes * 60_000L
    }

    override fun match(utterance: Utterance): Match? {
        val text = polite.replaceFirst(utterance.text, "")
        agendaQuery.matchEntire(text)?.let {
            return Match(1f, mapOf("agenda" to it.groupValues[1].ifBlank { "today" }))
        }
        val payload = prefix.matchEntire(text)?.groupValues?.get(1)
            ?: aroundCalendar.matchEntire(text)?.let { "${it.groupValues[1]} ${it.groupValues[2]}".trim() }
            ?: return null
        return Match(1f, mapOf("payload" to payload))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        match.slots["agenda"]?.let { return readAgenda(ctx, it) }
        val payload = match.slots.getValue("payload")
        if (payload.isBlank()) {
            return AssistantResponse("What should I add to your calendar?", pending = object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse =
                    if (YesNo.isNo(reply.text)) AssistantResponse(Spoken.CANCELLED)
                    else parseEvent(ctx, reply.text, reply.raw)
            })
        }
        return parseEvent(ctx, payload, utterance.raw)
    }

    private suspend fun readAgenda(ctx: SkillContext, day: String): AssistantResponse {
        val context = ctx.appContext
        fun mustUnlock() = try { NotificationSkill.isLocked(context) } catch (_: SecurityException) { true }
        val unlock = AssistantResponse("Unlock your phone to read the calendar.")
        if (mustUnlock()) return unlock
        if (!hasPermission(context, Manifest.permission.READ_CALENDAR)) {
            return AssistantResponse(
                "Allow Calendar access so I can read your calendar for $day.",
                needsPermission = Manifest.permission.READ_CALENDAR,
                afterPermissionGranted = { readAgenda(ctx, day) },
            )
        }
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(now()).atZone(zone).toLocalDate().plusDays(if (day == "tomorrow") 1 else 0)
        val range = AgendaRange(date, zone)
        val entries = withContext<List<AgendaEntry>?>(Dispatchers.IO) {
            try {
                Instances.query(
                    context.contentResolver,
                    arrayOf(Instances.BEGIN, Instances.END, Events.TITLE, Events.ALL_DAY, Events.AVAILABILITY, Events.STATUS),
                    minOf(range.start, range.utcStart), maxOf(range.end, range.utcEnd),
                )?.use { cursor ->
                    buildList<AgendaEntry> {
                        while (cursor.moveToNext()) {
                            if (cursor.getInt(5) == Events.STATUS_CANCELED) continue
                            add(AgendaEntry(
                                cursor.getLong(0), cursor.getLong(1),
                                cursor.getString(2).orEmpty().ifBlank { "Untitled event" },
                                allDay = cursor.getInt(3) == 1,
                                busy = cursor.getInt(4) != Events.AVAILABILITY_FREE,
                            ))
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                null
            }
        } ?: return AssistantResponse("I couldn’t read the Android calendar right now.")
        if (mustUnlock()) return unlock
        return range.describe(day, entries)
    }

    private suspend fun parseEvent(ctx: SkillContext, payload: String, raw: String): AssistantResponse {
        val duration = durationSuffix.find(payload)
        val minutes = duration?.let {
            ReminderParser.relativeSeconds(it.groupValues[1])?.takeIf { seconds -> seconds % 60 == 0 }?.div(60)
        }
        if (duration != null && (minutes == null || minutes !in 1..1440)) {
            return AssistantResponse("Try a calendar event lasting between one minute and one day.")
        }
        val eventText = duration?.let { payload.substring(0, it.range.first) } ?: payload
        val command = "remind me to $eventText"
        val ambiguous = ReminderClock.ambiguousRequest(command)
        if (ambiguous != null) {
            return clarifyReminderPeriod(ambiguous.second, now) { start ->
                chooseCalendar(ctx, Event(originalTitle(raw, ambiguous.first), start, minutes ?: 60))
            }
        }
        val parsed = ReminderParser.parse(command, now())
        if (parsed != null) {
            return chooseCalendar(ctx, Event(originalTitle(raw, parsed.text), parsed.triggerAtEpochMs, minutes ?: 60))
        }
        val title = originalTitle(raw, eventText)
        return askReminderTime("What day and time should I put $title on your calendar?", now) { start ->
            chooseCalendar(ctx, Event(title, start, minutes ?: 60))
        }
    }

    private suspend fun chooseCalendar(ctx: SkillContext, event: Event): AssistantResponse {
        interceptEvent?.let { return it(event.title, event.start, event.minutes) }
        val context = ctx.appContext
        if (!hasPermission(context, Manifest.permission.READ_CALENDAR)) {
            return AssistantResponse(
                "Allow Calendar access so I can find where to add this event.",
                needsPermission = Manifest.permission.READ_CALENDAR,
                afterPermissionGranted = { chooseCalendar(ctx, event) },
            )
        }
        val calendars = withContext(Dispatchers.IO) {
            try {
                val columns = arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.IS_PRIMARY)
                buildList {
                    context.contentResolver.query(
                        Calendars.CONTENT_URI, columns,
                        "${Calendars.VISIBLE} = 1 AND ${Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                        arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                        Calendars.CALENDAR_DISPLAY_NAME,
                    )?.use { cursor ->
                        while (cursor.moveToNext()) {
                            add(Calendar(cursor.getLong(0), cursor.getString(1)?.takeIf(String::isNotBlank)
                                ?: "Calendar", cursor.getInt(2) == 1))
                        }
                    }
                }
            } catch (_: SecurityException) {
                emptyList()
            } catch (_: IllegalArgumentException) {
                emptyList()
            }
        }
        val chosen = calendars.singleOrNull() ?: calendars.filter { it.primary }.singleOrNull()
        if (chosen != null) return confirm(ctx, event, chosen)
        if (calendars.isEmpty()) {
            return AssistantResponse("I couldn’t find a writable calendar. Open a draft for ${event.title}?", pending = Confirm(
                onYes = { openCalendarDraft(ctx, event.title, event.start, event.end) },
            ))
        }
        return calendarOptions(ctx, event, calendars)
    }

    private fun calendarOptions(ctx: SkillContext, event: Event, calendars: List<Calendar>): AssistantResponse {
        val options = calendars.mapIndexed { index, calendar -> "${index + 1}. ${calendar.label}" }.joinToString("\n")
        return AssistantResponse(
            "Which calendar should I use? $options",
            pending = object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse {
                    if (YesNo.isNo(reply.text)) return AssistantResponse(Spoken.CANCELLED)
                    val number = reply.text.removePrefix("option ").toIntOrNull()
                    val calendar = number?.let { calendars.getOrNull(it - 1) }
                        ?: calendars.singleOrNull { reply.text == it.label.lowercase() }
                    return if (calendar == null) calendarOptions(ctx, event, calendars) else confirm(ctx, event, calendar)
                }
            },
        )
    }

    private fun confirm(ctx: SkillContext, event: Event, calendar: Calendar): AssistantResponse {
        val start = Instant.ofEpochMilli(event.start).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a", Locale.getDefault()))
        return AssistantResponse(
            "Add ${event.title} on $start for ${formatDuration(event.minutes * 60)} to ${calendar.label}?",
            pending = Confirm(onYes = { save(ctx, event, calendar) }),
        )
    }

    private suspend fun save(ctx: SkillContext, event: Event, calendar: Calendar): AssistantResponse {
        val context = ctx.appContext
        if (!hasPermission(context, Manifest.permission.WRITE_CALENDAR)) {
            return AssistantResponse(
                "Allow ${context.getString(com.example.myassistant.R.string.app_name)} to save the confirmed calendar event.",
                needsPermission = Manifest.permission.WRITE_CALENDAR,
                afterPermissionGranted = { save(ctx, event, calendar) },
            )
        }
        val saved = withContext(Dispatchers.IO) {
            try {
                val values = ContentValues().apply {
                    put(Events.CALENDAR_ID, calendar.id)
                    put(Events.TITLE, event.title)
                    put(Events.DTSTART, event.start)
                    put(Events.DTEND, event.end)
                    put(Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
                }
                context.contentResolver.insert(Events.CONTENT_URI, values) != null
            } catch (e: CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                false
            }
        }
        return if (saved) AssistantResponse("Added ${event.title} to ${calendar.label}.")
        else AssistantResponse("I couldn’t save that event. Check that the calendar is enabled and writable.")
    }

    private fun originalTitle(raw: String, normalized: String): String {
        val index = raw.indexOf(normalized, ignoreCase = true)
        return if (index >= 0) raw.substring(index, index + normalized.length).take(120) else normalized.take(120)
    }

    private fun hasPermission(context: Context, name: String): Boolean =
        ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED

    private companion object {
        val polite = Regex("""^(?:(?:please|could you|can you|would you) )+""")
        val prefix = Regex("""^(?:add to (?:my |the )?calend[ae]r|create (?:a )?calendar event|add (?:a )?(?:calendar event|event to (?:my |the )?calend[ae]r))(?: (.+))?$""")
        val aroundCalendar = Regex("""^add (.+?) (?:to|on) (?:my |the )?calend[ae]r(?: (.+))?$""")
        val agendaQuery = Regex(
            """^(?:what(?:['’]s| is) on|what do i have on|show|read|check|list(?: events on)?) (?:my |the )?calend[ae]r(?: (today|tomorrow))?$""",
        )
        val durationSuffix = Regex("""\s+for ((?:(?!\s+for\s+).)+(?:minutes?|mins?|hours?|hrs?|seconds?|secs?))$""")
    }
}
