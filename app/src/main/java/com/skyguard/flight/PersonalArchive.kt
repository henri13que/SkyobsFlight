package com.skyguard.flight

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.gson.Gson
import com.skyguard.flight.ui.theme.SkyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private data class JournalSection(val title: String,val rows: List<JournalLeg>,val archive: Boolean = false,val requiresConfirm: Boolean = false)

@Composable
internal fun PersonalArchive(
    flights: List<TrackedFlight>,
    sync: suspend (List<JournalLeg>, List<JournalLeg>, List<JournalLeg>?) -> Unit,
    padding: PaddingValues,
    onOpenAirport: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("skyguard_prefs", 0).takeIf { it.contains("journal") }
        ?: context.getSharedPreferences("skyobs.personal", 0) }
    val gson = remember { Gson() }
    var journal by remember {
        mutableStateOf(loadStoredJournal(context))
    }
    var year by rememberSaveable { mutableStateOf<String?>(null) }
    var showYears by remember { mutableStateOf(false) }
    var toolsOpen by rememberSaveable { mutableStateOf(journal.isEmpty()) }
    var preview by remember { mutableStateOf<JournalPreview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val revision by AviationRegistry.airportRevision.collectAsState()
    val scope = rememberCoroutineScope()
    var undo by remember { mutableStateOf(prefs.getStringSet("beforeImport",null)?.mapNotNull { readJournalLeg(it,gson) }) }
    var future by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<JournalLeg?>(null) }
    var confirmingUndo by remember { mutableStateOf(false) }
    var repair by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
    var showYearReview by rememberSaveable { mutableStateOf(false) }
    val missing = remember(journal,revision) { journal.flatMap { listOf(it.from,it.to) }.distinct().filter { journalAirport(it) == null }.sorted() }
    val linked = remember(journal) { journal.flatMap { listOfNotNull(it.sourceFrom,it.sourceTo) }.distinct().sorted() }
    fun commit(next: List<JournalLeg>, batch: Boolean = false, mapping: Boolean = false) {
        if (busy) return
        val previous = journal
        busy = true
        scope.launch {
            try {
                val restorePoint = if (batch) previous else if (mapping) undo ?: previous else null
                withContext(kotlinx.coroutines.NonCancellable) { sync(previous,next,restorePoint) }
                undo = restorePoint
                if (batch || mapping) filter=""
                if (batch) repair=next.any { journalAirport(it.from)==null || journalAirport(it.to)==null }
                if (batch) toolsOpen = false
                journal = next.sortedByDescending { it.day }
                if (batch) year = null
                message = tr("Сохранено · ", "Saved · ") + next.size
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = tr("Журнал не сохранён. Проверьте свободное место и повторите.", "The logbook was not saved. Check free space and try again.") }
            finally { busy = false }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(exportJournal(journal)) }
                }
                tr("Журнал экспортирован", "Logbook exported")
            } catch (_: java.io.IOException) { tr("Не удалось записать CSV", "Couldn't write the CSV") }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { tr("Нет доступа к файлу", "Can't access the file") }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            message = ""
            try {
                preview = withContext(Dispatchers.IO) {
                    val bytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { stream ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = stream.read(buf)
                            if (n < 0) break
                            require(out.size() + n <= 4194304)
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                    parseMyFr24(bytes.toString(Charsets.UTF_8), LocalDate.now(), journal)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = tr("Проверьте файл CSV/TXT (myFlightradar24, Flighty, byAir, OpenFlights, App in the Air) · UTF-8, до 4 МБ и 10 000 строк.", "Check the CSV/TXT file (myFlightradar24, Flighty, byAir, OpenFlights, App in the Air) · UTF-8, up to 4 MB and 10,000 rows.") }
            finally { busy = false }
        }
    }
    LaunchedEffect(flights, revision) {
        val landed = flights.mapNotNull { it.journalEntry(System.currentTimeMillis()) }.groupBy { it.route }
        val corrected = journal.map { record ->
            val actual = if (record.planned == true) landed[record.route]?.let { record.confirmedMatch(it) } else null
            if (actual == null) record else record.copy(planned = false, minutes = actual.minutes ?: record.minutes,
                delay = actual.delay, airborne = actual.airborne, observedKm = actual.observedKm,
                registration = actual.registration ?: record.registration, model = actual.model ?: record.model)
        }
        if (corrected != journal && !busy) commit(corrected)
    }
    val pictures = remember(flights) { flights.filter { it.matchedPicture != null }.associateBy { SkyGuardRepository.normalizeRegKey(it.aircraftReg.orEmpty()) } }
    val available = remember(flights, revision, journal, future) {
        val existing = journal.groupBy { it.route }
        val now = System.currentTimeMillis()
        flights.mapNotNull { if (future) it.plannedJournalEntry(now) else it.journalEntry(now) }.distinctBy { it.key }
            .filterNot { row -> existing[row.route].orEmpty().any { it.alsoMatches(row) } }
    }
    val disputedAvailable = remember(flights, revision, journal, future) {
        if (future) emptyList()
        else {
            val existing = journal.groupBy { it.route }
            val now = System.currentTimeMillis()
            flights.mapNotNull { it.disputedJournalEntry(now) }.distinctBy { it.first.key }
                .filterNot { (row, _) -> existing[row.route].orEmpty().any { it.alsoMatches(row) } }
        }
    }
    val disputedReasons = remember(disputedAvailable) { disputedAvailable.associate { it.first.key to it.second } }
    val years = remember(journal,available,disputedAvailable,future) {
        (journal.filter { (it.planned == true) == future } + available + disputedAvailable.map { it.first })
            .map { it.day.take(4) }.distinct().sortedDescending()
    }
    val current = year?.takeIf { it in years }
    val mine = remember(journal, current, future,filter) { journal.filter { it.matchesJournalQuery(filter) && (it.planned == true) == future && (current == null || it.day.startsWith(current)) }
        .let { if (future) it.reversed() else it } }
    val candidates = remember(available,current,future) { available.filter { current == null || it.day.startsWith(current) } }
    val disputedCandidates = remember(disputedAvailable,current,future) { disputedAvailable.map { it.first }.filter { current == null || it.day.startsWith(current) } }
    val sections = remember(mine,candidates,disputedCandidates,future) {
        val (imported,marked) = mine.partition { it.imported }
        listOf(
            JournalSection(tr("Из файла", "From a file"),imported),
            JournalSection(tr("Мои отметки и ручные записи", "My marks and manual entries"),marked),
            JournalSection(if (future) tr("Добавить из отслеживания", "Add from tracking") else tr("Добавить из архива", "Add from the archive"),candidates,archive = true),
            JournalSection(tr("Требуют подтверждения маршрута", "Needs route confirmation"),disputedCandidates,archive = true,requiresConfirm = true),
        ).filter { it.rows.isNotEmpty() }
    }
    var opened by rememberSaveable(current,future) { mutableStateOf("") }
    var picked by remember(candidates) { mutableStateOf(emptySet<String>()) }
    var pickedDisputed by remember(disputedCandidates) { mutableStateOf(emptySet<String>()) }
    var confirmingDisputed by remember { mutableStateOf<List<JournalLeg>?>(null) }
    var search by rememberSaveable(opened,current,future) { mutableStateOf("") }
    val matching = remember(sections,opened,search) {
        sections.firstOrNull { it.title == opened }?.rows.orEmpty().filter { it.matchesJournalQuery(search) }
    }
    var removing by remember { mutableStateOf<JournalLeg?>(null) }
    LazyColumn(modifier = Modifier.padding(padding).fillMaxSize(),
        contentPadding = PaddingValues(horizontal=16.dp,vertical=8.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(tr("Моя статистика", "My statistics"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    TextButton(onClick={toolsOpen=!toolsOpen}, shape = MaterialTheme.shapes.small) { Text(if(toolsOpen) tr("Ввод и импорт ▴", "Entry and import ▴") else tr("Ввод и импорт ▾", "Entry and import ▾")) }
                }
                if (toolsOpen) StatPanel {
                    Button(enabled = !busy && preview == null, shape = androidx.compose.material3.MaterialTheme.shapes.small, onClick = { picker.launch(arrayOf("*/*")) }) {
                        Text(if (busy) tr("Читаю файл…", "Reading file…") else tr("Импорт CSV / TXT", "Import CSV / TXT"))
                    }
                    Text(
                        tr("Поддерживаются myFlightradar24, Flighty, byAir, OpenFlights и App in the Air (формат определяется автоматически).", "Supports myFlightradar24, Flighty, byAir, OpenFlights, and App in the Air (auto-detected)."),
                        style = MaterialTheme.typography.bodySmall,
                        color = SkyTheme.colors.muted,
                    )
                    FlowRow {
                        TextButton(enabled = !busy, onClick = { target = null; editing = true }, shape = MaterialTheme.shapes.small) { Text(tr("+ Вручную", "+ Add manually")) }
                        TextButton(enabled = !busy && journal.isNotEmpty(), onClick = { exporter.launch("SkyObs-flights.csv") }, shape = MaterialTheme.shapes.small) { Text(tr("Экспорт CSV", "Export CSV")) }
                    }
                    JournalBackupPanel(journal,busy,{message=it}) { commit(it,batch=true) }
                    if (undo != null) TextButton(enabled = !busy,onClick = { confirmingUndo = true }, shape = MaterialTheme.shapes.small) { Text(tr("Отменить импорт", "Undo import")) }
                }
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatChip(tr("Прошлые", "Past"),!future) { if (future) { future = false; year = null } }
                    StatChip(tr("Будущие", "Upcoming"),future) { if (!future) { future = true; year = null } }
                    Box {
                        TextButton(onClick = { showYears = true }, shape = MaterialTheme.shapes.small) { Text((current ?: tr("Все годы", "All years")) + " ▾") }
                        DropdownMenu(expanded = showYears, onDismissRequest = { showYears = false }) {
                            (listOf<String?>(null) + years).forEach { y ->
                                DropdownMenuItem(text = { Text(y ?: tr("Все годы", "All years")) }, onClick = { year = y; showYears = false })
                            }
                        }
                    }
                    if (!future && mine.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showYearReview = true },
                            shape = androidx.compose.material3.MaterialTheme.shapes.small,
                        ) {
                            Text(tr("Обзор года · 1:1 / 9:16", "Year in Review · 1:1 / 9:16"))
                        }
                    }
                }
                OutlinedTextField(filter,{filter=it.take(96)},Modifier.fillMaxWidth(),singleLine=true,
                    label={Text(tr("Поиск в статистике", "Search statistics"))},placeholder={Text(tr("Рейс, аэропорт, модель, борт", "Flight, airport, model, aircraft"))},
                    trailingIcon={if(filter.isNotEmpty()) TextButton(onClick={filter=""}, shape = MaterialTheme.shapes.small) {Text("×")} })
                if (filter.isNotBlank()) Text(tr("В выборке · ", "Selected · ") + mine.size,color=SkyTheme.colors.accent)
                if (missing.isNotEmpty()) TextButton(onClick={repair=true}, shape = MaterialTheme.shapes.small) {Text(tr("Аэропорты без координат · ", "Airports without coordinates · ") + missing.size)}
                if (linked.isNotEmpty()) TextButton(onClick={repair=true}, shape = MaterialTheme.shapes.small) {Text(tr("Изменить привязки · ", "Edit links · ") + linked.size)}
                if (message.isNotEmpty()) Text(message, color = SkyTheme.colors.accent)
            }
        }
        item(key = "totals") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (filter.isNotBlank() && mine.isEmpty()) Text(tr("Совпадений нет. Измените запрос или год.", "No matches. Change the search or the year."))
                else JournalTotals(mine, revision, future, pictures, { repair=true }, onOpenAirport)
            }
        }
        if (sections.isNotEmpty()) item(key = "journal") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Записи журнала", "Logbook entries"), style = MaterialTheme.typography.titleMedium)
                Text(tr("В итогах только ваши отметки и импорт. Поиск внутри списка не меняет итоги.", "Totals include only your marks and imports. Searching the list doesn't change them."),
                    style = MaterialTheme.typography.bodySmall,color = SkyTheme.colors.muted)
            }
        }
        sections.forEach { (title,rows,archive,requiresConfirm) ->
            val active = title == opened
            item(key = title) {
                JournalFold(title,rows.size.toString(),active) { opened = if (active) "" else title }
            }
            if (active) {
                item(key = "filter") {
                    OutlinedTextField(search, { search = it.take(96) },Modifier.fillMaxWidth(),singleLine = true,
                        label = { Text(tr("Номер, дата, аэропорт, борт", "Number, date, airport, aircraft")) },
                        supportingText = { Text(tr("Найдено ", "Found ") + matching.size + tr(" из ", " of ") + rows.size) })
                }
                if (archive && !requiresConfirm && picked.isNotEmpty()) item(key = "applySelection") {
                    Button(enabled = !busy, onClick = { commit(journal + selectedJournalLegs(rows, picked), batch = true) }) {
                        Text(tr("Добавить выбранные", "Add selected") + " (" + picked.size + ")")
                    }
                }
                if (archive && requiresConfirm && pickedDisputed.isNotEmpty()) item(key = "applyDisputedSelection") {
                    Button(enabled = !busy, onClick = { confirmingDisputed = selectedJournalLegs(rows, pickedDisputed) }) {
                        Text(tr("Подтвердить и добавить", "Confirm and add") + " (" + pickedDisputed.size + ")")
                    }
                }
                items(matching) { row ->
                    if (archive && requiresConfirm) {
                        val reasonTag = if (disputedReasons[row.key] == "diverted") tr("Уход на запасной", "Diverted") else tr("Посадка не подтверждена", "Landing not confirmed")
                        JournalRow(row, row.key in pickedDisputed, !busy, null, subtitleOverride = reasonTag) {
                            pickedDisputed = if (row.key in pickedDisputed) pickedDisputed - row.key else pickedDisputed + row.key
                        }
                    } else if (archive) JournalRow(row,row.key in picked,!busy,null) {
                        picked = if (row.key in picked) picked - row.key else picked + row.key
                    }
                    else JournalRow(row,true,!busy,{ target = row; editing = true }) { removing = row }
                }
            }
        }
    }
    if (showYearReview && mine.isNotEmpty()) {
        val reviewRegistry = remember(mine, revision) {
            mine.flatMap { listOf(it.from, it.to) }.distinct().associateWith { journalAirport(it) }
        }
        val reviewData = remember(mine, current, reviewRegistry) {
            buildYearReviewData(mine, current ?: tr("Все годы", "All years"), reviewRegistry)
        }
        YearReviewDialog(data = reviewData, onDismiss = { showYearReview = false })
    }
    if (repair && (missing.isNotEmpty() || linked.isNotEmpty()) && !busy) JournalRepair(journal,(missing+linked).distinct(),{repair=false}) {
        repair=false
        commit(it,mapping=true)
    }
    confirmingDisputed?.let { chosen ->
        AlertDialog(
            onDismissRequest = { confirmingDisputed = null },
            title = { Text(tr("Подтвердить добавление в статистику?", "Confirm adding to statistics?")) },
            text = {
                Text(
                    tr("Выбранные рейсы не имеют подтверждённой посадки в аэропорту назначения (или был уход на запасной). Подтвердить маршрут и добавить в статистику?", "The selected flights do not have a confirmed landing at the destination (or were diverted). Confirm the route and add them to statistics?") +
                        "\n\n" + chosen.joinToString("\n") { it.label() }
                )
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    confirmingDisputed = null
                    pickedDisputed = emptySet()
                    commit(journal + chosen, batch = true)
                }, shape = MaterialTheme.shapes.small) { Text(tr("Подтвердить и добавить", "Confirm and add")) }
            },
            dismissButton = { TextButton(onClick = { confirmingDisputed = null }, shape = MaterialTheme.shapes.small) { Text(tr("Отмена", "Cancel")) } },
        )
    }
    removing?.let { row ->
        AlertDialog(onDismissRequest = { removing = null },
            title = { Text(tr("Убрать из статистики?", "Remove from statistics?")) },
            text = { Text(row.label() + if (row.planned == true) tr("\nСвязанная карточка из импорта также может быть снята с отслеживания.", "\nThe linked card from the import may also stop being tracked.") else "") },
            confirmButton = { TextButton(enabled = !busy,onClick = { removing = null; commit(journal - row) }, shape = MaterialTheme.shapes.small) { Text(tr("Убрать", "Remove")) } },
            dismissButton = { TextButton(onClick = { removing = null }, shape = MaterialTheme.shapes.small) { Text(tr("Отмена", "Cancel")) } })
    }
    preview?.let { plan ->
        ImportJournalDialog(plan,journal,{preview=null}) { next ->
            preview = null
            commit(next,true)
        }
    }
    if (editing) EditJournal(target,journal,{editing=false}) { row ->
        editing = false
        future = row.planned == true
        commit(journal.filterNot { it == target } + row)
    }
    if (confirmingUndo) AlertDialog(onDismissRequest = {confirmingUndo=false},
        title = { Text(tr("Вернуть журнал до импорта?", "Restore the logbook from before the import?")) },
        text = {
            Column {
                Text(tr("Выберите часть журнала. Восстановление планов затронет добавленные импортом карточки. Отмена доступна один раз.", "Choose a part of the logbook. Restoring plans affects cards added by the import. You can undo only once."))
                undo?.let { before ->
                    listOf(false, true).forEach { plans ->
                        val restored = restorePeriod(journal, before, plans)
                        if (restored.toSet() != journal.toSet()) {
                            TextButton(enabled = !busy, onClick = { confirmingUndo = false; commit(restored) }, shape = MaterialTheme.shapes.small) {
                                Text(if (plans) tr("Только планы", "Plans only") else tr("Только историю", "History only"))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { confirmingUndo=false; undo?.let { commit(it) } }, shape = MaterialTheme.shapes.small) { Text(tr("Вернуть всё", "Restore all")) } },
        dismissButton = { TextButton(onClick = {confirmingUndo=false}, shape = MaterialTheme.shapes.small) { Text(tr("Отмена", "Cancel")) } })
}

internal fun JournalLeg.label() = listOfNotNull(day, clock, number.takeIf { it.isNotBlank() }, "$from → $to").joinToString(" · ")

@Composable
private fun JournalRow(row: JournalLeg, selected: Boolean, enabled: Boolean, edit: (() -> Unit)?, subtitleOverride: String? = null, onClick: () -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(selected, onCheckedChange = { onClick() }, enabled = enabled)
        Column {
            Text(row.label())
            row.diversionNotice()?.let { notice ->
                Text(notice, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.warn)
            }
            Text(subtitleOverride ?: when {
                row.planned == true && row.timeWarning() -> tr("Длительность отличается · для отслеживания выбраны местные часы", "The duration differs · local times are used for tracking")
                row.planned == true && row.trackingFlight() == null -> tr("Уточните номер, дату и время для отслеживания", "Add the number, date and time to track this flight")
                row.manual == true -> tr("Вручную", "Added manually")
                row.imported -> row.importSource ?: "myFlightradar24"
                else -> tr("Моя статистика", "My statistics")
            }, style = MaterialTheme.typography.bodySmall)
            if (edit != null) TextButton(enabled = enabled,onClick = edit, shape = MaterialTheme.shapes.small) { Text(tr("Изменить", "Edit")) }
        }
    }
}

@Composable
private fun JournalTotals(mine: List<JournalLeg>, revision: Any?, future: Boolean, pictures: Map<String, TrackedFlight>, repair: () -> Unit, onOpenAirport: ((String) -> Unit)? = null) {
    val codes = remember(mine) { mine.flatMap { listOf(it.from, it.to) }.distinct().sorted() }
    val topAirports = remember(mine) {
        mine.flatMap { listOf(it.from, it.to) }
            .filter { it.length == 3 }
            .groupingBy { it.uppercase() }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(8)
    }
    val registry = remember(codes, revision) { codes.associateWith(::journalAirport) }
    val airports = registry.values.filterNotNull()
    val countries = airports.map { it.country }.filter { it.isNotBlank() }.distinct().sorted()
    if (mine.isEmpty()) {
        Text(if(future) tr("Планы появятся после подтверждения будущих рейсов.", "Plans appear once you confirm upcoming flights.") else tr("Ваша карта начнётся с первого перелёта. Выберите рейс из архива или откройте «Данные» для импорта CSV.", "Your map starts with your first flight. Choose a flight from the archive, or open Data to import a CSV."))
        return
    }
    val distances = remember(mine, registry) { mine.mapNotNull { row ->
        val a = registry[row.from]
        val b = registry[row.to]
        row.km ?: if (a != null && b != null) haversineKm(a.lat,a.lon,b.lat,b.lon) else null
    } }
    ProfileHeader(mine, distances, countries.size, codes.size, future, countryCodes = countries)
    if (onOpenAirport != null && topAirports.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            topAirports.forEach { (code, count) ->
                StatChip("$code · $count", false) { onOpenAirport(code) }
            }
        }
    }
    ProfileMap(mine,registry,distances,repair)
    val comparison=remember(mine){mine.groupBy { it.day.take(4) }.toSortedMap(reverseOrder())}
    if(comparison.size>1) StatPanel {
        var expanded by rememberSaveable { mutableStateOf(false) }
        JournalFold(tr("Сравнение по годам", "Compare years"),comparison.size.toString(),expanded){expanded=!expanded}
        var selectedYears by remember(comparison){mutableStateOf(emptyList<String>())}
        if(expanded) FlowRow { comparison.keys.forEach { y ->
            StatChip(y,y in selectedYears){selectedYears=if(y in selectedYears)selectedYears-y else (selectedYears+y).takeLast(2)}
        } }
        val visible=comparison.filterKeys{!expanded||selectedYears.isEmpty()||it in selectedYears}
        val peak=visible.values.maxOf { it.size }
        visible.entries.take(if(expanded)visible.size else 3).forEach { (year,rows) ->
            val minutes=rows.mapNotNull { it.minutes?.takeIf { m -> m in 1..1440 } }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(year,color=SkyTheme.colors.accent)
                Text(tr("Рейсов · ", "Flights · ")+rows.size)
                Text(if(minutes.isEmpty()) "—" else profileTime(minutes.sumOf { it.toLong() }))
            }
            LinearProgressIndicator(progress={rows.size.toFloat()/peak},modifier=Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall),
                color=if(rows.size==peak)SkyTheme.colors.warn else SkyTheme.colors.accent)
            if(minutes.size!=rows.size)Text(tr("Время известно · ", "Time known · ")+minutes.size+tr(" из ", " of ")+rows.size,style=MaterialTheme.typography.bodySmall)
        }
    }
    JournalAnalytics(mine,registry,distances,future,pictures)
}
