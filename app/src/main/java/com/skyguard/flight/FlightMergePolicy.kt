package com.skyguard.flight

internal fun TrackedFlight.isOlderSnapshotThan(saved: TrackedFlight): Boolean {
    val incoming = statusUpdatedAt ?: lastUpdated ?: return false
    val existing = saved.statusUpdatedAt ?: saved.lastUpdated ?: return false
    return incoming < existing
}

internal fun mergeChannelChecks(saved: List<ChannelCheck>?, incoming: List<ChannelCheck>?) =
    (saved.orEmpty() + incoming.orEmpty()).sortedBy { it.time }.asReversed()
        .distinctBy { it.channel }.take(8).asReversed().takeIf { it.isNotEmpty() }

internal data class StatusDecision(
    val observations: List<FlightStatusObservation>,
    val winner: FlightStatusObservation?,
    val incomingWins: Boolean,
    val regressionBlocked: Boolean = false,
    val conflictingSource: String? = null,
)

/**
 * Canonical monotonic progression of a normal flight lifecycle.
 * Disruption states (CANCELED, DIVERTED, INCIDENT) and UNKNOWN return -1 and are handled separately.
 */
internal fun flightStageRank(status: FlightStatus?): Int = when (status) {
    FlightStatus.EXPECTED, FlightStatus.DELAYED -> 0
    FlightStatus.CHECK_IN -> 1
    FlightStatus.BOARDING -> 2
    FlightStatus.GATE_CLOSED -> 3
    FlightStatus.DEPARTED -> 4
    FlightStatus.EN_ROUTE -> 5
    FlightStatus.APPROACHING -> 6
    FlightStatus.ARRIVED -> 7
    FlightStatus.CANCELED, FlightStatus.DIVERTED, FlightStatus.INCIDENT, FlightStatus.UNKNOWN, null -> -1
}

private const val RADAR_FRESHNESS_MS = 30 * 60_000L

private fun parseIsoUtcMillis(raw: String?): Long? =
    raw?.trim()?.takeIf(String::isNotEmpty)?.let { s ->
        runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
    }

private fun radarCallsignConflictsWithFlight(callsign: String?, flightNumber: String?): Boolean {
    val cs = callsign?.trim()?.uppercase()?.replace(Regex("[^A-Z0-9]"), "") ?: return false
    val fn = flightNumber?.trim()?.uppercase()?.replace(Regex("[^A-Z0-9]"), "") ?: return false
    val csDigits = Regex("(\\d+)").find(cs)?.groupValues?.getOrNull(1)?.trimStart('0').orEmpty()
    val fnDigits = Regex("(\\d+)").find(fn)?.groupValues?.getOrNull(1)?.trimStart('0').orEmpty()
    return csDigits.isNotEmpty() && fnDigits.isNotEmpty() && csDigits != fnDigits
}

/**
 * Shared confirmed landing check used across merge policy, flight progress, notifications and polling.
 */
internal fun TrackedFlight.hasConfirmedLanding(now: Long = Long.MAX_VALUE): Boolean {
    if (status == FlightStatus.CANCELED || status == FlightStatus.DIVERTED) return false
    if (status == FlightStatus.ARRIVED) return true
    if (arrival?.actualInstant?.toEpochMilli()?.let { it <= now } == true) return true
    if (parseIsoUtcMillis(touchdownUtc)?.let { it <= now } == true) return true
    if (parseIsoUtcMillis(atGateUtc)?.let { it <= now } == true) return true
    return false
}

/**
 * Shared confirmed airborne ADS-B radar check with freshness, flight-window and callsign ownership guard.
 */
internal fun TrackedFlight.hasConfirmedAirborneRadar(now: Long = Long.MAX_VALUE): Boolean {
    if (status == FlightStatus.CANCELED || hasConfirmedLanding(now)) return false
    val obs = live ?: return false
    if (obs.receiverArea || obs.onGround != false || (obs.altitudeM ?: 0) < 150) return false
    if (radarCallsignConflictsWithFlight(obs.openSky?.callsign, flightNumber)) return false
    if (now != Long.MAX_VALUE && obs.fetchedAt > 0L && now - obs.fetchedAt > RADAR_FRESHNESS_MS) return false
    val depPlanned = departure?.scheduledInstant?.toEpochMilli()
    if (depPlanned != null && obs.fetchedAt > 0L && obs.fetchedAt < depPlanned - 60 * 60_000L) return false
    return true
}

/**
 * Shared confirmed takeoff / in-flight check (not including ARRIVED; use hasConfirmedDeparture for monotonic floor).
 */
internal fun TrackedFlight.hasConfirmedTakeoff(now: Long = Long.MAX_VALUE): Boolean {
    if (status == FlightStatus.CANCELED) return false
    if (status == FlightStatus.DEPARTED || status == FlightStatus.EN_ROUTE || status == FlightStatus.APPROACHING) return true
    if (departure?.actualInstant?.toEpochMilli()?.let { it <= now } == true) return true
    if (parseIsoUtcMillis(takeoffUtc)?.let { it <= now } == true) return true
    return false
}

internal fun TrackedFlight.hasConfirmedDeparture(now: Long = Long.MAX_VALUE): Boolean =
    hasConfirmedLanding(now) || hasConfirmedTakeoff(now)

internal fun TrackedFlight.hasDivertedCompleted(now: Long = System.currentTimeMillis()): Boolean {
    if (status != FlightStatus.DIVERTED) return false
    val depFloor = (departure?.actualInstant ?: departure?.expectedInstant)?.toEpochMilli() ?: 0L
    val divAt = statusUpdatedAt ?: lastUpdated ?: 0L
    val obs = live?.takeUnless { it.receiverArea }
    if (obs != null && obs.onGround == true && obs.fetchedAt <= now &&
        (divAt == 0L || obs.fetchedAt >= divAt) &&
        (depFloor == 0L || obs.fetchedAt >= depFloor + 15 * 60_000L)
    ) {
        return true
    }
    val anchor = maxOf(divAt, arrival?.expectedInstant?.toEpochMilli() ?: 0L, depFloor)
    if (anchor > 0L && now - anchor >= 4 * 3_600_000L && !hasConfirmedAirborneRadar(now)) {
        return true
    }
    return false
}

internal fun TrackedFlight.isDivertedActive(now: Long = System.currentTimeMillis()): Boolean =
    status == FlightStatus.DIVERTED && !hasDivertedCompleted(now)

private fun isReliableReinstatementSource(source: String?): Boolean {
    val s = source?.trim()?.lowercase().orEmpty()
    if (s.isEmpty()) return false
    return listOf("yandex", "яндекс", "opensky", "boardingpass", "booking", "manual", "demo").none { it in s }
}

internal fun decideStatus(old: TrackedFlight, fresh: TrackedFlight): StatusDecision {
    fun currentObservation(flight: TrackedFlight): FlightStatusObservation? {
        val source = flight.statusSource?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val observedAt = flight.statusUpdatedAt ?: return null
        val status = flight.status ?: return null
        flight.statusObservations.orEmpty().firstOrNull {
            it.source.equals(source, true) && it.observedAt == observedAt && it.status == status
        }?.let { return it }
        return FlightStatusObservation(source, observedAt, status, flight.statusRaw,
            departureForecast = flight.departure?.revisedInstant?.toEpochMilli(),
            arrivalForecast = flight.arrival?.revisedInstant?.toEpochMilli(),
            reportedGate = flight.departure?.displayGate)
    }

    val incomingIsOlder = fresh.isOlderSnapshotThan(old)
    val oldDep = old.departure?.expectedInstant?.toEpochMilli()
    val newDep = fresh.departure?.expectedInstant?.toEpochMilli()
    val pushedLater = oldDep != null && newDep != null && newDep - oldDep >= 20 * 60_000L
    val refNow = listOfNotNull(old.statusUpdatedAt, fresh.statusUpdatedAt, old.lastUpdated, fresh.lastUpdated, old.live?.fetchedAt)
        .maxOrNull() ?: Long.MAX_VALUE

    val hasConfirmedArrival = old.hasConfirmedLanding(refNow) || (!incomingIsOlder && fresh.hasConfirmedLanding(refNow))
    val hasConfirmedAirborne = old.hasConfirmedAirborneRadar(refNow)
    val hasConfirmedDeparture = hasConfirmedArrival ||
        old.hasConfirmedDeparture(refNow) ||
        (!incomingIsOlder && fresh.hasConfirmedDeparture(refNow))
    val confirmedFloor = maxOf(
        if (hasConfirmedArrival) 7 else -1,
        if (hasConfirmedAirborne) 5 else -1,
        if (hasConfirmedDeparture) 4 else -1,
        flightStageRank(old.status),
    )

    val oldCurrent = currentObservation(old)
    val observationsBySource = linkedMapOf<String, FlightStatusObservation>()
    var sameSourceRegressed: FlightStatusObservation? = null

    fun acceptObservation(observation: FlightStatusObservation, isIncoming: Boolean) {
        val sourceKey = observation.source.trim().lowercase()
        val previousObservation = observationsBySource[sourceKey]
        val known = observation.status != FlightStatus.UNKNOWN
        val previousKnown = previousObservation != null && previousObservation.status != FlightStatus.UNKNOWN
        if (previousObservation == null) {
            observationsBySource[sourceKey] = observation
            return
        }
        if (known && !previousKnown) {
            observationsBySource[sourceKey] = observation
            return
        }
        if (known == previousKnown && observation.observedAt >= previousObservation.observedAt) {
            val prevRank = flightStageRank(previousObservation.status)
            val nextRank = flightStageRank(observation.status)
            val isDisruption = observation.status == FlightStatus.CANCELED || observation.status == FlightStatus.DIVERTED
            val allowedReschedule = prevRank in 1..3 &&
                observation.status in setOf(FlightStatus.EXPECTED, FlightStatus.DELAYED) && pushedLater
            val blocksSameSourceRollback = isIncoming && prevRank >= 1 && (
                (prevRank >= 7 && nextRank < 7) ||
                    (!isDisruption && !allowedReschedule && nextRank in 0 until prevRank)
                )
            if (blocksSameSourceRollback) {
                sameSourceRegressed = observation
            } else {
                observationsBySource[sourceKey] = observation
            }
        }
    }

    (old.statusObservations.orEmpty() + listOfNotNull(oldCurrent)).forEach { acceptObservation(it, isIncoming = false) }
    val freshObservations = fresh.statusObservations.orEmpty() + listOfNotNull(currentObservation(fresh))
    freshObservations.forEach { acceptObservation(it, isIncoming = true) }

    val statusObservations = observationsBySource.values.toList()
    fun statusPriority(source: String): Int = when (source.trim().lowercase()) {
        "oag flight info" -> 50
        "variflight", "variflight mcp", "variflight api" -> 40
        "skylink" -> 35
        "aerodatabox" -> 30
        "aviationstack" -> 20
        "yandex.расписания", "yandex" -> 10
        "opensky" -> 0
        else -> 15
    }
    val recognizedObservations = statusObservations.filter { it.status != FlightStatus.UNKNOWN }
    val rawWinner = (recognizedObservations.ifEmpty { statusObservations })
        .maxWithOrNull(compareBy<FlightStatusObservation> { it.observedAt }.thenBy { statusPriority(it.source) })

    val rawRank = flightStageRank(rawWinner?.status)
    val rawIsDisruption = rawWinner?.status == FlightStatus.CANCELED || rawWinner?.status == FlightStatus.DIVERTED
    val allowedPreDepReschedule = confirmedFloor in 1..3 &&
        rawWinner?.status in setOf(FlightStatus.EXPECTED, FlightStatus.DELAYED) && pushedLater

    val oldObsAt = old.statusUpdatedAt ?: old.lastUpdated ?: 0L
    val oldArrKey = old.arrival?.airportKey()
    val freshArrKey = fresh.arrival?.airportKey()
    val arrivalAirportChanged = oldArrKey != null && freshArrKey != null && oldArrKey != freshArrKey
    val cancelRollbackBlocked = old.status == FlightStatus.CANCELED &&
        rawWinner != null && rawWinner.status != FlightStatus.CANCELED && rawWinner.status != FlightStatus.UNKNOWN &&
        (rawWinner.observedAt <= oldObsAt || !isReliableReinstatementSource(rawWinner.source))
    val divertRollbackBlocked = old.status == FlightStatus.DIVERTED &&
        rawWinner != null && rawWinner.status != FlightStatus.DIVERTED && rawWinner.status != FlightStatus.UNKNOWN &&
        !(rawWinner.observedAt > oldObsAt && (
            rawWinner.status in setOf(FlightStatus.DEPARTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING) ||
                (rawWinner.status == FlightStatus.ARRIVED && arrivalAirportChanged)
            ))

    val rawRegresses = rawWinner != null && (
        cancelRollbackBlocked || divertRollbackBlocked ||
            (confirmedFloor >= 7 && rawRank < 7) ||
            (!rawIsDisruption && !allowedPreDepReschedule && confirmedFloor >= 1 && rawRank in 0 until confirmedFloor)
        )

    fun preservedConfirmedObservation(fallback: FlightStatusObservation): FlightStatusObservation {
        if (cancelRollbackBlocked || divertRollbackBlocked) {
            if (oldCurrent != null && oldCurrent.status == old.status) return oldCurrent
            return FlightStatusObservation(
                source = old.statusSource?.takeIf(String::isNotBlank) ?: fallback.source,
                observedAt = old.statusUpdatedAt ?: fallback.observedAt,
                status = old.status ?: fallback.status,
                statusRaw = old.statusRaw,
                departureForecast = old.departure?.revisedInstant?.toEpochMilli(),
                arrivalForecast = old.arrival?.revisedInstant?.toEpochMilli(),
                reportedGate = old.departure?.displayGate,
            )
        }
        val fromPool = recognizedObservations
            .filter { flightStageRank(it.status) >= confirmedFloor }
            .maxWithOrNull(
                compareBy<FlightStatusObservation> { flightStageRank(it.status) }
                    .thenBy { it.observedAt }
                    .thenBy { statusPriority(it.source) }
            )
        if (fromPool != null) return fromPool
        if (oldCurrent != null && flightStageRank(oldCurrent.status) >= confirmedFloor) return oldCurrent
        val synthesizedStatus = when {
            confirmedFloor >= 7 -> FlightStatus.ARRIVED
            confirmedFloor == 6 -> FlightStatus.APPROACHING
            confirmedFloor == 5 -> FlightStatus.EN_ROUTE
            confirmedFloor == 4 -> FlightStatus.DEPARTED
            else -> old.status ?: fallback.status
        }
        return FlightStatusObservation(
            source = old.statusSource?.takeIf(String::isNotBlank) ?: fallback.source,
            observedAt = old.statusUpdatedAt ?: fallback.observedAt,
            status = synthesizedStatus,
            statusRaw = old.statusRaw,
            departureForecast = old.departure?.revisedInstant?.toEpochMilli(),
            arrivalForecast = old.arrival?.revisedInstant?.toEpochMilli(),
            reportedGate = old.departure?.displayGate,
        )
    }

    val winningStatus = when {
        rawWinner == null -> null
        rawRegresses -> preservedConfirmedObservation(rawWinner)
        else -> rawWinner
    }

    val incomingRegressed = freshObservations.firstOrNull { obs ->
        val r = flightStageRank(obs.status)
        val disrupt = obs.status == FlightStatus.CANCELED || obs.status == FlightStatus.DIVERTED
        val resched = confirmedFloor in 1..3 &&
            obs.status in setOf(FlightStatus.EXPECTED, FlightStatus.DELAYED) && pushedLater
        obs.status != FlightStatus.UNKNOWN && !incomingIsOlder && (
            (confirmedFloor >= 7 && r < 7) ||
                (!disrupt && !resched && confirmedFloor >= 1 && r in 0 until confirmedFloor)
            )
    }
    val regressionBlocked = rawRegresses || sameSourceRegressed != null || incomingRegressed != null
    val conflictingSource = when {
        rawRegresses -> rawWinner?.source
        sameSourceRegressed != null -> sameSourceRegressed?.source
        incomingRegressed != null -> incomingRegressed.source
        else -> null
    }
    val freshStatusWins = winningStatus != null && !rawRegresses && freshObservations.any { it == winningStatus }
    return StatusDecision(statusObservations, winningStatus, freshStatusWins, regressionBlocked, conflictingSource)
}
