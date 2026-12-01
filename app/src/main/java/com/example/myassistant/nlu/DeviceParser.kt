package com.example.myassistant.nlu

/** Device control actions understood by DeviceSkill. */
enum class DeviceAction { FLASHLIGHT_ON, FLASHLIGHT_OFF, VOLUME_UP, VOLUME_DOWN, VOLUME_MAX, VOLUME_MUTE, OPEN_APP }

/** A parsed device command; [appName] is set only for OPEN_APP. */
data class DeviceCommand(val action: DeviceAction, val appName: String? = null)

/** Pure parser for device-control phrases (no Android types). */
object DeviceParser {
    private val openApp = Regex("""^(?:open|launch|start (?:the )?app)\s+(?:the app\s+)?(.+)$""")

    fun parse(text: String): DeviceCommand? {
        val t = text.trim()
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
            Regex("""^(?:mute|volume mute|mute (?:the )?volume|silence (?:the )?volume)$""").matches(t) ->
                DeviceCommand(DeviceAction.VOLUME_MUTE)
            else -> openApp.find(t)?.groupValues?.get(1)?.trim()
                ?.takeUnless { "://" in it }
                ?.let { DeviceCommand(DeviceAction.OPEN_APP, it) }
        }
    }
}
