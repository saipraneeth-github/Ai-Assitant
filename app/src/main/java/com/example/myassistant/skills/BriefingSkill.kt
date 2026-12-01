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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
    private val homeCity: suspend () -> String,
) : Skill {
    override val id = "briefing"

    override fun match(utterance: Utterance): Match? {
        val includeWeather = utterance.text.endsWith(" with weather")
        return if (trigger.matches(utterance.text.removeSuffix(" with weather"))) {
            Match(1f, mapOf("weather" to includeWeather.toString()))
        } else null
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val points = mutableListOf<String>()
        val spokenParts = mutableListOf<String>()

        val upcoming = reminderDao.pending()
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
        } else {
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

private val briefingTimeFormat = DateTimeFormatter.ofPattern("EEE, MMM d 'at' h:mm a")

internal fun briefingTime(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis)
    .atZone(ZoneId.systemDefault()).format(briefingTimeFormat)
