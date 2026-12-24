package com.skyguard.flight

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

internal const val DEMO_FLIGHT_ID = "skyobs-demo-flight"

/** Пример для тех, у кого ещё нет ключа. Запросов по нему нет, в архив и статистику он не попадает. */
internal val TrackedFlight.isDemo: Boolean get() = id == DEMO_FLIGHT_ID

internal fun demoFlight(now: Long): TrackedFlight {
    val quarter = TimeUnit.MINUTES.toMillis(15)
    val departure = (now + TimeUnit.MINUTES.toMillis(100)) / quarter * quarter
    val arrival = departure + TimeUnit.MINUTES.toMillis(230)
    fun point(code: String, scheduled: Long, delayMinutes: Long, terminal: String, gate: String?): FlightEndpoint {
        val airport = AviationRegistry.findAirport(code, null, null)
        val planned = Instant.ofEpochMilli(scheduled)
        val local = airport?.timeZoneId?.let { planned.atZone(ZoneId.of(it)).toLocalDateTime().toString() }
        return FlightEndpoint(
            iata = code, icao = airport?.icao, airportName = airport?.nameRu, city = airport?.cityRu,
            lat = airport?.lat, lon = airport?.lon, timeZoneId = airport?.timeZoneId,
            scheduled = local, scheduledUtc = planned.toString(),
            revisedUtc = planned.plusSeconds(delayMinutes * 60).toString(),
            terminal = terminal, gate = gate,
        )
    }
    val from = point("IST", departure, 20, "1", "F12")
    val to = point("LHR", arrival, 15, "2", null)
    return TrackedFlight(
        id = DEMO_FLIGHT_ID,
        flightNumber = "XX100",
        date = from.scheduledDate,
        airlineName = "SkyObs Demo",
        status = FlightStatus.DELAYED,
        departure = from,
        arrival = to,
        aircraftModel = "Airbus A321neo",
        dataSource = DEMO_SOURCE,
        scheduleSource = DEMO_SOURCE,
        statusSource = DEMO_SOURCE,
        scheduleUpdatedAt = now,
        statusUpdatedAt = now,
        lastUpdated = now,
    )
}

internal const val DEMO_SOURCE = "SkyObs Demo"

/** Пример устаревает через три часа после придуманного прилёта. */
internal fun TrackedFlight.isExpiredDemo(now: Long): Boolean =
    isDemo && (arrival?.scheduledInstant?.toEpochMilli() ?: 0L) + TimeUnit.HOURS.toMillis(3) < now
