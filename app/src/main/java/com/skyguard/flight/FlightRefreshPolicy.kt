package com.skyguard.flight

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

internal enum class ProviderQuota { UNKNOWN, HIGH, NORMAL, LOW, EXHAUSTED }

internal data class ProviderQuotaObservation(val limit: Long, val remaining: Long, val observedAt: Long) {
    fun level(now: Long): ProviderQuota = when {
        now - observedAt !in 0 until TimeUnit.HOURS.toMillis(6) -> ProviderQuota.UNKNOWN
        remaining == 0L -> ProviderQuota.EXHAUSTED
        remaining <= maxOf(3L, limit / 10) -> ProviderQuota.LOW
        remaining >= maxOf(20L, limit / 5) -> ProviderQuota.HIGH
        else -> ProviderQuota.NORMAL
    }

    companion object {
        fun fromHeaders(limit: String?, remaining: String?, now: Long): ProviderQuotaObservation? {
            val parsedLimit = limit?.trim()?.toLongOrNull()?.takeIf { it > 0 } ?: return null
            val parsedRemaining = remaining?.trim()?.toLongOrNull()?.takeIf { it in 0..parsedLimit } ?: return null
            return ProviderQuotaObservation(parsedLimit, parsedRemaining, now)
        }
    }
}

private val oneHour = TimeUnit.HOURS.toMillis(1)
private val fiveHours = TimeUnit.HOURS.toMillis(5)

internal fun TrackedFlight.statusIsUrgent(now: Long): Boolean {
    if (status?.isFinal == true || hasLandedAtDestination(now)) return false
    val milestone = nextStatusMilestone(now)
    return if (hasDeparted(now)) {
        milestone?.let { it - now >= -oneHour }
            ?: (statusUpdatedAt?.let { now - it in 0..oneHour } == true)
    } else milestone?.let { it - now in -oneHour..fiveHours } == true
}

internal fun ProviderQuota.allowsAutomaticStatus(flight: TrackedFlight, now: Long): Boolean = when (this) {
    ProviderQuota.EXHAUSTED -> false
    ProviderQuota.LOW -> flight.statusIsUrgent(now)
    else -> true
}

internal fun statusRefreshOrder(flights: List<TrackedFlight>, now: Long): List<TrackedFlight> =
    flights.sortedWith(compareBy<TrackedFlight> { flight ->
        val time = flight.nextStatusMilestone(now)
        when {
            flight.statusIsUrgent(now) && time != null && time - now in -oneHour..oneHour -> 0
            flight.statusIsUrgent(now) -> 1
            time != null -> 2
            else -> 3
        }
    }.thenBy { it.nextStatusMilestone(now) })

private fun TrackedFlight.nextStatusMilestone(now: Long): Long? =
    (if (hasDeparted(now)) arrival else departure)?.expectedInstant?.toEpochMilli()

internal fun ProviderQuota.enhancedPollingInterval(flight: TrackedFlight, now: Long): Long? {
    if (this != ProviderQuota.HIGH || flight.hasDeparted(now) || !flight.hasCompleteLeg ||
        flight.status?.isFinal == true || flight.hasLandedAtDestination(now)
    ) return null
    val departureIn = flight.departure?.expectedInstant?.toEpochMilli()?.minus(now) ?: return null
    return TimeUnit.MINUTES.toMillis(15).takeIf { departureIn in (oneHour + 1)..fiveHours }
}

internal fun TrackedFlight.isCurrentDepartureDay(now: Long): Boolean {
    val zone = departure?.effectiveTimeZoneId?.let(ZoneId::of) ?: ZoneOffset.UTC
    val localDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return date == localDay.toString() || (hasDeparted(now) && date == localDay.minusDays(1).toString())
}

internal val TrackedFlight.hasRecognizedStatus: Boolean
    get() = status != null && status != FlightStatus.UNKNOWN && statusUpdatedAt != null

internal fun TrackedFlight.preserveUnknownStatusAsMissing(): TrackedFlight =
    if (hasRecognizedStatus) this else copy(status = null, statusRaw = null, statusSource = null, statusUpdatedAt = null)

internal fun TrackedFlight.supplementMissingStatus(fallback: TrackedFlight): TrackedFlight {
    if (hasRecognizedStatus || !fallback.hasRecognizedStatus || legKey != fallback.legKey) return this
    val primaryDeparture = departure?.scheduledInstant
    val fallbackDeparture = fallback.departure?.scheduledInstant
    if (primaryDeparture != null && fallbackDeparture != null &&
        java.time.Duration.between(primaryDeparture, fallbackDeparture).abs() > java.time.Duration.ofMinutes(5)
    ) return this

    fun supplement(point: FlightEndpoint?, other: FlightEndpoint?): FlightEndpoint? {
        if (point == null || other == null) return point ?: other
        val gate = if (point.displayGate == null && other.displayGate != null) other else point
        val terminal = if (knownTerminal(point.terminal) == null && knownTerminal(other.terminal) != null) other else point
        return point.mergeMissingFrom(other).copy(
            gate = gate.displayGate,
            gateEvidence = gate.gateEvidence,
            terminal = knownTerminal(terminal.terminal),
            terminalEvidence = terminal.terminalEvidence,
        )
    }

    return copy(
        status = fallback.status,
        statusRaw = fallback.statusRaw,
        statusSource = fallback.statusSource,
        statusUpdatedAt = fallback.statusUpdatedAt,
        departure = supplement(departure, fallback.departure),
        arrival = supplement(arrival, fallback.arrival),
    )
}

/** Limit only automatic status lookups. Manual checks and free position reports stay independent. */
internal fun aeroStatusDue(flight: TrackedFlight, now: Long, attempted: Long): Boolean {
    val left = flight.nextStatusMilestone(now)?.minus(now)
    val interval = when {
        flight.needsArrivalDetails(now) -> 15L
        left == null -> 60L
        !flight.hasDeparted(now) && left > 24 * oneHour -> 360L
        left in -oneHour..(if (flight.hasDeparted(now)) 45L else 120L) * 60_000L -> 15L
        else -> 60L
    }
    val last = maxOf(attempted, flight.statusUpdatedAt ?: 0L)
    return last == 0L || now < last || now - last >= interval * 60_000L
}
