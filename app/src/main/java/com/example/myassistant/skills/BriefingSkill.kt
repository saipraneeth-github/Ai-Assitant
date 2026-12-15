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
        match.slots["agenda"]?.let { day ->
            val date = java.time.LocalDate.now().plusDays(if (day == "tomorrow") 1L else 0L)
            return reminderAgenda(day, date, java.time.ZoneId.systemDefault(), reminderDao.pending())
        }
        val points = mutableListOf<String>()
        val spokenParts = mutableListOf<String>()

        val pending = reminderDao.pending().filterNot { it.fired }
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
                "1 upcoming reminder: ${next.text} at $formattedTime."
            } else {
                "${upcoming.size} upcoming reminders. Next: ${next.text} at $formattedTime."
            }
            points += summary
            spokenParts += summary
        } else if (overdue == 0) {
            points += "No pending reminders."
        }

        val noteCount = noteDao.count()
        val openListItems = listItemDao.items("shopping").count { !it.done }
        if (openListItems > 0) {
            val listLine = "$openListItems item${if (openListItems == 1) "" else "s"} on your shopping list."
            points += listLine
            spokenParts += listLine
        }
        if (noteCount > 0) {
            points += "$noteCount note${if (noteCount == 1) "" else "s"} saved locally."
        }

        // 4. Active notification count (only when granted; never exposes OTPs or private bodies)
        val activeCount = countNotifications(ctx)
        if (activeCount > 0) {
            val notifLine = "$activeCount active notification${if (activeCount == 1) "" else "s"} waiting."
            points += notifLine
            spokenParts += notifLine
        }

        val spoken = if (spokenParts.isEmpty()) {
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
        val offer = weather.offerWeather(homeCity().trim()) { result ->
            result.copy(display = "Daily briefing", keyPoints = points + result.display)
        }
        return if (offer.pending == null) local.copy(
            spoken = "${local.spoken} ${offer.spoken}", keyPoints = points + offer.display,
        ) else offer.copy(spoken = "${local.spoken} ${offer.spoken}", keyPoints = points)
    }

    private companion object {
        val agendaCommands = mapOf(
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


