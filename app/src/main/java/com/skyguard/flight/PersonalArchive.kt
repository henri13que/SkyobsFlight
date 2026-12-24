package com.skyguard.flight

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private data class JournalSection(val title: String,val rows: List<JournalLeg>,val archive: Boolean = false)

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
        mutableStateOf(prefs.getStringSet("journal", emptySet()).orEmpty().mapNotNull { json ->
            runCatching { gson.fromJson(json, JournalLeg::class.java) }.getOrNull()
        }.sortedByDescending { it.day })
    }
    var year by rememberSaveable { mutableStateOf<String?>(null) }
    var showYears by remember { mutableStateOf(false) }
    var toolsOpen by rememberSaveable { mutableStateOf(journal.isEmpty()) }
    var preview by remember { mutableStateOf<JournalPreview?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val revision by AviationRegistry.airportRevision.collectAsState()
    val scope = rememberCoroutineScope()
    var undo by remember { mutableStateOf(prefs.getStringSet("beforeImport",null)?.map { gson.fromJson(it,JournalLeg::class.java) }) }
    var future by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<JournalLeg?>(null) }
    var confirmingUndo by remember { mutableStateOf(false) }
    var repair by remember { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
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
                message = "Сохранено · " + next.size
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { message = "Журнал не сохранён. Проверьте свободное место и повторите." }
            finally { busy = false }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(exportJournal(journal)) }
                }
                "Журнал экспортирован"
            } catch (_: java.io.IOException) { "Не удалось записать CSV" }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { "Нет доступа к файлу" }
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
            catch (_: Exception) { message = "Проверьте CSV myFlightradar24 · UTF-8, до 4 МБ и 10 000 строк." }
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
    val available = remember(flights, revision, journal) {
        val existing = journal.groupBy { it.route }
        val now = System.currentTimeMillis()
        flights.mapNotNull { it.journalEntry(now) }.distinctBy { it.key }
            .filterNot { row -> existing[row.route].orEmpty().any { it.alsoMatches(row) } }
    }
    val years = remember(journal,available,future) {
        (journal.filter { (it.planned == true) == future } + if (future) emptyList() else available)
            .map { it.day.take(4) }.distinct().sortedDescending()
    }
    val current = year?.takeIf { it in years }
    val mine = remember(journal, current, future,filter) { journal.filter { it.matchesJournalQuery(filter) && (it.planned == true) == future && (current == null || it.day.startsWith(current)) }
        .let { if (future) it.reversed() else it } }
    val candidates = remember(available,current,future) { if (future) emptyList() else available.filter { current == null || it.day.startsWith(current) } }
    val sections = remember(mine,candidates) {
        val (imported,marked) = mine.partition { it.imported }
        listOf(JournalSection("Из файла",imported), JournalSection("Мои отметки и ручные записи",marked),
            JournalSection("Добавить из архива",candidates,archive = true)).filter { it.rows.isNotEmpty() }
    }
    var opened by rememberSaveable(current,future) { mutableStateOf("") }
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
                    Text("Моя статистика",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    TextButton(onClick={toolsOpen=!toolsOpen}) { Text(if(toolsOpen) "Данные ▴" else "Данные ▾") }
                }
                if (toolsOpen) StatPanel {
                    Button(enabled = !busy && preview == null, shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp), onClick = { picker.launch(arrayOf("*/*")) }) {
                        Text(if (busy) "Читаю CSV…" else "Импорт myFlightradar24")
                    }
                    FlowRow {
                        TextButton(enabled = !busy, onClick = { target = null; editing = true }) { Text("+ Вручную") }
                        TextButton(enabled = !busy && journal.isNotEmpty(), onClick = { exporter.launch("SkyObs-flights.csv") }) { Text("Экспорт CSV") }
                    }
                    JournalBackupPanel(journal,busy,{message=it}) { commit(it,batch=true) }
                    if (undo != null) TextButton(enabled = !busy,onClick = { confirmingUndo = true }) { Text("Отменить импорт") }
                }
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatChip("Прошлые",!future) { if (future) { future = false; year = null } }
                    StatChip("Будущие",future) { if (!future) { future = true; year = null } }
                    Box {
                        TextButton(onClick = { showYears = true }) { Text((current ?: "Все годы") + " ▾") }
                        DropdownMenu(expanded = showYears, onDismissRequest = { showYears = false }) {
                            (listOf<String?>(null) + years).forEach { y ->
                                DropdownMenuItem(text = { Text(y ?: "Все годы") }, onClick = { year = y; showYears = false })
                            }
                        }
                    }
                }
                OutlinedTextField(filter,{filter=it.take(96)},Modifier.fillMaxWidth(),singleLine=true,
                    label={Text("Поиск в статистике")},placeholder={Text("Рейс, аэропорт, модель, борт")},
                    trailingIcon={if(filter.isNotEmpty()) TextButton(onClick={filter=""}) {Text("×")} })
                if (filter.isNotBlank()) Text("В выборке · " + mine.size,color=profileIce)
                if (missing.isNotEmpty()) TextButton(onClick={repair=true}) {Text("Аэропорты без координат · " + missing.size)}
                if (linked.isNotEmpty()) TextButton(onClick={repair=true}) {Text("Изменить привязки · " + linked.size)}
                if (message.isNotEmpty()) Text(message, color = profileIce)
            }
        }
        item(key = "totals") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (filter.isNotBlank() && mine.isEmpty()) Text("Совпадений нет. Измените запрос или год.")
                else JournalTotals(mine, revision, future, pictures, { repair=true }, onOpenAirport)
            }
        }
        if (sections.isNotEmpty()) item(key = "journal") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Записи журнала", style = MaterialTheme.typography.titleMedium)
                Text("В итогах только ваши отметки и импорт. Поиск внутри списка не меняет итоги.",
                    style = MaterialTheme.typography.bodySmall,color = profileMuted)
            }
        }
        sections.forEach { (title,rows,archive) ->
            val active = title == opened
            item(key = title) {
                JournalFold(title,rows.size.toString(),active) { opened = if (active) "" else title }
            }
            if (active) {
                item(key = "filter") {
                    OutlinedTextField(search, { search = it.take(96) },Modifier.fillMaxWidth(),singleLine = true,
                        label = { Text("Номер, дата, аэропорт, борт") },
                        supportingText = { Text("Найдено " + matching.size + " из " + rows.size) })
                }
                items(matching) { row ->
                    if (archive) JournalRow(row,false,!busy,null) { commit(journal + row) }
                    else JournalRow(row,true,!busy,{ target = row; editing = true }) { removing = row }
                }
            }
        }
    }
    if (repair && (missing.isNotEmpty() || linked.isNotEmpty()) && !busy) JournalRepair(journal,(missing+linked).distinct(),{repair=false}) {
        repair=false
        commit(it,mapping=true)
    }
    removing?.let { row ->
        AlertDialog(onDismissRequest = { removing = null },
            title = { Text("Убрать из статистики?") },
            text = { Text(row.label() + if (row.planned == true) "\nСвязанная карточка из импорта также может быть снята с отслеживания." else "") },
            confirmButton = { TextButton(enabled = !busy,onClick = { removing = null; commit(journal - row) }) { Text("Убрать") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Отмена") } })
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
        title = { Text("Вернуть журнал до импорта?") },
        text = {
            Column {
                Text("Выберите часть журнала. Восстановление планов затронет добавленные импортом карточки. Отмена доступна один раз.")
                undo?.let { before ->
                    listOf(false, true).forEach { plans ->
                        val restored = restorePeriod(journal, before, plans)
                        if (restored.toSet() != journal.toSet()) {
                            TextButton(enabled = !busy, onClick = { confirmingUndo = false; commit(restored) }) {
                                Text(if (plans) "Только планы" else "Только историю")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { confirmingUndo=false; undo?.let { commit(it) } }) { Text("Вернуть всё") } },
        dismissButton = { TextButton(onClick = {confirmingUndo=false}) { Text("Отмена") } })
}

internal fun JournalLeg.label() = listOfNotNull(day, clock, number.takeIf { it.isNotBlank() }, "$from → $to").joinToString(" · ")

@Composable
private fun JournalRow(row: JournalLeg, selected: Boolean, enabled: Boolean, edit: (() -> Unit)?, onClick: () -> Unit) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Checkbox(selected, onCheckedChange = { onClick() }, enabled = enabled)
        Column {
            Text(row.label())
            Text(when {
                row.planned == true && row.timeWarning() -> "Длительность отличается · для отслеживания выбраны местные часы"
                row.planned == true && row.trackingFlight() == null -> "Уточните номер, дату и время для отслеживания"
                row.manual == true -> "Вручную"
                row.imported -> "myFlightradar24"
                else -> "Моя статистика"
            }, style = MaterialTheme.typography.bodySmall)
            if (edit != null) TextButton(enabled = enabled,onClick = edit) { Text("Изменить") }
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
        Text(if(future) "Планы появятся после подтверждения будущих рейсов." else "Ваша карта начнётся с первого перелёта. Выберите рейс из архива или откройте «Данные» для импорта CSV.")
        return
    }
    val distances = remember(mine, registry) { mine.mapNotNull { row ->
        val a = registry[row.from]
        val b = registry[row.to]
        row.km ?: if (a != null && b != null) haversineKm(a.lat,a.lon,b.lat,b.lon) else null
    } }
    ProfileHeader(mine,distances,countries.size,codes.size,future)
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
        JournalFold("Сравнение по годам",comparison.size.toString(),expanded){expanded=!expanded}
        var selectedYears by remember(comparison){mutableStateOf(emptyList<String>())}
        if(expanded) FlowRow { comparison.keys.forEach { y ->
            StatChip(y,y in selectedYears){selectedYears=if(y in selectedYears)selectedYears-y else (selectedYears+y).takeLast(2)}
        } }
        val visible=comparison.filterKeys{!expanded||selectedYears.isEmpty()||it in selectedYears}
        val peak=visible.values.maxOf { it.size }
        visible.entries.take(if(expanded)visible.size else 3).forEach { (year,rows) ->
            val minutes=rows.mapNotNull { it.minutes }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(year,color=profileIce)
                Text("Рейсов · "+rows.size)
                Text(if(minutes.isEmpty()) "—" else profileTime(minutes.sumOf { it.toLong() }))
            }
            LinearProgressIndicator(progress={rows.size.toFloat()/peak},modifier=Modifier.fillMaxWidth(),
                color=if(rows.size==peak)profileGold else profileIce)
            if(minutes.size!=rows.size)Text("Время известно · "+minutes.size+" из "+rows.size,style=MaterialTheme.typography.bodySmall)
        }
    }
    JournalAnalytics(mine,registry,distances,future,pictures)
}
