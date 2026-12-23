package com.skyguard.flight.ui

import androidx.compose.ui.res.stringResource
import com.skyguard.flight.R
import com.skyguard.flight.flightStatus

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Visibility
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.skyguard.flight.BarcodeCodec
import com.skyguard.flight.DecodedBarcode
import com.skyguard.flight.BarcodeDisplayFormat
import com.skyguard.flight.BarcodeImportResult
import com.skyguard.flight.BoardingPass
import com.skyguard.flight.ProfileLoungeCode
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.matchesBoardingPass
import com.skyguard.flight.hasDeparted
import com.skyguard.flight.isCompletedForWallet
import com.skyguard.flight.estimatedBoardingStartMinutes
import com.skyguard.flight.trackingRequestKey
import java.time.format.DateTimeFormatter
import com.skyguard.flight.scheduledClock
import com.skyguard.flight.localizedCabin
import com.skyguard.flight.localizedPassSource
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import com.skyguard.flight.ui.theme.Green400
import com.skyguard.flight.timeOf
import com.skyguard.flight.AirportSnapshot
import com.skyguard.flight.PkPassImport
import com.skyguard.flight.AirportEntry
import com.skyguard.flight.AirportSunCalculator
import com.skyguard.flight.AirportSunTimes
import com.skyguard.flight.walletGroups
import com.skyguard.flight.atArrival
import com.skyguard.flight.carrierPalette
import androidx.compose.ui.draw.drawBehind
import com.skyguard.flight.WalletTicket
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    onDelete: (BoardingPass) -> Unit,
    onAttachFastTrack: (String) -> Unit,
    onAttachLounge: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedLoungeService by remember { mutableStateOf("LoungeKey") }
    var inlineCodePassId by remember { mutableStateOf<String?>(null) }
    var accessCodeToShow by remember { mutableStateOf<Pair<String, DecodedBarcode>?>(null) }
    val walletListState = rememberLazyListState()
    var showImportSources by rememberSaveable { mutableStateOf(false) }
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
    val visibleCodeId = if (canRevealInlineCode && !stackExpanded && accessCodeToShow == null && profileCodeToShow == null &&
        !showImportSources && !showShareHelp && !showProfileScanner && !showLoungeSheet && profileImport == null && !profileImportError
    ) {
        resolvedActiveId
    } else null
    accessCodeToShow?.let { (title, code) ->
        AccessCodeDialog(title, code.rawValue, code.format, startRevealed = true) { accessCodeToShow = null }
    }
    var showArchive by rememberSaveable { mutableStateOf(false) }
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
            confirmButton = { TextButton(onClick = { profileImportError = false }) { Text(stringResource(R.string.ui_close)) } },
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
                            }) { Text(stringResource(R.string.text_save_numbered_code, index + 1, code.format.title)) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { profileImport = null }) { Text(stringResource(R.string.ui_cancel)) } },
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
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                showLoungeSheet = false
                                inlineCodePassId = null
                                profileCodeToShow = loungeCode
                            }, modifier = Modifier.weight(1f)) {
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
                        FilterChip(selected = selectedLoungeService == service, onClick = { selectedLoungeService = service }, label = { Text(service, maxLines = 1) })
                    }
                }
                Button(onClick = {
                    showLoungeSheet = false
                    inlineCodePassId = null
                    showProfileScanner = true
                }, modifier = Modifier.fillMaxWidth()) {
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
            confirmButton = { TextButton(onClick = { showShareHelp = false }) { Text(stringResource(R.string.ui_close)) } },
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(contentPadding),
    ) {
        // Панель действий: сначала полный файл (.pkpass / PDF), сканер кода — второй вариант
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { inlineCodePassId = null; showImportSources = true },
                enabled = !isImporting,
                modifier = Modifier.weight(1.25f).semantics(mergeDescendants = true) {},
            ) {
                if (isImporting) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.wallet_file_pdf_screenshot), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = onOpenScanner,
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
            ) {
                Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_scan), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        if (passes.isEmpty()) {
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
                        Button(onClick = { showImportSources = true }) {
                            Icon(Icons.Outlined.UploadFile, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.wallet_file_pdf_screenshot))
                        }
                        OutlinedButton(onClick = onOpenScanner) {
                            Icon(Icons.Outlined.QrCodeScanner, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.wallet_import_camera))
                        }
                    }
                },
            )
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                TravelWalletSection()
            }
        } else {
            LazyColumn(
                state = walletListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (groups.isNotEmpty()) {
                    val showFan = stackExpanded && groups.size > 1
                    item(key = "wallet_deck") {
                        AnimatedContent(
                            targetState = showFan,
                            transitionSpec = {
                                if (targetState) {
                                    (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                                        slideInVertically(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) { -it / 8 })
                                        .togetherWith(
                                            fadeOut(tween(150)) + slideOutVertically(tween(150)) { it / 12 },
                                        )
                                } else {
                                    (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                                        scaleIn(initialScale = 0.96f, animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)))
                                        .togetherWith(
                                            fadeOut(tween(140)) + slideOutVertically(tween(140)) { it / 10 },
                                        )
                                } using SizeTransform(clip = false) { _, _ ->
                                    spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
                                }
                            },
                            label = "walletDeckTransition",
                        ) { expanded ->
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (expanded) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(stringResource(R.string.wallet_all_passes, groups.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        IconButton(onClick = { stackExpanded = false }) {
                                            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.wallet_collapse_stack))
                                        }
                                    }
                                    WalletExpandedFan(
                                        groups = groups,
                                        trackedFlights = trackedFlights,
                                        activeGroupId = resolvedActiveId,
                                        onSelectGroup = { id ->
                                            activeGroupId = id
                                            stackExpanded = false
                                        },
                                    )
                                } else {
                                    val activeGroup = groups.getOrNull(activeGroupIndex) ?: groups.first()
                                    val otherGroups = groups.filter { it.first().ticket.id != activeGroup.first().ticket.id }
                                    val rearGroups = otherGroups.take(5)
                                    val peekStep = 30.dp
                                    val activeTopPadding = if (rearGroups.isNotEmpty()) peekStep * rearGroups.size else 0.dp
                                    val groupId = activeGroup.first().ticket.id
                                    val pagerScope = rememberCoroutineScope()
                                    var chosen by rememberSaveable(groupId) { mutableStateOf(groupId) }
                                    val initialPage = activeGroup.indexOfFirst { it.ticket.id == chosen }.coerceAtLeast(0)
                                    Box(Modifier.fillMaxWidth()) {
                                        if (rearGroups.isNotEmpty()) {
                                            WalletCollapsedPeeks(
                                                rearGroups = rearGroups,
                                                trackedFlights = trackedFlights,
                                                peekStep = peekStep,
                                                onExpand = { stackExpanded = true },
                                                modifier = Modifier.zIndex(0f),
                                            )
                                        }
                                        Box(Modifier.fillMaxWidth().padding(top = activeTopPadding).zIndex(1f)) {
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
                                                            TextButton(onClick = { onSetArchived(pass, true) }) {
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
                                                        TextButton(onClick = { onSetArchived(pass, true) }) {
                                                            Text(stringResource(R.string.wallet_archive_pass))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    // Two-column Google Wallet quick tiles right beneath the active card
                                    val nextGroup = otherGroups.firstOrNull()
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                                shape = RoundedCornerShape(18.dp),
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
                    }
                }
                item(key = "travel_wallet_cards") {
                    TravelWalletSection()
                }
                if (archivedPasses.isNotEmpty()) {
                    item {
                        OutlinedButton(onClick = { showArchive = !showArchive }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.wallet_archive_count, archivedPasses.size))
                            Spacer(Modifier.width(8.dp))
                            Icon(if (showArchive) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                        }
                    }
                    if (showArchive) {
                        archivedPasses.sortedByDescending { it.flightDateIso }.forEach { pass ->
                            item(key = pass.id) {
                                ArchivedBoardingPassCard(
                                    pass,
                                    canRestore = pass.archivedAt != null && !pass.isCompletedForWallet(trackedFlights, now),
                                    onOpen = { inlineCodePassId = null; onOpenFullScreen(pass, 0) },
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

@Composable
private fun walletAirport(code: String?): AirportEntry? {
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
private fun BoardingPassRoute(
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

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Triple(pass.fromIata, from, departureWeather), Triple(pass.toIata, to, arrivalWeather))
                .forEachIndexed { index, (code, airport, weather) ->
                    if (code != null && airport != null) {
                        Card(onClick = { onOpenAirport(airport) }, modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
                            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                Text(stringResource(if (index == 0) R.string.ui_from_upper else R.string.ui_to_upper),
                                    style = MaterialTheme.typography.labelSmall)
                                val city = airport.displayCity(locale)
                                val name = airport.displayName(locale)
                                Text(city, style = MaterialTheme.typography.labelLarge)
                                if (name.isNotBlank() && !name.equals(city, ignoreCase = true)) {
                                    Text(name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                BoardingRouteConditions(
                                    conditions = weather,
                                    sun = if (index == 0) departureSun else arrivalSun,
                                )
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
        maxLines = 1,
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
private fun ArchivedBoardingPassCard(
    pass: BoardingPass,
    canRestore: Boolean,
    onOpen: () -> Unit,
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
                pass.passengerName?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (canRestore) {
                    TextButton(
                        onClick = onRestore,
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                    ) { Text(stringResource(R.string.wallet_restore_pass)) }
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
            )
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                segmentsHeader?.invoke()
                PassControls(pass, trackedFlight)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onOpenFullScreen, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Fullscreen, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.wallet_open_full_pass))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.ui_delete_pass))
                }
            }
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
                            label = { Text(profileCode.service, maxLines = 1) },
                        )
                    }
                }
            }

            }
            MetroFold(stringResource(R.string.ui_extra_details), showExtraInfo) { showExtraInfo = !showExtraInfo }
            if (showExtraInfo) PassDocumentRows(pass)
            PassEnrichmentSection(pass, trackedFlight)
            if (!pass.previousFlightNumber.isNullOrBlank() || !pass.previousRoute.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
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
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
                        onClick = onTrackFlight,
                        enabled = !isTrackingBusy && !trackingActive,
                        modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (trackingActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                            contentColor = if (trackingActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        if (isTrackingBusy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Outlined.FlightTakeoff, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (trackingActive) stringResource(R.string.ui_tracking_active) else stringResource(R.string.ui_tracking_inactive), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

            }
            }
        }
    }
}

@Composable
private fun BoardingSegments(pass: BoardingPass, selected: Int, onSelect: (Int) -> Unit) {
    val segments = pass.segments.orEmpty()
    if (segments.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            segments.forEachIndexed { index, leg ->
                FilterChip(
                    selected = index == selected,
                    onClick = { onSelect(index) },
                    label = { Text(listOfNotNull(leg.flightNumber, leg.fromIata, leg.toIata).joinToString(" · ")) },
                )
            }
        }
    }
    if ((pass.encodedSegmentCount ?: 0) > segments.size) {
        Text(stringResource(R.string.ui_partial_bcbp), style = MaterialTheme.typography.bodySmall)
    }
}

private val BoardingPassWaist = GenericShape { size, _ ->
    val inset = (size.height * 0.48f).coerceAtMost(size.width / 4f)
    val middle = size.height / 2f
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    quadraticTo(size.width - inset, middle * 0.15f, size.width - inset, middle)
    quadraticTo(size.width - inset, size.height - middle * 0.15f, size.width, size.height)
    lineTo(0f, size.height)
    quadraticTo(inset, size.height - middle * 0.15f, inset, middle)
    quadraticTo(inset, middle * 0.15f, 0f, 0f)
    close()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoardingPassFace(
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
    val carrierCode = pass.carrierCode?.takeIf(String::isNotBlank)
        ?: pass.flightNumber?.takeWhile(Char::isLetter)?.takeIf { it.length == 3 }
        ?: pass.flightNumber?.take(2)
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
        else if (background.luminance() > 0.179f) Color.Black else Color.White
    val accent = colors?.let { Color(it.accent) }
    val numberBackground = accent?.takeIf { brandCode == "W6" }
    val heading = accent?.takeIf {
        val a = it.luminance() + 0.05f
        val b = background.luminance() + 0.05f
        maxOf(a, b) / minOf(a, b) >= 4.5f
    } ?: foreground
    val carrier = if (ambiguous) com.skyguard.flight.internationalName(suppliedName, "Air Montenegro".takeIf { colors != null }, carrierCode)
        else com.skyguard.flight.carrierLabel(carrierCode, suppliedName)
    val isEnglish = locale.language.equals("en", ignoreCase = true)
    val baggageBadge = com.skyguard.flight.formatBaggageAllowance(pass.baggageInfo, isEnglish).takeUnless { pass.baggageInfo.isNullOrBlank() }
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
    val fields = listOfNotNull(
        boardingDisplay?.let { R.string.wallet_boarding_time to it },
        (trackedFlight?.departure?.displayTerminal ?: issued?.departureTerminal)?.let { R.string.ui_terminal to it },
        (trackedFlight?.departure?.displayGate ?: issued?.departureGate)?.let { R.string.ui_gate to it },
        issued?.boardingGroup?.let { R.string.wallet_boarding_group to it },
        pass.seat?.let { R.string.ui_seat to it },
    )
    CompositionLocalProvider(LocalContentColor provides foreground) {
        Column(
            Modifier.fillMaxWidth()
                .shadow(elevation = 10.dp, shape = RoundedCornerShape(22.dp))
                .clip(RoundedCornerShape(22.dp))
                .border(0.75.dp, foreground.copy(alpha = 0.14f), RoundedCornerShape(22.dp)),
        ) {
            Column(
                Modifier.fillMaxWidth().background(background).drawBehind {
                    if (numberBackground == null && accent != null && accent != heading) {
                        drawRect(accent, size = androidx.compose.ui.geometry.Size(5.dp.toPx(), size.height))
                    }
                }.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (com.skyguard.flight.BuildConfig.DEBUG) CarrierLogo(brandCode, colors?.mark, heading)
                    Text(
                        carrier ?: pass.pkPassTitle ?: carrierCode ?: stringResource(R.string.ui_boarding_pass),
                        color = heading,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Column(horizontalAlignment = Alignment.End) {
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
                if (!pass.fromIata.isNullOrBlank() || !pass.toIata.isNullOrBlank()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        BoardingFaceAirport(
                            pass.fromIata, from?.displayCity(locale) ?: issued?.departureCity,
                            trackedFlight?.departure?.scheduledClock() ?: issued?.departureTime,
                            Modifier.weight(1f), Alignment.Start, mainTime = true,
                        )
                        Icon(Icons.Outlined.FlightTakeoff, null, modifier = Modifier.size(22.dp))
                        BoardingFaceAirport(
                            pass.toIata, to?.displayCity(locale) ?: issued?.arrivalCity,
                            uiScheduledArrival(trackedFlight?.departure, trackedFlight?.arrival) ?: issued?.arrivalTime,
                            Modifier.weight(1f), Alignment.End,
                        )
                    }
                }
            }

            if ((!pass.fromIata.isNullOrBlank() || !pass.toIata.isNullOrBlank()) &&
                (pass.passengerName != null || badges.isNotEmpty() || fields.isNotEmpty())
            ) {
                Box(Modifier.fillMaxWidth().height(16.dp).clip(BoardingPassWaist).background(background))
            }

            Column(
                Modifier.fillMaxWidth().background(background).padding(start = 16.dp, top = 6.dp, end = 16.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (passengerCount > 1) {
                    PassengerPicker(passengerIndex, passengerCount, changePassenger, pass.passengerName, background)
                } else pass.passengerName?.let {
                    Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                if (badges.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        badges.forEach { badge ->
                            Surface(
                                color = foreground,
                                contentColor = if (foreground.luminance() > 0.179f) Color.Black else Color.White,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(badge, style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
                if (fields.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        fields.forEach { (label, value) ->
                            Column(Modifier.widthIn(min = 44.dp).weight(1f)) {
                                Text(stringResource(label), style = MaterialTheme.typography.labelSmall)
                                Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
            Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        code?.let {
            Text(it, fontSize = 42.sp, lineHeight = 45.sp, fontWeight = FontWeight.Black,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        time?.let {
            Text(it, fontSize = if (mainTime) 23.sp else 18.sp,
                lineHeight = 26.sp, fontWeight = if (mainTime) FontWeight.Bold else FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PassInfoRows(pass: BoardingPass, flight: TrackedFlight?) {
    val issuedGate = pass.pkPassFlightFields?.departureGate
    val currentGate = flight?.departure?.displayGate
    if (!issuedGate.isNullOrBlank() && !currentGate.isNullOrBlank() && !issuedGate.equals(currentGate, true)) {
        Text(stringResource(R.string.gate_change320, issuedGate, currentGate),
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
    }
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
    val isEnglish = LocalContext.current.uiLocale().language.equals("en", ignoreCase = true)
    KeyValueRow(stringResource(R.string.ui_baggage), com.skyguard.flight.formatBaggageAllowance(pass.baggageInfo, isEnglish))
}

@Composable
private fun accessSummary(pass: BoardingPass): String? = listOfNotNull(
    "Fast Track".takeUnless { pass.fastTrackCode.isNullOrBlank() },
    (pass.loungeProvider ?: "Lounge").takeUnless { pass.loungeAccessCode.isNullOrBlank() },
).joinToString(" · ").ifBlank { null }

@Composable
private fun PassDocumentRows(pass: BoardingPass) {
    val isEnglish = LocalContext.current.uiLocale().language.equals("en", ignoreCase = true)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        LocalContext.current.localizedCabin(pass)?.let { Text(stringResource(R.string.text_bcbp_cabin, it)) }
        pass.passengerStatus?.let {
            val label = com.skyguard.flight.BcbpCodes.passengerStatus(it, isEnglish) ?: it
            Text(stringResource(R.string.text_bcbp_status, "$label ($it)"))
        }
        pass.passengerDescription?.let {
            Text(com.skyguard.flight.BcbpCodes.passengerDescription(it, isEnglish) ?: it)
        }
        pass.docCheckStatus?.let {
            val label = com.skyguard.flight.BcbpCodes.docCheckStatus(it, isEnglish) ?: it
            Text(stringResource(R.string.text_bcbp_document_check, "$label ($it)"))
        }
        pass.checkInSource?.let {
            val label = com.skyguard.flight.BcbpCodes.source(it, isEnglish) ?: it
            Text(stringResource(R.string.text_bcbp_check_in, "$label ($it)"))
        }
        pass.issueSource?.let {
            val label = com.skyguard.flight.BcbpCodes.source(it, isEnglish) ?: it
            Text(stringResource(R.string.text_bcbp_issue, "$label ($it)"))
        }
        pass.docType?.let {
            val label = com.skyguard.flight.BcbpCodes.docType(it, isEnglish) ?: it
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
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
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

@Composable
private fun PassAccessButton(
    title: String,
    code: String?,
    format: BarcodeDisplayFormat,
    revealed: Boolean,
    modifier: Modifier,
    onAttach: () -> Unit,
    onToggleReveal: () -> Unit,
    onOpenLarge: () -> Unit,
) {
    val saved = !code.isNullOrBlank()
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(
            onClick = if (saved) onToggleReveal else onAttach,
            modifier = Modifier.fillMaxWidth(),
            colors = if (saved) {
                ButtonDefaults.filledTonalButtonColors(
                    containerColor = Green400.copy(alpha = 0.20f),
                    contentColor = Green400,
                )
            } else {
                ButtonDefaults.filledTonalButtonColors()
            },
            border = if (saved) BorderStroke(1.dp, Green400.copy(alpha = 0.55f)) else null,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (saved) Icon(Icons.Outlined.CheckCircle, null, modifier = Modifier.size(15.dp))
                    Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    stringResource(
                        when {
                            !saved -> R.string.wallet_attach_access_code
                            revealed -> R.string.ui_hide_code
                            else -> R.string.ui_show_code
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        if (code != null) {
            SmallAccessCodeBox(
                rawValue = code,
                format = format,
                revealed = revealed,
                squareSize = 116.dp,
                onClick = if (revealed) onOpenLarge else onToggleReveal,
                modifier = if (format == BarcodeDisplayFormat.PDF417) Modifier.fillMaxWidth() else Modifier,
            )
            if (revealed) {
                AccessCodeValueBox(code, compact = true)
            }
            Text(
                stringResource(if (revealed) R.string.wallet_enlarge_barcode else R.string.ui_reveal_code_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            TextButton(
                onClick = onAttach,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text(stringResource(R.string.ui_replace_code), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun AccessCodeDialog(
    title: String,
    code: String,
    format: BarcodeDisplayFormat,
    startRevealed: Boolean = false,
    onDismiss: () -> Unit,
) {
    var isRevealed by remember(title, code, startRevealed) { mutableStateOf(startRevealed) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.ui_close_code)) }
                }
                if (isRevealed) {
                    BarcodePreviewBox(code, format, onTap = { isRevealed = false }, onDoubleTap = {}, large = true)
                    AccessCodeValueBox(code)
                    TextButton(onClick = { isRevealed = false }) { Text(stringResource(R.string.ui_hide_code)) }
                } else {
                    SmallAccessCodeBox(
                        rawValue = code,
                        format = format,
                        revealed = false,
                        squareSize = 200.dp,
                        onClick = { isRevealed = true },
                        modifier = if (format == BarcodeDisplayFormat.PDF417) Modifier.fillMaxWidth() else Modifier,
                    )
                    Text(
                        stringResource(R.string.ui_reveal_code_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun AccessCodeValueBox(
    value: String,
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val copyLabel = stringResource(R.string.ui_copy_code)
    val copiedLabel = stringResource(R.string.ui_code_copied)
    var copied by remember(value) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1500)
            copied = false
        }
    }
    val shortCode = value.length <= 24
    if (compact) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontSize = if (shortCode) 11.sp else 10.sp,
                lineHeight = 13.sp,
                fontWeight = if (shortCode) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = if (value.length <= 16) TextAlign.Center else TextAlign.Start,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        return
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SelectionContainer(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(max = 96.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = value,
                    fontFamily = FontFamily.Monospace,
                    fontSize = if (shortCode) 15.sp else 11.sp,
                    lineHeight = if (shortCode) 20.sp else 15.sp,
                    fontWeight = if (shortCode) FontWeight.Bold else FontWeight.Normal,
                    letterSpacing = if (shortCode) 0.8.sp else 0.sp,
                    textAlign = if (shortCode) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            IconButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText(copyLabel, value))
                    copied = true
                },
            ) {
                Icon(
                    imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    contentDescription = if (copied) copiedLabel else copyLabel,
                    tint = if (copied) Green400 else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SmallAccessCodeBox(
    rawValue: String,
    format: BarcodeDisplayFormat,
    modifier: Modifier = Modifier,
    revealed: Boolean = true,
    squareSize: Dp = 105.dp,
    onClick: (() -> Unit)? = null,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, rawValue, format) {
        value = withContext(Dispatchers.Default) {
            BarcodeCodec.renderBarcodeBitmap(rawValue, format)?.asImageBitmap()
        }
    }
    val blurRadius by animateDpAsState(
        targetValue = if (revealed) 0.dp else 10.dp,
        label = "accessCodeBlur",
    )
    val tapLabel = stringResource(if (revealed) R.string.ui_hide_code else R.string.ui_tap_to_reveal)
    val sizeModifier = if (format == BarcodeDisplayFormat.PDF417) {
        modifier.fillMaxWidth().height(if (revealed) 92.dp else 72.dp)
    } else {
        modifier.size(squareSize)
    }

    Surface(
        modifier = sizeModifier
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClickLabel = tapLabel, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(12.dp),
        color = Color.White,
        border = BorderStroke(
            width = if (revealed) 2.dp else 1.dp,
            color = if (revealed) Green400.copy(alpha = 0.8f) else Green400.copy(alpha = 0.35f),
        ),
    ) {
        Box(Modifier.fillMaxSize().padding(6.dp), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!,
                    contentDescription = stringResource(R.string.ui_qr_code),
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(blurRadius, BlurredEdgeTreatment.Rectangle),
                )
            } else {
                Text(format.title, color = Color.Gray, fontSize = 12.sp)
            }
            if (!revealed) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xD90B1220),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Icons.Outlined.Visibility,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = stringResource(R.string.ui_tap_to_reveal),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BarcodePreviewBox(
    rawValue: String,
    format: BarcodeDisplayFormat,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    scannable: Boolean = true,
    compactFrame: Boolean = false,
    encoding: String = "UTF-8",
    opensFullScreen: Boolean = false,
) {
    val bitmap by key(rawValue, format, scannable, encoding) {
        produceState<ImageBitmap?>(null) {
            if (scannable) value = withContext(Dispatchers.Default) {
                BarcodeCodec.renderBarcodeBitmap(rawValue, format, encoding)?.asImageBitmap()
            }
        }
    }
    val tap by rememberUpdatedState(onTap)
    val doubleTap by rememberUpdatedState(onDoubleTap)
    if (compactFrame) {
        Column(
            modifier.fillMaxWidth().pointerInput(rawValue) {
                detectTapGestures(onTap = { tap() }, onDoubleTap = { doubleTap() })
            }.semantics { onClick { tap(); true } },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val edge = if (large) 250.dp else 170.dp
            BoxWithConstraints(Modifier.fillMaxWidth().height(if (scannable) edge else 72.dp), contentAlignment = Alignment.Center) {
                val square = minOf(maxWidth, edge)
                val imageModifier = if (format == BarcodeDisplayFormat.PDF417) {
                    Modifier.fillMaxWidth().height(edge)
                } else {
                    Modifier.size(square).then(
                        if (format == BarcodeDisplayFormat.AZTEC) Modifier.background(Color.White).padding(4.dp)
                        else Modifier,
                    )
                }
                val image = bitmap
                when {
                    !scannable -> Icon(Icons.Outlined.QrCode2, null, modifier = Modifier.size(44.dp))
                    image != null -> Image(
                        image, stringResource(R.string.text_barcode_format, format.title),
                        modifier = imageModifier.then(presentationModifier(large)), contentScale = ContentScale.Fit, filterQuality = FilterQuality.None,
                    )
                }
            }
            Box(Modifier.heightIn(min = 28.dp), contentAlignment = Alignment.Center) {
                Text(
                    when {
                        large && scannable -> stringResource(R.string.wallet_barcode_double_tap, format.title)
                        large -> stringResource(R.string.ui_boarding_code_hidden)
                        opensFullScreen -> stringResource(R.string.wallet_enlarge_barcode)
                        scannable -> format.title
                        else -> stringResource(R.string.text_open_barcode, format.title)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    maxLines = if (large && scannable) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (scannable && !large) {
                Text(
                    stringResource(R.string.wallet_barcode_double_tap, format.title),
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .pointerInput(rawValue, format) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { onDoubleTap() },
                )
            },
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val aspect = when (format) {
                BarcodeDisplayFormat.PDF417 -> if (large) 2.5f else 2.8f
                BarcodeDisplayFormat.QR, BarcodeDisplayFormat.AZTEC -> 1f
            }
            val sizeModifier = if (format == BarcodeDisplayFormat.PDF417) {
                Modifier.fillMaxWidth().aspectRatio(aspect)
            } else {
                Modifier.size(if (large) 250.dp else 170.dp)
            }

            if (!scannable) {
                Icon(Icons.Outlined.QrCode2, null, tint = Color(0xFF44506A), modifier = Modifier.size(72.dp).blur(3.dp))
            } else if (bitmap != null) {
                Image(
                    bitmap = bitmap!!,
                    contentDescription = stringResource(R.string.text_barcode_format, format.title),
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = sizeModifier,
                )
            } else {
                Box(sizeModifier, contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.text_format_unavailable, format.title),
                        color = Color(0xFF44506A),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Text(
                text = if (scannable) format.title else stringResource(R.string.text_open_barcode, format.title),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF44506A),
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ============================ Полноэкранный просмотр ============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FullScreenBoardingPassDialog(
    family: List<WalletTicket>,
    switchPass: (String, Int) -> Unit,
    ticket: BoardingPass,
    trackedFlights: List<TrackedFlight>,
    loadWeather: suspend (AirportEntry, String?, Boolean) -> BoardingAirportWeather?,
    onOpenFlightDetails: (TrackedFlight) -> Unit,
    initialSegmentIndex: Int = 0,
    onDoubleTapFormat: () -> Unit,
    onSelectFormat: (BarcodeDisplayFormat) -> Unit,
    onOpenAirport: (AirportEntry) -> Unit,
    onTrackFlight: (BoardingPass) -> Unit,
    onAttachFastTrack: (String) -> Unit,
    onAttachLounge: (String) -> Unit,
    profileLoungeCodes: List<ProfileLoungeCode>,
    onAttachLoungeFromProfile: (String, ProfileLoungeCode) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var segment by remember(ticket.id, initialSegmentIndex) { mutableStateOf(initialSegmentIndex) }
    val pass = ticket.forSegment(segment)
    val trackedFlight = trackedFlights.singleOrNull { it.matchesBoardingPass(pass) }
    var showExtraInfo by rememberSaveable(pass.id) { mutableStateOf(false) }
    var routeOpen by rememberSaveable(pass.id) { mutableStateOf(false) }
    var accessOpen by rememberSaveable(pass.id) { mutableStateOf(false) }
    var revealedAccessCode by remember(pass.id) { mutableStateOf<String?>(null) }

    val passenger = family.indexOfFirst { it.ticket.id == ticket.id }
    val sameSegment = family.getOrNull(passenger)?.segment == segment
    val count = if (sameSegment) family.size else 0
    val switch: (Int) -> Unit = { next -> family.getOrNull(next)?.let { switchPass(it.ticket.id, it.segment) } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        SkyGuardBrandMark(screenTitle = stringResource(R.string.ui_boarding_pass))
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.ui_close)) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).passSwipe(passenger, count, switch)) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item { BoardingSegments(ticket, segment) { segment = it } }
                item {
                    BoardingPassFace(passenger, count, switch, pass, trackedFlight) {
                        BarcodePreviewBox(
                            rawValue = pass.rawValue,
                            format = pass.safeDisplayFormat,
                            encoding = pass.pkPassEncoding ?: "UTF-8",
                            onTap = {},
                            onDoubleTap = onDoubleTapFormat,
                            large = true,
                            scannable = revealedAccessCode == null,
                            compactFrame = true,
                        )
                    }
                }

                item { PassControls(pass, trackedFlight) }
                item {
                    SectionCard {
                        PassInfoRows(pass, trackedFlight)
                        if (trackedFlight != null) {
                            TextButton(onClick = { onOpenFlightDetails(trackedFlight) }) {
                                Text(stringResource(R.string.trip_open_flight) + "  →")
                            }
                        }
                    }
                }
                item { MetroFold(stringResource(R.string.weather321), routeOpen) { routeOpen = !routeOpen } }
                if (routeOpen) item { BoardingPassRoute(pass, trackedFlight, onOpenAirport, loadWeather, includeCurrent = true) }
                item { MetroFold(stringResource(R.string.access322), accessOpen, accessSummary(pass)) {
                    accessOpen = !accessOpen
                    if (!accessOpen) revealedAccessCode = null
                } }
                if (accessOpen) item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Fast Track
                            val hasFastTrack = !pass.fastTrackCode.isNullOrBlank()
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (hasFastTrack) Green400.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = if (hasFastTrack) BorderStroke(1.dp, Green400.copy(alpha = 0.50f)) else null,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .then(if (!hasFastTrack) Modifier.clickable { onAttachFastTrack(pass.id) } else Modifier),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (hasFastTrack) Icon(Icons.Outlined.CheckCircle, null, tint = Green400, modifier = Modifier.size(16.dp))
                                            Text("Fast Track", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = if (hasFastTrack) Green400 else MaterialTheme.colorScheme.onSurface)
                                        }
                                        Text(
                                            text = if (hasFastTrack) stringResource(R.string.ui_source_added) else stringResource(R.string.ui_source_not_added),
                                            fontSize = 11.sp,
                                            color = if (hasFastTrack) Green400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (hasFastTrack) {
                                        InlineAccessCodePreview(
                                            title = "Fast Track",
                                            rawValue = pass.fastTrackCode.orEmpty(),
                                            format = pass.safeFastTrackFormat,
                                            revealed = revealedAccessCode == "fast_track",
                                            onReveal = { revealedAccessCode = "fast_track" },
                                            onHide = { revealedAccessCode = null },
                                        )
                                        TextButton(
                                            onClick = { onAttachFastTrack(pass.id) },
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                        ) { Text(stringResource(R.string.ui_replace_code)) }
                                    } else {
                                        Text(stringResource(R.string.ui_fast_track_add_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }

                            // Lounge
                            val hasLounge = !pass.loungeAccessCode.isNullOrBlank()
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (hasLounge) Green400.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = if (hasLounge) BorderStroke(1.dp, Green400.copy(alpha = 0.50f)) else null,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                    .then(if (!hasLounge) Modifier.clickable { onAttachLounge(pass.id) } else Modifier),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (hasLounge) Icon(Icons.Outlined.CheckCircle, null, tint = Green400, modifier = Modifier.size(16.dp))
                                            Text(stringResource(R.string.ui_lounge_access), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = if (hasLounge) Green400 else MaterialTheme.colorScheme.onSurface)
                                        }
                                        Text(
                                            text = if (hasLounge) stringResource(R.string.ui_source_added) else stringResource(R.string.ui_source_not_added),
                                            fontSize = 11.sp,
                                            color = if (hasLounge) Green400 else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (hasLounge) {
                                        InlineAccessCodePreview(
                                            title = pass.loungeProvider ?: "Lounge",
                                            rawValue = pass.loungeAccessCode.orEmpty(),
                                            format = pass.safeLoungeFormat,
                                            revealed = revealedAccessCode == "lounge",
                                            onReveal = { revealedAccessCode = "lounge" },
                                            onHide = { revealedAccessCode = null },
                                        )
                                        TextButton(
                                            onClick = { onAttachLounge(pass.id) },
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                        ) { Text(stringResource(R.string.ui_replace_code)) }
                                    } else {
                                        Text(stringResource(R.string.ui_lounge_add_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                    if (profileLoungeCodes.isNotEmpty()) {
                                        Text(stringResource(R.string.ui_saved_profile_codes), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                        profileLoungeCodes.forEach { savedCode ->
                                            TextButton(onClick = { onAttachLoungeFromProfile(pass.id, savedCode) }) {
                                                Text(stringResource(R.string.ui_use_prefix) + savedCode.service)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item { MetroFold(stringResource(R.string.ui_extra_details), showExtraInfo) { showExtraInfo = !showExtraInfo } }
                if (showExtraInfo) item { SectionCard { PassDocumentRows(pass) } }
                }
            }
        }
    }
}

@Composable
private fun InlineAccessCodePreview(
    title: String,
    rawValue: String,
    format: BarcodeDisplayFormat,
    revealed: Boolean,
    onReveal: () -> Unit,
    onHide: () -> Unit,
) {
    val size by animateDpAsState(targetValue = if (revealed) 176.dp else 118.dp, label = "inlineAccessSize")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        SmallAccessCodeBox(
            rawValue = rawValue,
            format = format,
            revealed = revealed,
            squareSize = size,
            onClick = if (revealed) onHide else onReveal,
            modifier = if (format == BarcodeDisplayFormat.PDF417) Modifier.fillMaxWidth() else Modifier,
        )
        if (revealed) {
            AccessCodeValueBox(rawValue)
        }
        Text(
            if (revealed) stringResource(R.string.ui_hide_after_scan) else stringResource(R.string.ui_reveal_code_hint),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (revealed) {
            TextButton(
                onClick = onHide,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
            ) { Text(stringResource(R.string.ui_hide_code)) }
        }
    }
}

// ============================ CameraX + ML Kit Сканер ============================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardingPassScannerDialog(
    onScanned: (rawValue: String, mlKitFormat: Int) -> Unit,
    onImportUri: (Uri) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
    }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let(onImportUri)
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    var torchEnabled by remember { mutableStateOf(false) }
    var cameraUnavailable by remember { mutableStateOf(false) }
    var scannedOnce by remember { mutableStateOf(false) }

    val cameraController = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        }
    }

    val barcodeScanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
                .build()
        )
    }

    DisposableEffect(lifecycleOwner, hasPermission) {
        if (hasPermission) {
            val executor = ContextCompat.getMainExecutor(context)
            cameraController.setImageAnalysisAnalyzer(
                executor,
                MlKitAnalyzer(
                    listOf(barcodeScanner),
                    ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                    executor,
                ) { result ->
                    if (scannedOnce) return@MlKitAnalyzer
                    val barcodes = result.getValue(barcodeScanner)
                    val first = barcodes?.firstOrNull { !it.rawValue.isNullOrBlank() }
                    val raw = first?.rawValue
                    if (first != null && !raw.isNullOrBlank()) {
                        scannedOnce = true
                        onScanned(raw, first.format)
                    }
                },
            )
            cameraUnavailable = runCatching { cameraController.bindToLifecycle(lifecycleOwner) }.isFailure
        }
        onDispose {
            cameraController.clearImageAnalysisAnalyzer()
            cameraController.unbind()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { barcodeScanner.close() }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { SkyGuardBrandMark(screenTitle = stringResource(R.string.ui_pass_scanner)) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.ui_close)) }
                    },
                    actions = {
                        if (hasPermission) {
                            IconButton(onClick = {
                                torchEnabled = !torchEnabled
                                cameraController.enableTorch(torchEnabled)
                            }) {
                                Icon(
                                    if (torchEnabled) Icons.Default.FlashlightOn else Icons.Default.FlashlightOff,
                                    contentDescription = stringResource(R.string.ui_camera_torch),
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                if (hasPermission && !cameraUnavailable) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PreviewView(ctx).apply {
                                controller = cameraController
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            }
                        },
                    )
                    // Рамка прицеливания по центру
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(0.78f)
                            .height(210.dp)
                            .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp))
                            .background(Color.Black.copy(alpha = 0.08f), RoundedCornerShape(18.dp)),
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.65f))
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            stringResource(R.string.ui_scan_hint),
                            color = Color.White,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                        FilledTonalButton(
                            onClick = { filePicker.launch(arrayOf("image/*", "application/pdf")) },
                            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                        ) {
                            Icon(Icons.Outlined.UploadFile, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ui_choose_screenshot))
                        }
                    }
                } else {
                    EmptyState(
                        icon = Icons.Outlined.QrCodeScanner,
                        title = if (cameraUnavailable) stringResource(R.string.ui_camera_unavailable) else stringResource(R.string.ui_camera_access_needed),
                        subtitle = if (cameraUnavailable) stringResource(R.string.ui_import_scan_hint)
                            else stringResource(R.string.ui_camera_access_hint),
                        action = {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                                    Text(stringResource(R.string.ui_allow_camera))
                                }
                                OutlinedButton(onClick = { filePicker.launch(arrayOf("image/*", "application/pdf")) }) {
                                    Icon(Icons.Outlined.UploadFile, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.ui_choose_file))
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun resolvePassBrandColors(
    pass: BoardingPass,
    trackedFlight: TrackedFlight?,
): Triple<Color, Color, String?> {
    val issued = pass.pkPassFlightFields
    val carrierCode = pass.carrierCode?.takeIf(String::isNotBlank)
        ?: pass.flightNumber?.takeWhile(Char::isLetter)?.takeIf { it.length == 3 }
        ?: pass.flightNumber?.take(2)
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
    else if (background.luminance() > 0.179f) Color.Black else Color.White
    return Triple(background, foreground, brandCode)
}

@Composable
private fun WalletCollapsedPeeks(
    rearGroups: List<List<com.skyguard.flight.WalletTicket>>,
    trackedFlights: List<TrackedFlight>,
    peekStep: Dp = 30.dp,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = rearGroups.reversed()
    val peekOverlap = 28.dp
    val totalHeight = peekStep * shown.size + peekOverlap
    val peekShape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
    Box(
        modifier = modifier.fillMaxWidth().height(totalHeight).clickable { onExpand() },
        contentAlignment = Alignment.TopCenter,
    ) {
        shown.forEachIndexed { idx, group ->
            val pass = group.first().ticket
            val matched = trackedFlights.singleOrNull { it.matchesBoardingPass(pass) }
            val (bg, fg, _) = resolvePassBrandColors(pass, matched)
            val topOffset = peekStep * idx
            Surface(
                shape = peekShape,
                color = bg,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topOffset)
                    .zIndex(idx.toFloat())
                    .shadow(elevation = 4.dp, shape = peekShape)
                    .border(
                        width = 0.75.dp,
                        color = fg.copy(alpha = 0.16f),
                        shape = peekShape,
                    ),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        listOfNotNull(pass.flightNumber, pass.routeLabel).joinToString(" · ").ifBlank { stringResource(R.string.wallet_pass_fallback) },
                        color = fg.copy(alpha = 0.94f),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (group.size > 1) {
                        Text(
                            "×${group.size}",
                            color = fg,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    } else uiDate(pass.flightDateIso)?.let {
                        Text(it, color = fg.copy(alpha = 0.88f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun WalletExpandedFan(
    groups: List<List<com.skyguard.flight.WalletTicket>>,
    trackedFlights: List<TrackedFlight>,
    activeGroupId: String?,
    onSelectGroup: (String) -> Unit,
) {
    var fannedOut by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { fannedOut = true }
    val step by animateDpAsState(
        targetValue = if (fannedOut) 68.dp else 22.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "walletFanStep",
    )
    val cardHeight = 104.dp
    val fanOrder = remember(groups) { groups.reversed() }
    val totalHeight = cardHeight + step * (fanOrder.size - 1).coerceAtLeast(0)
    Box(Modifier.fillMaxWidth().height(totalHeight)) {
        fanOrder.forEachIndexed { idx, group ->
            val pass = group.first().ticket
            val groupId = pass.id
            val matched = trackedFlights.singleOrNull { it.matchesBoardingPass(pass) }
            val (bg, fg, brandCode) = resolvePassBrandColors(pass, matched)
            val isSelected = groupId == activeGroupId
            Surface(
                onClick = { onSelectGroup(groupId) },
                shape = RoundedCornerShape(22.dp),
                color = bg,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = step * idx)
                    .height(cardHeight)
                    .zIndex(idx.toFloat())
                    .shadow(elevation = if (isSelected) 10.dp else 5.dp, shape = RoundedCornerShape(22.dp))
                    .then(
                        if (isSelected) Modifier.border(1.5.dp, fg.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
                        else Modifier.border(0.75.dp, fg.copy(alpha = 0.16f), RoundedCornerShape(22.dp)),
                    ),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (com.skyguard.flight.BuildConfig.DEBUG) {
                        CarrierLogo(brandCode, carrierPalette(brandCode, matched?.airlineName)?.mark, fg)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            listOfNotNull(pass.flightNumber, pass.routeLabel).joinToString(" · ").ifBlank { stringResource(R.string.wallet_pass_fallback) },
                            color = fg,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = listOfNotNull(
                            uiDate(pass.flightDateIso),
                            matched?.departure?.displayGate?.let { stringResource(R.string.wallet_gate_short, it) },
                            if (group.size > 1) stringResource(R.string.wallet_pax_count, group.size) else pass.seat?.let { stringResource(R.string.wallet_seat_short, it) },
                        ).joinToString(" · ")
                        if (sub.isNotBlank()) {
                            Text(sub, color = fg.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                    }
                    if (group.size > 1) {
                        Surface(
                            color = fg.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                "×${group.size}",
                                color = fg,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NextFlightQuickTile(
    group: List<com.skyguard.flight.WalletTicket>,
    trackedFlights: List<TrackedFlight>,
    totalOthers: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val pass = group.first().ticket
    val matched = trackedFlights.singleOrNull { it.matchesBoardingPass(pass) }
    val (bg, fg, brandCode) = resolvePassBrandColors(pass, matched)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = bg.copy(alpha = 0.92f),
        modifier = modifier.heightIn(min = 78.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (com.skyguard.flight.BuildConfig.DEBUG) {
                CarrierLogo(brandCode, carrierPalette(brandCode, matched?.airlineName)?.mark, fg)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (totalOthers > 1) stringResource(R.string.wallet_more_flights, totalOthers) else (pass.flightNumber ?: stringResource(R.string.wallet_next_flight)),
                    color = fg,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val info = listOfNotNull(
                    pass.routeLabel ?: uiDate(pass.flightDateIso),
                    if (group.size > 1) "×${group.size}" else null,
                ).joinToString(" · ")
                Text(
                    info.ifBlank { stringResource(R.string.wallet_show_all) },
                    color = fg.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LoungeQuickTile(
    profileLoungeCodes: List<ProfileLoungeCode>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val first = profileLoungeCodes.firstOrNull()
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.heightIn(min = 78.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                first?.service ?: stringResource(R.string.wallet_lounge_tile_title),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    profileLoungeCodes.isEmpty() -> stringResource(R.string.wallet_lounge_tile_empty)
                    profileLoungeCodes.size == 1 -> stringResource(R.string.wallet_lounge_tile_one)
                    else -> stringResource(R.string.wallet_lounge_tile_many, profileLoungeCodes.size)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
