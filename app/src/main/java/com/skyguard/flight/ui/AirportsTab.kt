package com.skyguard.flight.ui

import com.skyguard.flight.boardAddKey
import com.skyguard.flight.boardInstant
import com.skyguard.flight.forecastLabel
import com.skyguard.flight.initialBoardIndex
import com.skyguard.flight.isTrackedOnBoard
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Check
import com.skyguard.flight.FlightIdentity
import com.skyguard.flight.displayFlightNumber
import com.skyguard.flight.friendlyTimeZoneLabel
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.uiLocale

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.LocalAirport
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.FlightLand
import androidx.compose.material.icons.outlined.FlightTakeoff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Terrain
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import com.skyguard.flight.sourceReceipt
import com.skyguard.flight.weatherSourceDetails
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.skyguard.flight.AirportLinkKind
import com.skyguard.flight.AirportPersonal
import com.skyguard.flight.displayCity
import com.skyguard.flight.displayName
import com.skyguard.flight.uiLocale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.skyguard.flight.OpenMeteoAirQualityClient
import com.skyguard.flight.OpenMeteoClient
import com.skyguard.flight.WuWeatherUtils
import com.skyguard.flight.AirportSunCalculator
import com.skyguard.flight.R
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import com.skyguard.flight.AdbFidsItemDto
import com.skyguard.flight.AirportEntry
import com.skyguard.flight.AirportMonitorState
import com.skyguard.flight.AviationRegistry
import com.skyguard.flight.FidsState
import com.skyguard.flight.FlightStatus
import com.skyguard.flight.StatusTone
import com.skyguard.flight.airportLocalDate
import com.skyguard.flight.airportClock
import com.skyguard.flight.airportSearchText
import com.skyguard.flight.airportTerminal
import com.skyguard.flight.flightNumberFromSearch
import com.skyguard.flight.flightStatus
import com.skyguard.flight.knownField
import com.skyguard.flight.officialAirportBoardUrl
import com.skyguard.flight.scheduleAirportLabel
import com.skyguard.flight.today

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AirportsTab(
    airports: List<AirportMonitorState>,
    isLoading: Boolean,
    subscribed: Set<String>,
    favorites: Set<String> = emptySet(),
    searchQuery: String,
    onSearchQuery: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (AirportMonitorState) -> Unit,
    onOpenRegistryAirport: (String) -> Unit,
    onToggleSubscription: (String) -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    contentPadding: PaddingValues,
) {
    var selectedSection by rememberSaveable { mutableStateOf(0) }
    val showFavoritesOnly = selectedSection == 1
    val sourceAirports = if (showFavoritesOnly) {
        airports.filter { it.iata in favorites }
    } else airports

    val filteredAirports: List<AirportMonitorState> = if (searchQuery.isBlank()) {
        sourceAirports
    } else {
        sourceAirports.filter { AviationRegistry.matchesMonitor(it, searchQuery) }
    }

    // Поиск из офлайн-реестра для добавления нового аэропорта
    val registryRevision by AviationRegistry.airportRevision.collectAsState()
    val suggestions = airportSuggestions(searchQuery, true)
    val registrySuggestions = remember(searchQuery, sourceAirports, registryRevision, suggestions) {
        if (searchQuery.isNotBlank() && searchQuery.length >= 2) {
            val displayed = sourceAirports.flatMap { listOf(it.iata, it.icao) }.toSet()
            suggestions
                .filterNot { it.lookupCode in displayed || it.icao in displayed }
        } else emptyList()
    }

    Column(modifier = Modifier.fillMaxSize().padding(contentPadding)) {
        PrimaryTabRow(
            selectedTabIndex = selectedSection,
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            Tab(
                selected = selectedSection == 0,
                onClick = { selectedSection = 0 },
                text = { Text(stringResource(R.string.ui_airports_all)) },
            )
            Tab(
                selected = selectedSection == 1,
                onClick = { selectedSection = 1 },
                text = {
                    val label = stringResource(R.string.ui_airports_favorites)
                    Text(if (favorites.isNotEmpty()) "$label (${favorites.size})" else label)
                },
            )
        }

        PullToRefreshBox(isRefreshing = isLoading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQuery,
                        label = { Text(stringResource(R.string.ui_airport_search)) },
                        placeholder = { Text(stringResource(R.string.ui_airport_example)) },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            { IconButton(onClick = { onSearchQuery("") }) { Icon(Icons.Default.Close, stringResource(R.string.ui_clear_search)) } }
                        } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item {
                    Text(
                        stringResource(
                            if (showFavoritesOnly) R.string.ui_favorites_search_hint else R.string.ui_airport_search_hint
                        ),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (filteredAirports.isEmpty() && registrySuggestions.isEmpty() && !isLoading) {
                    item {
                        if (showFavoritesOnly && searchQuery.isBlank()) {
                            EmptyState(
                                Icons.Outlined.StarBorder,
                                stringResource(R.string.ui_favorites_empty),
                                stringResource(R.string.ui_favorites_empty_hint),
                            )
                        } else {
                            EmptyState(Icons.Outlined.LocalAirport, stringResource(R.string.ui_airport_not_found), stringResource(R.string.ui_try_another_search))
                        }
                    }
                }

                filteredAirports.forEach { ap ->
                    item(key = ap.iata) {
                        AirportCard(
                            ap = ap,
                            isSubscribed = ap.iata in subscribed,
                            isFavorite = ap.iata in favorites,
                            onClick = { onOpen(ap) },
                            onBell = { onToggleSubscription(ap.iata) },
                            onFavorite = { onToggleFavorite(ap.iata) },
                        )
                    }
                }

                if (registrySuggestions.isNotEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.ui_registry_airports),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    registrySuggestions.forEach { entry ->
                        val isFav = entry.lookupCode in favorites
                        item(key = "reg_${entry.registryKey}") {
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable { onOpenRegistryAirport(entry.lookupCode) },
                                shape = MaterialTheme.shapes.small,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${entry.displayCity(LocalContext.current.uiLocale())} · ${entry.lookupCode}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                        Text("${entry.displayName(LocalContext.current.uiLocale())} · ${entry.icao}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { onToggleFavorite(entry.lookupCode) }) {
                                        Icon(
                                            if (isFav) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                            contentDescription = stringResource(
                                                if (isFav) R.string.ui_favorite_remove else R.string.ui_favorite_add
                                            ),
                                            tint = if (isFav) SkyTheme.colors.warn else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (entry.country.equals("RU", ignoreCase = true)) {
                                        IconButton(onClick = { onToggleSubscription(entry.lookupCode) }) {
                                            Icon(Icons.Default.Add, stringResource(R.string.ui_subscribe), tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun airportCountryLabel(countryCode: String): String {
    val code = countryCode.trim().uppercase()
    if (!code.matches(Regex("[A-Z]{2}"))) return code
    val flag = String(Character.toChars(0x1F1E6 + code[0].code - 'A'.code)) +
        String(Character.toChars(0x1F1E6 + code[1].code - 'A'.code))
    val countryLocale = Locale.Builder().setRegion(code).build()
    val appLocale = LocalConfiguration.current.locales[0]
    val name = countryLocale.getDisplayCountry(appLocale)
    return stringResource(R.string.airport_country_format, flag, name.ifBlank { code })
}

@Composable
private fun AirportLocalClock(airport: AirportMonitorState) {
    val airportZone = remember(airport.timeZoneId) {
        airport.timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    } ?: return
    var now by remember(airport.iata) { mutableStateOf(Instant.now()) }
    LaunchedEffect(airport.iata) {
        while (true) {
            delay(30.seconds)
            now = Instant.now()
        }
    }
    val deviceTime = now.atZone(ZoneId.systemDefault())
    val airportTime = now.atZone(airportZone)
    val differenceMinutes = (airportTime.offset.totalSeconds - deviceTime.offset.totalSeconds) / 60
    val differenceLabel = when {
        differenceMinutes == 0 -> stringResource(R.string.airport_time_same_as_phone)
        else -> {
            val absolute = kotlin.math.abs(differenceMinutes)
            val hours = absolute / 60
            val minutes = absolute % 60
            val amount = listOfNotNull(
                hours.takeIf { it > 0 }?.let { stringResource(R.string.airport_time_hours, it) },
                minutes.takeIf { it > 0 }?.let { stringResource(R.string.airport_time_minutes, it) },
            ).joinToString(" ")
            if (differenceMinutes > 0) {
                stringResource(R.string.airport_time_offset_ahead, amount)
            } else {
                stringResource(R.string.airport_time_offset_behind, amount)
            }
        }
    }
    Text(
        stringResource(
            R.string.airport_local_time,
            airportTime.format(DateTimeFormatter.ofPattern("HH:mm")),
            differenceLabel,
        ),
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AirportCard(
    ap: AirportMonitorState,
    isSubscribed: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onBell: () -> Unit,
    onFavorite: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(ap.iata, fontSize = 24.sp, fontWeight = FontWeight.Black)
                        ap.weatherGlyph?.let { Text(it, fontSize = 20.sp) }
                        ap.temperatureC?.let { Text("$it°C", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = temperatureInk(it)) }
                    }
                    Text(
                        listOfNotNull(ap.displayCity(LocalContext.current.uiLocale()), ap.displayName(LocalContext.current.uiLocale()), ap.icao).joinToString(" · "),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ap.countryCode?.let { Text(airportCountryLabel(it), fontSize = 12.sp) }
                    if (ap.timeZoneId != null) AirportLocalClock(ap)
                    val airportFacts = listOfNotNull(
                        ap.elevationMeters?.let { stringResource(R.string.airport_elevation_format, it) },
                        ap.runwaysCount?.let { stringResource(R.string.airport_runways_format, it) },
                    )
                    if (airportFacts.isNotEmpty()) {
                        Text(airportFacts.joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onFavorite) {
                        Icon(
                            if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = stringResource(
                                if (isFavorite) R.string.ui_favorite_remove else R.string.ui_favorite_add
                            ),
                            tint = if (isFavorite) SkyTheme.colors.warn else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (ap.isRussianAirport) {
                        IconButton(onClick = onBell) {
                            Icon(
                                if (isSubscribed) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone,
                                contentDescription = stringResource(R.string.ui_notifications),
                                tint = if (isSubscribed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (ap.isRussianAirport) {
                    ap.airspaceStatus?.let { st ->
                        val tone = st.tone()
                        val shouldPulse = tone == StatusTone.BAD || tone == StatusTone.WARN
                        if (shouldPulse) {
                            val ctx = LocalContext.current
                            val animOn = remember(ctx) {
                                runCatching {
                                    android.provider.Settings.Global.getFloat(
                                        ctx.contentResolver,
                                        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                                        1f,
                                    ) > 0f
                                }.getOrDefault(true)
                            }
                            val pulseAlpha = if (animOn) {
                                val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "favtPulse")
                                tr.animateFloat(
                                    initialValue = 1f,
                                    targetValue = 0.58f,
                                    animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                                        animation = androidx.compose.animation.core.tween(2000),
                                        repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
                                    ),
                                    label = "favtAlpha",
                                ).value
                            } else 1f
                            Box(Modifier.graphicsLayer { alpha = pulseAlpha }) {
                                StatusPill(st.title, tone)
                            }
                        } else {
                            StatusPill(st.title, tone)
                        }
                    } ?: StatusPill(stringResource(R.string.ui_no_rosaviatsiya_data), StatusTone.NEUTRAL)
                }
                ap.weatherSeverity?.let { StatusPill(it.title, it.tone()) } ?: StatusPill(stringResource(R.string.ui_no_metar), StatusTone.NEUTRAL)
            }
            com.skyguard.flight.severeWeatherReason(ap)?.let { Text(it, fontSize = 13.sp, color = SkyTheme.colors.bad) }
            val weatherDetails = listOfNotNull(
                ap.forecastLabel(),
                ap.apparentTempC?.let { stringResource(R.string.text_apparent_temp, it) },
                ap.windMs?.let { w -> stringResource(R.string.text_wind_speed, w) },
                (ap.daylightMinutes?.let { uiDuration(it) } ?: ap.daylightHours)?.let { stringResource(R.string.text_daylight_lower, it) },
            )
            if (weatherDetails.isNotEmpty()) {
                Text(weatherDetails.joinToString(" · "), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            }
            val weatherNow = sourceClock()
            val context = LocalContext.current
            listOf(R.string.source_metar to ap.metarReading, R.string.source_open_meteo to ap.forecastReading)
                .forEach { (label, reading) ->
                    if (reading != null && (reading.issue != null || reading.isSaved(weatherNow))) {
                        Text(
                            stringResource(label) + " · " + context.weatherSourceDetails(reading, ap.timeZoneId, weatherNow),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            ap.koverDetails?.takeIf { ap.isRussianAirport }?.let {
                Surface(shape = MaterialTheme.shapes.small, color = SkyTheme.colors.warnBg) {
                    Text(it, Modifier.padding(10.dp), fontSize = 13.sp, color = SkyTheme.colors.onWarnBg)
                }
            }
        }
    }
}

// ============================ Табло аэропорта ============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FidsDialog(
    loadPilot: suspend (String, String, Boolean) -> com.skyguard.flight.FidsDirectionState,
    loadVariFlightLive: (suspend (String, String, Boolean) -> com.skyguard.flight.FidsDirectionState)? = null,
    state: FidsState,
    tracked: List<com.skyguard.flight.TrackedFlight>,
    snackbar: androidx.compose.material3.SnackbarHostState,
    busyKeys: Set<String>,
    onDirection: (Boolean) -> Unit,
    onDate: (String) -> Unit,
    onRetry: () -> Unit,
    onTrack: (AdbFidsItemDto, Boolean) -> Unit,
    onOpenTracked: ((com.skyguard.flight.TrackedFlight) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val airport = state.airport ?: return
    var pilot by remember(airport.iata, state.date, state.isDeparture) {
        mutableStateOf<com.skyguard.flight.FidsDirectionState?>(null)
    }
    var vfLive by remember(airport.iata, state.date, state.isDeparture) {
        mutableStateOf<com.skyguard.flight.FidsDirectionState?>(null)
    }
    LaunchedEffect(airport.iata, state.date, state.isDeparture, pilot?.isLoading) {
        if (pilot?.isLoading == true) pilot = loadPilot(airport.iata, state.date, state.isDeparture)
    }
    LaunchedEffect(airport.iata, state.date, state.isDeparture, vfLive?.isLoading) {
        if (vfLive?.isLoading == true && loadVariFlightLive != null) {
            vfLive = loadVariFlightLive(airport.iata, state.date, state.isDeparture)
        }
    }
    val direction = vfLive?.takeIf { it.rows.isNotEmpty() }
        ?: pilot?.takeIf { it.rows.isNotEmpty() }
        ?: state.selected
    val usingVfLive = vfLive != null && direction === vfLive
    val usingPilot = pilot != null && direction === pilot
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val officialBoard = officialAirportBoardUrl(airport.iata, state.isDeparture)
    var officialLinkFailed by rememberSaveable(airport.iata, state.isDeparture) { mutableStateOf(false) }
    var query by rememberSaveable(airport.iata, state.routeFilter) { mutableStateOf(state.routeFilter) }
    val registryRevision by AviationRegistry.airportRevision.collectAsState()
    val zone = airport.timeZoneId ?: AviationRegistry.findAirport(airport.iata)?.timeZoneId
    val ordered = remember(direction.rows, zone) {
        direction.rows.sortedBy { it.boardInstant(zone) ?: Instant.MAX }
    }
    val matches = airportSuggestions(if (query == state.routeFilter) "" else query, false)
    val matchingAirports = remember(matches) { matches.mapTo(mutableSetOf()) { it.iata } }
    val visible = remember(ordered, query, matchingAirports) {
        val term = airportSearchText(query)
        val number = flightNumberFromSearch(query)
        if (query.isBlank()) ordered
        else if (query == state.routeFilter) ordered.filter { it.movement?.airport?.iata == query }
        else ordered.filter { row ->
            val other = row.movement?.airport
            (number.isNotEmpty() && (FlightIdentity.normalize(row.number.orEmpty()) == number ||
                FlightIdentity.normalize(row.callSign.orEmpty()) == number)) ||
                (other?.iata?.let { it in matchingAirports } == true) ||
                (term.isNotEmpty() && listOf(row.number, row.callSign, other?.name, other?.shortName, other?.municipalityName,
                    other?.iata, other?.icao, row.airline?.name).any { it != null && term in airportSearchText(it) })
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            SkyGuardBrandMark(
                                screenTitle = stringResource(R.string.text_flight_board, airport.iata),
                                subtitle = "${airport.displayCity(LocalContext.current.uiLocale())} · ${if (usingPilot) "AeroDataBox" else direction.sourceLabel ?: stringResource(R.string.ui_yandex_schedules)}",
                            )
                        },
                        navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ui_back)) } },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    )
                    PrimaryTabRow(selectedTabIndex = if (state.isDeparture) 0 else 1, containerColor = MaterialTheme.colorScheme.background) {
                        Tab(selected = state.isDeparture, onClick = { onDirection(true) }, text = { Text(stringResource(R.string.ui_departures)) })
                        Tab(selected = !state.isDeparture, onClick = { onDirection(false) }, text = { Text(stringResource(R.string.ui_arrivals)) })
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                DateSelector(state.date, onDate, Modifier.padding(horizontal = 16.dp), zone)
                val isBoardToday = remember(airport.iata, state.date, zone) {
                    (com.skyguard.flight.AirportSunCalculator.localNowForAirport(zone)?.toLocalDate()?.toString() ?: com.skyguard.flight.today()) == state.date
                }
                if (loadVariFlightLive != null && (usingVfLive || (isBoardToday && state.selected.sourceLabel == null))) {
                    TextButton(
                        onClick = {
                            if (usingVfLive) {
                                vfLive = null
                            } else {
                                pilot = null
                                vfLive = com.skyguard.flight.FidsDirectionState(isLoading = true)
                            }
                        },
                        enabled = vfLive?.isLoading != true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(when {
                            usingVfLive -> com.skyguard.flight.tr("Вернуться к расписанию Яндекса", "Back to Yandex schedule")
                            vfLive?.isLoading == true -> com.skyguard.flight.tr("Загружаем живое табло VariFlight MCP…", "Loading VariFlight MCP live board…")
                            else -> com.skyguard.flight.tr("Живое табло · VariFlight MCP", "Live board · VariFlight MCP")
                        })
                    }
                    vfLive?.error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
                }
                if (usingPilot || (!usingVfLive && com.skyguard.flight.pilotDay(airport.iata, System.currentTimeMillis(), zone) == state.date)) {
                    TextButton(
                        onClick = {
                            vfLive = null
                            pilot = if (usingPilot) null else com.skyguard.flight.FidsDirectionState(isLoading = true)
                        },
                        enabled = pilot?.isLoading != true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(stringResource(when {
                            usingPilot -> R.string.sg_back_board
                            pilot?.isLoading == true -> R.string.sg_loading
                            else -> R.string.sg_load_board
                        }))
                    }
                    pilot?.error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
                }
                if (officialBoard != null) {
                    TextButton(
                        onClick = { officialLinkFailed = runCatching { uriHandler.openUri(officialBoard) }.isFailure },
                        modifier = Modifier.padding(horizontal = 12.dp),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(stringResource(R.string.flight_official_board, airport.iata))
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    if (officialLinkFailed) {
                        Text(
                            stringResource(R.string.flight_official_link_error),
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.ui_board_search)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, stringResource(R.string.ui_clear_search)) } }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )

                if (direction.rows.isNotEmpty() || direction.receivedAt != null) {
                    val total = direction.total?.takeIf { it >= direction.rows.size }
                    val count = if (direction.rows.isEmpty()) null else if (total != null) {
                        stringResource(R.string.board_loaded_total, direction.rows.size, total)
                    } else stringResource(R.string.board_loaded_count, direction.rows.size)
                    val receipt = direction.receivedAt?.let { context.sourceReceipt(it, zone) }
                    Text(
                        listOfNotNull(count, receipt).joinToString(" · "),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    direction.fallbackNote?.let { note ->
                        Text(
                            note,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = SkyTheme.colors.accent,
                        )
                    }
                    if (!usingPilot && !usingVfLive && direction.sourceLabel == null && direction.rows.isNotEmpty()) {
                        YandexAttribution(direction.yandexCopyright, Modifier.padding(horizontal = 16.dp))
                    }
                }

                key(airport.iata, state.date, state.isDeparture, usingPilot, query) {
                    val list = rememberLazyListState()
                    var positioned by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(visible, direction.isLoading, zone) {
                        if (positioned || visible.isEmpty()) return@LaunchedEffect
                        if (list.isScrollInProgress || list.firstVisibleItemIndex != 0 ||
                            list.firstVisibleItemScrollOffset != 0 || query != state.routeFilter) {
                            positioned = true
                            return@LaunchedEffect
                        }
                        val index = initialBoardIndex(visible, state.date, zone, Instant.now(), direction.isLoading)
                            ?: return@LaunchedEffect
                        if (index > 0) list.scrollToItem(index + if (query.isNotBlank()) 1 else 0)
                        positioned = true
                    }
                    LazyColumn(state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
                        if (query.isNotBlank() && visible.isNotEmpty()) {
                            item {
                                Text(
                                    stringResource(R.string.text_found_count, visible.size),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        items(visible) { row ->
                            val scheduled = row.movement?.scheduledTime
                            val date = airportLocalDate(scheduled?.local, scheduled?.utc, zone) ?: state.date
                            val addKey = row.boardAddKey(airport.iata, state.isDeparture, date)
                            val matchedTracked = remember(row, tracked, zone) {
                                tracked.firstOrNull { row.isTrackedOnBoard(listOf(it), airport.iata, state.isDeparture, zone) }
                            }
                            val added = addKey in state.addedKeys || matchedTracked != null
                            FidsRow(
                                item = row,
                                isDeparture = state.isDeparture,
                                iata = airport.iata,
                                zone = zone,
                                busy = addKey in busyKeys,
                                added = added,
                                onOpen = if (matchedTracked != null && onOpenTracked != null) { { onOpenTracked(matchedTracked) } } else null,
                            ) {
                                onTrack(row, state.isDeparture)
                            }
                        }
                        when {
                            direction.isLoading -> item {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Text(stringResource(if (direction.rows.isEmpty()) R.string.ui_loading_board else R.string.board_partial_loading))
                                }
                            }
                            direction.error != null -> item {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (direction.rows.isNotEmpty()) Text(stringResource(R.string.board_partial_error))
                                    if (query.isNotBlank() && visible.isEmpty() && direction.rows.isNotEmpty()) {
                                        Text(stringResource(R.string.board_no_loaded_matches))
                                    }
                                    MessageList(listOf(direction.error))
                                    Button(onClick = onRetry, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_retry)) }
                                }
                            }
                            visible.isEmpty() -> item {
                                if (direction.rows.isEmpty()) {
                                    EmptyState(Icons.Outlined.LocalAirport, stringResource(R.string.ui_no_flights), stringResource(R.string.ui_no_flights_for_date))
                                } else {
                                    EmptyState(Icons.Default.Search, stringResource(R.string.ui_no_results), stringResource(R.string.ui_change_flight_query))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FidsRow(
    item: AdbFidsItemDto,
    isDeparture: Boolean,
    iata: String,
    zone: String?,
    busy: Boolean,
    added: Boolean,
    onOpen: (() -> Unit)? = null,
    onTrack: () -> Unit,
) {
    val context = LocalContext.current
    val m = item.movement
    val scheduled = airportClock(m?.scheduledTime?.local, m?.scheduledTime?.utc, zone)
    val revised = listOf(m?.gateTime, m?.runwayTime, m?.revisedTime, m?.predictedTime)
        .firstNotNullOfOrNull { airportClock(it?.local, it?.utc, zone) }
    val status = FlightStatus.fromAeroDataBox(item.status)
    val normalizedNumber = item.number?.let { displayFlightNumber(flightNumberFromSearch(it).ifBlank { it }) }
    val airlineCode = normalizedNumber?.let { num ->
        Regex("^([A-Z]{2,3}|[A-Z]\\d|\\d[A-Z])(?=\\d)").find(num)?.groupValues?.getOrNull(1)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .then(when {
                onOpen != null -> Modifier.clickable(onClick = onOpen)
                !item.number.isNullOrBlank() -> Modifier.clickable(onClick = onTrack)
                else -> Modifier
            })
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(70.dp)) {
            Text(scheduled ?: "—", fontWeight = FontWeight.Black, fontSize = 18.sp, fontFamily = FontFamily.Monospace)
            if (revised != null && revised != scheduled) {
                Text(revised, color = SkyTheme.colors.warn, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!normalizedNumber.isNullOrBlank()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            normalizedNumber,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 0.5.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                val carrierText = com.skyguard.flight.carrierLabel(
                    item.airline?.iata?.takeIf(String::isNotBlank) ?: item.airline?.icao?.takeIf(String::isNotBlank)
                        ?: com.skyguard.flight.carrierPrefix(normalizedNumber), item.airline?.name)
                if (carrierText != null) {
                    Text(
                        carrierText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (airlineCode != null) {
                    Text(
                        airlineCode,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val airport = m?.airport
            val entry = AviationRegistry.findAirport(airport?.iata, airport?.icao, airport?.name)
            val code = entry?.lookupCode ?: airport?.iata ?: airport?.icao
            val cityLabel = entry?.displayCity(context.uiLocale())
                ?: airport?.municipalityName?.takeIf(String::isNotBlank)
                ?: com.skyguard.flight.internationalName(airport?.name, airport?.shortName)
                ?: scheduleAirportLabel(
                    entry, context.uiLocale(), code,
                    fallbackCity = airport?.municipalityName, fallbackName = airport?.name ?: airport?.shortName,
                )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (isDeparture) Icons.Outlined.FlightTakeoff else Icons.Outlined.FlightLand,
                    stringResource(if (isDeparture) R.string.ui_departures else R.string.ui_arrivals),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                if (!code.isNullOrBlank()) {
                    Text(
                        code,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    cityLabel?.takeIf { it != code } ?: if (code.isNullOrBlank()) stringResource(R.string.text_airport_unspecified) else "",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val extra = listOfNotNull(
                airportTerminal(iata, m?.terminal)?.let { stringResource(R.string.text_board_terminal, it) },
                knownField(m?.gate)?.let { stringResource(R.string.text_board_gate, it) },
                knownField(m?.baggageBelt)?.let { stringResource(R.string.text_board_belt, it) },
            )
            if (extra.isNotEmpty()) {
                Text(
                    extra.joinToString(" · "),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (status != null) {
            StatusPill(context.flightStatus(status, item.status).orEmpty(), status.tone)
            Spacer(Modifier.width(4.dp))
        }
        if (busy) {
            CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp), strokeWidth = 2.dp)
        } else if (added) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, stringResource(R.string.ui_already_tracking), tint = MaterialTheme.colorScheme.primary)
            }
        } else {
            IconButton(onClick = onTrack, enabled = !item.number.isNullOrBlank()) { Icon(Icons.Default.Add, stringResource(R.string.ui_track)) }
        }
    }
}

// ============================ Карточка информации об аэропорте ============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AirportDetailsDialog(
    insightKeys: com.skyguard.flight.ApiKeys? = null,
    airport: AirportMonitorState,
    personal: AirportPersonal = AirportPersonal(),
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onToggleLink: (AirportLinkKind) -> Unit = {},
    onSaveNote: (String) -> Unit = {},
    onOpenFids: (AirportMonitorState) -> Unit,
    onSearchFromAirport: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val weatherNow = sourceClock()
    val metarExpired = airport.metarReading?.isExpired(weatherNow) == true
    val forecastExpired = airport.forecastReading?.isExpired(weatherNow) == true
    val temperatureExpired = if (airport.temperatureFromMetar == true) metarExpired else forecastExpired
    var mapsFailed by rememberSaveable(airport.iata) { mutableStateOf(false) }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = {
                        SkyGuardBrandMark(
                            screenTitle = "${airport.displayCity(context.uiLocale())} (${airport.iata})",
                            subtitle = airport.displayName(context.uiLocale()) ?: airport.icao,
                        )
                    },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.ui_close)) } },
                    actions = {
                        if (onToggleFavorite != null) {
                            IconButton(onClick = onToggleFavorite) {
                                Icon(
                                    if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                    contentDescription = stringResource(
                                        if (isFavorite) R.string.ui_favorite_remove else R.string.ui_favorite_add
                                    ),
                                    tint = if (isFavorite) SkyTheme.colors.warn else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val stackActions = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FilledTonalButton(
                                onClick = { onOpenFids(airport) },
                                modifier = (if (stackActions) Modifier.fillMaxWidth() else Modifier.weight(1f)).heightIn(min = 42.dp),
                                shape = MaterialTheme.shapes.small,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            ) {
                                Icon(Icons.Outlined.Schedule, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.ui_open_flight_board))
                            }
                            if (onSearchFromAirport != null) {
                                OutlinedButton(
                                    onClick = { onSearchFromAirport(airport.iata) },
                                    modifier = Modifier.heightIn(min = 42.dp),
                                    shape = MaterialTheme.shapes.small,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                ) {
                                    Icon(Icons.Default.Search, stringResource(R.string.ui_search), modifier = Modifier.size(18.dp))
                                }
                            }
                            if (airport.latitude != null && airport.longitude != null) {
                                OutlinedButton(
                                    onClick = {
                                        val name = AviationRegistry.findAirport(airport.iata)?.nameEn
                                        val destination = name?.let { "$it (${airport.iata})" } ?: "${airport.latitude},${airport.longitude}"
                                        val route = Uri.parse("https://www.google.com/maps/dir/").buildUpon()
                                            .appendQueryParameter("api", "1")
                                            .appendQueryParameter("destination", destination)
                                            .build()
                                        val maps = Intent(Intent.ACTION_VIEW, route).setPackage("com.google.android.apps.maps")
                                        mapsFailed = runCatching { context.startActivity(maps) }.isFailure &&
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, route)) }.isFailure
                                    },
                                    modifier = Modifier.heightIn(min = 42.dp),
                                    shape = MaterialTheme.shapes.small,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                ) {
                                    Image(
                                        painter = painterResource(R.drawable.ic_google_maps_pin),
                                        contentDescription = stringResource(R.string.airport_route_button),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Maps")
                                }
                            }
                        }
                        if (mapsFailed) Text(stringResource(R.string.airport_link_unavailable), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (airport.countryCode?.matches(Regex("[A-Z]{2}")) == true && airport.countryCode != "RU") item {
                    InsightPanel(insightKeys, com.skyguard.flight.InsightTarget(station = airport.iata, country = airport.countryCode))
                }
                item {
                    Card(
                        shape = MaterialTheme.shapes.small,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        val locale = context.uiLocale()
                        val tzHuman = friendlyTimeZoneLabel(airport.timeZoneId, locale = locale)
                        val infoTiles = buildList {
                            add(Triple(Icons.Outlined.ConfirmationNumber, stringResource(R.string.ui_iata_icao), "${airport.iata} / ${airport.icao}"))
                            airport.countryCode?.let {
                                add(Triple(Icons.Outlined.Public, stringResource(R.string.airport_country_label), airportCountryLabel(it)))
                            }
                            airport.runwaysCount?.let {
                                add(Triple(Icons.Outlined.FlightTakeoff, stringResource(R.string.ui_runways), "$it"))
                            }
                            airport.elevationMeters?.let {
                                add(Triple(Icons.Outlined.Terrain, stringResource(R.string.ui_elevation), stringResource(R.string.text_meters, it)))
                            }
                            if (airport.latitude != null && airport.longitude != null) {
                                add(Triple(Icons.Outlined.LocationOn, stringResource(R.string.ui_coordinates), "%.3f, %.3f".format(airport.latitude, airport.longitude)))
                            }
                            tzHuman?.let {
                                add(Triple(Icons.Outlined.Schedule, stringResource(R.string.ui_time_zone), it))
                            }
                        }
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(stringResource(R.string.ui_airport_information), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    airport.displayCity(locale),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (airport.timeZoneId != null) AirportLocalClock(airport)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                infoTiles.chunked(2).forEach { pair ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        pair.forEach { (icon, label, value) ->
                                            Surface(
                                                modifier = Modifier.weight(1f),
                                                shape = MaterialTheme.shapes.small,
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            ) {
                                                Column(
                                                    Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                                ) {
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Icon(
                                                            icon,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(14.dp),
                                                            tint = MaterialTheme.colorScheme.primary,
                                                        )
                                                        Text(
                                                            label.uppercase(),
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                    Text(
                                                        value,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                if (airport.latitude != null && airport.longitude != null) {
                    item {
                        AirportTerminalMiniMap(
                            iata = airport.iata,
                            lat = airport.latitude,
                            lon = airport.longitude,
                        )
                    }
                }
                item { AirportGuideSection(airport.iata, personal, onToggleLink, onSaveNote) }
                item {
                    Card(
                        shape = MaterialTheme.shapes.small,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = listOfNotNull(airport.weatherGlyph.takeUnless { forecastExpired },
                                        airport.forecastLabel().takeUnless { forecastExpired } ?: stringResource(R.string.ui_weather)).joinToString(" "),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                airport.temperatureC?.takeUnless { temperatureExpired }?.let {
                                    Text("$it°C", fontSize = 24.sp, fontWeight = FontWeight.Black, color = temperatureInk(it))
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                airport.airspaceStatus?.takeIf { airport.isRussianAirport }
                                    ?.let { StatusPill(it.title, it.tone()) }
                                airport.weatherSeverity?.takeUnless { metarExpired }?.let { StatusPill(it.title, it.tone()) }
                            }
                            KeyValueRow(stringResource(R.string.source_metar), context.weatherSourceDetails(airport.metarReading, airport.timeZoneId, weatherNow))
                            KeyValueRow(stringResource(R.string.source_open_meteo), context.weatherSourceDetails(airport.forecastReading, airport.timeZoneId, weatherNow))
                            airport.apparentTempC?.takeUnless { forecastExpired }?.let { KeyValueRow(stringResource(R.string.ui_feels_like), "$it°C") }
                            airport.humidityPercent?.takeUnless { forecastExpired }?.let { KeyValueRow(stringResource(R.string.ui_humidity), "$it%") }
                            airport.pressureHpa?.takeUnless { forecastExpired }?.let { hpa ->
                                val mmHg = WuWeatherUtils.hpaToMmHg(hpa.toDouble())
                                val text = if (mmHg != null) stringResource(R.string.ap_mmhg, stringResource(R.string.text_hpa, hpa), mmHg) else stringResource(R.string.text_hpa, hpa)
                                KeyValueRow(stringResource(R.string.ui_pressure), text)
                            }
                            airport.windMs?.takeUnless { metarExpired || forecastExpired }?.let { wind ->
                                val parts = buildList {
                                    add(stringResource(R.string.text_meters_per_second, wind))
                                    airport.gustMs?.takeIf { it > wind }?.let { add(stringResource(R.string.ap_gusts_up_to, it)) }
                                }
                                KeyValueRow(stringResource(R.string.ui_wind), parts.joinToString(" · "))
                            }
                            airport.visibilityMeters?.takeUnless { metarExpired }?.let { KeyValueRow(stringResource(R.string.ui_visibility), stringResource(R.string.text_meters, it)) }

                            // Расширенные показатели в стиле WuDailyForecast (облачность, порывы, UV, осадки, световой день, AQI / PM2.5 / пыльца).
                            val resContext = LocalContext.current
                            val displayLocale = LocalConfiguration.current.locales[0]
                            var readings by remember(airport.iata, airport.latitude, airport.longitude) {
                                mutableStateOf<Pair<com.skyguard.flight.OpenMeteoForecastResponse?, com.skyguard.flight.AirQualityCurrent?>?>(null)
                            }
                            LaunchedEffect(airport.iata, airport.latitude, airport.longitude) {
                                val lat = airport.latitude ?: return@LaunchedEffect
                                val lon = airport.longitude ?: return@LaunchedEffect
                                readings = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    val forecast = runCatching { OpenMeteoClient.api.getForecast(latitude = lat, longitude = lon) }.getOrNull()
                                    val air = runCatching { OpenMeteoAirQualityClient.api.getAirQuality(latitude = lat, longitude = lon).current }.getOrNull()
                                    forecast to air
                                }
                            }
                            val extraWeather = remember(readings, displayLocale, resContext) {
                                val cur = readings?.first?.current
                                val day0 = readings?.first?.daily
                                val aq = readings?.second
                                buildList<Pair<String, String>> {
                                    cur?.cloudCover?.let { add(resContext.getString(R.string.ap_cloud_cover) to "$it%") }
                                    cur?.windGusts?.let { g ->
                                        val dir = WuWeatherUtils.windCompassLabel(cur.windDirection)
                                        add(resContext.getString(R.string.ap_wind_gusts) to listOfNotNull(resContext.getString(R.string.text_meters_per_second, g.toInt()), dir).joinToString(" · "))
                                    }
                                    day0?.uvIndexMax?.firstOrNull()?.let { uv ->
                                        add(resContext.getString(R.string.ap_uv_max) to airportDecimal(uv, displayLocale))
                                    }
                                    val rain = day0?.rainSum?.firstOrNull() ?: 0.0
                                    val snow = day0?.snowfallSum?.firstOrNull() ?: 0.0
                                    if (rain >= 0.5 || snow >= 0.5) {
                                        val pText = listOfNotNull(
                                            if (rain >= 0.5) resContext.getString(R.string.ap_rain_mm, airportDecimal(rain, displayLocale)) else null,
                                            if (snow >= 0.5) resContext.getString(R.string.ap_snow_cm, airportDecimal(snow, displayLocale)) else null,
                                        ).joinToString(" · ")
                                        add(resContext.getString(R.string.ap_precip_day) to pText)
                                    }
                                    val aqi = aq?.europeanAqi?.toInt()
                                    val label = WuWeatherUtils.aqiLabel(aqi)
                                    if (aqi != null) {
                                        add(resContext.getString(R.string.ap_air_quality) to "AQI $aqi" + (label?.let { " · $it" } ?: ""))
                                    }
                                    aq?.pm25?.let { add("PM2.5" to (airportDecimal(it, displayLocale) + " µg/m³")) }
                                    val pollenPeak = listOfNotNull(aq?.birchPollen, aq?.grassPollen, aq?.ragweedPollen).maxOrNull() ?: 0.0
                                    if (pollenPeak >= 10.0) {
                                        add(resContext.getString(R.string.ap_pollen) to resContext.getString(R.string.ap_pollen_peak, pollenPeak.toInt()))
                                    }
                                }
                            }
                            if (extraWeather.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val columns = if (LocalConfiguration.current.screenWidthDp < 380 || LocalConfiguration.current.fontScale > 1.15f) 1 else 2
                                    extraWeather.chunked(columns).forEach { pair ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            pair.forEach { (lbl, valText) ->
                                                InfoTile(label = lbl, value = valText, modifier = Modifier.weight(1f), lineLimit = Int.MAX_VALUE)
                                            }
                                            if (pair.size < columns) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                            if (airport.timeZoneId != null || airport.sunrise != null || airport.sunset != null) {
                                DaylightTimeline(airport)
                            }

                            if (!forecastExpired && airport.dailyForecast.isNotEmpty()) {
                                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                Text(stringResource(R.string.ui_forecast), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                var selectedDayIndex by remember(airport.iata, airport.dailyForecast.size) { mutableStateOf(0) }
                                val safeIndex = selectedDayIndex.coerceIn(0, airport.dailyForecast.lastIndex)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    airport.dailyForecast.forEachIndexed { idx, item ->
                                        val selected = idx == safeIndex
                                        Surface(
                                            shape = MaterialTheme.shapes.small,
                                            color = Color.Transparent,
                                            border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                                            modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { selectedDayIndex = idx },
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Text(uiDate(item.date) ?: item.date, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                                                Text(item.glyph, fontSize = 20.sp)
                                                val max = item.tempMax?.let { "$it°" } ?: "—"
                                                val min = item.tempMin?.let { "$it°" } ?: "—"
                                                Row {
                                                    Text(max, color = temperatureInk(item.tempMax), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                    Text(" / ", fontSize = 12.sp)
                                                    Text(min, color = temperatureInk(item.tempMin), fontSize = 12.sp)
                                                }
                                                item.precipChance?.takeIf { it > 0 }?.let {
                                                    Text("$it% 💧", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                    }
                                }
                                DailyOverlayChart(airport.dailyForecast)
                                val day = airport.dailyForecast[safeIndex]
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = Color.Transparent,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            listOfNotNull(day.glyph, uiDate(day.date, withWeekday = true) ?: day.date, day.weatherCode?.let { com.skyguard.flight.WuWeatherUtils.weatherCodeLabel(it) } ?: day.description).joinToString(" · "),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        val details = buildList {
                                            day.precipChance?.let { add(stringResource(R.string.ap_day_precip_chance, it)) }
                                            day.rainMm?.takeIf { it >= 0.5 }?.let { add(stringResource(R.string.ap_day_rain, airportDecimal(it, context.uiLocale()))) }
                                            day.snowCm?.takeIf { it >= 0.5 }?.let { add(stringResource(R.string.ap_day_snow, airportDecimal(it, context.uiLocale()))) }
                                            day.gustMs?.takeIf { it > 0 }?.let { add(stringResource(R.string.ap_day_gusts, it)) }
                                            day.uvMax?.takeIf { it > 0.0 }?.let { add("UV max: ${airportDecimal(it, context.uiLocale())}") }
                                        }
                                        if (details.isNotEmpty()) {
                                            Text(details.joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }

                            if (!metarExpired && (airport.weatherSeverity == com.skyguard.flight.WeatherSeverity.SEVERE || airport.weatherSeverity == com.skyguard.flight.WeatherSeverity.MODERATE)) {
                                val accent = if (airport.weatherSeverity == com.skyguard.flight.WeatherSeverity.SEVERE) SkyTheme.colors.onBadBg else SkyTheme.colors.onWarnBg
                                val bg = if (airport.weatherSeverity == com.skyguard.flight.WeatherSeverity.SEVERE) SkyTheme.colors.badBg else SkyTheme.colors.warnBg
                                Surface(shape = MaterialTheme.shapes.small, color = bg, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        com.skyguard.flight.formatSevereWeatherNoticeRu(airport),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        fontSize = 12.sp,
                                        color = accent,
                                    )
                                }
                            }
                            airport.metarRaw?.takeUnless { metarExpired }?.let { raw ->
                                var rawMetarOpen by remember(airport.iata) { mutableStateOf(false) }
                                MetroFold(stringResource(R.string.ap_raw_metar), rawMetarOpen) { rawMetarOpen = !rawMetarOpen }
                                if (rawMetarOpen) {
                                    Text(raw, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (airport.forecastReading != null) OpenMeteoAttribution()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyOverlayChart(days: List<com.skyguard.flight.DailyForecastItem>) {
    val maxTemps = days.map { it.tempMax }
    val minTemps = days.map { it.tempMin }
    if (days.size < 2 || (maxTemps.all { it == null } && minTemps.all { it == null })) return
    val warmColor = SkyTheme.colors.warn
    val coolColor = MaterialTheme.colorScheme.primary
    val rainColor = SkyTheme.colors.accent.copy(alpha = 0.42f)
    val snowColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val labelWarmArgb = warmColor.toArgb()
    val labelCoolArgb = coolColor.toArgb()
    val labelRainArgb = SkyTheme.colors.accent.toArgb()

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .padding(top = 4.dp, bottom = 2.dp),
    ) {
        val w = size.width
        val h = size.height
        val padTop = 18.dp.toPx()
        val padBot = 18.dp.toPx()
        val plotH = (h - padTop - padBot).coerceAtLeast(16f)
        val colW = w / days.size

        // Day column dividers
        for (i in 1 until days.size) {
            val dx = i * colW
            drawLine(dividerColor, Offset(dx, padTop * 0.5f), Offset(dx, h - padBot * 0.4f), strokeWidth = 1f)
        }

        // Precipitation bars (rain / snow)
        val maxWater = days.maxOfOrNull { (it.rainMm ?: 0.0) + (it.snowCm ?: 0.0) * 1.2 }?.coerceAtLeast(4.0) ?: 4.0
        val barW = (colW * 0.34f).coerceIn(8f, 22f)
        val rainPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = labelRainArgb
            textSize = 9.5.sp.toPx()
            textAlign = android.graphics.Paint.Align.CENTER
        }
        days.forEachIndexed { idx, d ->
            val pct = (d.precipChance ?: 0).coerceIn(0, 100)
            val water = (d.rainMm ?: 0.0) + (d.snowCm ?: 0.0) * 1.2
            if (pct > 0 || water >= 0.2) {
                val share = maxOf(pct / 100f * 0.65f, (water / maxWater).toFloat().coerceIn(0f, 1f) * 0.85f)
                val bh = (share * plotH * 0.72f).coerceAtLeast(4f)
                val cx = (idx + 0.5f) * colW
                val isSnow = (d.snowCm ?: 0.0) >= 0.2
                drawRoundRect(
                    color = if (isSnow) snowColor else rainColor,
                    topLeft = Offset(cx - barW / 2f, h - padBot - bh),
                    size = Size(barW, bh),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f, 4f),
                )
                if (pct >= 15) {
                    drawContext.canvas.nativeCanvas.drawText("$pct%", cx, h - 4.dp.toPx(), rainPaint)
                }
            }
        }

        val allVals = (maxTemps + minTemps).filterNotNull()
        val hi = allVals.max().toFloat()
        val lo = allVals.min().toFloat()
        val span = (hi - lo).coerceAtLeast(3f)
        fun yFor(t: Int): Float = padTop + (1f - (t - lo) / span) * plotH

        val hiPts = days.mapIndexedNotNull { idx, d -> d.tempMax?.let { idx to Offset((idx + 0.5f) * colW, yFor(it)) } }
        val loPts = days.mapIndexedNotNull { idx, d -> d.tempMin?.let { idx to Offset((idx + 0.5f) * colW, yFor(it)) } }

        fun smoothPath(pts: List<Offset>): androidx.compose.ui.graphics.Path = androidx.compose.ui.graphics.Path().apply {
            if (pts.isEmpty()) return@apply
            moveTo(pts.first().x, pts.first().y)
            for (i in 0 until pts.lastIndex) {
                val p0 = pts[i]; val p1 = pts[i + 1]
                val midX = (p0.x + p1.x) / 2f
                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
            }
        }

        if (hiPts.size >= 2 && loPts.size >= 2) {
            val band = androidx.compose.ui.graphics.Path().apply {
                addPath(smoothPath(hiPts.map { it.second }))
                val rev = loPts.map { it.second }.reversed()
                lineTo(rev.first().x, rev.first().y)
                for (i in 0 until rev.lastIndex) {
                    val p0 = rev[i]; val p1 = rev[i + 1]
                    val midX = (p0.x + p1.x) / 2f
                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                }
                close()
            }
            drawPath(band, color = warmColor.copy(alpha = 0.12f))
        }
        if (hiPts.size >= 2) {
            drawPath(smoothPath(hiPts.map { it.second }), color = warmColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.5f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        if (loPts.size >= 2) {
            drawPath(smoothPath(loPts.map { it.second }), color = coolColor, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        hiPts.forEach { (_, p) -> drawCircle(warmColor, radius = 4f, center = p) }
        loPts.forEach { (_, p) -> drawCircle(coolColor, radius = 3.5f, center = p) }

        // Label global high & low extremes directly on the curves (WuDailyForecast style)
        val extPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11.sp.toPx()
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            textAlign = android.graphics.Paint.Align.CENTER
        }
        hiPts.maxByOrNull { days[it.first].tempMax ?: Int.MIN_VALUE }?.let { (idx, pt) ->
            val t = days[idx].tempMax ?: return@let
            extPaint.color = labelWarmArgb
            val txt = "${if (t > 0) "+$t" else "$t"}°"
            drawContext.canvas.nativeCanvas.drawText(txt, pt.x.coerceIn(18f, w - 18f), (pt.y - 6.dp.toPx()).coerceAtLeast(11.sp.toPx()), extPaint)
        }
        loPts.minByOrNull { days[it.first].tempMin ?: Int.MAX_VALUE }?.let { (idx, pt) ->
            val t = days[idx].tempMin ?: return@let
            extPaint.color = labelCoolArgb
            val txt = "${if (t > 0) "+$t" else "$t"}°"
            drawContext.canvas.nativeCanvas.drawText(txt, pt.x.coerceIn(18f, w - 18f), (pt.y + 13.dp.toPx()).coerceAtMost(h - 3.dp.toPx()), extPaint)
        }
    }
}

@Composable
private fun DaylightTimeline(airport: AirportMonitorState) {
    DaylightTimelineBar(
        iata = airport.iata,
        timeZoneId = airport.timeZoneId,
        latitude = airport.latitude,
        longitude = airport.longitude,
        fallbackSunrise = airport.sunrise,
        fallbackSunset = airport.sunset,
        fallbackDaylightMinutes = airport.daylightMinutes,
        fallbackDaylightHours = airport.daylightHours,
    )
}

@Composable
internal fun DaylightTimelineBar(
    iata: String,
    timeZoneId: String?,
    latitude: Double?,
    longitude: Double?,
    fallbackSunrise: String? = null,
    fallbackSunset: String? = null,
    fallbackDaylightMinutes: Int? = null,
    fallbackDaylightHours: String? = null,
    highlightTime: java.time.LocalTime? = null,
    highlightLabel: String? = null,
) {
    var deviceTimeMillis by remember(iata) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(iata) {
        while (true) {
            delay(30.seconds)
            deviceTimeMillis = System.currentTimeMillis()
        }
    }
    val airportNow = remember(deviceTimeMillis, timeZoneId) {
        AirportSunCalculator.localNowForAirport(
            timeZoneId,
            ZonedDateTime.ofInstant(Instant.ofEpochMilli(deviceTimeMillis), ZoneId.systemDefault()),
        )
    }
    val solarTimes = remember(iata, airportNow?.toLocalDate(), latitude, longitude) {
        if (latitude != null && longitude != null && airportNow != null) {
            AirportSunCalculator.forDate(latitude, longitude, airportNow.toLocalDate(), timeZoneId)
        } else null
    }
    val sunrise = solarTimes?.sunrise ?: fallbackSunrise?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
    val sunset = solarTimes?.sunset ?: fallbackSunset?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
    val daylight = solarTimes?.daylightMinutes?.let { uiDuration(it) } ?: fallbackDaylightMinutes?.let { uiDuration(it) } ?: fallbackDaylightHours
    val progress = airportNow?.toLocalTime()?.toSecondOfDay()?.div(86_400f)
    val highlightProgress = highlightTime?.toSecondOfDay()?.div(86_400f)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val sunColor = MaterialTheme.colorScheme.tertiary
    val markerColor = MaterialTheme.colorScheme.primary
    val eventColor = SkyTheme.colors.good

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.text_day_cycle, friendlyTimeZoneLabel(timeZoneId, locale = LocalContext.current.uiLocale()) ?: stringResource(R.string.text_local_time)), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            airportNow?.let { Text(stringResource(R.string.text_time_now, it.toLocalTime().toString().take(5)), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        daylight?.let {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = sunColor.copy(alpha = 0.14f),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.ap_daylight), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(it, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = sunColor, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val barHeight = 8.dp.toPx()
            val top = (size.height - barHeight) / 2f
            drawRoundRect(trackColor, topLeft = Offset(0f, top), size = Size(size.width, barHeight), cornerRadius = androidx.compose.ui.geometry.CornerRadius(barHeight / 2f))
            if (sunrise != null && sunset != null) {
                val start = size.width * (sunrise.toSecondOfDay() / 86_400f)
                val end = size.width * (sunset.toSecondOfDay() / 86_400f)
                drawRoundRect(sunColor, topLeft = Offset(start, top), size = Size((end - start).coerceAtLeast(0f), barHeight), cornerRadius = androidx.compose.ui.geometry.CornerRadius(barHeight / 2f))
            }
            progress?.let { dayProgress ->
                val x = (size.width * dayProgress).coerceIn(0f, size.width)
                drawLine(markerColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
                drawCircle(markerColor, radius = 4.dp.toPx(), center = Offset(x, size.height / 2f))
            }
            highlightProgress?.let { hp ->
                val hx = (size.width * hp).coerceIn(0f, size.width)
                drawLine(eventColor, Offset(hx, 0f), Offset(hx, size.height), strokeWidth = 2.2.dp.toPx())
                drawCircle(eventColor, radius = 4.5.dp.toPx(), center = Offset(hx, size.height / 2f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("00:00", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            sunrise?.let { Text("☀↑ $it", fontSize = 12.sp, color = sunColor) }
            highlightLabel?.let { Text("★ $it", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = eventColor) }
            sunset?.let { Text("☀↓ $it", fontSize = 12.sp, color = sunColor) }
            Text("24:00", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AirportTerminalMiniMap(iata: String, lat: Double, lon: Double) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val zoom = 13
    val n = 1 shl zoom
    val tileX = (((lon + 180.0) / 360.0) * n).toInt().coerceIn(0, n - 1)
    val rad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
    val tileY = (((1.0 - kotlin.math.ln(kotlin.math.tan(rad) + 1.0 / kotlin.math.cos(rad)) / Math.PI) / 2.0) * n).toInt().coerceIn(0, n - 1)
    val satellite = !com.skyguard.flight.Edition.play
    val tiles = remember { com.skyguard.flight.PlayConfig.current(context) }
    val tileUrl = if (!satellite) tiles.tile(zoom, tileX, tileY) else
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$tileY/$tileX"
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable {
                runCatching { uriHandler.openUri("https://www.google.com/maps/search/?api=1&query=$lat,$lon") }
            },
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(tileUrl).crossfade(true)
                .apply { if (!satellite) setHeader("User-Agent", com.skyguard.flight.Edition.userAgent("")) }.build(),
            contentDescription = stringResource(R.string.ap_terminal_map, iata),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Surface(
            shape = MaterialTheme.shapes.small,
            color = Color(0xD9071426),
            border = BorderStroke(1.dp, Color(0x8852C4FF)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Text(
                iata,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFEEF6FF),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
        Surface(
            shape = MaterialTheme.shapes.small,
            color = Color(0xB80B1221),
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
        ) {
            Text(if (satellite) "© Esri · Google Maps ↗" else tiles.attribution, fontSize = 12.sp, color = Color(0xFFC7DEF2), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}

internal fun airportDecimal(value: Number, locale: Locale): String = String.format(locale, "%.1f", value.toDouble())
