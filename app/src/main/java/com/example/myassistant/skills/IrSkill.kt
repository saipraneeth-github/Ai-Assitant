package com.example.myassistant.skills

import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Utterance
import com.example.myassistant.ir.IrDatabase
import com.example.myassistant.ir.IrHardware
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
        val text = utterance.text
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
            val hasIrPrefix = Regex("""^send\s+ir\s+""").containsMatchIn(text)
            val button = m.groupValues[1].trim()
            val target = m.groupValues[2].trim()
            if (hasIrPrefix || targetPattern.containsMatchIn(target)) {
                return Match(1.0f, mapOf("kind" to "transmit", "button" to button, "target" to target))
            }
        }
        val button = extractButton(text) ?: return null
        val target = extractTarget(text) ?: return null
        return Match(1.0f, mapOf("kind" to "transmit", "button" to button, "target" to target))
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
        val macro = macros.findMatching(name)
            ?: return AssistantResponse("I couldn't find an IR macro named $name.", origin = AnswerOrigin.LOCAL)
        if (!hardware.isSupported) {
            return AssistantResponse("This phone does not have a hardware IR blaster.", origin = AnswerOrigin.LOCAL)
        }
        val notes = mutableListOf<String>()
        for ((idx, step) in macro.steps.withIndex()) {
            val res = transmitCommand(step.buttonName, step.profileQuery)
            notes += res.display
            if (idx < macro.steps.lastIndex) {
                delay(step.delayAfterMs.coerceIn(150L, 2_000L))
            }
        }
        return AssistantResponse(
            spoken = "Ran IR macro ${macro.name} (${macro.steps.size} steps).",
            display = "IR Macro · ${macro.name}",
            keyPoints = notes,
            origin = AnswerOrigin.LOCAL,
        )
    }

    private suspend fun transmitCommand(buttonQuery: String, targetQuery: String): AssistantResponse {
        if (!hardware.isSupported) {
            return AssistantResponse(
                "This phone does not have a hardware IR blaster. You can still browse or import Flipper .ir files in IR Remote.",
                origin = AnswerOrigin.LOCAL,
            )
        }
        val saved = store.list()
        val matched = resolveProfile(targetQuery, saved)
        val hasSavedInCategory = saved.any { it.category.equals(normalizeCategory(targetQuery), ignoreCase = true) }
        val genericTarget = isGenericCategoryQuery(targetQuery) && !hasSavedInCategory

        if (genericTarget) {
            val category = normalizeCategory(targetQuery)
            val candidates = IrDatabase.builtInProfiles
                .filter { it.category.equals(category, ignoreCase = true) }
                .mapNotNull { profile -> resolveSignal(profile, buttonQuery)?.let { profile to it } }
            if (candidates.isNotEmpty()) {
                var sentCount = 0
                var lastFreq = 38_000
                var lastErr: Throwable? = null
                val firedBrands = mutableListOf<String>()
                for ((idx, pair) in candidates.withIndex()) {
                    val (profile, sig) = pair
                    hardware.transmit(sig).fold(
                        onSuccess = { wave ->
                            sentCount++
                            lastFreq = wave.frequencyHz
                            firedBrands += profile.brand
                        },
                        onFailure = { err -> lastErr = err },
                    )
                    if (idx < candidates.lastIndex) delay(90)
                }
                if (sentCount > 0) {
                    val actionName = candidates.first().second.name
                    val brandSummary = firedBrands.distinct().joinToString(", ")
                    return AssistantResponse(
                        spoken = "Sent $actionName across $sentCount $category brands.",
                        display = "Auto Universal IR · $actionName across $sentCount $category profiles ($brandSummary, ${lastFreq / 1000} kHz). Save an exact remote in IR Lab for 1-pulse control.",
                        origin = AnswerOrigin.LOCAL,
                    )
                }
                return AssistantResponse(
                    "IR transmit failed: ${lastErr?.message ?: "hardware error"}.",
                    origin = AnswerOrigin.LOCAL,
                )
            }
        }

        val profile = matched
            ?: return AssistantResponse(
                "I couldn't find an IR profile for $targetQuery. Open IR Remote to auto-sweep or import a Flipper .ir file.",
                origin = AnswerOrigin.LOCAL,
            )
        val signal = resolveSignal(profile, buttonQuery)
            ?: return AssistantResponse(
                "${profile.name} doesn't have a $buttonQuery button. Open IR Remote to see its buttons.",
                origin = AnswerOrigin.LOCAL,
            )
        return hardware.transmit(signal).fold(
            onSuccess = { wave ->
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
    }

    private fun isGenericCategoryQuery(raw: String): Boolean {
        val n = normalizeTarget(raw)
        return n in setOf("tv", "ac", "fan", "audio", "soundbar", "projector", "stb")
    }

    private fun resolveProfile(targetQuery: String, saved: List<IrRemoteProfile>): IrRemoteProfile? {
        val needle = normalizeTarget(targetQuery)
        val combined = saved + IrDatabase.builtInProfiles
        return combined.firstOrNull { it.name.isNotBlank() && needle == it.name.lowercase() }
            ?: combined.firstOrNull { it.name.isNotBlank() && needle.contains(it.name.lowercase()) }
            ?: combined.firstOrNull { it.brand.isNotBlank() && needle.contains(it.brand.lowercase()) }
            ?: combined.firstOrNull { it.category.equals(normalizeCategory(needle), ignoreCase = true) }
    }

    private fun resolveSignal(profile: IrRemoteProfile, buttonQuery: String): IrSignal? {
        val b = buttonQuery.lowercase().trim()
        val aliases = when (b) {
            "power", "on", "off", "toggle" -> listOf("power")
            "vol+", "volume up", "louder" -> listOf("vol+", "volume up")
            "vol-", "volume down", "quieter" -> listOf("vol-", "volume down")
            "ch+", "channel up", "next channel" -> listOf("ch+", "channel up")
            "ch-", "channel down", "previous channel" -> listOf("ch-", "channel down")
            "speed+", "speed up", "faster" -> listOf("speed+", "boost")
            "speed-", "speed down", "slower" -> listOf("speed-", "sleep")
            "temp+", "warmer", "temperature up" -> listOf("temp+")
            "temp-", "cooler", "temperature down" -> listOf("temp-")
            "input", "source", "hdmi" -> listOf("input", "source")
            else -> listOf(b)
        }
        return aliases.firstNotNullOfOrNull { alias ->
            profile.signals.firstOrNull { it.name.equals(alias, ignoreCase = true) }
        } ?: profile.signals.firstOrNull { it.name.contains(b, ignoreCase = true) }
    }

    private fun extractButton(text: String): String? = when {
        Regex("""\b(?:turn on|switch on|power on|turn off|switch off|power off|toggle|power)\b""").containsMatchIn(text) -> "power"
        Regex("""\b(?:tv|fan|ac|projector|soundbar|stb|set top box)\s+(?:on|off)\b""").containsMatchIn(text) -> "power"
        Regex("""\bunmute\b|\bmute\b""").containsMatchIn(text) -> "mute"
        Regex("""\b(?:volume up|turn up(?: the)? volume|louder|vol up|increase(?: the)? volume)\b""").containsMatchIn(text) -> "vol+"
        Regex("""\b(?:volume down|turn down(?: the)? volume|quieter|lower(?: the)? volume|vol down|decrease(?: the)? volume)\b""").containsMatchIn(text) -> "vol-"
        Regex("""\b(?:channel up|next channel|ch up)\b""").containsMatchIn(text) -> "ch+"
        Regex("""\b(?:channel down|previous channel|ch down)\b""").containsMatchIn(text) -> "ch-"
        Regex("""\b(?:speed up|faster|increase(?: the)?(?: fan)? speed)\b""").containsMatchIn(text) -> "speed+"
        Regex("""\b(?:speed down|slower|decrease(?: the)?(?: fan)? speed|reduce(?: the)?(?: fan)? speed)\b""").containsMatchIn(text) -> "speed-"
        Regex("""\b(?:temp(?:erature)? up|warmer|increase(?: the)?(?: ac)? temp(?:erature)?)\b""").containsMatchIn(text) -> "temp+"
        Regex("""\b(?:temp(?:erature)? down|cooler|decrease(?: the)?(?: ac)? temp(?:erature)?|lower(?: the)?(?: ac)? temp(?:erature)?)\b""").containsMatchIn(text) -> "temp-"
        Regex("""\b(?:switch input|change input|input|source|hdmi)\b""").containsMatchIn(text) -> "input"
        else -> null
    }

    private fun extractTarget(text: String): String? = targetPattern.find(text)?.value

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

    private companion object {
        val macroPattern = Regex("""^(?:run|execute|start)\s+(?:ir\s+)?macro\s+(.+)$""", RegexOption.IGNORE_CASE)
        val openPattern = Regex("""^(?:open|launch|show)\s+(?:the\s+)?(?:ir\s+remote|universal\s+remote|ir\s+blaster|infrared(?:\s+remote)?|flipper(?:\s+remote|\s+ir)?)$""")
        val sweepPattern = Regex("""^(?:sweep|auto[- ]?sweep|auto[- ]?scan|scan|brute[- ]?force)\s+(?:for\s+)?(?:the\s+)?(tv|television|ac|air conditioner|fan|projector|audio|soundbar|stb|set top box)(?:\s+power)?$""")
        val sendExplicitPattern = Regex("""^send\s+(?:ir\s+)?(.+?)\s+(?:to|on)\s+(?:the\s+)?(.+)$""")
        val targetPattern = Regex(
            """\b(?:samsung tv|lg tv|sony tv|bravia|xiaomi tv|mi tv|oneplus tv|tcl tv|philips tv|epson|benq|atomberg|voltas|soundbar|set top box|air conditioner|television|tv|ac|fan|projector|stb)\b""",
        )
    }
}
