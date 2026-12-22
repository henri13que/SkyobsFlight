package com.skyguard.flight

import com.google.gson.annotations.SerializedName
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.time.Duration
import java.time.LocalTime
import kotlin.math.roundToInt

data class CachedOpenMeteoForecast(
    val fetchedAt: Long,
    val response: OpenMeteoForecastResponse?,
    val attemptedAt: Long = fetchedAt,
    val issue: SourceIssue? = null,
)

data class OpenMeteoForecastResponse(
    val hourly: OpenMeteoHourly? = null,
    val daily: OpenMeteoDaily? = null,
    val current: OpenMeteoCurrent? = null,
    val timezone: String? = null,
)

data class BoardingAirportWeather(
    val forecast: DailyForecastItem?,
    val hourly: OpenMeteoHourly? = null,
    val forecastZone: String? = null,
    val current: OpenMeteoCurrent?,
)

data class OpenMeteoCurrent(
    @SerializedName("temperature_2m") val temperature: Double? = null,
    val precipitation: Double? = null,
    @SerializedName("apparent_temperature") val apparentTemperature: Double? = null,
    @SerializedName("relative_humidity_2m") val humidity: Int? = null,
    @SerializedName("surface_pressure") val pressure: Double? = null,
    @SerializedName("weather_code") val weatherCode: Int? = null,
    @SerializedName("wind_speed_10m") val windSpeed: Double? = null,
    @SerializedName("wind_direction_10m") val windDirection: Double? = null,
)

data class OpenMeteoHourly(
    val time: List<String>? = null,
    @SerializedName("temperature_2m") val temperature: List<Double?>? = null,
    @SerializedName("apparent_temperature") val apparentTemperature: List<Double?>? = null,
    @SerializedName("precipitation_probability") val precipitationProbability: List<Double?>? = null,
    @SerializedName("weather_code") val weatherCode: List<Int?>? = null,
    @SerializedName("wind_speed_10m") val windSpeed: List<Double?>? = null,
)

data class OpenMeteoDaily(
    val time: List<String>? = null,
    @SerializedName("temperature_2m_max") val temperatureMax: List<Double?>? = null,
    @SerializedName("temperature_2m_min") val temperatureMin: List<Double?>? = null,
    @SerializedName("sunrise") val sunrise: List<String?>? = null,
    @SerializedName("sunset") val sunset: List<String?>? = null,
    @SerializedName("weather_code") val weatherCode: List<Int?>? = null,
    @SerializedName("precipitation_probability_max") val precipitationProbabilityMax: List<Double?>? = null,
)

data class DailyForecastItem(
    val date: String,
    val tempMax: Int?,
    val tempMin: Int?,
    val weatherCode: Int?,
    val glyph: String,
    val precipChance: Int?,
    val description: String?,
)

internal fun OpenMeteoDaily?.toForecastItems(): List<DailyForecastItem> {
    val daily = this ?: return emptyList()
    return daily.time.orEmpty().mapIndexedNotNull { index, date ->
        date ?: return@mapIndexedNotNull null
        val code = daily.weatherCode?.getOrNull(index)
        DailyForecastItem(
            date = date,
            tempMax = daily.temperatureMax?.getOrNull(index)?.takeIf(Double::isFinite)?.roundToInt(),
            tempMin = daily.temperatureMin?.getOrNull(index)?.takeIf(Double::isFinite)?.roundToInt(),
            weatherCode = code,
            glyph = code?.let(WuWeatherUtils::weatherCodeToGlyph) ?: "—",
            precipChance = daily.precipitationProbabilityMax?.getOrNull(index)?.takeIf(Double::isFinite)?.roundToInt(),
            description = code?.let(WuWeatherUtils::weatherCodeToRu),
        )
    }
}

interface OpenMeteoApiService {
    @GET("v1/forecast")
    suspend fun getForecast(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("hourly") hourly: String = "temperature_2m,precipitation_probability,wind_speed_10m",
        @Query("daily") daily: String = "temperature_2m_max,temperature_2m_min,weather_code,precipitation_probability_max",
        @Query("current") current: String = "temperature_2m,apparent_temperature,relative_humidity_2m,surface_pressure,weather_code,precipitation,wind_speed_10m,wind_direction_10m",
        @Query("timezone") timezone: String = "auto",
        @Query("forecast_days") forecastDays: Int = 5,
        @Query("temperature_unit") temperatureUnit: String = "celsius",
        @Query("wind_speed_unit") windSpeedUnit: String = "ms",
    ): OpenMeteoForecastResponse
}

object OpenMeteoClient {
    val api: OpenMeteoApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.open-meteo.com/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(OpenMeteoApiService::class.java)
    }
}

object WuWeatherUtils {
    fun parseClockTime(isoTime: String?): String? {
        if (isoTime.isNullOrBlank()) return null
        val idx = isoTime.indexOf('T')
        if (idx != -1 && isoTime.length >= idx + 6) {
            return isoTime.substring(idx + 1, idx + 6)
        }
        return null
    }

    fun calculateDaylightHours(sunriseIso: String?, sunsetIso: String?): String? {
        val srTime = parseClockTime(sunriseIso) ?: return null
        val ssTime = parseClockTime(sunsetIso) ?: return null
        val sr = runCatching { LocalTime.parse(srTime) }.getOrNull() ?: return null
        val ss = runCatching { LocalTime.parse(ssTime) }.getOrNull() ?: return null
        val duration = Duration.between(sr, ss)
        val hours = duration.toHours()
        val minutes = duration.toMinutes() % 60
        return "$hours ч $minutes мин"
    }

    fun weatherCodeToGlyph(code: Int?): String = when (code) {
        0 -> "☀️"
        1, 2 -> "🌤️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        51, 53, 55, 56, 57 -> "🌧️"
        61, 63, 65, 66, 67 -> "🌧️"
        71, 73, 75, 77 -> "🌨️"
        80, 81, 82 -> "🌦️"
        85, 86 -> "🌨️"
        95, 96, 99 -> "⛈️"
        else -> "🌤️"
    }

    fun weatherCodeToRu(code: Int?): String = when (code) {
        0 -> "Ясно"
        1 -> "Преимущественно ясно"
        2 -> "Переменная облачность"
        3 -> "Пасмурно"
        45, 48 -> "Туман"
        51, 53, 55 -> "Морось"
        56, 57 -> "Замерзающая морось"
        61 -> "Небольшой дождь"
        63 -> "Умеренный дождь"
        65 -> "Сильный дождь"
        66, 67 -> "Ледяной дождь"
        71 -> "Небольшой снег"
        73 -> "Умеренный снег"
        75 -> "Сильный снегопад"
        77 -> "Снежные зерна"
        80, 81, 82 -> "Ливень"
        85, 86 -> "Снегопад"
        95 -> "Гроза"
        96, 99 -> "Гроза с градом"
        else -> "Переменная облачность"
    }
}
