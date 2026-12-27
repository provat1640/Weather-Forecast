package com.sereneweather

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class LocationOption(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val timeZone: ZoneId
)

internal data class PrayerMethod(val id: Int, val name: String)

internal data class Weather(val temperature: Int, val feelsLike: Int, val high: Int, val low: Int, val condition: String)

internal data class Prayer(val name: String, val time: String)

internal enum class DataOrigin { LIVE, SAVED, SAMPLE }

internal data class DataSnapshot<T>(
    val value: T,
    val updatedAt: Long? = null,
    val origin: DataOrigin = DataOrigin.SAMPLE,
    val isLoading: Boolean = false
) {
    fun status(source: String, timeZone: ZoneId): String {
        if (isLoading) return if (origin == DataOrigin.SAMPLE) "Loading $source · sample below is not current"
            else "Refreshing $source · showing previous data"
        val age = updatedAt?.let { System.currentTimeMillis() - it }
        val savedAt = updatedAt?.let {
            Instant.ofEpochMilli(it).atZone(timeZone).format(DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.getDefault()))
        }
        return when (origin) {
            DataOrigin.LIVE -> "Live · updated ${savedAt ?: "just now"}"
            DataOrigin.SAVED -> if (age != null && age > 60 * 60 * 1000L) "Stale · saved ${savedAt ?: "previously"}"
                else "Offline · saved ${savedAt ?: "previously"}"
            DataOrigin.SAMPLE -> "Offline · sample values (not current)"
        }
    }
}

internal object DashboardRepository {
    private const val SETTINGS = "serein_settings"
    private const val DATA_CACHE = "serein_dashboard_cache"
    private const val KEY_LOCATION = "location_id"
    private const val KEY_METHOD = "prayer_method_id"

    val locations = listOf(
        LocationOption("dhaka", "Dhaka, Bangladesh", 23.8103, 90.4125, ZoneId.of("Asia/Dhaka")),
        LocationOption("chattogram", "Chattogram, Bangladesh", 22.3569, 91.7832, ZoneId.of("Asia/Dhaka")),
        LocationOption("sylhet", "Sylhet, Bangladesh", 24.8949, 91.8687, ZoneId.of("Asia/Dhaka")),
        LocationOption("kolkata", "Kolkata, India", 22.5726, 88.3639, ZoneId.of("Asia/Kolkata")),
        LocationOption("london", "London, United Kingdom", 51.5072, -0.1276, ZoneId.of("Europe/London"))
    )

    val prayerMethods = listOf(
        PrayerMethod(1, "Karachi"),
        PrayerMethod(2, "ISNA"),
        PrayerMethod(3, "Muslim World League"),
        PrayerMethod(4, "Umm Al-Qura"),
        PrayerMethod(5, "Egyptian General Authority")
    )

    val sampleWeather = Weather(27, 30, 31, 24, "Partly cloudy")
    val samplePrayers = listOf(
        Prayer("Fajr", "04:52 AM"),
        Prayer("Sunrise", "06:12 AM"),
        Prayer("Dhuhr", "12:08 PM"),
        Prayer("Asr", "03:31 PM"),
        Prayer("Maghrib", "05:55 PM"),
        Prayer("Isha", "07:14 PM")
    )

    fun selectedLocation(context: Context): LocationOption {
        val id = context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getString(KEY_LOCATION, "dhaka")
        return locations.firstOrNull { it.id == id } ?: locations.first()
    }

    fun selectedPrayerMethod(context: Context): PrayerMethod {
        val id = context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getInt(KEY_METHOD, 1)
        return prayerMethods.firstOrNull { it.id == id } ?: prayerMethods.first()
    }

    fun saveLocation(context: Context, location: LocationOption) {
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putString(KEY_LOCATION, location.id).apply()
    }

    fun savePrayerMethod(context: Context, method: PrayerMethod) {
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putInt(KEY_METHOD, method.id).apply()
    }

    fun initialWeather(isLoading: Boolean = false) = DataSnapshot(sampleWeather, isLoading = isLoading)

    fun initialPrayers(isLoading: Boolean = false) = DataSnapshot(samplePrayers, isLoading = isLoading)

    suspend fun loadWeather(context: Context, location: LocationOption): DataSnapshot<Weather> = withContext(Dispatchers.IO) {
        val preferences = context.getSharedPreferences(DATA_CACHE, Context.MODE_PRIVATE)
        val key = "weather_${location.id}"
        try {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=${location.latitude}&longitude=${location.longitude}" +
                "&current=temperature_2m,apparent_temperature,weather_code&daily=temperature_2m_max,temperature_2m_min" +
                "&timezone=${encode(location.timeZone.id)}"
            val weather = parseWeather(getJson(url))
            val updatedAt = System.currentTimeMillis()
            preferences.edit().putString("${key}_value", weather.toJson().toString()).putLong("${key}_updated", updatedAt).apply()
            DataSnapshot(weather, updatedAt, DataOrigin.LIVE)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            val saved = preferences.getString("${key}_value", null)?.let { runCatching { weatherFromCache(JSONObject(it)) }.getOrNull() }
            val updatedAt = preferences.getLong("${key}_updated", 0L).takeIf { it > 0L }
            if (saved != null && updatedAt != null) DataSnapshot(saved, updatedAt, DataOrigin.SAVED)
            else initialWeather()
        }
    }

    suspend fun loadPrayers(context: Context, location: LocationOption, method: PrayerMethod): DataSnapshot<List<Prayer>> = withContext(Dispatchers.IO) {
        val preferences = context.getSharedPreferences(DATA_CACHE, Context.MODE_PRIVATE)
        val key = "prayers_${location.id}_${method.id}"
        try {
            val timestamp = LocalDate.now(location.timeZone).atStartOfDay(location.timeZone).toEpochSecond()
            val url = "https://api.aladhan.com/v1/timings/$timestamp?latitude=${location.latitude}&longitude=${location.longitude}" +
                "&method=${method.id}&timezonestring=${encode(location.timeZone.id)}"
            val prayers = parsePrayers(getJson(url))
            val updatedAt = System.currentTimeMillis()
            preferences.edit().putString("${key}_value", prayersToJson(prayers).toString()).putLong("${key}_updated", updatedAt).apply()
            DataSnapshot(prayers, updatedAt, DataOrigin.LIVE)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            val saved = preferences.getString("${key}_value", null)?.let { runCatching { prayersFromCache(JSONObject(it)) }.getOrNull() }
            val updatedAt = preferences.getLong("${key}_updated", 0L).takeIf { it > 0L }
            if (saved != null && updatedAt != null) DataSnapshot(saved, updatedAt, DataOrigin.SAVED)
            else initialPrayers()
        }
    }

    private fun getJson(url: String): JSONObject {
        val connection = URL(url).openConnection().apply {
            connectTimeout = 8_000
            readTimeout = 8_000
        }
        return JSONObject(connection.getInputStream().bufferedReader().use { it.readText() })
    }

    private fun parseWeather(json: JSONObject): Weather {
        val current = json.getJSONObject("current")
        val daily = json.getJSONObject("daily")
        val condition = when (current.getInt("weather_code")) {
            0 -> "Clear sky"
            1, 2 -> "Partly cloudy"
            3 -> "Overcast"
            in 45..48 -> "Foggy"
            in 51..67 -> "Light rain"
            in 71..77 -> "Snow"
            in 80..82 -> "Rain showers"
            in 95..99 -> "Thunderstorms"
            else -> "Cloudy"
        }
        return Weather(
            current.getDouble("temperature_2m").toInt(),
            current.getDouble("apparent_temperature").toInt(),
            daily.getJSONArray("temperature_2m_max").getDouble(0).toInt(),
            daily.getJSONArray("temperature_2m_min").getDouble(0).toInt(),
            condition
        )
    }

    private fun parsePrayers(json: JSONObject): List<Prayer> {
        val timings = json.getJSONObject("data").getJSONObject("timings")
        val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
        val displayFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
        return listOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha").map { name ->
            val raw = timings.getString(name).take(5)
            Prayer(name, LocalTime.parse(raw, timeFormat).format(displayFormat))
        }
    }

    private fun encode(value: String) = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    private fun Weather.toJson() = JSONObject()
        .put("temperature", temperature)
        .put("feelsLike", feelsLike)
        .put("high", high)
        .put("low", low)
        .put("condition", condition)

    private fun prayersToJson(prayers: List<Prayer>) = JSONObject().put("prayers", org.json.JSONArray().apply {
        prayers.forEach { put(JSONObject().put("name", it.name).put("time", it.time)) }
    })

    private fun prayersFromCache(json: JSONObject): List<Prayer> {
        val array = json.getJSONArray("prayers")
        return (0 until array.length()).map { index ->
            val prayer = array.getJSONObject(index)
            Prayer(prayer.getString("name"), prayer.getString("time"))
        }
    }

    private fun weatherFromCache(json: JSONObject): Weather = Weather(
        json.getInt("temperature"),
        json.getInt("feelsLike"),
        json.getInt("high"),
        json.getInt("low"),
        json.getString("condition")
    )
}