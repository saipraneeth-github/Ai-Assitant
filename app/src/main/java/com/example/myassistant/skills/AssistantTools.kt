package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.CalendarContract
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import java.time.LocalDateTime
import java.time.ZoneId
import org.json.JSONObject

internal fun additionalAssistantTools(notes: Skill, sms: Skill, web: Skill): List<LocalTool<*>> = listOf(
    LocalTool(
        name = "create_calendar_event",
        description = "Open a calendar draft with two explicit local ISO timestamps.",
        slots = mapOf("title" to false, "start" to false, "end" to false),
        keywords = setOf("calendar", "event", "schedule"),
        example = """Calendar event Review from 2027-01-20T10:00 to 2027-01-20T11:00 → {"intent":"create_calendar_event","title":"Review","start":"2027-01-20T10:00","end":"2027-01-20T11:00"}""",
        decode = ::calendarDraft,
        permission = ToolPermission.ASK_FIRST,
        verify = { utterance, draft -> draft.endMs > draft.beginMs &&
            calendarCommand.matchEntire(utterance.raw.trim())?.groupValues?.drop(1) ==
            listOf(draft.title, draft.start, draft.end) },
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
        verify = { utterance, draft -> smsCommand.matchEntire(utterance.raw.trim())?.groupValues?.drop(1) ==
            listOf(draft.recipient, draft.body) },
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
        verify = { utterance, note -> noteCommand.matchEntire(utterance.raw.trim())?.groupValues?.get(1) == note },
        handler = { ctx, utterance, _, note ->
            notes.run(ctx, utterance, Match(1f, mapOf("op" to "add", "text" to note)))
        },
    ),
    LocalTool(
        name = "web_search",
        description = "Search the web after the user confirms sharing the query.",
        slots = mapOf("query" to false),
        keywords = setOf("web", "search", "look", "online"),
        example = """Find online Hyderabad metro timings → {"intent":"web_search","query":"Hyderabad metro timings"}""",
        decode = { it.textSlot("query", 240) },
        permission = ToolPermission.ASK_FIRST,
        verify = { utterance, query -> webCommand.matchEntire(utterance.raw.trim())?.groupValues?.get(1) == query },
        preview = { "Share this query with the web search provider? $it" },
        handler = { ctx, utterance, _, query ->
            web.run(ctx, utterance, Match(1f, mapOf("query" to query)))
        },
    ),
)

private data class SmsDraft(val recipient: String, val body: String)
private data class CalendarDraft(val title: String, val start: String, val end: String, val beginMs: Long, val endMs: Long)

private fun JSONObject.textSlot(key: String, limit: Int): String? =
    (opt(key) as? String)?.trim()?.takeIf { it.length in 1..limit && it.none(Char::isISOControl) }

private val calendarCommand = Regex("""(?:create |add )?(?:a )?calendar event (.+?) from (\S+) to (\S+)""", RegexOption.IGNORE_CASE)
private val smsCommand = Regex("""draft (?:an? )?(?:sms|text|message) to (.+?) (?:saying|that says) (.+)""", RegexOption.IGNORE_CASE)
private val noteCommand = Regex("""(?:jot down|capture a note saying) (.+)""", RegexOption.IGNORE_CASE)
private val webCommand = Regex("""(?:find online|look up|search the web for|search online for) (.+)""", RegexOption.IGNORE_CASE)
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

private fun openCalendar(ctx: SkillContext, draft: CalendarDraft): AssistantResponse {
    val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.Events.TITLE, draft.title)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, draft.beginMs)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, draft.endMs)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        ctx.appContext.startActivity(intent)
        AssistantResponse("Opening the calendar draft for ${draft.title}.")
    } catch (_: ActivityNotFoundException) {
        AssistantResponse(Spoken.failed("open your calendar"))
    }
}
