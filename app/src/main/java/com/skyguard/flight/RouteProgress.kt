package com.skyguard.flight

internal fun TrackedFlight.validObservation(point: LiveTelemetry, now: Long): Boolean {
    if (point.fetchedAt !in 0L..now || point.lat !in -90.0..90.0 || point.lon !in -180.0..180.0) return false
    val details = point.openSky ?: return true
    val expected = effectiveModeS ?: skyAttempt?.address.openSkyHex()
    return expected == null || expected == details.icao24.openSkyHex()
}

internal fun TrackedFlight.lastMatchedSignal(now: Long): LiveTelemetry? =
    listOfNotNull(live, lastOpenSky).filter { validObservation(it, now) }.maxByOrNull { it.fetchedAt }

internal const val SKY_DISPLAY_FRESHNESS_MS = 3_600_000L

internal fun TrackedFlight.routeObservation(now: Long): LiveTelemetry? {
    if (status?.isFinal == true || hasLandedAtDestination(now) || archivedByEstimate == true) return null
    return listOfNotNull(live, lastOpenSky).filter { point ->
        validObservation(point, now) && now - point.fetchedAt <= SKY_DISPLAY_FRESHNESS_MS
    }.maxByOrNull { it.fetchedAt }
}

// Display-only. Keeps the aircraft visible on the map with up to 1 hour latency.
internal fun TrackedFlight.mapAircraft(now: Long) =
    routeObservation(now)?.takeIf { now - it.fetchedAt <= SKY_DISPLAY_FRESHNESS_MS }

internal fun TrackedFlight.routeProgress(now: Long): Float? {
    if (journeyRemaining(now)?.estimated != true) return null
    val start = departure?.bestInstant?.toEpochMilli() ?: return null
    val end = arrival?.expectedInstant?.toEpochMilli() ?: return null
    if (now !in start until end) return null
    return ((now - start).toDouble() / (end - start)).toFloat().coerceAtMost(0.999f)
}

internal fun TrackedFlight.transitionWindow(now: Long): Boolean {
    if (status?.isFinal == true || archivedByEstimate == true || hasLandedAtDestination(now)) return false
    val event = if (hasDeparted(now)) arrival else departure
    if (event?.actualInstant != null) return false
    val expected = event?.expectedInstant?.toEpochMilli() ?: return false
    return now - expected in 0L until 300_000L
}

internal fun TrackedFlight.currentPosition(now: Long) =
    routeObservation(now)?.takeIf { now - it.fetchedAt <= SKY_DISPLAY_FRESHNESS_MS }

internal class SignalTrail {
    private val samples = ArrayDeque<LiveTelemetry>()
    private var identity: List<String?>? = null
    fun update(flight: TrackedFlight, now: Long): List<LiveTelemetry> {
        val point = flight.currentPosition(now)
        val next = listOf(flight.id, flight.aircraftReg, flight.aircraftModeS, point?.source)
        if (identity != next || point == null || samples.lastOrNull()?.let {
            point.fetchedAt - it.fetchedAt !in 0..720_000L ||
                haversineKm(it.lat, it.lon, point.lat, point.lon) > 5 + (point.fetchedAt-it.fetchedAt)*0.0004
        } == true) samples.clear()
        identity = next
        if (point != null && point.fetchedAt != samples.lastOrNull()?.fetchedAt) samples.addLast(point)
        if (samples.size > 48) samples.removeFirst()
        return samples.toList()
    }
}
