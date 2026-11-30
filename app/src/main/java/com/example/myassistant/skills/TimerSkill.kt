package com.example.myassistant.skills

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance

/** Pure parser: easy to unit test, no Android types. */
object DurationParser {
    private val numberWords = mapOf(
        "a" to 1.0, "an" to 1.0, "one" to 1.0, "two" to 2.0, "three" to 3.0, "four" to 4.0, "five" to 5.0,
        "six" to 6.0, "seven" to 7.0, "eight" to 8.0, "nine" to 9.0, "ten" to 10.0, "fifteen" to 15.0,
        "twenty" to 20.0, "thirty" to 30.0, "forty" to 40.0, "sixty" to 60.0,
    )
    private val pattern = Regex(
        """(\d+(?:\.\d+)?|a|an|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty|forty|sixty)\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)\b"""
    )

    /** Returns total seconds, or null if no duration is found. */
    fun parseSeconds(text: String): Int? {
        if ("half an hour" in text || "half hour" in text) return 1800
        val total = pattern.findAll(text).sumOf { m ->
            val value = numberWords[m.groupValues[1]] ?: m.groupValues[1].toDouble()
            // Fixed starter typo: 'h' = hours, 'm' = minutes, otherwise seconds.
            val unit = when (m.groupValues[2].first()) { 'h' -> 3600; 'm' -> 60; else -> 1 }
            value * unit
        }
        return if (total > 0) total.toInt() else null
    }

    /** Used for model-selected slots, where every word must belong to the duration. */
    fun parseExactSeconds(text: String): Int? {
        if (text == "half an hour" || text == "half hour") return 1800
        if (pattern.replace(text, "").trim().let { it.isNotEmpty() && it != "and" }) return null
        return parseSeconds(text)
    }
}

fun formatDuration(totalSeconds: Int): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return listOfNotNull(
        if (h > 0) "$h hour${if (h > 1) "s" else ""}" else null,
        if (m > 0) "$m minute${if (m > 1) "s" else ""}" else null,
        if (s > 0) "$s second${if (s > 1) "s" else ""}" else null,
    ).joinToString(" ")
}

class TimerSkill : Skill {
    override val id = "timer"

    override fun match(utterance: Utterance): Match? {
        val text = utterance.text.removePrefix("please ").removeSuffix(" please")
        val duration = timerBeforeDuration.matchEntire(text)?.groupValues?.get(1)
            ?: durationBeforeTimer.matchEntire(text)?.groupValues?.get(1) ?: return null
        val seconds = DurationParser.parseExactSeconds(duration)?.takeIf { it in 1..86_400 } ?: return null
        return Match(1.0f, mapOf("seconds" to seconds.toString()))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val seconds = match.slots.getValue("seconds").toInt()
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            ctx.appContext.startActivity(intent)
            AssistantResponse("Timer set for ${formatDuration(seconds)}.")
        } catch (e: ActivityNotFoundException) {
            AssistantResponse("I couldn't find a clock app to set the timer.")
        }
    }

    private companion object {
        val timerBeforeDuration = Regex("""(?:(?:set|start) (?:a )?)?timer (?:for )?(.+)""")
        val durationBeforeTimer = Regex("""(?:(?:set|start) (?:a )?)?(.+) timer""")
    }
}
