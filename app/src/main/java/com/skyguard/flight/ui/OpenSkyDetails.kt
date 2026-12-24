package com.skyguard.flight.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import com.skyguard.flight.*
import com.skyguard.flight.R
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val utc = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC)
private fun clock(seconds: Long?) = seconds?.takeIf { it in 1L..253402300799L }?.let { utc.format(Instant.ofEpochSecond(it)) }

@Composable
private fun Detail(label: Int, value: String?) {
    if (!value.isNullOrBlank()) Column {
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun OpenSkyReadings(live: LiveTelemetry) {
    val info = live.openSky ?: return
    KeyValueRow("ICAO24", info.icao24?.uppercase())
    KeyValueRow(stringResource(R.string.ui_callsign), info.callsign)
    live.onGround?.let { Text(stringResource(if (it) R.string.ui_on_ground else R.string.os_airborne)) }
    info.verticalRate?.let { KeyValueRow(stringResource(R.string.os_vertical), stringResource(R.string.os_rate, it)) }
    info.positionSource?.let {
        KeyValueRow(stringResource(R.string.os_signal), listOf("ADS-B", "ASTERIX", "MLAT", "FLARM").getOrNull(it) ?: it.toString())
    }
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }, shape = MaterialTheme.shapes.small) {
        Text(stringResource(if (expanded) R.string.os_less else R.string.os_more))
    }
    if (expanded) {
        Detail(R.string.os_country, info.originCountry)
        info.category?.let {
            Detail(R.string.os_category, stringArrayResource(R.array.os_categories).getOrNull(it)?.let { name -> "$it · $name" } ?: it.toString())
        }
        info.barometricMeters?.let { Detail(R.string.os_baro, stringResource(R.string.os_m, it)) }
        info.geometricMeters?.let { Detail(R.string.os_geo, stringResource(R.string.os_m, it)) }
        Detail(R.string.os_position_time, clock(live.fetchedAt / 1000))
        Detail(R.string.os_contact, clock(info.lastContact))
        Detail(R.string.os_snapshot, clock(info.snapshotAt))
        info.spi?.let { KeyValueRow("SPI", stringResource(if (it) R.string.os_yes else R.string.os_no)) }
        Detail(R.string.os_sensors, info.sensors?.joinToString())
    }
}

@Composable
internal fun ObservedLegDetails(leg: ObservedLeg) {
    var expanded by remember(leg) { mutableStateOf(false) }
    val summary = listOfNotNull(leg.callsign, leg.icao24?.uppercase(),
        uiDuration(((leg.lastSeen - leg.firstSeen) / 60).toInt())).joinToString(" · ")
    TextButton(onClick = { expanded = !expanded }, shape = MaterialTheme.shapes.small) { Text(summary + if (expanded) " ▴" else " ▾") }
    if (expanded) {
        Text(listOfNotNull(leg.from, leg.to).joinToString(" → "))
        Detail(R.string.os_first, clock(leg.firstSeen))
        Detail(R.string.os_last, clock(leg.lastSeen))
        val estimates = leg.estimates ?: return
        for ((key, label) in listOf("Departure" to R.string.os_departure, "Arrival" to R.string.os_arrival)) {
            val fields = listOfNotNull(
                estimates["est${key}AirportHorizDistance"]?.let { stringResource(R.string.os_horizontal, it) },
                estimates["est${key}AirportVertDistance"]?.let { stringResource(R.string.os_vertical_distance, it) },
                estimates[key.lowercase() + "AirportCandidatesCount"]?.let { stringResource(R.string.os_candidates, it) },
            )
            Detail(label, fields.joinToString(" · "))
        }
    }
}
