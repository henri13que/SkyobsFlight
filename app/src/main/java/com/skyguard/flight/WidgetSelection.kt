package com.skyguard.flight

internal data class TransferItem(val tripId: String, val inbound: TripLegView, val outbound: TripLegView, val info: TripConnection)

internal fun closestTransfer(trips: List<PassengerTrip>, flights: List<TrackedFlight>, now: Long): TransferItem? =
    trips.asSequence().filter { it.archivedAt == null }.flatMap { trip ->
        trip.resolveLegs(flights).zipWithNext { a, b ->
            TransferItem(trip.id, a, b, tripConnection(a, b, trip.connectionBufferMinutes, now))
        }.asSequence()
    }.filter {
        val c = it.info
        c.remainingMinutes != null && (c.plannedMinutes ?: c.minutes ?: Long.MAX_VALUE) < 1440
    }.minByOrNull { it.info.departure!!.at }

internal fun widgetCountdown(flight: TrackedFlight, now: Long): Int? {
    if (flight.status?.isFinal == true || flight.hasLandedAtDestination(now) || flight.archivedByEstimate == true) return null
    val endpoint = if (flight.hasDeparted(now)) flight.arrival else flight.departure
    val delta = (endpoint?.expectedInstant?.toEpochMilli() ?: return null) - now
    return if (delta > 0) ((delta + 59999) / 60000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else null
}

internal fun automaticTransfers(flights: List<TrackedFlight>, now: Long, archive: List<TrackedFlight> = emptyList()): List<TransferItem> {
    val active = flights.mapTo(hashSetOf()) { it.id }
    val recent = archive.filter {
        val arrived = it.arrival?.tripMoment()?.at?.toEpochMilli()
        arrived != null && now - arrived in 0L until 86_400_000L &&
            (it.archivedByEstimate == true || it.hasLandedAtDestination(now))
    }
    return (flights + recent).distinctBy { it.id }.filter { it.departure?.tripMoment() != null && !it.isTripLegDisrupted }
        .sortedBy { it.departure?.tripMoment()?.at }
        .map { TripLegView(TripFlightRef.fromFlight(it),it,emptyList()) }
        .zipWithNext().mapNotNull { (a,b) ->
            val fa = a.flight
            val fb = b.flight
            val aFrom = fa?.departure?.airportKey()
            val aTo = fa?.arrival?.airportKey()
            val bFrom = fb?.departure?.airportKey()
            val bTo = fb?.arrival?.airportKey()
            // Do not auto-chain identical repeated routes (e.g. OSL->FCO on consecutive days)
            if (!aFrom.isNullOrBlank() && !aTo.isNullOrBlank() && aFrom != aTo && aFrom == bFrom && aTo == bTo) return@mapNotNull null
            // Airport change is only a connection when both airports are in the same metro area (<= 150 km)
            if (!aTo.isNullOrBlank() && !bFrom.isNullOrBlank() && aTo != bFrom) {
                val lat1 = fa?.arrival?.lat; val lon1 = fa?.arrival?.lon
                val lat2 = fb?.departure?.lat; val lon2 = fb?.departure?.lon
                if (lat1 != null && lon1 != null && lat2 != null && lon2 != null &&
                    transferAirportsDistanceKm(lat1, lon1, lat2, lon2) > 150.0
                ) return@mapNotNull null
            }
            val c = tripConnection(a,b,null,now)
            if (b.reference.id !in active || c.remainingMinutes == null) return@mapNotNull null
            val minutes = c.minutes ?: return@mapNotNull null
            val overlap = minutes < 0 && c.plannedMinutes?.let { it in 0L..1439L } == true
            if (minutes !in 0L..1439L && !overlap) null else TransferItem("",a,b,c)
        }
}

private fun transferAirportsDistanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val s1 = Math.sin(dLat / 2)
    val s2 = Math.sin(dLon / 2)
    val h = s1 * s1 + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * s2 * s2
    return 2.0 * 6371.0 * Math.asin(Math.sqrt(h.coerceIn(0.0, 1.0)))
}

internal fun automaticAlerts(flights: List<TrackedFlight>, now: Long, archive: List<TrackedFlight> = emptyList()) =
    automaticTransfers(flights,now,archive).mapNotNull { pair ->
        val left = listOfNotNull(pair.info.remainingMinutes,pair.info.gateMinutes).minOrNull()
        val risky = left != null && (left <= 0 || pair.info.belowMct)
        if (!risky) null else ConnectionAlert(pair.inbound.flight!!,pair.outbound.flight!!,left)
    }
