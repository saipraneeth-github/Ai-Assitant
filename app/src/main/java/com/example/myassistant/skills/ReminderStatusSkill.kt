package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ReminderDao
import com.example.myassistant.nlu.TimeParser
import com.example.myassistant.nlu.ReminderParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal class ReminderStatusSkill(private val reminders: ReminderDao) : Skill {
    override val id = "reminder_status"

    override fun match(utterance: Utterance): Match? =
        if (isStatusQuestion(utterance.text)) Match(1f) else null

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val query = utterance.text
        val zone = ZoneId.systemDefault()
        val day = if ("tomorrow" in query) "tomorrow" else "today"
        val date = LocalDate.now(zone).plusDays(if (day == "tomorrow") 1 else 0)
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val time = TimeParser.parse(query)
        val anyPeriod = !meridiem.containsMatchIn(query) && (time?.hour ?: -1) in 1..12
        val rows = reminders.between(start, end).filter { row ->
            val clock = Instant.ofEpochMilli(row.triggerAt).atZone(zone)
            time == null || (clock.minute == time.minute &&
                (clock.hour == time.hour || (anyPeriod && clock.hour % 12 == time.hour % 12)))
        }
        if (rows.isEmpty()) {
            return AssistantResponse(
                if ("alarm" in query) "I found no matching Nova reminder for $day. You can check system alarms in Clock."
                else "I found no matching saved reminders for $day.",
            )
        }
        val clock = DateTimeFormatter.ofPattern("h:mm a").withZone(zone)
        val now = System.currentTimeMillis()
        val lines = rows.take(8).map { row ->
            val whenText = clock.format(Instant.ofEpochMilli(row.triggerAt))
            if (ReminderParser.missingTask(row.text)) return@map "$whenText — Missing task. Ask me again with the task and time."
            val status = when {
                row.fired -> "received by Nova"
                row.triggerAt <= now -> "overdue"
                else -> "scheduled"
            }
            "$whenText — ${row.text} — $status"
        }
        return AssistantResponse(
            "Your saved reminders for $day. ${lines.take(3).joinToString(". ")}.",
            display = "Saved reminders for $day",
            keyPoints = lines,
        )
    }

    companion object {
        private val queryLead = Regex("""^(?:why|did|was|were|have|has|what|which|when|show|list)\b|^i (?:told|asked) you\b""")
        private val reminderWords = Regex("""\b(?:remind|reminder|reminders|alarm|alarms)\b""")
        private val meridiem = Regex("""\b(?:am|pm|morning|afternoon|evening|night)\b""")

        internal fun isStatusQuestion(text: String): Boolean =
            queryLead.containsMatchIn(text) && reminderWords.containsMatchIn(text) &&
                !text.startsWith("what is a ")
    }
}
