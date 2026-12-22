package com.skyguard.flight

import java.time.Duration

internal fun FlightEndpoint?.withRegistryAirportCodes(source: String? = null): FlightEndpoint? {
    val endpoint = this ?: return null
    val previousEvidence = endpoint.airportIdentityEvidence.orEmpty().lastOrNull()
    val iataChanged = previousEvidence != null && endpoint.iata != previousEvidence.canonicalIata
    val icaoChanged = previousEvidence != null && endpoint.icao != previousEvidence.canonicalIcao
    val rawIata = when {
        previousEvidence == null || iataChanged -> endpoint.iata
        icaoChanged && previousEvidence.rawIata == null && endpoint.iata == previousEvidence.canonicalIata -> null
        else -> previousEvidence.rawIata
    }
    val rawIcao = when {
        previousEvidence == null || icaoChanged -> endpoint.icao
        iataChanged && previousEvidence.rawIcao == null && endpoint.icao == previousEvidence.canonicalIcao -> null
        else -> previousEvidence.rawIcao
    }
    val resolution = if (previousEvidence != null && !iataChanged && !icaoChanged) {
        AirportIdentityResolver.resolve(previousEvidence.canonicalIata, previousEvidence.canonicalIcao).copy(
            confidence = previousEvidence.confidence,
            rawIata = previousEvidence.rawIata,
            rawIcao = previousEvidence.rawIcao,
            rawName = previousEvidence.rawName,
            rawStationCode = previousEvidence.rawStationCode,
        )
    } else {
        AirportIdentityResolver.resolve(rawIata, rawIcao, if (previousEvidence == null) endpoint.airportName else null)
    }
    val evidence = if (previousEvidence != null && !iataChanged && !icaoChanged) previousEvidence
        else resolution.evidence(source)
    val airport = resolution.airport
    return endpoint.copy(
        iata = airport?.iata?.takeIf(AviationRegistry::isValidIata)
            ?: rawIata?.trim()?.uppercase()?.takeIf(AviationRegistry::isValidIata),
        icao = airport?.icao?.takeIf(AviationRegistry::isValidIcao)
            ?: rawIcao?.trim()?.uppercase()?.takeIf(AviationRegistry::isValidIcao),
        airportName = endpoint.airportName?.takeIf(String::isNotBlank) ?: airport?.nameRu,
        city = endpoint.city?.takeIf(String::isNotBlank) ?: airport?.cityRu,
        lat = endpoint.lat ?: airport?.lat,
        lon = endpoint.lon ?: airport?.lon,
        timeZoneId = endpoint.timeZoneId ?: airport?.timeZoneId,
        airportIdentityEvidence = (endpoint.airportIdentityEvidence.orEmpty() + evidence)
            .distinctBy { listOf(it.rawIata, it.rawIcao, it.rawName, it.rawStationCode, it.source, it.confidence) }
            .takeLast(8),
    )
}

internal fun FlightEndpoint?.airportKey(): String? {
    val point = this ?: return null
    val normalized = point.withRegistryAirportCodes() ?: return null
    if (normalized.hasAirportIdentityConflict()) return null
    return normalized.iata?.takeIf(AviationRegistry::isValidIata)
        ?: normalized.icao?.takeIf(AviationRegistry::isValidIcao)?.let { icao ->
            AviationRegistry.findAirport(iataCode = null, icaoCode = icao, title = null)
                ?.iata?.takeIf(AviationRegistry::isValidIata) ?: icao
        }
}

internal fun FlightEndpoint?.hasAirportIdentityConflict(): Boolean =
    this?.withRegistryAirportCodes()?.airportIdentityEvidence.orEmpty().lastOrNull()?.confidence ==
        AirportIdentityConfidence.CONFLICT

internal val TrackedFlight.hasCompleteLeg: Boolean
    get() {
        val from = departure.airportKey()
        val to = arrival.airportKey()
        return date != null && from != null && to != null && from != to
    }

internal val TrackedFlight.routeKey: String?
    get() {
        val from = departure.airportKey() ?: return null
        val to = arrival.airportKey() ?: return null
        val number = SkyGuardRepository.normalizeFlightNumber(flightNumber)
        return if (from == to || number.isBlank()) null else "${number}_${from}_${to}"
    }

internal fun TrackedFlight.flightNumberAliases(): Set<String> = buildSet {
    listOf(
        flightNumber,
        callsign,
        FlightIdentity.withCarrier(callsign?.takeUnless(String::isBlank) ?: flightNumber, operatingCarrierIata),
    ).forEach { raw ->
        FlightIdentity.normalize(raw.orEmpty()).takeIf(String::isNotBlank)?.let(::add)
    }
    identityHistory.orEmpty().forEach { evidence ->
        (evidence.aliases + listOfNotNull(evidence.canonicalIataNumber, evidence.canonicalIcaoCallsign))
            .map(FlightIdentity::normalize)
            .filter(String::isNotBlank)
            .forEach(::add)
    }
}

internal fun TrackedFlight.matchesFlightNumber(raw: String): Boolean {
    val normalized = FlightIdentity.normalize(raw)
    return normalized.isNotBlank() && normalized in flightNumberAliases()
}

internal fun TrackedFlight.sameFlightIdentity(other: TrackedFlight): Boolean =
    flightNumberAliases().any(other.flightNumberAliases()::contains)

internal fun TrackedFlight.withNormalizedFlightIdentity(): TrackedFlight {
    val source = scheduleSource ?: statusSource ?: dataSource
    val identity = FlightIdentity.resolve(flightNumber, callsign, operatingCarrierIata, source)
    val normalizedNumber = identity.canonicalIataNumber
        ?.takeIf(String::isNotBlank)
        ?: FlightIdentity.normalize(flightNumber).ifBlank { flightNumber.trim().uppercase() }
    val fallbackCallsign = FlightIdentity.withCarrier(normalizedNumber, operatingCarrierIata) ?: normalizedNumber
    val evidence = (identityHistory.orEmpty() + identity.evidence)
        .distinctBy { listOf(it.rawFlightNumber, it.rawCallsign, it.operatingCarrierIata, it.source) }
        .takeLast(32)
    return copy(
        flightNumber = normalizedNumber,
        callsign = identity.canonicalIcaoCallsign ?: FlightIdentity.callsign(callsign, fallbackCallsign),
        departure = departure.withRegistryAirportCodes(source),
        arrival = arrival.withRegistryAirportCodes(source),
        identityHistory = evidence,
    )
}

internal fun TrackedFlight.sameFlightMovement(other: TrackedFlight): Boolean {
    if (!sameFlightInstanceCandidate(other)) return false
    val first = departure?.scheduledInstant ?: return false
    val second = other.departure?.scheduledInstant ?: return false
    return Duration.between(first, second).abs() <= Duration.ofMinutes(30)
}

/** A conservative candidate match; missing times are acceptable only if the match is unambiguous. */
internal fun TrackedFlight.sameFlightInstanceCandidate(other: TrackedFlight): Boolean {
    if (departure.hasAirportIdentityConflict() || arrival.hasAirportIdentityConflict() ||
        other.departure.hasAirportIdentityConflict() || other.arrival.hasAirportIdentityConflict()
    ) return false
    if (date == null || date != other.date) return false
    val from = departure.airportKey()
    val otherFrom = other.departure.airportKey()
    val to = arrival.airportKey()
    val otherTo = other.arrival.airportKey()
    if ((from != null && otherFrom != null && from != otherFrom) ||
        (to != null && otherTo != null && to != otherTo)
    ) return false

    val first = departure?.scheduledInstant
    val second = other.departure?.scheduledInstant
    val sameNumber = sameFlightIdentity(other)
    val sameCompleteRoute = from != null && to != null && from == otherFrom && to == otherTo
    if (sameNumber) {
        return if (first != null && second != null) {
            Duration.between(first, second).abs() <= Duration.ofMinutes(30)
        } else {
            sameCompleteRoute
        }
    }

    return sameCompleteRoute && first != null && second != null &&
        Duration.between(first, second).abs() <= Duration.ofMinutes(5)
}

internal fun TrackedFlight.withUniqueInstanceId(existingIds: Set<String>): TrackedFlight {
    val baseId = id.ifBlank { legKey }
    if (baseId !in existingIds) return copy(id = baseId)
    val scheduled = departure?.scheduledInstant?.epochSecond?.toString() ?: "unscheduled"
    val normalizedCallsign = FlightIdentity.callsign(this.callsign, flightNumber).orEmpty().ifBlank {
        FlightIdentity.normalize(flightNumber)
    }
    val uniqueBase = "${baseId}_${scheduled}_$normalizedCallsign"
    var uniqueId = uniqueBase
    var suffix = 2
    while (uniqueId in existingIds) uniqueId = "${uniqueBase}_$suffix".also { suffix++ }
    return copy(id = uniqueId)
}

internal fun flightLegId(number: String, day: String?, from: String?, to: String?): String =
    "${number}_${day ?: "undated"}_${from ?: "x"}_${to ?: "x"}"

internal val TrackedFlight.legKey: String
    get() = if (hasCompleteLeg) {
        flightLegId(SkyGuardRepository.normalizeFlightNumber(flightNumber), date, departure.airportKey(), arrival.airportKey())
    } else {
        SkyGuardRepository.flightTrackingKey(id)
    }

internal fun TrackedFlight.movementKey() =
    Triple(legKey, departure?.scheduledInstant, arrival?.scheduledInstant)

internal fun TrackedFlight.sameRoute(other: TrackedFlight): Boolean =
    departure.airportKey() != null && arrival.airportKey() != null &&
        departure.airportKey() == other.departure.airportKey() && arrival.airportKey() == other.arrival.airportKey()

/** Match a candidate against every fact already known about an incomplete record. */
internal fun TrackedFlight.canComplete(partial: TrackedFlight): Boolean {
    if (!hasCompleteLeg || partial.hasCompleteLeg) return false
    if (flightNumberAliases().isEmpty() || !sameFlightIdentity(partial)) return false
    if (partial.date != null && partial.date != date && partial.pendingArrivalLookup != true) return false
    val knownFrom = partial.departure.airportKey()
    val knownTo = partial.arrival.airportKey()
    if (knownFrom == null && knownTo == null && partial.date == null) return false
    if (knownFrom != null && knownFrom != departure.airportKey()) return false
    if (knownTo != null && knownTo != arrival.airportKey()) return false
    val expectedArrivalDay = dateOf(partial.arrival?.scheduled)
    if (partial.pendingArrivalLookup == true && expectedArrivalDay != null &&
        dateOf(arrival?.scheduled) != expectedArrivalDay) return false
    fun timeMatches(known: FlightEndpoint?, resolved: FlightEndpoint?): Boolean {
        val expected = known?.scheduledInstant ?: return true
        val found = resolved?.scheduledInstant ?: return false
        return Duration.between(expected, found).abs() <= Duration.ofMinutes(1)
    }
    return timeMatches(partial.departure, departure) && timeMatches(partial.arrival, arrival)
}

internal fun YandexSegmentDto.scheduleAddKey(): String =
    listOf("yandex", thread?.uid, thread?.number, from?.code, to?.code, departure, arrival).joinToString("|")

internal fun AdbFidsItemDto.boardAddKey(iata: String, isDeparture: Boolean, day: String): String =
    listOf("board", iata, isDeparture, number, day, movement?.scheduledTime?.utc ?: movement?.scheduledTime?.local, movement?.airport?.iata)
        .joinToString("|")
