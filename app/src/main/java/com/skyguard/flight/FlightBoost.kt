package com.skyguard.flight

import java.util.concurrent.TimeUnit

internal data class FlightDataGaps(
    val needsStatus: Boolean,
    val needsGate: Boolean,
    val needsAircraft: Boolean,
    val needsLive: Boolean,
    val needsBaggage: Boolean = false,
) {
    val needsScheduleOrStatus: Boolean get() = needsStatus || needsGate || needsAircraft || needsBaggage
    val any: Boolean get() = needsScheduleOrStatus || needsLive
}

internal fun flightDataGaps(flight: TrackedFlight, now: Long): FlightDataGaps {
    if (flight.status == FlightStatus.CANCELED) {
        return FlightDataGaps(
            needsStatus = false,
            needsGate = false,
            needsAircraft = false,
            needsLive = false,
            needsBaggage = false,
        )
    }
    if (flight.hasLandedAtDestination(now)) {
        val anchor = flight.landingAnchor(now) ?: flight.arrival?.actualInstant?.toEpochMilli()
        val needsBaggage = flight.arrival?.baggageBelt.isNullOrBlank() &&
            anchor != null && now - anchor in 0..TimeUnit.MINUTES.toMillis(35)
        return FlightDataGaps(
            needsStatus = false,
            needsGate = false,
            needsAircraft = false,
            needsLive = false,
            needsBaggage = needsBaggage,
        )
    }
    val depMs = flight.departure?.expectedInstant?.toEpochMilli()
    val distant = depMs != null && depMs - now > TimeUnit.HOURS.toMillis(48)
    val statusFreshMs = if (distant) TimeUnit.HOURS.toMillis(6) else TimeUnit.MINUTES.toMillis(5)
    val statusFresh = flight.hasRecognizedStatus &&
        flight.statusIssue == null &&
        flight.statusUpdatedAt?.let { now - it in 0..statusFreshMs } == true
    val depStarted = flight.hasDeparted(now)
    val inGateWindow = !depStarted && (depMs == null || depMs - now <= TimeUnit.HOURS.toMillis(4))
    val inAircraftWindow = depStarted || depMs == null || depMs - now <= TimeUnit.HOURS.toMillis(24)
    val inLiveWindow = depStarted || depMs == null || depMs - now <= TimeUnit.HOURS.toMillis(2)
    val needsGate = inGateWindow && flight.departure?.displayGate.isNullOrBlank()
    val needsAircraft = inAircraftWindow && flight.aircraftReg.isNullOrBlank() && flight.effectiveModeS.isNullOrBlank()
    val liveFresh = flight.live?.let { now - it.fetchedAt in 0..TimeUnit.MINUTES.toMillis(2) } == true
    return FlightDataGaps(
        needsStatus = !statusFresh,
        needsGate = needsGate,
        needsAircraft = needsAircraft,
        needsLive = inLiveWindow && !liveFresh,
        needsBaggage = false,
    )
}

internal data class BoostReport(
    val sourcesUsed: List<String>,
    val fieldsFilled: List<String>,
    val skippedReason: String? = null,
) {
    fun summary(): String {
        if (skippedReason != null && sourcesUsed.isEmpty()) return skippedReason
        val src = sourcesUsed.joinToString(" + ").ifBlank { "—" }
        return if (fieldsFilled.isNotEmpty()) {
            "$src → " + tr("обновлено", "updated") + ": " + fieldsFilled.joinToString(", ")
        } else {
            tr("%1\$s → новых полей не получено", "%1\$s → no new fields").format(java.util.Locale.ROOT, src)
        }
    }
}

internal fun diffBoostFields(before: TrackedFlight, after: TrackedFlight): List<String> = buildList {
    if (after.status != before.status && after.status != null && after.status != FlightStatus.UNKNOWN) add(tr("статус", "status"))
    if (before.departure?.displayGate.isNullOrBlank() && !after.departure?.displayGate.isNullOrBlank()) add(tr("выход", "gate"))
    if (before.departure?.displayTerminal.isNullOrBlank() && !after.departure?.displayTerminal.isNullOrBlank()) add(tr("терминал", "terminal"))
    if (before.aircraftReg.isNullOrBlank() && !after.aircraftReg.isNullOrBlank()) add(tr("борт", "aircraft"))
    if (before.arrival?.baggageBelt.isNullOrBlank() && !after.arrival?.baggageBelt.isNullOrBlank()) add(tr("лента багажа", "baggage belt"))
    if ((after.live?.fetchedAt ?: 0L) > (before.live?.fetchedAt ?: 0L)) add(tr("позиция", "position"))
}
