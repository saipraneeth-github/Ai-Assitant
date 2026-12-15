package com.example.myassistant.nlu

/** A weather request: optional city (null → home city), and whether "tomorrow" was asked. */
data class WeatherQuery(val city: String?, val tomorrow: Boolean)

/** Pure parser for weather phrases (no Android types). */
object WeatherParser {
    private val weatherHead = Regex(
        """^(?:(?:what|how)(?:'s| is|s) |(?:tell|show|give) me (?:about )?|check )?(?:the )?(?:today['’]?s |tomorrow['’]?s |current )?(?:weather|forecast)\b""",
    )
    private val rainHead = Regex("""^(?:will it|is it going to) rain\b""", RegexOption.IGNORE_CASE)
    private val cityPart = Regex("""\b(?:in|for)\s+(.+)$""")
    private val dayWords = Regex("""\b(?:for\s+)?(?:today|tomorrow)\b""")

    private val cityReplyPrefix = Regex(
        """^(?:in |for |(?:my |the )?(?:home )?city is |(?:please )?set (?:my |the )?(?:home )?city (?:as |to )?|i(?:'m| am) in )""",
    )
    private val place = Regex("""[\p{L}\p{M}]+(?:['’ -][\p{L}\p{M}]+){0,4}""")
    private val notACity = Regex(
        """\b(?:yes|no|ok|okay|cancel|stop|never mind|weather|tomorrow|today|here|me|my|call|send|search|open|delete|remind|note|tell|play|what|where|why|how|when|set)\b""",
    )

    /** A one-turn city reply is not permission to send data or save a preference. */
    fun cityReply(text: String): String? {
        val city = text.trim().replaceFirst(cityReplyPrefix, "").removeSuffix(" please").trim()
        return city.takeIf { it.length in 2..80 && place.matches(it) && !notACity.containsMatchIn(it) }
    }

    fun parse(text: String): WeatherQuery? {
        val t = text.trim().lowercase()
        if (!weatherHead.containsMatchIn(t) && !rainHead.containsMatchIn(t)) return null
        val tomorrow = Regex("""\btomorrow\b""").containsMatchIn(t)
        val city = cityPart.find(t.replace(dayWords, " ").trim())?.groupValues?.get(1)
            ?.replace(Regex("""\s+(?:please|right now|now)$"""), "")
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        return WeatherQuery(city, tomorrow)
    }
}
