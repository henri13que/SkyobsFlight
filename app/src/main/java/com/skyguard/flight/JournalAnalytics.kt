package com.skyguard.flight

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.skyguard.flight.ui.CarrierLogo

@Composable
internal fun JournalAnalytics(mine: List<JournalLeg>, registry: Map<String, AirportEntry?>, distances: List<Int>, future: Boolean, pictures: Map<String,TrackedFlight>) {
    val context = LocalContext.current
    val records = remember(mine) { mine.filter { (it.minutes ?: 0) > 0 }.sortedBy { it.minutes } }
    val regs = remember(mine) { mine.mapNotNull { registrationKey(it.registration) }.groupingBy { it }.eachCount() }
    val air = remember(mine, future) { if (future) emptyList() else mine.mapNotNull { it.airborne } }
    val observed = remember(mine, future) { if (future) emptyList() else mine.mapNotNull { it.observedKm } }
    if (records.isNotEmpty() || air.isNotEmpty() || observed.isNotEmpty()) StatPanel {
        Text(if (future) "Длительность по плану" else "Время в пути", style = MaterialTheme.typography.titleMedium)
        if (records.isNotEmpty()) {
            Text("По длительности журнала · "+profileTime(records.sumOf { it.minutes!!.toLong() }),color=profileIce)
            val average = records.sumOf { it.minutes!!.toLong() } / records.size
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(profileTime(average),color = profileIce,style = MaterialTheme.typography.headlineSmall)
                    Text("В среднем",style = MaterialTheme.typography.bodySmall,color = profileMuted)
                }
                Text("Учтено " + records.size + " из " + mine.size, style = MaterialTheme.typography.labelMedium,color = profileMuted)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RecordTile(if (records.size == 1) "Перелёт" else "Самый долгий", records.last(), profileGold)
                if (records.size > 1) RecordTile("Самый короткий",records.first(),profileIce)
            }
        }
        if (air.isNotEmpty() || observed.isNotEmpty()) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (air.isNotEmpty()) StatValue(profileTime(air.sumOf { it.toLong() }),"В воздухе · " + air.size + " из " + mine.size)
            if (observed.isNotEmpty()) StatValue("%,d км".format(observed.sumOf { it.toLong() }),
                "Участки OpenSky · рейсов " + observed.size,profileIce)
        }
    }
    val delays = remember(mine, future) { if (future) emptyList() else mine.mapNotNull { it.delay } }
    if (delays.isNotEmpty()) StatPanel {
        Text("Прибытие · " + delays.size + " из " + mine.size,style = MaterialTheme.typography.titleMedium)
        val groups = listOf(Triple("Раньше",delays.count { it < 0 },Color(0xFF6EDDB4)),
            Triple("0–14 мин",delays.count { it in 0..14 },profileIce),
            Triple("От 15 мин",delays.count { it >= 15 },profileGold))
        Row(Modifier.fillMaxWidth().height(6.dp),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            groups.forEach { (_,n,tint) -> if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(tint)) }
        }
        Row { groups.forEach { (label,n,tint) -> StatValue(n.toString(), label, tint) } }
    }
    ProfileFleet(mine)
    var grouping by rememberSaveable { mutableStateOf(false) }
    var drill by remember(mine) { mutableStateOf<Pair<String,List<JournalLeg>>?>(null) }
    drill?.let { RegistrationFlights(it.first,it.second,true) { drill=null } }
    val ranks = remember(mine, registry, regs,grouping) {
        val items = listOf(
            "Аэропорты" to mine.flatMap { listOf(it.from,it.to) },
            "Модели" to mine.mapNotNull { it.model?.takeIf(String::isNotBlank) },
            "Маршруты" to mine.map { it.from + " → " + it.to },
            "Авиакомпании" to mine.mapNotNull { journalCarrier(it,grouping) },
            "Страны" to mine.flatMap { listOf(it.from,it.to) }.mapNotNull { registry[it]?.country?.takeIf { name -> name.isNotBlank() } },
            "Борта" to mine.mapNotNull { registrationKey(it.registration) },
            "Повторные борта" to mine.mapNotNull { registrationKey(it.registration) }.filter { regs.getValue(it) > 1 },
            "По годам" to mine.map { it.day.take(4) },
            "По месяцам" to mine.map { it.day.take(7) },
            "Классы · код CSV" to mine.mapNotNull { it.cabin },
            "Места · код CSV" to mine.mapNotNull { it.seat }
        )
        items.filter { it.second.isNotEmpty() }.associate { (k,v) -> k to v.groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String,Int>> { it.value }.thenBy { it.key }) }
    }
    if (ranks.isNotEmpty()) StatPanel {
        var selected by rememberSaveable(mine) { mutableStateOf("Аэропорты") }
        var expanded by remember { mutableStateOf(false) }
        val title = selected.takeIf { it in ranks } ?: ranks.keys.first()
        val data = ranks.getValue(title)
        var page by rememberSaveable(mine,title,grouping) { mutableIntStateOf(0) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Рейтинг",style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f),contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = { expanded = true }) {
                    Text(title + " · " + data.size)
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = expanded,onDismissRequest = { expanded = false }) {
                    ranks.forEach { (category,items) ->
                        DropdownMenuItem(text = { Text(category + " · " + items.size) },onClick = {
                            selected = category
                            expanded = false
                        })
                    }
                }
            }
        }
        if (title=="Авиакомпании") FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            StatChip("Перевозчики",!grouping) { grouping=false }
            StatChip("Группы",grouping) { grouping=true }
        }
        Text("Нажмите на строку, чтобы увидеть рейсы и даты",color=profileMuted,style=MaterialTheme.typography.bodySmall)
        if (title == "Страны" || title == "Аэропорты")
            Text("Вылеты и прилёты",style = MaterialTheme.typography.bodySmall,color = profileMuted)
        val first = (page * 5).takeIf { it in data.indices } ?: 0
        data.drop(first).take(5).forEachIndexed { index,(key,n) ->
            val airline = if (title == "Авиакомпании" && key.length in 2..3) AviationRegistry.findAirline(key) else null
            val label = when (title) {
                "Аэропорты" -> listOfNotNull(key,registry[key]?.let { it.cityRu.ifBlank { it.cityEn } }?.takeIf(String::isNotBlank)).joinToString(" · ")
                "Страны" -> if (key.matches(Regex("[A-Za-z]{2}"))) java.util.Locale.Builder().setRegion(key).build().getDisplayCountry(java.util.Locale.forLanguageTag("ru")) else key
                else -> airline?.nameEn?.takeIf(String::isNotBlank) ?: key
            }
            Column(Modifier.clickable {
                drill=label to mine.filter { row ->
                    when(title){
                        "Аэропорты"->row.from==key||row.to==key
                        "Страны"->registry[row.from]?.country==key||registry[row.to]?.country==key
                        "Модели"->row.model==key
                        "Маршруты"->row.from+" → "+row.to==key
                        "Авиакомпании"->journalCarrier(row,grouping)==key
                        "По годам","По месяцам"->row.day.startsWith(key)
                        "Классы · код CSV"->row.cabin==key
                        "Места · код CSV"->row.seat==key
                        else->registrationKey(row.registration)==key
                    }
                }
            }.heightIn(min=48.dp),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = Alignment.CenterVertically) {
                    Text((first + index + 1).toString().padStart(2,'0'),color = profileMuted,style = MaterialTheme.typography.labelSmall)
                    if (airline != null) CarrierLogo(airline.iata,null,MaterialTheme.colorScheme.primary)
                    Text(label,Modifier.weight(1f),style = MaterialTheme.typography.bodyMedium)
                    Text(n.toString(),color = if (first + index == 0) profileGold else profileIce,style = MaterialTheme.typography.titleSmall)
                }
                if (title == "Борта" || title == "Повторные борта") pictures[SkyGuardRepository.normalizeRegKey(key)]?.let {
                    com.skyguard.flight.ui.AircraftThumbnail(it)
                }
                Box(Modifier.fillMaxWidth().height(4.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxWidth(n.toFloat() / data.first().value).fillMaxHeight()
                        .background(if (first + index == 0) profileGold else MaterialTheme.colorScheme.primary))
                }
            }
        }
        StatsPages(first,data.size) { page = it }
        if (regs.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatValue(regs.size.toString(),"Разных бортов")
            StatValue(regs.count { it.value > 1 }.toString(),"Повторных бортов",profileIce)
        }
    }
    if (!future && mine.isNotEmpty()) {
        val profile = remember(mine,registry,distances) { profileLines(mine,distances.sumOf { it.toLong() },distances.size,
            registry.values.mapNotNull { it?.country?.takeIf(String::isNotBlank) }.distinct().size) }
        TextButton(onClick = {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT,profile.joinToString("\n"))
            }
            context.startActivity(android.content.Intent.createChooser(send,"Поделиться сводкой"))
        }) {
            Icon(Icons.Default.Share, contentDescription = null,modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Поделиться сводкой без номеров рейсов")
        }
    }
}

@Composable
private fun RowScope.RecordTile(title: String, leg: JournalLeg, color: Color) {
    Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title,color = profileMuted,style = MaterialTheme.typography.labelMedium)
        Text(leg.from + " → " + leg.to,style = MaterialTheme.typography.titleMedium)
        Text(profileTime(requireNotNull(leg.minutes).toLong()),color = color,style = MaterialTheme.typography.bodyMedium)
        Text(leg.day,style = MaterialTheme.typography.bodySmall,color = profileMuted)
    }
}
