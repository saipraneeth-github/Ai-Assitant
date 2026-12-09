package com.example.myassistant.nlu

/**
 * Canonical on-device intent prototype used by Stage 1.5 [SemanticIntentBridge].
 * Each entry pairs a deterministic Stage 1 canonical command with natural human paraphrases.
 */
data class IntentPrototype(
    val id: String,
    val canonicalCommand: String,
    val exemplars: List<String>,
    val safeAutoRun: Boolean = true,
    val slotBuilder: ((String) -> String?)? = null,
)

internal object IntentExemplars {
    private val shoppingItemLead = Regex(
        """^(?:we(?:'re| are)?\s+(?:out of|running low on|low on)|we\s+ran out of|ran out of|out of|finished(?:\s+the)?|we\s+need(?:\s+to\s+buy)?|need\s+to\s+buy|need\s+to\s+pick\s+up|don'?t\s+forget\s+to\s+buy|pick\s+up)\s+(.+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val nearbyPlaceLead = Regex(
        """^(?:any|is there an?|is there any|where(?:'s| is)\s+(?:an?|the)?|find\s+(?:an?|me\s+an?)?)\s+(.+?)\s+(?:around here|near here|nearby|close by|around)$""",
        RegexOption.IGNORE_CASE,
    )

    val all: List<IntentPrototype> = listOf(
        // Device status & quick controls
        IntentPrototype(
            id = "device.battery",
            canonicalCommand = "battery level",
            exemplars = listOf(
                "my phone is dying",
                "how much juice is left",
                "how much charge do i have",
                "will my battery last",
                "check my phone charge",
                "is my battery low",
                "what percent is my phone at",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.storage",
            canonicalCommand = "how much storage is free",
            exemplars = listOf(
                "am i running out of space",
                "is my phone memory full",
                "how much disk space is left",
                "check phone storage space",
                "how much space left on my phone",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.dnd_on",
            canonicalCommand = "turn on do not disturb",
            exemplars = listOf(
                "i am in a meeting",
                "do not disturb me for a bit",
                "silence everything right now",
                "mute all notifications",
                "block interruptions",
                "keep notifications quiet",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.dnd_off",
            canonicalCommand = "turn off do not disturb",
            exemplars = listOf(
                "my meeting is over",
                "allow notifications again",
                "stop blocking notifications",
                "unmute notifications",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.silent",
            canonicalCommand = "silent mode",
            exemplars = listOf(
                "keep my phone quiet",
                "no sound please",
                "turn off ringer sound",
                "make the phone silent",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.vibrate",
            canonicalCommand = "vibrate mode",
            exemplars = listOf(
                "vibrate only please",
                "just vibrate",
                "switch ringer to vibrate",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.normal_ringer",
            canonicalCommand = "normal ringer",
            exemplars = listOf(
                "turn sound back on",
                "make my phone ring again",
                "ring out loud",
                "restore ringer volume",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.brightness_low",
            canonicalCommand = "dim the screen",
            exemplars = listOf(
                "too bright in here",
                "screen is hurting my eyes",
                "screen is blinding me",
                "lower the display light",
                "reduce screen brightness",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.brightness_max",
            canonicalCommand = "max brightness",
            exemplars = listOf(
                "i cannot see the screen",
                "screen is too dark",
                "outside in the sun brighten screen",
                "increase screen light all the way",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.volume_up",
            canonicalCommand = "volume up",
            exemplars = listOf(
                "i cannot hear the music",
                "it is too quiet",
                "it is too noisy boost sound",
                "raise the sound",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.volume_down",
            canonicalCommand = "volume down",
            exemplars = listOf(
                "it is too loud",
                "lower the sound",
                "way too loud right now",
                "reduce the audio",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.flashlight_on",
            canonicalCommand = "turn on flashlight",
            exemplars = listOf(
                "it is dark in here",
                "i need some light",
                "turn on the light",
                "switch on torch light",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.flashlight_off",
            canonicalCommand = "turn off flashlight",
            exemplars = listOf(
                "kill the light",
                "turn off the light",
                "shut off the torch",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "device.camera",
            canonicalCommand = "open camera",
            exemplars = listOf(
                "click a picture",
                "snap a photo",
                "want to take a pic",
            ),
            safeAutoRun = true,
        ),

        // Quick utilities & parking
        IntentPrototype(
            id = "utility.parking_get",
            canonicalCommand = "where did i park",
            exemplars = listOf(
                "where is my car",
                "where did i leave my bike",
                "which basement pillar was it",
                "find my parked vehicle",
                "did i save my parking spot",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "utility.stopwatch_start",
            canonicalCommand = "start stopwatch",
            exemplars = listOf(
                "time me now",
                "start timing this",
                "begin a timer count up",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "utility.coin",
            canonicalCommand = "flip a coin",
            exemplars = listOf(
                "heads or tails",
                "toss up for me",
                "decide with a coin",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "utility.clipboard_read",
            canonicalCommand = "read my clipboard",
            exemplars = listOf(
                "what did i just copy",
                "show my copied text",
                "read what i copied",
            ),
            safeAutoRun = true,
        ),

        // Media & Reminders
        IntentPrototype(
            id = "media.pause",
            canonicalCommand = "pause music",
            exemplars = listOf(
                "quiet the music",
                "hold the song",
                "shut off the music",
                "stop playing for a second",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "media.next",
            canonicalCommand = "next track",
            exemplars = listOf(
                "i do not like this song",
                "play something else",
                "skip to another song",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "reminder.status",
            canonicalCommand = "show my reminders",
            exemplars = listOf(
                "anything pending today",
                "what is left to do",
                "do i have any pending tasks",
                "am i forgetting anything",
            ),
            safeAutoRun = true,
        ),
        IntentPrototype(
            id = "list.remaining",
            canonicalCommand = "what do i still need to buy",
            exemplars = listOf(
                "what do we need from the store",
                "anything left to buy",
                "grocery items left to pick up",
            ),
            safeAutoRun = true,
        ),

        // Slotted intents (extract variable item / place deterministically)
        IntentPrototype(
            id = "list.add_shopping",
            canonicalCommand = "add item to my shopping list",
            exemplars = listOf(
                "we ran out of milk",
                "we are out of eggs",
                "we need to buy bread",
                "finished the coffee",
                "do not forget to buy rice",
                "running low on sugar",
            ),
            safeAutoRun = true,
            slotBuilder = { raw ->
                val cleaned = raw.trim().trimEnd('.', '!', '?')
                val item = shoppingItemLead.matchEntire(cleaned)?.groupValues?.get(1)?.trim()
                if (!item.isNullOrEmpty() && item.length <= 60) "add $item to my shopping list" else null
            },
        ),
        IntentPrototype(
            id = "nav.nearby",
            canonicalCommand = "nearest petrol bunk",
            exemplars = listOf(
                "low on petrol",
                "need fuel right now",
                "any fuel station around here",
                "where is a pharmacy nearby",
                "is there an atm close by",
            ),
            safeAutoRun = false,
            slotBuilder = { raw ->
                val cleaned = raw.trim().trimEnd('.', '!', '?')
                val m = nearbyPlaceLead.matchEntire(cleaned)
                when {
                    m != null -> "nearest ${m.groupValues[1].trim()}"
                    cleaned.contains("petrol", true) || cleaned.contains("fuel", true) || cleaned.contains("gas", true) ->
                        "nearest petrol bunk"
                    else -> null
                }
            },
        ),
    )
}
