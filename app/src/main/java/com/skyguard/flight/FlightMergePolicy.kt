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
        "variflight" -> 40
        "aerodatabox" -> 30
        "aviationstack" -> 20
        "yandex.расписания", "yandex" -> 10
        "opensky" -> 0
        else -> 15
    }
    val recognizedObservations = statusObservations.filter { it.status != FlightStatus.UNKNOWN }
    val winningStatus = (recognizedObservations.ifEmpty { statusObservations })
        .maxWithOrNull(compareBy<FlightStatusObservation> { it.observedAt }.thenBy { statusPriority(it.source) })
    val freshObservations = fresh.statusObservations.orEmpty() + listOfNotNull(currentObservation(fresh))
    val freshStatusWins = winningStatus != null && freshObservations.any { it == winningStatus }
    return StatusDecision(statusObservations, winningStatus, freshStatusWins)
}
