package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Skill
import com.example.myassistant.core.Utterance

/** Internal examples teach the model how each existing Android adapter accepts input. */
private val commandForms = mapOf(
    "activity_patterns" to "show my activity patterns",
    "alarm" to "set an alarm for 7 am",
    "briefing" to "plan my day / plan tomorrow / daily briefing / daily briefing with weather",
    "calculator" to "calculate 18 times 4",
    "call" to "call NAME",
    "capability" to "find contact NAME / what permissions do you have",
    "capture" to "note TEXT and remind me to TASK at TIME",
    "clipboard_summarize" to "summarize clipboard",
    "create_calendar_event" to "what is on my calendar today / what is on my calendar tomorrow / add TITLE to my calendar at TIME",
    "device" to "open APP / turn on flashlight / turn off flashlight / mute media volume / unmute / volume up / volume down",
    "ir_remote" to "open ir remote / turn off the tv / mute tv / tv volume up / turn on ac / fan speed up / sweep tv",
    "list" to "what do I still need to buy / check off ITEM on my shopping list / add ITEM to my LIST list / read my LIST list / remove ITEM from my LIST list / clear my LIST list",
    "media" to "play SONG / pause music / next track / previous track",
    "memory" to "remember that FACT / what do you remember about me",
    "navigate" to "navigate to PLACE / drive home / drive to PLACE",
    "note" to "note TEXT / read my notes",
    "notifications" to "read my notifications",
    "personal_search" to "search my notes for TOPIC",
    "reminder" to "remind me to TASK at TIME",
    "reminder_status" to "show my reminders / show my reminders for today / what reminders do I have tomorrow",
    "routine" to "focus mode for DURATION / start my commute / commute home / driving mode / movie mode / start my day / good night / create routine NAME to STEP and STEP / run routine NAME / list my routines / save my home address as ADDRESS",
    "sms" to "text NAME saying BODY",
    "time_date" to "what time is it / what is today's date",
    "timer" to "set a timer for DURATION",
    "undo" to "undo my last action",
    "unit_convert" to "convert AMOUNT UNIT to UNIT",
    "weather" to "weather in CITY",
    "web" to "search for QUERY",
    "whatsapp" to "send WhatsApp message to NAME saying BODY",
    "whatsapp_reply" to "reply to NAME on WhatsApp saying BODY",
    "write_assist" to "rewrite this politely TEXT / draft a message saying TEXT / clean up my last note",
)

private val dailyDriverKeywords = setOf(
    "drive", "driving", "car", "commute", "home", "work", "office", "directions", "map", "maps",
    "morning", "evening", "night", "day", "schedule", "calendar", "meeting", "agenda", "time",
    "date", "groceries", "shopping", "buy", "list", "call", "dial", "message", "text", "whatsapp",
    "play", "music", "song", "pause", "skip", "next", "weather", "volume", "mute", "flashlight",
    "battery", "alarm", "wake", "reminder", "reminders", "remember", "notifications", "eta",
    "tv", "television", "ac", "fan", "projector", "remote", "ir", "infrared", "flipper", "channel",
    "pending", "item", "items", "task", "tasks", "todo", "due", "overdue", "upcoming", "review",
    "check", "anything", "left", "saved", "status",
)

internal fun phoneSkillDelegation(skills: List<Skill>): LocalTool<Pair<Skill, String>> {
    val available = skills.filter { it.id in commandForms }.associateBy { it.id }
    val forms = available.keys.joinToString("\n") { "$it: ${commandForms.getValue(it)}" }
    return LocalTool(
        name = "phone_skill",
        description = "Interpret the user's meaning. Pick a skill and translate natural phrasing (including indirect queries about pending items, reviews, or schedule) into one command it accepts. Preserve names, quantities and message text. Never invent details. Available forms:\n$forms",
        slots = mapOf("skill" to false, "command" to false),
        keywords = dailyDriverKeywords,
        example = """Any pending items? → {"intent":"phone_skill","skill":"reminder_status","command":"show my reminders"}""",
        decode = { json ->
            val command = json.getString("command").trim()
            val skill = available[json.getString("skill")]
            if (skill != null && command.length in 1..400 && command.none(Char::isISOControl)) skill to command else null
        },
        verify = { _, (skill, command) -> skill.match(Utterance(command)) != null },
        handler = { ctx, _, _, (skill, command) ->
            val input = Utterance(command)
            val match = skill.match(input)
            if (match == null) null else {
                val autoSafe = skill.id in setOf(
                    "time_date", "reminder_status", "activity_patterns", "notifications",
                    "personal_search", "calculator", "unit_convert", "ir_remote",
                    "media", "device", "note", "timer", "alarm",
                ) ||
                    (skill.id == "create_calendar_event" && match.slots.containsKey("agenda")) ||
                    (skill.id == "briefing" && match.slots["weather"] != "true") ||
                    (skill.id == "list" && match.slots["op"] in setOf("read", "remaining"))
                if (autoSafe) skill.run(ctx, input, match)
                else AssistantResponse("Did you mean: $command?", pending = Confirm(onYes = { skill.run(ctx, input, match) }))
            }
        },
    )
}
