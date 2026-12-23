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
    val minutes = published?.first ?: when (kind) {
        PassengerDeadlineKind.GATE -> estimatedGateCloseMinutes(airport)
        PassengerDeadlineKind.CHECK_IN, PassengerDeadlineKind.BAG_DROP -> 60
    }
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

private val wideBodyPattern = Regex("""\b(A33[02389]|33[02389]|A34[0-9]|A35[09K]|35[09K]|A38[08]|B74[0-9]|74[48]|B76[0-9]|76[234]|B77[0-9W]|77[23W]|B78[0-9X]|78[89X])\b""", RegexOption.IGNORE_CASE)

private fun TrackedFlight.approxDistanceKm(): Int? {
    distanceKm?.let { return it }
    val dep = AviationRegistry.findAirport(departure.airportKey()) ?: return null
    val arr = AviationRegistry.findAirport(arrival.airportKey()) ?: return null
    val r = 6371.0
    val dLat = Math.toRadians(arr.lat - dep.lat)
    val dLon = Math.toRadians(arr.lon - dep.lon)
    val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
        kotlin.math.cos(Math.toRadians(dep.lat)) * kotlin.math.cos(Math.toRadians(arr.lat)) *
        kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
    return (2 * r * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))).toInt()
}

/**
 * Official-practice gate-close lead times (minutes before departure) across major carriers and hubs.
 */
internal fun TrackedFlight.estimatedGateCloseMinutes(airport: String = departure.airportKey().orEmpty()): Int {
    val carrier = operatingCarrierIata?.trim()?.uppercase().orEmpty()
    val dist = approxDistanceKm()
    val byCarrier = when (carrier) {
        "B2" -> 40                                      // Belavia
        "W6", "W9", "W4", "5W" -> 30                    // Wizz Air group
        "FR", "RK", "RR", "AL", "LW" -> 30              // Ryanair group
        "U2", "EC", "DS" -> 30                          // easyJet group
        "G9", "3L", "E5" -> 30                          // Air Arabia group
        "JU" -> if (dist != null && dist >= 4000) 40 else 20 // Air Serbia long-haul vs standard
        "FZ" -> 25                                      // flydubai
        "DP" -> if (airport in setOf("VKO", "SVO", "AER")) 20 else 25 // Pobeda
        "U6" -> 25                                      // Ural Airlines
        else -> 20                                      // TK, EK, QR, EY, BA, SU, S7, AF, KL, LH, LO, etc.
    }
    // Changi (SIN) performs security screening at the gate itself.
    return if (airport == "SIN") maxOf(byCarrier, 30) else byCarrier
}

/**
 * Estimated boarding START lead time (minutes before departure) so passengers arrive before boarding opens,
 * never confused with gate-close cutoff (GATE = -20..-40 min).
 */
internal fun TrackedFlight.estimatedBoardingStartMinutes(): Int {
    val model = aircraftModel.orEmpty()
    val dep = AviationRegistry.findAirport(departure.airportKey())
    val arr = AviationRegistry.findAirport(arrival.airportKey())
    val dist = approxDistanceKm()
    val baseStart = when {
        model.isNotBlank() && wideBodyPattern.containsMatchIn(model) -> 60
        dist != null && dist >= 4000 -> 60
        dep?.country?.isNotBlank() == true && arr?.country?.isNotBlank() == true &&
            dep.country.equals(arr.country, ignoreCase = true) -> 40
        else -> 45
    }
    // Guarantee boarding start is always at least 15 minutes before gate closes (e.g. B2=-55, W6/FR=-45).
    return maxOf(baseStart, estimatedGateCloseMinutes() + 15)
}
