package com.skyguard.flight

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal fun AdbFidsItemDto.boardInstant(zone: String?): Instant? =
    movement?.scheduledTime?.let { airportInstant(it.local, it.utc, zone) }

// The board is sorted by scheduled time. Don't anchor to the end of a partial morning page.
internal fun initialBoardIndex(
    rows: List<AdbFidsItemDto>, day: String, zone: String?, now: Instant, loading: Boolean,
): Int? {
    if (rows.isEmpty()) return null
    val airportZone = zone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        ?: rows.firstNotNullOfOrNull { parseApiTime(it.movement?.scheduledTime?.local)?.offset }
        ?: return 0
    if (now.atZone(airportZone).toLocalDate().toString() != day) return 0
    val minute = now.truncatedTo(ChronoUnit.MINUTES)
    var lastTimed = 0
    rows.forEachIndexed { index, row ->
        val instant = row.boardInstant(zone) ?: return@forEachIndexed
        if (instant >= minute) return index
        lastTimed = index
    }
    return if (loading) null else lastTimed
}

internal fun AdbFidsItemDto.isTrackedOnBoard(
    flights: List<TrackedFlight>, airport: String, departure: Boolean, zone: String?,
): Boolean {
    val number = this.number ?: return false
    val time = boardInstant(zone) ?: return false
    val other = movement?.airport?.iata ?: return false
    return flights.any { flight ->
        val here = if (departure) flight.departure else flight.arrival
        val there = if (departure) flight.arrival else flight.departure
        flight.matchesFlightNumber(number) && here?.iata == airport && there?.iata == other &&
            here.scheduledInstant == time
    }
}

internal fun DashboardUiState.afterBoardAdd(
    updated: List<TrackedFlight>, key: String, message: String,
): DashboardUiState = copy(
    flights = updated,
    fids = if (fids.airport != null) fids.copy(addedKeys = fids.addedKeys + key) else fids,
    snackbar = message,
)
