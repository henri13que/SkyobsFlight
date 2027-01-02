package com.skyguard.flight

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skyguard.flight.ui.ClockTimeField
import com.skyguard.flight.ui.IsoDateField
import com.skyguard.flight.ui.theme.SkyTheme
import java.time.LocalDate
import java.time.LocalTime

internal enum class JournalMode { SKIP, ADD, REPLACE, FILL }

internal fun planJournal(old: List<JournalLeg>, selected: List<JournalLeg>, future: Boolean, mode: JournalMode, chosen:Map<JournalLeg,JournalLeg> = emptyMap()): JournalChange {
    val part = old.filter { (it.planned == true) == future }
    if (mode == JournalMode.SKIP) return JournalChange(part, 0, 0, 0)
    val incoming = selected.filter { (it.planned == true) == future }
    val result = if (mode==JournalMode.REPLACE) reconcileJournal(part,incoming,true) else enrichJournal(part,incoming,chosen)
    return if (mode == JournalMode.FILL) result.copy(next=result.next.take(part.size),added=0) else result
}

@Composable
internal fun ImportJournalDialog(preview: JournalPreview, journal: List<JournalLeg>, close: () -> Unit, apply: (List<JournalLeg>) -> Unit) {
    val past = remember(preview) { preview.all.filter { it.planned != true } }
    val future = remember(preview) { preview.all.filter { it.planned == true } }
    var step by remember { mutableIntStateOf(if (past.isEmpty()) 1 else 0) }
    var historyMode by remember { mutableStateOf(JournalMode.ADD) }
    var futureMode by remember { mutableStateOf<JournalMode?>(null) }
    var rowsOpen by remember(step) { mutableStateOf(false) }
    var query by remember(step) { mutableStateOf("") }
    val excluded = remember { mutableStateMapOf<String,Boolean>() }
    val useDiverted = remember { mutableStateMapOf<String,Boolean>() }
    val selection = preview.all.filterNot { it.key in excluded }.map { row ->
        if (row.divertedTo != null) row.applyDiversionChoice(useDiverted[row.key] == true) else row
    }
    val chosen = remember { mutableStateMapOf<JournalLeg,JournalLeg>() }
    val history = planJournal(journal,selection,false,historyMode,chosen)
    val plans = planJournal(journal,selection,true,futureMode ?: JournalMode.SKIP,chosen)
    val rows = if (step == 0) past else future
    val mode = if (step == 0) historyMode else futureMode
    val visible = remember(rows,query,rowsOpen) { if (rowsOpen) rows.filter { it.matchesJournalQuery(query) } else emptyList() }
    val count = rows.count { it.key !in excluded }
    fun change(v: JournalMode) { if (step == 0) historyMode = v else futureMode = v }
    @Composable
    fun summary(p: JournalChange) = stringResource(R.string.jr_summary, p.added, p.updated, p.removed)
    val invalid = (historyMode == JournalMode.REPLACE && selection.none { it.planned != true }) ||
        (futureMode == JournalMode.REPLACE && selection.none { it.planned == true })
    val changed = listOf(history,plans).any { it.added + it.removed + it.updated > 0 }
    AlertDialog(onDismissRequest = close, title = { Text(when(step) {
        0 -> stringResource(R.string.jr_step_past, past.size)
        1 -> stringResource(R.string.jr_step_future, future.size)
        else -> stringResource(R.string.jr_step_review)
    }) }, text = {
        LazyColumn(Modifier.heightIn(max = 390.dp), state = key(step) { rememberLazyListState() }) {
            if (step == 2) {
                item {
                    Text(tr("Источник · ", "Source · ") + preview.source, style = MaterialTheme.typography.labelLarge, color = SkyTheme.colors.accent)
                    Text(stringResource(R.string.jr_past), style = MaterialTheme.typography.titleMedium)
                    Text(summary(history))
                    Text(stringResource(R.string.jr_future), style = MaterialTheme.typography.titleMedium)
                    Text(summary(plans))
                    val combined = history.next + plans.next
                    val missing = remember(combined) { combined.flatMap { listOf(it.from,it.to) }.distinct().filter { journalAirport(it)==null } }
                    Text(stringResource(R.string.jr_missing_coords, missing.size, missing.take(8).joinToString()).trimEnd())
                    Text(stringResource(R.string.jr_skipped_rows, preview.skipped))
                    if (listOf(historyMode,futureMode).any { it==JournalMode.ADD || it==JournalMode.FILL })
                        Text(stringResource(R.string.jr_enrich_stats, plans.models + history.models, plans.tails + history.tails))
                    val conflicts = history.conflicts + plans.conflicts
                    if (conflicts.isNotEmpty()) Text(stringResource(R.string.jr_conflicts, conflicts.size), color = SkyTheme.colors.warn)
                    if (futureMode == JournalMode.ADD || futureMode == JournalMode.REPLACE) {
                        val missingFuture = selection.count { it.planned == true && it.trackingFlight() == null }
                        Text(stringResource(R.string.jr_future_track_hint, missingFuture))
                        if (plans.removed > 0) Text(stringResource(R.string.jr_future_removed_hint))
                    }
                    if (invalid) Text(stringResource(R.string.jr_replace_invalid))
                    else if (!changed) Text(stringResource(R.string.jr_no_changes))
                }
                items((history.conflicts + plans.conflicts).entries.toList()) { (source,targets) ->
                    Text(stringResource(R.string.jr_csv_row, listOfNotNull(source.label(), source.model, source.registration).filter(String::isNotBlank).joinToString(" ")))
                    targets.forEach { dest ->
                        TextButton(onClick={
                            if (chosen[source]==dest) chosen.remove(source)
                            else {
                                chosen.entries.firstOrNull { it.value==dest }?.key?.let { chosen.remove(it) }
                                chosen[source]=dest
                            }
                        }, shape = MaterialTheme.shapes.small) { Text((if(chosen[source]==dest) "✓ " + dest.label() else stringResource(R.string.jr_enrich_choice, dest.label()))) }
                    }
                }
            } else {
                item {
                    if (step == 1) {
                        Text(stringResource(R.string.jr_future_current_q))
                        Row {
                            val noLabel = stringResource(R.string.jr_no)
                            val yesLabel = stringResource(R.string.jr_yes)
                            TextButton(onClick = { change(JournalMode.SKIP) }, shape = MaterialTheme.shapes.small) { Text(if (mode == JournalMode.SKIP) "✓ $noLabel" else noLabel) }
                            TextButton(onClick = { change(JournalMode.ADD) }, shape = MaterialTheme.shapes.small) { Text(if (mode != null && mode != JournalMode.SKIP) "✓ $yesLabel" else yesLabel) }
                        }
                    }
                    if (step == 0 || mode != null && mode != JournalMode.SKIP) {
                        val addLabel = stringResource(R.string.jr_mode_add)
                        val replaceLabel = stringResource(R.string.jr_mode_replace)
                        val fillLabel = stringResource(R.string.jr_mode_fill)
                        val skipLabel = stringResource(R.string.jr_mode_skip)
                        Row {
                            TextButton(onClick = { change(JournalMode.ADD) }, shape = MaterialTheme.shapes.small) { Text(if (mode == JournalMode.ADD) "✓ $addLabel" else addLabel) }
                            TextButton(onClick = { change(JournalMode.REPLACE) }, shape = MaterialTheme.shapes.small) { Text(if (mode == JournalMode.REPLACE) "✓ $replaceLabel" else replaceLabel) }
                        }
                        TextButton(onClick = { change(JournalMode.FILL) }, shape = MaterialTheme.shapes.small) { Text(if (mode == JournalMode.FILL) "✓ $fillLabel" else fillLabel) }
                        if (step == 0) TextButton(onClick = { change(JournalMode.SKIP) }, shape = MaterialTheme.shapes.small) { Text(if (mode == JournalMode.SKIP) "✓ $skipLabel" else skipLabel) }
                    }
                    if (mode == JournalMode.FILL) Text(stringResource(R.string.jr_hint_fill), style = MaterialTheme.typography.bodySmall)
                    if (mode == JournalMode.ADD) Text(stringResource(R.string.jr_hint_add), style = MaterialTheme.typography.bodySmall)
                    if (mode == JournalMode.REPLACE) Text(stringResource(R.string.jr_hint_replace), color = MaterialTheme.colorScheme.error)
                    if (mode == JournalMode.SKIP) Text(stringResource(R.string.jr_hint_skip))
                    if (mode != null && mode != JournalMode.SKIP) {
                        Text(summary(if (step == 0) history else plans))
                        val warnings = rows.count { it.key !in excluded && it.timeWarning() }
                        if (warnings > 0) Text(stringResource(R.string.jr_check_duration, warnings), color = SkyTheme.colors.warn)
                        val divertedInStep = rows.filter { it.key !in excluded && it.divertedTo != null }
                        if (divertedInStep.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(tr("Требуют подтверждения маршрута", "Needs route confirmation"), style = MaterialTheme.typography.labelLarge, color = SkyTheme.colors.warn)
                            divertedInStep.forEach { dRow ->
                                val divCode = dRow.divertedTo ?: return@forEach
                                val checked = useDiverted[dRow.key] == true
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(checked, onCheckedChange = { useDiverted[dRow.key] = it })
                                    Text(
                                        dRow.label() + " · " + String.format(
                                            tr("Засчитать посадку на запасном %1\$s вместо %2\$s", "Count landing at diversion airport %1\$s instead of %2\$s"),
                                            divCode,
                                            dRow.plannedTo ?: dRow.to,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        JournalFold(stringResource(R.string.jr_file_flights), "$count / " + rows.size, rowsOpen) { rowsOpen = !rowsOpen }
                        if (rowsOpen) {
                            OutlinedTextField(query, { query = it.take(96) }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text(stringResource(R.string.jr_search_label)) })
                            val allOff = visible.all { it.key in excluded }
                            val toggleLabel = if (allOff) stringResource(R.string.jr_select) else stringResource(R.string.jr_deselect)
                            TextButton(enabled = visible.isNotEmpty(), onClick = {
                                visible.forEach { if (allOff) excluded.remove(it.key) else excluded[it.key] = true }
                            }, shape = MaterialTheme.shapes.small) { Text("$toggleLabel · ${visible.size}") }
                        }
                    }
                }
                if (mode != null && mode != JournalMode.SKIP && rowsOpen) items(visible) { row ->
                    val warnText = if (row.timeWarning()) {
                        " · " + stringResource(R.string.jr_duration_warn, row.minutes?.toString() ?: "—", row.trackingFlight()?.scheduledFlightMinutes?.toString() ?: "—")
                    } else ""
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(row.key !in excluded, onCheckedChange = { if (it) excluded.remove(row.key) else excluded[row.key] = true })
                        Text(row.label() + warnText, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }, confirmButton = {
        TextButton(enabled = if (step == 2) changed && !invalid else step == 0 || mode != null || future.isEmpty(),
            onClick = { if (step == 2) apply(history.next + plans.next)
                else step = if (step == 0 && future.isNotEmpty()) 1 else 2 }, shape = MaterialTheme.shapes.small) {
            Text(stringResource(if (step == 2) R.string.jr_apply else R.string.jr_next))
        }
    }, dismissButton = {
        Row {
            if (step > 0 && (past.isNotEmpty() || step == 2 && future.isNotEmpty())) TextButton(onClick = {
                step = if (step == 2 && future.isNotEmpty()) 1 else 0
            }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.jr_back)) }
            TextButton(onClick = close, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.jr_cancel)) }
        }
    })
}

@Composable
internal fun EditJournal(row: JournalLeg?, old: List<JournalLeg>, close: () -> Unit, save: (JournalLeg) -> Unit) {
    val labels = listOf(
        stringResource(R.string.jr_fld_date),
        stringResource(R.string.jr_fld_from),
        stringResource(R.string.jr_fld_to),
        stringResource(R.string.jr_fld_number),
        stringResource(R.string.jr_fld_dep_time),
        stringResource(R.string.jr_fld_minutes),
        stringResource(R.string.jr_fld_airline),
        stringResource(R.string.jr_fld_model),
        stringResource(R.string.jr_fld_reg),
        stringResource(R.string.jr_fld_seat),
        stringResource(R.string.jr_fld_cabin),
    )
    val fields = remember { mutableStateListOf(row?.day ?: LocalDate.now().toString(),row?.from.orEmpty(),row?.to.orEmpty(),
        row?.number.orEmpty(),row?.clock.orEmpty(),row?.minutes?.toString().orEmpty(),row?.airline.orEmpty(),row?.model.orEmpty(),
        row?.registration.orEmpty(),row?.seat.orEmpty(),row?.cabin.orEmpty()) }
    var error by remember { mutableStateOf("") }
    val errorText = stringResource(R.string.jr_edit_error)
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(if (row == null) R.string.jr_edit_add_title else R.string.jr_edit_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            if (row!=null) {
                Text(stringResource(if(row.manual==true) R.string.jr_src_manual else if(row.imported) R.string.jr_src_csv else R.string.jr_src_archive))
                val arrMeta = row.arrivalClock?.let { stringResource(R.string.jr_meta_arrival, it) }
                val seatMeta = row.seatNumber?.let { stringResource(R.string.jr_meta_seat, it) }
                val reasonMeta = row.reason?.let { stringResource(R.string.jr_meta_reason, it) }
                val csvMinMeta = row.csvMinutes?.let { stringResource(R.string.jr_meta_csv_min, it) }
                Text(listOfNotNull(row.equipmentCode, row.airlineCodes, arrMeta,
                    seatMeta, reasonMeta, row.note, csvMinMeta,
                    row.sourceFrom?.let { "$it → " + row.from }, row.sourceTo?.let { "$it → " + row.to }).joinToString(" · "))
                Text(stringResource(R.string.jr_meta_ids, listOf(row.depId,row.arrId,row.airlineId,row.aircraftId).joinToString(" / ") { it ?: "—" }), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.jr_meta_cabin_note), style = MaterialTheme.typography.bodySmall)
            }
            labels.forEachIndexed { i, name ->
                when (i) {
                    0 -> IsoDateField(
                        value = fields[0],
                        onValueChange = { fields[0] = it },
                        label = name,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    4 -> ClockTimeField(
                        value = fields[4],
                        onValueChange = { fields[4] = it },
                        label = name,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    else -> OutlinedTextField(
                        fields[i],
                        { fields[i] = it.take(96) },
                        singleLine = true,
                        label = { Text(name) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Text(error,color = MaterialTheme.colorScheme.error)
        } }, confirmButton = { TextButton(onClick = {
            val result = runCatching {
                val v = fields.map { it.trim() }
                val day = LocalDate.parse(v[0])
                val a = v[1].uppercase()
                val b = v[2].uppercase()
                require(a != b && listOf(a,b).all { it.matches(Regex("[A-Z]{3,4}")) })
                val clock = v[4].takeIf { it.isNotEmpty() }?.let { LocalTime.parse(it).toString().take(5) }
                val minutes = v[5].takeIf { it.isNotEmpty() }?.toInt()?.also { require(it in 1..1440) }
                val entry = JournalLeg(day.toString(),a,b,v[3].uppercase().replace(" ",""),clock,minutes,
                    imported = false, manual = true, airline = v[6].ifBlank { null }, model = v[7].ifBlank { null },
                    registration = v[8].uppercase().ifBlank { null },seat = v[9].ifBlank { null },cabin = v[10].ifBlank { null },
                    planned = journalFuture(day,clock,journalAirport(a)?.timeZoneId,LocalDate.now()))
                require(entry.registration == null || registrationKey(entry.registration) != null)
                require(old.none { it != row && it.alsoMatches(entry) })
                if (entry.route == row?.route) entry.copy(csvMinutes=row.csvMinutes,seatNumber=row.seatNumber,reason=row.reason,note=row.note,
                    depId=row.depId,arrId=row.arrId,airlineId=row.airlineId.takeIf { entry.airline==row.airline },
                    aircraftId=row.aircraftId.takeIf { entry.model==row.model },sourceFrom=row.sourceFrom,sourceTo=row.sourceTo,
                    airlineCodes=row.airlineCodes.takeIf { entry.airline==row.airline },equipmentCode=row.equipmentCode.takeIf { entry.model==row.model },arrivalClock = row.arrivalClock.takeIf { clock == row.clock && minutes == row.minutes }, airborne = row.airborne, delay = row.delay,
                    observedKm = row.observedKm, km = row.km, divertedTo = row.divertedTo, plannedTo = row.plannedTo) else entry
            }
            result.onSuccess(save).onFailure { error = errorText }
        }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.jr_save)) } }, dismissButton = { TextButton(onClick = close, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.jr_cancel)) } })
}
