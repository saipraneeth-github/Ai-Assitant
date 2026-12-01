package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.data.ReminderDao

/**
 * Multi-step voice routines that compose existing local capabilities cleanly in one turn:
 *  - "focus mode" / "pomodoro" [for N minutes]: mutes media volume + starts a focus timer (default 25 min).
 *  - "good night" / "bedtime": mutes media volume + turns off flashlight + reads your next scheduled reminder.
 */
internal class RoutineSkill(
    private val timerSkill: Skill,
    private val deviceSkill: Skill,
    private val reminderDao: ReminderDao,
) : Skill {
    override val id = "routine"

    override fun match(utterance: Utterance): Match? {
        val text = utterance.text
        val focus = focusPattern.matchEntire(text)
        if (focus != null) {
            val duration = focus.groupValues[1].ifEmpty { "25 minutes" }
            val seconds = DurationParser.parseExactSeconds(duration)?.takeIf { it in 60..14_400 }
            return Match(1.0f, mapOf("kind" to "focus", "seconds" to seconds?.toString().orEmpty()))
        }
        if (bedtimePattern.matches(text)) {
            return Match(1.0f, mapOf("kind" to "bedtime"))
        }
        return null
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        return when (match.slots.getValue("kind")) {
            "focus" -> {
                val seconds = match.slots.getValue("seconds").toIntOrNull()
                    ?: return AssistantResponse("Choose a focus duration between one minute and four hours.")
                runFocus(ctx, seconds)
            }
            else -> runBedtime(ctx)
        }
    }

    private suspend fun runFocus(ctx: SkillContext, seconds: Int): AssistantResponse {
        val timer = runStep(ctx, timerSkill, "set a timer for ${formatDuration(seconds)}")
        val mute = runStep(ctx, deviceSkill, "mute")
        return AssistantResponse(
            spoken = "$timer $mute",
            display = "Focus routine",
            keyPoints = listOf(timer, mute),
        )
    }

    private suspend fun runBedtime(ctx: SkillContext): AssistantResponse {
        val mute = runStep(ctx, deviceSkill, "mute")
        val torch = runStep(ctx, deviceSkill, "turn off flashlight")
        val next = reminderDao.pending().firstOrNull()
        val reminderNote = if (next != null) {
            "Next reminder: ${next.text}, ${briefingTime(next.triggerAt)}."
        } else {
            "No upcoming reminders scheduled."
        }
        return AssistantResponse(
            spoken = "Good night. $mute $torch $reminderNote",
            display = "Bedtime routine",
            keyPoints = listOf(mute, torch, reminderNote),
        )
    }

    private suspend fun runStep(ctx: SkillContext, skill: Skill, text: String): String {
        val command = Utterance(text)
        val match = skill.match(command) ?: return "I couldn't run $text."
        return skill.run(ctx, command, match).display
    }

    private companion object {
        val focusPattern = Regex("""^(?:start\s+)?(?:focus mode|pomodoro|deep work)(?:\s+for\s+(.+))?$""")
        val bedtimePattern = Regex("""^(?:good night|bedtime|bedtime routine|i(?:'m| am) going to sleep)$""")
    }
}
