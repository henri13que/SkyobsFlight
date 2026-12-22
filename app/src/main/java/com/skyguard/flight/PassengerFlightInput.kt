package com.skyguard.flight

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

internal fun manualFlight(
    rawNumber: String,
    departureDate: String,
    from: String,
    to: String,
    departureTime: String,
    arrivalDate: String,
    arrivalTime: String,
): TrackedFlight? {
    val number = flightNumberFromSearch(rawNumber).takeIf(String::isNotEmpty) ?: return null
    val day = runCatching { LocalDate.parse(departureDate) }.getOrNull() ?: return null
    val origin = manualAirport(from) ?: return null
    val destination = manualAirport(to) ?: return null
    if (origin.airportKey() == destination.airportKey()) return null

    fun schedule(point: FlightEndpoint, date: LocalDate, input: String): FlightEndpoint? {
        if (input.isBlank()) return point
        val time = runCatching { LocalTime.parse(input.trim()) }.getOrNull() ?: return null
        val zone = point.effectiveTimeZoneId ?: return null
        val local = date.atTime(time).toString()
        val instant = tripGateCloseInstant(local, zone) ?: return null
        return point.copy(scheduled = local, scheduledUtc = instant.toString())
    }

    val departure = schedule(origin, day, departureTime) ?: return null
    val landingDay = if (arrivalTime.isBlank()) day else
        runCatching { LocalDate.parse(arrivalDate) }.getOrNull() ?: return null
    val arrival = schedule(destination, landingDay, arrivalTime) ?: return null
    val departureInstant = departure.scheduledInstant
    val arrivalInstant = arrival.scheduledInstant
    if (departureInstant != null && arrivalInstant != null && !arrivalInstant.isAfter(departureInstant)) return null
    return TrackedFlight(
        id = flightLegId(number, day.toString(), departure.airportKey(), arrival.airportKey()),
        flightNumber = number,
        date = day.toString(),
        departure = departure,
        arrival = arrival,
        scheduleSource = MANUAL_SCHEDULE_SOURCE.takeIf { departureInstant != null || arrivalInstant != null },
        identityHistory = variFlightQueryNumber(rawNumber)?.let {
            listOf(FlightIdentity.resolve(it, source = "manual input").evidence)
        },
    )
}

private fun manualAirport(input: String): FlightEndpoint? {
    val code = input.trim().uppercase()
    if (!AviationRegistry.isValidIata(code) && !AviationRegistry.isValidIcao(code)) return null
    val airport = AviationRegistry.findAirport(
        iataCode = code.takeIf(AviationRegistry::isValidIata),
        icaoCode = code.takeIf(AviationRegistry::isValidIcao),
        title = null,
    ) ?: return null
    return FlightEndpoint(
        iata = airport.iata,
        icao = airport.icao,
        airportName = airport.nameRu,
        city = airport.cityRu,
        lat = airport.lat,
        lon = airport.lon,
        timeZoneId = airport.timeZoneId,
    )
}

internal const val MANUAL_SCHEDULE_SOURCE = "manual"

enum class PassengerDeadlineKind { GATE, CHECK_IN, BAG_DROP }

data class PassengerDeadlineOverrides(
    val airport: String,
    val gate: Long?,
    val checkIn: Long?,
    val bagDrop: Long?,
) {
    internal fun at(kind: PassengerDeadlineKind): Long? = when (kind) {
        PassengerDeadlineKind.GATE -> gate
        PassengerDeadlineKind.CHECK_IN -> checkIn
        PassengerDeadlineKind.BAG_DROP -> bagDrop
    }
}

internal enum class PassengerDeadlineBasis { MANUAL, AIR_MONTENEGRO, TURKISH_AIRLINES, ESTIMATED }

internal data class PassengerDeadline(val at: Instant, val basis: PassengerDeadlineBasis)

internal fun TrackedFlight.passengerDeadline(kind: PassengerDeadlineKind): PassengerDeadline? {
    val airport = departure.airportKey() ?: return null
    passengerDeadlines?.takeIf { it.airport == airport }?.at(kind)?.let {
        return PassengerDeadline(Instant.ofEpochMilli(it), PassengerDeadlineBasis.MANUAL)
    }
    val scheduled = departure?.scheduledInstant ?: return null
    val published = when (operatingCarrierIata) {
        "4O" -> airMontenegroDeadline(airport, kind)?.let { it to PassengerDeadlineBasis.AIR_MONTENEGRO }
        "TK" -> turkishDeadline(airport, arrival?.iata, kind)?.let { it to PassengerDeadlineBasis.TURKISH_AIRLINES }
        else -> null
    }
    val minutes = published?.first ?: if (kind == PassengerDeadlineKind.GATE) 20 else 60
    return PassengerDeadline(scheduled.minus(minutes.toLong(), ChronoUnit.MINUTES), published?.second ?: PassengerDeadlineBasis.ESTIMATED)
}

private val airMontenegroCheckInMinutes = mapOf(
    "TGD" to 30, "TIV" to 30, "GYD" to 40, "BNX" to 40, "BEG" to 40, "BRQ" to 40,
    "ZRH" to 60, "FRA" to 45, "IST" to 60, "ADB" to 45, "LYS" to 40, "LJU" to 30,
    "NTE" to 40, "CDG" to 40, "PRG" to 40, "FCO" to 45,
)

private fun airMontenegroDeadline(airport: String, kind: PassengerDeadlineKind): Int? = when (kind) {
    PassengerDeadlineKind.GATE -> 20
    PassengerDeadlineKind.CHECK_IN -> airMontenegroCheckInMinutes[airport]
    PassengerDeadlineKind.BAG_DROP -> null
}

private val turkishCheckInExceptions = mapOf("KWI" to 90, "CCS" to 120, "LOS" to 120)

private fun turkishDeadline(airport: String, destination: String?, kind: PassengerDeadlineKind): Int? {
    if (kind == PassengerDeadlineKind.GATE) return 20
    turkishCheckInExceptions[airport]?.let { return it }
    val originCountry = AviationRegistry.findAirport(airport)?.country?.takeIf(String::isNotBlank) ?: return null
    val destinationCountry = AviationRegistry.findAirport(destination)?.country?.takeIf(String::isNotBlank) ?: return null
    return if (originCountry == "TR" && destinationCountry == "TR") 45 else 60
}
