package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.ir.IrDatabase
import com.example.myassistant.ir.IrEncoders
import com.example.myassistant.ir.IrHardware
import com.example.myassistant.ir.IrMacro
import com.example.myassistant.ir.IrMacroStore
import com.example.myassistant.ir.IrRemoteProfile
import com.example.myassistant.ir.IrRemoteStore
import com.example.myassistant.ir.IrSignal
import kotlinx.coroutines.delay

/**
 * Controls external appliances (TV, AC, fan, audio, projector, set-top box) via the phone's
 * built-in IR blaster (`ConsumerIrManager`) and opens the Flipper-style IR Remote / Auto-Sweep lab.
 */
internal class IrSkill(
    private val hardware: IrHardware,
    private val store: IrRemoteStore,
    private val macroStore: IrMacroStore? = null,
    private val onOpenRemote: (sweepCategory: String?) -> Unit = {},
) : Skill {
    override val id = "ir_remote"

    override fun match(utterance: Utterance): Match? {
        val text = affirmativePrefix.replaceFirst(utterance.text.replace('’', '\''), "").removeSuffix(" please")
        if (negatedOrConditional.containsMatchIn(text)) return null
        if (openPattern.matches(text)) {
            return Match(1.0f, mapOf("kind" to "open"))
        }
        macroPattern.matchEntire(text)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.isNotEmpty()) return Match(1.0f, mapOf("kind" to "macro", "name" to name))
        }
        sweepPattern.matchEntire(text)?.let { m ->
            return Match(1.0f, mapOf("kind" to "sweep", "target" to m.groupValues[1].trim()))
        }
        sendExplicitPattern.matchEntire(text)?.let { m ->
            val target = m.groupValues[2].trim()
            if (text.startsWith("send ir ") || applianceTarget.containsMatchIn(target)) {
                return transmitMatch(m.groupValues[1], target)
            }
        }
        splitPowerCommand.matchEntire(text)?.let { m ->
            return knownApplianceMatch(m.groupValues[2], m.groupValues[1])
        }
        commandThenTarget.matchEntire(text)?.let { m ->
            return knownApplianceMatch(m.groupValues[1], m.groupValues[2])
        }
        targetThenCommand.matchEntire(text)?.let { m ->
            return knownApplianceMatch(m.groupValues[2], m.groupValues[1])
        }
        return null
    }

    private fun knownApplianceMatch(button: String, rawTarget: String): Match? {
        val target = rawTarget.removePrefix("the ").removePrefix("my ").trim()
        return if (applianceTarget.containsMatchIn(target)) transmitMatch(button, target) else null
    }

    private fun transmitMatch(button: String, target: String): Match {
        val normalizedButton = button.trim()
        val operation = conventionalButtons[normalizedButton] ?: when (powerAction(normalizedButton)) {
            PowerAction.ON -> "power on"
            PowerAction.OFF -> "power off"
            PowerAction.TOGGLE -> "power toggle"
            null -> normalizedButton
        }
        return Match(1.0f, mapOf("kind" to "transmit", "button" to operation, "target" to target))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        return when (match.slots.getValue("kind")) {
            "open" -> {
                onOpenRemote(null)
                AssistantResponse(
                    if (hardware.isSupported) "Opening IR Remote." else "Opening IR Remote. Note: no IR blaster hardware was detected on this device.",
                    origin = AnswerOrigin.LOCAL,
                )
            }
            "sweep" -> {
                val category = normalizeCategory(match.slots.getValue("target"))
                onOpenRemote(category)
                AssistantResponse(
                    if (hardware.isSupported) "Opening IR Auto-Sweep for $category. Point the phone at your $category and tap Start Sweep."
                    else "Opening IR Auto-Sweep for $category, though no IR hardware was detected on this device.",
                    origin = AnswerOrigin.LOCAL,
                )
            }
            "macro" -> runMacro(match.slots.getValue("name"))
            else -> transmitCommand(match.slots.getValue("button"), match.slots.getValue("target"))
        }
    }

    private suspend fun runMacro(name: String): AssistantResponse {
        val macros = macroStore ?: return AssistantResponse("IR macros aren't configured on this device.", origin = AnswerOrigin.LOCAL)
        val macro = try {
            macros.findMatching(name)
        } catch (_: java.io.IOException) {
            return AssistantResponse("I couldn't read your saved IR macros. No signal was sent.")
        }
            ?: return AssistantResponse("I couldn't identify one IR macro. Say its full name.", origin = AnswerOrigin.LOCAL)
        return executeMacro(macro)
    }

    /** Voice and the remote pad must choose the same single target for a saved step. */
    internal suspend fun executeMacro(macro: IrMacro): AssistantResponse {
        if (!hardware.isSupported) {
            return AssistantResponse("This phone does not have a hardware IR blaster.", origin = AnswerOrigin.LOCAL)
        }
        val notes = mutableListOf<String>()
        val profiles = store.list()
        var sent = 0
        for ((idx, step) in macro.steps.withIndex()) {
            val target = resolveUniqueProfile(step.profileQuery, profiles)
            val power = powerAction(step.buttonName)
            val signal = when {
                target == null || step.buttonName.isBlank() -> null
                power != null -> resolvePowerSignal(target, power)
                else -> resolveSignal(target, step.buttonName)
            }
            notes += if (target == null || signal == null) {
                "Step ${idx + 1} skipped. Choose one remote and an exact button."
            } else {
                transmit(target, signal) { sent++ }.display
            }
            if (idx < macro.steps.lastIndex) {
                delay(step.delayAfterMs.coerceIn(150L, 2_000L))
            }
        }
        return AssistantResponse(
            spoken = "Sent $sent of ${macro.steps.size} commands for ${macro.name}.",
            display = "${macro.name} · $sent of ${macro.steps.size} commands sent",
            keyPoints = notes,
            origin = AnswerOrigin.LOCAL,
        )
    }

    private suspend fun transmitCommand(buttonQuery: String, targetQuery: String, onSent: () -> Unit = {}): AssistantResponse {
        if (!hardware.isSupported) {
            return AssistantResponse(
                "This phone does not have a hardware IR blaster. You can still browse or import Flipper .ir files in IR Remote.",
                origin = AnswerOrigin.LOCAL,
            )
        }
        val saved = store.list()
        val power = powerAction(buttonQuery)
        if (power != null) {
            val target = resolveUniqueProfile(targetQuery, saved) ?: return AssistantResponse(
                "I couldn't identify one IR remote for $targetQuery. Name a specific saved remote or open IR Remote to set one up.",
            )
            val signal = resolvePowerSignal(target, power) ?: return AssistantResponse(
                if (power == PowerAction.TOGGLE) "${target.name} doesn't have a power toggle button."
                else "${target.name} doesn't have a separate power ${power.name.lowercase()} button. I didn't send a toggle.",
            )
            return transmit(target, signal, onSent)
        }

        val profile = resolveUniqueProfile(targetQuery, saved)
            ?: return AssistantResponse(
                "I couldn't identify one IR remote for $targetQuery. Name a specific remote or open IR Lab.",
                origin = AnswerOrigin.LOCAL,
            )
        val signal = resolveSignal(profile, buttonQuery)
            ?: return AssistantResponse(
                "${profile.name} doesn't have a $buttonQuery button. Open IR Remote to see its buttons.",
                origin = AnswerOrigin.LOCAL,
            )
        return transmit(profile, signal, onSent)
    }

    private suspend fun transmit(profile: IrRemoteProfile, signal: IrSignal, onSent: () -> Unit): AssistantResponse =
        hardware.transmit(signal).fold(
            onSuccess = { wave ->
                onSent()
                AssistantResponse(
                    spoken = "Sent ${signal.name} to ${profile.name}.",
                    display = "${profile.name}: ${signal.name} (${signal.protocol.wireName}, ${wave.frequencyHz / 1000} kHz)",
                    origin = AnswerOrigin.LOCAL,
                )
            },
            onFailure = { err ->
                AssistantResponse(
                    "IR transmit failed: ${err.message ?: "hardware error"}.",
                    origin = AnswerOrigin.LOCAL,
                )
            },
        )

    private enum class PowerAction { ON, OFF, TOGGLE }

    private fun powerAction(button: String): PowerAction? = when (button.lowercase().filter(Char::isLetterOrDigit)) {
        "poweron", "turnon", "switchon", "on" -> PowerAction.ON
        "poweroff", "turnoff", "switchoff", "off" -> PowerAction.OFF
        "power", "pwr", "toggle", "togglepower", "powertoggle", "poweronoff", "onoff" -> PowerAction.TOGGLE
        else -> null
    }

    private fun resolveUniqueProfile(query: String, saved: List<IrRemoteProfile>): IrRemoteProfile? {
        val target = normalizeTarget(query)
        val builtIn = IrDatabase.builtInProfiles
        val exactSaved = saved.filter { normalizeTarget(it.name) == target }
        if (exactSaved.isNotEmpty()) return exactSaved.singleOrNull()
        if (isGenericCategoryQuery(target)) {
            // Category wording is sufficient only when one saved device owns that category.
            return saved.singleOrNull { it.category.equals(normalizeCategory(target), ignoreCase = true) }
        }
        val exactBuiltIn = builtIn.filter { normalizeTarget(it.name) == target }
        if (exactBuiltIn.isNotEmpty()) return exactBuiltIn.singleOrNull()
        fun IrRemoteProfile.matchesBrand(): Boolean {
            val category = normalizeTarget(this.category)
            return brand.split('/').map(::normalizeTarget).filter(String::isNotBlank).any {
                target == it || target == "$it $category"
            }
        }
        val savedBrand = saved.filter { it.matchesBrand() }
        if (savedBrand.isNotEmpty()) return savedBrand.singleOrNull()
        return builtIn.singleOrNull { it.matchesBrand() }
    }

    private fun resolvePowerSignal(profile: IrRemoteProfile, action: PowerAction): IrSignal? {
        val signal = profile.signals.singleOrNull { powerAction(it.name) == action } ?: return null
        if (action == PowerAction.TOGGLE) return signal
        // A profile can give different labels to the same toggle waveform.
        val wave = runCatching { IrEncoders.encode(signal) }.getOrNull() ?: return null
        val hasConflictingCode = profile.signals.any { other ->
            val otherAction = powerAction(other.name)
            otherAction != null && otherAction != action &&
                runCatching { IrEncoders.encode(other) }.getOrNull() == wave
        }
        return signal.takeUnless { hasConflictingCode }
    }

    private fun isGenericCategoryQuery(raw: String): Boolean {
        val n = normalizeTarget(raw)
        return n in setOf("tv", "ac", "fan", "audio", "soundbar", "projector", "stb")
    }


    private fun resolveSignal(profile: IrRemoteProfile, buttonQuery: String): IrSignal? {
        val b = buttonQuery.lowercase().trim()
        val aliases = when (b) {
            "vol+", "volume up", "louder" -> listOf("vol+", "volume up", "vol_up", "vol up")
            "vol-", "volume down", "quieter" -> listOf("vol-", "volume down", "vol_dn", "vol_down", "vol down")
            "ch+", "channel up", "next channel" -> listOf("ch+", "channel up", "ch_next", "ch_up")
            "ch-", "channel down", "previous channel" -> listOf("ch-", "channel down", "ch_prev", "ch_dn")
            "speed+", "speed up", "faster" -> listOf("speed+", "boost")
            "speed-", "speed down", "slower" -> listOf("speed-", "sleep")
            "temp+", "warmer", "temperature up" -> listOf("temp+")
            "temp-", "cooler", "temperature down" -> listOf("temp-")
            "input", "source", "hdmi" -> listOf("input", "source")
            else -> listOf(b)
        }
        val exact = profile.signals.filter { it.name.equals(b, ignoreCase = true) }
        if (exact.isNotEmpty()) return exact.singleOrNull()
        fun key(name: String) = name.lowercase().filter { it.isLetterOrDigit() || it == '+' || it == '-' }
        val keys = (aliases + b).map(::key).filter(String::isNotEmpty)
        return profile.signals.singleOrNull { key(it.name) in keys }
    }

    private fun normalizeTarget(raw: String): String = raw.lowercase()
        .replace("television", "tv")
        .replace("air conditioner", "ac")
        .replace("set top box", "stb")
        .trim()

    private fun normalizeCategory(raw: String): String = when {
        raw.contains("tv", true) || raw.contains("television", true) -> "TV"
        raw.contains("fan", true) -> "Fan"
        raw.contains("ac", true) || raw.contains("air conditioner", true) -> "AC"
        raw.contains("audio", true) || raw.contains("soundbar", true) || raw.contains("speaker", true) -> "Audio"
        raw.contains("projector", true) -> "Projector"
        raw.contains("stb", true) || raw.contains("set top box", true) -> "STB"
        else -> "TV"
    }

    // Match a whole affirmative command rather than looking independently for verbs and devices.
    private companion object {
        val affirmativePrefix = Regex("""^(?:(?:(?:hey|ok|okay) (?:jarvis|echo|assistant)|please|can you|could you|would you)\s+)+""")
        val negatedOrConditional = Regex(
            """\b(?:don'?t|doesn'?t|shouldn'?t|wouldn'?t|couldn'?t|won'?t|can'?t|not|never|no|unless|if|instead|except|without|avoid|rather than|and then|before|after|tomorrow|later|next week)\b""",
        )
        val macroPattern = Regex("""^(?:run|execute|start)\s+(?:ir\s+)?macro\s+(.+)$""", RegexOption.IGNORE_CASE)
        val openPattern = Regex("""^(?:open|launch|show)\s+(?:the\s+)?(?:ir\s+remote|universal\s+remote|ir\s+blaster|infrared(?:\s+remote)?|flipper(?:\s+remote|\s+ir)?)$""")
        val sweepPattern = Regex("""^(?:sweep|auto[- ]?sweep|auto[- ]?scan|scan|brute[- ]?force)\s+(?:for\s+)?(?:the\s+)?(tv|television|ac|air conditioner|fan|projector|audio|soundbar|stb|set top box)(?:\s+power)?$""")
        val applianceTarget = Regex(
            """\b(?:bravia|epson|benq|atomberg|voltas|soundbar|set[- ]top[- ]box|air conditioner|television|tv|ac|fan|projector|audio|stb)\b""",
        )
        val conventionalButtons = mapOf(
            "mute" to "mute", "unmute" to "mute",
            "volume up" to "vol+", "turn up the volume" to "vol+", "turn up volume" to "vol+",
            "increase the volume" to "vol+", "increase volume" to "vol+", "louder" to "vol+", "vol up" to "vol+",
            "volume down" to "vol-", "turn down the volume" to "vol-", "turn down volume" to "vol-",
            "lower the volume" to "vol-", "lower volume" to "vol-", "decrease the volume" to "vol-",
            "decrease volume" to "vol-", "quieter" to "vol-", "vol down" to "vol-",
            "channel up" to "ch+", "next channel" to "ch+", "ch up" to "ch+",
            "channel down" to "ch-", "previous channel" to "ch-", "ch down" to "ch-",
            "speed up" to "speed+", "faster" to "speed+", "increase the fan speed" to "speed+",
            "increase fan speed" to "speed+", "increase speed" to "speed+",
            "speed down" to "speed-", "slower" to "speed-", "decrease the fan speed" to "speed-",
            "decrease fan speed" to "speed-", "reduce fan speed" to "speed-", "reduce speed" to "speed-",
            "temperature up" to "temp+", "temp up" to "temp+", "warmer" to "temp+",
            "increase temperature" to "temp+", "increase the temperature" to "temp+",
            "temperature down" to "temp-", "temp down" to "temp-", "cooler" to "temp-",
            "decrease temperature" to "temp-", "lower the temperature" to "temp-", "lower temperature" to "temp-",
            "switch input" to "input", "change input" to "input", "input" to "input", "source" to "input", "hdmi" to "input",
        )
        val powerVerbs = setOf("turn on", "switch on", "power on", "turn off", "switch off", "power off", "toggle power", "power toggle", "toggle", "power")
        val buttons = (powerVerbs + conventionalButtons.keys).sortedByDescending(String::length).joinToString("|") { Regex.escape(it) }
        // An explicit brand/model/room label is allowed; a second clause is not a target.
        const val target = """(?!.*\b(?:and|or|but|should|would|could|when|while|then|because)\b)[\p{L}\p{N}][\p{L}\p{N} _./()-]{0,59}?"""
        val sendExplicitPattern = Regex("""^send\s+(?:ir\s+)?(.+?)\s+(?:to|on)\s+(?:the\s+)?($target)$""")
        val commandThenTarget = Regex("""^($buttons)\s+(?:(?:on|for|to)\s+)?($target)$""")
        val targetThenCommand = Regex("""^($target)\s+($buttons|on|off)$""")
        val splitPowerCommand = Regex("""^(?:turn|switch)\s+($target)\s+(on|off)$""")
    }
}
