package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ReminderDao
import com.example.myassistant.data.ReminderEntity
import com.example.myassistant.nlu.ReminderParser
import com.example.myassistant.nlu.TimeParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal class ReminderStatusSkill(
    private val reminders: ReminderDao,
    private val cancelReminder: (Long) -> Unit = {},
) : Skill {
    override val id = "reminder_status"

    override fun match(utterance: Utterance): Match? = when {
        isDeleteRequest(utterance.text) -> Match(1f, mapOf("action" to "delete"))
        isStatusQuestion(utterance.text) -> Match(1f, mapOf("action" to "status"))
        else -> null
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (match.slots["action"] == "delete") {
            return handleDelete(utterance.text)
        }
        val query = utterance.text
        val zone = ZoneId.systemDefault()
        val time = TimeParser.parse(query)
        val anyPeriod = !meridiem.containsMatchIn(query) && (time?.hour ?: -1) in 1..12
        val explicitDay = "today" in query || "tomorrow" in query
        val day = if ("tomorrow" in query) "tomorrow" else "today"

        val baseRows = if (explicitDay) {
            val date = LocalDate.now(zone).plusDays(if (day == "tomorrow") 1 else 0)
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            reminders.between(start, end)
        } else {
            val pending = reminders.pending()
            if (pending.isNotEmpty()) pending
            else {
                val date = LocalDate.now(zone)
                val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
                val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                reminders.between(start, end)
            }
        }
        val rows = baseRows.filter { row ->
            val clock = Instant.ofEpochMilli(row.triggerAt).atZone(zone)
            time == null || (clock.minute == time.minute &&
                (clock.hour == time.hour || (anyPeriod && clock.hour % 12 == time.hour % 12)))
        }
        if (rows.isEmpty()) {
            return AssistantResponse(
                when {
                    "alarm" in query -> "I found no matching reminder for $day. You can check system alarms in Clock."
                    explicitDay -> "I found no matching saved reminders for $day."
                    else -> "You have no pending reminders."
                },
            )
        }
        val todayDate = LocalDate.now(zone)
        val sameDayFmt = DateTimeFormatter.ofPattern("h:mm a").withZone(zone)
        val dateTimeFmt = DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(zone)
        val now = System.currentTimeMillis()
        val lines = rows.take(8).map { row ->
            val instant = Instant.ofEpochMilli(row.triggerAt)
            val whenText = if (instant.atZone(zone).toLocalDate() == todayDate) {
                sameDayFmt.format(instant)
            } else {
                dateTimeFmt.format(instant)
            }
            if (ReminderParser.missingTask(row.text)) return@map "$whenText — Missing task. Ask me again with the task and time."
            val status = when {
                row.fired -> "fired"
                row.triggerAt <= now -> "overdue"
                else -> "scheduled"
            }
            "$whenText — ${row.text} — $status"
        }
        val header = if (explicitDay) "Saved reminders for $day" else "Pending reminders"
        return AssistantResponse(
            "$header. ${lines.take(3).joinToString(". ")}.",
            display = header,
            keyPoints = lines,
        )
    }

    private suspend fun handleDelete(query: String): AssistantResponse {
        val saved = reminders.all()
        if (saved.isEmpty()) return AssistantResponse("You have no saved reminders.")

        if (isBulkDelete(query)) {
            return AssistantResponse(
                "Delete all ${saved.size} saved reminders?",
                pending = Confirm(onYes = {
                    val current = reminders.all()
                    current.forEach { cancelReminder(it.id) }
                    reminders.deleteAll()
                    AssistantResponse("Deleted all ${current.size} reminders.")
                }),
            )
        }

        val matches = findMatchingReminders(saved, query)
        return when {
            matches.isEmpty() -> {
                val target = extractDeleteTarget(query)
                val hint = if (target.isNotEmpty()) " matching \"$target\"" else ""
                AssistantResponse("I couldn't find a saved reminder$hint.")
            }
            matches.size == 1 -> {
                val target = matches.single()
                cancelReminder(target.id)
                reminders.delete(target.id)
                AssistantResponse("Deleted reminder: ${target.text}.")
            }
            else -> askWhichReminderToDelete(matches)
        }
    }

    private fun askWhichReminderToDelete(
        candidates: List<ReminderEntity>,
    ): AssistantResponse {
        val zone = ZoneId.systemDefault()
        val fmt = DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(zone)
        val preview = candidates.take(5).map { "${it.text} (${fmt.format(Instant.ofEpochMilli(it.triggerAt))})" }
        return AssistantResponse(
            "I found ${candidates.size} reminders. Which one should I delete, or say delete all?",
            display = "Choose a reminder to delete",
            keyPoints = preview,
            pending = object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse {
                    if (reply.text in setOf("cancel", "no", "never mind", "stop")) {
                        return AssistantResponse(Spoken.CANCELLED)
                    }
                    if (isBulkDelete(reply.text) || reply.text in setOf("all", "all of them", "everything")) {
                        candidates.forEach { cancelReminder(it.id) }
                        candidates.forEach { reminders.delete(it.id) }
                        return AssistantResponse("Deleted ${candidates.size} reminders.")
                    }
                    val narrowed = findMatchingReminders(candidates, reply.text)
                    return if (narrowed.size == 1) {
                        val picked = narrowed.single()
                        cancelReminder(picked.id)
                        reminders.delete(picked.id)
                        AssistantResponse("Deleted reminder: ${picked.text}.")
                    } else {
                        AssistantResponse("I couldn't narrow it down to one reminder. You can delete it from the History tab.")
                    }
                }
            },
        )
    }

    private fun findMatchingReminders(saved: List<ReminderEntity>, query: String): List<ReminderEntity> {
        val zone = ZoneId.systemDefault()
        val time = TimeParser.parse(query)
        val anyPeriod = !meridiem.containsMatchIn(query) && (time?.hour ?: -1) in 1..12
        val target = extractDeleteTarget(query)
        val tokens = target.split(Regex("\\s+")).filter { it.length >= 2 }

        if (target.isEmpty() && time == null) return saved

        return saved.filter { row ->
            val timeOk = if (time == null) {
                true
            } else {
                val clock = Instant.ofEpochMilli(row.triggerAt).atZone(zone)
                clock.minute == time.minute &&
                    (clock.hour == time.hour || (anyPeriod && clock.hour % 12 == time.hour % 12))
            }
            val textOk = if (tokens.isEmpty()) {
                true
            } else {
                val lower = row.text.lowercase()
                target in lower || tokens.all { it in lower }
            }
            timeOk && textOk
        }
    }

    companion object {
        private val queryLead = Regex("""^(?:why|did|was|were|have|has|what|which|when|show|list)\b|^i (?:told|asked) you\b""")
        private val deleteLead = Regex("""^(?:please\s+)?(?:delete|remove|cancel|clear|dismiss)\b""")
        private val bulkWords = Regex(
            """\b(?:all|every(?:\s+single)?)\s+(?:(?:my|the|saved|upcoming|pending|fired)\s+)*reminders?\b|\bclear\s+(?:all\s+)?(?:my\s+|saved\s+)?reminders?\b|^(?:please\s+)?(?:delete|remove|cancel|clear|dismiss)\s+(?:all|everything)\b$""",
        )
        private val reminderWords = Regex("""\b(?:remind|reminder|reminders|alarm|alarms)\b""")
        private val reminderNoun = Regex("""\breminders?\b""")
        private val meridiem = Regex("""\b(?:am|pm|morning|afternoon|evening|night)\b""")
        private val boilerplatePrefix = Regex(
            """^(?:please\s+)?(?:delete|remove|cancel|clear|dismiss)\s+(?:(?:my|the|a|all|saved)\s+)*reminders?\s*(?:to|for|about|at|on)?\s*""",
        )
        private val timePhrase = Regex("""\b(?:at|for)\s+\d{1,2}(?::\d{2})?\s*(?:a\.?m\.?|p\.?m\.?|am|pm)?\b|\b\d{1,2}:\d{2}\s*(?:am|pm)?\b|\b\d{1,2}\s*(?:am|pm)\b""")

        internal fun isStatusQuestion(text: String): Boolean =
            queryLead.containsMatchIn(text) && reminderWords.containsMatchIn(text) &&
                !text.startsWith("what is a ") && !text.endsWith(" list")

        internal fun isDeleteRequest(text: String): Boolean =
            deleteLead.containsMatchIn(text) && reminderNoun.containsMatchIn(text) &&
                !text.endsWith(" list")

        private fun isBulkDelete(text: String): Boolean =
            bulkWords.containsMatchIn(text)

        internal fun extractDeleteTarget(text: String): String {
            var s = text.trim().lowercase()
            s = s.replace(boilerplatePrefix, "")
            s = s.replace(Regex("""^(?:please\s+)?(?:delete|remove|cancel|clear|dismiss)\s+(?:(?:my|the|a)\s+)*"""), "")
            s = s.replace(Regex("""\s*\breminders?\b\s*$"""), "")
            s = s.replace(timePhrase, " ")
            return s.replace(Regex("""\s+"""), " ").trim()
        }
    }
}
