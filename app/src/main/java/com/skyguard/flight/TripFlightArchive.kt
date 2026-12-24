package com.skyguard.flight

import java.util.concurrent.TimeUnit

internal enum class FlightArchiveReason { CONFIRMED, ESTIMATED }

internal fun flightArchiveCandidates(
    flights: List<TrackedFlight>,
    now: Long,
): Map<String, FlightArchiveReason> = buildMap {
    for (flight in flights) {
        if (flight.isDemo) continue
        val reason = flight.archiveReason(now) ?: continue
        put(flight.id, reason)
    }
}

private fun TrackedFlight.archiveReason(now: Long): FlightArchiveReason? {
    if (status == FlightStatus.CANCELED) return FlightArchiveReason.CONFIRMED
    if (hasLandedAtDestination(now) && (arrival?.actualInstant != null || statusUpdatedAt != null || lastUpdated != null)) {
        return FlightArchiveReason.CONFIRMED.takeIf { shouldArchiveAfterLanding(now) }
    }
    val scheduled = arrival?.scheduledInstant?.toEpochMilli() ?: return null
    if (now - scheduled < TimeUnit.HOURS.toMillis(3) || hasFreshOngoingEvidence(now)) return null
    return FlightArchiveReason.ESTIMATED
}

private fun TrackedFlight.hasFreshOngoingEvidence(now: Long): Boolean {
    if (listOfNotNull(live, lastOpenSky).any { it.onGround == false && now - it.fetchedAt in 0..600_000L }) return true
    val departureAt = departure?.actualInstant?.toEpochMilli()
    val pollInterval = FlightPolling.intervalMillis(this, now)
    if (departureAt != null && pollInterval != null && now - departureAt in 0 until pollInterval) return true
    if (statusUpdatedAt?.let { it <= now } != true || isSavedStatus(now)) return false
    return when (status) {
        FlightStatus.CHECK_IN, FlightStatus.BOARDING, FlightStatus.GATE_CLOSED, FlightStatus.DELAYED,
        FlightStatus.DEPARTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING, FlightStatus.INCIDENT -> true
        else -> false
    }
}

internal val archiveChronology = compareByDescending<TrackedFlight> {
    it.arrival?.actualInstant ?: it.arrival?.scheduledInstant ?: it.departure?.bestInstant
}.thenByDescending { it.date }.thenBy { it.flightNumber }
