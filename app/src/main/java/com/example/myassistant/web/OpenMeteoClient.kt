package com.example.myassistant.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/**
 * Open-Meteo weather + geocoding (T-026). Verified 2026-11-28 against open-meteo.com/en/docs:
 *  - geocode:  https://geocoding-api.open-meteo.com/v1/search?name=…&count=1&language=en&format=json
 *  - forecast: https://api.open-meteo.com/v1/forecast?latitude=…&longitude=…&current=…&daily=…&timezone=auto
 * Free, no API key, non-commercial. Uses org.json (Android built-in) — no extra dependency.
 *
 * Caching: geocoding results are kept for the process lifetime (city coordinates are stable);
 * forecasts are cached for 30 minutes per location, as the task card requires.
 */
class OpenMeteoClient(private val client: OkHttpClient) {

    data class Place(val name: String, val lat: Double, val lon: Double)
    data class Current(val tempC: Double, val feelsLikeC: Double, val humidity: Int, val code: Int)
    data class Day(val maxC: Double, val minC: Double, val rainProb: Int, val code: Int)
    data class Weather(val place: Place, val current: Current, val today: Day, val tomorrow: Day?)

    private val geoCache = object : LinkedHashMap<String, Place>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Place>?): Boolean = size > 64
    }
    private val forecastCache = object : LinkedHashMap<String, CachedForecast>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedForecast>?): Boolean = size > 64
    }
    private data class CachedForecast(val atMillis: Long, val weather: Weather)

    /** Returns null when the city is not found. Throws IOException on network failure. */
    suspend fun geocode(city: String): Place? = withContext(Dispatchers.IO) {
        val key = city.lowercase()
        synchronized(geoCache) { geoCache[key]?.let { return@withContext it } }

        val url = HttpUrl.Builder()
            .scheme("https").host("geocoding-api.open-meteo.com").addPathSegments("v1/search")
            .addQueryParameter("name", city)
            .addQueryParameter("count", "1")
            .addQueryParameter("language", "en")
            .addQueryParameter("format", "json")
            .build()
        val json = getJson(url)
        val results = json.optJSONArray("results") ?: return@withContext null
        if (results.length() == 0) return@withContext null
        val place = try {
            val first = results.getJSONObject(0)
            Place(
                name = first.optString("name", city),
                lat = first.getDouble("latitude"),
                lon = first.getDouble("longitude"),
            )
        } catch (e: JSONException) {
            throw IOException("Malformed geocoding response", e)
        }
        synchronized(geoCache) { geoCache[key] = place }
        place
    }

    /** Throws IOException on network failure. Returns a cached result if it is under 30 minutes old. */
    suspend fun forecast(place: Place): Weather = withContext(Dispatchers.IO) {
        val key = "${place.lat},${place.lon}"
        val now = System.currentTimeMillis()
        synchronized(forecastCache) {
            val hit = forecastCache[key]
            if (hit != null && now - hit.atMillis < TTL_MS) return@withContext hit.weather
        }

        val url = HttpUrl.Builder()
            .scheme("https").host("api.open-meteo.com").addPathSegments("v1/forecast")
            .addQueryParameter("latitude", place.lat.toString())
            .addQueryParameter("longitude", place.lon.toString())
            .addQueryParameter("current", "temperature_2m,relative_humidity_2m,apparent_temperature,weather_code")
            .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
            .addQueryParameter("timezone", "auto")
            .addQueryParameter("forecast_days", "2")
            .build()
        val json = getJson(url)
        val weather = try {
            val currentObj = json.getJSONObject("current")
            val daily = json.getJSONObject("daily")
            val times = daily.optJSONArray("time")
            if (times == null || times.length() == 0) throw IOException("Weather response missing daily forecast")
            val current = Current(
                tempC = currentObj.getDouble("temperature_2m"),
                feelsLikeC = currentObj.getDouble("apparent_temperature"),
                humidity = currentObj.getInt("relative_humidity_2m"),
                code = currentObj.getInt("weather_code"),
            )
            val today = dayAt(daily, 0)
            val tomorrow = if (times.length() > 1) dayAt(daily, 1) else null
            Weather(place, current, today, tomorrow)
        } catch (e: JSONException) {
            throw IOException("Malformed weather response", e)
        }
        synchronized(forecastCache) { forecastCache[key] = CachedForecast(now, weather) }
        weather
    }

    private fun dayAt(daily: JSONObject, index: Int): Day = Day(
        maxC = daily.getJSONArray("temperature_2m_max").getDouble(index),
        minC = daily.getJSONArray("temperature_2m_min").getDouble(index),
        rainProb = daily.getJSONArray("precipitation_probability_max").optInt(index, 0),
        code = daily.getJSONArray("weather_code").getInt(index),
    )

    private fun getJson(url: HttpUrl): JSONObject {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Weather HTTP ${response.code}")
            val body = response.body?.string() ?: throw IOException("Empty weather response")
            return try { JSONObject(body) } catch (e: JSONException) { throw IOException("Malformed weather JSON", e) }
        }
    }

    companion object {
        private const val TTL_MS = 30L * 60L * 1000L

        /** WMO weather interpretation codes → short phrase (table verified from Open-Meteo docs). */
        fun describe(code: Int): String = when (code) {
            0 -> "clear sky"
            1 -> "mainly clear"
            2 -> "partly cloudy"
            3 -> "overcast"
            45, 48 -> "foggy"
            51, 53, 55 -> "drizzle"
            56, 57 -> "freezing drizzle"
            61, 63, 65 -> "rain"
            66, 67 -> "freezing rain"
            71, 73, 75, 77 -> "snow"
            80, 81, 82 -> "rain showers"
            85, 86 -> "snow showers"
            95 -> "thunderstorms"
            96, 97, 99 -> "thunderstorms with hail"
            else -> "mixed conditions"
        }
    }
}
