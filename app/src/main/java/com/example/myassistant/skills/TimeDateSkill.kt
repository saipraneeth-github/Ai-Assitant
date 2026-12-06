package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Instant offline clock and calendar-date answers so daily time/date questions never hit the
 * local LLM or web search.
 */
internal class TimeDateSkill(
    private val now: () -> LocalDateTime = { LocalDateTime.now() },
) : Skill {
    override val id = "time_date"

    override fun match(utterance: Utterance): Match? {
        val text = utterance.text
        if (disallowedWords.containsMatchIn(text)) return null
        return when {
            timePattern.matches(text) -> Match(1.0f, mapOf("kind" to "time"))
            datePattern.matches(text) -> Match(1.0f, mapOf("kind" to "date"))
            dayPattern.matches(text) -> Match(1.0f, mapOf("kind" to "day"))
            else -> null
        }
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val current = now()
        val locale = Locale.getDefault()
        val message = when (match.slots.getValue("kind")) {
            "time" -> {
                val time = current.format(DateTimeFormatter.ofPattern("h:mm a", locale))
                "It's $time."
            }
            "day" -> {
                val day = current.format(DateTimeFormatter.ofPattern("EEEE, MMMM d", locale))
                "Today is $day."
            }
            else -> {
                val full = current.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", locale))
                "Today is $full."
            }
        }
        return AssistantResponse(message, origin = AnswerOrigin.LOCAL)
    }

    private companion object {
        val disallowedWords = Regex("""\b(?:reminder|reminders|alarm|alarms|timer|timers|meeting|event|calendar|weather|in)\b""")
        val timePattern = Regex(
            """^(?:what(?:'s| is)?(?: the)? )?(?:current )?time(?: is it)?(?: right now| now)?$|^(?:tell me|check) the time$""",
        )
        val datePattern = Regex(
            """^(?:what(?:'s| is)?(?: the)? )?(?:today(?:'s)? )?date(?: is it)?(?: today)?$""",
        )
        val dayPattern = Regex(
            """^what day(?: of the week)? is it(?: today)?$|^what(?:'s| is) the day(?: today)?$""",
        )
    }
}
