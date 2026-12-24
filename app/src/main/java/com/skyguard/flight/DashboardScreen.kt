package com.skyguard.flight

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Domain
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skyguard.flight.ui.AirportsTab
import com.skyguard.flight.ui.ApiSourceSettings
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
import com.skyguard.flight.ui.theme.SkyTheme

private data class TabSpec(val tab: AppTab, val label: Int, val icon: ImageVector)

private val TABS = listOf(
    TabSpec(AppTab.FLIGHTS, R.string.tab_flights, Icons.Outlined.Flight),
    TabSpec(AppTab.SCHEDULE, R.string.tab_schedule, Icons.Outlined.CalendarMonth),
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
    if (adding) AddFlightSheet({ adding = false }) { choice ->
        adding = false
        when (choice) {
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
    var showManualFlight by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.ui_undo)
    val currentContext = androidx.compose.ui.platform.LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current

    LaunchedEffect(state.snackbar) {
        state.snackbar?.let { message ->
            val deleted = state.deletedFlight?.takeIf { resources.getString(R.string.flight_removed, it.flightNumber) == message }
            val action = snackbar.showSnackbar(
                message,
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
                        AgentDashboard()
                        if (state.isRefreshing) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                    IconButton(onClick = { openSources = false; viewModel.openSettings(true) }) { Icon(Icons.Outlined.Settings, stringResource(R.string.ui_settings)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                TABS.forEach { spec ->
                    NavigationBarItem(
                        selected = state.tab == spec.tab,
                        onClick = { viewModel.selectTab(spec.tab) },
                        colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                            indicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                        ),
                        icon = {
                            if (spec.tab == AppTab.WALLET) {
                                val active = state.tab == spec.tab
                                val accent = if (active) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                                androidx.compose.material3.Surface(
                                    color = accent.copy(alpha = 0.16f),
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                                ) {
                                    androidx.compose.foundation.layout.Box(
                                        Modifier
                                            .size(56.dp, 36.dp)
                                            .drawBehind {
                                                drawRect(
                                                    color = accent,
                                                    size = androidx.compose.ui.geometry.Size(size.width, 2.5.dp.toPx()),
                                                )
                                            },
                                        contentAlignment = androidx.compose.ui.Alignment.Center,
                                    ) {
                                        Icon(spec.icon, null, Modifier.size(24.dp), tint = accent)
                                    }
                                }
                            } else Icon(spec.icon, null)
                        },
                        label = {
                            if (spec.tab == AppTab.WALLET) Text(stringResource(spec.label),
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                color = if (state.tab == spec.tab) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
                            else Text(stringResource(spec.label),maxLines = 1,softWrap = false,
                                style = MaterialTheme.typography.labelSmall,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        },
                    )
                }
            }
        },
        floatingActionButton = {
            if (state.tab == AppTab.FLIGHTS && state.flights.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
                    onClick = { adding = true },
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text(stringResource(R.string.add_short)) },
                )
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
                airports = state.airports,
                contentPadding = padding,
            )
            AppTab.STATS -> PersonalArchive(
                flights = state.tripArchiveFlights + state.flights,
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
                onOpenSources = { openSources = true; viewModel.openSettings(true) },
                onMode = { viewModel.updateSchedule(mode = it) },
                onSwap = viewModel::swapSchedule,
                onDate = { viewModel.updateSchedule(date = it) },
                onSearch = viewModel::searchSchedule,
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
            flight = flight,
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
            onBoostFlight = viewModel::boostFlightData,
            passes = state.boardingPasses,
            onPass = { id, seg ->
                viewModel.selectFlight(null)
                viewModel.selectBoardingPass(id, seg)
            },
            onMapVisibilityChanged = { visible -> viewModel.setLiveMapFlight(if (visible) flight.id else null) },
            isMapActive = state.archivedSelection == null && state.routeRepair == null &&
                state.selectedAirportForDetails == null && state.fids.airport == null &&
                !state.showSettings && !state.showScanner && !showManualFlight &&
                state.selectedBoardingPassId == null,
        )
    }

    state.routeRepair?.let { repair ->
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = viewModel::dismissFlightRouteRepair,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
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
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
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
        SettingsDialog(
            startAtSources = openSources,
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
@Composable
private fun SettingsDialog(
    startAtSources: Boolean,
    viewModel: FlightDashboardViewModel,
    keys: ApiKeys,
    backupPreview: String?,
    onSave: (ApiKeys) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val locales = context.getSystemService(android.app.LocaleManager::class.java)
    val appLanguage = locales?.applicationLocales?.toLanguageTags()?.substringBefore(',')?.substringBefore('-').orEmpty()
    var appTheme by remember { mutableStateOf(AppTheme.current(context)) }
    var section by rememberSaveable { mutableStateOf(if (startAtSources) 1 else 0) }
    var draftKeys by remember(keys) { mutableStateOf(keys) }
    var notifyAirports by rememberSaveable { mutableStateOf(viewModel.getNotifyAirports()) }
    var liveMetricStyle by rememberSaveable { mutableStateOf(viewModel.getLiveMetricStyle()) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(viewModel::exportBackup)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::prepareBackupImport)
    }

    if (backupPreview != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissBackupImport,
            title = { Text(stringResource(R.string.ui_restore_data)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(backupPreview)
                    Text(tr("Копия включает личные данные, посадочные и коды залов. JSON без шифрования.", "The backup includes personal data, boarding passes and lounge codes. The JSON is not encrypted."))
                    Text(stringResource(R.string.ui_restore_notice))
                    OutlinedButton(onClick = { exportLauncher.launch("SkyObs_Backup_${today()}.json") }, shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)) {
                        Text(stringResource(R.string.ui_backup_current))
                    }
                }
            },
            confirmButton = { TextButton(onClick = viewModel::confirmBackupImport, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_restore)) } },
            dismissButton = { TextButton(onClick = viewModel::dismissBackupImport, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_cancel)) } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) { SkyGuardBrandMark(screenTitle = stringResource(R.string.ui_settings_backup)) }
            TextButton(onClick=onDismiss, shape = MaterialTheme.shapes.small) { Text("×",fontSize=24.sp) }
        } },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SettingsSections(section) { section = it }
                if (section == 1) {
                    ApiSourceSettings(
                        saved = keys,
                        draft = draftKeys,
                        onChange = { draftKeys = it },
                        onCheckOpenSky = viewModel::checkOpenSkyProxy,
                        onCheckVariFlight = viewModel::checkVariFlightProxy,
                    )
                }
                if (section == 0) {
                    com.skyguard.flight.ui.DocsProfileSection()
                    Text(stringResource(R.string.language), fontWeight = FontWeight.SemiBold)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf("" to R.string.language_system, "ru" to R.string.language_russian,
                            "en" to R.string.language_english).forEach { (tag, label) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (tag != appLanguage) locales?.applicationLocales = android.os.LocaleList.forLanguageTags(tag)
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.RadioButton(selected = tag == appLanguage, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(label))
                            }
                        }
                    }
                    Text(stringResource(R.string.theme), fontWeight = FontWeight.SemiBold)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf(AppTheme.SYSTEM to R.string.theme_system, AppTheme.LIGHT to R.string.theme_light,
                            AppTheme.DARK to R.string.theme_dark).forEach { (theme, label) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (theme != appTheme) {
                                        appTheme = theme
                                        viewModel.selectTheme(theme)
                                    }
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                androidx.compose.material3.RadioButton(selected = theme == appTheme, onClick = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(label))
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().clickable {
                            notifyAirports = !notifyAirports
                            viewModel.setNotifyAirports(notifyAirports)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = notifyAirports,
                            onCheckedChange = {
                                notifyAirports = it
                                viewModel.setNotifyAirports(it)
                            },
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.ui_russian_alerts), fontSize = 13.sp)
                    }
                    if (android.os.Build.VERSION.SDK_INT >= 37) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    liveMetricStyle = !liveMetricStyle
                                    viewModel.setLiveMetricStyle(liveMetricStyle)
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = liveMetricStyle,
                                    onCheckedChange = {
                                        liveMetricStyle = it
                                        viewModel.setLiveMetricStyle(it)
                                    },
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.live_metric_style_setting), fontSize = 13.sp)
                            }
                            Text(
                                stringResource(R.string.live_metric_style_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 48.dp),
                            )
                        }
                    }

                }
                if (section == 3) {
                    val vfUsage = remember(keys) { viewModel.variFlightUsage() }
                    if (vfUsage.first > 0) {
                        androidx.compose.material3.Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
                            color = SkyTheme.colors.infoBg,
                            border = androidx.compose.foundation.BorderStroke(1.dp, SkyTheme.colors.infoLine),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(R.string.variflight_calls_badge, vfUsage.first, vfUsage.second),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                fontSize = 12.sp,
                                color = SkyTheme.colors.onInfoBg,
                            )
                        }
                    }
                    TesterKeysTabPanel(
                        currentKeys = draftKeys,
                        onApplyImportedKeys = { updated ->
                            draftKeys = updated
                            viewModel.saveKeys(updated, close = false)
                        },
                    )
                }
                if (section == 2) {
                    val loungeCodes = remember { viewModel.getProfileLoungeCodes() }
                    var journalRows by remember { mutableStateOf(loadStoredJournal(context)) }
                    var journalStatus by remember { mutableStateOf("") }
                    androidx.compose.material3.Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.data_hub_json_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                stringResource(R.string.data_hub_json_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { exportLauncher.launch("SkyObs_Backup_${today()}.json") },
                                    modifier = Modifier.weight(1f),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text(stringResource(R.string.ui_export_backup))
                                }
                                OutlinedButton(
                                    onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                                    modifier = Modifier.weight(1f),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text(stringResource(R.string.ui_import_backup))
                                }
                            }
                            Text(
                                stringResource(R.string.backup_private_data_notice),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    WalletBackupPanel(loungeCodes)
                    androidx.compose.material3.Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.data_hub_journal_title), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                stringResource(R.string.data_hub_journal_desc, journalRows.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                JournalBackupPanel(
                                    rows = journalRows,
                                    blocked = false,
                                    report = { journalStatus = it },
                                    restore = { restored ->
                                        saveStoredJournal(context, restored)
                                        journalRows = restored.sortedByDescending { it.day }
                                        journalStatus = context.getString(R.string.data_hub_journal_restored, restored.size)
                                    },
                                )
                            }
                            if (journalStatus.isNotBlank()) {
                                Text(journalStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    ApiKeysBackupPanel(draftKeys)
                }
                if (section == 1) {
                    Text(stringResource(R.string.ui_request_stats), fontWeight = FontWeight.SemiBold)
                    val currentStats by androidx.compose.runtime.produceState(viewModel.requestStatistics(), viewModel) {
                        while (true) {
                            kotlinx.coroutines.delay(3_000L)
                            value = viewModel.requestStatistics()
                        }
                    }
                    Text(currentStats, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(R.string.text_version, BuildConfigInfo.versionName), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(draftKeys) }, shape = MaterialTheme.shapes.small) { Text(tr("Применить и закрыть", "Apply and close")) } },
        dismissButton = { if (section==1) TextButton(onClick = { viewModel.saveKeys(draftKeys, false) }, shape = MaterialTheme.shapes.small) { Text(tr("Применить", "Apply")) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSections(selected: Int, select: (Int) -> Unit) {
    val sections = listOf(R.string.sg_general, R.string.sg_sources, R.string.sg_data, R.string.sg_tester_keys)
    androidx.compose.material3.PrimaryTabRow(selectedTabIndex = selected) {
        sections.forEachIndexed { index, label ->
            androidx.compose.material3.Tab(
                selected = selected == index,
                onClick = { select(index) },
                text = { Text(stringResource(label)) },
            )
        }
    }
}
