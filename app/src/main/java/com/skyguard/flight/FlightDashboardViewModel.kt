package com.skyguard.flight

import kotlinx.coroutines.async

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab { FLIGHTS, WALLET, AIRPORTS, SCHEDULE, STATS }
enum class ScheduleSearchMode { ROUTE, FLIGHT_NUMBER }
enum class ScanKind { BOARDING_PASS, FAST_TRACK, LOUNGE }

data class ScheduleState(
    val mode: ScheduleSearchMode = ScheduleSearchMode.ROUTE,
    val from: String = "",
    val to: String = "",
    val flightNumber: String = "",
    val date: String = today(),
    val isLoading: Boolean = false,
    val searched: Boolean = false,
    val results: List<YandexSegmentDto> = emptyList(),
    val error: String? = null,
    val showSourceSettings: Boolean = false,
    val flightSearch: SearchOutcome? = null,
    val yandexCopyright: YandexCopyright? = null,
    val confirmedFrom: String? = null,
    val confirmedTo: String? = null,
) {
    fun selectedOrigin() = confirmedFrom?.takeIf { it == from }?.let { AviationRegistry.findAirport(it) }
    fun selectedDestination() = confirmedTo?.takeIf { it == to }?.let { AviationRegistry.findAirport(it) }
    fun editRoute(origin: String?, destination: String?, accept: Boolean = false) = copy(
        from = origin ?: from, to = destination ?: to,
        confirmedFrom = if (origin == null) confirmedFrom else origin.takeIf { accept },
        confirmedTo = if (destination == null) confirmedTo else destination.takeIf { accept },
    )
    fun reversedRoute() = copy(from = to, to = from, confirmedFrom = confirmedTo, confirmedTo = confirmedFrom)
}

data class FidsDirectionState(
    val rows: List<AdbFidsItemDto> = emptyList(),
    val nextOffset: Int? = 0,
    val total: Int? = null,
    val receivedAt: Long? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
    val yandexCopyright: YandexCopyright? = null,
    val sourceLabel: String? = null,
    val fallbackNote: String? = null,
)

data class FidsState(
    val airport: AirportMonitorState? = null,
    val date: String = today(),
    val isDeparture: Boolean = true,
    val departures: FidsDirectionState = FidsDirectionState(),
    val arrivals: FidsDirectionState = FidsDirectionState(),
    val routeFilter: String = "",
    val addedKeys: Set<String> = emptySet(),
) {
    val selected: FidsDirectionState get() = if (isDeparture) departures else arrivals

    fun withSelected(direction: FidsDirectionState): FidsState =
        if (isDeparture) copy(departures = direction) else copy(arrivals = direction)
}

data class HistoryState(val isLoading: Boolean = false, val error: String? = null)

data class RouteRepairState(
    val flightId: String,
    val isLoading: Boolean = true,
    val candidates: List<TrackedFlight> = emptyList(),
)

data class BoardingImportPreview(
    val codes: List<DecodedBarcode>,
    val labels: List<String>,
    val selected: Set<Int>,
    val kind: ScanKind,
    val passId: String?,
    val unscannedPages: Int,
    val pkPass: BoardingPass? = null,
    val extractedDetails: ExtractedPassDetails? = null,
)

data class DashboardUiState(
    val tab: AppTab = AppTab.FLIGHTS,
    val flights: List<TrackedFlight> = emptyList(),
    val isRefreshing: Boolean = false,
    val lastRefresh: Long? = null,
    val airports: List<AirportMonitorState> = emptyList(),
    val airportsLoading: Boolean = false,
    /** Статусы Росавиации по кодам российских аэропортов из рейсов; null в значении — данных нет. */
    val airspace: Map<String, AirspaceStatus?> = emptyMap(),
    val subscribedAirports: Set<String> = emptySet(),
    val favoriteAirports: Set<String> = emptySet(),
    val airportSearchQuery: String = "",
    val selectedFlightId: String? = null,
    val aircraftDetailsLoading: Set<String> = emptySet(),
    val archivedSelection: TrackedFlight? = null,
    val routeRepair: RouteRepairState? = null,
    val archive: List<TrackedFlight>? = null,
    val history: Map<String, HistoryState> = emptyMap(),
    val inboundAircraft: InboundAircraftUi? = null,
    val fids: FidsState = FidsState(),
    val yandexCopyright: YandexCopyright? = null,
    val schedule: ScheduleState = ScheduleState(),
    val showSettings: Boolean = false,
    val keys: ApiKeys = ApiKeys(rapidApi = "", yandex = ""),
    val busyAdding: Set<String> = emptySet(),
    val boardingPasses: List<BoardingPass> = emptyList(),
    val profileLoungeCodes: List<ProfileLoungeCode> = emptyList(),
    val selectedBoardingPassId: String? = null,
    val selectedBoardingPassSegment: Int = 0,
    val tripArchiveFlights: List<TrackedFlight> = emptyList(),
    val showScanner: Boolean = false,
    val isImportingPass: Boolean = false,
    val scanTargetKind: ScanKind = ScanKind.BOARDING_PASS,
    val scanTargetPassId: String? = null,
    val selectedAirportForDetails: AirportMonitorState? = null,
    val airportPersonal: Map<String, AirportPersonal> = emptyMap(),
    val snackbar: String? = null,
    val deletedFlight: TrackedFlight? = null,
    val backupPreview: String? = null,
    val boardingImport: BoardingImportPreview? = null,
) {
    val selectedFlight: TrackedFlight?
        get() = flights.firstOrNull { it.id == selectedFlightId }
            ?: archivedSelection?.takeIf { it.id == selectedFlightId }
    val selectedBoardingPass: BoardingPass? get() = boardingPasses.firstOrNull { it.id == selectedBoardingPassId }
}

class FlightDashboardViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application
    private val repo = SkyGuardRepository(application)
    private var pendingBackup: String? = null
    private var backupJob: Job? = null

    private val _ui = MutableStateFlow(DashboardUiState())
    private fun readInitialData(): DashboardUiState =

        DashboardUiState(
            flights = sort(repo.getSavedFlights()), boardingPasses = repo.getSavedBoardingPasses(),
            profileLoungeCodes = repo.getProfileLoungeCodes(), subscribedAirports = repo.getSubscribedAirports(),
            favoriteAirports = repo.getFavoriteAirports()
        )
    val uiState: StateFlow<DashboardUiState> = _ui.asStateFlow()

    private val aircraftJobs = mutableMapOf<String, Job>()
    private val photoJobs = mutableMapOf<String, Job>()
    private var routeRepairJob: Job? = null
    private var radarJob: Job? = null
    private var monitorJob: Job? = null
    private var foreground = false
    private var liveMapFlightId: String? = null
    private var scheduleJob: Job? = null

    private var airportBoardJob: Job? = null

    init {
        viewModelScope.launch {
            val archive = withContext(Dispatchers.IO) { repo.getArchivedFlights() }
            _ui.update { it.copy(tripArchiveFlights = archive) }
        }
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) { readInitialData() }
            _ui.update { state -> state.copy(
                flights = state.flights.ifEmpty { data.flights },
                boardingPasses = state.boardingPasses.ifEmpty { data.boardingPasses },
                profileLoungeCodes = data.profileLoungeCodes, subscribedAirports = data.subscribedAirports,
                favoriteAirports = data.favoriteAirports) }
            val initialKeys = withContext(Dispatchers.IO) { repo.storedKeys }
            _ui.update { it.copy(keys = initialKeys) }
            _ui.value.flights.firstOrNull { it.isExpiredDemo(System.currentTimeMillis()) }?.let { old ->
                val rest = repo.deleteFlight(old.id)
                _ui.update { it.copy(flights = sort(rest)) }
            }
            repo.loadCachedAirportRegistry()
            refresh(force = false)
            refreshAirports()
            val count = repo.refreshAirportRegistry()
            if (count > 0) {
                _ui.update { it.copy(airports = it.airports.toList()) }
                refreshAirports()
                // Первичный запрос мог обогатить рейсы до загрузки полного справочника.
                while (isActive && _ui.value.isRefreshing) delay(150)
                if (isActive) refresh(force = false)
            }
        }
        startRadarLoop()
        viewModelScope.launch {
            _ui.map { state -> airspaceCodes(state.flights) }.distinctUntilChanged().collect { refreshAirspace() }
        }
        viewModelScope.launch {
            _ui.map { state -> state.flights.map { SkyGuardNotifications.aircraftAssignment(it) } }
                .distinctUntilChanged().collect { repo.notifyKnownAircraft() }
        }
        viewModelScope.launch {
            _ui.map { state ->
                state.flights.filterNot { it.hasLandedAtDestination() }
                    .map { Triple(it.id, it.aircraftReg, it.aircraftModeS) }
            }.distinctUntilChanged().collect { identities ->
                val activeIds = identities.mapTo(mutableSetOf()) { it.first }
                aircraftJobs.filterKeys { it.substringBefore('|') !in activeIds }.values.forEach { it.cancel() }
                identities.forEach { (id, _, _) -> loadAircraftDetails(id) }
            }
        }
    }

    internal fun loadPhoto(id: String, refresh: Boolean = true) {
        val flight = _ui.value.flights.firstOrNull { it.id == id } ?: return
        if (flight.aircraftReg.isNullOrBlank() || flight.hasLandedAtDestination()) return
        val key = listOf(id, flight.aircraftReg, flight.aircraftModeS).joinToString("|")
        if (photoJobs[key]?.isActive == true) return
        photoJobs[key] = viewModelScope.launch {
            try {
                val updates = repo.loadPhoto(flight, refresh)
                val result = updates.firstOrNull { it.id == id } ?: return@launch
                _ui.update { state -> state.copy(flights = state.flights.map { current ->
                    if (current.id == id && current.aircraftReg == result.aircraftReg && current.aircraftModeS == result.aircraftModeS)
                        current.copy(aircraftPicture = result.aircraftPicture, photoIssue = result.photoIssue)
                    else current
                }) }
            } finally { photoJobs.remove(key) }
        }
    }

    private fun loadAircraftDetails(id: String) {
        loadPhoto(id, false)
        val flight = _ui.value.flights.firstOrNull { it.id == id } ?: return
        val prefix = "$id|"
        val taskKey = prefix + SkyGuardRepository.normalizeRegKey(flight.aircraftReg.orEmpty()) +
            "|" + flight.aircraftModeS.orEmpty().lowercase()
        if (aircraftJobs[taskKey]?.isActive == true) return
        aircraftJobs.filterKeys { it.startsWith(prefix) && it != taskKey }.values.forEach { it.cancel() }
        if (!SkyGuardRepository.needsAircraftDetails(flight) || (flight.ageLabel != null && (flight.aircraftAgeSource != null || flight.aircraftDetails?.sourceUrl == null))) return
        aircraftJobs[taskKey] = viewModelScope.launch {
            _ui.update { it.copy(aircraftDetailsLoading = it.aircraftDetailsLoading + id) }
            try {
                val flights = repo.enrichAircraftDetails(id) { updated ->
                    _ui.update { it.copy(flights = sort(updated)) }
                }
                _ui.update { it.copy(flights = sort(flights)) }
            } finally {
                aircraftJobs.remove(taskKey)
                val stillLoading = aircraftJobs.any { (key, job) -> key.startsWith(prefix) && job.isActive }
                if (!stillLoading) _ui.update { it.copy(aircraftDetailsLoading = it.aircraftDetailsLoading - id) }
            }
        }
    }

    // ---------- Навигация ----------

    fun selectTab(tab: AppTab) {
        _ui.update { it.copy(tab = tab) }
        refreshVisibleAirports()
    }
    fun openSearch() {
        updateSchedule(mode = ScheduleSearchMode.FLIGHT_NUMBER)
        selectTab(AppTab.SCHEDULE)
    }

    fun selectFlight(id: String?) {
        routeRepairJob?.cancel()
        _ui.update { it.copy(selectedFlightId = id, archivedSelection = null, routeRepair = null) }
        if (id != null) loadAircraftDetails(id)
    }

    fun openFlightFromNotification(id: String) = openSavedFlight(id)

    private fun openSavedFlight(id: String) {
        viewModelScope.launch {
            val (current, archived) = withContext(Dispatchers.IO) {
                val flights = repo.getSavedFlights()
                flights to if (flights.any { it.id == id }) null else repo.getArchivedFlights().firstOrNull { it.id == id }
            }
            val found = current.any { it.id == id } || archived != null
            _ui.update {
                it.copy(
                    flights = sort(current),
                    tab = AppTab.FLIGHTS,
                    selectedFlightId = id.takeIf { found },
                    archivedSelection = archived?.copy(live = null),
                    showSettings = false,
                    selectedAirportForDetails = null,
                    fids = FidsState(),
                    archive = null,
                    selectedBoardingPassId = null,
                    showScanner = false,
                    routeRepair = null,
                    snackbar = if (found) it.snackbar else app.getString(R.string.unknown_saved_flight),
                )
            }
            if (found && archived == null) loadAircraftDetails(id)
        }
    }

    fun repairFlightRoute(flight: TrackedFlight) {
        if (flight.hasCompleteLeg || _ui.value.routeRepair?.isLoading == true) return
        _ui.update { it.copy(routeRepair = RouteRepairState(flight.id)) }
        routeRepairJob = viewModelScope.launch {
            val matches = repo.routeRecoveryCandidates(flight)
            if (_ui.value.routeRepair?.flightId != flight.id) return@launch
            if (matches.size == 1) {
                confirmFlightRoute(matches.single())
            } else {
                _ui.update { it.copy(routeRepair = RouteRepairState(flight.id, false, matches)) }
            }
        }
    }

    fun dismissFlightRouteRepair() {
        routeRepairJob?.cancel()
        _ui.update { it.copy(routeRepair = null) }
    }

    fun confirmFlightRoute(candidate: TrackedFlight) {
        val repair = _ui.value.routeRepair ?: return
        _ui.update { it.copy(routeRepair = null) }
        viewModelScope.launch {
            val flights = repo.restoreFlightLeg(repair.flightId, candidate)
            val repaired = flights.firstOrNull { it.id == repair.flightId }?.hasCompleteLeg == true
            _ui.update {
                it.copy(flights = sort(flights), snackbar = if (repaired) app.getString(R.string.route_restored) else app.getString(R.string.flight_changed))
            }
        }
    }

    internal suspend fun lookupImport(row: TrackedFlight): List<TrackedFlight> {
        val route = (row.departure.airportKey() ?: return emptyList()) to (row.arrival.airportKey() ?: return emptyList())
        return repo.searchFlight(row.flightNumber, row.date ?: return emptyList(), enrich = false, knownRoute = route)
            .flights.filter { row.importMatches(it) }
    }

    internal suspend fun archivedForImport() = withContext(Dispatchers.IO) { repo.getArchivedFlights() }

    internal suspend fun syncJournal(before: List<JournalLeg>, after: List<JournalLeg>, undo: List<JournalLeg>?) {
        val flights = repo.syncJournal(before, after, undo)
        _ui.update { it.copy(flights = sort(flights)) }
    }

    internal suspend fun saveImport(rows: List<TrackedFlight>) {
        val (flights, archive) = repo.importTrackedFlights(rows)
        _ui.update { it.copy(flights = sort(flights), tripArchiveFlights = archive, tab = AppTab.FLIGHTS) }
    }

    fun openFlightPassFromNotification(flightId: String, passId: String, segment: Int) {
        viewModelScope.launch {
            val records = withContext(Dispatchers.IO) {
                val flights = repo.getSavedFlights()
                val passes = repo.getSavedBoardingPasses()
                val flight = flights.firstOrNull { it.id == flightId }
                val permitted = flight?.liveWindow(System.currentTimeMillis())?.offerPass == true &&
                    flight.livePassShortcut(passes) == FlightPassShortcut(passId, segment)
                Triple(flights, passes, permitted)
            }
            _ui.update {
                if (!records.third) it.copy(snackbar = app.getString(R.string.live_pass_unavailable))
                else it.copy(tab = AppTab.WALLET, flights = sort(records.first), boardingPasses = records.second,
                    selectedBoardingPassId = passId, selectedBoardingPassSegment = segment,
                    selectedFlightId = null, archivedSelection = null, 
                    showSettings = false, selectedAirportForDetails = null,
                    fids = FidsState(), archive = null, showScanner = false, routeRepair = null)
            }
        }
    }

    fun openArchive() = viewModelScope.launch {
        val archive = withContext(Dispatchers.IO) {
            repo.getArchivedFlights().sortedWith(archiveChronology)
        }
        _ui.update { it.copy(archive = archive) }
    }

    fun closeArchive() = _ui.update { it.copy(archive = null) }
    fun openSettings(show: Boolean) {
        if (!show) {
            _ui.update { it.copy(showSettings = false) }
            return
        }
        viewModelScope.launch {
            val current = withContext(Dispatchers.IO) { repo.storedKeys }
            _ui.update { it.copy(showSettings = true, keys = current) }
        }
    }
    fun consumeSnackbar(message: String) = _ui.update {
        if (it.snackbar != message) it else it.copy(snackbar = null, deletedFlight = null)
    }

    fun undoFlightDeletion(flight: TrackedFlight) = viewModelScope.launch {
        val restore = if (_ui.value.flights.any { it.isPinnedForWidget }) flight.copy(isPinnedForWidget = false) else flight
        val flights = repo.addFlight(restore)
        _ui.update { it.copy(flights = sort(flights), deletedFlight = null, snackbar = app.getString(R.string.flight_restored)) }
    }

    // ---------- Отслеживаемые рейсы ----------

    fun refresh(force: Boolean = true) {
        if (_ui.value.isRefreshing) return
        viewModelScope.launch {
            _ui.update { it.copy(isRefreshing = true) }
            try {
                val (flights, changes) = repo.refreshTracked(force)
                // Only fire system heads-up notifications when the app is in background; in foreground show in-app snackbar.
                if (!foreground) SkyGuardNotifications.notifyFlightChanges(app, changes)
                val before = _ui.value
                val activeIds = flights.mapTo(mutableSetOf(), TrackedFlight::id)
                val removedIds = before.flights.map(TrackedFlight::id).filter { it !in activeIds }.toSet()
                val archives = if (removedIds.isNotEmpty()) {
                    withContext(Dispatchers.IO) { repo.getArchivedFlights() }
                } else null
                _ui.update {
                    val selectedArchive = it.selectedFlightId?.takeIf { id -> id in removedIds }
                        ?.let { id -> archives?.firstOrNull { flight -> flight.id == id } }
                    it.copy(
                        flights = sort(flights),
                        archivedSelection = selectedArchive?.copy(live = null) ?: it.archivedSelection,
                        archive = archives?.takeIf { _ -> it.archive != null }
                            ?.sortedWith(archiveChronology)
                            ?: it.archive,
                        tripArchiveFlights = archives ?: it.tripArchiveFlights,
                        isRefreshing = false,
                        lastRefresh = flights.maxOfOrNull { f -> maxOf(f.statusUpdatedAt ?: 0, f.scheduleUpdatedAt ?: 0) }
                            ?.takeIf { time -> time > 0 } ?: it.lastRefresh,
                        snackbar = when {
                            force && repo.refreshNotice != null -> repo.refreshNotice
                            changes.isNotEmpty() -> changes.joinToString("\n") { c -> c.title }
                            force && flights.isNotEmpty() && flights.none { f ->
                                val before = it.flights.firstOrNull { old -> old.id == f.id }
                                f.statusUpdatedAt != before?.statusUpdatedAt || f.scheduleUpdatedAt != before?.scheduleUpdatedAt
                            } -> app.getString(R.string.no_new_data)
                            else -> it.snackbar
                        },
                    )
                }
                viewModelScope.launch { repo.fillUnknownCodes(flights) }
            } finally {
                _ui.update { if (it.isRefreshing) it.copy(isRefreshing = false) else it }
            }
        }
    }

    fun setForeground(visible: Boolean) {
        foreground = visible
        monitorJob?.cancel()
        if (visible) {
            monitorJob = viewModelScope.launch {
                FlightLiveNotifications.sync(app, repo)
                while (isActive && foreground) {
                    val online = app.hasFlightInternet()
                    val powerSave = runCatching {
                        app.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
                    }.getOrDefault(false)
                    if (online) {
                        val tab = _ui.value.tab
                        if (tab == AppTab.AIRPORTS) refreshVisibleAirports()
                        if (tab == AppTab.FLIGHTS || tab == AppTab.AIRPORTS) launch { refreshAirspace() }
                    }
                    val baseDelay = if (_ui.value.flights.any { it.transitionWindow(System.currentTimeMillis()) }) 30_000L else 60_000L
                    delay(if (powerSave) baseDelay * 2 else baseDelay)
                    FlightLiveNotifications.sync(app, repo)
                    if (app.hasFlightInternet() && _ui.value.flights.any { !it.isDemo }) {
                        refresh(force = false)
                    }
                }
            }
        }
        startRadarLoop()
    }

    fun setLiveMapFlight(id: String?) {
        if (liveMapFlightId == id) return
        liveMapFlightId = id
        startRadarLoop()
    }

    private fun startRadarLoop() {
        radarJob?.cancel()
        val flightId = liveMapFlightId ?: return
        if (!foreground) return
        radarJob = viewModelScope.launch {
            while (isActive && foreground && liveMapFlightId == flightId) {
                val now = System.currentTimeMillis()
                val activeTarget = _ui.value.flights.firstOrNull { it.id == flightId }
                if (activeTarget == null || activeTarget.status == FlightStatus.CANCELED || activeTarget.hasLandedAtDestination(now)) {
                    break
                }
                if (!_ui.value.isRefreshing && app.hasFlightInternet()) {
                    val flights = repo.refreshRadarOnly(flightId)
                    _ui.update { it.copy(flights = sort(flights)) }
                }
                val powerSave = runCatching {
                    app.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode == true
                }.getOrDefault(false)
                val baseDelay = if (activeTarget.transitionWindow(now)) 30_000L else 60_000L
                delay(if (powerSave) baseDelay * 2 else baseDelay)
            }
        }
    }

    fun requestStatistics(): String = repo.requestStatistics()
    internal fun monthlyQuotaRows(): List<SourceQuotaRow> = repo.monthlyQuotaRows()
    internal fun setCustomQuotaLimit(key: String, limit: Int?) = repo.setCustomQuotaLimit(key, limit)
    internal fun setQuotaSettings(key: String, limit: Int?, usedNow: Int?, resetDay: Int?) =
        repo.setQuotaSettings(key, limit, usedNow, resetDay)
    internal fun aeroDataBoxLimit(): ProviderQuotaObservation? = repo.aeroDataBoxLimit()

    /** Расширенный пример (8 рейсов с пересадками) для знакомства с приложением без ключей. */
    fun addDemoFlight() {
        viewModelScope.launch {
            if (!AviationRegistry.hasImportedAirports) repo.loadCachedAirportRegistry()
            val batch = withContext(Dispatchers.Default) { demoFlights(System.currentTimeMillis()) }
            var saved: List<TrackedFlight> = _ui.value.flights
            for (f in batch) saved = repo.addFlight(f)
            _ui.update {
                it.copy(
                    flights = sort(saved),
                    snackbar = tr("\u2713 Добавлен пример: 8 рейсов с пересадками", "\u2713 Sample loaded: 8 flights with transfers"),
                )
            }
        }
    }

    /** Удаляет все демо-рейсы одним нажатием, не затрагивая реальные рейсы пользователя. */
    fun clearDemoFlights() {
        viewModelScope.launch {
            val demos = _ui.value.flights.filter { it.isDemo }
            if (demos.isEmpty()) return@launch
            var latest = _ui.value.flights
            for (d in demos) latest = repo.deleteFlight(d.id)
            _ui.update {
                it.copy(
                    flights = sort(latest),
                    selectedFlightId = it.selectedFlightId?.takeUnless { sel -> demos.any { d -> d.id == sel } },
                    snackbar = tr("\u2713 Пример очищен", "\u2713 Sample cleared"),
                )
            }
        }
    }

    fun importBcbpText(raw: String) {
        // Never trim trailing spaces from BCBP payloads (trailing padding can be part of a declared variable field).
        val clean = raw.trimStart().trimEnd('\r', '\n')
        if (clean.length < 58 || !clean.startsWith("M")) {
            _ui.update {
                it.copy(snackbar = tr("Строка не похожа на IATA BCBP (M1… / M2…)", "Not a valid IATA BCBP string (M1… / M2…)"))
            }
            return
        }
        if (!IataBcbpParser.isStructurallyComplete(clean)) {
            _ui.update {
                it.copy(snackbar = tr(
                    "Строка BCBP неполная или обрезана (не совпадает число сегментов или длина полей). Вставьте оригинал целиком или импортируйте .pkpass.",
                    "This BCBP string is incomplete or truncated (segment count or field lengths do not match). Paste the full original or import .pkpass.",
                ))
            }
            return
        }
        viewModelScope.launch {
            val pass = IataBcbpParser.parse(clean, originalFormat = BarcodeDisplayFormat.QR, source = "BCBP")
            if (!pass.isIataBcbp) {
                _ui.update {
                    it.copy(snackbar = tr("Не удалось распознать строку BCBP", "Could not parse BCBP string"))
                }
                return@launch
            }
            val updated = repo.saveBoardingPass(pass)
            val isPast = pass.isCompletedForWallet(_ui.value.flights, java.time.Instant.now())
            val archiveHint = if (isPast) tr(" · в разделе «Архив»", " · in Archive") else ""
            val label = listOfNotNull(pass.flightNumber, pass.routeLabel).joinToString(" · ").ifBlank { "BCBP" }
            _ui.update {
                it.copy(
                    boardingPasses = updated,
                    tab = AppTab.WALLET,
                    snackbar = "\u2713 " + app.getString(R.string.pass_saved, label) + archiveHint,
                )
            }
            if (!isPast) autoTrackBoardingPass(pass)
        }
    }
    fun getProfileLoungeCodes(): List<ProfileLoungeCode> = repo.getProfileLoungeCodes()

    /** Перечитывает сохранённые талоны и лаунж-карты после восстановления .skyobs-wallet v2. */
    fun reloadWalletFromStorage() {
        viewModelScope.launch {
            val passes = withContext(Dispatchers.IO) { repo.getSavedBoardingPasses() }
            val lounges = withContext(Dispatchers.IO) { repo.getProfileLoungeCodes() }
            _ui.update { it.copy(boardingPasses = passes, profileLoungeCodes = lounges) }
        }
    }
    fun notifySnackbar(message: String) = _ui.update { it.copy(snackbar = message) }
    fun variFlightUsage(): Pair<Int, Int> = repo.variFlightUsage()

    suspend fun boostFlightData(flightId: String): String {
        val summary = repo.boostFlightData(flightId)
        _ui.update { it.copy(flights = sort(repo.getSavedFlights())) }
        return summary
    }

    fun deleteFlight(id: String) = viewModelScope.launch {
        val deleted = _ui.value.flights.firstOrNull { it.id == id } ?: return@launch
        val flights = repo.deleteFlight(id)
        _ui.update {
            it.copy(
                flights = sort(flights),
                selectedFlightId = it.selectedFlightId?.takeUnless { selected -> selected == id },
                deletedFlight = deleted,
                snackbar = app.getString(R.string.flight_removed, deleted.flightNumber),
            )
        }
    }

    fun togglePin(id: String) = viewModelScope.launch {
        _ui.update { it.copy(flights = sort(repo.togglePin(id))) }
    }

    fun setManualTracking(flightId: String, modeS: String?, callsign: String?, checkNow: Boolean = true) {
        viewModelScope.launch {
            val updated = repo.setManualTracking(flightId, modeS, callsign)
            _ui.update { it.copy(flights = sort(updated)) }
            if (checkNow) {
                runCatching {
                    val refreshed = repo.checkAssignedAircraft(flightId)
                    _ui.update { it.copy(flights = sort(refreshed)) }
                }
            }
            // Immediately push updated aircraft / age (< 10y filtered in bot) to subscribed client links.
            scheduleClientLinks(app)
        }
    }

    fun checkAssignedAircraft(id: String) {
        if (aircraftCheck?.isActive == true) return
        aircraftCheck = viewModelScope.launch {
            try {
                val flights = repo.checkAssignedAircraft(id)
                _ui.update { it.copy(flights = sort(flights)) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _ui.update { it.copy(snackbar = app.getString(R.string.api_opensky_unavailable)) }
            }
        }
    }
    private var aircraftCheck: kotlinx.coroutines.Job? = null

    fun loadInboundAircraft(flight: TrackedFlight, requestNetwork: Boolean = false) {
        val query = flight.inboundQuery() ?: return
        if (_ui.value.inboundAircraft?.let { it.key == query.key && it.isLoading } == true) return
        viewModelScope.launch {
            if (requestNetwork) {
                _ui.update { state ->
                    state.copy(inboundAircraft = state.inboundAircraft?.takeIf { it.key == query.key }?.copy(isLoading = true)
                        ?: InboundAircraftUi(query.key, isLoading = true))
                }
            }
            val data = repo.lookupInboundAircraft(flight, requestNetwork)
            _ui.update { state ->
                val current = state.selectedFlight
                if (current?.id == flight.id && current.inboundQuery()?.key == query.key) state.copy(inboundAircraft = data)
                else state
            }
        }
    }

    internal suspend fun archivedPath(leg: ObservedLeg) = withContext(Dispatchers.IO) { repo.archivedPath(leg) }

    fun loadHistory(flight: TrackedFlight) {
        if (_ui.value.history[flight.id]?.isLoading == true) return
        viewModelScope.launch {
            _ui.update { it.copy(history = it.history + (flight.id to HistoryState(isLoading = true))) }
            val r = repo.loadHistory(flight)
            val flights = r.value?.takeIf { it != flight.history }?.let { repo.saveHistory(flight.id, it) }
            val message = listOfNotNull(r.error, r.diagnostic).distinct().joinToString("\n").ifBlank { null }
            _ui.update {
                it.copy(
                    flights = flights?.let(::sort) ?: it.flights,
                    history = it.history + (flight.id to HistoryState(error = message)),
                )
            }
        }
    }

    // ---------- Поиск ----------

    fun track(flight: TrackedFlight) = viewModelScope.launch {
        saveTrackedFlight(flight)
        refresh(force = false)
    }

    private suspend fun saveTrackedFlight(flight: TrackedFlight) {
        val flights = repo.addFlight(flight)
        airportBoardJob?.cancel()
        _ui.update {
            it.copy(
                flights = sort(flights),
                fids = FidsState(),
                selectedAirportForDetails = null,
                selectedBoardingPassId = null,
                tab = AppTab.FLIGHTS,
                snackbar = app.getString(R.string.flight_added, flight.flightNumber),
            )
        }
    }

    // ---------- Аэропорты ----------

    fun updateAirportSearch(query: String) = _ui.update { it.copy(airportSearchQuery = query) }

    private var airportRefreshJob: Job? = null
    private var repeatAirportRefresh = false
    private var lastAirportCheck = 0L

    private fun airspaceCodes(flights: List<TrackedFlight>): Set<String> =
        flights.filterNot { it.hasLandedAtDestination() }
            .flatMap { listOfNotNull(it.departure?.iata, it.arrival?.iata) }
            .mapTo(mutableSetOf()) { it.trim().uppercase() }

    /** Канал запрашивается не чаще раза в 10 минут, между запросами ответ берётся из памяти. */
    private suspend fun refreshAirspace() {
        val airspace = repo.fetchAirspaceBriefs(airspaceCodes(_ui.value.flights))
        _ui.update { it.copy(airspace = airspace) }
    }

    private fun refreshVisibleAirports() {
        val state = _ui.value
        if (state.tab != AppTab.AIRPORTS || state.airportsLoading) return
        val now = System.currentTimeMillis()
        val retry = state.airports.isEmpty() || state.airports.any {
            it.metarReading?.issue != null || it.forecastReading?.issue != null
        }
        if (weatherDue(lastAirportCheck, retry, now) || state.airports.any {
                it.metarReading?.let { r -> r.issue == null && r.isSaved(now) } == true ||
                    it.forecastReading?.let { r -> r.issue == null && r.isSaved(now) } == true
            }) refreshAirports()
    }

    fun refreshAirports() {
        if (airportRefreshJob?.isActive == true) {
            repeatAirportRefresh = true
            return
        }
        airportRefreshJob = viewModelScope.launch {
            _ui.update { it.copy(airportsLoading = true) }
            try {
                do {
                    repeatAirportRefresh = false
                    lastAirportCheck = System.currentTimeMillis()
                    val airports = repo.fetchAirportsStatus()
                    _ui.update { it.copy(airports = airports) }
                } while (repeatAirportRefresh && isActive)
            } finally {
                _ui.update { it.copy(airportsLoading = false) }
            }
        }
    }

    fun toggleSubscription(iata: String) = viewModelScope.launch {
        val subs = repo.toggleAirportSubscription(iata)
        _ui.update { it.copy(subscribedAirports = subs) }
        refreshAirports()
    }

    fun toggleFavoriteAirport(iata: String) = viewModelScope.launch {
        val previous = _ui.value.favoriteAirports
        val favorites = repo.toggleFavoriteAirport(iata)
        val addedCode = (favorites - previous).firstOrNull()
        _ui.update { it.copy(favoriteAirports = favorites) }
        if (addedCode != null && _ui.value.airports.none { it.iata.equals(addedCode, ignoreCase = true) }) {
            refreshAirports()
        }
    }

    fun openAirport(airport: AirportMonitorState?) {
        airportBoardJob?.cancel()
        val zone = airport?.timeZoneId ?: airport?.iata?.let { AviationRegistry.findAirport(it)?.timeZoneId }
        val localDate = AirportSunCalculator.localNowForAirport(zone)?.toLocalDate()?.toString()
        _ui.update { it.copy(fids = FidsState(airport = airport, date = localDate ?: today())) }
        if (airport != null) loadAirportBoard()
    }

    fun openRouteBoard(from: AirportEntry, to: String, date: String) {
        airportBoardJob?.cancel()
        _ui.update { it.copy(fids = FidsState(airport = from.toAirportMonitorState(), date = date, routeFilter = to)) }
        loadAirportBoard()
    }

    fun changeAirportBoardDate(date: String) {
        if (date == _ui.value.fids.date) return
        airportBoardJob?.cancel()
        _ui.update {
            it.copy(fids = it.fids.copy(date = date, departures = FidsDirectionState(), arrivals = FidsDirectionState()))
        }
        loadAirportBoard()
    }

    fun selectAirportBoardDirection(isDeparture: Boolean) {
        if (isDeparture == _ui.value.fids.isDeparture) return
        airportBoardJob?.cancel()
        _ui.update {
            it.copy(fids = it.fids.withSelected(it.fids.selected.copy(isLoading = false)).copy(isDeparture = isDeparture))
        }
        loadAirportBoard()
    }

    suspend fun pilotBoard(iata: String, date: String, departure: Boolean): FidsDirectionState {
        val provider = repo.aeroBoard() ?: return FidsDirectionState(error = app.getString(R.string.sg_key))
        val result = provider.board(iata, date, departure, 0)
        val page = result.value ?: return FidsDirectionState(error = result.error ?: app.getString(R.string.sg_aero_error))
        return FidsDirectionState(page.items, null, page.total, page.receivedAt, sourceLabel = "AeroDataBox")
    }

    suspend fun variFlightLiveBoard(iata: String, date: String, departure: Boolean): FidsDirectionState {
        if (!repo.hasVariFlightUniversalBoard()) {
            return FidsDirectionState(
                error = tr("Добавьте ключ VariFlight MCP в «Мои API».", "Add your VariFlight MCP key in My APIs."),
            )
        }
        val res = withContext(Dispatchers.IO) { repo.variFlightAirportBoard(iata, date, departure) }
        val page = res.value ?: return FidsDirectionState(
            error = res.error ?: app.getString(R.string.board_error),
        )
        return FidsDirectionState(
            rows = page.items,
            nextOffset = null,
            total = page.total,
            receivedAt = page.receivedAt,
            sourceLabel = tr("VariFlight MCP · Живое табло", "VariFlight MCP · Live board"),
        )
    }

    fun loadAirportBoard() {
        val board = _ui.value.fids
        val airport = board.airport ?: return
        val startOffset = board.selected.nextOffset ?: return
        if (board.selected.isLoading) return
        var offset = startOffset

        fun updateSelected(transform: (FidsDirectionState) -> FidsDirectionState) {
            _ui.update {
                val current = it.fids
                if (current.airport?.iata != airport.iata || current.date != board.date || current.isDeparture != board.isDeparture) it
                else it.copy(fids = current.withSelected(transform(current.selected)))
            }
        }

        val zone = airport.timeZoneId ?: AviationRegistry.findAirport(airport.iata)?.timeZoneId
        val localToday = AirportSunCalculator.localNowForAirport(zone)?.toLocalDate()?.toString() ?: today()
        val isToday = board.date == localToday
        val route = chooseAirportBoardSource(
            iata = airport.iata,
            countryCode = airport.countryCode,
            hasVariFlightUniversal = repo.hasVariFlightUniversalBoard(),
            hasYandex = repo.keys.yandex.isNotBlank(),
            isToday = isToday,
        )
        val initialSource = if (offset == 0 && route == AirportBoardRoute.VARIFLIGHT_LIVE) {
            tr("VariFlight MCP · Живое табло", "VariFlight MCP · Live board")
        } else null
        updateSelected { it.copy(isLoading = true, error = null, sourceLabel = initialSource, fallbackNote = null) }
        airportBoardJob = viewModelScope.launch {
            if (offset == 0 && route == AirportBoardRoute.VARIFLIGHT_LIVE) {
                val vf = withContext(Dispatchers.IO) {
                    repo.variFlightAirportBoard(airport.iata, board.date, board.isDeparture)
                }
                val vfPage = vf.value
                if (vfPage != null && (vfPage.items.isNotEmpty() || repo.keys.yandex.isBlank())) {
                    updateSelected {
                        it.copy(
                            rows = vfPage.items,
                            nextOffset = null,
                            total = vfPage.total,
                            receivedAt = vfPage.receivedAt,
                            isLoading = false,
                            error = null,
                            yandexCopyright = null,
                            sourceLabel = tr("VariFlight MCP · Живое табло", "VariFlight MCP · Live board"),
                            fallbackNote = null,
                        )
                    }
                    return@launch
                }
                if (repo.keys.yandex.isBlank()) {
                    updateSelected {
                        it.copy(
                            isLoading = false,
                            error = vf.error ?: app.getString(R.string.board_error),
                            sourceLabel = tr("VariFlight MCP · Живое табло", "VariFlight MCP · Live board"),
                        )
                    }
                    return@launch
                }
                updateSelected { it.copy(sourceLabel = null) }
            }
            var yandexHadError = false
            while (isActive) {
                val result = repo.schedules.board(
                    airport.iata, board.date, board.isDeparture, offset,
                    bypassCache = offset == startOffset && board.selected.error != null,
                )
                val page = result.value
                if (page == null) {
                    yandexHadError = true
                    if (offset == 0 && isToday && repo.hasVariFlightUniversalBoard()) {
                        val vf = withContext(Dispatchers.IO) {
                            repo.variFlightAirportBoard(airport.iata, board.date, board.isDeparture)
                        }
                        val vfPage = vf.value
                        if (vfPage != null && vfPage.items.isNotEmpty()) {
                            updateSelected {
                                it.copy(
                                    rows = vfPage.items,
                                    nextOffset = null,
                                    total = vfPage.total,
                                    receivedAt = vfPage.receivedAt,
                                    isLoading = false,
                                    error = null,
                                    yandexCopyright = null,
                                    sourceLabel = tr("VariFlight MCP · Живое табло", "VariFlight MCP · Live board"),
                                    fallbackNote = tr("Яндекс не ответил · открыто живое табло VariFlight MCP", "Yandex unavailable · showing VariFlight MCP live board"),
                                )
                            }
                            return@launch
                        }
                    }
                    updateSelected { it.copy(isLoading = false, error = result.error ?: app.getString(R.string.board_error)) }
                    break
                }

                val next = page.nextOffset
                val rows = _ui.value.fids.selected.rows
                val merged = (rows + page.items).distinctBy { it.copy(receivedAt = null) }
                if (next != null && (next <= offset || merged.size == rows.size)) {
                    updateSelected { it.copy(isLoading = false, error = app.getString(R.string.board_page_error)) }
                    break
                }
                updateSelected {
                    it.copy(
                        rows = merged,
                        nextOffset = next,
                        total = page.total ?: it.total,
                        receivedAt = it.receivedAt ?: page.receivedAt,
                        isLoading = next != null,
                    )
                }
                if (offset == startOffset && board.selected.yandexCopyright == null) {
                    launch {
                        val copyright = repo.fetchYandexCopyright() ?: return@launch
                        updateSelected { it.copy(yandexCopyright = copyright) }
                        _ui.update { it.copy(yandexCopyright = copyright) }
                    }
                }
                offset = next ?: break
            }
            if (!yandexHadError && offset == 0 && _ui.value.fids.selected.rows.isEmpty() && isToday && repo.hasVariFlightUniversalBoard()) {
                val vf = withContext(Dispatchers.IO) {
                    repo.variFlightAirportBoard(airport.iata, board.date, board.isDeparture)
                }
                val vfPage = vf.value
                if (vfPage != null && vfPage.items.isNotEmpty()) {
                    updateSelected {
                        it.copy(
                            rows = vfPage.items,
                            nextOffset = null,
                            total = vfPage.total,
                            receivedAt = vfPage.receivedAt,
                            isLoading = false,
                            error = null,
                            yandexCopyright = null,
                            sourceLabel = tr("VariFlight MCP · Живое табло", "VariFlight MCP · Live board"),
                            fallbackNote = tr("В расписании Яндекса пусто · открыто живое табло VariFlight MCP", "Yandex schedule empty · showing VariFlight MCP live board"),
                        )
                    }
                }
            }
        }
    }

    fun openAirportByIata(iata: String?) = openAirportDetails(iata, null)

    fun openAirportFromRegistry(airport: AirportEntry) =
        openAirportDetails(airport.lookupCode, endpoint = null, registryAirport = airport)

    fun openAirportFromFlight(endpoint: FlightEndpoint) {
        val airport = AviationRegistry.findAirport(endpoint.iata, endpoint.icao, endpoint.airportName)
        val code = airport?.lookupCode
            ?: endpoint.iata?.takeIf(AviationRegistry::isValidIata)
            ?: endpoint.icao?.takeIf(AviationRegistry::isValidIcao)
        openAirportDetails(code, endpoint)
    }

    private fun openAirportDetails(
        iata: String?,
        endpoint: FlightEndpoint?,
        registryAirport: AirportEntry? = null,
    ) {
        if (iata.isNullOrBlank()) return
        viewModelScope.launch {
            val code = iata.trim().uppercase()
            val existing = _ui.value.airports.firstOrNull { it.iata.equals(code, ignoreCase = true) }
            val entry = registryAirport ?: AviationRegistry.findAirport(code)
            val initial = (if (registryAirport != null) registryAirport.toAirportMonitorState() else existing)
                ?: entry?.toAirportMonitorState() ?: AirportMonitorState(
                iata = code,
                icao = endpoint?.icao ?: code,
                cityName = endpoint?.city ?: endpoint?.airportName ?: code,
                airportName = endpoint?.airportName,
                latitude = endpoint?.lat,
                longitude = endpoint?.lon,
            )
            _ui.update { it.copy(selectedAirportForDetails = initial) }

            val refreshed = repo.fetchAirportsStatus(onlyIata = code, registryAirport = registryAirport)
                .firstOrNull() ?: return@launch
            _ui.update {
                if (it.selectedAirportForDetails?.iata.equals(code, ignoreCase = true)) {
                    it.copy(selectedAirportForDetails = refreshed)
                } else it
            }
        }
    }

    private fun AirportEntry.toAirportMonitorState(): AirportMonitorState {
        val localNow = AirportSunCalculator.localNowForAirport(timeZoneId)
        val sun = if (localNow != null) AirportSunCalculator.forDate(lat, lon, localNow.toLocalDate(), timeZoneId) else null
        val daylightMinutes = sun?.daylightMinutes
        return AirportMonitorState(
            iata = lookupCode,
            icao = icao,
            cityName = cityRu,
            airportName = nameRu,
            sunrise = sun?.sunrise?.toString()?.take(5),
            sunset = sun?.sunset?.toString()?.take(5),
            daylightHours = daylightMinutes?.let { tr("%1\$s ч %2\$s мин", "%1\$s h %2\$s min").format(java.util.Locale.ROOT, it / 60, it % 60) },
            daylightMinutes = daylightMinutes,
            runwaysCount = runwaysCount,
            elevationMeters = elevationMeters,
            timeZoneId = timeZoneId,
            countryCode = country,
            latitude = lat,
            longitude = lon,
            localTime = localNow?.toLocalTime()?.toString()?.take(5),
            daylightProgress = localNow?.let { (it.toLocalTime().toSecondOfDay() / 86_400f).coerceIn(0f, 1f) },
        )
    }

    fun loadAirportPersonal(iata: String) = viewModelScope.launch {
        val saved = withContext(Dispatchers.IO) { repo.getAirportPersonal(iata) }
        _ui.update { it.copy(airportPersonal = it.airportPersonal + (iata to saved)) }
    }

    fun saveAirportNote(iata: String, note: String) = viewModelScope.launch {
        val saved = repo.updateAirportPersonal(iata) { it.copy(note = note.trim().take(2000)) }
        _ui.update { it.copy(airportPersonal = it.airportPersonal + (iata to saved)) }
    }

    fun toggleAirportLink(iata: String, kind: AirportLinkKind) = viewModelScope.launch {
        val saved = repo.updateAirportPersonal(iata) { personal ->
            val links = if (kind in personal.savedLinks) personal.savedLinks - kind else personal.savedLinks + kind
            personal.copy(savedLinks = links)
        }
        _ui.update { it.copy(airportPersonal = it.airportPersonal + (iata to saved)) }
    }

    fun closeAirportDetails() = _ui.update { it.copy(selectedAirportForDetails = null) }

    fun openFidsFromDetails(airport: AirportMonitorState) = openAirport(airport)

    fun attachFastTrack(passId: String, code: String) = viewModelScope.launch {
        val updated = repo.updateBoardingPassField(passId) { it.copy(fastTrackCode = code) }
        _ui.update { it.copy(boardingPasses = updated, snackbar = app.getString(R.string.fast_track_attached)) }
    }

    fun attachLounge(passId: String, code: String) = viewModelScope.launch {
        val updated = repo.updateBoardingPassField(passId) { it.copy(loungeAccessCode = code) }
        _ui.update { it.copy(boardingPasses = updated, snackbar = app.getString(R.string.lounge_attached)) }
    }

    fun trackFromFids(item: AdbFidsItemDto, isDeparture: Boolean) {
        val airport = _ui.value.fids.airport ?: return
        val scheduled = item.movement?.scheduledTime
        val zone = airport.timeZoneId ?: AviationRegistry.findAirport(airport.iata)?.timeZoneId
        val boardDate = airportLocalDate(scheduled?.local, scheduled?.utc, zone) ?: _ui.value.fids.date
        val key = item.boardAddKey(airport.iata, isDeparture, boardDate)
        if (key in _ui.value.busyAdding || key in _ui.value.fids.addedKeys) return
        _ui.update { it.copy(busyAdding = it.busyAdding + key) }
        viewModelScope.launch {
            try {
                val complete = repo.resolveBoardFlight(item, airport, isDeparture)
                if (complete == null) {
                    _ui.update { it.copy(snackbar = app.getString(R.string.route_add_failed)) }
                } else {
                    val updated = sort(repo.addFlight(complete))
                    val message = app.getString(R.string.flight_added, complete.flightNumber)
                    _ui.update { it.afterBoardAdd(updated, key, message) }
                    refresh(force = false)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _ui.update { it.copy(snackbar = app.getString(R.string.route_add_failed)) }
            } finally {
                _ui.update { it.copy(busyAdding = it.busyAdding - key) }
            }
        }
    }

    // ---------- Расписание ----------

    fun updateSchedule(
        from: String? = null,
        to: String? = null,
        date: String? = null,
        flightNumber: String? = null,
        mode: ScheduleSearchMode? = null,
        accept: Boolean = false,
        swap: Boolean = false,
    ) {
        val current = _ui.value.schedule
        val route = if (swap) current.reversedRoute() else current.editRoute(from, to, accept)
        val next = route.copy(
            date = date ?: current.date,
            flightNumber = flightNumber ?: current.flightNumber,
            mode = mode ?: current.mode,
        )
        if (next == current) return
        scheduleJob?.cancel()
        _ui.update {
            it.copy(schedule = next.copy(
                isLoading = false,
                results = emptyList(),
                searched = false,
                error = null,
                showSourceSettings = false,
                flightSearch = null,
            ))
        }
    }

    fun swapSchedule() = updateSchedule(swap = true)

    fun searchSchedule() = searchSchedule(false, null)

    fun searchSchedule(variFlightOnly: Boolean, variFlightMcpOnly: Boolean? = null) {
        val schedule = _ui.value.schedule
        if (schedule.isLoading || (schedule.mode == ScheduleSearchMode.FLIGHT_NUMBER && schedule.flightNumber.isBlank())) return
        val from = schedule.selectedOrigin()?.iata.orEmpty()
        val to = schedule.selectedDestination()?.iata.orEmpty()
        if (schedule.mode == ScheduleSearchMode.ROUTE && (
                !AviationRegistry.isValidIata(from) || !AviationRegistry.isValidIata(to) || from == to)
        ) {
            _ui.update {
                it.copy(schedule = schedule.copy(
                    searched = true,
                    error = app.getString(R.string.choose_route_airports),
                ))
            }
            return
        }

        val pending = schedule.copy(
            isLoading = true,
            searched = false,
            error = null,
            results = emptyList(),
            showSourceSettings = false,
            flightSearch = null,
        )
        _ui.update { it.copy(schedule = pending) }
        scheduleJob = viewModelScope.launch {
            val completed = when (schedule.mode) {
                ScheduleSearchMode.ROUTE -> if (repo.keys.yandex.isBlank()) {
                    pending.copy(
                        error = app.getString(R.string.schedule_key_required),
                        showSourceSettings = true,
                    )
                } else {
                    val result = withContext(Dispatchers.IO) { repo.schedules.route(from, to, schedule.date) }
                    val copyright = repo.fetchYandexCopyright()
                    pending.copy(
                        results = result.value.orEmpty().sortedBy { airportInstant(it.departure, null, null) ?: java.time.Instant.MAX },
                        error = result.error,
                        yandexCopyright = copyright,
                    )
                }
                ScheduleSearchMode.FLIGHT_NUMBER -> pending.copy(
                    flightSearch = if (variFlightOnly) repo.searchVariFlightOnly(schedule.flightNumber, schedule.date, variFlightMcpOnly)
                        else repo.searchFlight(schedule.flightNumber, schedule.date, enrich = false),
                )
            }
            _ui.update {
                if (it.schedule != pending) it else it.copy(
                    schedule = completed.copy(isLoading = false, searched = true),
                    yandexCopyright = completed.yandexCopyright ?: it.yandexCopyright,
                )
            }
        }
    }

    fun trackFromSchedule(seg: YandexSegmentDto) {
        val scheduled = repo.yandexToTracked(seg)
        if (scheduled == null) {
            _ui.update { it.copy(snackbar = tr("Не удалось распознать рейс или аэропорт для добавления", "Could not recognize the flight or airport to add")) }
            return
        }
        val key = seg.scheduleAddKey()
        if (key in _ui.value.busyAdding) return
        _ui.update { it.copy(busyAdding = it.busyAdding + key) }
        viewModelScope.launch {
            try {
                val complete = repo.prepareScheduledFlight(scheduled)
                track(complete).join()
            } catch (e: Exception) {
                _ui.update { it.copy(snackbar = e.message?.take(80) ?: tr("Не удалось добавить рейс", "Could not add the flight")) }
            } finally {
                _ui.update { it.copy(busyAdding = it.busyAdding - key) }
            }
        }
    }

    // ---------- Кошелёк посадочных талонов ----------

    fun openScanner(show: Boolean) = _ui.update {
        it.copy(showScanner = show, scanTargetKind = ScanKind.BOARDING_PASS, scanTargetPassId = if (show) it.scanTargetPassId else null)
    }

    fun openScannerForPass(passId: String, kind: ScanKind) = _ui.update {
        it.copy(showScanner = true, scanTargetKind = kind, scanTargetPassId = passId)
    }

    fun saveProfileLoungeCode(service: String, rawValue: String, format: BarcodeDisplayFormat) = viewModelScope.launch {
        if (rawValue.isBlank()) return@launch
        val code = ProfileLoungeCode(id = "lounge_${System.currentTimeMillis()}", service = service, rawValue = rawValue, format = format)
        val updated = repo.saveProfileLoungeCode(code)
        _ui.update { it.copy(profileLoungeCodes = updated, snackbar = app.getString(R.string.profile_saved, service)) }
    }

    fun deleteProfileLoungeCode(id: String) = viewModelScope.launch {
        val updated = repo.deleteProfileLoungeCode(id)
        _ui.update { it.copy(profileLoungeCodes = updated, snackbar = app.getString(R.string.profile_removed)) }
    }

    fun attachLoungeFromProfile(passId: String, code: ProfileLoungeCode) = viewModelScope.launch {
        val updated = repo.updateBoardingPassField(passId) {
            it.copy(loungeAccessCode = code.rawValue, loungeProvider = code.service, loungeFormat = code.safeFormat)
        }
        _ui.update { it.copy(boardingPasses = updated, snackbar = app.getString(R.string.code_attached, code.service)) }
    }

    fun selectBoardingPass(id: String?, segment: Int = 0) = _ui.update {
        it.copy(selectedBoardingPassId = id, selectedBoardingPassSegment = segment)
    }

    fun onBarcodeScanned(rawValue: String, mlKitFormat: Int) {
        viewModelScope.launch {
            val format = BarcodeDisplayFormat.fromMlKitFormat(mlKitFormat)
            val state = _ui.value
            val passId = state.scanTargetPassId
            if (passId != null) {
                val updated = when (state.scanTargetKind) {
                    ScanKind.FAST_TRACK -> repo.updateBoardingPassField(passId) { it.copy(fastTrackCode = rawValue, fastTrackFormat = format) }
                    ScanKind.LOUNGE -> repo.updateBoardingPassField(passId) { it.copy(loungeAccessCode = rawValue, loungeFormat = format, loungeProvider = null) }
                    ScanKind.BOARDING_PASS -> repo.getSavedBoardingPasses()
                }
                val label = if (state.scanTargetKind == ScanKind.FAST_TRACK) "Fast Track" else "Lounge"
                _ui.update {
                    it.copy(
                        boardingPasses = updated,
                        showScanner = false,
                        scanTargetPassId = null,
                        scanTargetKind = ScanKind.BOARDING_PASS,
                        tab = AppTab.WALLET,
                        snackbar = app.getString(R.string.code_attached, label),
                    )
                }
            } else {
                val pass = IataBcbpParser.parse(rawValue, originalFormat = format, source = "Камера")
                val updated = repo.saveBoardingPass(pass)
                val label = listOfNotNull(pass.flightNumber, pass.seat?.let { app.getString(R.string.seat_detail, it) }).joinToString(" · ")
                    .ifBlank { format.title }
                _ui.update {
                    it.copy(
                        boardingPasses = updated,
                        showScanner = false,
                        tab = AppTab.WALLET,
                        snackbar = app.getString(R.string.pass_saved, label),
                    )
                }
                autoTrackBoardingPass(pass)
            }
        }
    }

    fun importSharedBoardingPass(uri: Uri, pkPassMime: Boolean) {
        if (_ui.value.isImportingPass) return
        _ui.update {
            it.copy(
                tab = AppTab.WALLET,
                showScanner = false,
                selectedBoardingPassId = null,
                selectedBoardingPassSegment = 0,
                scanTargetKind = ScanKind.BOARDING_PASS,
                scanTargetPassId = null,
            )
        }
        importBoardingPassFromUri(uri, pkPassMime)
    }

    internal suspend fun boardingPassWeather(
        airport: AirportEntry,
        date: String?,
        includeCurrent: Boolean,
    ): BoardingAirportWeather? = repo.boardingPassWeather(airport, date, includeCurrent)

    fun importBoardingPassFromUri(uri: Uri) = importBoardingPassFromUri(uri, pkPassMime = false)

    private fun importBoardingPassFromUri(uri: Uri, pkPassMime: Boolean) {
        val state = _ui.value
        if (state.isImportingPass) return
        val kind = state.scanTargetKind
        val passId = state.scanTargetPassId
        _ui.update { it.copy(isImportingPass = true) }
        viewModelScope.launch {
            val document = try {
                BarcodeCodec.decodeDocument(app, uri, allowPkPass = kind == ScanKind.BOARDING_PASS, pkPassMime = pkPassMime)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _ui.update { it.copy(isImportingPass = false, snackbar = app.getString(R.string.bad_barcode_file)) }
                return@launch
            }
            if (_ui.value.scanTargetPassId != passId || _ui.value.scanTargetKind != kind) {
                _ui.update { it.copy(isImportingPass = false) }
                return@launch
            }
            previewDocument(document, kind, passId)
        }
    }

    internal fun previewDocument(document: BarcodeImportResult, kind: ScanKind = ScanKind.BOARDING_PASS, passId: String? = null) {
        val codes = document.codes
        if (codes.isEmpty()) {
            val message = if (document.unscannedPages > 0) {
                app.getString(R.string.unchecked_pdf, document.unscannedPages)
            } else app.getString(R.string.not_found_barcode)
            _ui.update { it.copy(isImportingPass = false, snackbar = message) }
            return
        }
        val passes = if (kind == ScanKind.BOARDING_PASS) codes.map {
            val base = document.pkPass ?: IataBcbpParser.parse(it.rawValue, originalFormat = it.format, source = "Файл / PDF")
            (it.pageDetails ?: document.extractedDetails)?.applyTo(base) ?: base
        } else emptyList()
        val selected = if (kind == ScanKind.BOARDING_PASS) {
            val matched = passes.indices.filter { document.pkPass != null || passes[it].isIataBcbp }.toSet()
            if (matched.isNotEmpty()) matched else if (codes.size == 1) setOf(0) else emptySet()
        } else if (codes.size == 1) setOf(0) else emptySet()
        val labels = codes.mapIndexed { index, code ->
            val pass = passes.getOrNull(index)
            listOfNotNull(pass?.flightNumber, pass?.routeLabel, pass?.seat?.let { app.getString(R.string.seat_detail, it) })
                .joinToString(" · ").ifBlank { pass?.pkPassTitle ?: app.getString(R.string.barcode_choice, index + 1, code.format.title) }
        }
        _ui.update { it.copy(
            isImportingPass = false,
            showScanner = false,
            boardingImport = BoardingImportPreview(codes, labels, selected, kind, passId, document.unscannedPages, document.pkPass, document.extractedDetails),
        ) }
    }

    fun toggleImportedCode(index: Int) = _ui.update {
        val preview = it.boardingImport ?: return@update it
        val selected = when {
            index in preview.selected -> preview.selected - index
            preview.kind == ScanKind.BOARDING_PASS -> preview.selected + index
            else -> setOf(index)
        }
        it.copy(boardingImport = preview.copy(selected = selected))
    }

    fun dismissBoardingImport() = _ui.update {
        it.copy(boardingImport = null, scanTargetPassId = null, scanTargetKind = ScanKind.BOARDING_PASS)
    }

    fun confirmBoardingImport() {
        val preview = _ui.value.boardingImport ?: return
        val selected = preview.selected.sorted().mapNotNull(preview.codes::getOrNull)
        if (selected.isEmpty()) return
        dismissBoardingImport()
        viewModelScope.launch {
            val code = selected.first()
            val passId = preview.passId
            val importedPasses = if ((preview.kind != ScanKind.FAST_TRACK && preview.kind != ScanKind.LOUNGE) || passId == null) {
                selected.map {
                    val base = preview.pkPass ?: IataBcbpParser.parse(it.rawValue, originalFormat = it.format, source = "Файл / PDF")
                    (it.pageDetails ?: preview.extractedDetails)?.applyTo(base) ?: base
                }
            } else emptyList()
            val updated = when {
                preview.kind == ScanKind.FAST_TRACK && passId != null ->
                    repo.updateBoardingPassField(passId) { it.copy(fastTrackCode = code.rawValue, fastTrackFormat = code.format) }
                preview.kind == ScanKind.LOUNGE && passId != null ->
                    repo.updateBoardingPassField(passId) { it.copy(loungeAccessCode = code.rawValue, loungeFormat = code.format, loungeProvider = null) }
                else -> repo.saveBoardingPasses(importedPasses)
            }
            _ui.update { it.copy(
                boardingPasses = updated, tab = AppTab.WALLET,
                snackbar = if (passId != null) app.getString(R.string.attached_barcode) else app.getString(R.string.saved_barcodes, selected.size),
            ) }
            importedPasses.forEach(::autoTrackBoardingPass)
        }
    }

    fun cycleBoardingPassFormat(id: String) = viewModelScope.launch {
        val updated = repo.cycleBoardingPassFormat(id)
        val nextFormat = updated.firstOrNull { it.id == id }?.displayFormat
        _ui.update {
            it.copy(
                boardingPasses = updated,
                snackbar = nextFormat?.let { f -> app.getString(R.string.changed_code_format, f.title) } ?: it.snackbar,
            )
        }
    }

    fun setBoardingPassFormat(id: String, format: BarcodeDisplayFormat) = viewModelScope.launch {
        val updated = repo.setBoardingPassFormat(id, format)
        _ui.update { it.copy(boardingPasses = updated) }
    }

    fun setBoardingPassArchived(id: String, archived: Boolean) = viewModelScope.launch {
        val updated = repo.updateBoardingPassField(id) { pass ->
            pass.copy(archivedAt = if (archived) System.currentTimeMillis() else null)
        }
        _ui.update { it.copy(boardingPasses = updated) }
    }

    fun deleteBoardingPass(id: String) = viewModelScope.launch {
        val updated = repo.deleteBoardingPass(id)
        _ui.update {
            it.copy(
                boardingPasses = updated,
                selectedBoardingPassId = if (it.selectedBoardingPassId == id) null else it.selectedBoardingPassId,
            )
        }
    }

    private fun autoTrackBoardingPass(pass: BoardingPass) {
        val count = pass.segments?.size?.coerceAtLeast(1) ?: 1
        for (index in 0 until count) {
            val seg = pass.forSegment(index)
            if (_ui.value.flights.any { it.matchesBoardingPass(seg) }) continue
            if (seg.flightNumber.isNullOrBlank() || seg.flightDateIso.isNullOrBlank()) continue
            trackFromBoardingPass(seg)
        }
    }

    fun trackFromBoardingPass(pass: BoardingPass) {
        val flight = repo.boardingPassToTracked(pass) ?: return
        trackDocumentFlight(flight, pass.trackingRequestKey())
    }

    fun trackManualFlight(flight: TrackedFlight) = trackDocumentFlight(flight, flight.legKey)

    private fun trackDocumentFlight(flight: TrackedFlight, key: String) {
        val day = flight.date ?: return
        val from = flight.departure.airportKey() ?: return
        val to = flight.arrival.airportKey() ?: return
        if (key in _ui.value.busyAdding) return
        _ui.update { it.copy(busyAdding = it.busyAdding + key) }
        viewModelScope.launch {
            try {
                saveTrackedFlight(flight)
                val result = repo.searchFlight(flight.flightNumber, day, enrich = false, knownRoute = from to to)
                val match = SkyGuardRepository.selectRefreshLeg(result.flights, flight)
                if (match != null) {
                    val tracked = repo.enrichDocumentFlight(flight.id, match)
                    _ui.update { it.copy(flights = sort(tracked)) }
                }
            } finally {
                _ui.update { it.copy(busyAdding = it.busyAdding - key) }
            }
        }
    }

    fun setPassengerDeadlines(flightId: String, airport: String, value: PassengerDeadlineOverrides?) {
        viewModelScope.launch {
            val updated = repo.setPassengerDeadlines(flightId, airport, value)
            _ui.update { it.copy(flights = sort(updated)) }
        }
    }

    // ---------- Настройки ----------

    internal suspend fun checkOpenSkyProxy(settings: ApiKeys): Int = repo.checkOpenSkyProxy(settings)
    internal suspend fun checkVariFlightProxy(settings: ApiKeys): Int = repo.checkVariFlightProxy(settings)
    internal suspend fun checkOagConnectionsKey(key: String): String = repo.checkOagConnectionsKey(key)
    internal suspend fun checkOagMasterKey(key: String): String = repo.checkOagMasterKey(key)

    /** Запрос доводится до конца, даже если карточку закрыли: квота уже потрачена, ответ нужно сохранить. */
    internal val oagConnections = com.skyguard.flight.ui.OagConnectionActions(
        check = { pair, force -> viewModelScope.async { repo.checkOagPair(pair, force) }.await() },
        options = { pair, search -> viewModelScope.async { repo.findOagOptions(pair, search) }.await() },
    )

    /** Как на сайте: введённый ключ сначала применяется, потом проверяется одним запросом. */
    internal suspend fun trialSearch(source: TrialSource, draft: ApiKeys, input: String, date: String): TrialFeedback {
        if (source != TrialSource.ADSB) withContext(Dispatchers.IO) {
            if (repo.storedKeys != draft) {
                repo.storedKeys = draft
                _ui.update { it.copy(keys = repo.storedKeys) }
            }
        }
        return repo.trialSearch(source, input, date)
    }

    internal fun saveModules(modules: Set<AppModule>) {
        AppModules.save(app, modules)
        repo.setNotifyAirports(AppModule.ALERTS in modules)
        val docs = DocsProfileStore.get(app)
        if (visaAvailable() && docs.enabled != (AppModule.VISA in modules)) DocsProfileStore.save(app, docs.copy(enabled = AppModule.VISA in modules))
    }

    fun saveKeys(keys: ApiKeys, close: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            val disablingOpenSky = _ui.value.keys.openSkyLicenseConfirmed && !keys.openSkyLicenseConfirmed
            val mcpKeyChanged = _ui.value.keys.variFlightMcpKey != keys.variFlightMcpKey
            repo.storedKeys = keys
            if (mcpKeyChanged) VariFlightDirectClient.clearInsightCache()
            if (disablingOpenSky) repo.forgetOpenSkyTracks()
            val flights = if (disablingOpenSky) repo.getSavedFlights() else null
            val archived = if (disablingOpenSky) repo.getArchivedFlights() else null
            _ui.update {
                it.copy(
                    keys = repo.storedKeys,
                    flights = flights ?: it.flights,
                    archive = archived ?: it.archive,
                    archivedSelection = if (disablingOpenSky) {
                        archived?.firstOrNull { flight -> flight.id == it.archivedSelection?.id }
                    } else it.archivedSelection,
                    inboundAircraft = if (disablingOpenSky) null else it.inboundAircraft,
                    showSettings = !close && it.showSettings,
                    snackbar = app.getString(R.string.saved_keys),
                )
            }
        }
    }

    fun getNotifyAirports(): Boolean = repo.getNotifyAirports()
    fun setNotifyAirports(enabled: Boolean) = repo.setNotifyAirports(enabled)
    internal fun selectTheme(theme: AppTheme) {
        AppTheme.select(app, theme)
        viewModelScope.launch { updateSkyWidgets(app) }
    }
    fun getLiveMetricStyle(): Boolean = repo.getLiveMetricStyle()
    fun setLiveMetricStyle(enabled: Boolean) {
        repo.setLiveMetricStyle(enabled)
        viewModelScope.launch { FlightLiveNotifications.sync(app, repo) }
    }

    fun getLiveStatusBarEnabled(): Boolean = repo.getLiveStatusBarEnabled()
    fun setLiveStatusBarEnabled(enabled: Boolean) {
        repo.setLiveStatusBarEnabled(enabled)
        viewModelScope.launch { FlightLiveNotifications.sync(app, repo) }
    }

    fun getFlightAlertMode(): FlightAlertMode = repo.getFlightAlertMode()
    fun setFlightAlertMode(mode: FlightAlertMode) = repo.setFlightAlertMode(mode)

    fun getAlertVibrationEnabled(): Boolean = repo.getAlertVibrationEnabled()
    fun setAlertVibrationEnabled(enabled: Boolean) = repo.setAlertVibrationEnabled(enabled)
    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            val success = withContext(Dispatchers.IO) {
                runCatching {
                    val json = repo.exportBackupJson()
                    checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(json) }
                }.isSuccess
            }
            if (success) BackupReminder.markSaved(app, BackupKind.FLIGHTS)
            _ui.update { it.copy(snackbar = if (success) app.getString(R.string.backup_saved) else app.getString(R.string.backup_write_failure)) }
        }
    }

    internal suspend fun missingBackups(): List<BackupKind> = withContext(Dispatchers.IO) { BackupReminder.missing(app, repo) }

    fun prepareBackupImport(uri: Uri) {
        backupJob?.cancel()
        pendingBackup = null
        _ui.update { it.copy(backupPreview = null) }
        backupJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = checkNotNull(app.contentResolver.openInputStream(uri)).bufferedReader().use { reader ->
                        val buffer = CharArray(8192)
                        buildString {
                            var read = reader.read(buffer)
                            while (read != -1) {
                                require(length + read <= 8 * 1024 * 1024)
                                append(buffer, 0, read)
                                read = reader.read(buffer)
                            }
                        }
                    }
                    json to checkNotNull(repo.inspectBackup(json))
                }.getOrNull()
            }
            pendingBackup = result?.first
            _ui.update { it.copy(
                backupPreview = result?.second,
                snackbar = if (result == null) app.getString(R.string.backup_read_failure) else it.snackbar,
            ) }
        }
    }

    fun dismissBackupImport() {
        backupJob?.cancel()
        pendingBackup = null
        _ui.update { it.copy(backupPreview = null) }
    }

    fun confirmBackupImport() {
        val json = pendingBackup ?: return
        dismissBackupImport()
        viewModelScope.launch {
            val success = repo.importBackupJson(json)
            if (success) {
                repo.syncTripReminders()
                _ui.update {
                    it.copy(
                        flights = sort(repo.getSavedFlights()),
                        boardingPasses = repo.getSavedBoardingPasses(),
                        tripArchiveFlights = repo.getArchivedFlights(),
                        profileLoungeCodes = repo.getProfileLoungeCodes(),
                        subscribedAirports = repo.getSubscribedAirports(),
                        favoriteAirports = repo.getFavoriteAirports(),
                        snackbar = app.getString(R.string.backup_restored),
                    )
                }
            } else {
                _ui.update { it.copy(snackbar = app.getString(R.string.backup_restore_failure)) }
            }
        }
    }

    private fun sort(list: List<TrackedFlight>): List<TrackedFlight> = list.sortedWith(
        compareByDescending<TrackedFlight> { it.isPinnedForWidget }
            .thenBy { it.status?.isFinal == true }
            .thenBy { it.departure?.scheduledInstant?.toEpochMilli() ?: Long.MAX_VALUE }
            .thenBy { it.date ?: "9999" }
    )
}
