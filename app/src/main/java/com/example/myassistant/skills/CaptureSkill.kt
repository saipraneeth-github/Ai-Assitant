package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.LlmEngine
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Spoken
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.ReminderClock
import com.example.myassistant.nlu.ReminderParser
import com.example.myassistant.nlu.TimeParser
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Natural two-part capture (T-072): "The bike service is Friday at ten. Remind me Thursday
 * evening to check the warranty." A statement plus a reminder clause routes here instead of the
 * generic multi-command block. Kotlin splits and validates the clauses deterministically first;
 * when the local model is available it may refine the split via a strict JSON proposal
 * ({note, reminder_text, reminder_time}), but every field is re-validated locally and must appear
 * verbatim in the spoken text — the model can never invent content. At most one clarifying
 * question (AM/PM), then a single confirmation preview; writes go through NotesSkill + ReminderSkill.
 */
internal class CaptureSkill(
    private val llm: LlmEngine,
    private val notes: Skill,
    private val reminders: Skill,
    private val modelAvailable: () -> Boolean,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : Skill {
    override val id = "capture"

    override fun match(utterance: Utterance): Match? =
        if (looksLikeCapture(utterance.text)) Match(1f) else null

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val split = splitCapture(utterance.text) ?: return AssistantResponse(CAPTURE_HINT)
        val proposal = refineWithModel(utterance.raw, split) ?: split
        return preview(ctx, utterance, proposal)
    }

    /** Deterministic split: statement + "remind me …" clause, validated without any model. */
    private fun splitCapture(text: String): CaptureProposal? {
        val match = capturePattern.find(text) ?: return null
        val statement = cleanStatement(match.groupValues[1]) ?: return null
        val reminder = parseReminder("remind me " + match.groupValues[2].trim()) ?: return null
        return CaptureProposal(statement, reminder.text, reminder.triggerAt, reminder.question)
    }

    private fun cleanStatement(raw: String): String? {
        var statement = raw.trim().trimEnd('.', ',', ';', ':').trim()
        statement = statement.replace(Regex("""\s+(?:and then|and|then)$"""), "").trim()
        statement = statement.removePrefix("note that ").removePrefix("note ").trim()
        if (statement.length !in 8..350 || statement.split(Regex("\\s+")).size < 3) return null
        if (commandLead.containsMatchIn(statement)) return null
        return statement
    }

    private fun parseReminder(clause: String): ReminderDraft? {
        // Weekday + part-of-day ("remind me thursday evening to check the warranty").
        weekdayLeading.matchEntire(clause)?.let { m ->
            val day = dayOfWeek(m.groupValues[1]) ?: return null
            val hour = partOfDayHour(m.groupValues[2]) ?: return null
            val task = m.groupValues[3].trim()
            if (task.isEmpty() || task.length > 160) return null
            return ReminderDraft(task, nextWeekday(day, hour), question = null)
        }
        weekdayTrailing.matchEntire(clause)?.let { m ->
            val task = m.groupValues[1].trim()
            val day = dayOfWeek(m.groupValues[2]) ?: return null
            val hour = partOfDayHour(m.groupValues[3]) ?: return null
            if (task.isEmpty() || task.length > 160) return null
            return ReminderDraft(task, nextWeekday(day, hour), question = null)
        }
        // Weekday + explicit clock ("remind me friday at 10 am to …").
        weekdayClock.matchEntire(clause)?.let { m ->
            val day = dayOfWeek(m.groupValues[1]) ?: return null
            val hour = m.groupValues[2].toIntOrNull() ?: (hourWords[m.groupValues[2]] ?: return null)
            val minute = m.groupValues[3].toIntOrNull() ?: 0
            val period = m.groupValues[4].ifEmpty { null }
            val task = m.groupValues[5].trim()
            if (task.isEmpty() || task.length > 160 || hour !in 0..23 || minute !in 0..59) return null
            if (period != null && hour !in 1..12) return null
            if (period == null && hour in 1..12) {
                return ReminderDraft(task, 0L, question = PeriodQuestion(hour, minute, day))
            }
            val hour24 = when (period) {
                "am" -> hour % 12
                "pm" -> hour % 12 + 12
                else -> hour
            }
            return ReminderDraft(task, nextWeekday(day, hour24, minute), question = null)
        }
        val parsed = ReminderParser.parse(clause, nowMillis())
        if (parsed != null) return ReminderDraft(parsed.text, parsed.triggerAtEpochMs, question = null)
        // Ambiguous clock ("remind me at ten to …") → one AM/PM question.
        ReminderClock.ambiguousRequest(clause)?.let { (task, clock) ->
            return ReminderDraft(task, 0L, question = PeriodQuestion(clock.hour, clock.minute, weekday = null, tomorrow = clock.day == "tomorrow"))
        }
        return null
    }

    private fun nextWeekday(day: DayOfWeek, hour: Int, minute: Int = 0): Long {
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(nowMillis()).atZone(zone)
        var target = now.toLocalDate().with(TemporalAdjusters.nextOrSame(day)).atTime(hour, minute).atZone(zone)
        if (!target.isAfter(now)) target = target.plusWeeks(1)
        return target.toInstant().toEpochMilli()
    }

    /**
     * Optional model refinement. Accepted only when the note and task appear verbatim in the
     * spoken text and the time phrase re-parses locally — the model never adds content.
     */
    private suspend fun refineWithModel(raw: String, fallback: CaptureProposal): CaptureProposal? {
        if (!modelAvailable() || fallback.question != null) return null
        val clauses = capturePattern.find(Utterance(raw).text)?.groupValues ?: return null
        val prompt = """
            Split the user's spoken sentence into a note and a reminder.
            Reply with ONLY one JSON object, no markdown:
            {"note":"<the factual statement, verbatim>","reminder_text":"<the task, verbatim>","reminder_time":"<the time phrase, verbatim>"}
            Use only words from the sentence. Do not add facts.

            Sentence: $raw
        """.trimIndent()
        val output = try {
            withTimeoutOrNull(12_000) { llm.generate(prompt, maxTokens = 160) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return null
        return try {
            val start = output.indexOf('{')
            val end = output.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val obj = JSONObject(output.substring(start, end + 1))
            val note = obj.optString("note").trim()
            val task = obj.optString("reminder_text").trim()
            val time = obj.optString("reminder_time").trim()
            if (note.length !in 3..350 || task.isEmpty() || task.length > 160 || time.isEmpty()) return null
            if (!containsPhrase(clauses[1], note) || !containsPhrase(clauses[2], task) ||
                !containsPhrase(clauses[2], time) || resolveTimePhrase(time) == null) return null
            // The deterministic reminder parse is authoritative about when the alarm fires.
            fallback.copy(note = note, reminderText = task)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
    }

    private fun containsPhrase(clause: String, phrase: String): Boolean {
        val normalized = Utterance(phrase).text
        return normalized.isNotBlank() && " $clause ".contains(" $normalized ")
    }

    /** Local validation of a model-proposed time phrase: weekday+period, relative, or clock. */
    private fun resolveTimePhrase(phrase: String): Long? {
        val text = phrase.lowercase().trim()
        weekdayTime.matchEntire(text)?.let { m ->
            val day = dayOfWeek(m.groupValues[1]) ?: return null
            val hour = partOfDayHour(m.groupValues[2]) ?: return null
            return nextWeekday(day, hour)
        }
        weekdayClockPhrase.matchEntire(text)?.let { m ->
            val day = dayOfWeek(m.groupValues[1]) ?: return null
            val hour = m.groupValues[2].toIntOrNull() ?: (hourWords[m.groupValues[2]] ?: return null)
            val minute = m.groupValues[3].toIntOrNull() ?: 0
            val period = m.groupValues[4]
            if (hour !in 1..12 || minute !in 0..59) return null
            val hour24 = if (period == "am") hour % 12 else hour % 12 + 12
            return nextWeekday(day, hour24, minute)
        }
        relativeTime.matchEntire(text)?.let { m ->
            val seconds = DurationParser.parseSeconds(m.groupValues[1]) ?: return null
            return nowMillis() + seconds * 1000L
        }
        val clock = ReminderClock.parse(text)
        if (clock != null && !clock.needsPeriod) return clock.triggerAt(nowMillis())
        val parsed = TimeParser.parse(text) ?: return null
        if (meridiemAbsent(parsed, text)) return null
        val zone = ZoneId.systemDefault()
        val now = Instant.ofEpochMilli(nowMillis()).atZone(zone)
        var target = now.toLocalDate().plusDays(parsed.dayOffset.toLong()).atTime(parsed.hour, parsed.minute).atZone(zone)
        if (parsed.dayOffset == 0 && !target.isAfter(now)) target = target.plusDays(1)
        return target.toInstant().toEpochMilli()
    }

    private fun meridiemAbsent(parsed: ParsedTimeAlias, text: String): Boolean =
        parsed.hour in 1..12 && !Regex("""\b(?:am|pm)\b""").containsMatchIn(text) &&
            !Regex("""\b(?:noon|midnight)\b""").containsMatchIn(text) && parsed.hour != 0

    private suspend fun preview(ctx: SkillContext, utterance: Utterance, proposal: CaptureProposal): AssistantResponse {
        val question = proposal.question
        if (question != null) {
            return AssistantResponse("A.M. or P.M.?", pending = periodAnswer(ctx, utterance, proposal, question))
        }
        val whenText = DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a", Locale.ENGLISH)
            .format(Instant.ofEpochMilli(proposal.triggerAt).atZone(ZoneId.systemDefault()))
        return AssistantResponse(
            spoken = "Save a note and set a reminder for $whenText?",
            display = "Note: ${proposal.note}\nReminder: ${proposal.reminderText}\nWhen: $whenText",
            keyPoints = listOf("Note: ${proposal.note}", "Reminder: ${proposal.reminderText}", "When: $whenText"),
            pending = Confirm(onYes = { captureWrites(ctx, utterance, proposal) }),
        )
    }

    /**
     * Complete one step at a time. A tool response without a continuation may be a refusal or
     * failure, so report its actual status rather than guessing from the response shape.
     */
    private suspend fun captureWrites(
        ctx: SkillContext,
        utterance: Utterance,
        proposal: CaptureProposal,
    ): AssistantResponse {
        val noteMatch = Match(1f, mapOf("op" to "add", "text" to proposal.note))
        val remMatch = Match(1f, mapOf("text" to proposal.reminderText, "triggerAt" to proposal.triggerAt.toString()))
        return runNoteStep({ notes.run(ctx, utterance, noteMatch) }, { reminders.run(ctx, utterance, remMatch) })
    }

    private suspend fun runNoteStep(
        writeNote: suspend () -> AssistantResponse,
        writeReminder: suspend () -> AssistantResponse,
    ): AssistantResponse {
        val note = try {
            writeNote()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return captureResult(
                AssistantResponse("I couldn't confirm that the note was saved."),
                AssistantResponse("I didn't try to set the reminder."),
            )
        }

        val pending = note.pending
        val afterPermission = note.afterPermissionGranted
        if (pending != null || note.needsPermission != null) {
            return note.copy(
                pending = pending?.let { action -> object : PendingAction {
                    override suspend fun onReply(reply: Utterance): AssistantResponse =
                        runNoteStep({ action.onReply(reply) }, writeReminder)
                } },
                afterPermissionGranted = afterPermission?.let { resume ->
                    suspend { runNoteStep(resume, writeReminder) }
                },
            )
        }
        if (note.spoken == Spoken.CANCELLED) {
            return captureResult(note, AssistantResponse("I didn't try to set the reminder."))
        }
        return runReminderStep(note, writeReminder)
    }

    private suspend fun runReminderStep(
        note: AssistantResponse,
        writeReminder: suspend () -> AssistantResponse,
    ): AssistantResponse {
        val reminder = try {
            writeReminder()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            AssistantResponse("I couldn't confirm that the reminder was set.")
        }
        val pending = reminder.pending
        val afterPermission = reminder.afterPermissionGranted
        return captureResult(note, reminder.copy(
            pending = pending?.let { action -> object : PendingAction {
                override suspend fun onReply(reply: Utterance): AssistantResponse =
                    runReminderStep(note) { action.onReply(reply) }
            } },
            afterPermissionGranted = afterPermission?.let { resume ->
                suspend { runReminderStep(note, resume) }
            },
        ))
    }

    private fun captureResult(note: AssistantResponse, reminder: AssistantResponse): AssistantResponse = reminder.copy(
        spoken = "Note: ${note.spoken} Reminder: ${reminder.spoken}",
        display = "Note: ${note.display}\nReminder: ${reminder.display}",
        keyPoints = note.keyPoints + reminder.keyPoints,
    )

    /** Exactly one AM/PM question; an unclear answer cancels instead of asking again. */
    private fun periodAnswer(ctx: SkillContext, utterance: Utterance, proposal: CaptureProposal, q: PeriodQuestion): PendingAction =
        object : PendingAction {
            override suspend fun onReply(reply: Utterance): AssistantResponse {
                val period = when (reply.text.trim().removeSuffix(".")) {
                    "am", "a.m", "morning" -> "am"
                    "pm", "p.m", "evening", "night" -> "pm"
                    else -> null
                } ?: return AssistantResponse("Okay, cancelled. Say the time with A.M. or P.M. to try again.")
                val hour24 = if (period == "am") q.hour % 12 else q.hour % 12 + 12
                val trigger = if (q.weekday != null) {
                    nextWeekday(q.weekday, hour24, q.minute)
                } else {
                    val zone = ZoneId.systemDefault()
                    val now = Instant.ofEpochMilli(nowMillis()).atZone(zone)
                    var target = now.toLocalDate().atTime(hour24, q.minute).atZone(zone)
                    if (q.tomorrow || !target.isAfter(now)) target = target.plusDays(1)
                    target.toInstant().toEpochMilli()
                }
                return preview(ctx, utterance, proposal.copy(triggerAt = trigger, question = null))
            }
        }

    private data class ReminderDraft(val text: String, val triggerAt: Long, val question: PeriodQuestion?)

    private companion object {
        const val CAPTURE_HINT = "Try a statement plus a reminder, like: The service is Friday at ten. Remind me Thursday evening to check the warranty."

        val capturePattern = Regex("""^(.+?)\s+remind me\s+(.+)$""")
        val weekdayLeading = Regex("""^remind me\s+(?:on\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\s+(morning|afternoon|evening|night)\s+to\s+(.+)$""")
        val weekdayTrailing = Regex("""^remind me\s+to\s+(.+?)\s+(?:on\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\s+(morning|afternoon|evening|night)$""")
        val weekdayClock = Regex("""^remind me\s+(?:on\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\s+at\s+(\d{1,2}|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)(?::(\d{2}))?\s*(am|pm)?\s+to\s+(.+)$""")
        val weekdayClockPhrase = Regex("""^(?:on\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\s+(?:at\s+)?(\d{1,2}|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)(?::(\d{2}))?\s*(am|pm)$""")
        val weekdayTime = Regex("""^(?:on\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\s+(morning|afternoon|evening|night)$""")
        val relativeTime = Regex("""^in\s+(\d+\s*(?:seconds?|secs?|minutes?|mins?|hours?|hrs?))$""")
        val commandLead = Regex("""^(?:set|start|call|text|send|open|play|navigate|delete|timer|alarm|remind)\b""")
        val hourWords = mapOf(
            "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
            "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
        )

        fun partOfDayHour(period: String): Int? = when (period) {
            "morning" -> 9
            "afternoon" -> 14
            "evening" -> 18
            "night" -> 21
            else -> null
        }

        fun dayOfWeek(name: String): DayOfWeek? = runCatching { DayOfWeek.valueOf(name.uppercase(Locale.ENGLISH)) }.getOrNull()
    }
}

/** One pending AM/PM clarification for a capture reminder time. */
internal data class PeriodQuestion(val hour: Int, val minute: Int, val weekday: DayOfWeek?, val tomorrow: Boolean = false)

internal data class CaptureProposal(val note: String, val reminderText: String, val triggerAt: Long, val question: PeriodQuestion?)

private typealias ParsedTimeAlias = com.example.myassistant.nlu.ParsedTime

/**
 * True for a statement followed by a reminder clause (never two imperatives). AppContainer injects
 * this into SkillRouter so exactly this shape bypasses the generic multi-command block.
 */
internal fun looksLikeCapture(text: String): Boolean {
    val match = Regex("""^(.+?)\s+remind me\s+(.+)$""").find(text) ?: return false
    val statement = match.groupValues[1].trim().removePrefix("note that ").removePrefix("note ").trim()
    return statement.length >= 8 && statement.split(Regex("\\s+")).size >= 3 &&
        !Regex("""^(?:i (?:told|asked) you|did i|did you|why|what|when)\b""").containsMatchIn(statement) &&
        !Regex("""^(?:can you|could you|would you|will you|please|hey|ok|okay|echo)\b""").containsMatchIn(statement) &&
        !Regex("""^(?:set|start|call|text|send|open|play|navigate|delete|timer|alarm|remind)\b""").containsMatchIn(statement)
}
