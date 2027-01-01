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

    val hasConfirmedArrival = old.arrival?.actualInstant != null ||
        old.touchdownUtc != null || old.atGateUtc != null ||
        (!incomingIsOlder && (fresh.arrival?.actualInstant != null || fresh.touchdownUtc != null || fresh.atGateUtc != null)) ||
        old.status == FlightStatus.ARRIVED
    val hasConfirmedAirborneRadar = old.live?.let {
        !it.receiverArea && it.onGround == false && (it.altitudeM ?: 0) >= 150
    } == true
    val hasConfirmedDeparture = hasConfirmedArrival ||
        old.departure?.actualInstant != null || old.takeoffUtc != null ||
        (!incomingIsOlder && (fresh.departure?.actualInstant != null || fresh.takeoffUtc != null)) ||
        flightStageRank(old.status) >= 4
    val confirmedFloor = maxOf(
        if (hasConfirmedArrival) 7 else -1,
        if (hasConfirmedAirborneRadar) 5 else -1,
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

    val rawRegresses = rawWinner != null && (
        (confirmedFloor >= 7 && rawRank < 7) ||
            (!rawIsDisruption && !allowedPreDepReschedule && confirmedFloor >= 1 && rawRank in 0 until confirmedFloor)
        )

    fun preservedConfirmedObservation(fallback: FlightStatusObservation): FlightStatusObservation {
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
