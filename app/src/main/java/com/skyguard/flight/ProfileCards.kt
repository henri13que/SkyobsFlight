package com.skyguard.flight

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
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
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.ui.theme.TextFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


internal fun profileTime(minutes: Long) = (minutes / 60).toString() + tr(" ч ", " h ") + minutes % 60 + tr(" мин", " min")

@Composable
internal fun StatChip(title: String, active: Boolean, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    Box(Modifier.clip(shape).background(if (active) colors.primary else colors.surfaceVariant)
        .semantics { selected = active }.clickable(role = Role.Tab, onClick = click)
        .defaultMinSize(minHeight = 44.dp).padding(horizontal = 12.dp,vertical = 6.dp),
        contentAlignment = Alignment.Center) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = if (active) colors.onPrimary else SkyTheme.colors.muted)
    }
}

@Composable
internal fun JournalFold(title: String, amount: String, open: Boolean, toggle: () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Row(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface)
        .border(1.dp, SkyTheme.colors.line, shape)
        .semantics { stateDescription = if (open) tr("Развёрнуто", "Expanded") else tr("Свёрнуто", "Collapsed") }
        .clickable(role = Role.Button, onClickLabel = if (open) tr("Свернуть", "Collapse") else tr("Развернуть", "Expand"), onClick = toggle)
        .padding(horizontal = 12.dp,vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title,Modifier.weight(1f),style = MaterialTheme.typography.titleSmall)
        Text(amount, color = SkyTheme.colors.accent,style = MaterialTheme.typography.labelLarge)
        Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,tint = SkyTheme.colors.accent)
    }
}

@Composable
internal fun StatPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, SkyTheme.colors.line),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun StatMetric(value: String, caption: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, large: Boolean = false) {
    val largeFont = LocalDensity.current.fontScale >= 1.3f
    Column(modifier) {
        Text(
            value,
            color = color,
            style = if (large) {
                (if (largeFont) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium).copy(fontFamily = TextFamily)
            } else MaterialTheme.typography.titleMedium,
            fontWeight = if (large) FontWeight.Normal else FontWeight.Medium,
        )
        Text(caption, color = SkyTheme.colors.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun RowScope.StatValue(value: String, caption: String, color: Color = MaterialTheme.colorScheme.onSurface, large: Boolean = false) {
    StatMetric(value, caption, Modifier.weight(1f), color, large)
}

internal fun isoCountryFlag(code: String?): String {
    val clean = code?.trim()?.uppercase().orEmpty()
    if (clean.length != 2 || !clean.all { it in 'A'..'Z' }) return ""
    val first = Character.toChars(0x1F1E6 + (clean[0] - 'A'))
    val second = Character.toChars(0x1F1E6 + (clean[1] - 'A'))
    return String(first) + String(second)
}

@Composable
internal fun ProfileHeader(
    rows: List<JournalLeg>,
    distances: List<Int>,
    countries: Int,
    airports: Int,
    future: Boolean,
    countryCodes: List<String> = emptyList(),
    airlinesCount: Int = 0,
) {
    val timed = remember(rows) { rows.mapNotNull { it.minutes?.takeIf { n -> n in 1..1440 }?.toLong() } }
    val years = rows.map { it.day.take(4) }
    val range = listOf(years.min(),years.max()).distinct().joinToString(" – ")
    val totalKm = remember(distances) { distances.sumOf { it.toLong() } }
    val flags = remember(countryCodes) { countryCodes.map(::isoCountryFlag).filter(String::isNotEmpty) }
    val carriers = remember(rows, airlinesCount) {
        if (airlinesCount > 0) airlinesCount else rows.mapNotNull { journalCarrier(it, false) }.distinct().size
    }
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = SkyTheme.colors.card,
        border = BorderStroke(0.8.dp, SkyTheme.colors.line),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text((if (future) tr("ПЛАНЫ", "PLANS") else tr("ПАСПОРТ ПОЛЁТОВ", "FLIGHT PASSPORT")) + "   /   " + range,
                    color = if (SkyTheme.colors.dark) SkyTheme.colors.warn else SkyTheme.colors.accent,
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 0.8.sp)
                Spacer(Modifier.width(14.dp))
                val sky = SkyTheme.colors
                Canvas(Modifier.weight(1f).height(20.dp)) {
                    val route = Path().apply {
                        moveTo(3.dp.toPx(),size.height * .8f)
                        quadraticTo(size.width * .45f,-size.height * .45f,size.width - 3.dp.toPx(),size.height * .42f)
                    }
                    drawPath(route,sky.accent.copy(alpha = .55f),style = Stroke(1.dp.toPx()))
                    drawCircle(sky.routeFrom,2.5.dp.toPx(),Offset(3.dp.toPx(),size.height * .8f))
                    drawCircle(sky.routeTo,2.8.dp.toPx(),Offset(size.width - 3.dp.toPx(),size.height * .42f))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                StatValue(rows.size.toString(),tr("Перелёты", "Flights"),large = true)
                StatValue(airports.toString(),tr("Аэропорты", "Airports"),SkyTheme.colors.accent,true)
                StatValue(countries.toString(),tr("Страны¹", "Countries¹"),SkyTheme.colors.warn,true)
            }
            HorizontalDivider(thickness = 0.7.dp, color = SkyTheme.colors.line)
            val distText = if (distances.isEmpty()) "—" else tr("≈ %,d км", "≈ %,d km").format(uiTextLocale(), totalKm)
            val distCap = tr("По дуге · ", "Great circle · ") + distances.size + "/" + rows.size
            val timeText = if (timed.isEmpty()) "—" else profileTime(timed.sum())
            val timeCap = tr("В пути · ", "Travel time · ") + timed.size + "/" + rows.size
            val carrierText = if (carriers > 0) carriers.toString() else "—"
            val carrierCap = tr("Авиакомпании", "Airlines")
            if (LocalDensity.current.fontScale >= 1.3f) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatMetric(distText, distCap, color = SkyTheme.colors.accent)
                    StatMetric(timeText, timeCap)
                    StatMetric(carrierText, carrierCap)
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatValue(distText, distCap, SkyTheme.colors.accent)
                    StatValue(timeText, timeCap)
                    StatValue(carrierText, carrierCap)
                }
            }
            if (flags.isNotEmpty()) {
                Text(
                    flags.joinToString("  "),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                )
            }
            HorizontalDivider(thickness = 0.7.dp, color = SkyTheme.colors.line)
            val mrzRange = range.replace(" ", "").replace("–", "-")
            Text(
                "SKYOBS<<PASSPORT<<${mrzRange}<<${rows.size}FL<<${totalKm}KM",
                color = SkyTheme.colors.muted.copy(alpha = 0.85f),
                style = MaterialTheme.typography.labelSmall,
                letterSpacing = 1.1.sp,
                maxLines = 1,
            )
            if (totalKm > 0L) {
                val earth = "%.2f".format(uiTextLocale(), totalKm / 40075.0)
                val moon = "%.1f".format(uiTextLocale(), (totalKm / 384400.0) * 100.0)
                Text(
                    "≈ $earth × " + tr("вокруг Земли", "around Earth") + " · $moon% " + tr("до Луны", "to the Moon"),
                    color = SkyTheme.colors.muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(tr("¹ Включая пересадки", "¹ Including transfers"),color = SkyTheme.colors.muted,style = MaterialTheme.typography.bodySmall)
        }
    }
    val months = remember(rows) { journalMonths(rows) }
    StatPanel {
        Text(tr("Перелёты по месяцам", "Flights by month"),style = MaterialTheme.typography.titleMedium)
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
                            Text(if (n > 0) n.toString() else "",fontSize = 12.sp,letterSpacing = 0.sp,
                                color = if (peak) SkyTheme.colors.warn else SkyTheme.colors.heading,style = MaterialTheme.typography.labelSmall)
                            Box(Modifier.fillMaxWidth().height((2 + 62f * n / max).dp)
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(if (peak) SkyTheme.colors.warn else if (n == 0) SkyTheme.colors.muted.copy(alpha = .2f) else MaterialTheme.colorScheme.primary))
                            Text(romanMonths[i],style = MaterialTheme.typography.labelSmall,letterSpacing = 0.sp,
                                color = if (peak) SkyTheme.colors.warn else SkyTheme.colors.muted,maxLines = 1)
                        }
                    }
                }
            }
        }
        months.record?.let { record ->
            val best = calendarMonths[record.takeLast(2).toInt() - 1] + " " + record.take(4)
            val bestLabel = if (future) tr("Самый загруженный месяц", "Busiest month") else tr("Рекорд за один месяц", "Most in one month")
            val bestColor = if (months.multipleYears) SkyTheme.colors.heading else SkyTheme.colors.warn
            if (LocalDensity.current.fontScale >= 1.3f) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (months.multipleYears) {
                        StatMetric(calendarMonths[months.totals.indexOf(max)] + " · " + max, tr("Сумма за все годы", "Total for all years"), color = SkyTheme.colors.warn)
                    }
                    StatMetric(best + " · " + months.count, bestLabel, color = bestColor)
                }
            } else {
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (months.multipleYears) {
                        StatValue(calendarMonths[months.totals.indexOf(max)] + " · " + max, tr("Сумма за все годы", "Total for all years"),SkyTheme.colors.warn)
                    }
                    StatValue(best + " · " + months.count, bestLabel, bestColor)
                }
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
        Text(tr("География", "Geography"),style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatValue(cities.toString(), tr("Города", "Cities"))
            StatValue(atlas.regions.size.toString(),tr("Континенты", "Continents"),SkyTheme.colors.accent)
            StatValue(directions.toString(),tr("Направления", "Routes"))
        }
        if (atlas.airports.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatChip(tr("Мир", "World"), atlas.region == null) { selection = null }
                atlasRegions.forEach { (code, name) ->
                    atlas.regions[code]?.let { count ->
                        StatChip(name + " · " + count, atlas.region == code) { selection = code }
                    }
                }
            }
            var airport by remember(atlas){mutableStateOf<String?>(null)}
            VisitedAirports(atlas){airport=it}
            airport?.let { code ->
                RegistrationFlights(listOfNotNull(code,registry[code]?.let { it.displayCity(uiTextLocale()) }?.takeIf(String::isNotBlank)).joinToString(" · "),rows.filter{it.from==code||it.to==code},true){airport=null}
            }
            Text(if (atlas.region == null) tr("На карте · ", "On the map · ") + atlas.airports.size + tr(" из ", " of ") + registry.size + tr(" аэропортов", " airports")
                else atlasRegions[atlas.region] + tr(" · направления внутри региона ", " · routes within the region ") + atlas.routes.size,
                color = SkyTheme.colors.muted,style = MaterialTheme.typography.bodySmall)
        }
        if (distances.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("≈ %.2f ×".format(distances.sumOf { it.toLong() } / 40075.0),color = SkyTheme.colors.accent,style = MaterialTheme.typography.titleLarge.copy(fontFamily = TextFamily))
                Text(tr("Вокруг Земли по экватору", "Around the Earth at the equator"),color = SkyTheme.colors.muted,style = MaterialTheme.typography.bodySmall)
            }
        }
        if (atlas.missing.isNotEmpty()) {
            JournalFold(tr("Без координат", "No coordinates"),atlas.missing.size.toString(),missingOpen) { missingOpen = !missingOpen }
            if (missingOpen) TextButton(onClick=repair, shape = MaterialTheme.shapes.small) { Text(tr("Привязать к справочнику", "Link to the airport list")) }
            if (missingOpen) Text(atlas.missing.joinToString(" · ") +
                tr("\nРейсы учтены. Проверьте коды в записях журнала. Без обеих точек линию построить нельзя.", "\nThe flights are counted. Check the codes in the logbook entries. A line needs both airports."),
                color = SkyTheme.colors.muted,style = MaterialTheme.typography.bodySmall)
        }
    }
}
