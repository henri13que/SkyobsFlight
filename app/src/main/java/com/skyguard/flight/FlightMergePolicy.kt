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
)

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
    val observationsBySource = linkedMapOf<String, FlightStatusObservation>()
    (old.statusObservations.orEmpty() + listOfNotNull(currentObservation(old)) +
        fresh.statusObservations.orEmpty() + listOfNotNull(currentObservation(fresh))).forEach { observation ->
        val sourceKey = observation.source.trim().lowercase()
        val previousObservation = observationsBySource[sourceKey]
        val known = observation.status != FlightStatus.UNKNOWN
        val previousKnown = previousObservation != null && previousObservation.status != FlightStatus.UNKNOWN
        if (previousObservation == null || (known && !previousKnown) ||
            (known == previousKnown && observation.observedAt >= previousObservation.observedAt)) {
            observationsBySource[sourceKey] = observation
        }
    }
    val statusObservations = observationsBySource.values.toList()
    fun statusPriority(source: String): Int = when (source.trim().lowercase()) {
        "oag flight info" -> 50
        "variflight", "variflight mcp", "variflight api" -> 40
        "aerodatabox" -> 30
        "aviationstack" -> 20
        "yandex.расписания", "yandex" -> 10
        "opensky" -> 0
        else -> 15
    }
    val recognizedObservations = statusObservations.filter { it.status != FlightStatus.UNKNOWN }
    val rawWinner = (recognizedObservations.ifEmpty { statusObservations })
        .maxWithOrNull(compareBy<FlightStatusObservation> { it.observedAt }.thenBy { statusPriority(it.source) })

    // Guard against lifecycle regression caused by an incomplete/lagging secondary provider
    // (e.g. schedule-only EXPECTED arriving 2 minutes after OAG confirmed BOARDING, EN_ROUTE, or ARRIVED).
    // Never let an older incoming snapshot override a newer saved status.
    val incomingIsOlder = fresh.isOlderSnapshotThan(old)
    val hasConfirmedArrival = old.arrival?.actualInstant != null ||
        (!incomingIsOlder && fresh.arrival?.actualInstant != null) ||
        old.status == FlightStatus.ARRIVED
    val hasConfirmedDeparture = hasConfirmedArrival ||
        old.departure?.actualInstant != null ||
        (!incomingIsOlder && fresh.departure?.actualInstant != null) ||
        old.status in setOf(FlightStatus.DEPARTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING)
    val isDisruption = rawWinner?.status == FlightStatus.CANCELED || rawWinner?.status == FlightStatus.DIVERTED
    val preDepartureStatuses = setOf(FlightStatus.EXPECTED, FlightStatus.CHECK_IN, FlightStatus.BOARDING, FlightStatus.GATE_CLOSED, FlightStatus.DELAYED)
    val airborneStatuses = setOf(FlightStatus.DEPARTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING)
    val winningStatus = when {
        rawWinner == null || isDisruption -> rawWinner
        hasConfirmedArrival && rawWinner.status != FlightStatus.ARRIVED ->
            recognizedObservations.filter { it.status == FlightStatus.ARRIVED }
                .maxWithOrNull(compareBy<FlightStatusObservation> { it.observedAt }.thenBy { statusPriority(it.source) })
                ?: rawWinner
        hasConfirmedDeparture && rawWinner.status in preDepartureStatuses ->
            recognizedObservations.filter { it.status in airborneStatuses || it.status == FlightStatus.ARRIVED }
                .maxWithOrNull(compareBy<FlightStatusObservation> { it.observedAt }.thenBy { statusPriority(it.source) })
                ?: rawWinner
        rawWinner.status == FlightStatus.EXPECTED && old.status in setOf(FlightStatus.BOARDING, FlightStatus.GATE_CLOSED) -> {
            val oldDep = old.departure?.expectedInstant?.toEpochMilli()
            val newDep = fresh.departure?.expectedInstant?.toEpochMilli()
            val pushedLater = oldDep != null && newDep != null && newDep - oldDep >= 20 * 60_000L
            if (pushedLater) rawWinner
            else recognizedObservations.filter { it.status in setOf(FlightStatus.BOARDING, FlightStatus.GATE_CLOSED) }
                .maxWithOrNull(compareBy<FlightStatusObservation> { it.observedAt }.thenBy { statusPriority(it.source) })
                ?: rawWinner
        }
        else -> rawWinner
    }
    val freshObservations = fresh.statusObservations.orEmpty() + listOfNotNull(currentObservation(fresh))
    val freshStatusWins = winningStatus != null && freshObservations.any { it == winningStatus }
    return StatusDecision(statusObservations, winningStatus, freshStatusWins)
}
