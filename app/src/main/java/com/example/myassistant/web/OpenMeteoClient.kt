package com.example.myassistant.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.Clock
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Open-Meteo weather + geocoding (T-026). Verified 2026-11-28 against open-meteo.com/en/docs:
 *  - geocode:  https://geocoding-api.open-meteo.com/v1/search?name=…&count=1&language=en&format=json
 *  - forecast: https://api.open-meteo.com/v1/forecast?latitude=…&longitude=…&current=…&daily=…&timezone=auto
 * Free, no API key, non-commercial. Uses org.json (Android built-in) — no extra dependency.
 *
 * Caching: geocoding results are kept for the process lifetime (city coordinates are stable);
 * forecasts are cached for 30 minutes per location, as the task card requires.
 */
class OpenMeteoClient(private val client: OkHttpClient, private val clock: Clock = Clock.systemUTC()) {

    data class Place(val name: String, val lat: Double, val lon: Double)
    data class Current(val tempC: Double, val feelsLikeC: Double, val humidity: Int, val code: Int)
    data class Day(val maxC: Double, val minC: Double, val rainProb: Int?, val code: Int)
    data class Weather(val place: Place, val current: Current, val today: Day, val tomorrow: Day?)

    private val geoCache = object : LinkedHashMap<String, Place>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Place>?): Boolean = size > 64
    }
    private val forecastCache = object : LinkedHashMap<String, CachedForecast>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedForecast>?): Boolean = size > 64
    }
    private data class CachedForecast(
        val atMillis: Long,
        val zone: ZoneId,
        val day: LocalDate,
        val weather: Weather,
    )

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
        val now = clock.instant()
        synchronized(forecastCache) {
            val hit = forecastCache[key]
            if (hit != null && now.toEpochMilli() - hit.atMillis in 0L until TTL_MS &&
                now.atZone(hit.zone).toLocalDate() == hit.day
            ) return@withContext hit.weather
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
        val received = clock.instant()
        val entry = try {
            val zone = when {
                json.optString("timezone").isNotBlank() -> ZoneId.of(json.getString("timezone"))
                json.has("utc_offset_seconds") -> ZoneOffset.ofTotalSeconds(json.getInt("utc_offset_seconds"))
                else -> throw IOException("Missing forecast time zone")
            }
            val date = received.atZone(zone).toLocalDate()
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
            val todayIndex = (0 until times.length()).firstOrNull { times.optString(it) == date.toString() }
                ?: throw IOException("No forecast for the local date")
            val tomorrowIndex = (0 until times.length()).firstOrNull { times.optString(it) == date.plusDays(1).toString() }
            val weather = Weather(place, current, dayAt(daily, todayIndex), tomorrowIndex?.let { dayAt(daily, it) })
            CachedForecast(received.toEpochMilli(), zone, date, weather)
        } catch (e: DateTimeException) {
            throw IOException("Malformed forecast time zone", e)
        } catch (e: JSONException) {
            throw IOException("Malformed weather response", e)
        }
        synchronized(forecastCache) { forecastCache[key] = entry }
        entry.weather
    }

    private fun dayAt(daily: JSONObject, index: Int): Day = Day(
        maxC = daily.getJSONArray("temperature_2m_max").getDouble(index),
        minC = daily.getJSONArray("temperature_2m_min").getDouble(index),
        rainProb = (daily.optJSONArray("precipitation_probability_max")?.opt(index) as? Number)
            ?.toDouble()?.takeIf { it in 0.0..100.0 && it % 1.0 == 0.0 }?.toInt(),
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
