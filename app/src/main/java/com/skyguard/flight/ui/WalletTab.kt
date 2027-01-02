package com.skyguard.flight.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.ui.res.stringResource
import com.skyguard.flight.R
import com.skyguard.flight.flightStatus
import com.skyguard.flight.ui.theme.SkyTheme

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FlightTakeoff
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Image as ImageIcon
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skyguard.flight.BarcodeCodec
import com.skyguard.flight.DecodedBarcode
import com.skyguard.flight.BarcodeDisplayFormat
import com.skyguard.flight.BarcodeImportResult
import com.skyguard.flight.BoardingPass
import com.skyguard.flight.ProfileLoungeCode
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.displayCarrierCode
import com.skyguard.flight.matchesBoardingPass
import com.skyguard.flight.hasDeparted
import com.skyguard.flight.isCompletedForWallet
import com.skyguard.flight.estimatedBoardingStartMinutes
import com.skyguard.flight.trackingRequestKey
import java.time.format.DateTimeFormatter
import com.skyguard.flight.scheduledClock
import com.skyguard.flight.localizedCabin
import com.skyguard.flight.localizedPassSource
import com.skyguard.flight.AirportSnapshot
import com.skyguard.flight.PkPassImport
import com.skyguard.flight.AirportEntry
import com.skyguard.flight.AirportSunCalculator
import com.skyguard.flight.AirportSunTimes
import com.skyguard.flight.walletGroups
import com.skyguard.flight.atArrival
import com.skyguard.flight.carrierPalette
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import com.skyguard.flight.BoardingAirportWeather
import com.skyguard.flight.WuWeatherUtils
import kotlin.math.roundToInt
import com.skyguard.flight.airportLocalDate
import com.skyguard.flight.airportTimeDifferenceMinutes
import com.skyguard.flight.displayName
import java.time.LocalDate
import com.skyguard.flight.AviationRegistry
import com.skyguard.flight.canArchive
import com.skyguard.flight.displayCity
import com.skyguard.flight.uiLocale
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletTab(
    passes: List<BoardingPass>,
    trackedFlights: List<TrackedFlight>,
    profileLoungeCodes: List<ProfileLoungeCode>,
    onSaveProfileLoungeCode: (String, String, BarcodeDisplayFormat) -> Unit,
    onDeleteProfileLoungeCode: (String) -> Unit,
    onAttachLoungeFromProfile: (String, ProfileLoungeCode) -> Unit,
    onOpenAirport: (AirportEntry) -> Unit,
    isImporting: Boolean,
    canRevealInlineCode: Boolean,
    loadWeather: suspend (AirportEntry, String?, Boolean) -> BoardingAirportWeather?,
    busyKeys: Set<String>,
    onOpenScanner: () -> Unit,
    onImportUri: (Uri) -> Unit,
    onOpenFullScreen: (BoardingPass, Int) -> Unit,
    onSetArchived: (BoardingPass, Boolean) -> Unit,
    onDoubleTapFormat: (BoardingPass) -> Unit,
    onChooseFormat: (String, BarcodeDisplayFormat) -> Unit,
    onTrackFlight: (BoardingPass) -> Unit,
    onOpenFlight: ((TrackedFlight) -> Unit)? = null,
    onDelete: (BoardingPass) -> Unit,
    onAttachFastTrack: (String) -> Unit,
    onAttachLounge: (String) -> Unit,
    documents: Boolean,
    onDocumentsChange: (Boolean) -> Unit,
    openImportRequest: Boolean,
    onImportOpened: () -> Unit,
    onImportBcbpText: ((String) -> Unit)? = null,
    onWalletRestored: () -> Unit = {},
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedLoungeService by remember { mutableStateOf("LoungeKey") }
    var inlineCodePassId by remember { mutableStateOf<String?>(null) }
    var accessCodeToShow by remember { mutableStateOf<Pair<String, DecodedBarcode>?>(null) }
    val walletListState = rememberLazyListState()
    val documentsState = rememberLazyListState()
    var showImportSources by rememberSaveable { mutableStateOf(false) }
    var bcbpDraft by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(openImportRequest) {
        if (openImportRequest) {
            showImportSources = true
            onImportOpened()
        }
    }
    var showShareHelp by rememberSaveable { mutableStateOf(false) }
    var showProfileScanner by remember { mutableStateOf(false) }
    var profileCodeToShow by remember { mutableStateOf<ProfileLoungeCode?>(null) }
    var profileImport by remember { mutableStateOf<Pair<String, BarcodeImportResult>?>(null) }
    var profileImportError by remember { mutableStateOf(false) }
    var showLoungeSheet by rememberSaveable { mutableStateOf(false) }
    var stackExpanded by rememberSaveable { mutableStateOf(false) }
    var activeGroupId by rememberSaveable { mutableStateOf<String?>(null) }

    val now = Instant.ofEpochMilli(sourceClock())
    val groups = remember(passes, trackedFlights, now.epochSecond / 60) {
        walletGroups(passes, trackedFlights, now)
    }
    val archivedPasses = remember(passes, trackedFlights, now.epochSecond / 60) {
        passes.filter { it.archivedAt != null || it.isCompletedForWallet(trackedFlights, now) }
    }
    val groupIds = groups.map { it.first().ticket.id }
    val resolvedActiveId = activeGroupId?.takeIf { it in groupIds } ?: groupIds.firstOrNull()
    val activeGroupIndex = groupIds.indexOf(resolvedActiveId).coerceAtLeast(0)
    LaunchedEffect(canRevealInlineCode) {
        if (!canRevealInlineCode) inlineCodePassId = null
    }
    val visibleCodeId = if (canRevealInlineCode && accessCodeToShow == null && profileCodeToShow == null &&
        !showImportSources && !showShareHelp && !showProfileScanner && !showLoungeSheet && profileImport == null && !profileImportError
    ) {
        resolvedActiveId
    } else null
    accessCodeToShow?.let { (title, code) ->
        AccessCodeDialog(title, code.rawValue, code.format, startRevealed = true) { accessCodeToShow = null }
    }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    var showVisaPdfDialog by rememberSaveable { mutableStateOf(false) }
    var visaPdfStatus by remember { mutableStateOf("") }
    var visaPdfSelection by remember { mutableStateOf<List<BoardingPass>>(emptyList()) }
    val visaPdfLocale = context.uiLocale()
    val visaPdfScope = rememberCoroutineScope()
    val visaPdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val selected = visaPdfSelection
        if (uri != null && selected.isNotEmpty()) {
            visaPdfStatus = com.skyguard.flight.tr("Формирую PDF…", "Generating PDF…")
            visaPdfScope.launch {
                val res = com.skyguard.flight.VisaPdfExporter.writePdf(context, uri, selected, visaPdfLocale)
                visaPdfStatus = res.fold(
                    onSuccess = { count -> com.skyguard.flight.tr("PDF сохранён (посадочных: %1\$s).", "PDF saved (%1\$s boarding passes).").format(java.util.Locale.ROOT, count) },
                    onFailure = { err -> com.skyguard.flight.tr("Ошибка сохранения PDF: ", "PDF save error: ") + (err.message ?: err.javaClass.simpleName) },
                )
            }
        }
    }
    val guestRev by com.skyguard.flight.GuestPassStore.revision.collectAsStateWithLifecycle()
    var guestPassIds by remember(guestRev) { mutableStateOf(com.skyguard.flight.GuestPassStore.load(context)) }
    if (showVisaPdfDialog && archivedPasses.isNotEmpty()) {
        VisaPdfExportDialog(
            passes = archivedPasses,
            guestIds = guestPassIds,
            onDismiss = { showVisaPdfDialog = false },
            onExport = { chosen ->
                visaPdfSelection = chosen
                showVisaPdfDialog = false
                visaPdfLauncher.launch("SkyObs_BoardingPasses_${com.skyguard.flight.today()}.pdf")
            },
        )
    }
    if (showProfileScanner) {
        BoardingPassScannerDialog(
            onScanned = { rawValue, format ->
                onSaveProfileLoungeCode(selectedLoungeService, rawValue, BarcodeDisplayFormat.fromMlKitFormat(format))
                showProfileScanner = false
            },
            onImportUri = { uri ->
                val service = selectedLoungeService
                showProfileScanner = false
                scope.launch {
                    val document = runCatching { BarcodeCodec.decodeDocument(context, uri) }.getOrNull()
                    if (document == null || document.codes.isEmpty()) profileImportError = true
                    else profileImport = service to document
                }
            },
            onDismiss = { showProfileScanner = false },
        )
    }
    profileCodeToShow?.let { code -> AccessCodeDialog(code.service, code.rawValue, code.safeFormat) { profileCodeToShow = null } }
    if (profileImportError) {
        AlertDialog(
            onDismissRequest = { profileImportError = false },
            title = { Text(stringResource(R.string.ui_code_not_found)) },
            text = { Text(stringResource(R.string.ui_readable_file)) },
            confirmButton = { TextButton(onClick = { profileImportError = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_close)) } },
        )
    }
    profileImport?.let { (service, document) ->
        AlertDialog(
            onDismissRequest = { profileImport = null },
            title = { Text(stringResource(R.string.text_code_for_service, service)) },
            text = {
                LazyColumn(Modifier.height(240.dp)) {
                    if (document.unscannedPages > 0) {
                        item { Text(stringResource(R.string.text_unchecked_pages, document.unscannedPages)) }
                    }
                    document.codes.forEachIndexed { index, code ->
                        item {
                            TextButton(onClick = {
                                onSaveProfileLoungeCode(service, code.rawValue, code.format)
                                profileImport = null
                            }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.text_save_numbered_code, index + 1, code.format.title)) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { profileImport = null }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_cancel)) } },
        )
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let(onImportUri)
    }

    if (showImportSources) {
        ModalBottomSheet(onDismissRequest = { showImportSources = false }) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(R.string.wallet_import_title), style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = 4.dp))
                Text(
                    stringResource(R.string.wallet_import_prefer_full),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                ImportSourceRow(Icons.Outlined.AccountBalanceWallet, R.string.wallet_pick_pkpass, R.string.wallet_import_pkpass_hint) {
                    showImportSources = false
                    filePicker.launch(arrayOf("*/*"))
                }
                ImportSourceRow(Icons.Outlined.UploadFile, R.string.wallet_pick_file, R.string.wallet_import_file_hint) {
                    showImportSources = false
                    filePicker.launch(arrayOf("application/pdf", "image/*", PkPassImport.MIME_TYPE))
                }
                ImportSourceRow(Icons.Outlined.MailOutline, R.string.wallet_import_email, R.string.wallet_import_email_hint) {
                    showImportSources = false
                    showShareHelp = true
                }
                ImportSourceRow(Icons.Outlined.ImageIcon, R.string.wallet_pick_screenshot, R.string.wallet_import_screenshot_hint) {
                    showImportSources = false
                    filePicker.launch(arrayOf("image/*"))
                }
                ImportSourceRow(Icons.Outlined.QrCodeScanner, R.string.wallet_import_camera, R.string.ui_scan_hint) {
                    showImportSources = false
                    onOpenScanner()
                }
                ImportSourceRow(Icons.Outlined.Share, R.string.wallet_from_other_apps, R.string.wallet_import_share_hint) {
                    showImportSources = false
                    showShareHelp = true
                }
                if (onImportBcbpText != null) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text(
                        com.skyguard.flight.tr("Вставить строку IATA BCBP (M1… / M2…)", "Paste IATA BCBP string (M1… / M2…)"),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    androidx.compose.material3.OutlinedTextField(
                        value = bcbpDraft,
                        onValueChange = { bcbpDraft = it.take(1024) },
                        placeholder = { Text("M1IVANOV/IVAN         EABC123 SVOISTTK 0414 ...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val parsedBcbp = remember(bcbpDraft) {
                        val s = bcbpDraft.trim()
                        if (s.length >= 58 && s.startsWith("M")) com.skyguard.flight.IataBcbpParser.parse(s, source = "BCBP").takeIf { it.isIataBcbp } else null
                    }
                    if (bcbpDraft.isNotBlank()) {
                        if (parsedBcbp != null) {
                            val isPast = parsedBcbp.isCompletedForWallet(trackedFlights, now)
                            val meta = listOfNotNull(
                                parsedBcbp.flightNumber,
                                parsedBcbp.routeLabel,
                                parsedBcbp.flightDateIso,
                                if (isPast) com.skyguard.flight.tr("попадёт в Архив", "goes to Archive") else null,
                            ).joinToString(" · ")
                            Text(
                                "\u2713 " + com.skyguard.flight.tr("Готово к добавлению: ", "Ready to add: ") + meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = SkyTheme.colors.good,
                            )
                        } else {
                            Text(
                                com.skyguard.flight.tr("Строка не распознана (ожидается M1… / M2…)", "Not recognized (expected M1… / M2…)"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Button(
                        onClick = {
                            val raw = bcbpDraft.trim()
                            bcbpDraft = ""
                            showImportSources = false
                            onImportBcbpText(raw)
                        },
                        enabled = parsedBcbp != null,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(com.skyguard.flight.tr("Добавить из BCBP", "Add from BCBP")) }
                }
            }
        }
    }
    if (showLoungeSheet) {
        ModalBottomSheet(onDismissRequest = { showLoungeSheet = false }) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.ui_profile_lounge), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (profileLoungeCodes.isEmpty()) {
                    Text(
                        stringResource(R.string.wallet_lounge_sheet_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                profileLoungeCodes.forEach { loungeCode ->
                    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                showLoungeSheet = false
                                inlineCodePassId = null
                                profileCodeToShow = loungeCode
                            }, modifier = Modifier.weight(1f), shape = MaterialTheme.shapes.small) {
                                Text(stringResource(R.string.text_show_service_code, loungeCode.service))
                            }
                            IconButton(onClick = { onDeleteProfileLoungeCode(loungeCode.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = stringResource(R.string.text_delete_service_code, loungeCode.service))
                            }
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("LoungeKey", "Visa Airport Companion", "Priority Pass").forEach { service ->
                        FilterChip(selected = selectedLoungeService == service, onClick = { selectedLoungeService = service }, shape = MaterialTheme.shapes.small, label = { Text(service) })
                    }
                }
                Button(onClick = {
                    showLoungeSheet = false
                    inlineCodePassId = null
                    showProfileScanner = true
                }, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ui_add_lounge))
                }
            }
        }
    }

    if (showShareHelp) {
        AlertDialog(
            onDismissRequest = { showShareHelp = false },
            title = { Text(stringResource(R.string.wallet_from_other_apps)) },
            text = { Text(stringResource(R.string.wallet_share_help)) },
            confirmButton = { TextButton(onClick = { showShareHelp = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_close)) } },
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(contentPadding),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            ChoiceRow(
                listOf(false to com.skyguard.flight.tr("Талоны", "Passes"),
                    true to com.skyguard.flight.tr("Карты и брони", "Cards & bookings")),
                documents,
            ) { onDocumentsChange(it) }
        }
        if (documents) {
            LazyColumn(
                state = documentsState,
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "tickets_section") {
                    com.skyguard.flight.TicketsSection(
                        trackedFlights = trackedFlights,
                        onOpenFlight = onOpenFlight,
                    )
                }
                item(key = "wallet_lounge_cards") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.ui_profile_lounge),
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                            )
                            Text(
                                stringResource(R.string.wallet_lounge_sheet_hint),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = { showLoungeSheet = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(when (profileLoungeCodes.size) {
                                    0 -> stringResource(R.string.ui_add_lounge)
                                    1 -> stringResource(R.string.wallet_lounge_tile_one)
                                    else -> stringResource(R.string.wallet_lounge_tile_many, profileLoungeCodes.size)
                                })
                            }
                        }
                    }
                }
                item(key = "travel_wallet_cards") { TravelWalletSection() }
                item(key = "wallet_backup_panel") {
                    com.skyguard.flight.WalletBackupPanel(profileLoungeCodes, onRestored = onWalletRestored)
                }
            }
        } else if (passes.isEmpty()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                // Compact lounge shortcut when no boarding passes yet
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    LoungeQuickTile(
                        profileLoungeCodes = profileLoungeCodes,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { showLoungeSheet = true },
                    )
                }
                EmptyState(
                    icon = Icons.Outlined.QrCode2,
                    title = stringResource(R.string.ui_no_boarding_passes),
                    subtitle = stringResource(R.string.ui_add_pass_hint),
                    action = {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { showImportSources = true },
                                enabled = !isImporting,
                                shape = MaterialTheme.shapes.small,
                            ) {
                                if (isImporting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Outlined.UploadFile, null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.wallet_file_pdf_screenshot))
                            }
                            OutlinedButton(onClick = onOpenScanner, shape = MaterialTheme.shapes.small) {
                                Icon(Icons.Outlined.QrCodeScanner, null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.wallet_import_camera))
                            }
                        }
                    },
                )
            }
        } else {
            LazyColumn(
                state = walletListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (groups.isNotEmpty()) {
                    item(key = "wallet_deck") {
                        val fanned = stackExpanded && groups.size > 1
                        BackHandler(enabled = fanned) { stackExpanded = false }
                            Column {
                                AnimatedVisibility(fanned) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(stringResource(R.string.wallet_all_passes, groups.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        IconButton(onClick = { stackExpanded = false }) {
                                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.wallet_collapse_stack))
                                        }
                                    }
                                }
                                    val activeGroup = groups.getOrNull(activeGroupIndex) ?: groups.first()
                                    val otherGroups = groups.filter { it.first().ticket.id != activeGroup.first().ticket.id }
                                    val groupId = activeGroup.first().ticket.id
                                    WalletPassDeck(
                                        rearGroups = otherGroups.reversed(),
                                        trackedFlights = trackedFlights,
                                        expanded = fanned,
                                        onExpandedChange = { stackExpanded = it },
                                        onSelect = { id ->
                                            activeGroupId = id
                                            stackExpanded = false
                                            scope.launch { walletListState.animateScrollToItem(0) }
                                        },
                                        onOverscroll = { walletListState.dispatchRawDelta(-it) },
                                    ) {
                                        key(groupId) {
                                            val pagerScope = rememberCoroutineScope()
                                            var chosen by rememberSaveable(groupId) { mutableStateOf(groupId) }
                                            val initialPage = activeGroup.indexOfFirst { it.ticket.id == chosen }.coerceAtLeast(0)
                                            if (activeGroup.size > 1) {
                                                val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { activeGroup.size })
                                                LaunchedEffect(pagerState.currentPage, activeGroup) {
                                                    activeGroup.getOrNull(pagerState.currentPage)?.let {
                                                        chosen = it.ticket.id
                                                        if (visibleCodeId == groupId) inlineCodePassId = groupId
                                                    }
                                                }
                                                HorizontalPager(
                                                    state = pagerState,
                                                    pageSpacing = 12.dp,
                                                    verticalAlignment = Alignment.Top,
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) { page ->
                                                    val item = activeGroup[page]
                                                    val pass = item.ticket
                                                    val switch: (Int) -> Unit = { next ->
                                                        if (next in activeGroup.indices) {
                                                            pagerScope.launch { pagerState.animateScrollToPage(next) }
                                                        }
                                                    }
                                                    Column(Modifier.fillMaxWidth()) {
                                                        var segment by rememberSaveable(pass.id, item.segment) { mutableStateOf(item.segment) }
                                                        val shown = pass.forSegment(segment)
                                                        BoardingPassCard(
                                                            passengerIndex = page, passengerCount = activeGroup.size, changePassenger = switch,
                                                            pass = shown,
                                                            trackedFlight = trackedFlights.singleOrNull { it.matchesBoardingPass(shown) },
                                                            onOpenAirport = onOpenAirport,
                                                            isTrackingBusy = shown.trackingRequestKey() in busyKeys,
                                                            loadWeather = loadWeather,
                                                            inlineCodeVisible = visibleCodeId == groupId,
                                                            onToggleInlineCode = {
                                                                if (visibleCodeId == groupId) {
                                                                    inlineCodePassId = null
                                                                    onOpenFullScreen(pass, segment)
                                                                } else {
                                                                    inlineCodePassId = groupId
                                                                }
                                                            },
                                                            onShowAccessCode = { title, code ->
                                                                inlineCodePassId = null
                                                                accessCodeToShow = title to code
                                                            },
                                                            onOpenFullScreen = { inlineCodePassId = null; onOpenFullScreen(pass, segment) },
                                                            onDoubleTapFormat = { onDoubleTapFormat(pass) },
                                                            onChooseFormat = { onChooseFormat(pass.id, it) },
                                                            onTrackFlight = { onTrackFlight(shown) },
                                                            onOpenFlight = onOpenFlight,
                                                            onDelete = { onDelete(pass) },
                                                            onAttachFastTrack = { onAttachFastTrack(pass.id) },
                                                            profileLoungeCodes = profileLoungeCodes,
                                                            onAttachLoungeFromProfile = { code -> onAttachLoungeFromProfile(pass.id, code) },
                                                            onAttachLounge = { onAttachLounge(pass.id) },
                                                            segmentsHeader = { BoardingSegments(pass, segment) { segment = it } },
                                                        )
                                                        if (pass.canArchive(now, trackedFlights) { code ->
                                                            AviationRegistry.findAirport(code)?.timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
                                                        }) {
                                                            TextButton(onClick = { onSetArchived(pass, true) }, shape = MaterialTheme.shapes.small) {
                                                                Text(stringResource(R.string.wallet_archive_pass))
                                                            }
                                                        }
                                                    }
                                                }
                                            } else {
                                                val item = activeGroup.first()
                                                val pass = item.ticket
                                                Column(Modifier.fillMaxWidth()) {
                                                    var segment by rememberSaveable(pass.id, item.segment) { mutableStateOf(item.segment) }
                                                    val shown = pass.forSegment(segment)
                                                    BoardingPassCard(
                                                        passengerIndex = 0, passengerCount = 1, changePassenger = {},
                                                        pass = shown,
                                                        trackedFlight = trackedFlights.singleOrNull { it.matchesBoardingPass(shown) },
                                                        onOpenAirport = onOpenAirport,
                                                        isTrackingBusy = shown.trackingRequestKey() in busyKeys,
                                                        loadWeather = loadWeather,
                                                        inlineCodeVisible = visibleCodeId == groupId,
                                                        onToggleInlineCode = {
                                                            if (visibleCodeId == groupId) {
                                                                inlineCodePassId = null
                                                                onOpenFullScreen(pass, segment)
                                                            } else {
                                                                inlineCodePassId = groupId
                                                            }
                                                        },
                                                        onShowAccessCode = { title, code ->
                                                            inlineCodePassId = null
                                                            accessCodeToShow = title to code
                                                        },
                                                        onOpenFullScreen = { inlineCodePassId = null; onOpenFullScreen(pass, segment) },
                                                        onDoubleTapFormat = { onDoubleTapFormat(pass) },
                                                        onChooseFormat = { onChooseFormat(pass.id, it) },
                                                        onTrackFlight = { onTrackFlight(shown) },
                                                        onOpenFlight = onOpenFlight,
                                                        onDelete = { onDelete(pass) },
                                                        onAttachFastTrack = { onAttachFastTrack(pass.id) },
                                                        profileLoungeCodes = profileLoungeCodes,
                                                        onAttachLoungeFromProfile = { code -> onAttachLoungeFromProfile(pass.id, code) },
                                                        onAttachLounge = { onAttachLounge(pass.id) },
                                                        segmentsHeader = { BoardingSegments(pass, segment) { segment = it } },
                                                    )
                                                    if (pass.canArchive(now, trackedFlights) { code ->
                                                        AviationRegistry.findAirport(code)?.timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
                                                    }) {
                                                        TextButton(onClick = { onSetArchived(pass, true) }, shape = MaterialTheme.shapes.small) {
                                                            Text(stringResource(R.string.wallet_archive_pass))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    // Two-column Google Wallet quick tiles right beneath the active card
                                    val nextGroup = otherGroups.firstOrNull()
                                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        if (nextGroup != null) {
                                            NextFlightQuickTile(
                                                group = nextGroup,
                                                trackedFlights = trackedFlights,
                                                totalOthers = otherGroups.size,
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    if (otherGroups.size > 1) stackExpanded = true
                                                    else activeGroupId = nextGroup.first().ticket.id
                                                },
                                            )
                                        } else {
                                            Surface(
                                                onClick = { showImportSources = true },
                                                shape = MaterialTheme.shapes.small,
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                modifier = Modifier.weight(1f).heightIn(min = 78.dp),
                                            ) {
                                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text(stringResource(R.string.wallet_add_pass_short), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                                    Text(stringResource(R.string.wallet_add_pass_formats), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                        LoungeQuickTile(
                                            profileLoungeCodes = profileLoungeCodes,
                                            modifier = Modifier.weight(1f),
                                            onClick = { showLoungeSheet = true },
                                        )
                                    }
                            }
                    }
                }
                item(key = "wallet_import_actions") {
                    FlowRow(
                        maxItemsInEachRow = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.3f) 1 else 2,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = { inlineCodePassId = null; showImportSources = true },
                            enabled = !isImporting,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1.25f).semantics(mergeDescendants = true) {},
                        ) {
                            if (isImporting) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.wallet_file_pdf_screenshot))
                        }
                        FilledTonalButton(
                            onClick = onOpenScanner,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                        ) {
                            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ui_scan))
                        }
                    }
                }
                if (archivedPasses.isNotEmpty()) {
                    item {
                        OutlinedButton(onClick = { showArchive = !showArchive }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
                            Text(stringResource(R.string.wallet_archive_count, archivedPasses.size))
                            Spacer(Modifier.width(8.dp))
                            Icon(if (showArchive) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                        }
                    }
                    if (showArchive) {
                        item(key = "archive_visa_pdf_row") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { showVisaPdfDialog = true },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text(com.skyguard.flight.tr("Собрать PDF для визы", "Export Visa PDF"))
                                }
                                if (visaPdfStatus.isNotBlank()) {
                                    Text(visaPdfStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        val grouped = archivedPasses
                            .sortedByDescending { it.flightDateIso.orEmpty() }
                            .groupBy { it.flightDateIso?.take(4)?.takeIf { y -> y.length == 4 && y.all(Char::isDigit) } ?: "" }
                        grouped.forEach { (year, items) ->
                            item(key = "archive_year_$year") {
                                Text(
                                    if (year.isNotBlank()) year else com.skyguard.flight.tr("Без даты", "No date"),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                                )
                            }
                            items.forEach { pass ->
                                item(key = pass.id) {
                                    ArchivedBoardingPassCard(
                                        pass,
                                        isGuest = pass.id in guestPassIds,
                                        canRestore = pass.archivedAt != null && !pass.isCompletedForWallet(trackedFlights, now),
                                        onOpen = { inlineCodePassId = null; onOpenFullScreen(pass, 0) },
                                        onToggleGuest = { guestPassIds = com.skyguard.flight.GuestPassStore.toggle(context, pass.id) },
                                        onRestore = { onSetArchived(pass, false) },
                                        onDelete = { onDelete(pass) },
                                    )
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
internal fun walletAirport(code: String?): AirportEntry? {
    val context = LocalContext.current
    val revision by AviationRegistry.airportRevision.collectAsStateWithLifecycle()
    val registered = remember(code, revision) { AviationRegistry.findAirport(code) }
    val curated by key(code) {
        produceState<AirportEntry?>(null, registered) {
            value = if (registered == null && code != null) withContext(Dispatchers.IO) {
                runCatching { AirportSnapshot.findCuratedAirport(context, code) }.getOrNull()
            } else null
        }
    }
    return registered ?: curated
}

@Composable
internal fun BoardingPassRoute(
    pass: BoardingPass,
    flight: TrackedFlight?,
    onOpenAirport: (AirportEntry) -> Unit,
    loadWeather: suspend (AirportEntry, String?, Boolean) -> BoardingAirportWeather?,
    includeCurrent: Boolean = false,
) {
    val from = walletAirport(pass.fromIata)
    val to = walletAirport(pass.toIata)
    if (from == null && to == null) return
    val departureDate = pass.flightDateIso
    val fromZone = from?.timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    val arrivalZoneId = to?.timeZoneId ?: flight?.arrival?.effectiveTimeZoneId
    val toZone = arrivalZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    val arrivalInstant = flight?.arrival?.bestInstant ?: pass.pkPassFlightFields?.arrivalInstantIso?.let {
        runCatching { Instant.parse(it) }.getOrNull()
    }
    val localArrival = toZone?.let { zone -> arrivalInstant?.atZone(zone) }
    val arrivalDate = localArrival?.toLocalDate()?.toString() ?: flight?.arrival?.let {
        airportLocalDate(it.actual, it.actualUtc, arrivalZoneId)
            ?: airportLocalDate(it.revised, it.revisedUtc, arrivalZoneId)
            ?: it.scheduledDate
    }
    val referenceInstant = arrivalInstant ?: flight?.departure?.bestInstant ?: departureDate?.let { date ->
        fromZone?.let { zone -> runCatching { LocalDate.parse(date).atTime(12, 0).atZone(zone).toInstant() }.getOrNull() }
    }
    val timeDifference = if (fromZone != null && toZone != null && referenceInstant != null) {
        airportTimeDifferenceMinutes(fromZone, toZone, referenceInstant)
    } else null
    val departureSun = solarTimes(from, departureDate)
    val arrivalSun = solarTimes(to, arrivalDate ?: departureDate)
    val departureDaylight = departureSun?.daylightMinutes
    val arrivalDaylight = arrivalSun?.daylightMinutes
    val forecastHour = sourceClock() / 3_600_000L
    val departureWeather = routeWeather(from, departureDate, includeCurrent, forecastHour, loadWeather)
    val arrivalWeather = routeWeather(to, arrivalDate, includeCurrent, forecastHour, loadWeather)
    val locale = LocalContext.current.uiLocale()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (flight != null && (flight.arrWeather != null || !flight.arrivalOutlook.isNullOrEmpty())) {
            FlightWeatherCard(flight = flight, now = sourceClock(), onOpenAirport = onOpenAirport)
        } else if (to != null) {
            // Unified arrival weather card with 5-hour temperature/precip curve, daylight bar,
            // and a single compact departure summary row right inside the card (no 2-column text table).
            val arrPoints = remember(arrivalWeather, arrivalDate, departureDate, localArrival) {
                buildArrivalHourlyPoints(arrivalWeather?.hourly, arrivalDate ?: departureDate, localArrival?.hour)
            }
            val arrCity = to.displayCity(locale)
            val arrTemp = arrivalWeather?.current?.temperature?.takeIf(Double::isFinite)?.let { kotlin.math.round(it).toInt() }
                ?: arrivalWeather?.forecast?.tempMax
            val arrTempText = arrTemp?.let { "${if (it > 0) "+$it" else "$it"}°" }
                ?: arrivalWeather?.forecast?.let { f ->
                    listOfNotNull(f.tempMin?.let { "$it°" }, f.tempMax?.let { "$it°" }).joinToString("…").ifBlank { "—" }
                } ?: "—"
            val arrCode = arrivalWeather?.current?.weatherCode ?: arrivalWeather?.forecast?.weatherCode
            val arrGlyph = arrCode?.let(com.skyguard.flight.WuWeatherUtils::weatherCodeToGlyph)
                ?: arrivalWeather?.forecast?.glyph?.takeIf { it != "—" }
            val arrDesc = arrCode?.let(com.skyguard.flight.WuWeatherUtils::weatherCodeLabel)
                ?: arrivalWeather?.forecast?.description
            val arrWind = arrivalWeather?.current?.windSpeed?.takeIf(Double::isFinite)?.let { kotlin.math.round(it).toInt() }
                ?: arrivalWeather?.forecast?.gustMs

            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenAirport(to) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = listOfNotNull(arrCity.takeIf(String::isNotBlank), to.iata).joinToString(" · "),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = SkyTheme.colors.heading,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = listOfNotNull(
                                com.skyguard.flight.tr("Погода прилёта", "Arrival weather"),
                                localArrival?.toLocalTime()?.toString()?.take(5),
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = SkyTheme.colors.muted,
                        )
                    }
                    TextButton(onClick = { onOpenAirport(to) }, shape = MaterialTheme.shapes.small) {
                        Text(com.skyguard.flight.tr("Детали", "Details") + " ›")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(arrTempText, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = SkyTheme.colors.heading)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (!arrDesc.isNullOrBlank()) {
                            Text(arrDesc, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = SkyTheme.colors.heading)
                        }
                        val meta = listOfNotNull(
                            arrivalWeather?.forecast?.let { f ->
                                if (f.tempMin != null && f.tempMax != null) "${f.tempMin}° / ${f.tempMax}°" else null
                            },
                            arrWind?.let { stringResource(R.string.wind321, it) },
                            arrivalWeather?.forecast?.precipChance?.takeIf { it > 0 }?.let { "$it%" },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                        }
                    }
                    if (!arrGlyph.isNullOrBlank()) Text(arrGlyph, fontSize = 28.sp)
                }
                if (arrPoints.size >= 2) {
                    HourlyOutlookStrip(arrPoints)
                    OutlookCurveChart(arrPoints)
                }
                DaylightTimelineBar(
                    iata = to.iata,
                    timeZoneId = arrivalZoneId,
                    latitude = to.lat,
                    longitude = to.lon,
                    highlightTime = localArrival?.toLocalTime(),
                    highlightLabel = localArrival?.toLocalTime()?.toString()?.take(5),
                )
                if (from != null) {
                    val depTemp = departureWeather?.current?.temperature?.takeIf(Double::isFinite)?.let { kotlin.math.round(it).toInt() }
                        ?: departureWeather?.forecast?.tempMax
                    val depCode = departureWeather?.current?.weatherCode ?: departureWeather?.forecast?.weatherCode
                    val depGlyph = depCode?.let(com.skyguard.flight.WuWeatherUtils::weatherCodeToGlyph)
                        ?: departureWeather?.forecast?.glyph?.takeIf { it != "—" }
                    val depDesc = depCode?.let(com.skyguard.flight.WuWeatherUtils::weatherCodeLabel)
                        ?: departureWeather?.forecast?.description
                    val depSummary = listOfNotNull(
                        depGlyph,
                        depTemp?.let { "${if (it > 0) "+$it" else "$it"}°C" },
                        depDesc,
                    ).joinToString(" · ")
                    Surface(
                        onClick = { onOpenAirport(from) },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = listOfNotNull(
                                    com.skyguard.flight.tr("Вылет", "Departure") + " · " + from.iata,
                                    depSummary.ifBlank { null },
                                ).joinToString(": "),
                                style = MaterialTheme.typography.bodySmall,
                                color = SkyTheme.colors.heading,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text("›", style = MaterialTheme.typography.bodySmall, color = SkyTheme.colors.muted)
                        }
                    }
                }
            }
        }
        if (departureDaylight != null && arrivalDaylight != null) {
            val difference = arrivalDaylight - departureDaylight
            val dateLabel = if (arrivalDate != null && arrivalDate != departureDate) {
                "${uiDate(departureDate)} → ${uiDate(arrivalDate)}"
            } else uiDate(departureDate).orEmpty()
            val comparison = when {
                difference > 0 -> stringResource(R.string.wallet_daylight_longer, uiDuration(difference))
                difference < 0 -> stringResource(R.string.wallet_daylight_shorter, uiDuration(-difference))
                else -> stringResource(R.string.wallet_daylight_equal)
            }
            Text("$dateLabel · $comparison", style = MaterialTheme.typography.labelSmall)
        }
        if (timeDifference != null && to != null) {
            val city = to.displayCity(locale)
            val timeLabel = when {
                timeDifference > 0 -> stringResource(R.string.wallet_arrival_clock_ahead, city, uiDuration(timeDifference))
                timeDifference < 0 -> stringResource(R.string.wallet_arrival_clock_behind, city, uiDuration(-timeDifference))
                else -> stringResource(R.string.wallet_arrival_clock_equal)
            }
            Text(timeLabel, style = MaterialTheme.typography.labelSmall)
        }
        if (arrivalInstant != null && localArrival != null) {
            arrivalWeather?.atArrival(arrivalInstant)?.let { hourly ->
                val summary = listOfNotNull(
                    hourly.temperature?.let { "$it °C" },
                    hourly.rainProbability?.let { stringResource(R.string.sg_rain, it) },
                ).joinToString(" · ")
                Text(stringResource(R.string.sg_arrival_weather,
                    localArrival.toLocalTime().toString().take(5), summary),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        if (localArrival != null && arrivalSun != null) {
            val daylightLeft = AirportSunCalculator.daylightAfterArrivalMinutes(localArrival, arrivalSun)
            if (daylightLeft != null) {
                val date = uiDate(arrivalDate) ?: localArrival.toLocalDate().toString()
                val time = localArrival.toLocalTime().toString().take(5)
                val daylightLabel = if (daylightLeft == 0) {
                    stringResource(R.string.wallet_arrival_after_sunset, date, time)
                } else {
                    stringResource(R.string.wallet_arrival_daylight_remaining, date, time, uiDuration(daylightLeft))
                }
                Text(daylightLabel, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (departureWeather != null || arrivalWeather != null) {
            val uriHandler = LocalUriHandler.current
            Text(stringResource(R.string.open_meteo_attribution),
                Modifier.clickable { runCatching { uriHandler.openUri("https://open-meteo.com/") } },
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BoardingRouteConditions(conditions: BoardingAirportWeather?, sun: AirportSunTimes?) {
    val style = MaterialTheme.typography.labelSmall
    val current = conditions?.current
    if (current != null) {
        val temperature = current.temperature?.takeIf(Double::isFinite)?.roundToInt()?.let { "$it °C" }
        val glyph = current.weatherCode?.let(WuWeatherUtils::weatherCodeToGlyph)
        val now = listOfNotNull(glyph, temperature).joinToString(" ")
        if (now.isNotBlank()) {
            Text(stringResource(R.string.wallet_weather_now, now), style = style, fontWeight = FontWeight.SemiBold)
        }
        current.precipitation?.takeIf { it.isFinite() && it > 0 }?.let {
            val amount = String.format(LocalContext.current.uiLocale(), "%.1f", it)
            Text("💧 " + stringResource(R.string.wallet_current_precipitation, amount), style = style)
        }
    }
    val weather = conditions?.forecast
    val temperatures = listOfNotNull(weather?.tempMin, weather?.tempMax).distinct().joinToString("…")
    if (temperatures.isNotEmpty()) {
        val label = "${weather?.glyph.orEmpty()} $temperatures °C"
        Text(if (current != null) stringResource(R.string.wallet_weather_forecast, label) else label, style = style)
    }
    val condition = when (weather?.weatherCode) {
        0, 1 -> R.string.wallet_weather_clear
        2, 3 -> R.string.wallet_weather_cloudy
        45, 48 -> R.string.wallet_weather_fog
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> R.string.wallet_weather_rain
        71, 73, 75, 77, 85, 86 -> R.string.wallet_weather_snow
        95, 96, 99 -> R.string.wallet_weather_thunder
        else -> null
    }
    condition?.let { Text(stringResource(it), style = style) }
    weather?.precipChance?.takeIf { it in 0..100 }?.let {
        Text(stringResource(R.string.wallet_precipitation_probability, it), style = style)
    }
    sun?.daylightMinutes?.let {
        Text(stringResource(R.string.text_daylight, uiDuration(it)), style = style)
    }
    if (sun?.sunrise != null || sun?.sunset != null) BoardingSunTimes(sun)
}

@Composable
private fun BoardingSunTimes(sun: AirportSunTimes) {
    val rise = sun.sunrise?.toString()?.take(5)
    val set = sun.sunset?.toString()?.take(5)
    val description = listOfNotNull(
        rise?.let { stringResource(R.string.wallet_sunrise_clock, it) },
        set?.let { stringResource(R.string.wallet_sunset_clock, it) },
    ).joinToString(", ")
    Text(
        listOfNotNull(rise?.let { "$it ↑" }, "☀", set?.let { "↓ $it" }).joinToString(" "),
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        style = MaterialTheme.typography.labelSmall,
    )
}

private fun solarTimes(airport: AirportEntry?, isoDate: String?): AirportSunTimes? {
    if (airport == null || isoDate == null) return null
    val date = runCatching { LocalDate.parse(isoDate) }.getOrNull() ?: return null
    val timeZone = airport.timeZoneId
    val times = AirportSunCalculator.forDate(airport.lat, airport.lon, date, timeZone ?: "UTC")
    return if (timeZone != null) times else times.copy(sunrise = null, sunset = null)
}

@Composable
private fun routeWeather(
    airport: AirportEntry?,
    date: String?,
    includeCurrent: Boolean,
    forecastHour: Long,
    loadWeather: suspend (AirportEntry, String?, Boolean) -> BoardingAirportWeather?,
): BoardingAirportWeather? {
    val weather by key(airport, date, includeCurrent) {
        produceState<BoardingAirportWeather?>(null, forecastHour) {
            if (airport != null && (date != null || includeCurrent)) value = loadWeather(airport, date, includeCurrent)
        }
    }
    return weather
}

@Composable
private fun VisaPdfExportDialog(
    passes: List<BoardingPass>,
    guestIds: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onExport: (List<BoardingPass>) -> Unit,
) {
    val sorted = remember(passes) { passes.sortedByDescending { it.flightDateIso.orEmpty() } }
    val years = remember(sorted) {
        sorted.mapNotNull { it.flightDateIso?.take(4)?.takeIf { y -> y.length == 4 && y.all(Char::isDigit) } }
            .distinct()
            .sortedDescending()
    }
    var selectedYear by remember { mutableStateOf("") }
    val visible = remember(sorted, selectedYear) {
        if (selectedYear.isBlank()) sorted else sorted.filter { it.flightDateIso?.startsWith(selectedYear) == true }
    }
    var excludedIds by remember(selectedYear, guestIds) { mutableStateOf(guestIds) }
    val chosen = remember(visible, excludedIds) { visible.filterNot { it.id in excludedIds } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(com.skyguard.flight.tr("PDF для визы", "Visa PDF export")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    com.skyguard.flight.tr(
                        "Выберите период и талоны. Файл формируется на устройстве и никуда не отправляется.",
                        "Choose a period and boarding passes. The PDF is generated offline on your device.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (years.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = selectedYear.isBlank(),
                            onClick = { selectedYear = "" },
                            shape = MaterialTheme.shapes.small,
                            label = { Text(com.skyguard.flight.tr("Все (%1\$s)", "All (%1\$s)").format(java.util.Locale.ROOT, sorted.size)) },
                        )
                        years.forEach { y ->
                            val count = sorted.count { it.flightDateIso?.startsWith(y) == true }
                            FilterChip(
                                selected = selectedYear == y,
                                onClick = { selectedYear = y },
                                shape = MaterialTheme.shapes.small,
                                label = { Text("$y ($count)") },
                            )
                        }
                    }
                }
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(visible.size, key = { visible[it].id }) { idx ->
                        val pass = visible[idx]
                        val checked = pass.id !in excludedIds
                        val route = pass.routeLabel ?: "—"
                        val dateText = uiDate(pass.flightDateIso) ?: pass.flightDateIso.orEmpty()
                        val meta = listOfNotNull(pass.flightNumber?.takeIf(String::isNotBlank), dateText.takeIf(String::isNotBlank)).joinToString(" · ")
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                excludedIds = if (checked) excludedIds + pass.id else excludedIds - pass.id
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { on ->
                                    excludedIds = if (on) excludedIds - pass.id else excludedIds + pass.id
                                },
                            )
                            Column(Modifier.weight(1f)) {
                                Text(route, fontWeight = FontWeight.SemiBold)
                                if (meta.isNotBlank()) {
                                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onExport(chosen) },
                enabled = chosen.isNotEmpty(),
                shape = MaterialTheme.shapes.small,
            ) {
                Text(com.skyguard.flight.tr("Сохранить PDF (%1\$s)", "Save PDF (%1\$s)").format(java.util.Locale.ROOT, chosen.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.ui_cancel))
            }
        },
    )
}

@Composable
private fun ArchivedBoardingPassCard(
    pass: BoardingPass,
    isGuest: Boolean = false,
    canRestore: Boolean,
    onOpen: () -> Unit,
    onToggleGuest: () -> Unit = {},
    onRestore: () -> Unit,
    onDelete: () -> Unit,
) {
    val locale = LocalContext.current.uiLocale()
    val fromCity = walletAirport(pass.fromIata)?.displayCity(locale)
    val toCity = walletAirport(pass.toIata)?.displayCity(locale)
    val cities = listOfNotNull(
        pass.fromIata?.let { code -> fromCity?.let { "$it ($code)" } ?: code },
        pass.toIata?.let { code -> toCity?.let { "$it ($code)" } ?: code },
    ).joinToString(" → ")
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(pass.flightNumber, uiDate(pass.flightDateIso)).joinToString(" · ")
                        .ifBlank { stringResource(R.string.ui_boarding_pass) },
                    style = MaterialTheme.typography.titleSmall,
                )
                if (cities.isNotBlank()) Text(cities, style = MaterialTheme.typography.bodyMedium)
                com.skyguard.flight.normalizedBcbpPassengerName(pass.passengerName)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = onToggleGuest,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            if (isGuest) com.skyguard.flight.tr("Чужой талон ✓", "Guest pass ✓")
                            else com.skyguard.flight.tr("Пометить как чужой", "Mark as guest"),
                            color = if (isGuest) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (canRestore) {
                        TextButton(
                            onClick = onRestore,
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                            shape = MaterialTheme.shapes.small,
                        ) { Text(stringResource(R.string.wallet_restore_pass)) }
                    }
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.ui_delete_pass),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun BoardingPassCard(
    passengerIndex: Int, passengerCount: Int, changePassenger: (Int) -> Unit,
    pass: BoardingPass,
    trackedFlight: TrackedFlight?,
    onOpenAirport: (AirportEntry) -> Unit,
    isTrackingBusy: Boolean,
    loadWeather: suspend (AirportEntry, String?, Boolean) -> BoardingAirportWeather?,
    inlineCodeVisible: Boolean,
    onToggleInlineCode: () -> Unit,
    onShowAccessCode: (String, DecodedBarcode) -> Unit,
    onOpenFullScreen: () -> Unit,
    onDoubleTapFormat: () -> Unit,
    onChooseFormat: (BarcodeDisplayFormat) -> Unit,
    onTrackFlight: () -> Unit,
    onOpenFlight: ((TrackedFlight) -> Unit)? = null,
    onDelete: () -> Unit,
    onAttachFastTrack: () -> Unit,
    profileLoungeCodes: List<ProfileLoungeCode>,
    onAttachLoungeFromProfile: (ProfileLoungeCode) -> Unit,
    onAttachLounge: () -> Unit,
    segmentsHeader: (@Composable () -> Unit)? = null,
) {
    var showExtraInfo by rememberSaveable(pass.id) { mutableStateOf(false) }
    var routeOpen by rememberSaveable(pass.id) { mutableStateOf(false) }
    var accessOpen by rememberSaveable(pass.id) { mutableStateOf(false) }
    var revealedAccessCode by remember(pass.id) { mutableStateOf<String?>(null) }
    val trackingActive = trackedFlight != null
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BoardingPassFace(
            passengerIndex, passengerCount, changePassenger,
            pass = pass,
            trackedFlight = trackedFlight,
        ) {
            BarcodePreviewBox(
                rawValue = pass.rawValue,
                format = pass.safeDisplayFormat,
                encoding = pass.pkPassEncoding ?: "UTF-8",
                onTap = onToggleInlineCode,
                onDoubleTap = onDoubleTapFormat,
                scannable = inlineCodeVisible,
                compactFrame = true,
                opensFullScreen = inlineCodeVisible,
                originalFormat = pass.safeOriginalFormat,
            )
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                segmentsHeader?.invoke()
                Button(
                    onClick = onOpenFullScreen,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.Fullscreen, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.wallet_open_full_pass))
                }
                PassControls(pass, trackedFlight)
            PassInfoRows(pass, trackedFlight)
            MetroFold(stringResource(R.string.weather321), routeOpen) { routeOpen = !routeOpen }
            if (routeOpen) BoardingPassRoute(pass, trackedFlight, onOpenAirport, loadWeather)
            MetroFold(stringResource(R.string.access322), accessOpen, accessSummary(pass)) {
                accessOpen = !accessOpen
                if (!accessOpen) revealedAccessCode = null
            }
            if (accessOpen) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PassAccessButton(
                    title = "Fast Track",
                    code = pass.fastTrackCode?.takeIf { it.isNotBlank() },
                    format = pass.safeFastTrackFormat,
                    revealed = revealedAccessCode == "fast_track",
                    modifier = Modifier.weight(1f),
                    onAttach = onAttachFastTrack,
                    onToggleReveal = { revealedAccessCode = if (revealedAccessCode == "fast_track") null else "fast_track" },
                    onOpenLarge = { onShowAccessCode("Fast Track", DecodedBarcode(pass.fastTrackCode.orEmpty(), pass.safeFastTrackFormat)) },
                )
                PassAccessButton(
                    title = "Lounge",
                    code = pass.loungeAccessCode?.takeIf { it.isNotBlank() },
                    format = pass.safeLoungeFormat,
                    revealed = revealedAccessCode == "lounge",
                    modifier = Modifier.weight(1f),
                    onAttach = onAttachLounge,
                    onToggleReveal = { revealedAccessCode = if (revealedAccessCode == "lounge") null else "lounge" },
                    onOpenLarge = { onShowAccessCode(pass.loungeProvider ?: "Lounge", DecodedBarcode(pass.loungeAccessCode.orEmpty(), pass.safeLoungeFormat)) },
                )
            }
            if (profileLoungeCodes.isNotEmpty()) {
                Text(stringResource(R.string.ui_attach_saved_code), style = MaterialTheme.typography.labelSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    profileLoungeCodes.forEach { profileCode ->
                        FilterChip(
                            selected = pass.loungeProvider == profileCode.service && pass.loungeAccessCode == profileCode.rawValue,
                            onClick = { onAttachLoungeFromProfile(profileCode) },
                            shape = MaterialTheme.shapes.small,
                            label = { Text(profileCode.service) },
                        )
                    }
                }
            }

            }
            MetroFold(stringResource(R.string.ui_extra_details), showExtraInfo) { showExtraInfo = !showExtraInfo }
            if (showExtraInfo) PassDocumentRows(pass)
            PassEnrichmentSection(pass, trackedFlight)
            BaggageSection(pass, trackedFlight)
            if (!pass.previousFlightNumber.isNullOrBlank() || !pass.previousRoute.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.ui_previous_flight) + listOfNotNull(pass.previousFlightNumber, pass.previousRoute).joinToString(" "),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.text_bcbp_original_format, LocalContext.current.localizedPassSource(pass), pass.safeOriginalFormat.title),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = pass.safeDisplayFormat.title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!pass.flightNumber.isNullOrBlank()) {
                    FilledTonalButton(
                        onClick = {
                            if (trackingActive && trackedFlight != null && onOpenFlight != null) onOpenFlight(trackedFlight)
                            else onTrackFlight()
                        },
                        enabled = !isTrackingBusy && (!trackingActive || (trackedFlight != null && onOpenFlight != null)),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (trackingActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            contentColor = if (trackingActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        if (isTrackingBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.FlightTakeoff, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (trackingActive) stringResource(R.string.ui_tracking_active) else stringResource(R.string.ui_tracking_inactive))
                    }
                }

            }
            TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
                Icon(Icons.Outlined.DeleteOutline, null, tint = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.ui_delete_pass), color = MaterialTheme.colorScheme.error)
            }
            }
        }
    }
}

@Composable
internal fun BoardingSegments(pass: BoardingPass, selected: Int, onSelect: (Int) -> Unit) {
    val segments = pass.segments.orEmpty()
    if (segments.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            segments.forEachIndexed { index, leg ->
                FilterChip(
                    selected = index == selected,
                    onClick = { onSelect(index) },
                    shape = MaterialTheme.shapes.small,
                    label = { Text(listOfNotNull(leg.flightNumber, leg.fromIata, leg.toIata).joinToString(" · ")) },
                )
            }
        }
    }
    if ((pass.encodedSegmentCount ?: 0) > segments.size) {
        Text(stringResource(R.string.ui_partial_bcbp), style = MaterialTheme.typography.bodySmall)
    }
}

/** Талон со скруглёнными углами и двумя вырезами на линии отрыва. */
private class TicketShape(private val notchY: Float?) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val corner = with(density) { 18.dp.toPx() }
        val card = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(corner))) }
        if (notchY == null) return Outline.Generic(card)
        val radius = with(density) { 8.dp.toPx() }
        val notches = Path().apply {
            addOval(Rect(Offset(0f, notchY), radius))
            addOval(Rect(Offset(size.width, notchY), radius))
        }
        return Outline.Generic(Path.combine(PathOperation.Difference, card, notches))
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun BoardingPassFace(
    passengerIndex: Int, passengerCount: Int, changePassenger: (Int) -> Unit,
    pass: BoardingPass,
    trackedFlight: TrackedFlight?,
    code: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val locale = context.uiLocale()
    val from = walletAirport(pass.fromIata)
    val to = walletAirport(pass.toIata)
    val issued = pass.pkPassFlightFields
    val carrierCode = pass.displayCarrierCode()
    val palette by AviationRegistry.airlineBrandAccents.collectAsStateWithLifecycle()
    val suppliedName = issued?.carrierName ?: trackedFlight?.airlineName
    val brandCode = com.skyguard.flight.boardingBrand(carrierCode, suppliedName)
    val colors = carrierPalette(brandCode, suppliedName)
    val ambiguous = carrierCode?.trim()?.uppercase() in setOf("4O", "MNE")
    val brand = (colors?.primary ?: AviationRegistry.airlineBrandColor(brandCode, palette)
        ?.takeUnless { ambiguous })?.let { Color(it) }
    val scheme = MaterialTheme.colorScheme
    val background = brand ?: scheme.primaryContainer
    val foreground = if (brand == null) scheme.onPrimaryContainer
        else if (com.skyguard.flight.isLightBrandSurface(background, colors?.gradient?.map(::Color).orEmpty())) com.skyguard.flight.BrandDarkInk else Color.White
    val liveryPattern = remember(brandCode, colors?.wordmark, foreground) {
        com.skyguard.flight.liveryPatternFor(brandCode, colors?.wordmark == true, foreground)
    }
    val accent = colors?.let { Color(it.accent) }
    val numberBackground = accent?.takeIf { brandCode == "W6" }
    val heading = accent?.takeIf {
        val a = it.luminance() + 0.05f
        val b = background.luminance() + 0.05f
        maxOf(a, b) / minOf(a, b) >= 4.5f
    } ?: foreground
    val carrier = if (ambiguous) com.skyguard.flight.internationalName(suppliedName, "Air Montenegro".takeIf { colors != null }, carrierCode)
        else if (com.skyguard.flight.FlightIdentity.rossiyaLeg(pass.flightNumber) != null)
            com.skyguard.flight.rossiyaDisplayName(locale)
        else com.skyguard.flight.carrierLabel(carrierCode, suppliedName)
    val baggageBadge = com.skyguard.flight.localizedBaggageAllowance(pass.baggageInfo, locale).takeUnless { pass.baggageInfo.isNullOrBlank() }
    val badges = listOfNotNull(issued?.membershipStatus, issued?.priorityStatus, issued?.fareClass ?: context.localizedCabin(pass), baggageBadge)
        .distinct()
    val boardingDisplay = issued?.boardingTime ?: trackedFlight
        ?.takeUnless { it.status?.isFinal == true || it.hasDeparted(System.currentTimeMillis()) }
        ?.let { flight ->
            val zone = flight.departure?.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
                ?: return@let null
            val depInstant = flight.departure?.expectedInstant ?: flight.departure?.scheduledInstant ?: return@let null
            val leadMinutes = flight.estimatedBoardingStartMinutes()
            val startInstant = depInstant.minusSeconds(leadMinutes * 60L)
            "≈" + DateTimeFormatter.ofPattern("HH:mm").format(startInstant.atZone(zone))
        }
    val confirmedWindowSeat = remember(pass.seat, trackedFlight?.effectiveAircraftModel) {
        pass.seat?.let { com.skyguard.flight.SeatHint.isConfirmedWindowSeat(it, trackedFlight?.effectiveAircraftModel) } == true
    }
    val fields = listOfNotNull(
        boardingDisplay?.let { R.string.wallet_boarding_time to it },
        (trackedFlight?.departure?.displayTerminal ?: issued?.departureTerminal)?.let { R.string.ui_terminal to it },
        (trackedFlight?.departure?.displayGate ?: issued?.departureGate)?.let { R.string.ui_gate to it },
        issued?.boardingGroup?.let { R.string.wallet_boarding_group to it },
        pass.seat?.let { seat -> R.string.ui_seat to seat },
    )
    val headerBrush = remember(colors) { colors?.headerBrush() }
    val foilSweep = remember(pass.id) { androidx.compose.animation.core.Animatable(-0.5f) }
    LaunchedEffect(pass.id) {
        val scale = runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
        if (scale > 0f && (headerBrush != null || brand != null)) {
            foilSweep.animateTo(
                1.5f,
                animationSpec = androidx.compose.animation.core.tween(
                    durationMillis = 1400,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing,
                ),
            )
        }
    }
    var notchY by remember { mutableStateOf<Float?>(null) }
    var invertLogo by rememberSaveable(pass.id) { mutableStateOf(false) }
    val passShape = remember(notchY) { TicketShape(notchY) }
    val defaultKnockout = colors?.knockoutLogo ?: false
    val effectiveKnockout = if (invertLogo) !defaultKnockout else defaultKnockout
    val logoOnBrand = if (invertLogo && colors?.mark != null) {
        if (heading.luminance() > 0.5f) Color.Black else Color.White
    } else heading
    CompositionLocalProvider(LocalContentColor provides foreground) {
        Box(
            Modifier.fillMaxWidth()
                .shadow(elevation = 10.dp, shape = passShape)
                .clip(passShape)
                .drawWithContent {
                    drawContent()
                    // The ticket outline clips the stripe at the corners and the tear notch.
                    if (numberBackground == null && accent != null && accent != foreground) {
                        drawRect(color = accent, topLeft = Offset.Zero, size = Size(4.dp.toPx(), size.height))
                    }
                }
                // Фирменный градиент идёт через весь талон, а не только по шапке.
                .then(if (headerBrush != null) Modifier.background(headerBrush) else Modifier.background(background))
                .drawBehind {
                    // 1. Subtle radial metallic sheen at upper-right
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.04f), Color.Transparent),
                            center = Offset(size.width * 0.92f, size.height * 0.06f),
                            radius = size.width * 0.85f,
                        ),
                    )
                    // 1b. Flagship livery vector patterns (Penpot renders_205 fidelity, lower safe zone)
                    when (liveryPattern.kind) {
                        com.skyguard.flight.LiveryPatternKind.BA_UNION_JACK -> {
                            val cx = size.width * 0.78f
                            val cy = size.height * 0.78f
                            val r = size.width * 0.42f
                            drawLine(liveryPattern.c1.copy(alpha = 0.09f), Offset(cx - r, cy - r * 0.6f), Offset(cx + r, cy + r * 0.6f), strokeWidth = 14.dp.toPx())
                            drawLine(liveryPattern.c1.copy(alpha = 0.09f), Offset(cx - r, cy + r * 0.6f), Offset(cx + r, cy - r * 0.6f), strokeWidth = 14.dp.toPx())
                            drawLine(liveryPattern.c2.copy(alpha = 0.13f), Offset(cx - r, cy - r * 0.6f), Offset(cx + r, cy + r * 0.6f), strokeWidth = 5.dp.toPx())
                            drawLine(liveryPattern.c2.copy(alpha = 0.13f), Offset(cx - r, cy + r * 0.6f), Offset(cx + r, cy - r * 0.6f), strokeWidth = 5.dp.toPx())
                            drawLine(liveryPattern.c1.copy(alpha = 0.10f), Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = 16.dp.toPx())
                            drawLine(liveryPattern.c1.copy(alpha = 0.10f), Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = 16.dp.toPx())
                            drawLine(liveryPattern.c2.copy(alpha = 0.14f), Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = 7.dp.toPx())
                            drawLine(liveryPattern.c2.copy(alpha = 0.14f), Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = 7.dp.toPx())
                        }
                        com.skyguard.flight.LiveryPatternKind.AA_STRIPES -> {
                            val stripes = listOf(liveryPattern.c1 to 0f, liveryPattern.c2 to 18.dp.toPx(), liveryPattern.c3 to 36.dp.toPx())
                            stripes.forEach { (col, shift) ->
                                drawLine(
                                    col.copy(alpha = 0.18f),
                                    Offset(size.width * 0.56f + shift, size.height),
                                    Offset(size.width + shift, size.height * 0.52f),
                                    strokeWidth = 11.dp.toPx(),
                                )
                            }
                        }
                        com.skyguard.flight.LiveryPatternKind.EY_FACETS -> {
                            val step = 36.dp.toPx()
                            val startY = size.height * 0.56f
                            for (i in 0..4) {
                                val x0 = size.width - (i + 1) * step
                                val y0 = startY + (i % 2) * step * 0.65f
                                val tri = Path().apply {
                                    moveTo(x0, y0)
                                    lineTo(x0 + step, y0 + step * 0.45f)
                                    lineTo(x0 + step * 0.35f, y0 + step * 1.15f)
                                    close()
                                }
                                drawPath(tri, (if (i % 2 == 0) liveryPattern.c1 else liveryPattern.c2).copy(alpha = 0.12f))
                            }
                        }
                        com.skyguard.flight.LiveryPatternKind.AF_TRICOLOR -> {
                            val ribbons = listOf(liveryPattern.c1 to 0f, liveryPattern.c2 to 15.dp.toPx(), liveryPattern.c3 to 30.dp.toPx())
                            ribbons.forEach { (col, shift) ->
                                drawLine(
                                    col.copy(alpha = 0.16f),
                                    Offset(size.width * 0.62f + shift, size.height),
                                    Offset(size.width + shift * 0.8f, size.height * 0.55f),
                                    strokeWidth = 9.dp.toPx(),
                                )
                            }
                        }
                        com.skyguard.flight.LiveryPatternKind.WORDMARK_SPEEDLINES -> {
                            val baseAlpha = if (foreground.luminance() > 0.5f) 0.14f else 0.10f
                            for (idx in 0..2) {
                                val yStart = size.height - (22 + idx * 18).dp.toPx()
                                val yEnd = yStart - 34.dp.toPx()
                                drawLine(
                                    foreground.copy(alpha = baseAlpha * (1f - idx * 0.18f)),
                                    Offset(size.width * 0.55f, yStart),
                                    Offset(size.width - 10.dp.toPx(), yEnd),
                                    strokeWidth = (3.5f - idx * 0.7f).dp.toPx(),
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                                )
                            }
                        }
                        com.skyguard.flight.LiveryPatternKind.NONE -> Unit
                    }
                    // 2. Subtle accented dashed tear line at notchY
                    notchY?.let { ny ->
                        drawLine(
                            color = (accent ?: foreground).copy(alpha = 0.38f),
                            start = Offset(14.dp.toPx(), ny),
                            end = Offset(size.width - 14.dp.toPx(), ny),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())),
                        )
                    }
                    val p = foilSweep.value
                    if (p in -0.35f..1.35f) {
                        val bandW = size.width * 0.45f
                        val startX = size.width * p - bandW * 0.5f
                        drawRect(
                            brush = androidx.compose.ui.graphics.Brush.linearGradient(
                                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent),
                                start = Offset(startX, 0f),
                                end = Offset(startX + bandW, size.height * 0.45f),
                            ),
                        )
                    }
                }
                .border(0.75.dp, foreground.copy(alpha = 0.14f), passShape),
        ) {
            // Authentic halftone watermark: large, upright, strictly in the lower QR-flanking zone (never behind route or passenger name)
            val wmSlot = remember(brandCode, carrier) {
                val key = (brandCode ?: carrier ?: "XX").uppercase()
                var h = 0
                for (ch in key) h = h * 31 + ch.code
                (h and 0x7fffffff) % 4
            }
            val wmAlign = when (wmSlot) {
                0, 2 -> Alignment.BottomEnd
                else -> Alignment.BottomStart
            }
            if (liveryPattern.kind != com.skyguard.flight.LiveryPatternKind.WORDMARK_SPEEDLINES) {
            Box(
                Modifier.align(wmAlign)
                    .padding(
                        start = if (wmSlot == 1 || wmSlot == 3) 26.dp else 0.dp,
                        end = if (wmSlot == 0 || wmSlot == 2) 26.dp else 0.dp,
                        bottom = if (wmSlot == 0 || wmSlot == 1) 24.dp else 76.dp,
                    )
                    .graphicsLayer {
                        scaleX = 4.2f
                        scaleY = 4.2f
                        alpha = if (foreground.luminance() > 0.5f) 0.14f else 0.10f
                    }
                    .clearAndSetSemantics {},
            ) {
                CarrierLogo(
                    brandCode,
                    colors?.mark,
                    foreground,
                    onBrand = foreground,
                    forceKnockout = true,
                    isWatermark = true,
                )
            }
            }
            Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BoxWithConstraints(
                    Modifier.fillMaxWidth().combinedClickable(
                        onClick = {},
                        onDoubleClick = { invertLogo = !invertLogo },
                    ),
                ) {
                    // Give the airline the whole line before an enlarged flight number can crowd it out.
                    val stacked = maxWidth < 210.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale
                    val airline: @Composable (Modifier) -> Unit = { width ->
                        Row(
                            modifier = width,
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CarrierLogo(
                                brandCode,
                                colors?.mark,
                                logoOnBrand,
                                onBrand = logoOnBrand,
                                forceKnockout = effectiveKnockout,
                                brandBg = background,
                            )
                            Text(
                                carrier ?: pass.pkPassTitle ?: carrierCode ?: stringResource(R.string.ui_boarding_pass),
                                color = heading,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    val flightInfo: @Composable () -> Unit = {
                        Column(
                            horizontalAlignment = Alignment.End,
                        ) {
                            pass.flightNumber?.let { number ->
                                Text(
                                    number,
                                    modifier = if (numberBackground == null) Modifier else Modifier
                                        .background(numberBackground, RoundedCornerShape(7.dp))
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                    color = if (numberBackground == null) heading else Color.White,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            uiDate(pass.flightDateIso)?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    if (stacked) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            airline(Modifier.fillMaxWidth())
                            flightInfo()
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            airline(Modifier.weight(1f))
                            flightInfo()
                        }
                    }
                }
                if (!pass.fromIata.isNullOrBlank() || !pass.toIata.isNullOrBlank()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        BoardingFaceAirport(
                            pass.fromIata, from?.displayCity(locale) ?: issued?.departureCity,
                            trackedFlight?.departure?.scheduledClock() ?: issued?.departureTime,
                            Modifier.weight(1f), Alignment.Start, mainTime = true,
                        )
                        Icon(Icons.Outlined.FlightTakeoff, null, modifier = Modifier.size(22.dp))
                        val depIso = trackedFlight?.departure?.scheduledDate ?: pass.flightDateIso
                        val arrClockFace = trackedFlight?.arrival?.scheduledClock() ?: issued?.arrivalTime
                        val arrRawFace = trackedFlight?.arrival?.let { arr ->
                            com.skyguard.flight.airportDisplayTime(arr.actual ?: arr.revised ?: arr.scheduled, arr.bestInstant, arr.effectiveTimeZoneId)
                        }
                        val arrFaceDisplay = arrClockFace?.let { it + dayMark(arrRawFace, depIso) }
                        BoardingFaceAirport(
                            pass.toIata, to?.displayCity(locale) ?: issued?.arrivalCity,
                            arrFaceDisplay,
                            Modifier.weight(1f), Alignment.End,
                        )
                    }
                }
            }

            if ((!pass.fromIata.isNullOrBlank() || !pass.toIata.isNullOrBlank()) &&
                (pass.passengerName != null || badges.isNotEmpty() || fields.isNotEmpty())
            ) {
                Box(Modifier.fillMaxWidth().height(16.dp).onPlaced { notchY = it.positionInParent().y + it.size.height / 2f })
            }

            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (passengerCount > 1) {
                    PassengerPicker(passengerIndex, passengerCount, changePassenger, com.skyguard.flight.normalizedBcbpPassengerName(pass.passengerName), background)
                } else com.skyguard.flight.normalizedBcbpPassengerName(pass.passengerName)?.let {
                    Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                if (badges.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        badges.forEach { badge ->
                            Surface(
                                color = foreground.copy(alpha = 0.16f),
                                contentColor = foreground,
                                shape = RoundedCornerShape(999.dp),
                                border = androidx.compose.foundation.BorderStroke(0.8.dp, foreground.copy(alpha = 0.28f)),
                            ) {
                                Text(badge, style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
                if (fields.isNotEmpty()) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
                        val columns = ((maxWidth + 8.dp) / (70.dp * scale + 8.dp)).toInt().coerceIn(1, fields.size)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            maxItemsInEachRow = columns,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            fields.forEach { (label, value) ->
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        stringResource(label).uppercase(locale),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, letterSpacing = 0.6.sp),
                                        color = foreground.copy(alpha = 0.80f),
                                    )
                                    if (label == R.string.ui_seat && confirmedWindowSeat) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            Icon(
                                                painter = androidx.compose.ui.res.painterResource(R.drawable.ic_seat_porthole),
                                                contentDescription = com.skyguard.flight.tr("Иллюминатор", "Window seat"),
                                                tint = foreground.copy(alpha = 0.86f),
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                        Text(
                                            com.skyguard.flight.tr("иллюминатор", "window"),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = foreground.copy(alpha = 0.78f),
                                        )
                                    } else {
                                        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
                issued?.securityScreening?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
                code()
            }
            }
        }
    }
}

@Composable
private fun BoardingFaceAirport(
    code: String?,
    city: String?,
    time: String?,
    modifier: Modifier,
    alignment: Alignment.Horizontal,
    mainTime: Boolean = false,
) {
    Column(modifier, horizontalAlignment = alignment) {
        city?.let {
            Text(it, style = MaterialTheme.typography.labelMedium)
        }
        code?.let {
            AirportCodeText(it, 42.sp, FontWeight.Black)
        }
        time?.let {
            AirportCodeText(
                it,
                if (mainTime) 23.sp else 18.sp,
                if (mainTime) FontWeight.Bold else FontWeight.SemiBold,
            )
        }
    }
}

@Composable
internal fun PassInfoRows(pass: BoardingPass, flight: TrackedFlight?) {
    // Gate/terminal differences are already reported once in PassControls (live flight takes precedence).
    flight?.let {
        KeyValueRow(stringResource(R.string.ui_status), LocalContext.current.flightStatus(it.status, it.statusRaw))
        val depLive = it.departure?.actualInstant ?: it.departure?.revisedInstant
        if (depLive != null && depLive != it.departure?.scheduledInstant) {
            val z = it.departure?.effectiveTimeZoneId?.let { id -> runCatching { java.time.ZoneId.of(id) }.getOrNull() } ?: java.time.ZoneOffset.UTC
            val clk = depLive.atZone(z).toLocalTime().toString().take(5)
            KeyValueRow(stringResource(if (it.departure?.actualInstant != null) R.string.wallet_actual_dep else R.string.wallet_revised_dep), clk)
        }
        KeyValueRow(stringResource(R.string.wallet_checkin_desks), it.departure?.checkInDesk)
        KeyValueRow(stringResource(R.string.wallet_baggage_belt), it.arrival?.baggageBelt)
        KeyValueRow(stringResource(R.string.wallet_arr_terminal_label), it.arrival?.displayTerminal)
        KeyValueRow(stringResource(R.string.wallet_arr_gate_label), it.arrival?.displayGate)
        it.statusUpdatedAt?.let { time ->
            Text(stringResource(R.string.status_time320, flightSourceTimestamp(time, flight.departure?.effectiveTimeZoneId)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    HorizontalDivider()
    if (!pass.pnr.isNullOrBlank() || !pass.sequence.isNullOrBlank()) {
        KeyValueRow(stringResource(R.string.ui_booking), pass.pnr)
        KeyValueRow(stringResource(R.string.sequence322), pass.sequence)
    }
    val locale = LocalContext.current.uiLocale()
    KeyValueRow(stringResource(R.string.ui_baggage), com.skyguard.flight.localizedBaggageAllowance(pass.baggageInfo, locale))
}

@Composable
internal fun accessSummary(pass: BoardingPass): String? = listOfNotNull(
    "Fast Track".takeUnless { pass.fastTrackCode.isNullOrBlank() },
    (pass.loungeProvider ?: "Lounge").takeUnless { pass.loungeAccessCode.isNullOrBlank() },
).joinToString(" · ").ifBlank { null }

@Composable
internal fun PassDocumentRows(pass: BoardingPass) {
    val lang = com.skyguard.flight.activeUiLang(LocalContext.current.uiLocale())
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        LocalContext.current.localizedCabin(pass)?.let { Text(stringResource(R.string.text_bcbp_cabin, it)) }
        pass.passengerStatus?.let {
            val label = com.skyguard.flight.BcbpCodes.passengerStatus(it, lang) ?: it
            Text(stringResource(R.string.text_bcbp_status, "$label ($it)"))
        }
        pass.passengerDescription?.let {
            Text(com.skyguard.flight.BcbpCodes.passengerDescription(it, lang) ?: it)
        }
        pass.docCheckStatus?.let {
            val label = com.skyguard.flight.BcbpCodes.docCheckStatus(it, lang) ?: it
            Text(stringResource(R.string.text_bcbp_document_check, "$label ($it)"))
        }
        pass.checkInSource?.let {
            val label = com.skyguard.flight.BcbpCodes.source(it, lang) ?: it
            Text(stringResource(R.string.text_bcbp_check_in, "$label ($it)"))
        }
        pass.issueSource?.let {
            val label = com.skyguard.flight.BcbpCodes.source(it, lang) ?: it
            Text(stringResource(R.string.text_bcbp_issue, "$label ($it)"))
        }
        pass.docType?.let {
            val label = com.skyguard.flight.BcbpCodes.docType(it, lang) ?: it
            Text(stringResource(R.string.text_bcbp_document, "$label ($it)"))
        }
        pass.airlineNumericCode?.let {
            val carrier = com.skyguard.flight.AirlineTicketPrefix.nameFor(it)
            Text(if (carrier != null) stringResource(R.string.wallet_ticket_issued_by, carrier, it) else stringResource(R.string.text_bcbp_airline, it))
        }
        ImportedPassDetails(pass)
    }
}

@Composable
private fun ImportedPassDetails(pass: BoardingPass) {
    val issued = pass.pkPassFlightFields
    issued?.arrivalTerminal?.let { Text(stringResource(R.string.wallet_arrival_terminal, it)) }
    issued?.arrivalGate?.let { Text(stringResource(R.string.wallet_arrival_gate, it)) }
    pass.pkPassDetails.orEmpty().forEach { field ->
        Column {
            if (field.label.isNotBlank()) Text(field.label, style = MaterialTheme.typography.labelMedium)
            Text(field.value, style = MaterialTheme.typography.bodySmall)
        }
    }
    Text(stringResource(R.string.wallet_pkpass_unverified), style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun ImportSourceRow(icon: ImageVector, title: Int, subtitle: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
