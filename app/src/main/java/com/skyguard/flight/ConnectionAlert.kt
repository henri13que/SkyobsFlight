package com.skyguard.flight

internal data class ConnectionAlert(val inbound: TrackedFlight, val outbound: TrackedFlight, val minutes: Long) {
    val key get() = inbound.id to outbound.id
}

internal fun connectionAlerts(trips: List<PassengerTrip>, flights: List<TrackedFlight>, now: Long): List<ConnectionAlert> =
    trips.filter { it.archivedAt == null }.flatMap { trip ->
        trip.resolveLegs(flights).zipWithNext().mapNotNull { (a, b) ->
            val first = a.flight ?: return@mapNotNull null
            val next = b.flight ?: return@mapNotNull null
            val connection = tripConnection(a, b, trip.connectionBufferMinutes, now)
            val available = listOfNotNull(connection.gateMinutes, connection.remainingMinutes).minOrNull()
                ?: return@mapNotNull null
            if (!connection.belowBuffer && available > 0) return@mapNotNull null
            ConnectionAlert(first, next, available)
        }
    }.distinctBy { it.key }
