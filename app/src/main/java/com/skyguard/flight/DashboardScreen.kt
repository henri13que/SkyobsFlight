package com.skyguard.flight

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Domain
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.skyguard.flight.ui.AirportsTab
import com.skyguard.flight.ui.BoardingPassScannerDialog
import com.skyguard.flight.ui.FidsDialog
import com.skyguard.flight.ui.FlightCard
import com.skyguard.flight.ui.FlightDetailsDialog
import com.skyguard.flight.ui.FlightsTab
import com.skyguard.flight.ui.FullScreenBoardingPassDialog
import com.skyguard.flight.ui.ManualFlightDialog
import com.skyguard.flight.ui.ScheduleTab
import com.skyguard.flight.ui.SkyGuardBrandMark
import com.skyguard.flight.ui.WalletTab

private data class TabSpec(val tab: AppTab, val label: Int, val icon: ImageVector)

private val TABS = listOf(
    TabSpec(AppTab.FLIGHTS, R.string.tab_flights, Icons.Outlined.Flight),
    TabSpec(AppTab.SCHEDULE, R.string.tab_schedule, Icons.Outlined.Search),
    TabSpec(AppTab.WALLET, R.string.tab_wallet, Icons.Outlined.QrCode2),
    TabSpec(AppTab.AIRPORTS, R.string.tab_airports, Icons.Outlined.Domain),
    TabSpec(AppTab.STATS, R.string.tab_stats, Icons.Outlined.BarChart),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(viewModel: FlightDashboardViewModel) {
    val state by viewModel.uiState.collectAsState()
    var adding by rememberSaveable { mutableStateOf(false) }
    var source by rememberSaveable { mutableStateOf<AddSource?>(null) }
    var showAddBooking by rememberSaveable { mutableStateOf(false) }
    if (adding) AddFlightSheet({ adding = false }) { choice ->
        adding = false
        when (choice) {
            AddSource.BOOKING -> showAddBooking = true
            AddSource.NUMBER -> viewModel.openSearch()
            AddSource.ROUTE -> {
                viewModel.updateSchedule(mode = ScheduleSearchMode.ROUTE)
                viewModel.selectTab(AppTab.SCHEDULE)
            }
            AddSource.SCAN -> viewModel.openScanner(true)
            AddSource.MANUAL -> source = AddSource.MANUAL
            else -> source = choice
        }
    }
    if (source != null && source != AddSource.MANUAL) {
        com.skyguard.flight.ui.TripImportButton(state.flights, viewModel, source) { source = null }
    }
    var openSources by rememberSaveable { mutableStateOf(false) }
    var openData by rememberSaveable { mutableStateOf(false) }
    val backupChanges by BackupReminder.changes.collectAsState()
    val context = LocalContext.current
    val missingBackups by produceState(emptyList<BackupKind>(), backupChanges, state.flights.size,
        state.boardingPasses.size, state.tab, state.showSettings) {
        val missing = viewModel.missingBackups()
        value = missing.takeIf { BackupReminder.due(it, BackupReminder.snoozedUntil(context), System.currentTimeMillis()) }.orEmpty()
    }
    var connecting by rememberSaveable { mutableStateOf(false) }
    if (connecting) com.skyguard.flight.ui.ConnectKeyDialog(state.keys, { viewModel.saveKeys(it) }, viewModel::trialSearch) { connecting = false }
    var showManualFlight by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.ui_undo)
    val currentContext = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current

    var walletImportRequest by remember { mutableStateOf(false) }
    var walletDocuments by rememberSaveable { mutableStateOf(false) }
    val okRegex = remember {
        Regex(
            """^(?:\u0414\u043e\u0431\u0430\u0432\u043b\u0435\u043d|\u0421\u043e\u0445\u0440\u0430\u043d\u0435\u043d|\u0421\u043e\u0445\u0440\u0430\u043d\u0451\u043d|\u041f\u0440\u0438\u043a\u0440\u0435\u043f\u043b|\u0422\u0430\u043b\u043e\u043d \u0441\u043e\u0445\u0440\u0430\u043d|\u041f\u0440\u0438\u043c\u0435\u0440 |Added|Saved|Attached|Sample)""",
            RegexOption.IGNORE_CASE,
        )
    }
    LaunchedEffect(state.snackbar) {
        state.snackbar?.let { message ->
            val deleted = state.deletedFlight?.takeIf { resources.getString(R.string.flight_removed, it.flightNumber) == message }
            val shown = if (!message.startsWith("\u2713") && okRegex.containsMatchIn(message)) "\u2713 $message" else message
            val action = snackbar.showSnackbar(
                shown,
                actionLabel = undoLabel.takeIf { deleted != null },
                duration = if (deleted != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (action == SnackbarResult.ActionPerformed && deleted != null) viewModel.undoFlightDeletion(deleted)
            viewModel.consumeSnackbar(message)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    com.skyguard.flight.ui.MetroTitle(stringResource(TABS.first { it.tab == state.tab }.label))
                },
                actions = {
                    if (state.tab == AppTab.FLIGHTS) {
                        if (moduleOn(AppModule.GUEST)) AgentDashboard()
                        if (state.isRefreshing) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                    if (state.tab == AppTab.WALLET || (state.tab == AppTab.FLIGHTS && state.flights.isNotEmpty())) {
                        androidx.compose.material3.FilledTonalIconButton(
                            onClick = {
                                if (state.tab == AppTab.WALLET) {
                                    walletDocuments = false
                                    walletImportRequest = true
                                } else adding = true
                            },
                            shape = androidx.compose.foundation.shape.CircleShape,
                        ) { Icon(Icons.Default.Add, stringResource(R.string.add_short)) }
                    }
                    IconButton(onClick = { openSources = false; openData = false; viewModel.openSettings(true) }) { Icon(Icons.Outlined.Settings, stringResource(R.string.ui_settings)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            val baseDensity = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                    density = baseDensity.density,
                    fontScale = baseDensity.fontScale.coerceAtMost(1.15f),
                ),
            ) {
                // 2026 Floating Glass Capsule Dock (Material 3 Expressive + Liquid Glass)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    androidx.compose.material3.Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                        shadowElevation = 10.dp,
                        border = androidx.compose.foundation.BorderStroke(
                            0.75.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        NavigationBar(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent,
                            tonalElevation = 0.dp,
                            windowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
                        ) {
                            TABS.forEach { spec ->
                                NavigationBarItem(
                                    selected = state.tab == spec.tab,
                                    onClick = { viewModel.selectTab(spec.tab) },
                                    colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                    ),
                                    icon = { Icon(spec.icon, null) },
                                    label = {
                                        Text(
                                            stringResource(spec.label),
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        snackbarHost = { if (state.fids.airport == null) SnackbarHost(snackbar) },
    ) { padding ->
        when (state.tab) {
            AppTab.FLIGHTS -> FlightsTab(
                archive = state.tripArchiveFlights,
                flights = state.flights,
                isRefreshing = state.isRefreshing,
                lastRefresh = state.lastRefresh,
                onRefresh = { viewModel.refresh(force = true) },
                onOpen = { viewModel.selectFlight(it.id) },
                onDelete = { viewModel.deleteFlight(it.id) },
                onAdd = { adding = true },
                passes = state.boardingPasses,
                onPass = { id, segment -> viewModel.selectBoardingPass(id, segment) },
                onAirport = viewModel::openAirportFromFlight,
                airspace = state.airspace,
                missingBackups = missingBackups,
                onBackup = { openSources = false; openData = true; viewModel.openSettings(true) },
                onBackupLater = { BackupReminder.snooze(context) },
                oag = viewModel.oagConnections.takeIf { state.keys.oagConnectionsKey.isNotBlank() && moduleOn(AppModule.OAG) },
                onClearDemo = viewModel::clearDemoFlights,
                firstSteps = if (!Edition.play) null else {
                    { com.skyguard.flight.ui.FirstSteps(state.keys.rapidApi.isNotBlank(), { connecting = true }, viewModel::addDemoFlight) }
                },
                contentPadding = padding,
            )
            AppTab.STATS -> PersonalArchive(
                flights = state.tripArchiveFlights + state.flights.filterNot { it.isDemo },
                sync = viewModel::syncJournal,
                padding = padding,
                onOpenAirport = viewModel::openAirportByIata,
            )
            AppTab.AIRPORTS -> AirportsTab(
                airports = state.airports,
                isLoading = state.airportsLoading,
                subscribed = state.subscribedAirports,
                favorites = state.favoriteAirports,
                searchQuery = state.airportSearchQuery,
                onSearchQuery = viewModel::updateAirportSearch,
                onRefresh = viewModel::refreshAirports,
                onOpen = viewModel::openAirport,
                onOpenRegistryAirport = viewModel::openAirportByIata,
                onToggleSubscription = viewModel::toggleSubscription,
                onToggleFavorite = viewModel::toggleFavoriteAirport,
                contentPadding = padding,
            )
            AppTab.SCHEDULE -> ScheduleTab(
                onRouteBoard = viewModel::openRouteBoard,
                state = state.schedule,
                busyKeys = state.busyAdding,
                trackedIds = state.flights.map { it.legKey }.toSet(),
                trackedFlights = state.flights,
                onOpenTracked = { viewModel.selectFlight(it.id) },
                onManual = { showManualFlight = true },
                onBoards = { viewModel.selectTab(AppTab.AIRPORTS) },
                onSelectFrom = { viewModel.updateSchedule(from = it, accept = true) },
                onSelectTo = { viewModel.updateSchedule(to = it, accept = true) },
                onFrom = { viewModel.updateSchedule(from = it) },
                onTo = { viewModel.updateSchedule(to = it) },
                onFlightNumber = { viewModel.updateSchedule(flightNumber = it) },
                onOpenSources = { openSources = true; openData = false; viewModel.openSettings(true) },
                onMode = { viewModel.updateSchedule(mode = it) },
                onSwap = viewModel::swapSchedule,
                onDate = { viewModel.updateSchedule(date = it) },
                onSearch = viewModel::searchSchedule,
                onVariFlightMcp = if (moduleOn(AppModule.VARIFLIGHT) && state.keys.variFlightMcpDirect != null)
                    ({ viewModel.searchSchedule(true, true) }) else null,
                onVariFlight = if (moduleOn(AppModule.VARIFLIGHT) &&
                    (state.keys.variFlightAviationDirect != null || state.keys.variFlightProxy != null))
                    ({ viewModel.searchSchedule(true, false) }) else null,
                onTrackRoute = viewModel::trackFromSchedule,
                onTrackFlight = { viewModel.track(it) },
                contentPadding = padding,
            )

            AppTab.WALLET -> WalletTab(
                passes = state.boardingPasses,
                trackedFlights = state.flights,
                profileLoungeCodes = state.profileLoungeCodes,
                onSaveProfileLoungeCode = viewModel::saveProfileLoungeCode,
                onDeleteProfileLoungeCode = viewModel::deleteProfileLoungeCode,
                onAttachLoungeFromProfile = viewModel::attachLoungeFromProfile,
                onOpenAirport = viewModel::openAirportFromRegistry,
                loadWeather = viewModel::boardingPassWeather,
                isImporting = state.isImportingPass,
                canRevealInlineCode = state.selectedBoardingPassId == null &&
                    !state.showScanner && state.boardingImport == null && !state.showSettings &&
                    state.selectedAirportForDetails == null,
                busyKeys = state.busyAdding,
                onOpenScanner = { viewModel.openScanner(true) },
                onImportUri = viewModel::importBoardingPassFromUri,
                onOpenFullScreen = { pass, segment -> viewModel.selectBoardingPass(pass.id, segment) },
                onSetArchived = { pass, archived -> viewModel.setBoardingPassArchived(pass.id, archived) },
                onChooseFormat = { id, fmt -> viewModel.setBoardingPassFormat(id, fmt) },
                onDoubleTapFormat = { pass -> viewModel.cycleBoardingPassFormat(pass.id) },
                onTrackFlight = viewModel::trackFromBoardingPass,
                onOpenFlight = { viewModel.selectFlight(it.id) },
                onDelete = { pass -> viewModel.deleteBoardingPass(pass.id) },
                onAttachFastTrack = { id -> viewModel.openScannerForPass(id, ScanKind.FAST_TRACK) },
                onAttachLounge = { id -> viewModel.openScannerForPass(id, ScanKind.LOUNGE) },
                documents = walletDocuments,
                onDocumentsChange = { walletDocuments = it },
                openImportRequest = walletImportRequest,
                onImportOpened = { walletImportRequest = false },
                onImportBcbpText = viewModel::importBcbpText,
                onWalletRestored = viewModel::reloadWalletFromStorage,
                contentPadding = padding,
            )
        }
    }

    // ---------- Диалоги ----------

    if (state.showScanner) {
        BoardingPassScannerDialog(
            onScanned = viewModel::onBarcodeScanned,
            onImportUri = viewModel::importBoardingPassFromUri,
            onDismiss = { viewModel.openScanner(false) },
        )
    }

    state.selectedBoardingPass?.let { pass ->
        val family = remember(state.boardingPasses, state.flights, pass.id) {
            walletGroups(state.boardingPasses, state.flights, java.time.Instant.now())
                .firstOrNull { group -> group.any { it.ticket.id == pass.id } }.orEmpty()
        }
        FullScreenBoardingPassDialog(
            family = family,
            switchPass = { id, segment -> viewModel.selectBoardingPass(id, segment) },
            ticket = pass,
            trackedFlights = state.flights,
            initialSegmentIndex = state.selectedBoardingPassSegment,
            loadWeather = viewModel::boardingPassWeather,
            onOpenFlightDetails = { flight ->
                viewModel.selectBoardingPass(null)
                viewModel.selectFlight(flight.id)
            },
            onDoubleTapFormat = { viewModel.cycleBoardingPassFormat(pass.id) },
            onSelectFormat = { fmt -> viewModel.setBoardingPassFormat(pass.id, fmt) },
            onOpenAirport = viewModel::openAirportFromRegistry,
            onTrackFlight = viewModel::trackFromBoardingPass,
            onAttachFastTrack = { id -> viewModel.openScannerForPass(id, ScanKind.FAST_TRACK) },
            onAttachLounge = { id -> viewModel.openScannerForPass(id, ScanKind.LOUNGE) },
            profileLoungeCodes = state.profileLoungeCodes,
            onAttachLoungeFromProfile = viewModel::attachLoungeFromProfile,
            onDismiss = { viewModel.selectBoardingPass(null) },
        )
    }

    if (showAddBooking) {
        com.skyguard.flight.ui.AddBookingDialog(
            onDismiss = { showAddBooking = false },
            onSaved = { _, tracked ->
                showAddBooking = false
                if (tracked != null) {
                    viewModel.trackManualFlight(tracked)
                    viewModel.notifySnackbar(
                        tr("✓ Билет сохранён в Кошелёк, рейс %1\$s добавлен в «Рейсы»", "✓ Ticket saved to Wallet, flight %1\$s added to Flights").format(java.util.Locale.ROOT, tracked.flightNumber),
                    )
                } else {
                    walletDocuments = true
                    viewModel.selectTab(AppTab.WALLET)
                    viewModel.notifySnackbar(
                        tr(
                            "\u2713 Билет сохранён в Кошелёк. Рейс не добавлен — укажите номер, маршрут и дату.",
                            "\u2713 Ticket saved to Wallet. Flight not added — specify flight number, route and date.",
                        ),
                    )
                }
            },
        )
    }

    if (showManualFlight || source == AddSource.MANUAL) {
        ManualFlightDialog(
            initialNumber = state.schedule.flightNumber,
            initialDate = state.schedule.date,
            onDismiss = { showManualFlight = false; source = null },
            onSave = {
                showManualFlight = false
                source = null
                viewModel.trackManualFlight(it)
            },
        )
    }

    state.selectedFlight?.let { flight ->
        LaunchedEffect(flight.id, flight.inboundQuery()?.key) { viewModel.loadInboundAircraft(flight) }
        FlightDetailsDialog(
            monitoredFlights = state.flights,
            flight = flight,
            airspace = state.airspace,
            skyKeys = state.keys,
            onCheckAircraft = { viewModel.checkAssignedAircraft(flight.id) },
            onSetManualTracking = { hex, cs -> viewModel.setManualTracking(flight.id, hex, cs) },
            historyState = state.history[flight.id],
            isAircraftLoading = flight.id in state.aircraftDetailsLoading,
            yandexCopyright = state.yandexCopyright,
            archived = state.archivedSelection?.id == flight.id,
            onRepairRoute = { viewModel.repairFlightRoute(flight) },
            inboundAircraft = state.inboundAircraft,
            onLookupInbound = { viewModel.loadInboundAircraft(flight, requestNetwork = true) },
            onSetPassengerDeadlines = { airport, deadlines -> viewModel.setPassengerDeadlines(flight.id, airport, deadlines) },
            onDismiss = { viewModel.selectFlight(null) },
            onTogglePin = { viewModel.togglePin(flight.id) },
            onDelete = { viewModel.deleteFlight(flight.id) },
            onLoadHistory = { viewModel.loadHistory(flight) },
            onPastTrack = viewModel::archivedPath,
            onRefreshPhoto = { viewModel.loadPhoto(flight.id) },
            onOpenAirportInfo = viewModel::openAirportFromFlight,
            onBoostFlight = if (
                flight.isDemo || (
                    state.keys.rapidApi.isBlank() &&
                        state.keys.oagKey.isBlank() &&
                        state.keys.variFlightKey.isBlank() &&
                        state.keys.variFlightMcpKey.isBlank() && state.keys.skyLinkKey.isBlank() &&
                        !(state.keys.variFlightUseProxy && state.keys.variFlightProxy != null)
                    )
            ) null else viewModel::boostFlightData,
            passes = state.boardingPasses,
            onPass = { id, seg ->
                viewModel.selectFlight(null)
                viewModel.selectBoardingPass(id, seg)
            },
            onMapVisibilityChanged = { visible -> viewModel.setLiveMapFlight(if (visible) flight.id else null) },
            onClearDemo = viewModel::clearDemoFlights,
            isMapActive = state.archivedSelection == null && state.routeRepair == null &&
                state.selectedAirportForDetails == null && state.fids.airport == null &&
                !state.showSettings && !state.showScanner && !showManualFlight &&
                state.selectedBoardingPassId == null,
        )
    }

    state.routeRepair?.let { repair ->
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = viewModel::dismissFlightRouteRepair,
            shape = MaterialTheme.shapes.small,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.ui_repair_route), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                when {
                    repair.isLoading -> Text(stringResource(R.string.ui_checking_route), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    repair.candidates.isEmpty() -> Text(stringResource(R.string.ui_route_unconfirmed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(repair.candidates) { candidate ->
                            TextButton(
                                onClick = { viewModel.confirmFlightRoute(candidate) },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    "${candidate.departure.airportKey()} → ${candidate.arrival.airportKey()} · ${currentContext.dateText(candidate.date)}",
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.size(8.dp))
            }
        }
    }

    state.selectedAirportForDetails?.let { ap ->
        LaunchedEffect(ap.iata) { viewModel.loadAirportPersonal(ap.iata) }
        com.skyguard.flight.ui.AirportDetailsDialog(
            airport = ap,
            insightKeys = state.keys,
            personal = state.airportPersonal[ap.iata] ?: AirportPersonal(),
            isFavorite = ap.iata in state.favoriteAirports,
            onToggleFavorite = { viewModel.toggleFavoriteAirport(ap.iata) },
            onToggleLink = { viewModel.toggleAirportLink(ap.iata, it) },
            onSaveNote = { viewModel.saveAirportNote(ap.iata, it) },
            onOpenFids = viewModel::openFidsFromDetails,
            onSearchFromAirport = { code ->
                viewModel.closeAirportDetails()
                viewModel.updateSchedule(from = code, accept = true, mode = ScheduleSearchMode.ROUTE)
                viewModel.selectTab(AppTab.SCHEDULE)
            },
            onDismiss = viewModel::closeAirportDetails,
        )
    }

    if (state.fids.airport != null) {
        FidsDialog(
            state = state.fids,
            snackbar = snackbar,
            tracked = state.flights,
            loadPilot = viewModel::pilotBoard,
            loadVariFlightLive = if (moduleOn(AppModule.VARIFLIGHT) && state.keys.variFlightMcpDirect != null)
                viewModel::variFlightLiveBoard else null,
            busyKeys = state.busyAdding,
            onDirection = viewModel::selectAirportBoardDirection,
            onDate = viewModel::changeAirportBoardDate,
            onRetry = viewModel::loadAirportBoard,
            onTrack = viewModel::trackFromFids,
            onOpenTracked = { flight ->
                viewModel.openAirport(null)
                viewModel.selectFlight(flight.id)
            },
            onDismiss = { viewModel.openAirport(null) },
        )
    }

    state.archive?.let { flights ->
        AlertDialog(
            onDismissRequest = viewModel::closeArchive,
            title = { SkyGuardBrandMark(screenTitle = stringResource(R.string.flight_archive)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 510.dp)) {
                    if (flights.isEmpty()) {
                        item { Text(stringResource(R.string.flight_archive_empty)) }
                    } else {
                        item { ArchiveSummary(flights) }
                        items(flights) { flight -> FlightCard(flight.copy(live = null)) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::closeArchive, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.close_dialog)) }
            },
        )
    }

    state.boardingImport?.let { preview ->
        AlertDialog(
            onDismissRequest = viewModel::dismissBoardingImport,
            title = { Text(stringResource(R.string.ui_select_codes)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    if (preview.pkPass != null) {
                        item { Text(stringResource(R.string.wallet_pkpass_unverified)) }
                    }
                    if (preview.unscannedPages > 0) {
                        item { Text(stringResource(R.string.text_unchecked_pages, preview.unscannedPages)) }
                    }
                    items(preview.labels.indices.toList()) { index ->
                        Row(
                            Modifier.fillMaxWidth().clickable { viewModel.toggleImportedCode(index) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = index in preview.selected, onCheckedChange = null)
                            Text(preview.labels[index], modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmBoardingImport, enabled = preview.selected.isNotEmpty(), shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_save)) }
            },
            dismissButton = { TextButton(onClick = viewModel::dismissBoardingImport, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }

    if (state.showSettings) {
        com.skyguard.flight.ui.SettingsHub(
            startAtSources = openSources,
            startAtData = openData,
            viewModel = viewModel,
            keys = state.keys,
            backupPreview = state.backupPreview,
            onSave = { viewModel.saveKeys(it) },
            onDismiss = {
                viewModel.dismissBackupImport()
                viewModel.openSettings(show = false)
            },
        )
    }
}
