package com.skyguard.flight

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun JournalRepair(journal: List<JournalLeg>, missing: List<String>, close: () -> Unit, apply: (List<JournalLeg>) -> Unit) {
    val saved = remember(journal) { journal.flatMap { listOfNotNull(it.sourceFrom?.let { s -> s to it.from },it.sourceTo?.let { s -> s to it.to }) }.toMap() }
    var selected by remember { mutableStateOf(missing.firstOrNull()) }
    var links by remember { mutableStateOf(emptyMap<String,String>()) }
    var query by remember(selected) { mutableStateOf("") }
    val found by produceState(emptyList<AirportEntry>(),query) {
        value = emptyList()
        val text = query.trim()
        if (text.length >= 2) value = withContext(Dispatchers.Default) {
            AviationRegistry.searchAirports(text,true).filter { it.lookupCode.isNotBlank() }.take(15)
        }
    }
    val next = remember(journal,links) { runCatching { remapJournal(journal,links) }.getOrNull() }
    AlertDialog(onDismissRequest=close,title={ Text("Привязки аэропортов") },text={
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text("Выберите код и найдите аэропорт. Привязка изменит все его записи в журнале.",style=MaterialTheme.typography.bodySmall)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                items(missing) { code ->
                    StatChip(code + ((links[code] ?: saved[code])?.let { " → $it" } ?: ""),code==selected) { selected=code }
                }
            }
            val current = selected
            if (current != null) {
                val examples = remember(current,journal) { journal.filter { (it.sourceFrom ?: it.from)==current || (it.sourceTo ?: it.to)==current } }
                Text("Рейсов · " + examples.size + "  " + examples.firstOrNull()?.label().orEmpty(),style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(query,{ query=it.take(64) },Modifier.fillMaxWidth(),singleLine=true,label={ Text("Город, IATA или ICAO") })
                LazyColumn(Modifier.weight(1f,fill=false).heightIn(max=190.dp)) {
                    items(found) { port ->
                        TextButton(onClick={
                            links=links + (current to port.lookupCode)
                            query=""
                            selected=missing.firstOrNull { it !in links } ?: current
                        }) { Text(port.lookupCode+" · "+port.nameEn+" · "+port.country) }
                    }
                }
                if (current in links) TextButton(onClick={links=links-current}) { Text("Отменить изменение") }
                else if (current in saved) TextButton(onClick={links=links+(current to current)}) { Text("Снять привязку") }
                val conflict = next?.firstOrNull { (it.sourceFrom==current || it.sourceTo==current) && it.csvMinutes!=null && it.minutes!=it.csvMinutes }
                if (conflict!=null) Text(conflict.day+" · CSV "+conflict.csvMinutes+" мин · по часам "+conflict.minutes+" мин")
            }
            if (next==null) Text("Появится дубль или одинаковые аэропорты. Измените привязку.",color=MaterialTheme.colorScheme.error)
            else if (links.isNotEmpty()) Text("Изменится длительность · " + journal.indices.count { journal[it].minutes!=next[it].minutes } +
                ". Расстояния пересчитаются.",style=MaterialTheme.typography.bodySmall)
        }
    },confirmButton={TextButton(enabled=next!=null && links.isNotEmpty(),onClick={next?.let(apply)}) { Text("Применить") }},
        dismissButton={TextButton(onClick=close) { Text("Позже") }})
}

@Composable
internal fun RegistrationFlights(tail: String, rows: List<JournalLeg>, all:Boolean=false, close: () -> Unit) {
    val legs = remember(tail,rows) { rows.filter { all || registrationKey(it.registration)==tail }.sortedWith(compareBy({it.day},{it.clock})) }
    AlertDialog(onDismissRequest=close,title={Text(tail+" · "+legs.size)},text={
        LazyColumn(Modifier.heightIn(max=420.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            items(legs) { leg ->
                Column {
                    Text(leg.from+" → "+leg.to+"  "+leg.number,color=profileIce)
                    Text(listOfNotNull(leg.day,leg.clock,leg.model).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                }
            }
        }
    },confirmButton={TextButton(onClick=close){Text("Закрыть")}})
}
