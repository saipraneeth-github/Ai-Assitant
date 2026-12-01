package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Source
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.WeatherParser
import com.example.myassistant.web.OpenMeteoClient
import java.io.IOException
import kotlin.math.roundToInt

/** Answers weather questions via Open-Meteo (T-026). Falls back to the saved home city. */
class WeatherSkill(
    private val client: OpenMeteoClient,
    private val lookupsEnabled: suspend () -> Boolean,
    private val homeCity: suspend () -> String,
) : Skill {
    override val id = "weather"

    override fun match(utterance: Utterance): Match? {
        val query = WeatherParser.parse(utterance.text) ?: return null
        return Match(1.0f, mapOf("city" to (query.city ?: ""), "tomorrow" to query.tomorrow.toString()))
    }

    override suspend fun run(ctx: SkillContext, utterance: Utterance, match: Match): AssistantResponse {
        val cityName = match.slots.getValue("city").ifEmpty { homeCity() }
        val tomorrow = match.slots.getValue("tomorrow").toBoolean()
        return offerWeather(cityName, tomorrow)
    }

    internal suspend fun offerWeather(
        cityName: String,
        tomorrow: Boolean = false,
        afterApproval: (AssistantResponse) -> AssistantResponse = { it },
    ): AssistantResponse {
        if (cityName.isEmpty()) {
            return AssistantResponse(
                "Tell me a city, or set your home city in settings. For example, weather in London.",
            )
        }
        if (!lookupsEnabled()) {
            return AssistantResponse("Weather needs a lookup. Choose Private or Online to check it.")
        }
        return AssistantResponse(
            spoken = "Send $cityName to Open-Meteo for the weather?",
            display = "Open-Meteo will receive this city and use its coordinates for the forecast:\n$cityName",
            pending = Confirm(onYes = {
                val result = if (!lookupsEnabled()) {
                    AssistantResponse("Internet lookups are off.")
                } else fetch(cityName, tomorrow)
                afterApproval(result)
            }),
        )
    }

    private suspend fun fetch(cityName: String, tomorrow: Boolean): AssistantResponse {
        val place = try {
            client.geocode(cityName)
        } catch (e: IOException) {
            return AssistantResponse(OFFLINE)
        } ?: return AssistantResponse("I couldn't find $cityName.")

        val weather = try {
            client.forecast(place)
        } catch (e: IOException) {
            return AssistantResponse(OFFLINE)
        }

        val spoken = if (tomorrow) {
            val day = weather.tomorrow ?: weather.today
            "Tomorrow in ${place.name}: ${OpenMeteoClient.describe(day.code)}, " +
                "high ${day.maxC.roundToInt()} and low ${day.minC.roundToInt()} degrees, " +
                "${day.rainProb} percent chance of rain."
        } else {
            val c = weather.current
            val t = weather.today
            "It's ${c.tempC.roundToInt()} degrees and ${OpenMeteoClient.describe(c.code)} in ${place.name}. " +
                "Today's high is ${t.maxC.roundToInt()}, low ${t.minC.roundToInt()}, " +
                "with a ${t.rainProb} percent chance of rain."
        }
        return AssistantResponse(
            spoken = spoken,
            display = spoken,
            sources = listOf(Source("Open-Meteo", "https://open-meteo.com")),
            origin = AnswerOrigin.WEB,
        )
    }

    private companion object {
        const val OFFLINE = "I can't reach the weather service right now."
    }
}
