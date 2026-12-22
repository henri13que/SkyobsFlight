package com.skyguard.flight

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
    val selection = preview.all.filterNot { it.key in excluded }
    val chosen = remember { mutableStateMapOf<JournalLeg,JournalLeg>() }
    val history = planJournal(journal,selection,false,historyMode,chosen)
    val plans = planJournal(journal,selection,true,futureMode ?: JournalMode.SKIP,chosen)
    val rows = if (step == 0) past else future
    val mode = if (step == 0) historyMode else futureMode
    val visible = remember(rows,query,rowsOpen) { if (rowsOpen) rows.filter { it.matchesJournalQuery(query) } else emptyList() }
    val count = rows.count { it.key !in excluded }
    fun change(v: JournalMode) { if (step == 0) historyMode = v else futureMode = v }
    fun summary(p: JournalChange) = "Новых " + p.added + " · обновить " + p.updated + " · убрать " + p.removed
    val invalid = (historyMode == JournalMode.REPLACE && selection.none { it.planned != true }) ||
        (futureMode == JournalMode.REPLACE && selection.none { it.planned == true })
    val changed = listOf(history,plans).any { it.added + it.removed + it.updated > 0 }
    AlertDialog(onDismissRequest = close, title = { Text(when(step) {
        0 -> "Прошлые · " + past.size
        1 -> "Будущие · " + future.size
        else -> "Проверка импорта"
    }) }, text = {
        LazyColumn(Modifier.heightIn(max = 390.dp), state = key(step) { rememberLazyListState() }) {
            if (step == 2) {
                item {
                    Text("Прошлые", style = MaterialTheme.typography.titleMedium)
                    Text(summary(history))
                    Text("Будущие", style = MaterialTheme.typography.titleMedium)
                    Text(summary(plans))
                    val combined = history.next + plans.next
                    val missing = remember(combined) { combined.flatMap { listOf(it.from,it.to) }.distinct().filter { journalAirport(it)==null } }
                    Text("Без координат в журнале · "+missing.size+"  "+missing.take(8).joinToString())
                    Text("Пропущено строк · " + preview.skipped)
                    if (listOf(historyMode,futureMode).any { it==JournalMode.ADD || it==JournalMode.FILL })
                        Text("В существующих записях появятся модели · "+(plans.models+history.models)+" · регистрации · "+(plans.tails+history.tails))
                    val conflicts = history.conflicts + plans.conflicts
                    if (conflicts.isNotEmpty()) Text("Спорных строк · "+conflicts.size+". Выберите запись для заполнения пустых полей или оставьте без изменений.",color=profileGold)
                    if (futureMode == JournalMode.ADD || futureMode == JournalMode.REPLACE) {
                        val missing = selection.count { it.planned == true && it.trackingFlight() == null }
                        Text("Будущие рейсы с номером и временем попадут в отслеживание. Без достаточных данных · $missing.")
                        if (plans.removed > 0) Text("Устаревшие планы, добавленные импортом, будут сняты с отслеживания. Закреплённые рейсы и рейсы поездок сохранятся.")
                    }
                    if (invalid) Text("Для замены выберите хотя бы одну строку или пропустите раздел.")
                    else if (!changed) Text("Изменений нет.")
                }
                items((history.conflicts + plans.conflicts).entries.toList()) { (source,targets) ->
                    Text("CSV · "+source.label()+" "+source.model.orEmpty()+" "+source.registration.orEmpty())
                    targets.forEach { dest ->
                        TextButton(onClick={
                            if (chosen[source]==dest) chosen.remove(source)
                            else {
                                chosen.entries.firstOrNull { it.value==dest }?.key?.let { chosen.remove(it) }
                                chosen[source]=dest
                            }
                        }) { Text((if(chosen[source]==dest) "✓ " else "Дополнить · ")+dest.label()) }
                    }
                }
            } else {
                item {
                    if (step == 1) {
                        Text("Будущие планы из файла актуальны?")
                        Row {
                            TextButton(onClick = { change(JournalMode.SKIP) }) { Text(if (mode == JournalMode.SKIP) "✓ Нет" else "Нет") }
                            TextButton(onClick = { change(JournalMode.ADD) }) { Text(if (mode != null && mode != JournalMode.SKIP) "✓ Да" else "Да") }
                        }
                    }
                    if (step == 0 || mode != null && mode != JournalMode.SKIP) {
                        Row {
                            TextButton(onClick = { change(JournalMode.ADD) }) { Text(if (mode == JournalMode.ADD) "✓ Дополнить" else "Дополнить") }
                            TextButton(onClick = { change(JournalMode.REPLACE) }) { Text(if (mode == JournalMode.REPLACE) "✓ Заменить" else "Заменить") }
                        }
                        TextButton(onClick = { change(JournalMode.FILL) }) { Text(if (mode == JournalMode.FILL) "✓ Только обогатить" else "Только обогатить") }
                        if (step == 0) TextButton(onClick = { change(JournalMode.SKIP) }) { Text(if (mode == JournalMode.SKIP) "✓ Пропустить" else "Пропустить") }
                    }
                    if (mode == JournalMode.FILL) Text("Только пустые поля совпавших рейсов. Без добавления и удаления.",style=MaterialTheme.typography.bodySmall)
                    if (mode == JournalMode.ADD) Text("Заполним пустые поля совпавших рейсов. Существующие значения останутся.",style=MaterialTheme.typography.bodySmall)
                    if (mode == JournalMode.REPLACE) Text("Останутся выбранные строки файла и ваши ручные отметки. Остальные импортированные записи этого раздела будут удалены.", color = MaterialTheme.colorScheme.error)
                    if (mode == JournalMode.SKIP) Text("Существующие записи не изменятся.")
                    if (mode != null && mode != JournalMode.SKIP) {
                        Text(summary(if (step == 0) history else plans))
                        val warnings = rows.count { it.key !in excluded && it.timeWarning() }
                        if (warnings > 0) Text("Проверьте длительность · " + warnings, color = profileGold)
                        Spacer(Modifier.height(8.dp))
                        JournalFold("Рейсы из файла","$count / " + rows.size,rowsOpen) { rowsOpen = !rowsOpen }
                        if (rowsOpen) {
                            OutlinedTextField(query, { query = it.take(96) },Modifier.fillMaxWidth(),singleLine = true,
                                label = { Text("Номер, дата или аэропорт") })
                            val allOff = visible.all { it.key in excluded }
                            TextButton(enabled = visible.isNotEmpty(),onClick = {
                                visible.forEach { if (allOff) excluded.remove(it.key) else excluded[it.key] = true }
                            }) { Text((if (allOff) "Выбрать" else "Снять") + " · " + visible.size) }
                        }
                    }
                }
                if (mode != null && mode != JournalMode.SKIP && rowsOpen) items(visible) { row ->
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(row.key !in excluded, onCheckedChange = { if (it) excluded.remove(row.key) else excluded[row.key] = true })
                        Text(row.label() + if (row.timeWarning()) " · CSV "+row.minutes+" мин · по часам "+row.trackingFlight()?.scheduledFlightMinutes+" мин" else "", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }, confirmButton = {
        TextButton(enabled = if (step == 2) changed && !invalid else step == 0 || mode != null || future.isEmpty(),
            onClick = { if (step == 2) apply(history.next + plans.next)
                else step = if (step == 0 && future.isNotEmpty()) 1 else 2 }) {
            Text(if (step == 2) "Применить" else "Далее")
        }
    }, dismissButton = {
        Row {
            if (step > 0 && (past.isNotEmpty() || step == 2 && future.isNotEmpty())) TextButton(onClick = {
                step = if (step == 2 && future.isNotEmpty()) 1 else 0
            }) { Text("Назад") }
            TextButton(onClick = close) { Text("Отмена") }
        }
    })
}

@Composable
internal fun EditJournal(row: JournalLeg?, old: List<JournalLeg>, close: () -> Unit, save: (JournalLeg) -> Unit) {
    val labels = listOf("Дата ГГГГ-ММ-ДД","Откуда · IATA","Куда · IATA","Номер","Вылет ЧЧ:ММ","Минут в пути","Авиакомпания","Модель","Регистрация","Место · тип","Класс")
    val fields = remember { mutableStateListOf(row?.day ?: LocalDate.now().toString(),row?.from.orEmpty(),row?.to.orEmpty(),
        row?.number.orEmpty(),row?.clock.orEmpty(),row?.minutes?.toString().orEmpty(),row?.airline.orEmpty(),row?.model.orEmpty(),
        row?.registration.orEmpty(),row?.seat.orEmpty(),row?.cabin.orEmpty()) }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text(if (row == null) "Добавить перелёт" else "Изменить перелёт") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            if (row!=null) {
                Text(if(row.manual==true) "Ручная запись или правка" else if(row.imported) "Импорт CSV" else "Из архива")
                Text(listOfNotNull(row.equipmentCode,row.airlineCodes,row.arrivalClock?.let { "Прилёт $it" },
                    row.seatNumber?.let { "Место $it" },row.reason?.let { "Цель $it" },row.note,
                    row.csvMinutes?.let { "Исходная длительность $it мин" },
                    row.sourceFrom?.let { "$it → "+row.from },row.sourceTo?.let { "$it → "+row.to }).joinToString(" · "))
                Text("ID вылета / прилёта / компании / ВС · "+listOf(row.depId,row.arrId,row.airlineId,row.aircraftId).joinToString(" / ") { it ?: "—" },style=MaterialTheme.typography.bodySmall)
                Text("Код типа и вариант модели не определяют схему салона.",style=MaterialTheme.typography.bodySmall)
            }
            labels.forEachIndexed { i,name -> OutlinedTextField(fields[i],{ fields[i] = it.take(96) },singleLine = true,label = { Text(name) }) }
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
                    observedKm = row.observedKm, km = row.km) else entry
            }
            result.onSuccess(save).onFailure { error = "Проверьте дату, коды, время и повторы." }
        }) { Text("Сохранить") } }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}
