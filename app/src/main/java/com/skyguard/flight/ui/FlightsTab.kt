package com.skyguard.flight.ui

import com.skyguard.flight.showVisaHints
import com.skyguard.flight.Edition
import com.skyguard.flight.isDemo

import com.skyguard.flight.sourceName
import android.content.Intent
import android.net.Uri
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.ui.theme.TextFamily
import kotlinx.coroutines.launch
import com.skyguard.flight.ObservedLeg
import com.skyguard.flight.PastPoint
import com.skyguard.flight.Fetch
import com.skyguard.flight.trackSecond

import androidx.compose.ui.res.stringResource
import com.skyguard.flight.R
import com.skyguard.flight.observedDistanceKm

import com.skyguard.flight.InboundAircraftUi
import androidx.compose.ui.graphics.Color
import com.skyguard.flight.carrierPrefix
import com.skyguard.flight.hasCompleteLeg
import com.skyguard.flight.airportDisplayTime
import com.skyguard.flight.legKey
import com.skyguard.flight.movementKey
import com.skyguard.flight.resolveLegs

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.material3.LocalContentColor
import com.skyguard.flight.brandStyle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FlightTakeoff
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.skyguard.flight.credit
import com.skyguard.flight.commonsRegistration
import com.skyguard.flight.matchedPicture
import com.skyguard.flight.currentPosition
import com.skyguard.flight.lastMatchedSignal
import com.skyguard.flight.validObservation
import com.skyguard.flight.routeObservation
import com.skyguard.flight.liveWindow
import com.skyguard.flight.hasDeparted
import com.skyguard.flight.hasLandedAtDestination
import com.skyguard.flight.departureClock
import com.skyguard.flight.scheduledClock
import com.skyguard.flight.skyChannel
import com.skyguard.flight.countdownDuration
import com.skyguard.flight.airportAssignmentDetails
import com.skyguard.flight.liveDataNote
import com.skyguard.flight.preDepartureLiveState
import com.skyguard.flight.isSavedStatus
import com.skyguard.flight.statusSourceDetails
import com.skyguard.flight.weatherSourceDetails
import com.skyguard.flight.airportAssignmentQualifier
import com.skyguard.flight.knownField
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.skyguard.flight.AirportWeatherSummary
import com.skyguard.flight.AviationRegistry
import com.skyguard.flight.DELAY_THRESHOLD_MIN
import com.skyguard.flight.FlightEndpoint
import com.skyguard.flight.FlightHistory
import com.skyguard.flight.FlightStatus
import com.skyguard.flight.showCheckIn
import com.skyguard.flight.HistoryState
import com.skyguard.flight.LiveTelemetry
import com.skyguard.flight.MANUAL_SCHEDULE_SOURCE
import com.skyguard.flight.PassengerDeadlineOverrides
import com.skyguard.flight.SearchOutcome
import com.skyguard.flight.BoardingPass
import com.skyguard.flight.SkyGuardRepository
import com.skyguard.flight.StatusTone
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.WeatherSeverity
import com.skyguard.flight.YandexCopyright
import com.skyguard.flight.dateOf
import com.skyguard.flight.formatClock
import androidx.compose.ui.platform.LocalContext
import com.skyguard.flight.candidateSkyCallsigns
import com.skyguard.flight.cleanManualCallsign
import com.skyguard.flight.displayFlightNumber
import com.skyguard.flight.flightHeaderRoute
import com.skyguard.flight.AirportMonitorState
import com.skyguard.flight.AirspaceStatus
import com.skyguard.flight.flightStatus
import com.skyguard.flight.friendlyTimeZoneLabel
import com.skyguard.flight.openSkyHex
import com.skyguard.flight.uiLocale
import com.skyguard.flight.localizedAirline
import com.skyguard.flight.localizedAirportCity
import com.skyguard.flight.localizedAirportName
import com.skyguard.flight.localizedAircraftAge
import com.skyguard.flight.progressText
import com.skyguard.flight.timeOf

// ============================ Список рейсов ============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FlightsTab(
    archive: List<TrackedFlight>,
    flights: List<TrackedFlight>,
    isRefreshing: Boolean,
    lastRefresh: Long?,
    onRefresh: () -> Unit,
    onOpen: (TrackedFlight) -> Unit,
    onDelete: (TrackedFlight) -> Unit,
    onAdd: () -> Unit,
    passes: List<BoardingPass>,
    onPass: (String, Int) -> Unit,
    onAirport: (FlightEndpoint) -> Unit,
    airspace: Map<String, AirspaceStatus?> = emptyMap(),
    missingBackups: List<com.skyguard.flight.BackupKind> = emptyList(),
    onBackup: () -> Unit = {},
    onBackupLater: () -> Unit = {},
    oag: OagConnectionActions? = null,
    firstSteps: (@Composable () -> Unit)? = null,
    onClearDemo: (() -> Unit)? = null,
    contentPadding: PaddingValues,
) {
    val now = sourceClock()
    val context = LocalContext.current
    val online = rememberOnlineState()
    val groupRev by com.skyguard.flight.ManualTripGroupStore.revision.collectAsState()
    val groupingPrefs = remember(groupRev) { com.skyguard.flight.ManualTripGroupStore.load(context) }
    val linksRev by com.skyguard.flight.clientLinksRevision().collectAsState()
    val activeClientStreams = remember(linksRev) { com.skyguard.flight.activeClientStreams(context, now) }
    val showClientLinksSegment = !Edition.play && com.skyguard.flight.moduleOn(com.skyguard.flight.AppModule.GUEST) &&
        (flights.isNotEmpty() || activeClientStreams.isNotEmpty())
    var flightsView by rememberSaveable { mutableStateOf("all") }
    var showClientLinksManage by rememberSaveable { mutableStateOf(false) }
    val tripEvents by com.skyguard.flight.TripEventStore.observe(context).collectAsState()
    var showGroupDialog by rememberSaveable { mutableStateOf(false) }
    var showAddTripEvent by rememberSaveable { mutableStateOf(false) }
    var editingTripEvent by remember { mutableStateOf<com.skyguard.flight.TripEvent?>(null) }
    var showInactiveTripEvents by rememberSaveable { mutableStateOf(false) }
    var taxiEvent by remember { mutableStateOf<com.skyguard.flight.TripEvent?>(null) }
    var offlineDocPair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var offlineImagePair by remember { mutableStateOf<Pair<String, java.io.File>?>(null) }
    if (showClientLinksManage) {
        com.skyguard.flight.ClientLinksDialog(onDismiss = { showClientLinksManage = false })
    }
    val focus = flights.focusFlight(now)
    var finishedOpen by rememberSaveable { mutableStateOf(false) }
    val pairs = androidx.compose.runtime.remember(flights, now, archive) {
        com.skyguard.flight.automaticTransfers(flights,now,archive).associateBy { it.outbound.reference.id }
    }
    val alerts = com.skyguard.flight.automaticAlerts(flights,now,archive)
    if (showGroupDialog && flights.size >= 2) {
        GroupFlightsDialog(
            flights = flights.sortedBy { it.departure?.expectedInstant?.toEpochMilli() ?: Long.MAX_VALUE },
            onDismiss = { showGroupDialog = false },
            onConfirm = { title, ids ->
                com.skyguard.flight.ManualTripGroupStore.createGroup(context, title, ids)
                showGroupDialog = false
            },
        )
    }
    if (showAddTripEvent || editingTripEvent != null) {
        AddTripEventDialog(
            initial = editingTripEvent,
            onDismiss = { showAddTripEvent = false; editingTripEvent = null },
            onSaved = { showAddTripEvent = false; editingTripEvent = null },
        )
    }
    taxiEvent?.let { ev ->
        TaxiDriverDialog(event = ev, onDismiss = { taxiEvent = null })
    }
    offlineDocPair?.let { (docTitle, docHtml) ->
        OfflineHtmlDocDialog(title = docTitle, html = docHtml, onDismiss = { offlineDocPair = null })
    }
    offlineImagePair?.let { (imgTitle, imgFile) ->
        OfflineImageDocDialog(title = imgTitle, file = imgFile, onDismiss = { offlineImagePair = null })
    }
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize().padding(contentPadding),
    ) {
        if (flights.isEmpty() && tripEvents.isEmpty() && activeClientStreams.isEmpty()) {
            Column(Modifier.fillMaxSize()) {
                if (missingBackups.isNotEmpty()) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    BackupReminderCard(missingBackups, onBackup, onBackupLater)
                }
                EmptyState(
                    icon = Icons.Outlined.FlightTakeoff,
                    title = stringResource(R.string.ui_no_tracked),
                    subtitle = stringResource(R.string.ui_no_tracked_hint),
                    action = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(onClick = onAdd, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.add_title)) }
                            OutlinedButton(onClick = { showAddTripEvent = true }, shape = MaterialTheme.shapes.small) {
                                Text("+ " + com.skyguard.flight.tr("Отель / Поезд / Бронь", "Hotel / Train / Booking"))
                            }
                            firstSteps?.invoke()
                        }
                    },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "freshness_bar") {
                    FlightFreshnessBar(
                        online = online,
                        lastRefresh = lastRefresh,
                        isRefreshing = isRefreshing,
                        hasRealFlights = flights.any { !it.isDemo },
                        now = now,
                        onRefresh = onRefresh,
                    )
                }
                if (showClientLinksSegment) {
                    item(key = "flights_view_switch") {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                val allSelected = flightsView != "links"
                                val linksSelected = flightsView == "links"
                                Surface(
                                    onClick = { flightsView = "all" },
                                    shape = MaterialTheme.shapes.small,
                                    color = if (allSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        com.skyguard.flight.tr("Все рейсы", "All flights"),
                                        color = if (allSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                    )
                                }
                                Surface(
                                    onClick = { flightsView = "links" },
                                    shape = MaterialTheme.shapes.small,
                                    color = if (linksSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    val countSuffix = if (activeClientStreams.isNotEmpty()) " (${activeClientStreams.size})" else ""
                                    Text(
                                        com.skyguard.flight.tr("Ссылки клиентов", "Client links") + countSuffix,
                                        color = if (linksSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (showClientLinksSegment && flightsView == "links") {
                    item(key = "client_links_hub_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                com.skyguard.flight.tr("Активные маршруты: %1\$s · ссылок: %2\$s", "Active routes: %1\$s · links: %2\$s")
                                    .format(java.util.Locale.ROOT, activeClientStreams.size, activeClientStreams.values.sumOf { it.links.size }),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = { showClientLinksManage = true },
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(com.skyguard.flight.tr("Отозвать / архив", "Revoke / manage"), fontSize = 12.sp)
                            }
                        }
                    }
                    if (activeClientStreams.isEmpty()) {
                        item(key = "client_links_empty") {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(
                                        com.skyguard.flight.tr("Пока нет активных клиентских ссылок", "No active client links yet"),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        com.skyguard.flight.tr("Откройте любой рейс и нажмите «Отслеживание для клиента», чтобы создать ссылку с автоуведомлениями.", "Open any flight and tap “Client tracking” to create a link with automatic alerts."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = { flightsView = "all" },
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Text(com.skyguard.flight.tr("Все рейсы", "All flights"))
                                        }
                                        OutlinedButton(
                                            onClick = { showClientLinksManage = true },
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Text(com.skyguard.flight.tr("Отозвать старую ссылку", "Revoke an old link"))
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        val allTracked = flights + archive
                        val byId = allTracked.associateBy { it.id }
                        activeClientStreams.entries
                            .sortedByDescending { it.value.published }
                            .forEach { (streamId, stream) ->
                                val matched = byId[streamId] ?: allTracked.firstOrNull { f ->
                                    listOf(f.flightNumber, f.departure?.iata, f.arrival?.iata, f.departure?.scheduledInstant).joinToString("/") == stream.identity
                                }
                                item(key = "client_link_hub_$streamId") {
                                    com.skyguard.flight.ClientLinksHubCard(
                                        streamId = streamId,
                                        stream = stream,
                                        matchedFlight = matched,
                                        allFlights = allTracked,
                                        onOpenFlight = if (matched != null) ({ onOpen(matched) }) else null,
                                        onManageAll = { showClientLinksManage = true },
                                    )
                                }
                            }
                    }
                } else {
                if (missingBackups.isNotEmpty()) item(key = "backup_reminder") {
                    BackupReminderCard(missingBackups, onBackup, onBackupLater)
                }
                if (flights.any { it.isDemo }) item(key = "demo_notice") { DemoNotice(onClearDemo) }
                val tripGroups = com.skyguard.flight.buildDisplayTripGroups(flights, pairs, groupingPrefs)
                val roundTripPrompts = com.skyguard.flight.findLongRoundTripPrompts(flights, pairs, groupingPrefs)
                roundTripPrompts.forEach { prompt ->
                    item(key = "rt_prompt_${prompt.outbound.id}_${prompt.inbound.id}") {
                        Surface(
                            Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    com.skyguard.flight.tr("Поездка туда-обратно %1\$s (через %2\$s дн.). Объединить в одну поездку?", "Round-trip %1\$s (%2\$s days apart). Group into one trip?").format(java.util.Locale.ROOT, prompt.label, prompt.gapDays),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            com.skyguard.flight.ManualTripGroupStore.createGroup(
                                                context,
                                                prompt.label,
                                                listOf(prompt.outbound.id, prompt.inbound.id),
                                            )
                                        },
                                        shape = MaterialTheme.shapes.small,
                                    ) { Text(com.skyguard.flight.tr("Объединить", "Group")) }
                                    OutlinedButton(
                                        onClick = {
                                            com.skyguard.flight.ManualTripGroupStore.detachAutoChain(
                                                context,
                                                listOf(prompt.outbound.id, prompt.inbound.id),
                                            )
                                        },
                                        shape = MaterialTheme.shapes.small,
                                    ) { Text(com.skyguard.flight.tr("Не объединять", "Keep separate")) }
                                }
                            }
                        }
                    }
                }
                val (finishedTrips, upcoming) = tripGroups.partition { group ->
                    group.legs.all { it.status?.isFinal == true || it.hasLandedAtDestination(now) }
                }
                // Lift the whole trip without changing the order of its connecting legs.
                val upcomingTrips = upcoming.sortedByDescending { group ->
                    group.legs.any { it.id == focus?.id }
                }
                item(key = "group_trips_action") {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (upcomingTrips.isNotEmpty()) com.skyguard.flight.tr("Ближайшие", "Upcoming") else "",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton(
                                onClick = { showAddTripEvent = true },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("+ " + com.skyguard.flight.tr("Отель / Поезд / Бронь", "Hotel / Train / Booking"), style = MaterialTheme.typography.labelMedium)
                            }
                            if (flights.size >= 2) {
                                TextButton(
                                    onClick = { showGroupDialog = true },
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text(com.skyguard.flight.tr("Собрать поездку", "Group trip"))
                                }
                            }
                        }
                    }
                }
                listOf(
                    R.string.sg_upcoming to upcomingTrips,
                    R.string.sg_finished to finishedTrips,
                ).forEach { (label, groupList) ->
                    if (groupList.isEmpty()) return@forEach
                    val totalLegs = groupList.sumOf { it.legs.size }
                    if (label == R.string.sg_finished) {
                        item(key = "finished_fold") {
                            MetroFold(stringResource(label) + " ($totalLegs)", finishedOpen) {
                                finishedOpen = !finishedOpen
                            }
                        }
                        if (!finishedOpen) return@forEach
                    } else if (groupList.size > 1 && flights.size < 2) {
                        item(key = "upcoming_label") {
                            Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
                        }
                    }
                    groupList.forEach { group ->
                        val chain = group.legs
                        if (chain.size == 1) {
                            val f = chain.first()
                            item(key = f.id) {
                                CompactFlight(
                                    f, airspace,
                                    onOpen = { onOpen(f) },
                                    onDelete = { onDelete(f) },
                                    featured = f.id == focus?.id,
                                    passes = passes,
                                    onPass = onPass,
                                )
                            }
                        } else {
                            val first = chain.first()
                            val last = chain.last()
                            val routeTitle = com.skyguard.flight.tripRouteHeaderLabel(context, chain, group.isRoundTrip)
                            val rawIataTitle = Regex("^[A-Z]{3}\\s*(?:\\u2192|\\u21C4|->|<->|-)\\s*[A-Z]{3}$")
                            val hasCustomTitle = group.manualGroupId != null && !group.title.isNullOrBlank() &&
                                !rawIataTitle.matches(group.title.trim())
                            val displayTitle = if (hasCustomTitle) {
                                group.title
                            } else {
                                routeTitle.ifBlank { group.title ?: com.skyguard.flight.tr("Поездка", "Trip") }
                            }
                            item(key = "trip_${group.key}") {
                                val dateLabel = uiDate(first.date) ?: first.date.orEmpty()
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), MaterialTheme.shapes.small)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                displayTitle,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Text(
                                                listOfNotNull(
                                                    if (group.manualGroupId != null && !group.title.isNullOrBlank()) routeTitle.takeIf(String::isNotBlank) else null,
                                                    dateLabel.takeIf(String::isNotBlank),
                                                    stringResource(R.string.legs321) + " · " + chain.size,
                                                ).joinToString(" · "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                if (group.manualGroupId != null) {
                                                    com.skyguard.flight.ManualTripGroupStore.ungroup(context, group.manualGroupId)
                                                } else {
                                                    com.skyguard.flight.ManualTripGroupStore.detachAutoChain(context, chain.map { it.id })
                                                }
                                            },
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Text(com.skyguard.flight.tr("Разделить", "Split"), fontSize = 12.sp)
                                        }
                                    }
                                    chain.forEach { leg ->
                                        pairs[leg.id]?.let { pair -> AutoTransferCard(pair, now, oag) }
                                        CompactFlight(
                                            leg, airspace,
                                            onOpen = { onOpen(leg) },
                                            onDelete = { onDelete(leg) },
                                            featured = leg.id == focus?.id,
                                            passes = passes,
                                            onPass = onPass,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (tripEvents.isNotEmpty()) {
                    item(key = "trip_events_header") {
                        Text(
                            com.skyguard.flight.tr("Отели, поезда и брони", "Trip bookings"),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    item(key = "trip_ledger_summary") {
                        TripLedgerSummaryCard(
                            events = tripEvents,
                            showInactive = showInactiveTripEvents,
                            onToggleShowInactive = { showInactiveTripEvents = it },
                        )
                    }
                    val visibleTripEvents = if (showInactiveTripEvents) tripEvents else tripEvents.filterNot { it.isInactive }
                    visibleTripEvents.forEach { ev ->
                        item(key = "trip_ev_${ev.id}") {
                            TripEventCard(
                                event = ev,
                                onEdit = { editingTripEvent = ev },
                                onDelete = { com.skyguard.flight.TripEventStore.delete(context, ev.id) },
                                onShowTaxi = { taxiEvent = ev },
                                onOpenDoc = { file, mime ->
                                    openLocalTripDocument(
                                        context,
                                        file,
                                        mime,
                                        onShowHtml = { t, h -> offlineDocPair = t to h },
                                        onShowImage = { t, f -> offlineImagePair = t to f },
                                    )
                                },
                            )
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
fun FlightCard(
    flight: TrackedFlight,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    bottom: @Composable (() -> Unit)? = null,
    shortcut: @Composable (() -> Unit)? = null,
    onOpenAirportInfo: ((FlightEndpoint) -> Unit)? = null,
    showRoutePreview: Boolean = false,
    showArrivalDetails: Boolean = true,
    detailed: Boolean = false,
    airspace: Map<String, AirspaceStatus?> = emptyMap(),
) {
    // Часовые пояса и города догружаются из справочника уже после первого показа карточки.
    val registryRevision by AviationRegistry.airportRevision.collectAsState()
    androidx.compose.runtime.key(registryRevision) {
        FlightCardContent(flight, onClick, trailing, bottom, shortcut,
            onOpenAirportInfo, showRoutePreview, showArrivalDetails, detailed, airspace)
    }
}

@Composable
private fun FlightCardContent(
    flight: TrackedFlight,
    onClick: (() -> Unit)?,
    trailing: @Composable (() -> Unit)?,
    bottom: @Composable (() -> Unit)?,
    shortcut: @Composable (() -> Unit)?,
    onOpenAirportInfo: ((FlightEndpoint) -> Unit)?,
    showRoutePreview: Boolean,
    showArrivalDetails: Boolean,
    detailed: Boolean,
    airspace: Map<String, AirspaceStatus?>,
) {
    val brandAccents by AviationRegistry.airlineBrandAccents.collectAsState()
    val brand = remember(flight.flightNumber, flight.airlineName, brandAccents) { flight.brandStyle(brandAccents) }
    val sky = SkyTheme.colors
    val neutralBg = remember(sky) { androidx.compose.ui.graphics.Brush.linearGradient(sky.header) }
    val headerBg = brand?.background ?: sky.header[1]
    val headerFg = brand?.foreground ?: sky.onHeader
    val headerSub = headerFg.copy(alpha = if (brand != null) 0.82f else 0.78f)
    var folded by rememberSaveable(flight.id) { mutableStateOf(false) }
    val headerPrefix = remember(flight.flightNumber) { carrierPrefix(flight.flightNumber) }
    val now = sourceClock()
    val depDelay = flight.departure?.delayMinutes ?: 0
    val isDisrupted = flight.status == FlightStatus.CANCELED || flight.status == FlightStatus.DIVERTED
    val statusBorder = if (isDisrupted) {
        androidx.compose.foundation.BorderStroke(1.5.dp, SkyTheme.colors.bad.copy(alpha = 0.72f))
    } else {
        androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    Card(
        modifier = Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = MaterialTheme.shapes.small,
        border = statusBorder,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column {
            // Узкая фирменная шапка в цветах авиакомпании (или светлая посадочная плашка, как в карточке клиента).
            val headerBrush = remember(brand) { brand?.headerBrush() }
            CompositionLocalProvider(LocalContentColor provides headerFg) {
                val headerLargeFont = androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.35f
                val headerStatusText = LocalContext.current.flightStatus(flight.status, flight.statusRaw)
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .then(
                            when {
                                headerBrush != null -> Modifier.background(headerBrush)
                                brand != null -> Modifier.background(headerBg)
                                else -> Modifier.background(neutralBg)
                            }
                        )
                        .drawBehind {
                            val stripe = brand?.accent
                            if (stripe != null && stripe != headerFg) {
                                drawRect(stripe, size = androidx.compose.ui.geometry.Size(5.dp.toPx(), size.height))
                            }
                            if (brand == null) {
                                drawRect(
                                    sky.accent.copy(alpha = 0.35f),
                                    topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 1.dp.toPx()),
                                    size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
                                )
                            }
                        }
                        .padding(start = if (brand?.accent != null && brand.accent != headerFg) 18.dp else 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CarrierLogo(
                            code = brand?.brandCode ?: headerPrefix,
                            vector = brand?.mark,
                            tint = headerFg,
                            onBrand = if (brand != null) headerFg else null,
                            transparentLightStrip = brand == null,
                            forceKnockout = brand?.knockoutLogo,
                            brandBg = brand?.background,
                        )
                        Column(Modifier.weight(1f)) {
                            val number = displayFlightNumber(flight.flightNumber)
                            val route = LocalContext.current.flightHeaderRoute(flight)
                            Text(
                                listOfNotNull(number.takeIf(String::isNotBlank), route).joinToString(" · "),
                                fontSize = if (route != null) 17.sp else 21.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = headerFg,
                            )
                            val sub = listOfNotNull(
                                uiDate(flight.date, withWeekday = true),
                                LocalContext.current.localizedAirline(flight),
                            ).joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Text(sub, fontSize = 12.sp, color = headerSub)
                            }
                            com.skyguard.flight.operatingCarrierSubtitle(flight)?.let { opLine ->
                                Text(opLine, fontSize = 11.5.sp, color = headerSub)
                            }
                        }
                        if (!headerLargeFont) {
                            headerStatusText?.let { statusText ->
                                AnimatedContent(
                                    targetState = statusText to (flight.status?.tone ?: StatusTone.NEUTRAL),
                                    transitionSpec = {
                                        (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 })
                                            .togetherWith(fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 4 })
                                    },
                                    label = "flightStatusPill",
                                ) { (label, tone) ->
                                    StatusPill(label, tone, onColor = headerFg)
                                }
                            }
                        }
                        trailing?.invoke()
                    }
                    if (headerLargeFont && headerStatusText != null) {
                        StatusPill(headerStatusText, flight.status?.tone ?: StatusTone.NEUTRAL, onColor = headerFg)
                    }
                }
            }
            if (!detailed) {
                val brief = listOfNotNull(flight.date, flight.departure?.departureClock(),
                    flight.departure?.iata, flight.arrival?.iata).joinToString(" · ")
                androidx.compose.material3.TextButton(
                    onClick = { folded = !folded }, modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(if (folded) "$brief ▾" else com.skyguard.flight.tr("Свернуть рейс ▴", "Collapse flight ▴"))
                }
            }
            if (detailed || !folded) Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {

            if (flight.archivedByEstimate == true) {
                Text(
                    stringResource(R.string.flight_archived_by_estimate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val landed = flight.hasLandedAtDestination(now)
            val departed = flight.hasDeparted(now)
            val depBestMs = flight.departure?.expectedInstant?.toEpochMilli()
            val arrBestMs = flight.arrival?.expectedInstant?.toEpochMilli()
            val awaitingDeparture = !departed && !landed &&
                flight.status != FlightStatus.CANCELED && flight.status != FlightStatus.DIVERTED &&
                depBestMs != null && now >= depBestMs && (arrBestMs == null || now < arrBestMs)
            val arrivalTime = flight.arrival?.actualInstant?.toEpochMilli()?.takeIf { it <= now }
            val revised = flight.departure?.revisedInstant
            val boardingTarget = if (depBestMs != null && depBestMs - now in 1..10_800_000L && !landed && !departed)
                flight.preDepartureLiveState(now).countdownTargetMs?.takeIf { it < depBestMs } else null
            val countdownAnchor = if (landed) arrivalTime else boardingTarget ?: depBestMs
            val countdownEnabled = countdownAnchor != null && flight.archivedByEstimate != true && !awaitingDeparture &&
                (landed || (flight.status?.isFinal != true && !departed &&
                    arrBestMs?.let { it > now } != false))
            val atAirport = !departed && !landed && (flight.departure?.expectedInstant?.toEpochMilli()?.let { it - now in -1_800_000L..10_800_000L } == true ||
                flight.status == FlightStatus.BOARDING || flight.status == FlightStatus.CHECK_IN || flight.status == FlightStatus.GATE_CLOSED)
            val context = LocalContext.current

            // В полёте — карта маршрута сверху; до вылета карта уходит ниже ключевых фактов (Delta-приоритет).
            if (showRoutePreview && departed && !landed) FlightRoutePreview(flight)

            // Единая сетка ключевых фактов (контекстно меняется по фазе рейса).
            val factItems = buildList {
                if (landed) {
                    flight.arrival?.displayTerminal?.let {
                        add(InfoTileData(stringResource(R.string.ui_arr_terminal), it,
                            note = context.airportAssignmentQualifier(flight.arrival?.terminalEvidence, now)))
                    }
                    add(InfoTileData(stringResource(R.string.ui_baggage), flight.arrival?.baggageBelt?.takeIf(String::isNotBlank) ?: "—"))
                } else {
                    if (onOpenAirportInfo != null && !departed) {
                        flight.departure?.displayTerminal?.let { terminal ->
                            add(InfoTileData(stringResource(R.string.ui_dep_terminal), terminal,
                                note = context.airportAssignmentQualifier(flight.departure?.terminalEvidence, now)))
                        }
                        add(InfoTileData(
                            stringResource(R.string.ui_boarding_gate),
                            flight.departure?.displayGate ?: "—",
                            accent = if (atAirport && flight.departure?.displayGate != null) MaterialTheme.colorScheme.primary else null,
                            note = flight.departure?.displayGate?.let {
                                context.airportAssignmentQualifier(flight.departure?.gateEvidence, now)
                            },
                        ))
                        if (flight.showCheckIn(now)) {
                            flight.departure?.checkInDesk?.takeIf(String::isNotBlank)?.let {
                                add(InfoTileData(stringResource(R.string.ui_checkin), it))
                            }
                        }
                    } else if (onOpenAirportInfo == null) {
                        flight.departure?.displayTerminal?.let {
                            add(InfoTileData(stringResource(R.string.ui_terminal), it,
                                note = context.airportAssignmentQualifier(flight.departure?.terminalEvidence, now)))
                        }
                        if (flight.showCheckIn(now)) {
                            flight.departure?.checkInDesk?.takeIf(String::isNotBlank)?.let {
                                add(InfoTileData(stringResource(R.string.ui_checkin), it))
                            }
                        }
                        flight.departure?.displayGate?.let {
                            add(InfoTileData(stringResource(R.string.ui_gate), it,
                                note = context.airportAssignmentQualifier(flight.departure?.gateEvidence, now)))
                        }
                    }
                    if (showArrivalDetails && onOpenAirportInfo != null) {
                        flight.arrival?.displayTerminal?.let {
                            add(InfoTileData(stringResource(R.string.ui_arr_terminal), it,
                                note = context.airportAssignmentQualifier(flight.arrival?.terminalEvidence, now)))
                        }
                        flight.arrival?.baggageBelt?.takeIf(String::isNotBlank)?.let {
                            add(InfoTileData(stringResource(R.string.ui_baggage), it))
                        }
                    }
                }
            }
            @Composable
            fun renderFactsGrid(items: List<InfoTileData>) {
                if (items.isEmpty()) return
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { tile ->
                                InfoTile(
                                    label = tile.label,
                                    value = tile.value,
                                    modifier = Modifier.weight(1f),
                                    accent = tile.accent ?: MaterialTheme.colorScheme.onSurface,
                                    note = tile.note,
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            // В аэропорту и после посадки: Гейт/Терминал/Багаж и Посадочный сразу под шапкой авиакомпании.
            if (atAirport || landed) {
                renderFactsGrid(factItems)
                shortcut?.invoke()
            }

            RouteRow(flight, onOpenAirportInfo, now)

            AirspaceBriefRow(flight, airspace, now)

            if (!landed) {
                val depPort = remember(flight.departure?.iata) { com.skyguard.flight.AviationRegistry.findAirport(flight.departure?.iata) }
                val arrPort = remember(flight.arrival?.iata) { com.skyguard.flight.AviationRegistry.findAirport(flight.arrival?.iata) }
                if (depPort != null && arrPort != null && !depPort.country.equals(arrPort.country, true)) {
                    val docsProfile by com.skyguard.flight.DocsProfileStore.observe(context).collectAsState()
                    if (docsProfile.showVisaHints()) {
                        val visaCatalog = remember { com.skyguard.flight.VisaRules.load(context) }
                        val visaEval = remember(docsProfile, arrPort.country, flight.date, visaCatalog) {
                            com.skyguard.flight.VisaRules.evaluateDestination(docsProfile, arrPort.country, flight.date, visaCatalog)
                        }
                        if (visaEval != null) {
                            val bg = when (visaEval.level) {
                                com.skyguard.flight.VisaCheckLevel.OK -> SkyTheme.colors.goodBg
                                com.skyguard.flight.VisaCheckLevel.WARN -> SkyTheme.colors.warnBg
                                com.skyguard.flight.VisaCheckLevel.ERROR -> SkyTheme.colors.badBg
                            }
                            val fg = when (visaEval.level) {
                                com.skyguard.flight.VisaCheckLevel.OK -> SkyTheme.colors.onGoodBg
                                com.skyguard.flight.VisaCheckLevel.WARN -> SkyTheme.colors.onWarnBg
                                com.skyguard.flight.VisaCheckLevel.ERROR -> SkyTheme.colors.onBadBg
                            }
                            Surface(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(visaEval.iataUrl)))
                                    }
                                },
                                shape = MaterialTheme.shapes.small,
                                color = bg,
                            ) {
                                Text(
                                    text = "${com.skyguard.flight.visaScope()} · ${visaEval.badge} (${arrPort.country}) ↗",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = fg,
                                )
                            }
                        }
                    }
                }
            }

            if (!atAirport && !landed) {
                shortcut?.invoke()
            }
            if (detailed && !landed && !isDisrupted) {
                flight.liveDataNote(rememberOnlineState(), now)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (countdownEnabled) {
                val delta = requireNotNull(countdownAnchor) - now
                val minutes = (if (delta > 0) (delta + 59_999L) / 60_000L else -delta / 60_000L)
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                val label = when {
                    landed -> R.string.live_since_arrival
                    revised != null && delta > 0 -> R.string.sg_expected_in
                    revised != null -> R.string.sg_expected_elapsed
                    delta > 0 -> R.string.scheduled_departure_countdown
                    else -> R.string.scheduled_departure_elapsed
                }
                val duration = context.countdownDuration(minutes)
                val text = when {
                    boardingTarget != null -> "≈ " + com.skyguard.flight.tr("До начала посадки", "Until boarding starts") + " · " + duration
                    delta > 0 && !landed -> com.skyguard.flight.tr("До вылета", "Until departure") + " · " + duration
                    else -> stringResource(label, duration)
                }
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
            if (!atAirport && !landed) {
                renderFactsGrid(factItems)
            }
            if (showRoutePreview && !departed && !landed) {
                FlightRoutePreview(flight)
            }

            if (flight.archivedByEstimate != true) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val flightProgress = com.skyguard.flight.flightProgress(flight, now)
                val arrPort = flight.arrival
                val livePos = flight.routeObservation(now)
                val remKm = if (livePos != null && arrPort?.lat != null && arrPort.lon != null && !landed) {
                    val res = FloatArray(1)
                    android.location.Location.distanceBetween(livePos.lat, livePos.lon, arrPort.lat, arrPort.lon, res)
                    (res[0] / 1000.0).toInt().coerceAtLeast(1)
                } else null
                val touchdownPending = departed && !landed && livePos?.onGround == true && remKm != null && remKm <= 25
                if (touchdownPending) {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text(stringResource(R.string.fl_on_ground_badge), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, color = SkyTheme.colors.warn)
                        Text(stringResource(R.string.fl_awaiting_arrival), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SkyTheme.colors.warn)
                    }
                } else if (awaitingDeparture) {
                    val elapsedMin = ((now - requireNotNull(depBestMs)) / 60_000L).toInt().coerceAtLeast(0)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.fl_awaiting_dep_badge), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, color = SkyTheme.colors.warn)
                            Text(stringResource(R.string.fl_awaiting_dep), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SkyTheme.colors.warn)
                        }
                        if (elapsedMin >= 1) {
                            Text(
                                "+${LocalContext.current.countdownDuration(elapsedMin)}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                } else if (departed && !landed && arrBestMs != null && arrBestMs > now) {
                    val remMin = ((arrBestMs - now + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
                    val arrCode = arrPort?.iata ?: arrPort?.icao ?: ""
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(stringResource(R.string.fl_until_arrival_upper), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp, color = MaterialTheme.colorScheme.primary)
                            Text(
                                LocalContext.current.countdownDuration(remMin),
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = TextFamily, fontFeatureSettings = "tnum"),
                            )
                        }
                        if (remKm != null && arrCode.isNotBlank()) {
                            Text(
                                stringResource(R.string.fl_rem_km_to, remKm, arrCode),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                }
                val animatedProgress by animateFloatAsState(
                    targetValue = flightProgress.fraction.coerceIn(0f, 1f),
                    animationSpec = tween(durationMillis = 450),
                    label = "flightProgressBar",
                )
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(MaterialTheme.shapes.extraSmall),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                if (!(departed && !landed) && !awaitingDeparture) {
                    Text(LocalContext.current.progressText(flightProgress), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                }
            }

            if (!detailed) {
            val aircraftHeader = listOfNotNull(
                flight.effectiveAircraftModel,
                flight.aircraftReg,
            ).joinToString(" · ")
            val ageText = LocalContext.current.localizedAircraftAge(flight)
            if (aircraftHeader.isNotBlank() || ageText != null) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Flight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (aircraftHeader.isNotBlank()) {
                            Text(
                                text = aircraftHeader,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (ageText != null) {
                            Text(
                                text = stringResource(R.string.text_aircraft_age, ageText),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            AircraftThumbnail(flight)
            }
            val actualDuration = flight.actualFlightMinutes.takeUnless { detailed }
            val estimatedDuration = flight.estimatedFlightMinutes
            val plannedDuration = flight.scheduledFlightMinutes

            InfoTilesSpecRow(
                listOfNotNull(
                    if (!detailed && actualDuration == null) {
                        estimatedDuration?.let { InfoTileData(stringResource(R.string.ui_flight_time_estimate), uiDuration(it)) }
                            ?: plannedDuration?.let { InfoTileData(stringResource(R.string.ui_flight_time_scheduled), uiDuration(it)) }
                    } else null,
                    actualDuration?.let { act ->
                        val diff = plannedDuration?.let { act - it }
                        val accent = when {
                            diff != null && diff > 0 -> SkyTheme.colors.bad
                            diff != null && diff < 0 -> SkyTheme.colors.good
                            else -> SkyTheme.colors.good
                        }
                        val value = if (diff != null && diff != 0) {
                            "${uiDuration(act)} (${formatSignedMinutes(diff)})"
                        } else {
                            uiDuration(act)
                        }
                        InfoTileData(stringResource(R.string.ui_flight_time_actual), value, accent)
                    },
                    flight.distanceKm?.takeUnless { showRoutePreview }?.let { InfoTileData(stringResource(R.string.ui_distance), stringResource(R.string.text_distance_km, it)) },
                )
            )

            if (!detailed) {
            flight.currentPosition(now)?.let { TelemetryLine(it) }

            val statusDetails = context.statusSourceDetails(flight, now).takeIf {
                flight.statusSource != null || flight.statusUpdatedAt != null || flight.statusIssue != null
            }
            val scheduleSource = flight.scheduleSource?.takeIf(String::isNotBlank) ?: flight.dataSource
            val scheduleValue = listOfNotNull(
                scheduleSource?.takeIf(String::isNotBlank)?.let(::sourceName),
                flight.scheduleUpdatedAt?.let { formatClock(it)?.takeIf(String::isNotBlank) },
            ).joinToString(" · ")
            val hasWeatherForecast = flight.depWeather?.forecastReading != null || flight.arrWeather?.forecastReading != null
            if (scheduleValue.isNotBlank() || statusDetails != null || flight.isSavedStatus(now) ||
                flight.currentPosition(now) != null || flight.pendingArrivalLookup == true || hasWeatherForecast
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (scheduleValue.isNotBlank()) {
                        FlightSourceLine(stringResource(R.string.ui_schedule), scheduleValue)
                    }
                    if (statusDetails != null) {
                        FlightSourceLine(stringResource(R.string.ui_status), statusDetails)
                    } else if (flight.isSavedStatus(now)) {
                        FlightSourceLine(stringResource(R.string.ui_status), stringResource(R.string.source_saved))
                    }
                    flight.currentPosition(now)?.let { live ->
                        FlightSourceLine(
                            stringResource(R.string.ui_position),
                            listOfNotNull(sourceName(live.source), formatClock(live.fetchedAt)).joinToString(" · "),
                        )
                    }
                    if (hasWeatherForecast) OpenMeteoAttribution()
                    if (flight.pendingArrivalLookup == true) {
                        Text(
                            stringResource(R.string.ui_date_pending),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        )
                    }
                }
            }
            } else if (flight.depWeather?.forecastReading != null || flight.arrWeather?.forecastReading != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                OpenMeteoAttribution()
            }
            bottom?.invoke()
            }
        }
    }
}

@Composable
private fun FlightSourceLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            modifier = Modifier.width(78.dp),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        Text(
            value,
            modifier = Modifier.weight(1f),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun RouteRow(flight: TrackedFlight, onOpenAirportInfo: ((FlightEndpoint) -> Unit)?, now: Long) {
    val durationLabel = flight.actualFlightMinutes?.let { uiDuration(it) }
        ?: flight.estimatedFlightMinutes?.let { "~${uiDuration(it)}" }
        ?: flight.scheduledFlightMinutes?.let { uiDuration(it) }
    val departure = flight.departure
    val arrival = flight.arrival
    val departureTime = departure?.routeTime()
    val arrivalTime = arrival?.routeTime()

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        RoutePair(verticalAlignment = Alignment.CenterVertically, center = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Default.Flight, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                durationLabel?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }) { isDeparture ->
            val endpoint = if (isDeparture) departure else arrival
            endpoint?.bestInstant?.let { moment ->
                endpoint.effectiveTimeZoneId?.let { id ->
                    friendlyTimeZoneLabel(id, moment, LocalContext.current.uiLocale())?.let { label ->
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            textAlign = if (isDeparture) TextAlign.Start else TextAlign.End,
                        )
                    }
                }
            }
            val code = endpoint?.iata ?: endpoint?.icao
            val canOpenAirport = endpoint != null && onOpenAirportInfo != null &&
                (AviationRegistry.isValidIata(endpoint.iata) ||
                    AviationRegistry.findAirport(endpoint.iata, endpoint.icao, endpoint.airportName) != null)
            if (code != null || endpoint?.effectiveName.isNullOrBlank()) {
                Row(
                    modifier = if (canOpenAirport) Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable { onOpenAirportInfo!!(endpoint!!) }
                        .padding(vertical = 1.dp)
                    else Modifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (!isDeparture && canOpenAirport) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.text_airport_details, code ?: endpoint?.iata.orEmpty()),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        )
                    }
                    AirportCodeText(
                        code ?: "—", 36.sp, FontWeight.Light,
                        modifier = Modifier.weight(1f, fill = false), letterSpacing = 1.sp,
                    )
                    if (isDeparture && canOpenAirport) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = stringResource(R.string.text_airport_details, code ?: endpoint?.iata.orEmpty()),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }

        // Время вылета/прилёта сразу под кодами аэропортов (как на табло и в Flighty).
        RoutePair { isDeparture ->
            val time = (if (isDeparture) departureTime else arrivalTime) ?: return@RoutePair
            val day = if (isDeparture) "" else dayMark(time.raw, departure?.scheduledDate ?: flight.date)
            Text(
                text = time.display + day,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                textAlign = if (isDeparture) TextAlign.Start else TextAlign.End,
                color = when {
                    time.actual && (time.difference ?: 0) > 0 -> SkyTheme.colors.bad
                    time.actual -> SkyTheme.colors.good
                    (time.difference ?: 0) > 0 -> SkyTheme.colors.bad
                    (time.difference ?: 0) < 0 -> SkyTheme.colors.good
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }

        RoutePair { isDeparture ->
            val time = (if (isDeparture) departureTime else arrivalTime) ?: return@RoutePair
            RouteTimeDifference(time)
        }

        val depDate = departure?.scheduledDate ?: flight.date
        val arrDate = dateOf(arrivalTime?.raw)
        val depInstant = departure?.bestInstant
        val arrInstant = arrival?.bestInstant
        val depZone = departure?.effectiveTimeZoneId?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
        val arrZone = arrival?.effectiveTimeZoneId?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
        val tzDiffMin = if (depZone != null && arrZone != null && (arrInstant ?: depInstant) != null) {
            com.skyguard.flight.airportTimeDifferenceMinutes(depZone, arrZone, (arrInstant ?: depInstant)!!)
        } else null
        val crossedBackward = depDate != null && arrDate != null && runCatching {
            java.time.LocalDate.parse(arrDate).isBefore(java.time.LocalDate.parse(depDate))
        }.getOrDefault(false)
        if (crossedBackward || (tzDiffMin != null && kotlin.math.abs(tzDiffMin) >= 720)) {
            val diffText = tzDiffMin?.let { minutes ->
                val sign = if (minutes > 0) "+" else "−"
                val absMin = kotlin.math.abs(minutes)
                val h = absMin / 60
                val m = absMin % 60
                val unit = com.skyguard.flight.tr("ч", "h")
                if (m == 0) "$sign$h $unit" else "$sign$h:$m $unit"
            } ?: "±12+"
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
            ) {
                Text(
                    text = stringResource(R.string.fl_date_line_badge, diffText),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        RoutePair(verticalAlignment = Alignment.CenterVertically) { isDeparture ->
            val endpoint = if (isDeparture) departure else arrival
            val city = LocalContext.current.localizedAirportCity(endpoint)?.takeIf(String::isNotBlank)
                ?: endpoint?.effectiveName?.takeIf(String::isNotBlank)
            if (city != null) {
                Text(
                    text = city,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = if (isDeparture) TextAlign.Start else TextAlign.End,
                )
            }
        }

        RoutePair { isDeparture ->
            val endpoint = if (isDeparture) departure else arrival
            val airport = LocalContext.current.localizedAirportName(endpoint)?.takeIf { it.isNotBlank() &&
                    it != LocalContext.current.localizedAirportCity(endpoint) }
            if (airport != null && !endpoint?.effectiveCity.isNullOrBlank()) {
                Text(
                    text = airport,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    textAlign = if (isDeparture) TextAlign.Start else TextAlign.End,
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        RoutePair(verticalAlignment = Alignment.CenterVertically) { isDeparture ->
            RouteWeather(if (isDeparture) flight.depWeather else flight.arrWeather, now)
        }
    }
}

@Composable
private fun RoutePair(
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    center: @Composable () -> Unit = { Spacer(Modifier.width(16.dp)) },
    content: @Composable (isDeparture: Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = verticalAlignment) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) { content(true) }
        center()
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) { content(false) }
    }
}

@Composable
private fun RouteAirportCity(
    endpoint: FlightEndpoint?,
    alignEnd: Boolean,
    onOpenAirportInfo: ((FlightEndpoint) -> Unit)?,
) {
    val name = LocalContext.current.localizedAirportCity(endpoint)?.takeIf(String::isNotBlank)
        ?: endpoint?.effectiveName?.takeIf(String::isNotBlank)
    val canOpen = endpoint != null && onOpenAirportInfo != null &&
        (AviationRegistry.isValidIata(endpoint.iata) ||
            AviationRegistry.findAirport(endpoint.iata, endpoint.icao, endpoint.airportName) != null)
    if (name == null && !canOpen) return

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name ?: stringResource(R.string.ui_airport),
            modifier = Modifier.weight(1f, fill = false),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
        if (canOpen) {
            IconButton(onClick = { onOpenAirportInfo(endpoint) }) {
                Icon(
                    Icons.Outlined.Info,
                    contentDescription = stringResource(R.string.text_airport_details, name ?: endpoint.iata.orEmpty()),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

internal fun mainPhenomenon(text: String): String? =
    com.skyguard.flight.WuWeatherUtils.localizeWeatherText(text.split(',', ';').firstOrNull())

@Composable
private fun RouteWeather(weather: AirportWeatherSummary?, now: Long) {
    if (weather == null || !com.skyguard.flight.moduleOn(com.skyguard.flight.AppModule.WEATHER)) return
    val metarExpired = weather.metarReading?.isExpired(now) == true
    val forecastExpired = weather.forecastReading?.isExpired(now) == true
    val temperatureExpired = if (weather.temperatureFromMetar == true) metarExpired else forecastExpired
    val temperature = weather.tempC?.takeUnless { temperatureExpired }?.let { if (it > 0) "+$it°C" else "$it°C" }
    val severity = weather.severity.takeUnless { metarExpired }
    val glyph = weather.weatherGlyph.takeUnless { forecastExpired } ?: when (severity) {
        WeatherSeverity.MODERATE, WeatherSeverity.SEVERE -> "⚠️"
        else -> null
    }
    val warning = severity == WeatherSeverity.MODERATE || severity == WeatherSeverity.SEVERE
    val condition = when {
        metarExpired -> null
        !weather.phenomenaRu.isNullOrBlank() && (warning || weather.phenomenaRu.contains(Regex("дожд|снег|туман|гроз|град|метел|ливень|дым|rain|snow|fog|thunder|hail|drizzle|mist|squall", RegexOption.IGNORE_CASE))) ->
            mainPhenomenon(weather.phenomenaRu)
        (weather.gustMs ?: 0) >= 15 -> stringResource(R.string.fl_gusts_ms, weather.gustMs ?: 0)
        else -> null
    }
    val label = listOfNotNull("⚠".takeIf { warning && glyph != "⚠️" }, glyph, temperature).joinToString(" ")
    if (label.isBlank() && condition == null) return
    val color = if (temperature != null) temperatureInk(weather.tempC) else severity?.tone()?.color() ?: MaterialTheme.colorScheme.primary
    // Описание стоит отдельной строкой: рядом с температурой в половине карточки оно не помещается.
    Column(Modifier.padding(vertical = 4.dp)) {
        if (label.isNotBlank()) Text(
            text = label,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            color = color,
        )
        condition?.let { Text(it, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color) }
    }
}

@Composable
internal fun flightSourceTimestamp(timestamp: Long, zoneId: String?): String {
    val zone = zoneId?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() } ?: java.time.ZoneOffset.UTC
    val moment = java.time.Instant.ofEpochMilli(timestamp).atZone(zone)
    val clock = moment.toLocalTime().toString().take(5)
    val suffix = if (zoneId == null) " UTC" else ""
    return "${uiDate(moment.toLocalDate().toString())} $clock$suffix"
}

@Composable
internal fun FlightWeatherSources(endpoint: FlightEndpoint?, weather: AirportWeatherSummary?, now: Long, label: Int) {
    endpoint ?: return
    val code = endpoint.iata ?: endpoint.icao ?: return
    val context = LocalContext.current
    Text(stringResource(label, code), style = MaterialTheme.typography.labelLarge)
    if (weather != null && weather.metarReading == null && weather.forecastReading == null &&
        (weather.tempC != null || weather.weatherGlyph != null || weather.severity != null)
    ) {
        Text(
            listOf(stringResource(R.string.source_saved), stringResource(R.string.source_time_unknown)).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
        )
        return
    }
    KeyValueRow(stringResource(R.string.source_metar), context.weatherSourceDetails(weather?.metarReading, endpoint.effectiveTimeZoneId, now))
    KeyValueRow(stringResource(R.string.source_open_meteo), context.weatherSourceDetails(weather?.forecastReading, endpoint.effectiveTimeZoneId, now))
    if (weather?.forecastReading != null) OpenMeteoAttribution()
}

private data class RouteTime(val raw: String, val display: String, val scheduled: String?, val difference: Int?, val actual: Boolean)

private fun FlightEndpoint.routeTime(): RouteTime? {
    val zone = effectiveTimeZoneId
    val planned = airportDisplayTime(scheduled, scheduledInstant, zone)
    val measured = airportDisplayTime(actual, actualInstant, zone)
    val estimate = airportDisplayTime(revised, revisedInstant, zone)
    val raw = measured ?: estimate ?: planned ?: return null
    val display = departureClock() ?: return null
    val minutes = when {
        measured != null -> actualDiffMinutes
        estimate != null -> revisedDiffMinutes
        else -> delayMinutes
    }
    return RouteTime(raw, display, timeOf(planned), minutes, measured != null)
}

@Composable
private fun RouteTimeDifference(time: RouteTime) {
    val earlier = time.scheduled?.takeIf { it != time.display }
    val difference = time.difference
    if (earlier == null && (difference == null || difference == 0 && !time.actual)) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (earlier != null) {
            Text(
                text = earlier,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textDecoration = TextDecoration.LineThrough,
            )
        }
        if (difference != null && difference != 0) {
            Text(
                text = formatSignedMinutes(difference),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (difference > 0) SkyTheme.colors.bad else SkyTheme.colors.good,
            )
        } else if (time.actual && difference == 0) {
            Text(stringResource(R.string.ui_on_schedule_short), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = SkyTheme.colors.good)
        }
    }
}

@Composable
private fun formatSignedMinutes(diff: Int): String = when {
    diff > 0 -> "+${uiDuration(diff)}"
    diff < 0 -> "-${uiDuration(-diff)}"
    else -> uiDuration(0)
}

/** Пометка даты, только если время относится к другому дню, чем дата рейса (включая переход линии перемены дат). */
@Composable
internal fun dayMark(raw: String?, flightDate: String?): String {
    val d = dateOf(raw) ?: return ""
    if (flightDate == null || d == flightDate) return ""
    val delta = runCatching {
        java.time.temporal.ChronoUnit.DAYS.between(java.time.LocalDate.parse(flightDate), java.time.LocalDate.parse(d))
    }.getOrNull()
    val shift = when {
        delta == null || delta == 0L -> ""
        delta > 0L -> ", +$delta"
        else -> ", −${-delta}"
    }
    return " (${uiDate(d)}$shift)"
}

@Composable
private fun TelemetryLine(live: LiveTelemetry) {
    val parts = buildList {
        if (live.onGround == true) add(stringResource(R.string.ui_on_ground))
        live.altitudeM?.takeIf { live.onGround != true }?.let { add(stringResource(R.string.text_altitude_m, it)) }
        live.speedKmh?.let { add(stringResource(R.string.text_speed, it)) }
        live.headingDeg?.let { add(stringResource(R.string.text_course, it.toInt())) }
    }
    if (parts.isEmpty()) return
    val emergency = live.squawk in setOf("7500", "7600", "7700")
    Surface(shape = MaterialTheme.shapes.small, color = androidx.compose.ui.graphics.Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Map, null, tint = if (emergency) SkyTheme.colors.bad else MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                parts.joinToString(" · ") + if (emergency) " · SQUAWK ${live.squawk}" else "",
                fontSize = 13.sp,
                color = if (emergency) SkyTheme.colors.bad else MaterialTheme.colorScheme.primary,
            )
        }
    }
}

// ============================ Детали рейса ============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlightDetailsDialog(
    monitoredFlights: List<TrackedFlight> = emptyList(),
    flight: TrackedFlight,
    airspace: Map<String, AirspaceStatus?> = emptyMap(),
    skyKeys: com.skyguard.flight.ApiKeys? = null,
    onCheckAircraft: () -> Unit = {},
    onSetManualTracking: ((String?, String?) -> Unit)? = null,
    historyState: HistoryState?,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onDelete: () -> Unit,
    onLoadHistory: () -> Unit,
    onRefreshPhoto: () -> Unit = {},
    onPastTrack: (suspend (ObservedLeg) -> Fetch<List<List<PastPoint>>>)? = null,
    onOpenAirportInfo: (FlightEndpoint) -> Unit,
    onBoostFlight: (suspend (String) -> String)? = null,
    passes: List<BoardingPass> = emptyList(),
    onPass: ((String, Int) -> Unit)? = null,
    onMapVisibilityChanged: (Boolean) -> Unit = {},
    isMapActive: Boolean = true,
    isAircraftLoading: Boolean = false,
    archived: Boolean = false,
    onRepairRoute: () -> Unit = {},

    inboundAircraft: InboundAircraftUi? = null,
    onLookupInbound: () -> Unit = {},
    onSetPassengerDeadlines: ((String, PassengerDeadlineOverrides?) -> Unit)? = null,
    yandexCopyright: YandexCopyright? = null,
    onClearDemo: (() -> Unit)? = null,
) {
    val now = sourceClock()
    androidx.compose.runtime.LaunchedEffect(flight.id, archived, flight.status, flight.hasLandedAtDestination(now)) {
        if (!archived && flight.status?.isFinal != true && !flight.hasLandedAtDestination(now) &&
            (flight.hasDeparted(now) || flight.hasManualTracker)
        ) {
            while (true) {
                kotlinx.coroutines.delay(60_000L)
                onCheckAircraft()
            }
        }
    }
    val context = LocalContext.current
    var aircraft by rememberSaveable(flight.id) { mutableStateOf(false) }
    var weather by rememberSaveable(flight.id) { mutableStateOf(false) }
    val weatherOn = com.skyguard.flight.moduleOn(com.skyguard.flight.AppModule.WEATHER)
    val linksOn = com.skyguard.flight.moduleOn(com.skyguard.flight.AppModule.GUEST)
    var map by rememberSaveable(flight.id) { mutableStateOf(false) }
    var historyOpen by rememberSaveable(flight.id) { mutableStateOf(false) }
    var sources by rememberSaveable(flight.id) { mutableStateOf(false) }
    val observations = flight.statusObservations.orEmpty().sortedByDescending { it.observedAt }
    val disagreement = flight.statusConflictSource != null ||
        observations.mapNotNull { it.departureForecast }.distinct().size > 1 ||
        observations.mapNotNull { it.arrivalForecast }.distinct().size > 1 ||
        observations.mapNotNull { it.reportedGate }.distinct().size > 1 ||
        observations.filter { it.status.name != "UNKNOWN" }.map { it.status }.distinct().size > 1
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                    TopAppBar(
                        title = {
                            Text(
                                text = displayFlightNumber(flight.flightNumber),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ui_back)) } },
                        actions = {
                            IconButton(onClick = {
                                val summary = listOfNotNull(
                                    displayFlightNumber(flight.flightNumber).takeIf(String::isNotBlank),
                                    listOfNotNull(flight.departure?.iata, flight.arrival?.iata)
                                        .takeIf { it.size == 2 }?.joinToString(" → "),
                                ).joinToString(" · ")
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                cm?.setPrimaryClip(android.content.ClipData.newPlainText("flight", summary))
                                android.widget.Toast.makeText(context, com.skyguard.flight.tr("Скопировано", "Copied"), android.widget.Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(
                                    Icons.Outlined.ContentCopy,
                                    com.skyguard.flight.tr("Копировать", "Copy"),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!archived) {
                                IconButton(onClick = onDelete) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.ui_delete), tint = SkyTheme.colors.bad) }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    )
                    val sub = listOfNotNull(
                        LocalContext.current.localizedAirline(flight),
                        uiDate(flight.date, withWeekday = true),
                    ).joinToString(" · ")
                    val obs = flight.routeObservation(now)
                    if (sub.isNotBlank() || obs != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = sub,
                                modifier = Modifier.weight(1f),
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            obs?.let { point ->
                                val isLive = flight.currentPosition(now) != null
                                val age = signalAgeLabel(point.fetchedAt, now)
                                Text(
                                    text = stringResource(R.string.fl_pos_updated, age),
                                    color = if (isLive) SkyTheme.colors.good else SkyTheme.colors.warn,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    textAlign = TextAlign.End,
                                )
                            }
                        }
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (flight.isDemo) item(key = "demo_notice") {
                        DemoNotice(onClearDemo?.let { clear -> { clear(); onDismiss() } })
                    }
                    item(key = "routeMap") {
                        val route = flight.copy(live = flight.routeObservation(now))
                        val obs = flight.routeObservation(now)
                        val mapMeta = if (obs != null) stringResource(R.string.fl_pos_source, sourceName(obs.source)) else routeCaption(flight, now)
                        mapMeta?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (route.hasMapData()) {
                            FlightMap(route, Modifier.fillMaxWidth().height(236.dp), onMapVisibilityChanged, isMapActive)
                        } else MessageList(listOf(stringResource(R.string.ui_no_map_data)))
                    }
                    item { TelemetryPanel(flight,monitoredFlights,now) }
                    item {
                        FlightCard(
                            flight,
                            airspace = if (archived) emptyMap() else airspace,
                            onOpenAirportInfo = onOpenAirportInfo,
                            detailed = true,
                            showArrivalDetails = !flight.hasLandedAtDestination(now),
                            shortcut = {
                                val accents by AviationRegistry.airlineBrandAccents.collectAsState()
                                val detailBrand = remember(flight.flightNumber, flight.airlineName, accents) { flight.brandStyle(accents) }
                                if (onPass != null) PassengerShortcuts(flight, passes, onPass, brandBg = detailBrand?.background)
                                if (flight.statusUpdatedAt != null || flight.statusIssue != null) {
                                    var showSourceDiag by rememberSaveable(flight.id) { mutableStateOf(false) }
                                    val diagText = context.statusSourceDetails(flight, now).orEmpty()
                                    if (diagText.isNotBlank()) {
                                        Surface(
                                            onClick = { showSourceDiag = !showSourceDiag },
                                            shape = RoundedCornerShape(999.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                        ) {
                                            Text(
                                                text = "ⓘ " + com.skyguard.flight.tr("Источники", "Sources") + if (showSourceDiag) " ▴" else " ▾",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            )
                                        }
                                        if (showSourceDiag) {
                                            Text(
                                                diagText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            },
                        )
                    }
                    if (Edition.play && listOf(flight.statusSource, flight.scheduleSource, flight.dataSource).any { it.orEmpty().contains("AeroDataBox") })
                        item { AeroDataBoxAttribution() }
                    item(key = "linked_booking") {
                        val ticketRev by com.skyguard.flight.TicketStore.revision.collectAsState()
                        val linkedTicket = remember(flight.id, flight.flightNumber, flight.date, ticketRev) {
                            com.skyguard.flight.matchTicketForFlight(com.skyguard.flight.TicketStore.load(context), flight)
                        }
                        if (linkedTicket != null) {
                            SectionCard(title = com.skyguard.flight.tr("Бронь", "Booking")) {
                                if (linkedTicket.pnr.isNotBlank()) {
                                    KeyValueRow("PNR", linkedTicket.pnr)
                                }
                                if (linkedTicket.ticketNumber.isNotBlank()) {
                                    KeyValueRow(com.skyguard.flight.tr("Билет", "Ticket"), linkedTicket.ticketNumber)
                                }
                                if (linkedTicket.baggageFare.isNotBlank()) {
                                    KeyValueRow(stringResource(R.string.ui_baggage), linkedTicket.baggageFare)
                                }
                                if (linkedTicket.pnr.isNotBlank()) {
                                    FilledTonalButton(
                                        onClick = {
                                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("PNR", linkedTicket.pnr))
                                            android.widget.Toast.makeText(context, com.skyguard.flight.tr("Скопировано", "Copied"), android.widget.Toast.LENGTH_SHORT).show()
                                        },
                                        shape = MaterialTheme.shapes.small,
                                    ) {
                                        Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(com.skyguard.flight.tr("Копировать PNR", "Copy PNR"))
                                    }
                                }
                            }
                        }
                    }
                    if (flight.hasCompleteLeg) item { com.skyguard.flight.ClientLinks(flight, onBoostFlight = onBoostFlight.takeUnless { archived }, linksEnabled = linksOn) }
                    if (!flight.hasCompleteLeg && !archived) {
                        item { FilledTonalButton(onClick = onRepairRoute, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_repair_route)) } }
                    }
                    if (!archived && !flight.hasDeparted(now) && flight.status?.isFinal != true) {
                        item { PassengerDeadlinesCard(flight, onSetPassengerDeadlines) }
                    }
                    if (flight.hasLandedAtDestination()) {
                        val arrival = flight.arrival
                        if (arrival != null) {
                            item {
                                SectionCard(title = stringResource(R.string.arriving_at, arrival.iata ?: arrival.icao.orEmpty())) {
                                    KeyValueRow(stringResource(R.string.ui_arr_terminal), arrival.displayTerminal)
                                    KeyValueRow(stringResource(R.string.arrival_belt), arrival.baggageBelt ?: stringResource(R.string.ui_no_data))
                                    TextButton(onClick = { onOpenAirportInfo(arrival) }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.arrival_airport_guide)) }

                                }
                            }
                        }
                    }
                    if (!archived) item { TravelNotes(flight, now, weatherOn) }
                    if (weatherOn) item {
                        val summary = flight.arrivalOutlook?.firstOrNull { it.startsWith("К прилёту") || it.startsWith("On arrival") }?.takeIf { flight.outlookEta == flight.arrival?.expectedInstant?.toEpochMilli() && flight.arrWeather?.forecastReading?.isExpired(now) == false && !flight.hasLandedAtDestination(now) }
                        MetroFold(stringResource(R.string.weather321), weather, summary?.let { com.skyguard.flight.arrivalLine(it) }.takeUnless { weather }) { weather = !weather }
                    }
                    if (weatherOn && weather) item {
                        FlightWeatherCard(flight = flight, now = now)
                    }
                    if (!archived && !flight.isDemo && flight.date != null && flight.departure?.iata != null && flight.arrival?.iata != null &&
                        com.skyguard.flight.skyLinkNumber(flight.flightNumber) != null) item {
                        val isDisrupted = flight.status == FlightStatus.CANCELED ||
                            flight.status == FlightStatus.DIVERTED ||
                            (flight.departure.delayMinutes ?: 0) >= 60 ||
                            (flight.arrival.delayMinutes ?: 0) >= 60
                        InsightPanel(
                            keys = skyKeys,
                            target = com.skyguard.flight.InsightTarget(
                                number = com.skyguard.flight.skyLinkNumber(flight.flightNumber).orEmpty(),
                                date = flight.date,
                                from = flight.departure.iata,
                                to = flight.arrival.iata,
                                reg = flight.aircraftReg.orEmpty(),
                            ),
                            disrupted = isDisrupted,
                        )
                    }
                    item { MetroFold(stringResource(R.string.ui_aircraft), aircraft,
                        listOfNotNull(flight.effectiveAircraftModel, flight.aircraftReg).joinToString(" · "),
                        MaterialTheme.colorScheme.secondary) { aircraft = !aircraft } }
                    if (aircraft) {
                        item { AircraftSection(flight, isAircraftLoading, onRefreshPhoto, !archived && !flight.hasLandedAtDestination(now)) }
                        flight.locationIssue?.let { issue ->
                            item { Text("AeroDataBox · $issue", style = MaterialTheme.typography.labelSmall) }
                        }
                        flight.retryAt?.takeIf { it > now }?.let { until ->
                            item { Text(stringResource(R.string.fl_status_paused_until, flightSourceTimestamp(until, flight.departure?.effectiveTimeZoneId))) }
                        }
                        item { FlightDurationSection(flight) }
                        // InboundAircraftCard intentionally removed: flightNumber-1 is kept only as a silent enrichment hint.
                    }
                    item {
                        val signal = flight.lastMatchedSignal(now)
                        MetroFold(stringResource(R.string.observations322), map,
                            signal?.let { stringResource(R.string.last321, flightSourceTimestamp(it.fetchedAt, flight.departure?.effectiveTimeZoneId)) }
                                ?: stringResource(if (flight.hasDeparted(now)) R.string.no_signal321 else R.string.route321)) { map = !map }
                    }
                    if (map) {
                        item {
                            val openSkyReady = skyKeys != null && skyKeys.openSkyLicenseConfirmed &&
                                skyKeys.skyChannel != com.skyguard.flight.SkyChannel.INVALID
                            val channel = when {
                                !openSkyReady -> stringResource(R.string.fl_adsb_nokey)
                                skyKeys?.skyChannel == com.skyguard.flight.SkyChannel.PUBLIC -> "OpenSky API + ADSB.lol"
                                skyKeys?.skyChannel == com.skyguard.flight.SkyChannel.PERSONAL -> "OpenSky OAuth + ADSB.lol"
                                skyKeys?.skyChannel == com.skyguard.flight.SkyChannel.PROXY -> "OpenSky Docker + ADSB.lol"
                                else -> stringResource(R.string.fl_adsb_nokey)
                            }
                            var editTracker by remember { mutableStateOf(false) }
                            val autoCallsigns = remember(flight.flightNumber, flight.operatingCarrierIata, flight.callsign, flight.operationalCallsign) {
                                flight.copy(manualCallsign = null).candidateSkyCallsigns()
                            }
                            SectionCard(title = stringResource(R.string.fl_pos_channel_title, channel)) {
                                val attempt = flight.skyAttempt
                                val address = (flight.effectiveModeS ?: attempt?.address)?.uppercase()
                                val observedHex = (flight.live ?: flight.lastOpenSky)?.openSky?.icao24?.uppercase()
                                Text(stringResource(R.string.fl_expected_hex, address ?: "—", observedHex ?: "—"))
                                if (flight.manualModeS != null || flight.manualCallsign != null) {
                                    val manualParts = listOfNotNull(
                                        flight.manualModeS?.uppercase()?.let { "ICAO24 $it" },
                                        flight.manualCallsign?.let { stringResource(R.string.fl_manual_callsign, it) },
                                    ).joinToString(" · ")
                                    Text(
                                        stringResource(R.string.fl_manual_prefix, manualParts),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                listOf(
                                    stringResource(R.string.fl_lbl_schedule) to flight.scheduleUpdatedAt,
                                    stringResource(R.string.fl_lbl_status) to flight.statusUpdatedAt,
                                    stringResource(R.string.fl_lbl_aircraft) to flight.aircraftMetadataUpdatedAt,
                                    stringResource(R.string.fl_lbl_position) to flight.lastMatchedSignal(now)?.fetchedAt,
                                ).forEach { (label, stamp) ->
                                    if (stamp != null) Text(stringResource(R.string.fl_mins_ago, label, (now - stamp).coerceAtLeast(0L) / 60000), style = MaterialTheme.typography.labelSmall)
                                }
                                if (skyKeys != null) {
                                    var budgetOpen by remember { mutableStateOf(false) }
                                    TextButton(onClick = { budgetOpen = !budgetOpen }, shape = MaterialTheme.shapes.small) {
                                        Text(stringResource(if (budgetOpen) R.string.fl_hide_pos_quota else R.string.fl_show_pos_quota))
                                    }
                                    if (budgetOpen) Text(remember(context) { com.skyguard.flight.SkyGuardRepository(context).positioningStatistics() }, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(listOfNotNull(flight.aircraftReg, address, flight.effectiveCallsign ?: autoCallsigns.firstOrNull())
                                    .joinToString(" · "))
                                if (autoCallsigns.isNotEmpty()) {
                                    Text(
                                        stringResource(R.string.fl_search_callsigns, autoCallsigns.joinToString(", ")),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(when {
                                    attempt?.result == "ok" -> flight.live?.source?.let { stringResource(R.string.fl_sig_found_src, sourceName(it)) } ?: stringResource(R.string.fl_sig_found)
                                    attempt?.result == "stale" -> stringResource(R.string.fl_sig_stale)
                                    attempt?.result == "forbidden" -> "OpenSky · HTTP 403"
                                    attempt?.result == "wrongHex" -> stringResource(R.string.os_hex_conflict)
                                    attempt?.result == "callsign" && attempt.aircraftOnly != null -> stringResource(R.string.fl_sig_other_cs, attempt.aircraftOnly.openSky?.callsign ?: "—")
                                    attempt?.result == "unverified" && attempt.aircraftOnly != null -> stringResource(R.string.fl_sig_unverified)
                                    attempt?.result == "quota" -> stringResource(R.string.fl_sig_quota)
                                    attempt?.result == "network" -> stringResource(R.string.fl_sig_network)
                                    attempt?.result == "empty" -> stringResource(R.string.fl_sig_empty)
                                    skyKeys != null && openSkyReady -> stringResource(com.skyguard.flight.openSkyHint(skyKeys, flight, now))
                                    else -> stringResource(R.string.fl_sig_default)
                                })
                                flight.observedDistanceKm()?.let { Text(stringResource(R.string.fl_obs_distance, it)) }
                                flight.skyRetryAt?.takeIf { it > now }?.let {
                                    Text(stringResource(R.string.fl_next_check_after, flightSourceTimestamp(it, flight.departure?.effectiveTimeZoneId)))
                                }
                                attempt?.let { Text(flightSourceTimestamp(it.time, flight.departure?.effectiveTimeZoneId),
                                    style = MaterialTheme.typography.labelSmall) }
                                val depMs = flight.departure?.expectedInstant?.toEpochMilli() ?: flight.departure?.scheduledInstant?.toEpochMilli()
                                val withinSkyWindow = depMs == null || depMs - now <= 6 * 3_600_000L || flight.manualModeS != null || flight.manualCallsign != null || flight.live != null
                                if (!archived && flight.status?.isFinal != true && !flight.hasLandedAtDestination(now) && withinSkyWindow) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = onCheckAircraft,
                                            enabled = (attempt == null || now - attempt.time !in 0 until 15_000L || flight.manualModeS != null || flight.manualCallsign != null),
                                            shape = MaterialTheme.shapes.small,
                                        ) {
                                            Text(stringResource(R.string.fl_find_in_sky))
                                        }
                                        if (onSetManualTracking != null) {
                                            OutlinedButton(onClick = { editTracker = true }, shape = MaterialTheme.shapes.small) {
                                                Text(stringResource(R.string.fl_icao_callsign_btn))
                                            }
                                        }
                                    }
                                }
                                attempt?.aircraftOnly?.let { point ->
                                    Text(stringResource(R.string.board_only321), color = MaterialTheme.colorScheme.tertiary)
                                    val label = listOfNotNull(flight.aircraftReg, point.openSky?.callsign, point.openSky?.icao24).joinToString(" · ")
                                    Text(label)
                                    if (now - point.fetchedAt in 0..120_000L) {
                                        FlightMap(TrackedFlight("aircraft", label, live = point), Modifier.fillMaxWidth().height(220.dp))
                                    }
                                    TelemetrySection(point, saved = now - point.fetchedAt !in 0..120_000L)
                                }
                            }
                            if (editTracker && onSetManualTracking != null) {
                                var hexInput by remember(flight.id, flight.manualModeS) {
                                    mutableStateOf(flight.manualModeS?.uppercase().orEmpty())
                                }
                                var csInput by remember(flight.id, flight.manualCallsign) {
                                    mutableStateOf(flight.manualCallsign.orEmpty())
                                }
                                val cleanHex = hexInput.trim()
                                val hexValid = cleanHex.isEmpty() || cleanHex.openSkyHex() != null
                                val cleanCs = csInput.trim()
                                val csValid = cleanCs.isEmpty() || cleanManualCallsign(cleanCs) != null
                                AlertDialog(
                                    onDismissRequest = { editTracker = false },
                                    title = { Text(stringResource(R.string.fl_manual_tracker_title)) },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text(
                                                stringResource(R.string.fl_manual_tracker_hint),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                            OutlinedTextField(
                                                value = hexInput,
                                                onValueChange = { hexInput = it.uppercase().take(8) },
                                                label = { Text("ICAO24 (HEX)") },
                                                placeholder = { Text(stringResource(R.string.fl_hex_placeholder)) },
                                                isError = !hexValid,
                                                supportingText = if (!hexValid) {
                                                    { Text(stringResource(R.string.fl_hex_err)) }
                                                } else null,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                            )
                                            OutlinedTextField(
                                                value = csInput,
                                                onValueChange = { csInput = it.uppercase().take(8) },
                                                label = { Text(stringResource(R.string.fl_cs_label)) },
                                                placeholder = { Text(autoCallsigns.firstOrNull() ?: stringResource(R.string.fl_cs_placeholder)) },
                                                isError = !csValid,
                                                supportingText = if (!csValid) {
                                                    { Text(stringResource(R.string.fl_cs_err)) }
                                                } else if (autoCallsigns.isNotEmpty()) {
                                                    { Text(stringResource(R.string.fl_cs_auto, autoCallsigns.joinToString(", "))) }
                                                } else null,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                                            )
                                        }
                                    },
                                    confirmButton = {
                                        Button(
                                            enabled = hexValid && csValid,
                                            shape = MaterialTheme.shapes.small,
                                            onClick = {
                                                editTracker = false
                                                onSetManualTracking(cleanHex.ifBlank { null }, cleanCs.ifBlank { null })
                                            },
                                        ) { Text(stringResource(R.string.fl_save_and_find)) }
                                    },
                                    dismissButton = {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (flight.manualModeS != null || flight.manualCallsign != null) {
                                                TextButton(onClick = {
                                                    editTracker = false
                                                    onSetManualTracking(null, null)
                                                }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.fl_reset)) }
                                            }
                                            TextButton(onClick = { editTracker = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_cancel)) }
                                        }
                                    },
                                )
                            }
                        }
                        flight.currentPosition(now)?.let { item { TelemetrySection(it) } }
                        flight.lastOpenSky?.takeIf { it.openSky != null && flight.validObservation(it, now) && it != flight.currentPosition(now) }
                            ?.let { point -> item { TelemetrySection(point, saved = true) } }
                    }
                    item {
                        MetroFold(stringResource(if (disagreement) R.string.conflict320 else R.string.sources320), sources,
                            listOfNotNull(flight.scheduleSource, flight.statusSource, flight.lastOpenSky?.source).map(::sourceName).distinct().joinToString(" · "),
                            if (disagreement) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary) { sources = !sources }
                    }
                    if (sources) item {
                        SectionCard(title = stringResource(R.string.ui_sources)) {
                            val scheduleSource = if (flight.scheduleSource == MANUAL_SCHEDULE_SOURCE) {
                                stringResource(R.string.flight_manual_source)
                            } else flight.scheduleUpdatedAt?.let { time ->
                                "${sourceName(flight.scheduleSource ?: flight.dataSource.orEmpty())} · ${flightSourceTimestamp(time, flight.departure?.effectiveTimeZoneId)}"
                            }
                            KeyValueRow(stringResource(R.string.ui_schedule), listOfNotNull(scheduleSource ?: (flight.scheduleSource ?: flight.dataSource)?.let(::sourceName),
                                flight.departure?.scheduledClock(), flight.arrival?.scheduledClock()).joinToString(" · "))
                            if (flight.scheduleSource.orEmpty().let { it.contains("Яндекс", true) || it.contains("Yandex", true) }) {
                                YandexAttribution(yandexCopyright)
                            }
                            KeyValueRow(stringResource(R.string.ui_status), context.statusSourceDetails(flight, now))
                            if (flight.statusConflictSource != null) {
                                Text(
                                    text = com.skyguard.flight.tr(
                                        "Подтверждённый этап рейса сохранён — более ранний статус другого источника не откатывает рейс и запускает перепроверку.",
                                        "Confirmed flight stage kept — an earlier status from another source won’t roll the flight back and triggers a cross-check.",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }

                            KeyValueRow(stringResource(R.string.ui_position), flight.currentPosition(now)?.let { "${sourceName(it.source)} · ${formatClock(it.fetchedAt)}" })
                            KeyValueRow("ICAO24 / ATC", listOfNotNull(
                                (flight.aircraftModeS ?: flight.skyAttempt?.address)?.uppercase(),
                                flight.operationalCallsign ?: flight.callsign).joinToString(" · "))
                            observations.forEach { obs ->
                                KeyValueRow(sourceName(obs.source) + if (obs.source == flight.statusSource) " ✓" else "",
                                    listOfNotNull(context.flightStatus(obs.status, obs.statusRaw),
                                    obs.departureForecast?.let { (flight.departure?.iata ?: "DEP") + " " + flightSourceTimestamp(it, flight.departure?.effectiveTimeZoneId) },
                                    obs.arrivalForecast?.let { (flight.arrival?.iata ?: "ARR") + " " + flightSourceTimestamp(it, flight.arrival?.effectiveTimeZoneId) },
                                    obs.reportedGate?.let { stringResource(R.string.ui_gate) + " " + it },
                                    flightSourceTimestamp(obs.observedAt, flight.departure?.effectiveTimeZoneId)).joinToString(" · "))
                            }
                            flight.touchdownUtc?.let { com.skyguard.flight.sourceUtc(it, now) }?.let {
                                KeyValueRow(stringResource(R.string.fl_touchdown), flightSourceTimestamp(it, flight.arrival?.effectiveTimeZoneId))
                            }
                            flight.atGateUtc?.let { com.skyguard.flight.sourceUtc(it, now) }?.let {
                                KeyValueRow(stringResource(R.string.fl_at_gate), flightSourceTimestamp(it, flight.arrival?.effectiveTimeZoneId))
                            }
                            flight.changes.orEmpty().asReversed().forEach { event ->
                                KeyValueRow(flightSourceTimestamp(event.at, flight.departure?.effectiveTimeZoneId),
                                    listOfNotNull(event.source?.let(::sourceName), when (event.field) {
                                        "GATE" -> stringResource(R.string.ui_gate)
                                        "T" -> stringResource(R.string.ui_dep_terminal)
                                        "STATUS" -> stringResource(R.string.ui_status)
                                        "BELT" -> stringResource(R.string.fl_ev_belt)
                                        "CHECKIN" -> stringResource(R.string.fl_ev_checkin)
                                        "ARR_GATE" -> stringResource(R.string.fl_ev_arr_gate)
                                        "PLAN" -> stringResource(R.string.fl_ev_plan)
                                        "REG" -> stringResource(R.string.ui_aircraft)
                                        else -> event.field
                                    }, eventClock(event.before, if (event.field == "ARR") flight.arrival else flight.departure),
                                        "→", eventClock(event.after, if (event.field == "ARR") flight.arrival else flight.departure)).joinToString(" "))
                            }
                            flight.checks.orEmpty().sortedByDescending { it.time }.forEach { check ->
                                KeyValueRow(check.channel, listOfNotNull(
                                    flightSourceTimestamp(check.time, flight.departure?.effectiveTimeZoneId),
                                    check.code?.let { "HTTP $it" } ?: stringResource(R.string.fl_no_http_code),
                                    check.rows?.let { stringResource(R.string.fl_candidates_n, it) },
                                    stringResource(R.string.fl_selected_n, check.accepted)
                                ).joinToString(" · "))
                            }
                            OfficialFlightLinks(flight)
                        }
                    }
                    if (flight.hasCompleteLeg && !archived && !flight.isDemo) {
                        item { MetroFold(stringResource(R.string.ui_history), historyOpen,
                            accent = MaterialTheme.colorScheme.secondary) { historyOpen = !historyOpen } }
                        if (historyOpen) item { HistorySection(flight, flight.historyForRoute, historyState, onLoadHistory, onPastTrack?.takeIf { skyKeys?.openSkyLicenseConfirmed == true && skyKeys.skyChannel == com.skyguard.flight.SkyChannel.PERSONAL }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlightDurationSection(flight: TrackedFlight) {
    val scheduled = flight.scheduledFlightMinutes
    val estimated = flight.estimatedFlightMinutes
    val actual = flight.actualFlightMinutes
    if (scheduled == null && estimated == null && actual == null) return
    SectionCard(title = stringResource(R.string.ui_flight_time)) {
        KeyValueRow(stringResource(R.string.ui_on_schedule), scheduled?.let { uiDuration(it) })
        if (actual == null) KeyValueRow(stringResource(R.string.ui_estimated), estimated?.let { uiDuration(it) })
        if (actual != null) {
            val diff = scheduled?.let { actual - it }
            val actualLabel = when {
                diff == null || diff == 0 -> uiDuration(actual)
                else -> "${uiDuration(actual)} (${formatSignedMinutes(diff)})"
            }
            val color = if (diff != null && diff > 0) SkyTheme.colors.bad else SkyTheme.colors.good
            KeyValueRow(stringResource(R.string.ui_actual), actualLabel, color)
        }
    }
}

@Composable
internal fun AircraftThumbnail(flight: TrackedFlight) {
    val picture = flight.matchedPicture ?: return
    val handler = androidx.compose.ui.platform.LocalUriHandler.current
    var failed by androidx.compose.runtime.remember(picture.url) { androidx.compose.runtime.mutableStateOf(false) }
    if (failed) { Text(stringResource(R.string.fl_photo_failed)); return }
    Row(Modifier.fillMaxWidth().clickable { runCatching { handler.openUri(picture.page) } }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(model = LocalContext.current.let { context -> remember(picture.url) { com.skyguard.flight.photoRequest(context, picture) } }, contentDescription = flight.aircraftReg,
            contentScale = ContentScale.Fit, modifier = Modifier.width(112.dp).height(76.dp),
            onError = { failed = true })
        Spacer(Modifier.width(10.dp))
        Text(listOfNotNull(picture.author.takeIf { it.isNotBlank() }?.let { "© $it" },
            picture.credit + " ↗").joinToString("\n"), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun AircraftSection(flight: TrackedFlight, isLoading: Boolean, refreshPhoto: () -> Unit, canRefresh: Boolean) {
    val model = flight.effectiveAircraftModel
    val msn = flight.effectiveMsn
    SectionCard {
        AircraftThumbnail(flight)
        val handler = androidx.compose.ui.platform.LocalUriHandler.current
        flight.aircraftReg?.takeIf { it.isNotBlank() }?.let { reg ->
            flight.photoIssue?.let { Text(stringResource(R.string.fl_photo_issue, it), style = MaterialTheme.typography.labelSmall) }
            Row {
                if (canRefresh) TextButton(onClick = refreshPhoto, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.fl_refresh_photo)) }
                TextButton(onClick = {
                    val code = android.net.Uri.encode(commonsRegistration(reg))
                    runCatching { handler.openUri("https://www.jetphotos.com/registration/$code") }
                }, shape = MaterialTheme.shapes.small) { Text("JetPhotos ↗") }
            }
        }
        KeyValueRow(stringResource(R.string.ui_type), model)
        KeyValueRow(stringResource(R.string.ui_aircraft_registration), knownField(flight.aircraftReg))
        if (knownField(flight.aircraftReg) == null) {
            Text(stringResource(R.string.live_board_not_known), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        KeyValueRow(stringResource(R.string.ui_msn), msn)
        KeyValueRow(stringResource(R.string.ui_aircraft_age), LocalContext.current.localizedAircraftAge(flight) ?: stringResource(R.string.ui_no_data))
        if (flight.ageLabel.isNullOrBlank() && !flight.aircraftReg.isNullOrBlank()) {
            Text(if (isLoading) stringResource(R.string.ui_lookup_age) else stringResource(R.string.ui_lookup_age_empty),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // В версии для Google Play источник возраста показан, только если этого требуют его условия.
        (flight.aircraftAgeSource ?: flight.aircraftDetails?.sourceUrl)?.takeIf { url ->
            !Edition.play || listOf("aerodatabox.com", "opensky-network.org").any { it in url }
        }?.let { source ->
            KeyValueRow(stringResource(R.string.ui_age_source), runCatching { java.net.URI(source).host }.getOrNull() ?: source)
        }
        KeyValueRow(stringResource(R.string.ui_callsign), flight.operationalCallsign ?: flight.callsign)
    }
}

@Composable
private fun TelemetrySection(live: LiveTelemetry, saved: Boolean = false) {
    SectionCard(title = stringResource(if (saved) R.string.os_saved else R.string.ui_telemetry)) {
        KeyValueRow(stringResource(R.string.ui_coordinates), "%.3f, %.3f".format(live.lat, live.lon))
        KeyValueRow(stringResource(R.string.ui_altitude), live.altitudeM?.let { if (live.onGround == true) stringResource(R.string.ui_on_ground) else stringResource(R.string.text_meters, it) })
        KeyValueRow(stringResource(R.string.ui_ground_speed), live.speedKmh?.let { stringResource(R.string.text_speed, it) })
        KeyValueRow(stringResource(R.string.ui_heading), live.headingDeg?.let { "${it.toInt()}°" })
        KeyValueRow(stringResource(R.string.ui_squawk), live.squawk, if (live.squawk in setOf("7500", "7600", "7700")) SkyTheme.colors.bad else MaterialTheme.colorScheme.onSurface)
        KeyValueRow(stringResource(R.string.ui_source), "${sourceName(live.source)}, ${formatClock(live.fetchedAt)}")
        OpenSkyReadings(live)
    }
}

@Composable
private fun HistorySection(flight: TrackedFlight, history: FlightHistory?, state: HistoryState?, onLoad: () -> Unit,
    request: (suspend (ObservedLeg) -> Fetch<List<List<PastPoint>>>)?) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var selected by androidx.compose.runtime.remember(flight.id,history?.loadedAt) { androidx.compose.runtime.mutableStateOf<ObservedLeg?>(null) }
    var response by androidx.compose.runtime.remember(flight.id,history?.loadedAt) { androidx.compose.runtime.mutableStateOf<Fetch<List<List<PastPoint>>>?>(null) }
    val clock = sourceClock()
    SectionCard {
        if (history != null && history.total > 0) {
            val scheduleOnly = history.source == com.skyguard.flight.YANDEX_HISTORY_SOURCE
            val openSkyObservations = history.source == com.skyguard.flight.OPEN_SKY_HISTORY_SOURCE
            val statusUnavailable = scheduleOnly || openSkyObservations
            Text(
                when {
                    scheduleOnly -> stringResource(R.string.text_yandex_history_summary, history.days)
                    openSkyObservations -> stringResource(R.string.text_opensky_history_summary, history.days)
                    history.delayed == 0 && history.canceled == 0 -> stringResource(R.string.text_no_delays, history.days)
                    else -> stringResource(R.string.text_history_delays, history.delayed, history.days)
                },
                fontWeight = FontWeight.SemiBold,
            )
            InfoTilesRow(
                if (statusUnavailable) listOf(stringResource(R.string.ui_history_flights) to history.total.toString())
                else listOfNotNull(
                    stringResource(R.string.ui_history_flights) to history.total.toString(),
                    stringResource(R.string.text_delays_above, DELAY_THRESHOLD_MIN) to history.delayed.toString(),
                    stringResource(R.string.ui_history_cancellations) to history.canceled.toString(),
                    history.avgDelayMinutes?.let { stringResource(R.string.ui_history_delay_average) to uiDuration(it) },
                )
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            history.entries.take(31).forEach { h ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(uiDate(h.date) ?: h.date, Modifier.width(64.dp), fontSize = 13.sp)
                    Text(h.route ?: "", Modifier.weight(1f), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val delay = h.depDelayMinutes
                    val (label, color) = when {
                        h.status == FlightStatus.CANCELED -> stringResource(R.string.ui_cancelled_lower) to SkyTheme.colors.bad
                        delay != null && delay >= DELAY_THRESHOLD_MIN -> "+${uiDuration(delay)}" to SkyTheme.colors.warn
                        delay != null -> stringResource(R.string.ui_on_time_lower) to SkyTheme.colors.good
                        openSkyObservations -> stringResource(R.string.text_opensky_observed) to MaterialTheme.colorScheme.onSurfaceVariant
                        else -> (LocalContext.current.flightStatus(h.status, h.statusRaw) ?: stringResource(R.string.ui_no_data_lower)) to MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Text(label, fontSize = 13.sp, color = color, fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
                }
                h.observation?.let { leg ->
                    ObservedLegDetails(leg)
                    if (request != null && openSkyObservations && leg.trackSecond(clock/1000) != null) {
                        val loading = selected != null && response == null
                        TextButton(enabled = !loading, onClick = {
                            if (selected == leg) {
                                selected = null
                                response = null
                            } else {
                                selected = leg
                                response = null
                                scope.launch { response = request(leg) }
                            }
                        }, shape = MaterialTheme.shapes.small) { Text(stringResource(if (selected != leg) R.string.fl_track_opensky else if (loading) R.string.ui_loading else R.string.fl_close_track)) }
                        if (selected == leg && !loading) {
                            val path = response?.value
                            if (path.isNullOrEmpty()) Text(response?.error ?: stringResource(R.string.fl_track_unavailable))
                            else {
                                Text(stringResource(R.string.fl_track_archive, h.date, path.sumOf { it.size }))
                                FlightMap(TrackedFlight("past-" + leg.firstSeen, flight.flightNumber,
                                    departure = flight.departure, arrival = flight.arrival),
                                    Modifier.fillMaxWidth().height(220.dp), past = path)
                            }
                        }
                    }
                }
            }
            Text(
                stringResource(
                    when {
                        scheduleOnly -> R.string.text_history_updated_yandex
                        openSkyObservations -> R.string.text_history_updated_opensky
                        else -> R.string.text_history_updated
                    },
                    formatClock(history.loadedAt).orEmpty(),
                ),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (history != null) {
            Text(stringResource(R.string.text_no_history, history.days), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (history.source == com.skyguard.flight.OPEN_SKY_HISTORY_SOURCE) {
                Text(
                    stringResource(R.string.text_history_updated_opensky, formatClock(history.loadedAt).orEmpty()),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Text(stringResource(R.string.ui_history_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
        state?.error?.let { MessageList(listOf(it)) }
        FilledTonalButton(onClick = onLoad, enabled = state?.isLoading != true, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
            if (state?.isLoading == true) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_loading))
            } else {
                Icon(Icons.Outlined.History, null)
                Spacer(Modifier.width(8.dp))
                Text(if (history == null) stringResource(R.string.ui_load_history) else stringResource(R.string.ui_refresh_history))
            }
        }
    }
}

// ============================ Поиск ============================

internal fun LazyListScope.flightSearchResults(
    outcome: SearchOutcome,
    trackedIds: Set<String>,
    onTrack: (TrackedFlight) -> Unit,
    trackedFlights: List<TrackedFlight> = emptyList(),
    onOpenTracked: ((TrackedFlight) -> Unit)? = null,
) {
    if (outcome.flights.isEmpty()) {
        item {
            Text(stringResource(R.string.ui_no_results), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
    if (outcome.messages.isNotEmpty()) item { MessageList(outcome.messages) }
    outcome.flights.forEach { flight ->
        val tracked = flight.legKey in trackedIds
        val matchedTracked = if (tracked) trackedFlights.firstOrNull { it.legKey == flight.legKey } else null
        val (leg, departureAt, arrivalAt) = flight.movementKey()
        item(key = "$leg|$departureAt|$arrivalAt") {
            FlightCard(flight, bottom = {
                Button(
                    onClick = {
                        if (tracked && matchedTracked != null && onOpenTracked != null) onOpenTracked(matchedTracked)
                        else onTrack(flight)
                    },
                    enabled = !tracked || (matchedTracked != null && onOpenTracked != null),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(if (tracked) Icons.Default.Check else Icons.Default.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (tracked) stringResource(R.string.ui_already_tracking) else stringResource(R.string.ui_track))
                }
            })
        }
    }
}

@Composable
private fun eventClock(value: String, endpoint: FlightEndpoint?): String {
    val instant = runCatching { java.time.Instant.parse(value) }.getOrNull() ?: return value
    return flightSourceTimestamp(instant.toEpochMilli(), endpoint?.effectiveTimeZoneId)
}

@Composable
private fun AutoTransferCard(pair: com.skyguard.flight.TransferItem, now: Long, oag: OagConnectionActions?) {
    var expanded by rememberSaveable(pair.inbound.reference.id,pair.outbound.reference.id) { mutableStateOf(false) }
    val c = pair.info
    val mins = listOfNotNull(c.remainingMinutes,c.gateMinutes).minOrNull() ?: return
    val place = listOfNotNull(c.arrivalAirport,c.departureAirport).distinct().joinToString(" → ")
    val label = stringResource(when {
        mins <= 0 -> R.string.fl_conn_risk
        c.belowMct -> R.string.fl_conn_below_mct
        c.changesAirport -> R.string.fl_conn_airport_change
        mins == c.gateMinutes -> R.string.fl_conn_to_gate
        else -> R.string.fl_conn_to_dep
    })
    val amount = kotlin.math.abs(mins)
    val durText = if (amount >= 60) stringResource(R.string.fl_dur_hm, amount / 60, amount % 60)
        else stringResource(R.string.fl_dur_m, amount)
    Column(Modifier.fillMaxWidth()) {
        MetroFold("$label · $place · " + (if (mins < 0) "−" else "") + durText, expanded) { expanded = !expanded }
        c.mct?.let { mct ->
            Text(
                stringResource(R.string.fl_mct_line, mct.minutes, mct.reason, mct.source),
                style = MaterialTheme.typography.labelSmall,
                color = if (c.belowMct) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(displayFlightNumber(pair.inbound.reference.flightNumber) + " → " + displayFlightNumber(pair.outbound.reference.flightNumber),
            style = MaterialTheme.typography.labelMedium,
            color = if(c.changesAirport || mins <= 0 || c.belowMct) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        oag?.let { OagConnectionSection(pair, atRisk = mins <= 0 || c.belowMct, expanded, now, it) }
        val ctx = LocalContext.current
        val docsProfile by com.skyguard.flight.DocsProfileStore.observe(ctx).collectAsState()
        if (docsProfile.showVisaHints()) {
            val visaCatalog = remember { com.skyguard.flight.VisaRules.load(ctx) }
            val inFrom = remember(pair.inbound.from) { com.skyguard.flight.AviationRegistry.findAirport(pair.inbound.from) }
            val inTo = remember(pair.inbound.to) { com.skyguard.flight.AviationRegistry.findAirport(pair.inbound.to) }
            val outFrom = remember(pair.outbound.from) { com.skyguard.flight.AviationRegistry.findAirport(pair.outbound.from) }
            val outTo = remember(pair.outbound.to) { com.skyguard.flight.AviationRegistry.findAirport(pair.outbound.to) }
            val transitWarn = remember(docsProfile, inFrom, inTo, outFrom, outTo, visaCatalog) {
                com.skyguard.flight.VisaRules.evaluateTransit(
                    profile = docsProfile,
                    prevFromCountry = inFrom?.country,
                    prevToAirport = inTo?.iata ?: pair.inbound.to,
                    prevToCountry = inTo?.country,
                    nextFromAirport = outFrom?.iata ?: pair.outbound.from,
                    nextFromCountry = outFrom?.country,
                    nextToCountry = outTo?.country,
                    catalog = visaCatalog,
                )
            }
            transitWarn?.let { tw ->
                val bg = if (tw.level == com.skyguard.flight.VisaCheckLevel.ERROR) SkyTheme.colors.badBg else SkyTheme.colors.warnBg
                val fg = if (tw.level == com.skyguard.flight.VisaCheckLevel.ERROR) SkyTheme.colors.onBadBg else SkyTheme.colors.onWarnBg
                Surface(
                    onClick = {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tw.iataUrl))) }
                    },
                    shape = MaterialTheme.shapes.small,
                    color = bg,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Text(
                        "⚠️ ${com.skyguard.flight.visaScope()} · ${tw.badge}: ${tw.detail} Timatic ↗",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        fontSize = 12.sp,
                        color = fg,
                    )
                }
            }
        }
        if (expanded) TripConnectionCard(c,pair.inbound,pair.outbound,now,null,null,null)
    }
}
