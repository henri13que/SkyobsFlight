package com.skyguard.flight.ui

import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.skyguard.flight.InboundAircraftUi
import com.skyguard.flight.R
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.flightStatus
import com.skyguard.flight.formatClock
import com.skyguard.flight.inboundQuery

@Composable
internal fun InboundAircraftCard(flight: TrackedFlight, model: InboundAircraftUi?, onLookup: () -> Unit) {
    val query = flight.inboundQuery()
    val state = model?.takeIf { it.key == query?.key }
    val context = LocalContext.current
    SectionCard(title = stringResource(R.string.inbound_title)) {
        if (query == null) {
            Text(stringResource(R.string.inbound_wait_assignment), style = MaterialTheme.typography.bodySmall)
        } else {
            if (state?.to != null) {
                Text(listOfNotNull(state.flightNumber, listOfNotNull(state.from, state.to).joinToString(" → ")).joinToString(" · "))
                if (!state.openSkyObservation) {
                    KeyValueRow(stringResource(R.string.ui_status), context.flightStatus(state.status, state.statusRaw))
                }
                val arrivalTitle = when {
                    state.openSkyObservation -> R.string.inbound_observed
                    state.actual -> R.string.inbound_actual_arrival
                    else -> R.string.inbound_expected_arrival
                }
                val source = when {
                    state.openSkyObservation -> R.string.inbound_opensky
                    state.fromSaved -> R.string.inbound_local
                    else -> R.string.inbound_data_source
                }
                KeyValueRow(stringResource(arrivalTitle), state.arrivalClock)
                state.turnaroundMinutes?.let { mins ->
                    Text(stringResource(if (mins < 0) R.string.late320 else R.string.turn320, kotlin.math.abs(mins)),
                        style = MaterialTheme.typography.bodySmall)
                }
                state.observation?.let { ObservedLegDetails(it) }
                Text(stringResource(source), style = MaterialTheme.typography.bodySmall)
            }
            state?.checkedAt?.let {
                Text(stringResource(R.string.inbound_recent, formatClock(it).orEmpty()), style = MaterialTheme.typography.bodySmall)
            }
            state?.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            FilledTonalButton(onClick = onLookup, enabled = state?.isLoading != true, shape = MaterialTheme.shapes.small) {
                Text(stringResource(if (state?.isLoading == true) R.string.inbound_status_checking else R.string.inbound_lookup))
            }
        }
    }
}
