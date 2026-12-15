package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.core.YesNo
import com.example.myassistant.data.CustomRoutineStore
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
    private val irSkill: Skill? = null,
    private val onOpenCommuteMode: () -> Unit = {},
    private val customRoutineStore: CustomRoutineStore? = null,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val executeRoutedStep: (suspend (SkillContext, String) -> AssistantResponse?)? = null,
) : Skill {
    override val id = "routine"

    private suspend fun upcomingReminders(): List<com.example.myassistant.data.ReminderEntity> {
        val rows = reminderDao.pending()
        val now = nowMillis()
        return rows.filter { !it.fired && it.triggerAt > now }.sortedBy { it.triggerAt }
    }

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
        if (commuteHomePattern.matches(text)) {
            return Match(1.0f, mapOf("kind" to "commute", "destination" to "home"))
        }
        if (commutePattern.matches(text)) {
            return Match(1.0f, mapOf("kind" to "commute", "destination" to "work"))
        }
        drivingModePattern.matchEntire(text)?.let { m ->
            return Match(1.0f, mapOf("kind" to "driving", "destination" to m.groupValues[1].trim()))
        }
        if (morningPattern.matches(text)) {
            return Match(1.0f, mapOf("kind" to "morning"))
        }
        if (moviePattern.matches(text)) {
            return Match(1.0f, mapOf("kind" to "movie"))
        }
        if (listRoutinesPattern.matches(text)) {
            return Match(1.0f, mapOf("kind" to "list_custom"))
        }
        createRoutinePattern.matchEntire(utterance.raw.trim())?.let { m ->
            return Match(1.0f, mapOf("kind" to "create_custom", "name" to m.groupValues[1].trim(), "steps" to m.groupValues[2].trim()))
        }
        deleteRoutinePattern.matchEntire(text)?.let { m ->
            return Match(1.0f, mapOf("kind" to "delete_custom", "name" to m.groupValues[1].trim()))
        }
        runCustomPattern.matchEntire(text)?.let { m ->
            val mode = when (m.groupValues[1]) {
                "preview", "resume", "discard" -> m.groupValues[1]
                else -> "run"
            }
            return Match(1.0f, mapOf("kind" to "run_custom", "mode" to mode, "name" to m.groupValues[2].trim()))
        }
        // Save-place phrases match the raw text so the address keeps its original casing.
        val raw = utterance.raw.trim()
        saveHomeWork.matchEntire(raw)?.let { m ->
            return Match(1.0f, mapOf("kind" to "save_place", "label" to m.groupValues[1].lowercase(), "address" to m.groupValues[2]))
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
            "commute" -> runCommute(ctx, match.slots["destination"].orEmpty().ifBlank { "work" })
            "driving" -> runDrivingMode(ctx, match.slots["destination"].orEmpty())
            "morning" -> runMorning(ctx)
            "movie" -> runMovieMode(ctx)
            "list_custom" -> listCustomRoutines()
            "create_custom" -> createCustomRoutine(match.slots.getValue("name"), match.slots.getValue("steps"))
            "delete_custom" -> deleteCustomRoutine(match.slots.getValue("name"))
            "run_custom" -> runCustomRoutine(ctx, match.slots.getValue("name"), match.slots["mode"] ?: "run")
            "save_place" -> savePlaceCommand(match.slots.getValue("label"), match.slots.getValue("address"))
            else -> runBedtime(ctx)
        }
    }

    private suspend fun listCustomRoutines(): AssistantResponse {
        val store = customRoutineStore ?: return AssistantResponse("Custom routines aren't configured.")
        val all = store.list()
        if (all.isEmpty()) {
            return AssistantResponse("You don't have any custom routines yet. Say \"create routine study mode to mute and set a timer for 45 minutes\".")
        }
        val lines = all.map { "${it.name}: ${it.steps.joinToString(" -> ")}" }
        return AssistantResponse(
            spoken = "You have ${all.size} custom routine${if (all.size == 1) "" else "s"}: ${all.joinToString(", ") { it.name }}.",
            display = "Custom routines",
            keyPoints = lines,
        )
    }

    private suspend fun createCustomRoutine(name: String, rawSteps: String): AssistantResponse {
        val store = customRoutineStore ?: return AssistantResponse("Custom routines aren't configured.")
        val steps = rawSteps.split(Regex("""\s+(?:and then|then|and)\s+|\s*,\s*""", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (name.isBlank() || steps.isEmpty()) {
            return AssistantResponse("Give a routine name and at least one step, like \"create routine study mode to mute and set a timer for 30 minutes\".")
        }
        val saved = store.save(name, steps)
        return AssistantResponse(
            spoken = "Saved routine ${saved.name} with ${saved.steps.size} step${if (saved.steps.size == 1) "" else "s"}. Say run routine ${saved.name} anytime.",
            display = "Saved routine · ${saved.name}",
            keyPoints = saved.steps,
        )
    }

    private suspend fun deleteCustomRoutine(name: String): AssistantResponse {
        val store = customRoutineStore ?: return AssistantResponse("Custom routines aren't configured.")
        return if (store.delete(name)) AssistantResponse("Deleted routine $name.")
        else AssistantResponse("I couldn't find a custom routine named $name.")
    }

    private suspend fun runCustomRoutine(ctx: SkillContext, name: String, mode: String): AssistantResponse {
        val store = customRoutineStore ?: return AssistantResponse("Custom routines aren't configured.")
        val executor = executeRoutedStep
            ?: return AssistantResponse("Custom routine execution isn't wired on this device.")
        return RoutineWorkflow(store) { step -> executor(ctx, step) }.request(mode, name)
    }

    private suspend fun savePlaceCommand(label: String, address: String): AssistantResponse {
        val saver = savePlace ?: return AssistantResponse("Saved places aren't set up on this device.")
        val ok = saver(label, address)
        return if (ok) AssistantResponse("Saved $label.")
        else AssistantResponse("I couldn't save that place. Use a short label and a non-empty address.")
    }

    private suspend fun runCommute(ctx: SkillContext, placeLabel: String = "work"): AssistantResponse {
        val steps = mutableListOf<String>()
        val targetAddress = lookupPlace(placeLabel)
        if (targetAddress == null) {
            steps += "Navigation: no $placeLabel address saved. Say \"save my $placeLabel address as …\" first."
        } else if (navigationSkill == null) {
            steps += "Navigation: not available on this device."
        } else {
            steps += "Navigation: " + runStep(ctx, navigationSkill, "navigate to $targetAddress")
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
        val title = if (placeLabel == "home") "Commute home" else "Commute routine"
        return AssistantResponse(
            spoken = "$title. ${steps.joinToString(" ")}",
            display = title,
            keyPoints = steps,
            pending = eta,
        )
    }

    private suspend fun runDrivingMode(ctx: SkillContext, destination: String): AssistantResponse {
        onOpenCommuteMode()
        val steps = mutableListOf<String>()
        if (destination.isNotBlank()) {
            val resolved = lookupPlace(destination.lowercase()) ?: destination
            steps += if (navigationSkill != null) {
                "Navigation: " + runStep(ctx, navigationSkill, "navigate to $resolved")
            } else {
                "Navigation: not available on this device."
            }
        }
        val music = preferredMusicApp().trim()
        if (mediaSkill != null) {
            val command = if (music.isNotEmpty()) "play music in app $music" else "play music"
            steps += "Music: " + runStep(ctx, mediaSkill, command)
        }
        val next = upcomingReminders().firstOrNull()
        val reminderNote = if (next != null) {
            "Next reminder: ${next.text}, ${briefingTime(next.triggerAt)}."
        } else {
            "No upcoming reminders."
        }
        steps += reminderNote
        if (destination.isBlank()) {
            steps += "Say a destination to start navigation, or ask me to call or message hands-free."
        }
        return AssistantResponse(
            spoken = "Driving mode ready. ${steps.joinToString(" ")}",
            display = "Driving mode",
            keyPoints = steps,
        )
    }

    private suspend fun runMorning(ctx: SkillContext): AssistantResponse {
        val steps = mutableListOf<String>()
        val pending = upcomingReminders()
        steps += if (pending.isEmpty()) {
            "No upcoming reminders today."
        } else {
            val next = pending.first()
            "${pending.size} upcoming reminder${if (pending.size == 1) "" else "s"}. Next: ${next.text}, ${briefingTime(next.triggerAt)}."
        }
        val unmute = runStep(ctx, deviceSkill, "unmute")
        steps += unmute
        return AssistantResponse(
            spoken = "Good morning. ${steps.joinToString(" ")}",
            display = "Morning routine",
            keyPoints = steps,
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
            val sms = smsSkill ?: return AssistantResponse("Okay, no ETA draft.")
            val result = sms.run(
                ctx,
                Utterance("text $name saying $body"),
                Match(1f, mapOf("name" to name, "body" to body)),
            )
            return result.copy(keyPoints = result.keyPoints + "ETA request — nothing was sent.")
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
        val steps = mutableListOf(
            runStep(ctx, deviceSkill, "mute"),
            runStep(ctx, deviceSkill, "turn off flashlight"),
        )
        irSkill?.let { ir ->
            val tvStep = runOptionalIrStep(ctx, ir, "turn off tv")
            if (tvStep != null) steps += tvStep
        }
        val next = upcomingReminders().firstOrNull()
        val reminderNote = if (next != null) {
            "Next reminder: ${next.text}, ${briefingTime(next.triggerAt)}."
        } else {
            "No upcoming reminders scheduled."
        }
        steps += reminderNote
        return AssistantResponse(
            spoken = "Good night. ${steps.joinToString(" ")}",
            display = "Bedtime routine",
            keyPoints = steps,
        )
    }

    private suspend fun runMovieMode(ctx: SkillContext): AssistantResponse {
        val steps = mutableListOf<String>()
        irSkill?.let { ir ->
            val tvStep = runOptionalIrStep(ctx, ir, "turn on tv")
            if (tvStep != null) steps += tvStep
        }
        steps += runStep(ctx, deviceSkill, "turn off flashlight")
        steps += runStep(ctx, deviceSkill, "unmute")
        return AssistantResponse(
            spoken = "Movie mode ready. ${steps.joinToString(" ")}",
            display = "Movie mode",
            keyPoints = steps,
        )
    }

    private suspend fun runOptionalIrStep(ctx: SkillContext, ir: Skill, text: String): String? {
        val command = Utterance(text)
        val match = ir.match(command) ?: return null
        val display = ir.run(ctx, command, match).display
        if (display.contains("no ir blaster", ignoreCase = true) || display.contains("couldn't find", ignoreCase = true)) {
            return null
        }
        return display
    }

    private suspend fun runStep(ctx: SkillContext, skill: Skill, text: String): String {
        val command = Utterance(text)
        val match = skill.match(command) ?: return "I couldn't run $text."
        val res = skill.run(ctx, command, match)
        return if (res.pending != null || res.needsPermission != null) "Skipped $text (${res.display})." else res.display
    }

    private companion object {
        val focusPattern = Regex("""^(?:start\s+)?(?:focus mode|pomodoro|deep work)(?:\s+for\s+(.+))?$""")
        val bedtimePattern = Regex("""^(?:good night|bedtime|bedtime routine|i(?:'m| am) going to sleep)$""")
        val commutePattern = Regex("""^(?:start |begin )?(?:my )?commute(?: to work| routine)?$""")
        val commuteHomePattern = Regex("""^(?:(?:start |begin )?(?:my )?commute home|heading home|leaving work)$""")
        val drivingModePattern = Regex("""^(?:start\s+)?(?:driving|car)\s+mode(?:\s+(?:to|for)\s+(.+))?$""")
        val morningPattern = Regex("""^(?:start\s+my\s+day|morning\s+routine)$""")
        val moviePattern = Regex("""^(?:(?:start|turn on|enable|activate)\s+)?(?:movie|cinema)\s*(?:mode|night)$""")
        val listRoutinesPattern = Regex("""^(?:list|show)(?: my)?(?: custom)? routines$""")
        val createRoutinePattern = Regex("""^(?:create|save|add)\s+(?:a\s+)?routine\s+(.+?)\s+(?:to|that|:)\s+(.+)$""", RegexOption.IGNORE_CASE)
        val deleteRoutinePattern = Regex("""^(?:delete|remove)\s+(?:my\s+)?routine\s+(.+)$""")
        val runCustomPattern = Regex("""^(run|start|execute|preview|resume|discard)\s+routine\s+(.+)$""")
        val saveHomeWork = Regex("""^(?:save|set) (?:my )?(home|work) address (?:as|to) (.+)$""", RegexOption.IGNORE_CASE)
        val saveReverse = Regex("""^save (.+?) as (?:my )?(home|work)$""", RegexOption.IGNORE_CASE)
        val saveCustom = Regex("""^save place ([a-z0-9 -]+) as (.+)$""", RegexOption.IGNORE_CASE)
    }
}
