package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.CalendarContract
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import java.time.LocalDateTime
import java.time.ZoneId
import org.json.JSONObject

internal fun additionalAssistantTools(notes: Skill, sms: Skill): List<LocalTool<*>> = listOf(
    LocalTool(
        name = "create_calendar_event",
        description = "Open a calendar draft with two explicit local ISO timestamps.",
        slots = mapOf("title" to false, "start" to false, "end" to false),
        keywords = setOf("calendar", "event", "schedule"),
        example = """Calendar event Review from 2027-01-20T10:00 to 2027-01-20T11:00 → {"intent":"create_calendar_event","title":"Review","start":"2027-01-20T10:00","end":"2027-01-20T11:00"}""",
        decode = ::calendarDraft,
        permission = ToolPermission.ASK_FIRST,
        verify = { utterance, draft -> draft.endMs > draft.beginMs &&
            listOf(draft.title, draft.start, draft.end).all { containsLiteral(utterance.raw, it) } },
        preview = { "Open the calendar draft for ${it.title}, ${it.start} to ${it.end}?" },
        handler = { ctx, _, _, draft -> openCalendar(ctx, draft) },
    ),
    LocalTool(
        name = "send_sms_draft",
        description = "Open a message draft for review in the messaging app.",
        slots = mapOf("recipient" to false, "body" to false),
        keywords = setOf("sms", "text", "message", "draft"),
        example = """Draft a text to Priya saying Running late → {"intent":"send_sms_draft","recipient":"Priya","body":"Running late"}""",
        decode = { json ->
            val recipient = json.textSlot("recipient", 80)
            val body = json.textSlot("body", 300)
            if (recipient != null && body != null) SmsDraft(recipient, body) else null
        },
        permission = ToolPermission.ASK_FIRST,
        verify = { utterance, draft -> listOf(draft.recipient, draft.body).all { containsLiteral(utterance.raw, it) } },
        preview = { "Open a draft to ${it.recipient} saying ${it.body}?" },
        handler = { ctx, utterance, _, draft ->
            sms.run(ctx, utterance, Match(1f, mapOf("name" to draft.recipient, "body" to draft.body)))
        },
    ),
    LocalTool(
        name = "add_note",
        description = "Save the user's exact note in local storage.",
        slots = mapOf("text" to false),
        keywords = setOf("note", "jot", "capture"),
        example = """Jot down Buy batteries → {"intent":"add_note","text":"Buy batteries"}""",
        decode = { it.textSlot("text", 350) },
        verify = { utterance, note -> groundedNoteText(utterance) == note },
        preview = { "Save this note? $it" },
        handler = { ctx, utterance, _, note ->
            notes.run(ctx, utterance, Match(1f, mapOf("op" to "add", "text" to note)))
        },
    ),
)

private data class SmsDraft(val recipient: String, val body: String)
private data class CalendarDraft(val title: String, val start: String, val end: String, val beginMs: Long, val endMs: Long)

private fun JSONObject.textSlot(key: String, limit: Int): String? =
    (opt(key) as? String)?.trim()?.takeIf { it.length in 1..limit && it.none(Char::isISOControl) }

private fun commandBody(raw: String): String = raw.trim().replace(requestLead, "")

private val requestLead = Regex("""^(?:(?:please|can you|could you|help me)\s+)+""", RegexOption.IGNORE_CASE)
private fun containsLiteral(request: String, value: String): Boolean =
    Regex("""(?<![\p{L}\p{N}])${Regex.escape(value)}(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
        .containsMatchIn(request)
private val noteCommand = Regex("""(?:jot\s+down|capture\s+a\s+note\s+saying)\s+(.+)""", RegexOption.IGNORE_CASE)

/** Only explicit single-note commands qualify; return the exact body, not normalized text. */
internal fun groundedNoteText(utterance: Utterance): String? {
    if (looksLikeCapture(utterance.text)) return null
    return noteCommand.matchEntire(commandBody(utterance.raw))?.groupValues?.get(1)?.trim()
        ?.takeIf { it.length in 1..350 && it.none(Char::isISOControl) }
}
private val exactTime = Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}""")

private fun calendarDraft(json: JSONObject): CalendarDraft? {
    val title = json.textSlot("title", 120) ?: return null
    val start = json.textSlot("start", 16) ?: return null
    val end = json.textSlot("end", 16) ?: return null
    val zone = ZoneId.systemDefault()
    return CalendarDraft(title, start, end, toMillis(start, zone) ?: return null, toMillis(end, zone) ?: return null)
}

private fun toMillis(value: String, zone: ZoneId): Long? {
    if (!exactTime.matches(value)) return null
    val time = runCatching { LocalDateTime.parse(value) }.getOrNull() ?: return null
    val offset = zone.rules.getValidOffsets(time).singleOrNull() ?: return null
    return time.toInstant(offset).toEpochMilli()
}

private fun openCalendar(ctx: SkillContext, draft: CalendarDraft): AssistantResponse =
    openCalendarDraft(ctx, draft.title, draft.beginMs, draft.endMs)

internal fun openCalendarDraft(ctx: SkillContext, title: String, beginMs: Long, endMs: Long): AssistantResponse {
    val intent = Intent(Intent.ACTION_INSERT)
        .setDataAndType(CalendarContract.Events.CONTENT_URI, "vnd.android.cursor.dir/event")
        .putExtra(CalendarContract.Events.TITLE, title)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMs)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        ctx.appContext.startActivity(intent)
        AssistantResponse("Opening the calendar draft for $title. Tap Save in your calendar.")
    } catch (_: ActivityNotFoundException) {
        AssistantResponse(Spoken.failed("open your calendar"))
    }
}
