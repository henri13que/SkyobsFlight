package com.skyguard.flight

import java.time.Duration
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Логика поиска предыдущего рейса того же борта.
 * Отдельная UI-карточка InboundAircraftCard убрана из FlightDetailsDialog;
 * при необходимости номер рейса (N-1) и этот модуль можно использовать только как тихий источник обогащения данных о борте.
 */
internal data class InboundAircraftLeg(
    val number: String?,
    val from: String?,
    val to: String,
    val status: FlightStatus?,
    val statusRaw: String?,
    val arrivalClock: String?,
    val actual: Boolean,
    val localSource: Boolean,
    val observation: ObservedLeg? = null,
    val turnaroundMinutes: Long? = null,
    val openSkyObservation: Boolean? = null,
)

data class InboundAircraftUi(
    val key: String,
    val isLoading: Boolean = false,
    val flightNumber: String? = null,
    val from: String? = null,
    val to: String? = null,
    val status: FlightStatus? = null,
    val statusRaw: String? = null,
    val arrivalClock: String? = null,
    val actual: Boolean = false,
    val fromSaved: Boolean = false,
    val checkedAt: Long? = null,
    val message: String? = null,
    val observation: ObservedLeg? = null,
    val turnaroundMinutes: Long? = null,
    val openSkyObservation: Boolean = false,
)

internal data class InboundQuery(
    val key: String,
    val registration: String?,
    val airport: String,
    val firstDay: String,
    val lastDay: String,
)

private val FLIGHT_NUM_SPLIT = Regex("^([A-Z0-9]{2,3}?)(\\d{1,5})$")

/**
 * Предлагает парные прилетающие номера рейсов (N-1, затем N+1) с сохранением ведущих нулей,
 * например TK410 -> [TK409, TK411], SU1202 -> [SU1201, SU1203].
 */
internal fun candidateInboundFlightNumbers(flightNumber: String?): List<String> {
    val clean = flightNumber.orEmpty().uppercase().filter(Char::isLetterOrDigit)
    val match = FLIGHT_NUM_SPLIT.matchEntire(clean) ?: return emptyList()
    val carrier = match.groupValues[1]
    val digits = match.groupValues[2]
    val num = digits.toIntOrNull() ?: return emptyList()
    val padLen = digits.length
    return buildList {
        if (num > 1) add(carrier + (num - 1).toString().padStart(padLen, '0'))
        add(carrier + (num + 1).toString().padStart(padLen, '0'))
    }
}

internal fun TrackedFlight.inboundQuery(): InboundQuery? {
    if (status?.isFinal == true) return null
    val registration = aircraftReg?.trim()?.uppercase()
        ?.takeIf { it.matches(Regex("[A-Z0-9-]{3,12}")) }
    val icao24 = aircraftModeS.openSkyHex()
    if (registration == null && icao24 == null) return null
    val endpoint = departure ?: return null
    val airport = endpoint.airportKey() ?: return null
    val start = endpoint.scheduledInstant ?: return null
    val zone = endpoint.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneOffset.UTC
    val day = start.atZone(zone).toLocalDate()
    return InboundQuery(
        "${SkyGuardRepository.normalizeRegKey(registration.orEmpty())}|${icao24.orEmpty()}|$airport|${start.epochSecond}",
        registration, airport, day.minusDays(1).toString(), day.toString(),
    )
}

internal fun selectInboundAircraftLeg(
    outbound: TrackedFlight, candidates: List<TrackedFlight>, localSource: Boolean,
): InboundAircraftLeg? {
    val query = outbound.inboundQuery() ?: return null
    val deadline = outbound.departure?.scheduledInstant ?: return null
    val registration = query.registration?.let { SkyGuardRepository.normalizeRegKey(it) }
    val icao24 = outbound.aircraftModeS.openSkyHex()
    val matches = candidates.mapNotNull { candidate ->
        val candidateRegistration = candidate.aircraftReg?.let { SkyGuardRepository.normalizeRegKey(it) }
        val candidateHex = candidate.aircraftModeS.openSkyHex()
        val matchingAircraft = if (registration != null) candidateRegistration == registration
            else icao24 != null && icao24 == candidateHex
        if (!matchingAircraft || candidate.status == FlightStatus.CANCELED || candidate.status == FlightStatus.DIVERTED ||
            candidate.legKey == outbound.legKey || candidate.arrival.airportKey() != query.airport
        ) return@mapNotNull null
        if (icao24 != null && candidateHex != null && icao24 != candidateHex) return@mapNotNull null
        val airportArrival = candidate.arrival ?: return@mapNotNull null
        val arrival = airportArrival.scheduledInstant ?: return@mapNotNull null
        val origin = candidate.departure.airportKey() ?: return@mapNotNull null
        if (origin == query.airport || arrival > deadline || Duration.between(arrival, deadline) > Duration.ofHours(24)) {
            return@mapNotNull null
        }
        val start = candidate.departure?.scheduledInstant ?: return@mapNotNull null
        if (start >= arrival) return@mapNotNull null
        Triple(candidate.legKey, arrival, InboundAircraftLeg(candidate.flightNumber, origin, query.airport,
            candidate.status, candidate.statusRaw, airportArrival.departureClock(),
            airportArrival.actualInstant != null, localSource,
            turnaroundMinutes = Duration.between(airportArrival.bestInstant ?: arrival, deadline).toMinutes()))
    }.distinctBy { it.first }
    val newest = matches.maxOfOrNull { it.second } ?: return null
    return matches.filter { it.second == newest }.singleOrNull()?.third
}
