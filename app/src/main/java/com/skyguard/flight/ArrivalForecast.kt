package com.skyguard.flight

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

internal data class ArrivalForecast(val temperature: Int?, val rainProbability: Int?, val wind: Int? = null)

// Open-Meteo temperature is instantaneous. Precipitation probability covers the preceding hour.
internal fun BoardingAirportWeather.atArrival(instant: Instant): ArrivalForecast? {
    val hours = hourly ?: return null
    val times = hours.time ?: return null
    val zone = forecastZone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return null
    val start = instant.atZone(zone).truncatedTo(ChronoUnit.HOURS)
    fun index(time: java.time.ZonedDateTime): Int? {
        val local = time.toLocalDateTime()
        val offsets = zone.rules.getValidOffsets(local)
        val key = local.toString()
        val indices = times.indices.filter { times.getOrNull(it)?.take(16) == key }
        // Do not guess which occurrence a single ambiguous clock label means.
        if (indices.size != offsets.size) return null
        return indices.getOrNull(offsets.indexOf(time.offset))
    }
    val i = index(start) ?: return null
    val end = index(start.plusHours(1))
    val temperature = hours.temperature?.getOrNull(i)?.takeIf { it.isFinite() }?.roundToInt()
    val rain = end?.let { hours.precipitationProbability?.getOrNull(it) }
        ?.takeIf { it in 0.0..100.0 }?.roundToInt()
    if (temperature == null && rain == null) return null
    return ArrivalForecast(temperature, rain, hours.windSpeed?.getOrNull(i)?.takeIf { it.isFinite() }?.roundToInt())
}

internal fun BoardingAirportWeather.window(eta: Instant): List<String> {
    val zone = forecastZone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return emptyList()
    return (-2..2).mapNotNull { offset ->
        val at = eta.plusSeconds(offset * 3600L)
        val sample = atArrival(at) ?: return@mapNotNull null
        val clock = at.atZone(zone).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:00"))
        listOfNotNull(if (offset == 0) "On arrival · $clock" else clock,
            sample.temperature?.let { "$it °C" }, sample.rainProbability?.let { "rain $it%" },
            sample.wind?.let { "wind $it m/s" }).joinToString(" · ")
    }
}

// New cache entries use stable fields. Existing RU/EN entries remain readable offline.
internal fun arrivalLine(line: String): String = line.split(" · ").joinToString(" · ") { part ->
    when {
        part == line.substringBefore(" · ") && line.substringAfter(" · ").matches(Regex("[0-9]{2}[.][0-9]{2} [0-9]{2}:[0-9]{2}.*")) -> tr("К прилёту", "On arrival")
        part.endsWith("%") ->
            tr("осадки", "Precipitation") + " " + part.substringAfter(' ')
        part.matches(Regex("[^ ]+ -?[0-9]+ ./.")) ->
            tr("ветер", "Wind") + " " + part.substringAfter(' ').substringBefore(' ') + " " + tr("м/с", "m/s")
        part.matches(Regex("[0-9]{2}[.][0-9]{2} [0-9]{2}:[0-9]{2}")) -> runCatching {
            val date = java.time.MonthDay.of(part.substring(3, 5).toInt(), part.take(2).toInt())
            val pattern = if (activeUiLang() == "en") "MMM d" else "d MMM"
            date.format(java.time.format.DateTimeFormatter.ofPattern(pattern, uiTextLocale())) + " " + part.takeLast(5)
        }.getOrDefault(part)
        else -> part
    }
}
