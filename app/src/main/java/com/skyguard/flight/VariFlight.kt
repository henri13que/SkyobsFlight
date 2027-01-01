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
    sourceLabel: String = "VariFlight",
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
        dataSource = sourceLabel,
        lastUpdated = updatedAt,
        scheduleUpdatedAt = updatedAt,
        scheduleSource = sourceLabel,
        identityHistory = listOf(FlightIdentity.resolve(expectedFlightNumber, source = "$sourceLabel search").evidence),
    )
    return VariFlightObservation(observed, departureScheduled, status, departureTerminal,
        departureGate, checkInDesk, arrivalTerminal, departureEstimated, departureActual,
        arrivalEstimated, arrivalActual).applyTo(flight, sourceLabel)
}

/** Местное время аэропорта. Пустые значения вида «0000-00-00» отбрасываются. */
private fun variFlightTime(raw: String?): LocalDateTime? =
    runCatching { LocalDateTime.parse(raw?.trim()?.replace(' ', 'T')) }.getOrNull()

/** Слова VariFlight V3 (английские) и прежних ответов (китайские). Те же правила в skyguard-web/personal-api.mjs. */
internal fun variFlightStatus(raw: String?): FlightStatus? {
    val s = raw?.trim()?.lowercase()?.replace(Regex("[\\s_-]+"), " ").orEmpty()
    fun starts(vararg words: String) = words.any(s::startsWith)
    fun has(vararg words: String) = words.any { it in s }
    return when {
        s.isEmpty() -> null
        // До «departure» и «arrival»: «diverted flight arrival» — не прилёт в плановый аэропорт.
        starts("diver", "return") || has("备降", "返航") -> FlightStatus.DIVERTED
        starts("cancel") || has("取消") -> FlightStatus.CANCELED
        starts("delay") || has("延误") -> FlightStatus.DELAYED
        starts("arriv", "landed") || has("到达") -> FlightStatus.ARRIVED
        starts("depart") || has("起飞") -> FlightStatus.DEPARTED
        starts("circl", "climb", "cruis", "descend", "landing", "in air", "inair", "en route", "enroute") -> FlightStatus.EN_ROUTE
        starts("gate closed", "gateclosed") || has("登机结束", "登机口关闭") -> FlightStatus.GATE_CLOSED
        starts("boarding") || has("登机") -> FlightStatus.BOARDING
        starts("check in", "checkin") || has("值机") -> FlightStatus.CHECK_IN
        starts("schedul", "expected") || has("计划") -> FlightStatus.EXPECTED
        else -> null
    }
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
        actual = variFlightTime(actual)?.toString(),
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
    val estimated: String? = null,
    val actual: String? = null,
    val arrivalEstimated: String? = null,
    val arrivalActual: String? = null,
    val baggage: String? = null,
    val aircraftReg: String? = null,
    val aircraftModeS: String? = null,
) {
    fun applyTo(flight: TrackedFlight, sourceLabel: String = "VariFlight"): TrackedFlight {
        val dep = flight.departure ?: return flight
        val scheduledLocal = dep.effectiveTimeZoneId?.let { zone ->
            dep.scheduledInstant?.atZone(ZoneId.of(zone))?.toLocalDateTime()?.truncatedTo(ChronoUnit.MINUTES)
        }
        val reported = runCatching { LocalDateTime.parse(scheduled?.replace(' ', 'T')) }.getOrNull() ?: return flight
        if (observedAt == null) return flight
        val at = Instant.ofEpochSecond(observedAt).toEpochMilli()
        val scheduleChanged = scheduledLocal != null && reported.truncatedTo(ChronoUnit.MINUTES) != scheduledLocal
        val state = variFlightStatus(status)
        val ownsTimes = flight.statusSource.orEmpty().startsWith("VariFlight", ignoreCase = true)
        /** Прогноз и факт дополняют рейс, но не заменяют время другого источника. */
        fun FlightEndpoint.withTimes(estimate: String?, fact: String?): FlightEndpoint {
            val expected = variFlightTime(estimate)?.takeIf { revisedInstant == null || ownsTimes }
            val happened = variFlightTime(fact)?.takeIf { actualInstant == null || ownsTimes }
            return copy(
                revised = expected?.toString() ?: revised, revisedUtc = if (expected != null) null else revisedUtc,
                actual = happened?.toString() ?: actual, actualUtc = if (happened != null) null else actualUtc,
            )
        }
        val departure = (if (scheduleChanged && (dep.revisedInstant == null || ownsTimes)) {
            dep.copy(revised = reported.toString(), revisedUtc = null)
        } else dep).withTimes(estimated, actual)
        val reachesDestination = state != FlightStatus.DIVERTED && state != FlightStatus.CANCELED
        val arrival = flight.arrival?.let { if (reachesDestination) it.withTimes(arrivalEstimated, arrivalActual) else it }
        val evidence = AirportAssignmentEvidence(AirportAssignmentSource.VARIFLIGHT, confirmedAt = at)
        fun FlightEndpoint.supplement(t: String?, g: String?, d: String?, b: String? = null): FlightEndpoint {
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
                checkInDesk = knownField(checkInDesk) ?: knownField(d),
                baggageBelt = knownField(baggageBelt) ?: knownField(b))
        }
        val cleanReg = aircraftReg?.trim()?.uppercase()?.takeIf { it.length in 3..12 }
        val cleanHex = aircraftModeS.openSkyHex()
        val withAircraft = flight.copy(
            aircraftReg = flight.aircraftReg?.takeIf(String::isNotBlank) ?: cleanReg,
            aircraftModeS = flight.aircraftModeS.openSkyHex() ?: cleanHex,
        )
        fun applyEndpointFields(base: TrackedFlight, resolvedStatus: FlightStatus?): TrackedFlight {
            val allowDestinationFields = resolvedStatus != FlightStatus.DIVERTED && resolvedStatus != FlightStatus.CANCELED
            val nextArrival = if (resolvedStatus == FlightStatus.DIVERTED) {
                base.arrival?.copy(
                    terminal = null,
                    terminalEvidence = null,
                    gate = null,
                    gateEvidence = null,
                    baggageBelt = null,
                    revised = null,
                    revisedUtc = null,
                    actual = null,
                    actualUtc = null,
                )
            } else {
                arrival?.supplement(
                    if (allowDestinationFields) arrivalTerminal else null,
                    null,
                    null,
                    if (allowDestinationFields) baggage else null,
                )
            }
            return base.copy(
                departure = departure.supplement(terminal, gate, desk),
                arrival = nextArrival,
            )
        }
        if ((flight.statusUpdatedAt ?: 0L) > at) return applyEndpointFields(withAircraft, flight.status)
        if (state == null) return applyEndpointFields(withAircraft, flight.status)
        if (flight.hasRecognizedStatus && !ownsTimes &&
            flightStageRank(flight.status) <= 0 &&
            (state == FlightStatus.EXPECTED || at <= (flight.statusUpdatedAt ?: 0L))) {
            return applyEndpointFields(withAircraft, flight.status)
        }
        val preliminary = withAircraft.copy(
            departure = departure,
            arrival = if (reachesDestination) arrival else flight.arrival,
            status = state,
            statusRaw = status,
            statusSource = sourceLabel,
            statusUpdatedAt = at,
            statusObservations = null,
        )
        val decision = decideStatus(flight, preliminary)
        val winning = decision.winner
        val resolvedStatus = winning?.status ?: flight.status ?: state
        val targetBase = if (decision.regressionBlocked) withAircraft else applyEndpointFields(withAircraft, resolvedStatus)
        return targetBase.copy(
            status = resolvedStatus,
            statusRaw = winning?.statusRaw ?: if (decision.incomingWins) status else flight.statusRaw,
            statusSource = winning?.source ?: if (decision.incomingWins) sourceLabel else flight.statusSource,
            statusUpdatedAt = winning?.observedAt ?: if (decision.incomingWins) at else flight.statusUpdatedAt,
            statusObservations = decision.observations.takeIf { it.isNotEmpty() },
            statusConflictSource = if (decision.regressionBlocked) decision.conflictingSource else if (decision.incomingWins) null else flight.statusConflictSource,
            statusConflictAt = if (decision.regressionBlocked) at else if (decision.incomingWins) null else flight.statusConflictAt,
        )
    }

    fun hasMaterialChanges(flight: TrackedFlight): Boolean {
        val updated = applyTo(flight)
        return updated.status != flight.status ||
            updated.departure?.scheduledInstant != flight.departure?.scheduledInstant ||
            updated.departure?.expectedInstant != flight.departure?.expectedInstant ||
            updated.departure?.displayGate != flight.departure?.displayGate ||
            updated.departure?.displayTerminal != flight.departure?.displayTerminal ||
            updated.departure?.checkInDesk != flight.departure?.checkInDesk ||
            updated.arrival?.displayTerminal != flight.arrival?.displayTerminal ||
            updated.arrival?.baggageBelt != flight.arrival?.baggageBelt ||
            updated.aircraftReg != flight.aircraftReg ||
            updated.aircraftModeS != flight.aircraftModeS
    }
}
