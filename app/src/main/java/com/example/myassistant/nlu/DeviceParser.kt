package com.example.myassistant.nlu

/** Device control actions understood by DeviceSkill. */
enum class DeviceAction { FLASHLIGHT_ON, FLASHLIGHT_OFF, VOLUME_UP, VOLUME_DOWN, VOLUME_MAX, VOLUME_MUTE, VOLUME_UNMUTE, OPEN_APP }

/** A parsed device command; [appName] is set only for OPEN_APP. */
data class DeviceCommand(val action: DeviceAction, val appName: String? = null)

/** Pure parser for device-control phrases (no Android types). */
object DeviceParser {
    private val politePrefix = Regex("""^(?:(?:please|hey|ok|okay|can you|could you|would you|will you)\s+)+""")
    private val openApp = Regex("""^(?:open|launch|start|run)\s+(?:the\s+|my\s+)?(?:app\s+)?(.+)$""")

    fun parse(text: String): DeviceCommand? {
        val t = text.trim().replace(politePrefix, "").trim()
        return when {
            Regex("""^(?:turn on|switch on|enable)\s+(?:the\s+)?(?:flashlight|torch)$""").matches(t) ->
                DeviceCommand(DeviceAction.FLASHLIGHT_ON)
            Regex("""^(?:turn off|switch off|disable)\s+(?:the\s+)?(?:flashlight|torch)$""").matches(t) ->
                DeviceCommand(DeviceAction.FLASHLIGHT_OFF)
            Regex("""^(?:volume up|turn (?:the )?volume up|increase (?:the )?volume)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_UP)
            Regex("""^(?:volume down|turn (?:the )?volume down|decrease (?:the )?volume|lower (?:the )?volume)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_DOWN)
            Regex("""^(?:volume max|max volume|turn (?:the )?volume (?:all the way up|to max|up all the way)|full volume)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_MAX)
            Regex("""^(?:mute|volume mute|mute (?:the )?(?:media )?volume|silence (?:the )?(?:media )?volume)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_MUTE)
            Regex("""^(?:unmute|volume unmute|unmute (?:the )?(?:media )?volume)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_UNMUTE)
            else -> openApp.find(t)?.groupValues?.get(1)?.trim()
                ?.takeUnless { "://" in it || it.startsWith("http") || it.isEmpty() }
                ?.let { DeviceCommand(DeviceAction.OPEN_APP, it) }
        }
    }
}
