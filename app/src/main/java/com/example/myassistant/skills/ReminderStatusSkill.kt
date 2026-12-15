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
import com.example.myassistant.nlu.ParsedTime
import com.example.myassistant.nlu.ReminderClock
import com.example.myassistant.nlu.TimeParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal class ReminderStatusSkill(
    private val reminders: ReminderDao,
    private val moveReminder: suspend (ReminderEntity, Long) -> Boolean? = { _, _ -> null },
    private val localNow: () -> ZonedDateTime = { ZonedDateTime.now() },
    private val cancelReminder: (Long) -> Unit = {},
) : Skill {
    override val id = "reminder_status"

    // Resolve references only against the items visible in the immediately preceding result.
    private var recent = emptyList<ReminderEntity>()
    private var selected: ReminderEntity? = null
    private var directText: String? = null
    private var unresolved = false

    fun clearContext() {
        recent = emptyList()
        selected = null
        directText = null
        unresolved = false
    }

    fun beginTurn(question: Utterance, hasPending: Boolean) {
        val previous = recent
        clearContext()
        if (hasPending || question.origin != com.example.myassistant.core.InputOrigin.DIRECT_USER) return
        directText = question.text
        val ordinal = ordinals.indexOfFirst { "the $it one" in question.text }
        selected = if (ordinal >= 0) previous.getOrNull(ordinal) else previous.singleOrNull()
        unresolved = previous.isNotEmpty() && selected == null && reference.matches(question.text)
    }

    override fun match(utterance: Utterance): Match? = when {
        (selected != null || unresolved) && directText == utterance.text &&
            utterance.origin == com.example.myassistant.core.InputOrigin.DIRECT_USER &&
            (utterance.text in timeQuestions || reference.matches(utterance.text)) ->
            Match(1f, mapOf(
                "action" to "follow_up",
                "change" to (utterance.text.substringBefore(' ') in setOf("delete", "cancel", "move", "change")).toString(),
            ))
        isDeleteRequest(utterance.text) -> Match(1f, mapOf("action" to "delete"))
        isStatusQuestion(utterance.text) -> Match(1f, mapOf("action" to "status"))
        else -> null
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (match.slots["action"] == "follow_up") {
            if (unresolved) {
                clearContext()
                return AssistantResponse("I couldn't identify one reminder. Show the list and specify the first or second one.")
            }
            val expected = selected?.takeIf { directText == utterance.text }
            clearContext()
            val row = expected?.let { reminders.byId(it.id) }?.takeIf { it == expected }
                ?: return AssistantResponse("I can't find that reminder anymore.")
            val action = reference.matchEntire(utterance.text)
            if (action != null && action.groupValues[1] != "show") {
                return changeReminder(row, action.groupValues[1], action.groupValues[2])
            }
            recent = listOf(row)
            val clock = Instant.ofEpochMilli(row.triggerAt).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))
            if (action != null) return AssistantResponse("${row.text}, scheduled for $clock.")
            row.triggeredAt?.let { time ->
                val actual = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))
                val warning = if (row.notificationRequested == false) " I couldn't post a notification." else ""
                return AssistantResponse("It triggered at $actual. It was scheduled for $clock.$warning")
            }
            return AssistantResponse(
                if (row.fired) "It was scheduled for $clock and marked triggered. I don't have its exact delivery time."
                else "It's scheduled for $clock and hasn't been marked triggered.",
            )
        }
        val canReference = directText == utterance.text && utterance.origin == com.example.myassistant.core.InputOrigin.DIRECT_USER
        clearContext()
        if (match.slots["action"] == "delete") {
            return handleDelete(utterance.text)
        }
        val query = utterance.text
        val clock = localNow()
        val zone = clock.zone
        val scope = parseScope(query, clock) ?: return unsupportedScope()
        val explicitDay = scope.date != null
        val todayDate = clock.toLocalDate()
        val day = if (scope.date == todayDate.plusDays(1)) "tomorrow" else "today"

        val firedOnly = "fired" in query || "triggered" in query
        val pendingOnly = "pending" in query || "upcoming" in query
        val overdueOnly = "overdue" in query
        val missed = "missed" in query || "miss " in query
        val now = clock.toInstant().toEpochMilli()
        val baseRows = if (scope.date != null) {
            val date = scope.date
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            reminders.between(start, end)
        } else {
            if (firedOnly || missed) reminders.all() else reminders.pending()
        }
        val rows = baseRows.filter { row ->
            if ((firedOnly && !row.fired) || (pendingOnly && row.fired)) return@filter false
            if ("upcoming" in query && row.triggerAt <= now) return@filter false
            if (overdueOnly && (row.fired || row.triggerAt > now)) return@filter false
            if (missed && row.triggerAt > now) return@filter false
            scope.matches(row)
        }
        if (rows.isEmpty()) {
            return AssistantResponse(
                when {
                    overdueOnly -> "I found no overdue reminders."
                    missed -> "I found no matching reminders due so far."
                    "alarm" in query -> "I found no matching reminder for $day. You can check system alarms in Clock."
                    explicitDay -> "I found no matching saved reminders for $day."
                    firedOnly -> "I found no matching triggered reminders."
                    scope.time != null -> "I found no matching pending reminders."
                    else -> "You have no pending reminders."
                },
            )
        }
        if (canReference) recent = rows.take(8)
        val sameDayFmt = DateTimeFormatter.ofPattern("h:mm a").withZone(zone)
        val dateTimeFmt = DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(zone)
        val lines = rows.take(8).map { row ->
            val instant = Instant.ofEpochMilli(row.triggerAt)
            val whenText = if (instant.atZone(zone).toLocalDate() == todayDate) {
                sameDayFmt.format(instant)
            } else {
                dateTimeFmt.format(instant)
            }
            if (row.text.isBlank() || row.text.trim().lowercase() in setOf("to", "reminder")) return@map "$whenText — Missing task. Ask me again with the task and time."
            val status = when {
                row.notificationRequested == false -> "triggered, notification unavailable"
                row.fired -> "triggered"
                row.triggerAt <= now -> "overdue"
                else -> "scheduled"
            }
            "$whenText — ${row.text} — $status"
        }
        val header = when {
            missed -> "Reminders due so far. I can’t tell which ones you saw"
            overdueOnly -> "Overdue reminders"
            firedOnly -> "Triggered reminders"
            pendingOnly || !explicitDay -> "Pending reminders"
            else -> "Saved reminders"
        } + if (explicitDay && !missed) " for $day" else ""
        return AssistantResponse(
            "$header. ${lines.take(3).joinToString(". ")}.",
            display = header,
            panel = com.example.myassistant.core.ResponsePanel.REMINDERS,
            keyPoints = lines,
        )
    }

    private fun changeReminder(row: ReminderEntity, verb: String, time: String): AssistantResponse {
        val zone = localNow().zone
        val format = DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(zone)
        val original = format.format(Instant.ofEpochMilli(row.triggerAt))
        if (verb == "cancel" || verb == "delete") {
            if (time.isNotEmpty()) return unsupportedScope()
            return AssistantResponse("Delete ${row.text} scheduled for $original?", pending = Confirm(onYes = {
                if (reminders.deleteUnchanged(row.id, row.triggerAt, row.fired, row.text) == 0) {
                    AssistantResponse("That reminder changed. Please ask again.")
                } else {
                    cancelReminder(row.id)
                    AssistantResponse("Deleted reminder: ${row.text}.")
                }
            }))
        }
        if (row.fired) return AssistantResponse("That reminder already triggered. Please create a new one.")
        val clock = com.example.myassistant.nlu.ReminderClock.parse(time)
            ?: return AssistantResponse("Specify a time, for example, move it to tomorrow at 6 PM.")
        if (clock.day != null && clock.day !in setOf("today", "tomorrow")) {
            return AssistantResponse("For a move, use today, tomorrow, or a time on the original date.")
        }
        if (clock.needsPeriod) return AssistantResponse("Please repeat with AM or PM, for example, move it to 6 PM.")
        val now = localNow().toInstant().toEpochMilli()
        val target = if (clock.day == null) {
            val day = Instant.ofEpochMilli(row.triggerAt).atZone(zone).toLocalDate()
            val hour = when (clock.period) {
                "am" -> clock.hour % 12
                "pm" -> clock.hour % 12 + 12
                else -> clock.hour
            }
            day.atTime(hour, clock.minute).atZone(zone).toInstant().toEpochMilli().takeIf { it > now }
        } else clock.triggerAt(now)
        if (target == null) return AssistantResponse("That time has passed. Include the day and time.")
        val next = format.format(Instant.ofEpochMilli(target))
        return AssistantResponse("Move ${row.text} from $original to $next?", pending = Confirm(onYes = {
            if (target <= localNow().toInstant().toEpochMilli() || reminders.byId(row.id) != row) {
                AssistantResponse("That reminder or time changed. Please ask again.")
            } else when (moveReminder(row, target)) {
                true -> AssistantResponse("Moved the reminder to $next.")
                false -> AssistantResponse("Moved the reminder to $next. Exact alarms are off, so it may be late.")
                null -> AssistantResponse("I couldn't move that reminder. Check it in Memory.")
            }
        }))
    }

    private suspend fun handleDelete(query: String): AssistantResponse {
        val saved = reminders.all()
        if (saved.isEmpty()) return AssistantResponse("You have no saved reminders.")

        bulkRequest.matchEntire(query)?.let { return confirmBatch(saved, it) }
        if (bulkWords.containsMatchIn(query)) return unsupportedScope()

        val scope = parseScope(query, localNow()) ?: return unsupportedScope()
        val targetText = extractDeleteTarget(scope.remaining)
        if (targetText.isEmpty() && scope.time == null && scope.date == null) {
            if (saved.size != 1) return askWhichReminderToDelete(saved)
            val target = saved.single()
            return AssistantResponse("Delete this reminder: ${target.text}?", pending = Confirm(onYes = {
                if (reminders.deleteUnchanged(target.id, target.triggerAt, target.fired, target.text) > 0) {
                    cancelReminder(target.id)
                    AssistantResponse("Deleted reminder: ${target.text}.")
                } else {
                    AssistantResponse("That reminder is already gone.")
                }
            }))
        }
        val matches = findMatchingReminders(saved, scope)
        return when {
            matches.isEmpty() -> {
                val target = targetText
                val hint = if (target.isNotEmpty()) " matching \"$target\"" else ""
                AssistantResponse("I couldn't find a saved reminder$hint.")
            }
            matches.size == 1 -> {
                val target = matches.single()
                if (scope.date != null && scope.time == null && targetText.isEmpty()) {
                    return changeReminder(target, "delete", "")
                }
                if (reminders.deleteUnchanged(target.id, target.triggerAt, target.fired, target.text) == 0) {
                    return AssistantResponse("That reminder changed. Please ask again.")
                }
                cancelReminder(target.id)
                AssistantResponse("Deleted reminder: ${target.text}.")
            }
            else -> askWhichReminderToDelete(matches)
        }
    }

    private fun unsupportedScope() =
        AssistantResponse("I couldn't safely narrow that request. Use today or tomorrow and specify AM or PM, for example, tomorrow at 7 PM.")

    private fun confirmBatch(saved: List<ReminderEntity>, request: MatchResult? = null): AssistantResponse {
        val status = request?.groupValues?.get(1).orEmpty()
        val day = request?.groupValues?.get(2).orEmpty()
        val clock = localNow()
        val zone = clock.zone
        val date = clock.toLocalDate().plusDays(if (day == "tomorrow") 1 else 0)
        val now = clock.toInstant().toEpochMilli()
        val selected = saved.filter { row ->
            val matches = when (status) {
                "pending" -> !row.fired
                "upcoming" -> !row.fired && row.triggerAt > now
                "fired", "triggered" -> row.fired
                else -> true
            }
            matches && (day.isEmpty() || Instant.ofEpochMilli(row.triggerAt).atZone(zone).toLocalDate() == date)
        }
        if (selected.isEmpty()) return AssistantResponse("No reminders match that request.")
        val scope = status.ifEmpty { "selected" }
        val suffix = if (day.isEmpty()) "" else " for $day"
        val size = selected.size
        val noun = if (size == 1) "reminder" else "reminders"
        return AssistantResponse(
            "Delete $size $scope $noun$suffix?",
            keyPoints = selected.take(5).map { it.text },
            pending = Confirm(onYes = {
                var count = 0
                for (row in selected) {
                    if (reminders.deleteUnchanged(row.id, row.triggerAt, row.fired, row.text) > 0) {
                        count++
                        cancelReminder(row.id)
                    }
                }
                if (count == 1 && size == 1) AssistantResponse("Deleted one reminder.")
                else if (count == size) AssistantResponse("Deleted all $count reminders.")
                else AssistantResponse("Deleted $count reminders. Skipped changed or missing reminders.")
            }),
        )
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
                    if (reply.text in setOf("all", "all of them", "everything", "delete all")) {
                        return confirmBatch(candidates)
                    }
                    bulkRequest.matchEntire(reply.text)?.let { return confirmBatch(candidates, it) }
                    if (bulkWords.containsMatchIn(reply.text)) return unsupportedScope()
                    val scope = parseScope(reply.text, localNow()) ?: return unsupportedScope()
                    val narrowed = findMatchingReminders(candidates, scope)
                    return if (narrowed.size == 1) {
                        val picked = narrowed.single()
                        if (reminders.deleteUnchanged(picked.id, picked.triggerAt, picked.fired, picked.text) == 0) {
                            return AssistantResponse("That reminder changed. Please ask again.")
                        }
                        cancelReminder(picked.id)
                        AssistantResponse("Deleted reminder: ${picked.text}.")
                    } else {
                        AssistantResponse("I couldn't narrow it down to one reminder. You can delete it from the History tab.")
                    }
                }
            },
        )
    }

    private data class Scope(
        val date: LocalDate?,
        val time: ParsedTime?,
        val zone: ZoneId,
        val remaining: String,
    ) {
        fun matches(row: ReminderEntity): Boolean {
            val local = Instant.ofEpochMilli(row.triggerAt).atZone(zone)
            return (date == null || local.toLocalDate() == date) &&
                (time == null || (local.hour == time.hour && local.minute == time.minute))
        }
    }

    // A clock parser can accept a substring. Never turn a partial/failed parse into a
    // wider search, or let a word in the title satisfy a requested calendar date.
    private fun parseScope(query: String, now: ZonedDateTime): Scope? {
        if (unsupportedDate.containsMatchIn(query)) return null
        val days = dayPhrase.findAll(query).take(2).toList()
        if (days.size > 1) return null
        val date = when (days.singleOrNull()?.groupValues?.get(1)) {
            "today" -> now.toLocalDate()
            "tomorrow" -> now.toLocalDate().plusDays(1)
            else -> null
        }
        val text = ReminderClock.normalizePeriod(dayPhrase.replace(query, " "))
        val clocks = timePhrase.findAll(text).take(2).toList()
        if (clocks.size > 1) return null
        val remaining = timePhrase.replace(text, " ").trim()
        if (unparsedTime.containsMatchIn(remaining)) return null
        val time = clocks.singleOrNull()?.let { match ->
            val phrase = match.groupValues[1]
            val clock = ReminderClock.parse(phrase) ?: return null
            if (clock.needsPeriod) return null
            TimeParser.parse("at $phrase") ?: return null
        }
        return Scope(date, time, now.zone, remaining)
    }

    private fun findMatchingReminders(saved: List<ReminderEntity>, scope: Scope): List<ReminderEntity> {
        val target = extractDeleteTarget(scope.remaining)
        val tokens = targetWords(target)
        if (target.isEmpty() && scope.time == null && scope.date == null) return emptyList()
        if (target.isNotEmpty() && tokens.isEmpty()) return emptyList()

        return saved.filter { row ->
            if (!scope.matches(row)) return@filter false
            val words = targetWords(row.text)
            when {
                target.isEmpty() -> true // At least one date or time constraint matched.
                tokens.any { it.length == 1 } -> words == tokens
                else -> words.containsAll(tokens)
            }
        }
    }

    private fun targetWords(text: String): List<String> =
        text.lowercase().split(Regex("""[^\p{L}\p{M}\p{N}]+""")).filter { it.isNotEmpty() }

    companion object {
        private val ordinals = listOf("first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth")
        private val reference = Regex(
            """(show|cancel|delete|move|change) (?:it|that one|the (?:${ordinals.joinToString("|")}) one)(?: to (.+))?""",
        )
        private val timeQuestions = setOf(
            "when did it fire", "when did it trigger", "what time did it fire", "when is it due",
            "what time is it scheduled for", "when was it scheduled for",
        )
        private val queryLead = Regex("""^(?:why|did|was|were|have|has|what|which|when|show|list)\b|^i (?:told|asked) you\b""")
        private val deleteLead = Regex("""^(?:please\s+)?(?:delete|remove|cancel|clear|dismiss)\b""")
        private val bulkWords = Regex(
            """\b(?:all|every(?:\s+single)?)\s+(?:(?:my|the|saved|upcoming|pending|fired)\s+)*reminders?\b|\bclear\s+(?:all\s+)?(?:my\s+|saved\s+)?reminders?\b|^(?:please\s+)?(?:delete|remove|cancel|clear|dismiss)\s+(?:all|everything)\b$""",
        )
        private val reminderWords = Regex("""\b(?:remind|reminder|reminders|alarm|alarms)\b""")
        private val reminderNoun = Regex("""\breminders?\b""")
        private val dayPhrase = Regex("""\b(?:(?:for|on) )?(today|tomorrow)(?:'s)?\b""")
        private val unsupportedDate = Regex(
            """\b(?:yesterday|tonight|next|last|before|after|except|between|until|weekends?|weekdays?|""" +
                """(?:mon|tues|wednes|thurs|fri|satur|sun)days?|mon|tue|wed|thu|fri|sat|sun|""" +
                """jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|""" +
                """aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\b""",
        )
        private val unparsedTime = Regex(
            """\b(?:at|am|pm|half|quarter|noon|midnight|hours?|minutes?|days?|weeks?|months?)\b|:|\b\d""",
        )
        private val boilerplatePrefix = Regex(
            """^(?:please\s+)?(?:delete|remove|cancel|clear|dismiss)\s+(?:(?:my|the|a|all|saved)\s+)*reminders?\b\s*(?:(?:to|for|about|on)\b)?\s*""",
        )
        private val timePhrase = Regex(
            """\b(?:(?:at|for) )?(\d{1,2}(?::\d{2}| \d{2})? ?(?:am|pm)|\d{1,2}:\d{2}|(?<=at )\d{1,2}|""" +
                """noon|midnight|(?:half past|quarter past|quarter to) \w+ ?(?:am|pm)?|""" +
                """(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve) """ +
                """(?:thirty|fifteen|twenty|forty|five|ten)(?: (?:am|pm))?)\b""",
        )

        internal fun isStatusQuestion(text: String): Boolean =
            queryLead.containsMatchIn(text) && reminderWords.containsMatchIn(text) &&
                !isNonReminderMediaRequest(text) &&
                !text.startsWith("what is a ") && !text.endsWith(" list")

        internal fun isDeleteRequest(text: String): Boolean =
            deleteLead.containsMatchIn(text) && reminderNoun.containsMatchIn(text) &&
                !text.endsWith(" list")

        private val bulkRequest = Regex(
            """(?:please )?(?:(?:delete|remove|cancel|clear|dismiss) (?:all|every(?: single)?) |clear )(?:my |the )?(?:(pending|upcoming|fired|triggered|saved) )?reminders?(?: (?:for )?(today|tomorrow))?""",
        )

        internal fun extractDeleteTarget(text: String): String {
            var s = text.trim().lowercase()
            s = s.replace(boilerplatePrefix, "")
            s = s.replace(Regex("""^(?:please\s+)?(?:delete|remove|cancel|clear|dismiss)\s+(?:(?:my|the|a)\s+)*"""), "")
            s = s.replace(Regex("""\s*\breminders?\b\s*$"""), "")
            return s.replace(Regex("""\s+"""), " ").trim()
        }
    }
}
