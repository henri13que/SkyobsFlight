package com.skyguard.flight

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.ui.VisitedAirports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val profileIce = Color(0xFF79DCFF)
internal val profileGold = Color(0xFFFFC269)
internal val profileMuted = Color(0xFFB5CBE1)

internal fun profileTime(minutes: Long) = (minutes / 60).toString() + " ч " + minutes % 60 + " мин"

@Composable
internal fun StatChip(title: String, active: Boolean, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.background(if (active) colors.primary else colors.surfaceVariant)
        .semantics { selected = active }.clickable(role = Role.Tab, onClick = click)
        .defaultMinSize(minHeight = 44.dp).padding(horizontal = 12.dp,vertical = 6.dp),
        contentAlignment = Alignment.Center) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = if (active) colors.onPrimary else profileMuted)
    }
}

@Composable
internal fun JournalFold(title: String, amount: String, open: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
        .semantics { stateDescription = if (open) "Развёрнуто" else "Свёрнуто" }
        .clickable(role = Role.Button, onClickLabel = if (open) "Свернуть" else "Развернуть", onClick = toggle)
        .padding(horizontal = 12.dp,vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title,Modifier.weight(1f),style = MaterialTheme.typography.titleSmall)
        Text(amount, color = profileIce,style = MaterialTheme.typography.labelLarge)
        Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,tint = profileIce)
    }
}

@Composable
internal fun StatPanel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun RowScope.StatValue(value: String, caption: String, color: Color = Color.White, large: Boolean = false) {
    Column(Modifier.weight(1f)) {
        Text(value, color = color, style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
            fontWeight = if (large) FontWeight.Normal else FontWeight.Medium)
        Text(caption, color = profileMuted,style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun ProfileHeader(rows: List<JournalLeg>, distances: List<Int>, countries: Int, airports: Int, future: Boolean) {
    val timed = remember(rows) { rows.mapNotNull { it.minutes?.takeIf { n -> n > 0 }?.toLong() } }
    val years = rows.map { it.day.take(4) }
    val range = listOf(years.min(),years.max()).distinct().joinToString(" – ")
    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF103A55),Color(0xFF192044))))
        .padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text((if (future) "ПЛАНЫ" else "МОИ ПОЛЁТЫ") + "   /   " + range,
                color = profileIce,style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(18.dp))
            Canvas(Modifier.weight(1f).height(22.dp)) {
                val route = Path().apply {
                    moveTo(3.dp.toPx(),size.height * .8f)
                    quadraticTo(size.width * .45f,-size.height * .45f,size.width - 3.dp.toPx(),size.height * .42f)
                }
                drawPath(route,profileIce.copy(alpha = .65f),style = Stroke(1.dp.toPx()))
                drawCircle(profileIce,2.5.dp.toPx(),Offset(3.dp.toPx(),size.height * .8f))
                drawCircle(profileGold,3.dp.toPx(),Offset(size.width - 3.dp.toPx(),size.height * .42f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            StatValue(rows.size.toString(),"Перелёты",large = true)
            StatValue(airports.toString(),"Аэропорты",profileIce,true)
            StatValue(countries.toString(),"Страны¹",profileGold,true)
        }
        HorizontalDivider(color = profileMuted.copy(alpha = .2f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatValue(if (distances.isEmpty()) "—" else "≈ %,d км".format(distances.sumOf { it.toLong() }),
                "По дуге · " + distances.size + "/" + rows.size,profileIce)
            StatValue(if (timed.isEmpty()) "—" else profileTime(timed.sum()),
                "В пути · " + timed.size + "/" + rows.size)
        }
        Text("¹ Включая пересадки",color = profileMuted,style = MaterialTheme.typography.bodySmall)
    }
    val months = remember(rows) { journalMonths(rows) }
    StatPanel {
        Text("Перелёты по месяцам",style = MaterialTheme.typography.titleMedium)
        val max = months.totals.max().coerceAtLeast(1)
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val minColumn = maxOf(21, max.toString().length * 7)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val chartWidth = maxOf(maxWidth,(minColumn * 12 * scale + 33).dp)
            Box(Modifier.horizontalScroll(rememberScrollState())) {
                Row(Modifier.width(chartWidth),horizontalArrangement = Arrangement.spacedBy(3.dp),verticalAlignment = Alignment.Bottom) {
                    months.totals.forEachIndexed { i,n ->
                        val peak = n == max
                        Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = calendarMonths[i] + " · " + n },
                            horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(if (n > 0) n.toString() else "",fontSize = 11.sp,letterSpacing = 0.sp,
                                color = if (peak) profileGold else Color.White,style = MaterialTheme.typography.labelSmall)
                            Box(Modifier.fillMaxWidth().height((2 + 62f * n / max).dp)
                                .background(if (peak) profileGold else if (n == 0) profileMuted.copy(alpha = .2f) else MaterialTheme.colorScheme.primary))
                            Text(romanMonths[i],style = MaterialTheme.typography.labelSmall,letterSpacing = 0.sp,
                                color = if (peak) profileGold else profileMuted,maxLines = 1)
                        }
                    }
                }
            }
        }
        months.record?.let { record ->
            val best = calendarMonths[record.takeLast(2).toInt() - 1] + " " + record.take(4)
            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (months.multipleYears) {
                    StatValue(calendarMonths[months.totals.indexOf(max)] + " · " + max, "Сумма за все годы",profileGold)
                }
                StatValue(best + " · " + months.count, if (future) "Самый загруженный месяц" else "Рекорд за один месяц",
                    if (months.multipleYears) Color.White else profileGold)
            }
        }
    }
}

@Composable
internal fun ProfileMap(rows: List<JournalLeg>, registry: Map<String,AirportEntry?>, distances: List<Int>, repair: () -> Unit) {
    val context = LocalContext.current
    val continents by produceState(emptyMap<String,String>(),context) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("journal-continents.txt").bufferedReader().useLines { lines ->
                lines.filter { it.length == 6 }.associate { it.take(3) to it.takeLast(2) }
            }
        }
    }
    var selection by rememberSaveable(rows) { mutableStateOf<String?>(null) }
    var missingOpen by rememberSaveable(rows) { mutableStateOf(false) }
    val atlas = remember(rows,registry,continents,selection) { journalAtlas(rows, registry, continents, selection) }
    val cities = remember(registry) {
        registry.values.filterNotNull().map { it.cityEn.ifBlank { it.cityRu } to it.country }.distinct().count { it.first.isNotBlank() }
    }
    val directions = remember(rows) { rows.map { it.from to it.to }.distinct().size }
    StatPanel {
        Text("География",style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatValue(cities.toString(), "Города")
            StatValue(atlas.regions.size.toString(),"Континенты",profileIce)
            StatValue(directions.toString(),"Направления")
        }
        if (atlas.airports.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatChip("Мир", atlas.region == null) { selection = null }
                atlasRegions.forEach { (code, name) ->
                    atlas.regions[code]?.let { count ->
                        StatChip(name + " · " + count, atlas.region == code) { selection = code }
                    }
                }
            }
            var airport by remember(atlas){mutableStateOf<String?>(null)}
            VisitedAirports(atlas){airport=it}
            airport?.let { code ->
                RegistrationFlights(listOfNotNull(code,registry[code]?.let { it.cityRu.ifBlank { it.cityEn } }?.takeIf(String::isNotBlank)).joinToString(" · "),rows.filter{it.from==code||it.to==code},true){airport=null}
            }
            Text(if (atlas.region == null) "На карте · " + atlas.airports.size + " из " + registry.size + " аэропортов"
                else atlasRegions[atlas.region] + " · направления внутри региона " + atlas.routes.size,
                color = profileMuted,style = MaterialTheme.typography.bodySmall)
        }
        if (distances.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("≈ %.2f ×".format(distances.sumOf { it.toLong() } / 40075.0),color = profileIce,style = MaterialTheme.typography.titleLarge)
                Text("Вокруг Земли по экватору",color = profileMuted,style = MaterialTheme.typography.bodySmall)
            }
        }
        if (atlas.missing.isNotEmpty()) {
            JournalFold("Без координат",atlas.missing.size.toString(),missingOpen) { missingOpen = !missingOpen }
            if (missingOpen) TextButton(onClick=repair) { Text("Привязать к справочнику") }
            if (missingOpen) Text(atlas.missing.joinToString(" · ") +
                "\nРейсы учтены. Проверьте коды в записях журнала. Без обеих точек линию построить нельзя.",
                color = profileMuted,style = MaterialTheme.typography.bodySmall)
        }
    }
}
