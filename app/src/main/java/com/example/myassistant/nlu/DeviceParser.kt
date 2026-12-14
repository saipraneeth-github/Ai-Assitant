package com.example.myassistant.nlu

/** Device control actions understood by DeviceSkill. */
enum class DeviceAction {
    FLASHLIGHT_ON,
    FLASHLIGHT_OFF,
    VOLUME_UP,
    VOLUME_DOWN,
    VOLUME_MAX,
    VOLUME_MUTE,
    VOLUME_UNMUTE,
    BATTERY_STATUS,
    STORAGE_STATUS,
    RINGER_SILENT,
    RINGER_VIBRATE,
    RINGER_NORMAL,
    DND_ON,
    DND_OFF,
    BRIGHTNESS_MAX,
    BRIGHTNESS_LOW,
    SETTINGS_WIFI,
    SETTINGS_BLUETOOTH,
    SETTINGS_HOTSPOT,
    OPEN_CAMERA,
    OPEN_APP,
}

/** A parsed device command; [appName] is set only for OPEN_APP. */
data class DeviceCommand(val action: DeviceAction, val appName: String? = null)

/** Pure parser for device-control phrases (no Android types). */
object DeviceParser {
    private val politePrefix = Regex("""^(?:(?:please|hey|ok|okay|can you|could you|would you|will you)\s+)+""")
    private val openApp = Regex("""^(?:open|launch|start|run)\s+(?:the\s+|my\s+)?(?:app\s+)?(.+)$""")

    fun parse(text: String): DeviceCommand? {
        val t = text.trim().trimEnd('?', '!', '.').replace(politePrefix, "").trim()
        TeluguEnglishCommands.appTarget(t)?.let { return DeviceCommand(DeviceAction.OPEN_APP, it) }
        return when {
            Regex("""^(?:turn on|switch on|enable)\s+(?:the\s+)?(?:flashlight|torch)$""").matches(t) ->
                DeviceCommand(DeviceAction.FLASHLIGHT_ON)
            Regex("""^(?:turn off|switch off|disable)\s+(?:the\s+)?(?:flashlight|torch)$""").matches(t) ->
                DeviceCommand(DeviceAction.FLASHLIGHT_OFF)
            Regex("""^(?:volume up|turn (?:the )?volume up|increase (?:the )?volume|louder|turn it up)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_UP)
            Regex("""^(?:volume down|turn (?:the )?volume down|decrease (?:the )?volume|lower (?:the )?volume|quieter|softer|turn it down)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_DOWN)
            Regex("""^(?:volume max|max volume|turn (?:the )?volume (?:all the way up|to max|up all the way)|full volume)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_MAX)
            Regex("""^(?:mute|volume mute|mute (?:the )?(?:media )?volume|silence (?:the )?(?:media )?volume)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_MUTE)
            Regex("""^(?:unmute|volume unmute|unmute (?:the )?(?:media )?volume)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_UNMUTE)
            Regex("""^(?:check\s+)?(?:battery(?:\s+(?:level|status|percentage|percent))?|how\s+much\s+battery(?:\s+is\s+left)?|is\s+(?:my\s+)?phone\s+charging)$""").matches(t) ->
                DeviceCommand(DeviceAction.BATTERY_STATUS)
            Regex("""^(?:check\s+)?(?:(?:free|available)\s+storage|storage\s+(?:left|status|free)|how\s+much\s+storage(?:\s+is\s+(?:free|left))?)$""").matches(t) ->
                DeviceCommand(DeviceAction.STORAGE_STATUS)
            Regex("""^(?:silent\s+mode|put\s+(?:my\s+)?phone\s+on\s+silent|mute\s+ringer|silence\s+ringer)$""").matches(t) ->
                DeviceCommand(DeviceAction.RINGER_SILENT)
            Regex("""^(?:vibrate\s+mode|put\s+(?:my\s+)?phone\s+on\s+vibrate)$""").matches(t) ->
                DeviceCommand(DeviceAction.RINGER_VIBRATE)
            Regex("""^(?:normal\s+(?:mode|ringer)|sound\s+mode|ring\s+mode|unmute\s+ringer)$""").matches(t) ->
                DeviceCommand(DeviceAction.RINGER_NORMAL)
            Regex("""^(?:(?:turn on|enable)\s+)?(?:do not disturb|dnd)(?:\s+on)?$""").matches(t) ->
                DeviceCommand(DeviceAction.DND_ON)
            Regex("""^(?:(?:turn off|disable)\s+(?:do not disturb|dnd)|(?:do not disturb|dnd)\s+off)$""").matches(t) ->
                DeviceCommand(DeviceAction.DND_OFF)
            Regex("""^(?:max(?:imum)?\s+brightness|full\s+brightness|brighten\s+(?:the\s+)?screen)$""").matches(t) ->
                DeviceCommand(DeviceAction.BRIGHTNESS_MAX)
            Regex("""^(?:min(?:imum)?\s+brightness|low\s+brightness|dim\s+(?:the\s+)?screen)$""").matches(t) ->
                DeviceCommand(DeviceAction.BRIGHTNESS_LOW)
            Regex("""^(?:open\s+)?(?:wi-?fi|internet)\s+settings$""").matches(t) ->
                DeviceCommand(DeviceAction.SETTINGS_WIFI)
            Regex("""^(?:open\s+)?bluetooth\s+settings$""").matches(t) ->
                DeviceCommand(DeviceAction.SETTINGS_BLUETOOTH)
            Regex("""^(?:open\s+)?(?:hotspot|tethering)\s+settings$""").matches(t) ->
                DeviceCommand(DeviceAction.SETTINGS_HOTSPOT)
            Regex("""^(?:take\s+a\s+(?:photo|picture|selfie)|open\s+(?:the\s+)?camera)$""").matches(t) ->
                DeviceCommand(DeviceAction.OPEN_CAMERA)
            else -> openApp.find(t)?.groupValues?.get(1)?.trim()
                ?.takeUnless { "://" in it || it.startsWith("http") || it.isEmpty() }
                ?.let { DeviceCommand(DeviceAction.OPEN_APP, it) }
        }
    }
}
