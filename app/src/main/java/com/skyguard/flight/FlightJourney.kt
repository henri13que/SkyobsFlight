package com.skyguard.flight

import kotlin.math.roundToInt

internal data class JourneyRemaining(val minutes: Int?, val km: Int?, val estimated: Boolean)

internal fun TrackedFlight.journeyRemaining(now: Long): JourneyRemaining? {
    if (!hasDeparted(now) || status?.isFinal == true || hasLandedAtDestination(now) || archivedByEstimate == true) return null
    val eta = arrival?.expectedInstant?.toEpochMilli()?.takeIf { it > now }
    val minutes = eta?.let { ((it - now + 59_999L) / 60_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }
    val point = currentPosition(now)
    val lat = arrival?.effectiveLat
    val lon = arrival?.effectiveLon
    if (lat != null && lon != null && point != null)
        return JourneyRemaining(minutes, haversineKm(point.lat, point.lon, lat, lon), false)
    val start = departure?.bestInstant?.toEpochMilli()
    val estimate = if (eta != null && start != null && start <= now && eta > start)
        distanceKm?.let { (it * ((eta - now).toDouble() / (eta - start))).roundToInt() } else null
    return JourneyRemaining(minutes, estimate, true)
}
