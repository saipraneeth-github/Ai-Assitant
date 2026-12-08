package com.example.myassistant.nlu

/** A weather request: optional city (null → home city), and whether "tomorrow" was asked. */
data class WeatherQuery(val city: String?, val tomorrow: Boolean)

/** Pure parser for weather phrases (no Android types). */
object WeatherParser {
    private val weatherHead = Regex("""^(?:(?:what|how)(?:'s| is) the )?(?:weather|forecast)\b""")
    private val rainHead = Regex("""^(?:will it|is it going to) rain\b""", RegexOption.IGNORE_CASE)
    private val cityPart = Regex("""\b(?:in|for)\s+(.+)$""")
    private val dayWords = Regex("""\b(?:today|tomorrow)\b""")

    fun parse(text: String): WeatherQuery? {
        val t = text.trim()
        if (!weatherHead.containsMatchIn(t) && !rainHead.containsMatchIn(t)) return null
        val tomorrow = Regex("""\btomorrow\b""").containsMatchIn(t)
        val city = cityPart.find(t)?.groupValues?.get(1)
            ?.replace(dayWords, "")
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        return WeatherQuery(city, tomorrow)
    }
}
