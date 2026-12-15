package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.ReminderClock

/**
 * Hands off an undated, one-off alarm to Android Clock. ACTION_SET_ALARM has
 * no one-off date field; EXTRA_DAYS controls repetition, not the requested date.
 */
class AlarmSkill(
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val openClock: (SkillContext, Int, Int) -> Unit = ::launchClock,
) : Skill {
    override val id = "alarm"

    override fun match(utterance: Utterance): Match? {
        val text = utterance.text
        val prefix = setAlarm.find(text) ?: return null
        val phrase = text.substring(prefix.range.last + 1).trim().removePrefix("for ").removeSuffix(" please")
        val parsed = ReminderClock.parse(phrase)?.resolveForToday(nowMillis())
        val unsupportedSchedule = scheduleQualifier.containsMatchIn(text) || parsed?.day != null && parsed.day != "today"
        if (phrase.isBlank() && !unsupportedSchedule) return null
        return Match(1f, buildMap {
            if (parsed != null && (!parsed.needsPeriod || unsupportedSchedule)) {
                val hour = when (parsed.period) {
                    "am" -> parsed.hour % 12
                    "pm" -> parsed.hour % 12 + 12
                    else -> parsed.hour
                }
                put("hour", hour.toString())
                put("minute", parsed.minute.toString())
                put("dayOffset", if (parsed.day == "tomorrow") "1" else "0")
            }
            if (unsupportedSchedule) put("unsupportedSchedule", "true")
        })
    }

    private companion object {
        val setAlarm = Regex(
            """^(?:(?:please|can you|could you|would you) )*(?:(?:(?:set|create|add|start) (?:an? |my )?)?alarm\b|wake me(?: up)?\b|wake up at\b)""",
        )
        val scheduleQualifier = Regex(
            """\b(?:today|tonight|tomorrow|yesterday|next|every|each|daily|weekly|monthly|weekdays?|weekends?|mon|tues?|wed|thu(?:r|rs)?|fri|sat|sun|this (?:morning|afternoon|evening|night)|(?:mon|tues|wednes|thurs|fri|satur|sun)days?|jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?|in\b.*?\b(?:days?|weeks?|months?|hours?|minutes?)|on (?:the )?\d+(?:st|nd|rd|th)?\b|for (?:the )?\d+(?:st|nd|rd|th)\b)\b|\b\d{1,4}[-/.]\d{1,2}(?:[-/.]\d{1,4})?\b""",
        )

        fun launchClock(ctx: SkillContext, hour: Int, minute: Int) {
            ctx.appContext.startActivity(
                Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_MESSAGE, "MyAssistant alarm")
                    putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        if (match.slots["unsupportedSchedule"] == "true" || match.slots["dayOffset"] == "1") {
            return AssistantResponse(
                "I didn't set an alarm. I can only send a time to Clock, not that schedule. " +
                    "You can ask me for a dated reminder or check your Clock app.",
            )
        }
        val hour = match.slots["hour"]?.toIntOrNull()?.takeIf { it in 0..23 }
        val minute = match.slots["minute"]?.toIntOrNull()?.takeIf { it in 0..59 }
        if (hour == null || minute == null) {
            return AssistantResponse("I didn't set an alarm. What time should I use? Include AM or PM.")
        }
        return try {
            openClock(ctx, hour, minute)
            AssistantResponse("I sent the ${formatClock(hour, minute)} alarm request to Clock.")
        } catch (_: ActivityNotFoundException) {
            AssistantResponse("I couldn't find a clock app to set the alarm.")
        } catch (_: SecurityException) {
            AssistantResponse("Android didn't let me send the alarm request to Clock.")
        }
    }
}

/** "6:30 AM", "7 PM" - spoken clock formats. */
fun formatClock(hour: Int, minute: Int): String {
    val ampm = if (hour < 12) "AM" else "PM"
    val h12 = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return if (minute == 0) "$h12 $ampm" else "$h12:${minute.toString().padStart(2, '0')} $ampm"
}
