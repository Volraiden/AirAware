package com.dlb.airaware

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class AirException(message: String) : Exception(message)

/** Open-Meteo: free for non-commercial use, no API key. https://open-meteo.com */
object AirQualityService {
    private const val AIR = "https://air-quality-api.open-meteo.com/v1/air-quality"
    private const val WEATHER = "https://api.open-meteo.com/v1/forecast"

    suspend fun snapshot(latitude: Double, longitude: Double): AirSnapshot = coroutineScope {
        // Two decimals (about 1 km) is plenty, and keeps the exact position private.
        val place = mapOf("latitude" to coord(latitude), "longitude" to coord(longitude),
            "timezone" to "auto", "timeformat" to "unixtime")
        val weather = async { runCatching { get(WEATHER, place + ("current" to "temperature_2m,relative_humidity_2m")) }.getOrNull() }
        val air = get(AIR, place + mapOf(
            "current" to "us_aqi,pm2_5,pm10,nitrogen_dioxide",
            "hourly" to "pm2_5,carbon_dioxide",
            "past_days" to "1", "forecast_days" to "1"))
        parseSnapshot(air, weather.await(), System.currentTimeMillis())
    }

    /** One request for every city on the map. */
    suspend fun readings(cities: List<City>): List<CityReading> = parseReadings(
        get(AIR, mapOf(
            "latitude" to cities.joinToString(",") { coord(it.latitude) },
            "longitude" to cities.joinToString(",") { coord(it.longitude) },
            "current" to "us_aqi,pm2_5,pm10,nitrogen_dioxide")),
        cities)

    fun parseSnapshot(airJson: String, weatherJson: String?, nowMs: Long): AirSnapshot {
        val air = JSONObject(airJson)
        val current = air.getJSONObject("current")
        if (current.isNull("us_aqi")) throw AirException("No air quality data for this place right now.")

        val trend = ArrayList<TrendPoint>()
        var co2: Double? = null
        air.optJSONObject("hourly")?.let { hourly ->
            val times = hourly.getJSONArray("time")
            val pm = hourly.optJSONArray("pm2_5")
            val co2s = hourly.optJSONArray("carbon_dioxide")
            val now = nowMs / 1000
            for (i in 0 until times.length()) {
                val t = times.getLong(i)
                if (t > now || t < now - 24 * 3600) continue
                number(pm, i)?.let { trend += TrendPoint(t, it) }
                number(co2s, i)?.let { co2 = it }
            }
        }

        val weather = weatherJson?.let { JSONObject(it).optJSONObject("current") }
        return AirSnapshot(
            aqi = Math.round(current.getDouble("us_aqi")).toInt(),
            pm25 = number(current, "pm2_5"),
            pm10 = number(current, "pm10"),
            // µg/m³ to ppb for NO₂ at 25 °C
            no2ppb = number(current, "nitrogen_dioxide")?.let { it / 1.88 },
            co2ppm = co2,
            temperature = weather?.let { number(it, "temperature_2m") },
            humidity = weather?.let { number(it, "relative_humidity_2m") },
            trend = trend,
            fetchedAtMs = nowMs)
    }

    fun parseReadings(json: String, cities: List<City>): List<CityReading> {
        val list = JSONArray(json)
        return (0 until minOf(list.length(), cities.size)).mapNotNull { i ->
            val current = list.getJSONObject(i).getJSONObject("current")
            number(current, "us_aqi")?.let { CityReading(cities[i], Math.round(it).toInt(), number(current, "pm2_5")) }
        }
    }

    private fun number(o: JSONObject, key: String) = if (o.isNull(key)) null else o.getDouble(key)
    private fun number(a: JSONArray?, i: Int) = if (a == null || i >= a.length() || a.isNull(i)) null else a.getDouble(i)
    private fun coord(v: Double) = String.format(Locale.US, "%.2f", v)

    private suspend fun get(base: String, query: Map<String, String>): String = withContext(Dispatchers.IO) {
        val q = query.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
        val conn = URL("$base?$q").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            if (conn.responseCode != 200) throw AirException("The air quality service didn't answer. Pull down to try again.")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
