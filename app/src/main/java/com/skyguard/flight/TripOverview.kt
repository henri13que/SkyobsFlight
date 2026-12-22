package com.skyguard.flight

import java.time.Duration

internal data class TripOverview(val totalMinutes: Int?, val untilDeparture: Int?)

internal fun tripOverview(legs: List<TripLegView>, now: Long): TripOverview {
    val first = legs.firstOrNull() ?: return TripOverview(null, null)
    val flight = first.flight
    val start = flight?.departure?.bestInstant ?: first.scheduledStart ?: return TripOverview(null, null)
    val end = legs.last().flight?.arrival?.bestInstant
    val interrupted = legs.any { it.flight?.status == FlightStatus.CANCELED || it.flight?.status == FlightStatus.DIVERTED }
    val total = end?.let { Duration.between(start, it).toMinutes() }
        ?.takeIf { !interrupted && it in 1L..Int.MAX_VALUE.toLong() }?.toInt()
    val delta = start.toEpochMilli() - now
    val countdown = if (delta > 0 && flight?.hasDeparted(now) != true && flight?.status?.isFinal != true &&
        flight?.archivedByEstimate != true && flight?.hasLandedAtDestination(now) != true)
        (1L + (delta - 1L) / 60_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else null
    return TripOverview(total, countdown)
}
