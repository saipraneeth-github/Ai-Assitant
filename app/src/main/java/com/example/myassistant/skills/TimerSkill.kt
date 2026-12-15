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
    private val small = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen".split(' ')
    private val tens = "twenty thirty forty fifty sixty seventy eighty ninety".split(' ')
    private val numberWords = buildMap<String, Int> {
        put("a", 1)
        put("an", 1)
        small.forEachIndexed { index, word -> put(word, index) }
        tens.forEachIndexed { index, word ->
            val n = (index + 2) * 10
            put(word, n)
            for (unit in 1..9) put("$word ${small[unit]}", n + unit)
        }
    }
    private val pattern = Regex(
        """(?<![\w.])(\d+(?:\.\d+)?|${numberWords.keys.sortedByDescending { it.length }.joinToString("|")})\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)\b""",
    )

    private fun normalize(text: String) = text.trim().lowercase()
        .replace(Regex("""(?<=[a-z])-(?=[a-z])"""), " ")
        .replace(Regex("""\bhalf (?:an )?hour\b"""), "30 minutes")
        .replace(Regex("""\s+"""), " ")

    fun parseSeconds(text: String): Int? = parse(normalize(text), exact = false)
    fun parseExactSeconds(text: String): Int? = parse(normalize(text), exact = true)

    private fun parse(text: String, exact: Boolean): Int? {
        if (text.length > 512) return null
        var total = 0L
        var end = 0
        for (part in pattern.findAll(text)) {
            if (exact && text.substring(end, part.range.first).trim().let { it.isNotEmpty() && (end == 0 || it != "and") }) return null
            val token = part.groupValues[1]
            val value = numberWords[token]?.toBigDecimal() ?: token.toBigDecimalOrNull() ?: return null
            val factor = when (part.groupValues[2].first()) { 'h' -> 3600; 'm' -> 60; else -> 1 }
            // A fractional hour or minute is fine; a fractional second cannot be handed to Clock.
            val seconds = runCatching { (value * factor.toBigDecimal()).intValueExact() }.getOrNull() ?: return null
            total += seconds
            if (total > Int.MAX_VALUE) return null
            end = part.range.last + 1
        }
        if (exact && end != text.length) return null
        return total.toInt().takeIf { it > 0 }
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

class TimerSkill(
    private val openTimer: (SkillContext, Int) -> Unit = { ctx, seconds ->
        ctx.appContext.startActivity(Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    },
) : Skill {
    override val id = "timer"

    override fun match(utterance: Utterance): Match? {
        val text = utterance.text.removePrefix("please ").removeSuffix(" please")
        val duration = timerBeforeDuration.matchEntire(text)?.groupValues?.get(1)
            ?: durationBeforeTimer.matchEntire(text)?.groupValues?.get(1) ?: return null
        val seconds = DurationParser.parseExactSeconds(duration)?.takeIf { it in 1..86_400 }
            ?: return if (Regex("""\b\d+\.\d+\s*(?:seconds?|secs?)\b""").containsMatchIn(duration))
                Match(1f, mapOf("clarify" to "true")) else null
        return Match(1.0f, mapOf("seconds" to seconds.toString()))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val seconds = match.slots["seconds"]?.toIntOrNull()?.takeIf { it in 1..86_400 }
            ?: return AssistantResponse("Please give the timer length in whole seconds, up to one day.")
        return try {
            openTimer(ctx, seconds)
            AssistantResponse("I sent the timer request to Clock for ${formatDuration(seconds)}.")
        } catch (e: ActivityNotFoundException) {
            AssistantResponse("I couldn't find a clock app to set the timer.")
        } catch (_: SecurityException) {
            AssistantResponse("Android didn't let me send the timer request to Clock.")
        }
    }

    private companion object {
        val timerBeforeDuration = Regex("""(?:(?:set|start) (?:a )?)?timer (?:for )?(.+)""")
        val durationBeforeTimer = Regex("""(?:(?:set|start) (?:a )?)?(.+) timer""")
    }
}
