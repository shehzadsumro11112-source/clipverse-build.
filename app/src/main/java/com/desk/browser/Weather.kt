package com.desk.browser

import org.json.JSONObject

/**
 * Weather now, from the Norwegian Meteorological Institute (MET Norway). Their forecast is free for
 * everyone (also commercial apps) when the app names itself and says where the data comes from.
 * https://api.met.no/doc/TermsOfService
 */
object Weather {
    class Now(val tempC: Double, val symbol: String) {
        val emoji: String get() = describe(symbol).first
        val text: String get() = describe(symbol).second
    }

    const val CREDIT = "Weather: MET Norway"
    const val USER_AGENT = "RayanBrowser/2.9 github.com/shehzadsumro11112-source"

    /** MET asks for at most 4 decimals in the position. */
    fun url(lat: Double, lon: Double): String =
        String.format(java.util.Locale.US, "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%.4f&lon=%.4f", lat, lon)

    /** The forecast hour that has started most recently (the first hours are already past when cached). */
    fun parse(json: String, nowMillis: Long = System.currentTimeMillis()): Now? = try {
        val series = JSONObject(json).getJSONObject("properties").getJSONArray("timeseries")
        var pick: JSONObject? = null
        for (i in 0 until series.length()) {
            val e = series.getJSONObject(i)
            val t = parseTime(e.optString("time"))
            if (t == null || t <= nowMillis) pick = e else break
        }
        if (pick == null && series.length() > 0) pick = series.getJSONObject(0)
        val data = pick!!.getJSONObject("data")
        val temp = data.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature")
        val symbol = listOf("next_1_hours", "next_6_hours", "next_12_hours")
            .mapNotNull { data.optJSONObject(it)?.optJSONObject("summary")?.optString("symbol_code")?.takeIf { s -> s.isNotBlank() } }
            .firstOrNull() ?: ""
        Now(temp, symbol)
    } catch (e: Exception) {
        null
    }

    /** "2026-12-16T09:00:00Z" → time in milliseconds */
    private fun parseTime(s: String): Long? = try {
        val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
        f.timeZone = java.util.TimeZone.getTimeZone("UTC")
        f.parse(s)?.time
    } catch (e: Exception) {
        null
    }

    private fun String.cap(): String = if (isEmpty()) this else Character.toUpperCase(this[0]) + substring(1)

    /** MET's weather symbol (e.g. "lightrainshowers_day") → picture and words */
    fun describe(symbol: String): Pair<String, String> {
        val night = symbol.endsWith("_night")
        val s = symbol.substringBefore('_')
        val strength = when {
            s.startsWith("light") -> "Light "
            s.startsWith("heavy") -> "Heavy "
            else -> ""
        }
        return when {
            s.isEmpty() -> "🌡️" to "Weather"
            "thunder" in s -> "⛈️" to "Thunderstorm"
            "snow" in s -> "🌨️" to "${strength}snow".cap()
            "sleet" in s -> "🌨️" to "${strength}sleet".cap()
            "rainshowers" in s -> "🌦️" to "${strength}rain showers".cap()
            "rain" in s -> "🌧️" to "${strength}rain".cap()
            s == "fog" -> "🌫️" to "Fog"
            s == "partlycloudy" -> (if (night) "☁️" else "⛅") to "Partly cloudy"
            s == "cloudy" -> "☁️" to "Cloudy"
            s == "fair" -> (if (night) "🌙" else "🌤️") to "Mostly clear"
            s == "clearsky" -> (if (night) "🌙" else "☀️") to "Clear"
            else -> "🌡️" to s
        }
    }
}
