package com.skyguard.flight.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.skyguard.flight.AviationRegistry
import com.skyguard.flight.FlightEndpoint
import com.skyguard.flight.FlightStatus
import com.skyguard.flight.LinkedTripPass
import com.skyguard.flight.PassengerTrip
import com.skyguard.flight.R
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.TripConnection
import com.skyguard.flight.TripLegView
import com.skyguard.flight.TripMoment
import com.skyguard.flight.TripStep
import com.skyguard.flight.TripStepKind
import com.skyguard.flight.TripTimeBasis
import com.skyguard.flight.airportAssignmentValue
import com.skyguard.flight.countdownDuration
import com.skyguard.flight.hasDeparted
import com.skyguard.flight.hasLandedAtDestination
import com.skyguard.flight.dateText
import com.skyguard.flight.isSavedStatus
import com.skyguard.flight.tripAirportZone
import com.skyguard.flight.deadlineFromClock
import com.skyguard.flight.deadlineClockValue
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
internal fun TripItineraryCard(
    trip: PassengerTrip,
    steps: List<TripStep>,
    now: Long,
    onOpenFlight: (TrackedFlight) -> Unit,
    onOpenAirport: (FlightEndpoint) -> Unit,
    onOpenPass: (String, Int) -> Unit,
) {
    var expanded by rememberSaveable(trip.id) { mutableStateOf(false) }
    SectionCard(title = stringResource(R.string.trip_itinerary_next)) {
        val next = steps.firstOrNull()
        if (next != null) TripStepRow(next, now, onOpenFlight, onOpenAirport, onOpenPass)
        else Text(stringResource(R.string.trip_itinerary_no_next))
        trip.notes?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (steps.size > 1) {
            TextButton(onClick = { expanded = !expanded }, shape = MaterialTheme.shapes.small) {
                Text(stringResource(if (expanded) R.string.trip_itinerary_collapse else R.string.trip_itinerary_expand))
            }
            if (expanded) steps.drop(1).forEach { step ->
                HorizontalDivider()
                TripStepRow(step, now, onOpenFlight, onOpenAirport, onOpenPass)
            }
        }
    }
}

@Composable
private fun TripStepRow(
    step: TripStep,
    now: Long,
    onOpenFlight: (TrackedFlight) -> Unit,
    onOpenAirport: (FlightEndpoint) -> Unit,
    onOpenPass: (String, Int) -> Unit,
) {
    val context = LocalContext.current
    val status = step.moment?.basis == TripTimeBasis.STATUS
    val label = stringResource(when (step.kind) {
        TripStepKind.CHECK_IN -> if (status) R.string.trip_itinerary_checkin_now else R.string.trip_reminder_checkin
        TripStepKind.LEAVE -> R.string.trip_reminder_leave
        TripStepKind.BOARD -> if (status) R.string.trip_itinerary_board_now else R.string.trip_reminder_board
        TripStepKind.DEPARTURE -> if (step.isReminder) R.string.trip_reminder_next else R.string.trip_itinerary_departure
        TripStepKind.ARRIVAL -> R.string.trip_itinerary_arrival
    })
    val leg = step.leg
    Text(listOfNotNull(label, leg?.reference?.flightNumber).joinToString(" · "), fontWeight = FontWeight.SemiBold)
    val time = step.moment
    if (time == null) {
        Text(stringResource(R.string.trip_itinerary_time_unknown), style = MaterialTheme.typography.bodySmall)
    } else if (!status) {
        val zone = step.zoneId
        Text(context.tripMomentText(time, zone, step.isReminder), style = MaterialTheme.typography.bodySmall)
        if (time.at.toEpochMilli() < now && time.basis != TripTimeBasis.ACTUAL) {
            Text(stringResource(R.string.trip_itinerary_await_confirmation), style = MaterialTheme.typography.bodySmall)
        }
    }
    val point = step.endpoint
    point?.displayTerminal?.let {
        KeyValueRow(stringResource(R.string.ui_terminal), context.airportAssignmentValue(it, point.terminalEvidence, now))
    }
    if (step.kind != TripStepKind.ARRIVAL) {
        point?.displayGate?.let { gate ->
            KeyValueRow(stringResource(R.string.ui_gate), context.airportAssignmentValue(gate, point.gateEvidence, now))
        }
        if (step.kind == TripStepKind.BOARD && point?.displayGate == null) {
            Text(stringResource(R.string.trip_gate_unknown), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (step.kind == TripStepKind.DEPARTURE && leg != null) {
        val flight = leg.flight
        if (flight != null && !flight.hasDeparted(now)) {
            PassengerDeadlineRows(flight, gateOverride = leg.gateClosesAt)
        } else if (flight == null) {
            leg.gateClosesAt?.let {
                KeyValueRow(stringResource(R.string.trip_gate_cutoff), context.tripClock(it, step.zoneId))
            }
        }
    }
    step.airport?.let { code ->
        val destination = point ?: FlightEndpoint(
            iata = code.takeIf(AviationRegistry::isValidIata),
            icao = code.takeIf(AviationRegistry::isValidIcao),
        )
        TextButton(onClick = { onOpenAirport(destination) }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.trip_open_airport, code)) }
    }
    if (step.kind == TripStepKind.DEPARTURE || step.kind == TripStepKind.ARRIVAL) {
        leg?.flight?.let { flight ->
            TextButton(onClick = { onOpenFlight(flight) }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.trip_open_flight)) }
        }
    }
    if (step.kind == TripStepKind.BOARD || step.kind == TripStepKind.DEPARTURE) {
        leg?.passes.orEmpty().forEach { TripPassButton(it, onOpenPass) }
    }
}

@Composable
internal fun TripPassButton(pass: LinkedTripPass, onOpen: (String, Int) -> Unit) {
    val passenger = listOfNotNull(pass.passenger, pass.seat).joinToString(" · ")
    TextButton(onClick = { onOpen(pass.passId, pass.segmentIndex) }, shape = MaterialTheme.shapes.small) {
        Text(if (passenger.isBlank()) stringResource(R.string.ui_boarding_pass) else stringResource(R.string.trip_open_pass, passenger))
    }
}

@Composable
internal fun TripConnectionCard(
    connection: TripConnection,
    arriving: TripLegView,
    next: TripLegView,
    now: Long,
    bufferMinutes: Int?,
    onEditBuffer: (() -> Unit)?,
    onEditGate: (() -> Unit)?,
) {
    val context = LocalContext.current
    val minutes = connection.minutes
    val title = when {
        connection.blocked -> stringResource(R.string.trip_connection_disrupted)
        minutes == null -> stringResource(R.string.trip_connection_missing)
        minutes < 0 -> stringResource(R.string.trip_connection_overlap, context.tripDuration(-minutes))
        else -> stringResource(R.string.trip_connection, context.tripDuration(minutes))
    }
    val arrivalZone = arriving.flight?.arrival?.effectiveTimeZoneId ?: tripAirportZone(arriving.to)
    val departureZone = next.flight?.departure?.effectiveTimeZoneId ?: tripAirportZone(next.from)
    SectionCard(title = listOfNotNull(connection.arrivalAirport, title).joinToString(" · ")) {
        if (connection.changesAirport) {
            Text(stringResource(R.string.trip_change_airport, connection.arrivalAirport.orEmpty(), connection.departureAirport.orEmpty()),
                color = MaterialTheme.colorScheme.error)
        }
        if (connection.blocked) {
            Text(stringResource(R.string.trip_connection_disrupted_help), style = MaterialTheme.typography.bodySmall)
            return@SectionCard
        }
        KeyValueRow(stringResource(R.string.trip_connection_arrival, arriving.to ?: "—"),
            connection.arrival?.let { context.tripMomentText(it, arrivalZone) } ?: stringResource(R.string.trip_itinerary_time_unknown))
        KeyValueRow(stringResource(R.string.trip_connection_departure, next.from ?: "—"),
            connection.departure?.let { context.tripMomentText(it, departureZone) } ?: stringResource(R.string.trip_itinerary_time_unknown))
        connection.plannedMinutes?.takeIf { it != minutes && it >= 0 }?.let {
            KeyValueRow(stringResource(R.string.trip_connection_planned), context.tripInterval(it))
        }
        connection.remainingMinutes?.let {
            KeyValueRow(stringResource(R.string.trip_connection_to_departure), context.tripInterval(it),
                valueColor = if (it < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        val nextFlight = next.flight
        val nextGate = nextFlight?.departure
        val awaitingDeparture = connection.remainingMinutes != null
        val gateClosed = awaitingDeparture && nextFlight?.status == FlightStatus.GATE_CLOSED &&
            nextFlight.statusUpdatedAt != null && !nextFlight.isSavedStatus(now)
        if (gateClosed) Text(stringResource(R.string.trip_connection_gate_closed), color = MaterialTheme.colorScheme.error)
        if (nextGate?.displayGate != null) {
            KeyValueRow(stringResource(R.string.ui_gate), context.airportAssignmentValue(requireNotNull(nextGate.displayGate), nextGate.gateEvidence, now))
        } else if (awaitingDeparture) {
            Text(stringResource(R.string.trip_gate_unknown), style = MaterialTheme.typography.bodySmall)
        }
        val cutoff = connection.gateClosesAt
        if (cutoff != null) {
            KeyValueRow(stringResource(R.string.trip_gate_cutoff), context.tripClock(cutoff, departureZone))
            Text(stringResource(R.string.trip_gate_cutoff_user), style = MaterialTheme.typography.bodySmall)
            connection.gateMinutes?.let {
                KeyValueRow(stringResource(R.string.trip_connection_to_gate), context.tripInterval(it),
                    valueColor = if (it < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
        } else if (awaitingDeparture) {
            Text(stringResource(R.string.trip_gate_cutoff_unknown), style = MaterialTheme.typography.bodySmall)
        }
        if (onEditGate != null) TextButton(onClick = onEditGate, shape = MaterialTheme.shapes.small) {
            Text(stringResource(if (cutoff == null) R.string.trip_gate_cutoff_edit else R.string.trip_gate_cutoff_change))
        }
        bufferMinutes?.let {
            KeyValueRow(stringResource(R.string.trip_connection_buffer), context.tripDuration(it.toLong()))
            if (connection.belowBuffer) Text(stringResource(R.string.trip_connection_short, context.tripDuration(it.toLong())),
                color = MaterialTheme.colorScheme.error)
        }
        if (onEditBuffer != null) TextButton(onClick = onEditBuffer, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.trip_connection_buffer_edit)) }
        Text(stringResource(R.string.trip_connection_gap_explainer), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun EditTripGateClose(leg: TripLegView, zone: String, onDismiss: () -> Unit, onSave: (Long?) -> Unit) {
    val current = leg.gateClosesAt
    val initial = deadlineClockValue(current, zone)
    var input by rememberSaveable(leg.reference.id, zone) { mutableStateOf(initial) }
    val day = leg.flight?.departure?.scheduledDate?.toString() ?: leg.reference.date
    val parsed = deadlineFromClock(input, day, zone, current)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.trip_gate_cutoff)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(5) },
                label = { Text(stringResource(R.string.trip_gate_time_label)) },
                supportingText = {
                    Text(if (input.length == 5 && parsed == null) stringResource(R.string.trip_gate_cutoff_invalid)
                    else stringResource(R.string.trip_gate_cutoff_help, zone))
                },
                isError = input.length == 5 && parsed == null,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { parsed?.let { onSave(it.toEpochMilli()) } }, enabled = parsed != null, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.ui_save))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (current != null) TextButton(onClick = { onSave(null) }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.trip_gate_cutoff_remove)) }
                TextButton(onClick = onDismiss, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_cancel)) }
            }
        },
    )
}

private fun Context.tripClock(instant: Instant, zoneId: String?): String {
    val local = instant.atZone(zoneId?.let(ZoneId::of) ?: ZoneOffset.UTC)
    val date = dateText(local.toLocalDate().toString()).orEmpty()
    val time = local.toLocalTime().toString().take(5)
    return "$date $time" + if (zoneId == null) " UTC" else ""
}

private fun Context.tripMomentText(moment: TripMoment, zoneId: String?, isReminder: Boolean = false): String {
    val basis = when (moment.basis) {
        TripTimeBasis.SCHEDULE -> if (isReminder) R.string.trip_reminder_schedule else R.string.trip_time_scheduled
        TripTimeBasis.ESTIMATE -> if (isReminder) R.string.trip_reminder_estimate else R.string.trip_time_estimated
        TripTimeBasis.FIXED -> R.string.trip_time_fixed
        TripTimeBasis.ACTUAL -> R.string.trip_time_actual
        TripTimeBasis.STATUS -> return tripClock(moment.at, zoneId)
    }
    return "${tripClock(moment.at, zoneId)} · ${getString(basis)}"
}

private fun Context.tripDuration(minutes: Long): String = countdownDuration(minutes.coerceIn(0, Int.MAX_VALUE.toLong()).toInt())

private fun Context.tripInterval(minutes: Long): String =
    if (minutes < 0) getString(R.string.trip_connection_time_shortfall, tripDuration(-minutes)) else tripDuration(minutes)
