package au.travis.weatherwidget

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

data class Place(val name: String, val lat: Double, val lon: Double)

data class Hour(
  val time: String, // local "yyyy-MM-ddTHH:mm"
  val temp: Double,
  val pop: Int?, // chance of rain %
  val mm: Double,
  val code: Int,
  val isDay: Boolean,
)

data class Day(
  val date: String, // "yyyy-MM-dd"
  val min: Double,
  val max: Double,
  val pop: Int?,
  val mm: Double,
)

data class Forecast(val utcOffsetSeconds: Int, val hours: List<Hour>, val days: List<Day>)

object WeatherRepo {
  private const val PREFS = "weather"
  private const val KEY_JSON = "forecast_json"
  private const val KEY_FETCHED = "fetched_at"
  private const val KEY_PLACE = "place"

  val DEFAULT_PLACE = Place("Gawler East", -34.600, 138.765)

  private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

  // ---- location ----

  fun place(context: Context): Place {
    val raw = prefs(context).getString(KEY_PLACE, null) ?: return DEFAULT_PLACE
    return try {
      val o = JSONObject(raw)
      Place(o.getString("name"), o.getDouble("lat"), o.getDouble("lon"))
    } catch (e: Exception) {
      DEFAULT_PLACE
    }
  }

  fun setPlace(context: Context, place: Place) {
    val o = JSONObject().put("name", place.name).put("lat", place.lat).put("lon", place.lon)
    prefs(context).edit().putString(KEY_PLACE, o.toString()).remove(KEY_FETCHED).apply()
  }

  // ---- forecast cache ----

  fun cached(context: Context): Forecast? {
    val raw = prefs(context).getString(KEY_JSON, null) ?: return null
    return try {
      parse(JSONObject(raw))
    } catch (e: Exception) {
      null
    }
  }

  fun ageMillis(context: Context): Long {
    val t = prefs(context).getLong(KEY_FETCHED, 0L)
    return if (t == 0L) Long.MAX_VALUE else System.currentTimeMillis() - t
  }

  /** Downloads a fresh forecast and caches it. Throws on network failure. */
  fun fetch(context: Context): Forecast {
    val p = place(context)
    val url =
      "https://api.open-meteo.com/v1/forecast" +
        "?latitude=${p.lat}&longitude=${p.lon}" +
        "&hourly=temperature_2m,precipitation_probability,precipitation,weather_code,is_day" +
        "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum" +
        "&timezone=auto&forecast_days=4"
    val json = JSONObject(httpGet(url))
    val forecast = parse(json)
    prefs(context)
      .edit()
      .putString(KEY_JSON, json.toString())
      .putLong(KEY_FETCHED, System.currentTimeMillis())
      .apply()
    return forecast
  }

  fun searchPlaces(query: String): List<Place> {
    val q = URLEncoder.encode(query.trim(), "UTF-8")
    val json =
      JSONObject(httpGet("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=10&language=en&format=json"))
    val results = json.optJSONArray("results") ?: return emptyList()
    return (0 until results.length()).map {
      val r = results.getJSONObject(it)
      val label =
        listOf(r.optString("name"), r.optString("admin1"), r.optString("country"))
          .filter { s -> s.isNotBlank() }
          .joinToString(", ")
      Place(label, r.getDouble("latitude"), r.getDouble("longitude"))
    }
  }

  private fun httpGet(url: String): String {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    try {
      if (conn.responseCode != 200) throw RuntimeException("HTTP ${conn.responseCode}")
      return conn.inputStream.bufferedReader().use { it.readText() }
    } finally {
      conn.disconnect()
    }
  }

  private fun parse(json: JSONObject): Forecast {
    val h = json.getJSONObject("hourly")
    val times = h.getJSONArray("time")
    val hours =
      (0 until times.length()).map { i ->
        Hour(
          time = times.getString(i),
          temp = h.getJSONArray("temperature_2m").optDouble(i, Double.NaN),
          pop = h.getJSONArray("precipitation_probability").optIntOrNull(i),
          mm = h.getJSONArray("precipitation").optDouble(i, 0.0).let { if (it.isNaN()) 0.0 else it },
          code = h.getJSONArray("weather_code").optInt(i, 0),
          isDay = h.getJSONArray("is_day").optInt(i, 1) == 1,
        )
      }
    val d = json.getJSONObject("daily")
    val dates = d.getJSONArray("time")
    val days =
      (0 until dates.length()).map { i ->
        Day(
          date = dates.getString(i),
          min = d.getJSONArray("temperature_2m_min").optDouble(i, Double.NaN),
          max = d.getJSONArray("temperature_2m_max").optDouble(i, Double.NaN),
          pop = d.getJSONArray("precipitation_probability_max").optIntOrNull(i),
          mm = d.getJSONArray("precipitation_sum").optDouble(i, 0.0).let { if (it.isNaN()) 0.0 else it },
        )
      }
    return Forecast(json.optInt("utc_offset_seconds", 0), hours, days)
  }

  private fun JSONArray.optIntOrNull(i: Int): Int? = if (isNull(i)) null else optInt(i)
}
