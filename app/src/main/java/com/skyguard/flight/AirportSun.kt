package com.skyguard.flight

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

data class AirportSunTimes(
    val sunrise: LocalTime?,
    val sunset: LocalTime?,
    val daylightMinutes: Int?,
)

object AirportSunCalculator {
    private const val ZENITH_DEGREES = 90.833

    /**
     * Starts with the device's current wall-clock time and zone, then converts the same instant
     * to the airport zone. Zone rules account for UTC offset changes and daylight saving time.
     */
    fun localNowForAirport(
        airportZoneId: String?,
        deviceNow: java.time.ZonedDateTime = java.time.ZonedDateTime.now(ZoneId.systemDefault()),
    ): java.time.ZonedDateTime? {
        val airportZone = runCatching { ZoneId.of(airportZoneId.orEmpty()) }.getOrNull() ?: return null
        return deviceNow.withZoneSameInstant(airportZone)
    }

    /** Computes approximate local sunrise/sunset from coordinates and the airport's IANA zone. */
    fun forDate(latitude: Double, longitude: Double, date: LocalDate, zoneId: String?): AirportSunTimes {
        val zone = runCatching { ZoneId.of(zoneId.orEmpty()) }.getOrNull()
            ?: return AirportSunTimes(null, null, null)
        val sunriseUtc = utcHour(latitude, longitude, date, isSunrise = true)
        val sunsetUtc = utcHour(latitude, longitude, date, isSunrise = false)
        val offset = date.atTime(12, 0).atZone(zone).offset.totalSeconds / 3600.0
        val sunrise = sunriseUtc?.let { localTime(it + offset) }
        val sunset = sunsetUtc?.let { localTime(it + offset) }
        val daylight = if (sunrise != null && sunset != null) {
            (sunset.toSecondOfDay() - sunrise.toSecondOfDay()).mod(86_400) / 60
        } else null
        return AirportSunTimes(sunrise, sunset, daylight)
    }

    internal fun daylightAfterArrivalMinutes(arrival: ZonedDateTime, sun: AirportSunTimes): Int? {
        val sunrise = sun.sunrise ?: return null
        val sunset = sun.sunset ?: return null
        if (!sunset.isAfter(sunrise) || arrival.toLocalTime().isBefore(sunrise)) return null
        val localSunset = arrival.toLocalDate().atTime(sunset)
        val sunsetOffset = arrival.zone.rules.getValidOffsets(localSunset).singleOrNull() ?: return null
        val remaining = Duration.between(arrival.toInstant(), localSunset.toInstant(sunsetOffset))
        return if (remaining.isNegative || remaining.isZero) 0
        else remaining.toMinutes().toInt().coerceAtLeast(1)
    }

    private fun utcHour(latitude: Double, longitude: Double, date: LocalDate, isSunrise: Boolean): Double? {
        val day = date.dayOfYear.toDouble()
        val longitudeHour = longitude / 15.0
        val approximate = day + ((if (isSunrise) 6.0 else 18.0) - longitudeHour) / 24.0
        val meanAnomaly = 0.9856 * approximate - 3.289
        val trueLongitude = normalize(meanAnomaly + 1.916 * sinDeg(meanAnomaly) +
            0.020 * sinDeg(2.0 * meanAnomaly) + 282.634)
        var rightAscension = normalize(Math.toDegrees(kotlin.math.atan(0.91764 * tan(Math.toRadians(trueLongitude)))))
        rightAscension += floor(trueLongitude / 90.0) * 90.0 - floor(rightAscension / 90.0) * 90.0
        rightAscension /= 15.0

        val sinDeclination = 0.39782 * sinDeg(trueLongitude)
        val cosDeclination = cos(Math.asin(sinDeclination))
        val cosHourAngle = (cos(Math.toRadians(ZENITH_DEGREES)) -
            sinDeclination * sinDeg(latitude)) / (cosDeclination * cos(Math.toRadians(latitude)))
        if (cosHourAngle > 1.0 || cosHourAngle < -1.0) return null

        val hourAngle = if (isSunrise) 360.0 - Math.toDegrees(acos(cosHourAngle))
            else Math.toDegrees(acos(cosHourAngle))
        val localMeanTime = hourAngle / 15.0 + rightAscension - 0.06571 * approximate - 6.622
        return (localMeanTime - longitudeHour).mod(24.0)
    }

    private fun localTime(hour: Double): LocalTime {
        val seconds = (hour.mod(24.0) * 3600.0).toInt().coerceIn(0, 86_399)
        return LocalTime.ofSecondOfDay(seconds.toLong())
    }

    private fun normalize(degrees: Double): Double = degrees.mod(360.0)
    private fun sinDeg(degrees: Double): Double = sin(Math.toRadians(degrees))
}