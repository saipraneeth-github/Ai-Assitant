package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.YesNo
import com.example.myassistant.data.ReminderDao

/**
 * Multi-step voice routines that compose existing local capabilities cleanly in one turn:
 *  - "focus mode" / "pomodoro" [for N minutes]: mutes media volume + starts a focus timer (default 25 min).
 *  - "good night" / "bedtime": mutes media volume + turns off flashlight + reads your next scheduled reminder.
 *  - "save my home/work address as …" / "save place <label> as …": saved destinations (T-074).
 *  - "start my commute": navigation to work + preferred music + an optional ETA text draft that is
 *    only prepared after the user names a contact (explicit review; never auto-sent).
 * Every step reports its own status in keyPoints so a partial failure is visible.
 */
internal class RoutineSkill(
    private val timerSkill: Skill,
    private val deviceSkill: Skill,
    private val reminderDao: ReminderDao,
    private val navigationSkill: Skill? = null,
    private val mediaSkill: Skill? = null,
    private val smsSkill: Skill? = null,
    private val lookupPlace: suspend (String) -> String? = { null },
    private val savePlace: (suspend (String, String) -> Boolean)? = null,
    private val preferredMusicApp: suspend () -> String = { "" },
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
        if (commutePattern.matches(text)) {
            return Match(1.0f, mapOf("kind" to "commute"))
        }
        // Save-place phrases match the raw text so the address keeps its original casing.
        val raw = utterance.raw.trim()
        saveHomeWork.matchEntire(raw)?.let { m ->
            return Match(1.0f, mapOf("kind" to "save_place", "label" to m.groupValues[1], "address" to m.groupValues[2]))
        }
        saveReverse.matchEntire(raw)?.let { m ->
            return Match(1.0f, mapOf("kind" to "save_place", "label" to m.groupValues[2], "address" to m.groupValues[1]))
        }
        saveCustom.matchEntire(raw)?.let { m ->
            return Match(1.0f, mapOf("kind" to "save_place", "label" to m.groupValues[1], "address" to m.groupValues[2]))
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
            "commute" -> runCommute(ctx)
            "save_place" -> savePlaceCommand(match.slots.getValue("label"), match.slots.getValue("address"))
            else -> runBedtime(ctx)
        }
    }

    private suspend fun savePlaceCommand(label: String, address: String): AssistantResponse {
        val saver = savePlace ?: return AssistantResponse("Saved places aren't set up on this device.")
        val ok = saver(label, address)
        return if (ok) AssistantResponse("Saved $label.")
        else AssistantResponse("I couldn't save that place. Use a short label and a non-empty address.")
    }

    private suspend fun runCommute(ctx: SkillContext): AssistantResponse {
        val steps = mutableListOf<String>()
        val work = lookupPlace("work")
        if (work == null) {
            steps += "Navigation: no work address saved. Say \"save my work address as …\" first."
        } else if (navigationSkill == null) {
            steps += "Navigation: not available on this device."
        } else {
            steps += "Navigation: " + runStep(ctx, navigationSkill, "navigate to $work")
        }
        val music = preferredMusicApp().trim()
        if (mediaSkill == null) {
            steps += "Music: not available on this device."
        } else {
            val command = if (music.isNotEmpty()) "play music in app $music" else "play music"
            steps += "Music: " + runStep(ctx, mediaSkill, command)
        }
        val eta = if (smsSkill != null) {
            steps += "ETA draft: say a contact name to prepare a text, or \"no\" to skip."
            etaDraftPrompt(ctx)
        } else {
            steps += "ETA draft: messaging isn't available."
            null
        }
        return AssistantResponse(
            spoken = "Commute routine. ${steps.joinToString(" ")}",
            display = "Commute routine",
            keyPoints = steps,
            pending = eta,
        )
    }

    /**
     * The ETA draft is only prepared after the user names a contact; SmsSkill then opens a
     * reviewable draft in the messaging app. Nothing is ever sent automatically.
     */
    private fun etaDraftPrompt(ctx: SkillContext): PendingAction = object : PendingAction {
        override suspend fun onReply(reply: Utterance): AssistantResponse {
            if (YesNo.isNo(reply.text) || reply.text == "skip") {
                return AssistantResponse("Okay, no ETA draft.")
            }
            val name = reply.raw.trim().take(80)
            if (name.isEmpty()) return AssistantResponse("Okay, no ETA draft.")
            val body = "I'm on my way, leaving now."
            val result = smsSkill!!.run(
                ctx,
                Utterance("text $name saying $body"),
                Match(1f, mapOf("name" to name, "body" to body)),
            )
            return result.copy(keyPoints = result.keyPoints + "ETA draft prepared for review — nothing was sent.")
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
        val commutePattern = Regex("""^(?:start |begin )?(?:my )?commute(?: routine)?$""")
        val saveHomeWork = Regex("""^save (?:my )?(home|work) address as (.+)$""", RegexOption.IGNORE_CASE)
        val saveReverse = Regex("""^save (.+?) as (?:my )?(home|work)$""", RegexOption.IGNORE_CASE)
        val saveCustom = Regex("""^save place ([a-z0-9 -]+) as (.+)$""", RegexOption.IGNORE_CASE)
    }
}
