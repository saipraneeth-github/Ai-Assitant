package com.example.myassistant.skills

import android.app.Notification
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ListItemDao
import com.example.myassistant.data.NoteDao
import com.example.myassistant.data.ReminderDao
import com.example.myassistant.service.NotificationAccessService

/**
 * Daily Briefing skill: combines local reminders, open shopping list count, recent note count,
 * active notification count, and optional weather after approval
 * into one concise spoken and scannable summary.
 */
internal class BriefingSkill(
    private val reminderDao: ReminderDao,
    private val noteDao: NoteDao,
    private val listItemDao: ListItemDao,
    private val weather: WeatherSkill,
    private val countNotifications: (SkillContext) -> Int = ::visibleBriefingNotifications,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val locked: (SkillContext) -> Boolean,
    private val policy: suspend (String) -> ToolPermission = { ToolPermission.AUTO_RUN },
    private val homeCity: suspend () -> String,
) : Skill {
    override val id = "briefing"

    override fun match(utterance: Utterance): Match? {
        // A bare greeting must not trigger a private summary or tie with GreetingSkill.
        if (utterance.text == "good morning") return null
        val day = agendaCommands[utterance.text]
        if (day != null) return Match(1f, mapOf("agenda" to day))
        val includeWeather = utterance.text.endsWith(" with weather")
        return if (trigger.matches(utterance.text.removeSuffix(" with weather"))) {
            Match(1f, mapOf("weather" to includeWeather.toString()))
        } else null
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        fun mustUnlock() = try { locked(ctx) } catch (_: SecurityException) { true }
        val unlock = AssistantResponse("Unlock your phone to hear a briefing.")
        if (mustUnlock()) return unlock
        val canReadReminders = policy("reminder") == ToolPermission.AUTO_RUN
        match.slots["agenda"]?.let { day ->
            if (!canReadReminders) return AssistantResponse("Ask for reminders separately or review your tool settings.")
            val zone = java.time.ZoneId.systemDefault()
            val today = java.time.Instant.ofEpochMilli(nowMillis()).atZone(zone).toLocalDate()
            val date = if (day == "tomorrow") today.plusDays(1) else today
            val rows = reminderDao.pending()
            return if (mustUnlock()) unlock else reminderAgenda(day, date, zone, rows)
        }
        val points = mutableListOf<String>()
        val spokenParts = mutableListOf<String>()

        val pending = if (canReadReminders) reminderDao.pending().filterNot { it.fired } else emptyList()
        val now = nowMillis()
        val upcoming = pending.filter { it.triggerAt > now }.sortedBy { it.triggerAt }
        val overdue = pending.size - upcoming.size
        if (overdue > 0) {
            val line = "$overdue overdue reminder${if (overdue == 1) "" else "s"}."
            points += line
            spokenParts += line
        }
        if (upcoming.isNotEmpty()) {
            val next = upcoming.first()
            val formattedTime = briefingTime(next.triggerAt)
            val summary = if (upcoming.size == 1) {
                "1 upcoming reminder: ${next.text}, $formattedTime."
            } else {
                "${upcoming.size} upcoming reminders. Next: ${next.text}, $formattedTime."
            }
            points += summary
            spokenParts += summary
        } else if (canReadReminders && overdue == 0) {
            points += "No pending reminders."
        }

        val noteCount = if (policy("note") == ToolPermission.AUTO_RUN) noteDao.count() else 0
        val canReadList = policy("list") == ToolPermission.AUTO_RUN
        val openListItems = if (canReadList) listItemDao.items("shopping").count { !it.done } else 0
        if (openListItems > 0) {
            val listLine = "$openListItems item${if (openListItems == 1) "" else "s"} on your shopping list."
            points += listLine
            spokenParts += listLine
        }
        if (noteCount > 0) {
            points += "$noteCount note${if (noteCount == 1) "" else "s"} saved locally."
        }

        // 4. Active notification count (only when granted; never exposes OTPs or private bodies)
        val activeCount = if (policy("notifications") == ToolPermission.AUTO_RUN && !mustUnlock()) {
            try { countNotifications(ctx) } catch (_: SecurityException) { 0 }
        } else 0
        if (mustUnlock()) return unlock
        if (activeCount > 0) {
            val notifLine = "$activeCount active notification${if (activeCount == 1) "" else "s"} waiting."
            points += notifLine
            spokenParts += notifLine
        }

        val spoken = if (spokenParts.isEmpty() && (!canReadReminders || !canReadList)) {
            "Some briefing items are hidden by your tool settings."
        } else if (spokenParts.isEmpty()) {
            "You're all caught up—no pending reminders or shopping items right now."
        } else {
            spokenParts.joinToString(" ")
        }
        val local = AssistantResponse(
            spoken = spoken,
            display = "Daily briefing",
            keyPoints = points,
        )
        if (match.slots["weather"] != "true") return local
        if (policy("weather") == ToolPermission.DISABLED) return local.copy(spoken = local.spoken + " Weather is disabled.")
        val offer = weather.offerWeather(homeCity().trim()) { result ->
            if (mustUnlock()) return@offerWeather unlock
            result.copy(display = "Daily briefing", keyPoints = points + result.display)
        }
        if (mustUnlock()) return unlock
        return if (offer.pending == null) local.copy(
            spoken = "${local.spoken} ${offer.spoken}", keyPoints = points + offer.display,
        ) else offer.copy(spoken = "${local.spoken} ${offer.spoken}", keyPoints = points)
    }

    private companion object {
        val agendaCommands = mapOf(
            "plan my week" to WEEK_AHEAD, "agenda for the next seven days" to WEEK_AHEAD,
            "what do i have in the next seven days" to WEEK_AHEAD,
            "plan my day" to "today", "what's on my agenda" to "today", "what is on my agenda" to "today",
            "today's agenda" to "today", "what do i have today" to "today",
            "plan tomorrow" to "tomorrow", "tomorrow's agenda" to "tomorrow", "what do i have tomorrow" to "tomorrow",
        )
        val trigger = Regex(
            """^(?:good morning|daily briefing|morning briefing|give me (?:a |my )?briefing|catch me up|what(?:'s| is) my day looking like|what needs my attention)$""",
        )
    }
}

private fun visibleBriefingNotifications(ctx: SkillContext): Int {
    val context = ctx.appContext
    if (!NotificationAccessService.isGranted(context)) return 0
    return try {
        NotificationAccessService.snapshot()?.count {
            it.packageName != context.packageName && it.notification.visibility != Notification.VISIBILITY_SECRET &&
                it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
        } ?: 0
    } catch (_: SecurityException) {
        0
    }
}


