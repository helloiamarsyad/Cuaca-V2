package com.example.cuaca

import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.coroutines.resume

data class Place(val name: String, val lat: Double, val lon: Double, val sub: String = "")
data class Hour(val time: LocalDateTime, val temp: Double, val rain: Int, val code: Int)
data class Day(
    val date: LocalDate, val max: Double, val min: Double, val rain: Int,
    val code: Int, val sunrise: String, val sunset: String, val uv: Double
)
data class Weather(
    val temp: Double, val feels: Double, val humidity: Int, val wind: Double,
    val pressure: Double, val code: Int, val isDay: Boolean, val now: LocalDateTime,
    val hours: List<Hour>, val days: List<Day>,
    val aqi: Int? = null, val pm25: Double? = null, val pm10: Double? = null
)

/** Kode cuaca WMO -> (emoji, deskripsi) */
fun wmo(code: Int, day: Boolean): Pair<String, String> = when (code) {
    0 -> (if (day) "☀️" else "🌙") to "Cerah"
    1 -> (if (day) "🌤️" else "🌙") to "Cerah berawan"
    2 -> "⛅" to "Berawan sebagian"
    3 -> "☁️" to "Mendung"
    45, 48 -> "🌫️" to "Berkabut"
    51, 53, 55, 56, 57 -> "🌦️" to "Gerimis"
    61, 63, 65, 66, 67 -> "🌧️" to "Hujan"
    71, 73, 75, 77, 85, 86 -> "🌨️" to "Salju"
    80, 81, 82 -> "🌧️" to "Hujan lebat"
    95, 96, 99 -> "⛈️" to "Badai petir"
    else -> "🌡️" to "Tidak diketahui"
}

object Api {
    private suspend fun get(url: String): JSONObject = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        try {
            JSONObject(c.inputStream.bufferedReader().readText())
        } finally {
            c.disconnect()
        }
    }

    suspend fun weather(p: Place): Weather {
        val j = get(
            "https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m,surface_pressure" +
                "&hourly=temperature_2m,precipitation_probability,weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset,uv_index_max" +
                "&timezone=auto&forecast_days=7"
        )
        val cur = j.getJSONObject("current")
        val now = LocalDateTime.parse(cur.getString("time"))

        val h = j.getJSONObject("hourly")
        val ht = h.getJSONArray("time")
        val start = (0 until ht.length()).firstOrNull {
            !LocalDateTime.parse(ht.getString(it)).isBefore(now.withMinute(0))
        } ?: 0
        val hours = (start until minOf(start + 24, ht.length())).map { i ->
            Hour(
                LocalDateTime.parse(ht.getString(i)),
                h.getJSONArray("temperature_2m").getDouble(i),
                h.getJSONArray("precipitation_probability").optInt(i),
                h.getJSONArray("weather_code").getInt(i)
            )
        }

        val d = j.getJSONObject("daily")
        val dt = d.getJSONArray("time")
        val days = (0 until dt.length()).map { i ->
            Day(
                LocalDate.parse(dt.getString(i)),
                d.getJSONArray("temperature_2m_max").getDouble(i),
                d.getJSONArray("temperature_2m_min").getDouble(i),
                d.getJSONArray("precipitation_probability_max").optInt(i),
                d.getJSONArray("weather_code").getInt(i),
                d.getJSONArray("sunrise").getString(i).substringAfter("T"),
                d.getJSONArray("sunset").getString(i).substringAfter("T"),
                d.getJSONArray("uv_index_max").optDouble(i, 0.0)
            )
        }
        val aq = try {
            get(
                "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${p.lat}&longitude=${p.lon}" +
                    "&current=us_aqi,pm2_5,pm10"
            ).getJSONObject("current")
        } catch (e: Exception) {
            null
        }
        return Weather(
            cur.getDouble("temperature_2m"), cur.getDouble("apparent_temperature"),
            cur.getInt("relative_humidity_2m"), cur.getDouble("wind_speed_10m"),
            cur.getDouble("surface_pressure"), cur.getInt("weather_code"),
            cur.getInt("is_day") == 1, now, hours, days,
            aq?.optInt("us_aqi", -1)?.takeIf { it >= 0 },
            aq?.optDouble("pm2_5", Double.NaN)?.takeIf { !it.isNaN() },
            aq?.optDouble("pm10", Double.NaN)?.takeIf { !it.isNaN() }
        )
    }

    suspend fun search(q: String): List<Place> {
        val j = get(
            "https://geocoding-api.open-meteo.com/v1/search?count=8&language=id&format=json&name=" +
                URLEncoder.encode(q, "UTF-8")
        )
        val r = j.optJSONArray("results") ?: return emptyList()
        return (0 until r.length()).map {
            val o = r.getJSONObject(it)
            Place(
                o.getString("name"), o.getDouble("latitude"), o.getDouble("longitude"),
                listOf(o.optString("admin1"), o.optString("country")).filter { s -> s.isNotBlank() }.joinToString(", ")
            )
        }
    }
}

class Store(ctx: Context) {
    private val sp = ctx.getSharedPreferences("cuaca", Context.MODE_PRIVATE)

    var fahrenheit: Boolean
        get() = sp.getBoolean("f", false)
        set(v) = sp.edit().putBoolean("f", v).apply()

    var windMs: Boolean
        get() = sp.getBoolean("windms", false)
        set(v) = sp.edit().putBoolean("windms", v).apply()

    var rainAlert: Boolean
        get() = sp.getBoolean("rain", false)
        set(v) = sp.edit().putBoolean("rain", v).apply()

    var lastAlert: String
        get() = sp.getString("alert", "") ?: ""
        set(v) = sp.edit().putString("alert", v).apply()

    var last: Place?
        get() = sp.getString("last", null)?.let(::dec)
        set(v) = sp.edit().putString("last", v?.enc()).apply()

    var places: List<Place>
        get() = (sp.getString("places", "") ?: "").lines().mapNotNull(::dec)
        set(v) = sp.edit().putString("places", v.joinToString("\n") { it.enc() }).apply()

    private fun Place.enc() = "$name|$lat|$lon|$sub"
    private fun dec(l: String): Place? {
        val p = l.split("|")
        if (p.size < 3) return null
        return Place(p[0], p[1].toDoubleOrNull() ?: return null, p[2].toDoubleOrNull() ?: return null, p.getOrElse(3) { "" })
    }
}

@SuppressLint("MissingPermission")
suspend fun currentLocation(ctx: Context): Location? = suspendCancellableCoroutine { cont ->
    val lm = ctx.getSystemService(LocationManager::class.java)
    val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .firstOrNull { lm.isProviderEnabled(it) }
    if (provider == null) {
        cont.resume(null)
        return@suspendCancellableCoroutine
    }
    val cs = CancellationSignal()
    cont.invokeOnCancellation { cs.cancel() }
    lm.getCurrentLocation(provider, cs, ctx.mainExecutor) { cont.resume(it) }
}

suspend fun placeName(ctx: Context, lat: Double, lon: Double): String? = suspendCancellableCoroutine { cont ->
    if (Build.VERSION.SDK_INT < 33 || !Geocoder.isPresent()) {
        cont.resume(null)
        return@suspendCancellableCoroutine
    }
    Geocoder(ctx, Locale.forLanguageTag("id")).getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
        override fun onGeocode(addresses: MutableList<Address>) {
            cont.resume(addresses.firstOrNull()?.let { it.subAdminArea ?: it.locality ?: it.adminArea })
        }
        override fun onError(errorMessage: String?) {
            cont.resume(null)
        }
    })
}
