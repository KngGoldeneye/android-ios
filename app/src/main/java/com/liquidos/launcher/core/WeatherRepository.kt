package com.liquidos.launcher.core

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Real weather with no API key: coarse last-known location → open-meteo.com.
 * Refreshed at most every 30 minutes; cached in prefs so widgets render instantly at boot.
 */
object WeatherRepository {
    data class Weather(val temp: Int, val high: Int, val low: Int, val code: Int, val city: String, val time: Long) {
        val condition: String get() = describe(code)
    }

    private val io = com.liquidos.launcher.core.Background.serial()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    var current: Weather? = null; private set
    private var loading = false

    fun add(l: () -> Unit) { listeners.add(l) }
    fun remove(l: () -> Unit) { listeners.remove(l) }

    fun hasPermission(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun dataSaverOn(ctx: Context) = try {
        (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).restrictBackgroundStatus == android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    } catch (_: Exception) { false }

    @SuppressLint("MissingPermission")
    fun refresh(ctx: Context, force: Boolean = false) {
        if (current == null) Prefs.weatherCache?.let { parseCache(it) }
        val c = current
        val saving = (SystemStateMonitor.batteryLevel <= 20 && !SystemStateMonitor.charging) || UltraSaver.active || dataSaverOn(ctx)
        if (!WeatherPolicy.shouldFetch(c?.let { System.currentTimeMillis() - it.time }, force, saving)) return
        if (loading || !hasPermission(ctx)) return
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val loc = try {
            listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
                .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        } catch (_: Exception) { null } ?: return
        loading = true
        val app = ctx.applicationContext
        io.execute {
            try {
                val url = URL(String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1",
                    loc.latitude, loc.longitude))
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 8000; conn.readTimeout = 8000
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val o = JSONObject(body)
                val cur = o.getJSONObject("current")
                val daily = o.getJSONObject("daily")
                val city = try {
                    @Suppress("DEPRECATION")
                    Geocoder(app, Locale.getDefault()).getFromLocation(loc.latitude, loc.longitude, 1)
                        ?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea } ?: "My Location"
                } catch (_: Exception) { "My Location" }
                val w = Weather(
                    Math.round(cur.getDouble("temperature_2m")).toInt(),
                    Math.round(daily.getJSONArray("temperature_2m_max").getDouble(0)).toInt(),
                    Math.round(daily.getJSONArray("temperature_2m_min").getDouble(0)).toInt(),
                    cur.getInt("weather_code"), city, System.currentTimeMillis()
                )
                main.post {
                    current = w; loading = false
                    Prefs.weatherCache = JSONObject().put("t", w.temp).put("h", w.high).put("l", w.low)
                        .put("c", w.code).put("city", w.city).put("time", w.time).toString()
                    listeners.forEach { it() }
                }
            } catch (_: Exception) { main.post { loading = false } }
        }
    }

    private fun parseCache(s: String) {
        try {
            val o = JSONObject(s)
            current = Weather(o.getInt("t"), o.getInt("h"), o.getInt("l"), o.getInt("c"), o.getString("city"), o.getLong("time"))
        } catch (_: Exception) { }
    }

    /** WMO weather codes. */
    fun describe(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly Clear"
        2 -> "Partly Cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 65, 66, 67, 80, 81, 82 -> "Rain"
        71, 73, 75, 77, 85, 86 -> "Snow"
        95, 96, 99 -> "Thunderstorms"
        else -> "—"
    }

    /** 0 sun, 1 partly cloudy, 2 cloud, 3 rain, 4 snow, 5 storm */
    fun glyph(code: Int): Int = when (code) {
        0, 1 -> 0
        2 -> 1
        3, 45, 48 -> 2
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> 3
        71, 73, 75, 77, 85, 86 -> 4
        95, 96, 99 -> 5
        else -> 2
    }
}
