package com.skyguard.flight

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

internal fun TrackedFlight.showCheckIn(now: Long) =
    archivedByEstimate != true && !hasLandedAtDestination(now) &&
        departure?.actualInstant?.toEpochMilli()?.let { it <= now } != true &&
        status !in setOf(FlightStatus.DEPARTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING,
            FlightStatus.CANCELED, FlightStatus.DIVERTED)

internal data class ArchiveTotals(val count: Int, val km: Long, val routes: Int, val minutes: Long, val timed: Int)

internal fun archiveTotals(flights: List<TrackedFlight>, now: Long): ArchiveTotals {
    val confirmed = flights.filter { it.archivedByEstimate != true && it.hasLandedAtDestination(now) }.distinctBy { it.id }
    val distances = confirmed.mapNotNull { it.distanceKm }
    val durations = confirmed.mapNotNull { it.actualFlightMinutes?.takeIf { minutes -> minutes in 1..1440 } }
    return ArchiveTotals(confirmed.size, distances.sumOf { it.toLong() }, distances.size,
        durations.sumOf { it.toLong() }, durations.size)
}

@Composable
internal fun ArchiveSummary(flights: List<TrackedFlight>) {
    val totals = remember(flights) { archiveTotals(flights, System.currentTimeMillis()) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        TextButton(onClick = { expanded = !expanded }, shape = MaterialTheme.shapes.small) {
            Text(tr("Подтверждено прибытий · ", "Confirmed arrivals · ") + totals.count + if (expanded) "  ▴" else "  ▾")
        }
        if (expanded) {
            if (totals.routes > 0) Text(tr("Между аэропортами · ", "Between airports · ") + totals.km + tr(" км (", " km (") + totals.routes + "/" + totals.count + ")")
            if (totals.timed > 0) Text(tr("По фактическому времени · ", "By actual time · ") + totals.minutes / 60 + tr(" ч ", " h ") +
                totals.minutes % 60 + tr(" мин (", " min (") + totals.timed + "/" + totals.count + ")")
            Text(tr("Учтены отслеживаемые рейсы с подтверждённым прибытием в пункт назначения. В скобках — сколько из них содержат нужные данные.", "Counts tracked flights with a confirmed arrival at the destination. The number in brackets shows how many of them have the data needed."),
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
