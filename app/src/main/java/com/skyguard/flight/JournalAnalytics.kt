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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.skyguard.flight.ui.CarrierLogo
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.ui.theme.TextFamily

@Composable
internal fun JournalAnalytics(mine: List<JournalLeg>, registry: Map<String, AirportEntry?>, distances: List<Int>, future: Boolean, pictures: Map<String,TrackedFlight>) {
    val context = LocalContext.current
    val records = remember(mine) { mine.filter { (it.minutes ?: 0) in 1..1440 }.sortedBy { it.minutes } }
    val regs = remember(mine) { mine.mapNotNull { registrationKey(it.registration) }.groupingBy { it }.eachCount() }
    val air = remember(mine, future) { if (future) emptyList() else mine.mapNotNull { it.airborne } }
    val observed = remember(mine, future) { if (future) emptyList() else mine.mapNotNull { it.observedKm } }
    if (records.isNotEmpty() || air.isNotEmpty() || observed.isNotEmpty()) StatPanel {
        Text(if (future) tr("Длительность по плану", "Planned duration") else tr("Время в пути", "Travel time"), style = MaterialTheme.typography.titleMedium)
        if (records.isNotEmpty()) {
            Text(tr("По длительности журнала · ", "By logbook duration · ")+profileTime(records.sumOf { it.minutes!!.toLong() }),color=SkyTheme.colors.accent)
            val average = records.sumOf { it.minutes!!.toLong() } / records.size
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(profileTime(average),color = SkyTheme.colors.accent,style = MaterialTheme.typography.headlineSmall.copy(fontFamily = TextFamily))
                    Text(tr("В среднем", "Average"),style = MaterialTheme.typography.bodySmall,color = SkyTheme.colors.muted)
                }
                Text(tr("Учтено ", "Counted ") + records.size + tr(" из ", " of ") + mine.size, style = MaterialTheme.typography.labelMedium,color = SkyTheme.colors.muted)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RecordTileBox(if (records.size == 1) tr("Перелёт", "Flight") else tr("Самый долгий", "Longest"), records.last(), SkyTheme.colors.warn)
                    if (records.size > 1) RecordTileBox(tr("Самый короткий", "Shortest"), records.first(), SkyTheme.colors.accent)
                }
            } else {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RecordTile(if (records.size == 1) tr("Перелёт", "Flight") else tr("Самый долгий", "Longest"), records.last(), SkyTheme.colors.warn)
                    if (records.size > 1) RecordTile(tr("Самый короткий", "Shortest"),records.first(),SkyTheme.colors.accent)
                }
            }
        }
        if (air.isNotEmpty() || observed.isNotEmpty()) {
            if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (air.isNotEmpty()) StatMetric(profileTime(air.sumOf { it.toLong() }), tr("В воздухе · ", "In the air · ") + air.size + tr(" из ", " of ") + mine.size)
                    if (observed.isNotEmpty()) StatMetric(tr("%,d км", "%,d km").format(uiTextLocale(), observed.sumOf { it.toLong() }),
                        tr("Участки OpenSky · рейсов ", "OpenSky legs · flights ") + observed.size, color = SkyTheme.colors.accent)
                }
            } else {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (air.isNotEmpty()) StatValue(profileTime(air.sumOf { it.toLong() }),tr("В воздухе · ", "In the air · ") + air.size + tr(" из ", " of ") + mine.size)
                    if (observed.isNotEmpty()) StatValue(tr("%,d км", "%,d km").format(uiTextLocale(), observed.sumOf { it.toLong() }),
                        tr("Участки OpenSky · рейсов ", "OpenSky legs · flights ") + observed.size,SkyTheme.colors.accent)
                }
            }
        }
    }
    val delays = remember(mine, future) { if (future) emptyList() else mine.mapNotNull { it.delay } }
    if (delays.isNotEmpty()) StatPanel {
        Text(tr("Прибытие · ", "Arrival · ") + delays.size + tr(" из ", " of ") + mine.size,style = MaterialTheme.typography.titleMedium)
        val groups = listOf(Triple(tr("Раньше", "Early"),delays.count { it < 0 },SkyTheme.colors.good),
            Triple(tr("0–14 мин", "0–14 min"),delays.count { it in 0..14 },SkyTheme.colors.accent),
            Triple(tr("От 15 мин", "15 min or more"),delays.count { it >= 15 },SkyTheme.colors.warn))
        Row(Modifier.fillMaxWidth().height(6.dp).clip(MaterialTheme.shapes.extraSmall),horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            groups.forEach { (_,n,tint) -> if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().clip(MaterialTheme.shapes.extraSmall).background(tint)) }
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
            Text(tr("Рейтинг", "Ranking"),style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f),contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = { expanded = true }, shape = MaterialTheme.shapes.small) {
                    Text(rankTitle(title) + " · " + data.size)
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = expanded,onDismissRequest = { expanded = false }) {
                    ranks.forEach { (category,items) ->
                        DropdownMenuItem(text = { Text(rankTitle(category) + " · " + items.size) },onClick = {
                            selected = category
                            expanded = false
                        })
                    }
                }
            }
        }
        if (title=="Авиакомпании") FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            StatChip(tr("Перевозчики", "Carriers"),!grouping) { grouping=false }
            StatChip(tr("Группы", "Groups"),grouping) { grouping=true }
        }
        Text(tr("Нажмите на строку, чтобы увидеть рейсы и даты", "Tap a row to see flights and dates"),color=SkyTheme.colors.muted,style=MaterialTheme.typography.bodySmall)
        if (title == "Страны" || title == "Аэропорты")
            Text(tr("Вылеты и прилёты", "Departures and arrivals"),style = MaterialTheme.typography.bodySmall,color = SkyTheme.colors.muted)
        val first = (page * 5).takeIf { it in data.indices } ?: 0
        data.drop(first).take(5).forEachIndexed { index,(key,n) ->
            val airline = if (title == "Авиакомпании" && key.length in 2..3) AviationRegistry.findAirline(key) else null
            val liveryColor = if (title == "Авиакомпании") {
                val iataCode = airline?.iata?.uppercase()
                    ?: key.takeIf { it.length == 2 }?.uppercase()
                    ?: mine.firstOrNull { journalCarrier(it, grouping) == key }?.number?.take(2)?.uppercase()
                iataCode?.let { AirlineLiveryRegistry.byCode[it]?.primary }?.let { Color(it) }
            } else null
            val barColor = liveryColor ?: if (first + index == 0) SkyTheme.colors.warn else MaterialTheme.colorScheme.primary
            val label = when (title) {
                "Аэропорты" -> listOfNotNull(key,registry[key]?.let { it.displayCity(uiTextLocale()) }?.takeIf(String::isNotBlank)).joinToString(" · ")
                "Страны" -> if (key.matches(Regex("[A-Za-z]{2}"))) java.util.Locale.Builder().setRegion(key).build().getDisplayCountry(uiTextLocale()) else key
                else -> airline?.nameEn?.takeIf(String::isNotBlank) ?: key
            }
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall).clickable {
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
            }.heightIn(min=48.dp).padding(horizontal = 8.dp, vertical = 6.dp),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = Alignment.CenterVertically) {
                    if (liveryColor != null) {
                        Box(Modifier.width(3.dp).height(18.dp).clip(MaterialTheme.shapes.extraSmall).background(liveryColor))
                    }
                    Text((first + index + 1).toString().padStart(2,'0'),color = SkyTheme.colors.muted,style = MaterialTheme.typography.labelSmall)
                    if (airline != null) CarrierLogo(airline.iata,null,MaterialTheme.colorScheme.primary)
                    Text(label,Modifier.weight(1f),style = MaterialTheme.typography.bodyMedium)
                    Text(n.toString(),color = if (first + index == 0) SkyTheme.colors.warn else SkyTheme.colors.accent,style = MaterialTheme.typography.titleSmall)
                }
                if (title == "Борта" || title == "Повторные борта") pictures[SkyGuardRepository.normalizeRegKey(key)]?.let {
                    com.skyguard.flight.ui.AircraftThumbnail(it)
                }
                Box(Modifier.fillMaxWidth().height(4.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxWidth(n.toFloat() / data.first().value).fillMaxHeight()
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(barColor))
                }
            }
        }
        StatsPages(first,data.size) { page = it }
        if (regs.isNotEmpty()) {
            if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatMetric(regs.size.toString(), tr("Разных бортов", "Different aircraft"))
                    StatMetric(regs.count { it.value > 1 }.toString(), tr("Повторных бортов", "Repeat aircraft"), color = SkyTheme.colors.accent)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatValue(regs.size.toString(),tr("Разных бортов", "Different aircraft"))
                    StatValue(regs.count { it.value > 1 }.toString(),tr("Повторных бортов", "Repeat aircraft"),SkyTheme.colors.accent)
                }
            }
        }
    }
    if (!future && mine.isNotEmpty()) {
        var openCard by remember { mutableStateOf(false) }
        val profile = remember(mine,registry,distances) { profileLines(mine,distances.sumOf { it.toLong() },distances.size,
            registry.values.mapNotNull { it?.country?.takeIf(String::isNotBlank) }.distinct().size) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { openCard = true },
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Карточка 1:1 / 9:16", "Card 1:1 / 9:16"))
            }
            TextButton(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT,profile.joinToString("\n"))
                }
                context.startActivity(android.content.Intent.createChooser(send,tr("Поделиться сводкой", "Share summary")))
            }, shape = MaterialTheme.shapes.small) {
                Icon(Icons.Default.Share, contentDescription = null,modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Текстовая сводка", "Text summary"))
            }
        }
        if (openCard) {
            val years = mine.map { it.day.take(4) }.distinct().sorted()
            val label = when (years.size) {
                0 -> tr("Все годы", "All years")
                1 -> years.first()
                else -> "${years.first()} \u2013 ${years.last()}"
            }
            val data = remember(mine, registry, label) { buildYearReviewData(mine, label, registry) }
            YearReviewDialog(data = data, onDismiss = { openCard = false })
        }
    }
}

@Composable
private fun RecordTileBox(title: String, leg: JournalLeg, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, color = SkyTheme.colors.muted, style = MaterialTheme.typography.labelMedium)
        Text(leg.from + " → " + leg.to, style = MaterialTheme.typography.titleMedium)
        Text(profileTime(requireNotNull(leg.minutes).toLong()), color = color, style = MaterialTheme.typography.bodyMedium)
        Text(leg.day, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
    }
}

@Composable
private fun RowScope.RecordTile(title: String, leg: JournalLeg, color: Color) {
    RecordTileBox(title, leg, color, Modifier.weight(1f))
}

/** Ключи рейтинга внутренние и всегда русские, на экран идёт перевод. */
private fun rankTitle(key: String): String = when (key) {
    "Аэропорты" -> tr("Аэропорты", "Airports")
    "Модели" -> tr("Модели", "Models")
    "Маршруты" -> tr("Маршруты", "Routes")
    "Авиакомпании" -> tr("Авиакомпании", "Airlines")
    "Страны" -> tr("Страны", "Countries")
    "Борта" -> tr("Борта", "Aircraft")
    "Повторные борта" -> tr("Повторные борта", "Repeat aircraft")
    "По годам" -> tr("По годам", "By year")
    "По месяцам" -> tr("По месяцам", "By month")
    "Классы · код CSV" -> tr("Классы · код CSV", "Cabins · CSV code")
    "Места · код CSV" -> tr("Места · код CSV", "Seats · CSV code")
    else -> key
}
