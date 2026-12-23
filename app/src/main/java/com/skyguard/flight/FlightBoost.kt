package com.skyguard.flight

import java.util.concurrent.TimeUnit

internal data class FlightDataGaps(
    val needsStatus: Boolean,
    val needsGate: Boolean,
    val needsAircraft: Boolean,
    val needsLive: Boolean,
) {
    val needsScheduleOrStatus: Boolean get() = needsStatus || needsGate || needsAircraft
    val any: Boolean get() = needsScheduleOrStatus || needsLive
}

internal fun flightDataGaps(flight: TrackedFlight, now: Long): FlightDataGaps {
    if (flight.status == FlightStatus.CANCELED || flight.hasLandedAtDestination(now)) {
        return FlightDataGaps(
            needsStatus = false,
            needsGate = false,
            needsAircraft = false,
            needsLive = false,
        )
    }
    val statusFresh = flight.hasRecognizedStatus &&
        flight.statusIssue == null &&
        flight.statusUpdatedAt?.let { now - it in 0..TimeUnit.MINUTES.toMillis(5) } == true
    val depStarted = flight.hasDeparted(now)
    val needsGate = !depStarted && flight.departure?.displayGate.isNullOrBlank()
    val needsAircraft = flight.aircraftReg.isNullOrBlank()
    val liveFresh = flight.live?.let { now - it.fetchedAt in 0..TimeUnit.MINUTES.toMillis(2) } == true
    return FlightDataGaps(
        needsStatus = !statusFresh,
        needsGate = needsGate,
        needsAircraft = needsAircraft,
        needsLive = !liveFresh,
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
            "$src → обновлено: ${fieldsFilled.joinToString(", ")}"
        } else {
            "$src → новых полей не получено"
        }
    }
}

internal fun diffBoostFields(before: TrackedFlight, after: TrackedFlight): List<String> = buildList {
    if (after.status != before.status && after.status != null && after.status != FlightStatus.UNKNOWN) add("статус")
    if (before.departure?.displayGate.isNullOrBlank() && !after.departure?.displayGate.isNullOrBlank()) add("выход")
    if (before.departure?.displayTerminal.isNullOrBlank() && !after.departure?.displayTerminal.isNullOrBlank()) add("терминал")
    if (before.aircraftReg.isNullOrBlank() && !after.aircraftReg.isNullOrBlank()) add("борт")
    if (before.arrival?.baggageBelt.isNullOrBlank() && !after.arrival?.baggageBelt.isNullOrBlank()) add("лента багажа")
    if ((after.live?.fetchedAt ?: 0L) > (before.live?.fetchedAt ?: 0L)) add("позиция")
}
