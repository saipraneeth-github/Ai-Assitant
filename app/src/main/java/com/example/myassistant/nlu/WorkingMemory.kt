package com.example.myassistant.nlu

import java.util.concurrent.atomic.AtomicReference

/**
 * 60-second short-term working memory for Stage 1.5 human-like follow-ups.
 * Resolves elliptical follow-ups ("and storage?"), relative repeats ("a bit more", "again"),
 * and toggle reversals ("turn it back off") without waking the 2B LLM.
 */
class WorkingMemory(
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = 60_000L,
) {
    data class Frame(
        val skillId: String,
        val canonicalCommand: String,
        val timestampMs: Long,
    )

    private val last = AtomicReference<Frame?>(null)

    fun record(skillId: String, canonicalCommand: String) {
        val cmd = canonicalCommand.trim().lowercase()
        if (skillId.isBlank() || cmd.isBlank()) return
        last.set(Frame(skillId, cmd, nowMillis()))
    }

    fun clear() {
        last.set(null)
    }

    fun resolveFollowUp(rawText: String): String? {
        val frame = last.get() ?: return null
        if (nowMillis() - frame.timestampMs !in 0L..ttlMs) {
            last.compareAndSet(frame, null)
            return null
        }
        val t = rawText.trim().trimEnd('?', '!', '.').lowercase()
        if (t.isEmpty()) return null

        // 1. Repeat / delta follow-ups ("a bit more", "again", "one more")
        if (repeatPhrase.matches(t) && frame.canonicalCommand in repeatableCommands) {
            return frame.canonicalCommand
        }

        // 2. Toggle reversal ("undo that", "turn it back off", "reverse it")
        if (reversePhrase.matches(t)) {
            toggleOpposites[frame.canonicalCommand]?.let { return it }
        }

        // 3. Elliptical system-status follow-ups ("battery level" -> "and storage?")
        if (frame.canonicalCommand == "battery level" && ellipticalStorage.matches(t)) {
            return "how much storage is free"
        }
        if (frame.canonicalCommand == "how much storage is free" && ellipticalBattery.matches(t)) {
            return "battery level"
        }

        return null
    }

    private companion object {
        val repeatPhrase = Regex(
            """^(?:again|one more(?: time)?|a bit more|little more|more|do it again|repeat(?: that)?|same thing)$""",
            RegexOption.IGNORE_CASE,
        )
        val reversePhrase = Regex(
            """^(?:reverse it|opposite|turn it back (?:on|off)|switch it back|never ?mind turn it (?:on|off)|put it back)$""",
            RegexOption.IGNORE_CASE,
        )
        val ellipticalStorage = Regex("""^(?:and |what about |how about )?(?:my )?(?:storage|space|free space)$""")
        val ellipticalBattery = Regex("""^(?:and |what about |how about )?(?:my )?(?:battery|charge|juice)$""")

        val repeatableCommands = setOf(
            "volume up",
            "volume down",
            "next track",
            "previous track",
            "lap",
            "flip a coin",
            "roll a dice",
        )

        val toggleOpposites = mapOf(
            "turn on flashlight" to "turn off flashlight",
            "turn off flashlight" to "turn on flashlight",
            "turn on do not disturb" to "turn off do not disturb",
            "turn off do not disturb" to "turn on do not disturb",
            "silent mode" to "normal ringer",
            "vibrate mode" to "normal ringer",
            "normal ringer" to "silent mode",
            "mute" to "unmute",
            "unmute" to "mute",
            "dim the screen" to "max brightness",
            "max brightness" to "dim the screen",
            "pause music" to "resume music",
            "resume music" to "pause music",
        )
    }
}
