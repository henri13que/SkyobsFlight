package com.skyguard.flight.ui

import com.skyguard.flight.sourceName
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.skyguard.flight.*
import com.skyguard.flight.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TripImportButton(
    existing: List<TrackedFlight>, vm: FlightDashboardViewModel,
    source: AddSource? = null, close: () -> Unit = {},
) {
    val context = LocalContext.current
    var archive by remember { mutableStateOf(emptyList<TrackedFlight>()) }
    val saved = remember(existing, archive) { (existing + archive).distinctBy { it.id } }
    var failure by remember { mutableIntStateOf(when (source) {
        AddSource.CALENDAR -> R.string.add_error
        AddSource.PDF -> R.string.add_bad_pdf
        else -> R.string.imp_error
    }) }
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<ImportLine>>(emptyList()) }
    val chosen = remember { mutableStateMapOf<Int, TrackedFlight>() }
    val found = remember { mutableStateMapOf<String, List<TrackedFlight>>() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = false
        scope.launch {
            try { action() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    suspend fun present(parsed: List<ImportLine>) {
        require(parsed.isNotEmpty())
        if (source != null) archive = vm.archivedForImport()
        chosen.clear()
        found.clear()
        rows = parsed
    }
    fun lines(flights: List<TrackedFlight>): List<ImportLine> {
        val seen = mutableSetOf<String>()
        return flights.mapIndexed { i, flight -> ImportLine(i + 1, flight, !seen.add(flight.legKey)) }
    }
    fun loadCalendar() = perform {
        val flights = withContext(Dispatchers.IO) { resolver.calendarFlights() }
        if (flights.isEmpty()) failure = R.string.add_empty
        present(lines(flights))
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) loadCalendar() else { failure = R.string.add_denied; error = true }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) close() else perform {
            if (source == AddSource.PDF) {
                val document = BarcodeCodec.decodeDocument(context, uri)
                val boarding = document.codes.any {
                    IataBcbpParser.parse(it.rawValue, originalFormat = it.format, source = "PDF").isIataBcbp
                }
                val flights = if (boarding) emptyList() else withContext(Dispatchers.IO) { resolver.pdfFlights(uri) }
                if (flights.isEmpty() && document.codes.isNotEmpty()) {
                    vm.previewDocument(document)
                    close()
                } else present(lines(flights))
            } else {
                val parsed = withContext(Dispatchers.IO) {
                    val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.readNBytes(TRIP_LIMIT + 1) }
                    require(bytes.size <= TRIP_LIMIT)
                    parseTrip(bytes.decodeToString(throwOnInvalidSequence = true))
                }
                failure = if (parsed.isEmpty()) R.string.add_empty else R.string.imp_error
                present(parsed)
            }
        }
    }
    var launched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(source) {
        if (launched) return@LaunchedEffect
        launched = true
        when (source) {
            AddSource.FILE -> pick.launch(arrayOf("*/*"))
            AddSource.PDF -> pick.launch(arrayOf("application/pdf"))
            AddSource.CALENDAR -> permission.launch(android.Manifest.permission.READ_CALENDAR)
            else -> Unit
        }
    }
    val template = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) perform {
            withContext(Dispatchers.IO) {
                requireNotNull(resolver.openOutputStream(uri)).use {
                    it.write(("\uFEFF" + TRIP_HEADER + "\r\n").toByteArray())
                }
            }
        }
    }
    if (source == null) Column {
        Row {
            TextButton(enabled = !busy, onClick = { pick.launch(arrayOf("*/*")) }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.imp_open)) }
            TextButton(enabled = !busy, onClick = { template.launch("SkyObs.csv") }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.imp_template)) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error && rows.isEmpty()) Text(stringResource(failure))
    }
    if (rows.isEmpty()) {
        if (source != null && (busy || error)) AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(source.title)) },
            text = { if (busy) LinearProgressIndicator() else Text(stringResource(failure)) },
            confirmButton = { TextButton(onClick = close, shape = MaterialTheme.shapes.small) { Text(stringResource(android.R.string.cancel)) } },
        )
        return
    }
    fun dismiss() { rows = emptyList(); close() }
    Dialog(onDismissRequest = { if (!busy) dismiss() }) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.imp_preview), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.imp_hint), style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(rows, key = { it.line }) { row ->
                        HorizontalDivider()
                        val input = row.flight
                        if (input == null || row.duplicate) {
                            Text(stringResource(if (row.duplicate) R.string.imp_duplicate else R.string.imp_invalid, row.line))
                        } else {
                            val matches = saved.filter { it.importMatches(input) }.distinctBy { it.id }
                            val linked = matches.isNotEmpty()
                            Text("#${row.line}  ${input.flightNumber}   ${input.departure.airportKey()} → ${input.arrival.airportKey()}")
                            Text(input.date.orEmpty(), style = MaterialTheme.typography.labelMedium)
                            if (linked) Text(stringResource(R.string.imp_linked))
                            else {
                                val results = found[input.legKey]
                                val options = matches.ifEmpty { listOf(input) + results.orEmpty() }
                                options.forEach { option ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = chosen[row.line] == option, enabled = !busy,
                                            onCheckedChange = { if (it) chosen[row.line] = option else chosen.remove(row.line) })
                                        val label = when {
                                            matches.isNotEmpty() -> stringResource(R.string.imp_saved)
                                            option === input -> stringResource(if (source == AddSource.CALENDAR) R.string.add_event else R.string.imp_file)
                                            else -> (option.scheduleSource ?: option.dataSource)?.let(::sourceName) ?: option.flightNumber
                                        }
                                        Text(listOfNotNull(label, option.departure?.scheduled?.substringAfter('T'),
                                            option.arrival?.scheduled).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                if (matches.isEmpty() && results == null) TextButton(enabled = !busy, onClick = {
                                    perform { found[input.legKey] = vm.lookupImport(input) }
                                }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.imp_search)) }
                                if (results?.isEmpty() == true) Text(stringResource(R.string.imp_none))
                            }
                        }
                    }
                }
                if (error) Text(stringResource(R.string.imp_error), color = MaterialTheme.colorScheme.error)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row {
                    TextButton(enabled = !busy, onClick = { dismiss() }, shape = MaterialTheme.shapes.small) { Text(stringResource(android.R.string.cancel)) }
                    Button(enabled = chosen.isNotEmpty() && !busy && chosen.size <= 64, onClick = {
                        perform {
                            vm.saveImport(rows.mapNotNull { chosen[it.line] })
                            dismiss()
                        }
                    }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.imp_save, chosen.size)) }
                }
            }
        }
    }
}
