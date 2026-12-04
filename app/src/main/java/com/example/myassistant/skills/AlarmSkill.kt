package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.TimeParser

/**
 * Sets a system alarm via [AlarmClock.ACTION_SET_ALARM].
 *
 * Note: AlarmClock intents schedule the next occurrence of hour:minute; they cannot target a
 * specific calendar date. "tomorrow at 7" is parsed (dayOffset slot) but the system alarm fires
 * at the next 7:00. Exact-date reminders are ReminderSkill's job (T-025, AlarmManager).
 */
class AlarmSkill : Skill {
    override val id = "alarm"

    override fun match(utterance: Utterance): Match? {
        val t = utterance.text
        if (!setAlarm.containsMatchIn(t)) return null
        val parsed = TimeParser.parse(t) ?: return null
        return Match(
            1.0f,
            mapOf(
                "hour" to parsed.hour.toString(),
                "minute" to parsed.minute.toString(),
                "dayOffset" to parsed.dayOffset.toString(),
            ),
        )
    }

    private companion object {
        val setAlarm = Regex(
            """^(?:(?:please|can you|could you|would you) )*(?:(?:(?:set|create|add|start) (?:an? |my )?)?alarm\b|wake me(?: up)?\b|wake up at\b)""",
        )
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val hour = match.slots.getValue("hour").toInt()
        val minute = match.slots.getValue("minute").toInt()
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, "MyAssistant alarm")
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            ctx.appContext.startActivity(intent)
            AssistantResponse("Alarm set for ${formatClock(hour, minute)}.")
        } catch (e: ActivityNotFoundException) {
            AssistantResponse("I couldn't find a clock app to set the alarm.")
        }
    }
}

/** "6:30 AM", "7 PM" — matches the spoken replies in docs/SPEC_INTENTS.md. */
fun formatClock(hour: Int, minute: Int): String {
    val ampm = if (hour < 12) "AM" else "PM"
    val h12 = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return if (minute == 0) "$h12 $ampm" else "$h12:${minute.toString().padStart(2, '0')} $ampm"
}
