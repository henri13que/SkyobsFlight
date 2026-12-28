package com.skyguard.flight

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

internal const val DEMO_FLIGHT_ID = "skyobs-demo-flight"

/** Пример для тех, у кого ещё нет ключа. Запросов по нему нет, в архив и статистику он не попадает. */
internal val TrackedFlight.isDemo: Boolean get() = id == DEMO_FLIGHT_ID || id.startsWith("skyobs-demo-")

internal fun demoFlights(now: Long): List<TrackedFlight> {
    val quarter = TimeUnit.MINUTES.toMillis(15)
    val base = (now / quarter) * quarter
    fun h(hours: Double) = base + (hours * 3_600_000.0).toLong()
    fun build(
        id: String, num: String, airline: String, fromCode: String, toCode: String,
        depMs: Long, arrMs: Long, termFrom: String, gateFrom: String?, termTo: String,
        model: String, status: FlightStatus = FlightStatus.SCHEDULED, delayMin: Long = 0,
    ): TrackedFlight {
        fun ep(code: String, ms: Long, delay: Long, term: String, gate: String?): FlightEndpoint {
            val ap = AviationRegistry.findAirport(code, null, null)
            val planned = Instant.ofEpochMilli(ms)
            val local = ap?.timeZoneId?.let { planned.atZone(ZoneId.of(it)).toLocalDateTime().toString() }
            return FlightEndpoint(
                iata = code, icao = ap?.icao, airportName = ap?.nameRu, city = ap?.cityRu,
                lat = ap?.lat, lon = ap?.lon, timeZoneId = ap?.timeZoneId,
                scheduled = local, scheduledUtc = planned.toString(),
                revisedUtc = if (delay > 0) planned.plusSeconds(delay * 60).toString() else null,
                terminal = term, gate = gate,
            )
        }
        val from = ep(fromCode, depMs, delayMin, termFrom, gateFrom)
        val to = ep(toCode, arrMs, if (delayMin > 0) (delayMin - 5).coerceAtLeast(0) else 0, termTo, null)
        return TrackedFlight(
            id = id, flightNumber = num, date = from.scheduledDate, airlineName = airline,
            status = status, departure = from, arrival = to, aircraftModel = model,
            dataSource = DEMO_SOURCE, scheduleSource = DEMO_SOURCE, statusSource = DEMO_SOURCE,
            scheduleUpdatedAt = now, statusUpdatedAt = now, lastUpdated = now,
        )
    }
    return listOf(
        build("skyobs-demo-1", "SU2404", "Aeroflot", "SVO", "FCO", h(-1.5), h(2.2), "C", "C14", "3", "Airbus A321neo", FlightStatus.EN_ROUTE),
        build("skyobs-demo-2", "TK414", "Turkish Airlines", "LED", "IST", h(28.0), h(32.1), "1", "D08", "1", "Airbus A321", FlightStatus.DELAYED, 20),
        build("skyobs-demo-3", "TK720", "Turkish Airlines", "IST", "SIN", h(34.5), h(45.2), "1", "B12", "1", "Boeing 787-9"),
        build("skyobs-demo-4", "LH112", "Lufthansa", "FRA", "MUC", h(96.0), h(97.0), "1", "A22", "2", "Airbus A320neo"),
        build("skyobs-demo-5", "KL861", "KLM", "AMS", "HND", h(144.0), h(156.5), "2", "E09", "3", "Boeing 777-300ER"),
        build("skyobs-demo-6", "QR230", "Qatar Airways", "DOH", "BKK", h(240.0), h(247.0), "1", "C31", "1", "Airbus A350-900"),
        build("skyobs-demo-7", "OS719", "Austrian Airlines", "VIE", "BEG", h(336.0), h(337.2), "3", "G12", "2", "Embraer E195"),
        build("skyobs-demo-8", "JU170", "Air Serbia", "BEG", "TGD", h(339.5), h(340.5), "2", "A04", "1", "Airbus A319"),
    )
}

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
