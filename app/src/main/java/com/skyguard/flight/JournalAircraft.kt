package com.skyguard.flight

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.skyguard.flight.ui.theme.SkyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class AircraftGroup(val family: String?, val type: String)

private val manufacturer = Regex("^(?:AIRBUSINDUSTRIE|AIRBUS|BOEING|EMBRAER|BOMBARDIER|MCDONNELLDOUGLAS|DEHAVILLANDCANADA|DEHAVILLAND|SUKHOI|TUPOLEV|ILYUSHIN|YAKOVLEV|ANTONOV|БОИНГ|АЭРОБУС|ЭЙРБАС)")
private val extraSymbols = Regex("[^A-ZА-Я0-9]")
private val inBrackets = Regex("\\(([^()]*)\\)\\s*$")

internal class JournalAircraftCatalog(lines: Sequence<String>) {
    private val rules = lines.filterNot { it.isBlank() || it.startsWith('#') }.map {
        val (family,type,expression) = it.split('\t')
        val name = if (type == "Серия не указана") "$family · " + tr("серия не указана", "series not given") else type
        Regex(expression) to AircraftGroup(family,name)
    }.toList()

    fun classify(raw: String?): AircraftGroup? {
        val source = raw?.trim()?.take(128)?.takeIf { it.isNotBlank() }?.let { OagCodeBook.aircraft(it) ?: it } ?: return null
        val code = inBrackets.find(source)
        val model = source.replace(inBrackets,"").trim()
        for (value in listOfNotNull(model,code?.groupValues?.get(1))) {
            val key = value.uppercase().replace(extraSymbols,"").replaceFirst(manufacturer,"")
            if (key.isEmpty() || key in setOf("0","UNKNOWN","NONE","NULL","TBD","UNK","NIL","NA")) continue
            rules.firstOrNull { it.first.matches(key) }?.let { return it.second }
        }
        val unknown = model.ifEmpty { code?.groupValues?.get(1).orEmpty() }.trim()
        val normalized = unknown.uppercase().replace(extraSymbols,"")
        return if (normalized in setOf("","0","UNKNOWN","NONE","NULL","TBD","UNK","NIL","NA")) null
            else AircraftGroup(null,unknown)
    }
}

internal fun aircraftCounts(groups: List<AircraftGroup>, families: Boolean, filter: String?): List<Pair<String,Int>> =
    groups.asSequence().filter { filter == null || it.family == filter }
        .mapNotNull { if (families) it.family else it.type }
        .groupingBy { it }.eachCount().toList().sortedWith(compareByDescending<Pair<String,Int>> { it.second }.thenBy { it.first })

@Composable
internal fun ProfileFleet(rows: List<JournalLeg>) {
    val context = LocalContext.current
    val catalog by produceState<JournalAircraftCatalog?>(null,context) {
        value = withContext(Dispatchers.IO) {
            context.assets.open("journal-aircraft.tsv").bufferedReader().useLines { JournalAircraftCatalog(it) }
        }
    }
    val models = remember(rows) { rows.map { it.model } }
    val groups by produceState<List<AircraftGroup>?>(null,catalog,models) {
        value = null
        val rules = catalog ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val indexed = models.distinct().associateWith(rules::classify)
            models.mapNotNull(indexed::get)
        }
    }
    val known = groups ?: return
    val families = remember(known) { aircraftCounts(known,true,null) }
    val types = remember(known) { aircraftCounts(known,false,null) }
    var byFamily by rememberSaveable(rows) { mutableStateOf(true) }
    var filter by rememberSaveable(rows) { mutableStateOf<String?>(null) }
    var detailed by rememberSaveable(rows) { mutableStateOf(false) }
    val configs=remember(rows) { rows.mapNotNull { it.model?.trim()?.takeUnless { s -> s.isBlank() || s=="()" } }
        .groupingBy { it }.eachCount().toList().sortedByDescending { it.second } }
    val familyMode = !detailed && byFamily && families.isNotEmpty()
    val active = filter?.takeIf { !familyMode && families.any { pair -> pair.first == it } }
    val data = remember(known,familyMode,active,detailed,configs) {
        when {
            detailed -> configs
            familyMode -> families
            active == null -> types
            else -> aircraftCounts(known,false,active)
        }
    }
    var page by rememberSaveable(rows,familyMode,active,detailed) { mutableIntStateOf(0) }
    StatPanel {
        Text(tr("Воздушные суда", "Aircraft"),style = MaterialTheme.typography.titleMedium)
        if (known.isEmpty()) {
            Text(tr("Модели не указаны. Их можно добавить в записях журнала.", "No models yet. You can add them in the logbook entries."),color = SkyTheme.colors.muted,style = MaterialTheme.typography.bodySmall)
            return@StatPanel
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (families.isNotEmpty()) StatChip(tr("Семейства · ", "Families · ") + families.size,familyMode) { detailed=false; byFamily = true; filter = null }
            StatChip(tr("Типы · ", "Types · ") + types.size,!familyMode && !detailed) { detailed=false; byFamily = false; filter = null }
            StatChip(tr("Конфигурации · ", "Configurations · ")+configs.size,detailed) { detailed=true; filter=null }
        }
        if (active != null) {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                Text(active,Modifier.weight(1f),color = SkyTheme.colors.accent,style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { filter = null }, shape = MaterialTheme.shapes.small) { Text(tr("Все типы", "All types")) }
            }
        }
        val ungrouped = known.count { it.family == null }
        Text(listOfNotNull(if (active == null) tr("Модель указана · ", "Model given · ") + known.size + tr(" из ", " of ") + rows.size
            else tr("Перелёты · ", "Flights · ") + data.sumOf { it.second },
            if (ungrouped > 0 && familyMode) tr("Без семейства · %1\$s, см. типы", "No family · %1\$s, see types").format(java.util.Locale.ROOT, ungrouped) else null,
            if (familyMode) tr("Нажмите на семейство, чтобы увидеть типы", "Tap a family to see its types") else null).joinToString("\n"),
            color = SkyTheme.colors.muted,style = MaterialTheme.typography.bodySmall)
        val first = (page * 5).takeIf { it in data.indices } ?: 0
        data.drop(first).take(5).forEachIndexed { index,(name,n) ->
            val tint = if (first + index == 0) SkyTheme.colors.warn else SkyTheme.colors.accent
            val action = if (familyMode) Modifier.clickable(onClickLabel = tr("Показать типы", "Show types"),role = Role.Button) {
                filter = name
                byFamily = false
            } else Modifier
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraSmall).then(action).heightIn(min = 44.dp).padding(horizontal = 8.dp, vertical = 6.dp),verticalArrangement = Arrangement.Center) {
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    Text(name,Modifier.weight(1f),style = MaterialTheme.typography.bodyMedium)
                    Text(n.toString(),color = tint,style = MaterialTheme.typography.titleSmall)
                    if (familyMode) Icon(Icons.Default.ChevronRight,null,Modifier.size(20.dp),tint = SkyTheme.colors.muted)
                }
                Spacer(Modifier.height(5.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceVariant)) {
                    Box(Modifier.fillMaxWidth(n.toFloat() / data.first().second).fillMaxHeight().clip(MaterialTheme.shapes.extraSmall).background(tint))
                }
            }
        }
        StatsPages(first,data.size) { page = it }
    }
}

@Composable
internal fun StatsPages(first: Int, total: Int, go: (Int) -> Unit) {
    if (total <= 5) return
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween,verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = first > 0,onClick = { go(first / 5 - 1) }, shape = MaterialTheme.shapes.small) { Text(tr("Назад", "Back")) }
        Text((first + 1).toString() + "–" + minOf(first + 5,total) + tr(" из ", " of ") + total,style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = first + 5 < total,onClick = { go(first / 5 + 1) }, shape = MaterialTheme.shapes.small) { Text(tr("Далее", "Next")) }
    }
}
