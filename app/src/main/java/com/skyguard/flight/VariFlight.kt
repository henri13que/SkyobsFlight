package com.skyguard.flight

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal fun variFlightSlot(remainingSeconds: Long): Int? =
    listOf(5, 3, 1).firstOrNull { remainingSeconds in (it * 3600L - 900)..(it * 3600L) }

internal enum class VariFlightPhase(val wireValue: String) { WINDOW("window"), CONTROL("control"), FOLLOW_UP("followup") }

internal const val VARIFLIGHT_CONTROL_WINDOW_SECONDS = 10 * 60L
internal const val VARIFLIGHT_FOLLOW_UP_INTERVAL_MS = 15 * 60_000L

private val variFlightProviderPattern = Regex("[A-Z0-9]{2,3}[0-9]{1,4}")

internal fun variFlightProviderNumber(number: String): String? =
    number.takeIf(variFlightProviderPattern::matches)

internal fun variFlightQueryNumber(raw: String): String? = flightNumberForVariFlight(raw)

internal fun variFlightQueryNumber(flight: TrackedFlight): String? {
    val canonicalNumber = FlightIdentity.normalize(flight.flightNumber)
    return flight.identityHistory.orEmpty().firstNotNullOfOrNull { evidence ->
        val evidenceNumber = evidence.canonicalIataNumber?.let(FlightIdentity::normalize)
        if (evidenceNumber == canonicalNumber) {
            (evidence.rawFlightNumber ?: evidence.rawCallsign)?.let(::variFlightQueryNumber)
        } else null
    } ?: variFlightQueryNumber(flight.flightNumber)
}

internal fun variFlightIata(endpoint: FlightEndpoint?): String? {
    val point = endpoint ?: return null
    return AviationRegistry.findAirport(point.iata, point.icao, point.airportName)?.iata
        ?: point.iata?.trim()?.uppercase()?.takeIf(AviationRegistry::isValidIata)
}

internal fun variFlightPhase(flight: TrackedFlight, state: FlightPollState, now: Long): VariFlightPhase? {
    if (flight.status?.isFinal == true || flight.hasDeparted(now) || flight.hasLandedAtDestination(now)) return null
    val departure = flight.departure?.scheduledInstant ?: return null
    val remainingSeconds = departure.epochSecond - now / 1_000
    val cooldownElapsed = state.variFlightAttemptedAt == 0L ||
        now - state.variFlightAttemptedAt >= VARIFLIGHT_FOLLOW_UP_INTERVAL_MS
    if (!cooldownElapsed) return null
    return when {
        state.variFlightFollowUp && now >= state.variFlightNextAttemptAt -> VariFlightPhase.FOLLOW_UP
        !state.variFlightControlChecked && remainingSeconds in -900L..VARIFLIGHT_CONTROL_WINDOW_SECONDS -> VariFlightPhase.CONTROL
        variFlightSlot(remainingSeconds) != null -> VariFlightPhase.WINDOW
        else -> null
    }
}

internal fun VariFlightSearchFlight.toTrackedFlight(
    expectedFlightNumber: String,
    requestedDate: String,
    receivedAt: Long? = null,
): TrackedFlight? {
    val expectedNumber = FlightIdentity.normalize(expectedFlightNumber).takeIf(String::isNotBlank)
        ?: return null
    val number = FlightIdentity.normalize(flightNumber.orEmpty()).ifBlank { expectedNumber }
    if (number != expectedNumber) return null
    val departure = variFlightEndpoint(departureIata, departureScheduled, departureActual,
        departureTerminal, departureGate, checkInDesk) ?: return null
    val arrival = variFlightEndpoint(arrivalIata, arrivalScheduled, arrivalActual, arrivalTerminal) ?: return null
    if (departure.airportKey() == arrival.airportKey()) return null
    val date = departure.scheduledDate ?: requestedDate
    if (date != requestedDate) return null
    val observed = observedAt?.takeIf { it > 0 } ?: receivedAt?.div(1_000)?.takeIf { it > 0 }
        ?: System.currentTimeMillis() / 1_000
    val updatedAt = observed * 1_000
    val flight = TrackedFlight(
        id = flightLegId(number, date, departure.airportKey(), arrival.airportKey()),
        flightNumber = number,
        date = date,
        callsign = FlightIdentity.callsign(null, number),
        airlineName = AviationRegistry.findAirline(number.take(2))?.nameRu,
        departure = departure,
        arrival = arrival,
        aircraftReg = aircraftReg?.trim()?.takeIf(String::isNotEmpty),
        aircraftModeS = aircraftModeS.openSkyHex(),
        dataSource = "VariFlight",
        lastUpdated = updatedAt,
        scheduleUpdatedAt = updatedAt,
        scheduleSource = "VariFlight",
        identityHistory = listOf(FlightIdentity.resolve(expectedFlightNumber, source = "VariFlight search").evidence),
    )
    return VariFlightObservation(observed, departureScheduled, status, departureTerminal,
        departureGate, checkInDesk, arrivalTerminal).applyTo(flight)
}

private fun variFlightEndpoint(
    rawIata: String?,
    scheduled: String?,
    actual: String?,
    terminal: String?,
    gate: String? = null,
    checkInDesk: String? = null,
): FlightEndpoint? {
    val iata = rawIata?.trim()?.uppercase()?.takeIf(AviationRegistry::isValidIata) ?: return null
    val airport = AviationRegistry.findAirport(iata)
    return FlightEndpoint(
        iata = airport?.iata ?: iata,
        icao = airport?.icao,
        airportName = airport?.nameRu,
        city = airport?.cityRu,
        lat = airport?.lat,
        lon = airport?.lon,
        scheduled = scheduled?.trim()?.takeIf(String::isNotEmpty),
        actual = actual?.trim()?.takeIf(String::isNotEmpty),
        terminal = terminal?.trim()?.takeIf(String::isNotEmpty),
        gate = gate?.trim()?.takeIf(String::isNotEmpty),
        checkInDesk = checkInDesk?.trim()?.takeIf(String::isNotEmpty),
        timeZoneId = airport?.timeZoneId,
    )
}

internal data class VariFlightObservation(
    val observedAt: Long?,
    val scheduled: String?,
    val status: String?,
    val terminal: String?,
    val gate: String?,
    val desk: String?,
    val arrivalTerminal: String?,
) {
    fun applyTo(flight: TrackedFlight): TrackedFlight {
        val dep = flight.departure ?: return flight
        val scheduledLocal = dep.effectiveTimeZoneId?.let { zone ->
            dep.scheduledInstant?.atZone(ZoneId.of(zone))?.toLocalDateTime()?.truncatedTo(ChronoUnit.MINUTES)
        }
        val reported = runCatching { LocalDateTime.parse(scheduled?.replace(' ', 'T')) }.getOrNull() ?: return flight
        if (observedAt == null) return flight
        val at = Instant.ofEpochSecond(observedAt).toEpochMilli()
        val scheduleChanged = scheduledLocal != null && reported.truncatedTo(ChronoUnit.MINUTES) != scheduledLocal
        val departure = if (scheduleChanged && (dep.revisedInstant == null || flight.statusSource == "VariFlight")) {
            dep.copy(revised = reported.toString(), revisedUtc = null)
        } else dep
        val evidence = AirportAssignmentEvidence(AirportAssignmentSource.VARIFLIGHT, confirmedAt = at)
        fun FlightEndpoint.supplement(t: String?, g: String?, d: String?): FlightEndpoint {
            val currentTerminal = knownField(terminal)
            val currentGate = displayGate
            val newTerminal = knownField(t).takeIf {
                currentTerminal == null || terminalEvidence?.source == AirportAssignmentSource.VARIFLIGHT
            }
            val newGate = knownField(g).takeIf {
                currentGate == null || gateEvidence?.source == AirportAssignmentSource.VARIFLIGHT
            }
            return copy(terminal = newTerminal ?: terminal, terminalEvidence = if (newTerminal != null) evidence else terminalEvidence,
                gate = newGate ?: gate, gateEvidence = if (newGate != null) evidence else gateEvidence,
                checkInDesk = knownField(checkInDesk) ?: knownField(d))
        }
        val enriched = flight.copy(departure = departure.supplement(terminal, gate, desk),
            arrival = flight.arrival?.supplement(arrivalTerminal, null, null))
        if ((flight.statusUpdatedAt ?: 0L) > at) return enriched
        val state = when (status?.lowercase()) {
            "计划", "scheduled", "expected" -> FlightStatus.EXPECTED
            "登机", "正在登机", "boarding" -> FlightStatus.BOARDING
            "延误", "delayed" -> FlightStatus.DELAYED
            "取消", "cancelled", "canceled" -> FlightStatus.CANCELED
            "起飞", "departed" -> FlightStatus.DEPARTED
            "到达", "arrived", "landed" -> FlightStatus.ARRIVED
            "值机", "checkin" -> FlightStatus.CHECK_IN
            "登机结束", "gateclosed" -> FlightStatus.GATE_CLOSED
            else -> return enriched
        }
        if (flight.hasRecognizedStatus && flight.statusSource != "VariFlight" &&
            (state == FlightStatus.EXPECTED || at <= (flight.statusUpdatedAt ?: 0L))) return enriched
        return enriched.copy(status = state, statusRaw = status, statusSource = "VariFlight", statusUpdatedAt = at)
    }

    fun hasMaterialChanges(flight: TrackedFlight): Boolean {
        val updated = applyTo(flight)
        return updated.status != flight.status ||
            updated.departure?.scheduledInstant != flight.departure?.scheduledInstant ||
            updated.departure?.expectedInstant != flight.departure?.expectedInstant ||
            updated.departure?.displayGate != flight.departure?.displayGate ||
            updated.departure?.displayTerminal != flight.departure?.displayTerminal ||
            updated.departure?.checkInDesk != flight.departure?.checkInDesk ||
            updated.arrival?.displayTerminal != flight.arrival?.displayTerminal
    }
}
