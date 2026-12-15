package com.example.myassistant.skills

import com.example.myassistant.core.AssistantResponse
import com.example.myassistant.core.AnswerOrigin
import com.example.myassistant.core.Confirm
import com.example.myassistant.core.Match
import com.example.myassistant.core.PendingAction
import com.example.myassistant.core.YesNo
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.Source
import com.example.myassistant.core.Utterance
import com.example.myassistant.nlu.WeatherParser
import com.example.myassistant.web.OpenMeteoClient
import java.io.IOException
import kotlin.math.roundToInt

/** Answers weather questions via Open-Meteo (T-026). Falls back to the saved home city. */
internal class WeatherSkill(
    private val geocode: suspend (String) -> OpenMeteoClient.Place?,
    private val forecast: suspend (OpenMeteoClient.Place) -> OpenMeteoClient.Weather,
    private val lookupsEnabled: suspend () -> Boolean,
    private val homeCity: suspend () -> String,
    private val toolEnabled: suspend () -> Boolean = { true },
) : Skill {
    constructor(
        client: OpenMeteoClient,
        lookupsEnabled: suspend () -> Boolean,
        homeCity: suspend () -> String,
        toolEnabled: suspend () -> Boolean = { true },
    ) : this(client::geocode, client::forecast, lookupsEnabled, homeCity, toolEnabled)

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
        unavailable()?.let { return it }
        if (cityName.isBlank()) {
            return AssistantResponse(
                "Which city should I check? You can also set your home city in Settings.",
                pending = object : PendingAction {
                    override suspend fun onReply(reply: Utterance): AssistantResponse {
                        if (YesNo.isNo(reply.text)) return AssistantResponse("Weather lookup cancelled.")
                        val requested = WeatherParser.parse(reply.text)
                        val city = WeatherParser.cityReply(requested?.city ?: reply.text)
                            ?: return AssistantResponse("I couldn't identify a city. Try asking for weather in a specific city.")
                        val nextDay = requested?.tomorrow == true || (tomorrow && "today" !in reply.text)
                        return offerWeather(city, nextDay, afterApproval)
                    }
                },
            )
        }
        return AssistantResponse(
            spoken = "Send $cityName to Open-Meteo for the weather?",
            display = "Open-Meteo will receive this city and use its coordinates for the forecast:\n$cityName",
            pending = Confirm(onYes = {
                afterApproval(unavailable() ?: fetch(cityName, tomorrow))
            }),
        )
    }

    private suspend fun unavailable(): AssistantResponse? = when {
        !toolEnabled() -> AssistantResponse("Weather is turned off in Tool approvals.")
        !lookupsEnabled() -> AssistantResponse("Internet lookups are off. Turn them on in Settings to check weather.")
        else -> null
    }

    private suspend fun fetch(cityName: String, tomorrow: Boolean): AssistantResponse {
        val place = try {
            geocode(cityName)
        } catch (e: IOException) {
            return AssistantResponse(OFFLINE)
        } ?: return AssistantResponse("I couldn't find $cityName.")

        // A consent or policy change during geocoding must block the second request too.
        unavailable()?.let { return it }
        val weather = try {
            forecast(place)
        } catch (e: IOException) {
            return AssistantResponse(OFFLINE)
        }

        val spoken = if (tomorrow) {
            val day = weather.tomorrow
                ?: return AssistantResponse("I don't have a forecast for tomorrow in ${place.name}.")
            "Tomorrow in ${place.name}: ${OpenMeteoClient.describe(day.code)}, " +
                "high ${day.maxC.roundToInt()} and low ${day.minC.roundToInt()} degrees, " +
                (day.rainProb?.let { "$it percent chance of rain." } ?: "rain probability unavailable.")
        } else {
            val c = weather.current
            val t = weather.today
            "It's ${c.tempC.roundToInt()} degrees and ${OpenMeteoClient.describe(c.code)} in ${place.name}. " +
                "Today's high is ${t.maxC.roundToInt()}, low ${t.minC.roundToInt()}, " +
                (t.rainProb?.let { "with a $it percent chance of rain." } ?: "rain probability unavailable.")
        }
        return AssistantResponse(
            spoken = spoken,
            display = spoken,
            sources = listOf(Source("Open-Meteo", "https://open-meteo.com")),
            origin = AnswerOrigin.WEB,
            panel = com.example.myassistant.core.ResponsePanel.WEATHER,
        )
    }

    private companion object {
        const val OFFLINE = "I can't reach the weather service right now."
    }
}
