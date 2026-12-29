package com.skyguard.flight.ui

import com.skyguard.flight.officialAirportBoardUrl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.skyguard.flight.AviationRegistry
import com.skyguard.flight.PassengerDeadline
import com.skyguard.flight.PassengerDeadlineBasis
import com.skyguard.flight.PassengerDeadlineKind
import com.skyguard.flight.PassengerDeadlineOverrides
import com.skyguard.flight.R
import com.skyguard.flight.estimatedBoardingStartMinutes
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.airportKey
import com.skyguard.flight.manualFlight
import com.skyguard.flight.passengerDeadline
import com.skyguard.flight.deadlineClockValue
import com.skyguard.flight.deadlineFromClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val AIRPORTS_WAIT_MS = 15_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ManualFlightDialog(
    initialNumber: String,
    initialDate: String,
    onDismiss: () -> Unit,
    onSave: (TrackedFlight) -> Unit,
) {
    var number by rememberSaveable { mutableStateOf(initialNumber) }
    var date by rememberSaveable { mutableStateOf(initialDate) }
    var from by rememberSaveable { mutableStateOf("") }
    var to by rememberSaveable { mutableStateOf("") }
    var departure by rememberSaveable { mutableStateOf("") }
    var arrival by rememberSaveable { mutableStateOf("") }
    var arrivalDate by rememberSaveable { mutableStateOf(initialDate) }
    var error by rememberSaveable { mutableStateOf(false) }
    var waiting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { SkyGuardBrandMark(screenTitle = stringResource(R.string.flight_manual_add)) },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.ui_close)) } },
                )
            },
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).imePadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Text(stringResource(R.string.flight_manual_hint)) }
                item { PassengerInput(R.string.ui_flight_number, number, { number = it }, caps = true) }
                item { PassengerInput(R.string.flight_manual_departure_airport, from, { from = it }, caps = true) }
                item { PassengerInput(R.string.flight_manual_arrival_airport, to, { to = it }, caps = true) }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.flight_manual_departure_date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        DateSelector(date, { newDate ->
                            if (arrivalDate == date) arrivalDate = newDate
                            date = newDate
                        }, Modifier.testTag("departureDate"))
                        IsoDateField(
                            value = date,
                            onValueChange = { newDate ->
                                if (arrivalDate == date) arrivalDate = newDate
                                date = newDate
                            },
                            label = stringResource(R.string.flight_manual_departure_date),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item {
                    ClockTimeField(
                        value = departure,
                        onValueChange = { departure = it },
                        label = stringResource(R.string.flight_manual_departure_time),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.flight_manual_arrival_date), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        DateSelector(arrivalDate, { arrivalDate = it }, Modifier.testTag("arrivalDate"))
                        IsoDateField(
                            value = arrivalDate,
                            onValueChange = { arrivalDate = it },
                            label = stringResource(R.string.flight_manual_arrival_date),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item {
                    ClockTimeField(
                        value = arrival,
                        onValueChange = { arrival = it },
                        label = stringResource(R.string.flight_manual_arrival_time),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error) item { Text(stringResource(R.string.flight_manual_invalid), color = MaterialTheme.colorScheme.error) }
                item {
                    Button(
                        onClick = {
                            scope.launch {
                                // Сразу после запуска часовые пояса аэропортов ещё загружаются.
                                waiting = true
                                withTimeoutOrNull(AIRPORTS_WAIT_MS) { AviationRegistry.airportTimeZonesLoaded.first { it } }
                                waiting = false
                                val flight = manualFlight(number, date.trim(), from, to, departure, arrivalDate.trim(), arrival)
                                error = flight == null
                                if (flight != null) onSave(flight)
                            }
                        },
                        enabled = !waiting && number.isNotBlank() && from.isNotBlank() && to.isNotBlank() && date.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                    ) { Text(stringResource(R.string.ui_track)) }
                }
            }
        }
    }
}

internal fun formatClockInput(previous: String, raw: String): String {
    val digits = raw.filter(Char::isDigit).take(4)
    val deleting = raw.length < previous.length
    return when {
        digits.length > 2 -> digits.substring(0, 2) + ":" + digits.substring(2)
        digits.length == 2 && !deleting -> "$digits:"
        else -> digits
    }
}

@Composable
private fun PassengerInput(
    label: Int,
    value: String,
    onChange: (String) -> Unit,
    example: String? = null,
    caps: Boolean = false,
    numeric: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        placeholder = { if (example != null) Text(example) },
        keyboardOptions = KeyboardOptions(
            capitalization = if (caps) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
            keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
        ),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun PassengerDeadlineRows(
    flight: TrackedFlight,
    gateOverride: Instant? = null,
) {
    val zone = flight.departure?.effectiveTimeZoneId
    val referenceDate = flight.departure?.scheduledDate ?: flight.date
    val depBase = flight.departure?.expectedInstant ?: flight.departure?.scheduledInstant
    if (depBase != null) {
        val startAt = depBase.minusSeconds(flight.estimatedBoardingStartMinutes() * 60L)
        val startDeadline = PassengerDeadline(startAt, PassengerDeadlineBasis.ESTIMATED)
        KeyValueRow(
            stringResource(R.string.pf_boarding_start),
            "≈" + passengerDeadlineText(startDeadline, zone, referenceDate),
        )
    }
    val deadlines = PassengerDeadlineKind.entries.mapNotNull { kind ->
        val deadline = if (kind == PassengerDeadlineKind.GATE && gateOverride != null) {
            PassengerDeadline(gateOverride, PassengerDeadlineBasis.MANUAL)
        } else flight.passengerDeadline(kind)
        deadline?.let { kind to it }
    }
    for ((kind, deadline) in deadlines) {
        KeyValueRow(stringResource(kind.label()), passengerDeadlineText(deadline, zone, referenceDate))
    }
    if (deadlines.any { it.second.basis == PassengerDeadlineBasis.ESTIMATED }) {
        Text(stringResource(R.string.flight_deadline_estimated_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun PassengerDeadlinesCard(
    flight: TrackedFlight,
    onSetDeadlines: ((String, PassengerDeadlineOverrides?) -> Unit)?,
) {
    val airport = flight.departure.airportKey() ?: return
    val zone = flight.departure?.effectiveTimeZoneId
    var edit by rememberSaveable(flight.id, airport) { mutableStateOf(false) }
    if (flight.departure?.scheduledInstant != null || onSetDeadlines != null || flight.passengerDeadlines != null) {
        SectionCard(title = stringResource(R.string.flight_deadline_title)) {
            PassengerDeadlineRows(flight)
            if (onSetDeadlines != null && zone != null) {
                TextButton(onClick = { edit = true }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.flight_deadline_edit)) }
            }
        }
    }
    if (edit && zone != null && onSetDeadlines != null) {
        EditPassengerDeadlines(flight, airport, zone, onDismiss = { edit = false }) {
            onSetDeadlines(airport, it)
            edit = false
        }
    }
}

@Composable
private fun EditPassengerDeadlines(
    flight: TrackedFlight,
    airport: String,
    zone: String,
    onDismiss: () -> Unit,
    onSave: (PassengerDeadlineOverrides?) -> Unit,
) {
    val saved = flight.passengerDeadlines?.takeIf { it.airport == airport }
    var gate by rememberSaveable { mutableStateOf(inputValue(saved?.gate, zone)) }
    var checkIn by rememberSaveable { mutableStateOf(inputValue(saved?.checkIn, zone)) }
    var bagDrop by rememberSaveable { mutableStateOf(inputValue(saved?.bagDrop, zone)) }
    var error by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.flight_deadline_edit)) },
        text = {
            Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.flight_deadline_input_hint))
                ClockTimeField(gate, { gate = it }, stringResource(PassengerDeadlineKind.GATE.label()), Modifier.fillMaxWidth())
                ClockTimeField(checkIn, { checkIn = it }, stringResource(PassengerDeadlineKind.CHECK_IN.label()), Modifier.fillMaxWidth())
                ClockTimeField(bagDrop, { bagDrop = it }, stringResource(PassengerDeadlineKind.BAG_DROP.label()), Modifier.fillMaxWidth())
                if (error) Text(stringResource(R.string.flight_deadline_invalid), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val values = listOf(gate, checkIn, bagDrop)
                val originals = listOf(saved?.gate, saved?.checkIn, saved?.bagDrop)
                val day = flight.departure?.scheduledDate?.toString() ?: flight.date
                val moments = values.zip(originals) { input, original ->
                    deadlineFromClock(input, day, zone, original?.let(Instant::ofEpochMilli))?.toEpochMilli()
                }
                error = values.zip(moments).any { (input, moment) -> input.isNotBlank() && moment == null }
                if (!error) {
                    onSave(PassengerDeadlineOverrides(airport, moments[0], moments[1], moments[2])
                        .takeIf { moments.any { it != null } })
                }
            }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_cancel)) } },
    )
}

private fun inputValue(time: Long?, zone: String): String =
    deadlineClockValue(time?.let(Instant::ofEpochMilli), zone)

private val passengerTimeFormat = DateTimeFormatter.ofPattern("dd.MM HH:mm", Locale.ROOT)
private val passengerClockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

@Composable
internal fun passengerDeadlineText(deadline: PassengerDeadline, zone: String?, referenceDate: String? = null): String {
    val zoned = deadline.at.atZone(runCatching { ZoneId.of(zone) }.getOrNull() ?: ZoneId.of("UTC"))
    val sameDay = !referenceDate.isNullOrBlank() && zoned.toLocalDate().toString() == referenceDate
    val time = zoned.format(if (sameDay) passengerClockFormat else passengerTimeFormat)
    val basis = when (deadline.basis) {
        PassengerDeadlineBasis.MANUAL -> stringResource(R.string.flight_manual_source)
        PassengerDeadlineBasis.AIR_MONTENEGRO -> "Air Montenegro"
        PassengerDeadlineBasis.TURKISH_AIRLINES -> "Turkish Airlines"
        PassengerDeadlineBasis.ESTIMATED -> stringResource(R.string.pf_estimated)
    }
    return "$time · $basis"
}

private fun PassengerDeadlineKind.label(): Int = when (this) {
    PassengerDeadlineKind.GATE -> R.string.trip_gate_cutoff
    PassengerDeadlineKind.CHECK_IN -> R.string.flight_deadline_check_in
    PassengerDeadlineKind.BAG_DROP -> R.string.flight_deadline_bag_drop
}

@Composable
internal fun OfficialFlightLinks(flight: TrackedFlight) {
    val uri = LocalUriHandler.current
    var failed by rememberSaveable(flight.id) { mutableStateOf(false) }
    val departure = flight.departure.airportKey()
    val arrival = flight.arrival.airportKey()
    listOfNotNull(departure, arrival).distinct().forEach { airport ->
        val url = officialAirportBoardUrl(airport, departure = airport == departure)
        if (url != null) {
            TextButton(onClick = { failed = runCatching { uri.openUri(url) }.isFailure }, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.flight_official_board, airport))
            }
        }
    }
    val airline = when (flight.operatingCarrierIata ?: flight.flightNumber.take(2)) {
        "4O" -> "Air Montenegro" to "https://www.airmontenegro.com/en/before-flight/"
        "TK" -> "Turkish Airlines" to "https://www.turkishairlines.com/en-int/any-questions/check-in/"
        "LH" -> "Lufthansa" to "https://www.lufthansa.com/tr/en/check-in-deadlines"
        else -> null
    }
    if (airline != null) {
        TextButton(onClick = { failed = runCatching { uri.openUri(airline.second) }.isFailure }, shape = MaterialTheme.shapes.small) {
            Text(stringResource(R.string.flight_official_carrier, airline.first))
        }
    }
    if (failed) Text(stringResource(R.string.flight_official_link_error), color = MaterialTheme.colorScheme.error)
}
