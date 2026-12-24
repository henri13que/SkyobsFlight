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
    @SerializedName("cloud_cover") val cloudCover: Int? = null,
    @SerializedName("weather_code") val weatherCode: Int? = null,
    @SerializedName("wind_speed_10m") val windSpeed: Double? = null,
    @SerializedName("wind_gusts_10m") val windGusts: Double? = null,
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
    @SerializedName("rain_sum") val rainSum: List<Double?>? = null,
    @SerializedName("snowfall_sum") val snowfallSum: List<Double?>? = null,
    @SerializedName("wind_gusts_10m_max") val windGustsMax: List<Double?>? = null,
    @SerializedName("uv_index_max") val uvIndexMax: List<Double?>? = null,
)

data class DailyForecastItem(
    val date: String,
    val tempMax: Int?,
    val tempMin: Int?,
    val weatherCode: Int?,
    val glyph: String,
    val precipChance: Int?,
    val description: String?,
    val rainMm: Double? = null,
    val snowCm: Double? = null,
    val gustMs: Int? = null,
    val uvMax: Double? = null,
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
            description = code?.let { WuWeatherUtils.weatherCodeLabel(it) },
            rainMm = daily.rainSum?.getOrNull(index)?.takeIf(Double::isFinite),
            snowCm = daily.snowfallSum?.getOrNull(index)?.takeIf(Double::isFinite),
            gustMs = daily.windGustsMax?.getOrNull(index)?.takeIf(Double::isFinite)?.let { (it / 3.6).roundToInt() },
            uvMax = daily.uvIndexMax?.getOrNull(index)?.takeIf(Double::isFinite),
        )
    }
}

interface OpenMeteoApiService {
    @GET("v1/forecast")
    suspend fun getForecast(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("hourly") hourly: String = "temperature_2m,precipitation_probability,wind_speed_10m",
        @Query("daily") daily: String = "temperature_2m_max,temperature_2m_min,sunrise,sunset,weather_code,precipitation_probability_max,rain_sum,snowfall_sum,wind_gusts_10m_max,uv_index_max",
        @Query("current") current: String = "temperature_2m,apparent_temperature,relative_humidity_2m,surface_pressure,cloud_cover,weather_code,precipitation,wind_speed_10m,wind_gusts_10m,wind_direction_10m",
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

    fun calculateDaylightHours(sunriseIso: String?, sunsetIso: String?, isEn: Boolean = englishUi()): String? {
        val srTime = parseClockTime(sunriseIso) ?: return null
        val ssTime = parseClockTime(sunsetIso) ?: return null
        val sr = runCatching { LocalTime.parse(srTime) }.getOrNull() ?: return null
        val ss = runCatching { LocalTime.parse(ssTime) }.getOrNull() ?: return null
        val duration = Duration.between(sr, ss)
        val hours = duration.toHours()
        val minutes = duration.toMinutes() % 60
        return if (isEn) "${hours}h ${minutes}m" else "$hours ч $minutes мин"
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

    fun weatherCodeLabel(code: Int?, isEn: Boolean = englishUi()): String = if (isEn) {
        when (code) {
            0 -> "Clear"
            1 -> "Mainly clear"
            2 -> "Partly cloudy"
            3 -> "Overcast"
            45, 48 -> "Fog"
            51, 53, 55 -> "Drizzle"
            56, 57 -> "Freezing drizzle"
            61 -> "Light rain"
            63 -> "Moderate rain"
            65 -> "Heavy rain"
            66, 67 -> "Freezing rain"
            71 -> "Light snow"
            73 -> "Moderate snow"
            75 -> "Heavy snowfall"
            77 -> "Snow grains"
            80, 81, 82 -> "Rain showers"
            85, 86 -> "Snow showers"
            95 -> "Thunderstorm"
            96, 99 -> "Thunderstorm with hail"
            else -> "Partly cloudy"
        }
    } else weatherCodeToRu(code)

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

    fun windCompassLabel(deg: Double?, isEn: Boolean = englishUi()): String? {
        val d = deg?.takeIf(Double::isFinite) ?: return null
        val dirs = if (isEn) {
            arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        } else {
            arrayOf("С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ")
        }
        val idx = ((((d % 360.0) + 360.0) % 360.0) / 45.0).roundToInt() % 8
        return dirs[idx]
    }

    fun windCompassRu(deg: Double?): String? = windCompassLabel(deg, isEn = false)

    fun hpaToMmHg(hpa: Double?): Int? =
        hpa?.takeIf(Double::isFinite)?.let { (it * 0.75006).roundToInt() }

    fun aqiLabel(aqi: Int?, isEn: Boolean = englishUi()): String? = if (isEn) {
        when {
            aqi == null -> null
            aqi <= 20 -> "Good"
            aqi <= 40 -> "Fair"
            aqi <= 60 -> "Moderate"
            aqi <= 80 -> "Poor"
            else -> "Very poor"
        }
    } else aqiLabelRu(aqi)

    fun aqiLabelRu(aqi: Int?): String? = when {
        aqi == null -> null
        aqi <= 20 -> "Хороший"
        aqi <= 40 -> "Удовлетв."
        aqi <= 60 -> "Средний"
        aqi <= 80 -> "Плохой"
        else -> "Очень плохой"
    }
}

data class AirQualityResponse(
    val current: AirQualityCurrent? = null,
)

data class AirQualityCurrent(
    @SerializedName("european_aqi") val europeanAqi: Double? = null,
    @SerializedName("pm2_5") val pm25: Double? = null,
    @SerializedName("pm10") val pm10: Double? = null,
    @SerializedName("birch_pollen") val birchPollen: Double? = null,
    @SerializedName("grass_pollen") val grassPollen: Double? = null,
    @SerializedName("ragweed_pollen") val ragweedPollen: Double? = null,
)

interface OpenMeteoAirQualityService {
    @GET("v1/air-quality")
    suspend fun getAirQuality(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("current") current: String = "european_aqi,pm2_5,pm10,birch_pollen,grass_pollen,ragweed_pollen",
        @Query("timezone") timezone: String = "auto",
    ): AirQualityResponse
}

object OpenMeteoAirQualityClient {
    val api: OpenMeteoAirQualityService by lazy {
        Retrofit.Builder()
            .baseUrl("https://air-quality-api.open-meteo.com/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(OpenMeteoAirQualityService::class.java)
    }
}
