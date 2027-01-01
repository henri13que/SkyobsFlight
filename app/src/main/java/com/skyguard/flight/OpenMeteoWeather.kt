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

@Volatile internal var weatherRequestObserver: ((String) -> Unit)? = null

private val meteoHttp by lazy {
    okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
        Feed.requireEnabled(chain.request().url.host)
        weatherRequestObserver?.invoke(chain.request().url.host)
        chain.proceed(chain.request())
    }.build()
}

object OpenMeteoClient {
    val api: OpenMeteoApiService by lazy {
        Retrofit.Builder()
            .client(meteoHttp)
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
        return if (isEn) tr("%1\$s ч %2\$s мин", "%1\$sh %2\$sm").format(java.util.Locale.ROOT, hours, minutes) else "$hours ч $minutes мин"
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
            0 -> tr("Ясно", "Clear")
            1 -> tr("Преимущественно ясно", "Mainly clear")
            2 -> tr("Переменная облачность", "Partly cloudy")
            3 -> tr("Пасмурно", "Overcast")
            45, 48 -> tr("Туман", "Fog")
            51, 53, 55 -> tr("Морось", "Drizzle")
            56, 57 -> tr("Замерзающая морось", "Freezing drizzle")
            61 -> tr("Небольшой дождь", "Light rain")
            63 -> tr("Умеренный дождь", "Moderate rain")
            65 -> tr("Сильный дождь", "Heavy rain")
            66, 67 -> tr("Ледяной дождь", "Freezing rain")
            71 -> tr("Небольшой снег", "Light snow")
            73 -> tr("Умеренный снег", "Moderate snow")
            75 -> tr("Сильный снегопад", "Heavy snowfall")
            77 -> tr("Снежные зёрна", "Snow grains")
            80, 81, 82 -> tr("Ливень", "Rain showers")
            85, 86 -> tr("Снегопад", "Snow showers")
            95 -> tr("Гроза", "Thunderstorm")
            96, 99 -> tr("Гроза с градом", "Thunderstorm with hail")
            else -> tr("Переменная облачность", "Partly cloudy")
        }
    } else weatherCodeToRu(code)

    /** Переводит сохранённую русскую строку погоды/осадков на активный язык интерфейса. */
    fun localizeWeatherText(raw: String?): String? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!englishUi()) return text
        val pairs = listOf(
            "замерзающий дождь / гололёд" to tr("Замерзающий дождь / гололёд", "Freezing rain / ice"),
            "замерзающая морось / гололёд" to tr("Замерзающая морось / гололёд", "Freezing drizzle / ice"),
            "снегопад (ливневый снег)" to tr("Снегопад (ливневый снег)", "Snow showers"),
            "пыльная / песчаная буря" to tr("Пыльная / песчаная буря", "Dust storm / sandstorm"),
            "сильный дождь / ливень" to tr("Сильный дождь / ливень", "Heavy rain"),
            "переменная облачность" to tr("Переменная облачность", "Partly cloudy"),
            "преимущественно ясно" to tr("Преимущественно ясно", "Mainly clear"),
            "замерзающие осадки" to tr("Замерзающие осадки", "Freezing precipitation"),
            "замерзающая морось" to tr("Замерзающая морось", "Freezing drizzle"),
            "вулканический пепел" to tr("Вулканический пепел", "Volcanic ash"),
            "гроза с градом" to tr("Гроза с градом", "Thunderstorm with hail"),
            "гроза со снегом" to tr("Гроза со снегом", "Thunderstorm with snow"),
            "гроза с дождём" to tr("Гроза с дождём", "Thunderstorm with rain"),
            "гроза с дождем" to tr("Гроза с дождём", "Thunderstorm with rain"),
            "сильный снегопад" to tr("Сильный снегопад", "Heavy snowfall"),
            "небольшой дождь" to tr("Небольшой дождь", "Light rain"),
            "умеренный дождь" to tr("Умеренный дождь", "Moderate rain"),
            "сильный дождь" to tr("Сильный дождь", "Heavy rain"),
            "ледяной дождь" to tr("Ледяной дождь", "Freezing rain"),
            "ливневый дождь" to tr("Ливневый дождь", "Rain showers"),
            "небольшой снег" to tr("Небольшой снег", "Light snow"),
            "умеренный снег" to tr("Умеренный снег", "Moderate snow"),
            "сильный снег" to tr("Сильный снег", "Heavy snow"),
            "снежные зёрна" to tr("Снежные зёрна", "Snow grains"),
            "снежные зерна" to tr("Снежные зёрна", "Snow grains"),
            "ледяной туман" to tr("Ледяной туман", "Freezing fog"),
            "смерч / воронка" to tr("Смерч / воронка", "Tornado / funnel cloud"),
            "малооблачно" to tr("Малооблачно", "Partly cloudy"),
            "снегопад" to tr("Снегопад", "Snow showers"),
            "пасмурно" to tr("Пасмурно", "Overcast"),
            "позёмок" to tr("Позёмок", "Drifting snow"),
            "поземок" to tr("Поземок", "Drifting snow"),
            "ливень" to tr("Ливень", "Rain showers"),
            "метель" to tr("Метель", "Blowing snow"),
            "морось" to tr("Морось", "Drizzle"),
            "дымка" to tr("Дымка", "Mist"),
            "туман" to tr("Туман", "Fog"),
            "дождь" to tr("Дождь", "Rain"),
            "гроза" to tr("Гроза", "Thunderstorm"),
            "шквал" to tr("Шквал", "Squall"),
            "мгла" to tr("Мгла", "Haze"),
            "снег" to tr("Снег", "Snow"),
            "град" to tr("Град", "Hail"),
            "ясно" to tr("Ясно", "Clear"),
        )
        // Match the original observations once. A translated Serbian word can itself
        // match a shorter Russian observation and must never be translated twice.
        val translations = pairs.toMap()
        translations[text.lowercase(java.util.Locale.ROOT)]?.let { return it }
        val terms = translations.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        return Regex("(?iu)(?<![а-яё])(?:$terms)(?![а-яё])").replace(text) {
            translations[it.value.lowercase(java.util.Locale.ROOT)] ?: it.value
        }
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

    fun windCompassLabel(deg: Double?, isEn: Boolean = englishUi()): String? {
        val d = deg?.takeIf(Double::isFinite) ?: return null
        val dirs = if (isEn) {
            arrayOf(
                tr("С", "N"), tr("СВ", "NE"), tr("В", "E"), tr("ЮВ", "SE"),
                tr("Ю", "S"), tr("ЮЗ", "SW"), tr("З", "W"), tr("СЗ", "NW"),
            )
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
            aqi <= 20 -> tr("Хороший", "Good")
            aqi <= 40 -> tr("Удовлетв.", "Fair")
            aqi <= 60 -> tr("Средний", "Moderate")
            aqi <= 80 -> tr("Плохой", "Poor")
            else -> tr("Очень плохой", "Very poor")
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
            .client(meteoHttp)
            .baseUrl("https://air-quality-api.open-meteo.com/")
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(OpenMeteoAirQualityService::class.java)
    }
}

private val auroraLock = kotlinx.coroutines.sync.Mutex()
private var auroraUntil = 0L
private var auroraGrid: ByteArray? = null

// One shared grid per half-hour. Never transmit a flight number or coordinates.
internal suspend fun auroraAt(latitude: Double, longitude: Double): Int? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    if (!Feed.AURORA.enabled || latitude !in 55.0..90.0 || longitude !in -180.0..180.0) return@withContext null
    auroraLock.lock()
    try {
        val now = System.currentTimeMillis()
        if (now >= auroraUntil) {
            auroraGrid = null
            auroraUntil = now + 120000L
            val req = okhttp3.Request.Builder().url("https://services.swpc.noaa.gov/json/ovation_aurora_latest.json").build()
            meteoHttp.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@use
                val grid = ByteArray(360 * 181)
                var valid = false
                com.google.gson.stream.JsonReader(response.body!!.charStream()).use { reader ->
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "Forecast Time" -> valid = kotlin.math.abs(java.time.Instant.parse(reader.nextString()).toEpochMilli()-now) <= 3600000L
                            "coordinates" -> {
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    reader.beginArray()
                                    val x=reader.nextInt()
                                    val y=reader.nextInt()
                                    val chance=reader.nextDouble().toInt()
                                    if(x in 0..359 && y in -90..90 && chance in 0..100) grid[(y+90)*360+x]=chance.toByte()
                                    reader.endArray()
                                }
                                reader.endArray()
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                }
                if(valid) {
                    auroraGrid=grid
                    auroraUntil=now+1800000L
                }
            }
        }
        val x=kotlin.math.round(longitude).toInt()
        val y=kotlin.math.round(latitude).toInt()
        val grid=auroraGrid ?: return@withContext null
        var highest=0
        for(i in -2..2) for(j in -1..1) if(y+j<=90)
            highest=maxOf(highest,grid[(90+y+j)*360+(x+360+i)%360].toInt())
        highest.takeIf { it>=15 }
    } catch(e:kotlinx.coroutines.CancellationException){ throw e }
    catch(_:Exception){ null }
    finally { auroraLock.unlock() }
}
