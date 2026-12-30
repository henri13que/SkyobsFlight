package com.skyguard.flight.ui

import com.skyguard.flight.AirportIdentityResolver

import androidx.compose.ui.res.stringResource
import com.skyguard.flight.R

import com.skyguard.flight.scheduleAddKey

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.AviationRegistry
import com.skyguard.flight.ScheduleSearchMode
import com.skyguard.flight.ScheduleState
import com.skyguard.flight.flightNumberFromSearch
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.YandexSegmentDto
import androidx.compose.ui.platform.LocalContext
import com.skyguard.flight.displayCity
import com.skyguard.flight.airportClock
import com.skyguard.flight.airportLocalDate
import com.skyguard.flight.airportTerminal
import com.skyguard.flight.uiLocale

private val QUICK_AIRPORTS = listOf("SVO", "LED", "AER", "DME", "VKO", "KZN", "SVX", "OVB", "IST", "DXB")

private object RecentSearchStore {
    private const val PREFS = "skyobs_recent_search_v1"
    private const val KEY = "queries"
    private const val MAX = 5

    fun load(context: android.content.Context): List<String> = runCatching {
        val raw = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(KEY, "[]").orEmpty()
        val arr = org.json.JSONArray(raw)
        (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf(String::isNotEmpty) }.take(MAX)
    }.getOrDefault(emptyList())

    fun record(context: android.content.Context, query: String): List<String> {
        val clean = query.trim().take(48)
        if (clean.length < 2) return load(context)
        val next = (listOf(clean) + load(context).filterNot { it.equals(clean, ignoreCase = true) }).take(MAX)
        val arr = org.json.JSONArray()
        next.forEach { arr.put(it) }
        context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
        return next
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ScheduleTab(
    onRouteBoard: (com.skyguard.flight.AirportEntry, String, String) -> Unit,
    state: ScheduleState,
    busyKeys: Set<String>,
    trackedIds: Set<String>,
    trackedFlights: List<TrackedFlight> = emptyList(),
    onOpenTracked: ((TrackedFlight) -> Unit)? = null,
    onManual: () -> Unit,
    onBoards: () -> Unit,
    onSelectFrom: (String) -> Unit,
    onSelectTo: (String) -> Unit,
    onFrom: (String) -> Unit,
    onTo: (String) -> Unit,
    onFlightNumber: (String) -> Unit,
    onMode: (ScheduleSearchMode) -> Unit,
    onOpenSources: () -> Unit,
    onSwap: () -> Unit,
    onDate: (String) -> Unit,
    onSearch: () -> Unit,
    onVariFlightMcp: (() -> Unit)? = null,
    onVariFlight: (() -> Unit)? = null,
    onTrackRoute: (YandexSegmentDto) -> Unit,
    onTrackFlight: (TrackedFlight) -> Unit,
    contentPadding: PaddingValues,
) {
    val registryRevision by AviationRegistry.airportRevision.collectAsState()
    val fromAirport = remember(state.from, state.confirmedFrom, registryRevision) { state.selectedOrigin() }
    val toAirport = remember(state.to, state.confirmedTo, registryRevision) { state.selectedDestination() }
    val fromCode = fromAirport?.iata
    val toCode = toAirport?.iata
    val routeCanRun = fromCode?.let(AviationRegistry::isValidIata) == true &&
        toCode?.let(AviationRegistry::isValidIata) == true && fromCode != toCode
    val context = LocalContext.current
    var smartQuery by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("") }
    var recentQueries by remember { androidx.compose.runtime.mutableStateOf(RecentSearchStore.load(context)) }
    fun runSmartSearch(overrideQuery: String? = null) {
        val q = (overrideQuery ?: smartQuery).trim()
        if (q.isBlank()) return
        if (overrideQuery != null) smartQuery = q
        recentQueries = RecentSearchStore.record(context, q)
        val flightRe = Regex("""^([A-Z0-9]{2,3})\s*(\d{1,4}[A-Z]?)$""", RegexOption.IGNORE_CASE)
        val routeSep = Regex("""^(.+?)\s*(?:\u2192|->|-|\u2013|\u2014)\s*(.+)$""")
        val fm = flightRe.matchEntire(q)
        if (fm != null && !(q.length == 3 && AviationRegistry.isValidIata(q.uppercase()))) {
            onMode(ScheduleSearchMode.FLIGHT_NUMBER)
            onFlightNumber((fm.groupValues[1] + fm.groupValues[2]).uppercase())
            onSearch()
            return
        }
        val rm = routeSep.matchEntire(q)
        val parts = if (rm != null) listOf(rm.groupValues[1].trim(), rm.groupValues[2].trim())
        else q.split(Regex("""\s+""")).filter(String::isNotBlank).takeIf { it.size == 2 }
        if (parts != null && parts.size == 2) {
            val a1 = AviationRegistry.findAirport(parts[0], parts[0], parts[0]) ?: AviationRegistry.searchAirports(parts[0]).firstOrNull()
            val a2 = AviationRegistry.findAirport(parts[1], parts[1], parts[1]) ?: AviationRegistry.searchAirports(parts[1]).firstOrNull()
            onMode(ScheduleSearchMode.ROUTE)
            if (a1 != null) onSelectFrom(a1.iata) else onFrom(parts[0])
            if (a2 != null) onSelectTo(a2.iata) else onTo(parts[1])
            if (a1 != null && a2 != null && a1.iata != a2.iata) onSearch()
            return
        }
        val single = AviationRegistry.findAirport(q, q, q) ?: AviationRegistry.searchAirports(q).firstOrNull()
        if (single != null) {
            onMode(ScheduleSearchMode.ROUTE)
            onSelectFrom(single.iata)
        } else {
            onMode(ScheduleSearchMode.FLIGHT_NUMBER)
            onFlightNumber(q.uppercase())
            onSearch()
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(contentPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(
                value = smartQuery,
                onValueChange = { smartQuery = it.take(80) },
                label = { Text(com.skyguard.flight.tr("Умный поиск: рейс, маршрут или город", "Smart search: flight, route or city")) },
                placeholder = { Text(com.skyguard.flight.tr("SU2404 · SVO-IST · Москва Рим", "SU2404 · SVO-IST · Moscow Rome")) },
                singleLine = true,
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (smartQuery.isNotEmpty()) {
                            IconButton(onClick = { smartQuery = "" }) {
                                Icon(Icons.Default.Close, com.skyguard.flight.tr("Очистить поиск", "Clear search"))
                            }
                        }
                        IconButton(onClick = { runSmartSearch() }, enabled = smartQuery.isNotBlank()) {
                            Icon(Icons.Default.Search, stringResource(R.string.ui_search))
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSmartSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (recentQueries.isNotEmpty()) {
            item(key = "recent_searches") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    recentQueries.forEach { q ->
                        AssistChip(
                            onClick = { runSmartSearch(q) },
                            shape = MaterialTheme.shapes.small,
                            label = { Text(q) },
                        )
                    }
                }
            }
        }
        item {
            androidx.compose.material3.PrimaryTabRow(
                selectedTabIndex = if (state.mode == ScheduleSearchMode.FLIGHT_NUMBER) 0 else 1,
            ) {
                androidx.compose.material3.Tab(
                    selected = state.mode == ScheduleSearchMode.FLIGHT_NUMBER,
                    onClick = { onMode(ScheduleSearchMode.FLIGHT_NUMBER) },
                    text = { Text(stringResource(R.string.ui_by_number)) },
                )
                androidx.compose.material3.Tab(
                    selected = state.mode == ScheduleSearchMode.ROUTE,
                    onClick = { onMode(ScheduleSearchMode.ROUTE) },
                    text = { Text(stringResource(R.string.ui_by_route)) },
                )
                androidx.compose.material3.Tab(
                    selected = false, onClick = onBoards,
                    text = { Text(stringResource(R.string.sg_board)) },
                )
            }
        }

        if (state.mode == ScheduleSearchMode.ROUTE) {
            item {
                Row(verticalAlignment = Alignment.Top) {
                    AirportSearchField(fromAirport, onSelectFrom, stringResource(R.string.ui_from_airport), state.from, onFrom, Modifier.weight(1f))
                    IconButton(onClick = onSwap, modifier = Modifier.padding(top = 8.dp)) {
                        Icon(Icons.Default.SwapHoriz, stringResource(R.string.ui_swap_airports))
                    }
                    AirportSearchField(toAirport, onSelectTo, stringResource(R.string.ui_to_airport), state.to, onTo, Modifier.weight(1f))
                }
            }
        } else {
            item {
                OutlinedTextField(
                    value = state.flightNumber,
                    onValueChange = onFlightNumber,
                    label = { Text(stringResource(R.string.ui_flight_number)) },
                    placeholder = { Text(stringResource(R.string.ui_flight_number_example)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Search,
                    ),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (state.mode == ScheduleSearchMode.ROUTE) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val locale = LocalContext.current.uiLocale()
                    QUICK_AIRPORTS.forEach { code ->
                        val name = AviationRegistry.findAirport(code)?.displayCity(locale).orEmpty()
                        AssistChip(
                            onClick = {
                                if (fromAirport == null) onSelectFrom(code)
                                else onSelectTo(code)
                            },
                            shape = MaterialTheme.shapes.small,
                            label = { Text("$code ($name)") },
                        )
                    }
                }
            }
        }

        item { DateSelector(state.date, onDate) }
        if (state.mode == ScheduleSearchMode.ROUTE && routeCanRun &&
            fromCode in com.skyguard.flight.pilotAirports) {
            item {
                TextButton(onClick = { onRouteBoard(fromAirport, toCode, state.date) }, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.conn_route, fromAirport.iata, toCode))
                }
            }
        }
        item {
            Button(
                onClick = onSearch,
                enabled = !state.isLoading &&
                    (if (state.mode == ScheduleSearchMode.ROUTE) routeCanRun else state.flightNumber.isNotBlank()),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                if (state.isLoading) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(Icons.Default.Search, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(
                        if (state.mode == ScheduleSearchMode.ROUTE) R.string.ui_show_flights else R.string.ui_search,
                    ))
                }
            }
        }
        if (state.mode == ScheduleSearchMode.FLIGHT_NUMBER) {
            if (onVariFlightMcp != null || onVariFlight != null) item {
                Text(com.skyguard.flight.tr("Поиск по номеру и дате через VariFlight. Запрос расходует лимит ключа.", "Search by flight number and date with VariFlight. Each search uses your key’s quota."), style = MaterialTheme.typography.bodySmall)
                if (onVariFlightMcp != null) {
                    TextButton(onClick = onVariFlightMcp, enabled = !state.isLoading && state.flightNumber.isNotBlank(),
                        shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                        Text(com.skyguard.flight.tr("Найти через VariFlight MCP", "Search with VariFlight MCP"))
                    }
                }
                if (onVariFlight != null) {
                    TextButton(onClick = onVariFlight, enabled = !state.isLoading && state.flightNumber.isNotBlank(),
                        shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                        Text(com.skyguard.flight.tr("Найти через VariFlight API", "Search with VariFlight API"))
                    }
                }
            }
            item { TextButton(onClick = onManual, enabled = !state.isLoading, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.flight_manual_add))
            } }
        }

        if (state.mode == ScheduleSearchMode.FLIGHT_NUMBER) {
            state.flightSearch?.let { result ->
                flightSearchResults(result, trackedIds, onTrackFlight, trackedFlights, onOpenTracked)
                if (result.flights.isEmpty()) {
                    item {
                        TextButton(onClick = { onMode(ScheduleSearchMode.ROUTE) }, shape = MaterialTheme.shapes.small) {
                            Text(stringResource(R.string.schedule_use_route))
                        }
                    }
                }
            }
        } else {
            state.error?.let { message ->
                item {
                    Column {
                        MessageList(listOf(message))
                        if (state.showSourceSettings) {
                            TextButton(onClick = onOpenSources, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.schedule_open_sources)) }
                        }
                    }
                }
            }
            if (state.searched && !state.isLoading && state.error == null && state.results.isEmpty()) {
                item { Text(stringResource(R.string.ui_empty_yandex_schedule), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (state.results.isNotEmpty()) {
                item { Text(stringResource(R.string.text_yandex_results, state.results.size), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            state.results.forEach { segment ->
                val key = segment.scheduleAddKey()
                item {
                    SegmentCard(segment, trackedIds, busy = key in busyKeys) { onTrackRoute(segment) }
                }
            }
        }
        item {
            Text(
                stringResource(
                    if (state.mode == ScheduleSearchMode.FLIGHT_NUMBER) R.string.ui_flight_search_sources
                    else R.string.ui_yandex_route_source,
                ),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val usesYandex = state.mode == ScheduleSearchMode.ROUTE || state.flightSearch?.flights?.any {
                it.scheduleSource.orEmpty().let { source -> source.contains("Яндекс", true) || source.contains("Yandex", true) }
            } == true
            if (usesYandex) YandexAttribution(state.yandexCopyright, Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun SegmentCard(seg: YandexSegmentDto, trackedIds: Set<String>, busy: Boolean, onTrack: () -> Unit) {
    val locale = LocalContext.current.uiLocale()
    val depAp = seg.from?.let {
        AirportIdentityResolver.resolveProviderStation(it.codes?.get("iata"), it.codes?.get("icao"), it.code, it.title).airport
    }
    val arrAp = seg.to?.let {
        AirportIdentityResolver.resolveProviderStation(it.codes?.get("iata"), it.codes?.get("icao"), it.code, it.title).airport
    }
    val depDay = airportLocalDate(seg.departure, null, depAp?.timeZoneId)
    val arrDay = airportLocalDate(seg.arrival, null, arrAp?.timeZoneId)
    val number = seg.thread?.number?.let { flightNumberFromSearch(it).ifBlank { it.trim().uppercase() } }
    val airlineCode = number?.let { num ->
        Regex("^([A-Z]{2,3}|[A-Z]\\d|\\d[A-Z])(?=\\d)").find(num)?.groupValues?.getOrNull(1)
    }
    val depCode = depAp?.lookupCode ?: seg.from?.codes?.get("iata")?.uppercase() ?: seg.from?.code?.uppercase()
    val arrCode = arrAp?.lookupCode ?: seg.to?.codes?.get("iata")?.uppercase() ?: seg.to?.code?.uppercase()
    val depTerm = airportTerminal(depAp?.iata ?: seg.from?.code, seg.departureTerminal)
    val arrTerm = airportTerminal(arrAp?.iata ?: seg.to?.code, seg.arrivalTerminal)
    val depCity = depAp?.displayCity(locale) ?: com.skyguard.flight.internationalName(seg.from?.title)
    val arrCity = arrAp?.displayCity(locale) ?: com.skyguard.flight.internationalName(seg.to?.title)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!number.isNullOrBlank()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            number,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 0.6.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                if (airlineCode != null) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            airlineCode,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                Text(
                    com.skyguard.flight.carrierLabel(airlineCode, seg.thread?.carrier?.title).orEmpty(),
                    modifier = Modifier.weight(1f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val tracked = number != null && com.skyguard.flight.flightLegId(number, depDay?.toString(), depCode, arrCode) in trackedIds
                if (tracked) {
                    Text(stringResource(R.string.ui_already_tracking), style = MaterialTheme.typography.labelSmall)
                } else if (busy) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = onTrack, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Add, stringResource(R.string.ui_track))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            depCode ?: "—",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        depTerm?.let {
                            Text(
                                stringResource(R.string.text_terminal_compact, it).trim(),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text(
                        airportClock(seg.departure, null, depAp?.timeZoneId) ?: "—",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                    depCity?.takeIf { it.isNotBlank() && it != depCode }?.let {
                        Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("→", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    seg.duration?.takeIf { it > 0.0 }?.let {
                        Text(uiDuration((it / 60).toInt()), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        arrTerm?.let {
                            Text(
                                stringResource(R.string.text_terminal_compact, it).trim(),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            arrCode ?: "—",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (arrDay != null && arrDay != depDay) {
                            uiDate(arrDay)?.let {
                                Text(it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Text(
                            airportClock(seg.arrival, null, arrAp?.timeZoneId) ?: "—",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    arrCity?.takeIf { it.isNotBlank() && it != arrCode }?.let {
                        Text(it, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            seg.thread?.vehicle?.takeIf(String::isNotBlank)?.let {
                Text(it, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
