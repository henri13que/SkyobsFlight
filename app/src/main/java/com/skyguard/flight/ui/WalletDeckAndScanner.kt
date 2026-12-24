package com.skyguard.flight.ui

import android.Manifest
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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.skyguard.flight.AviationRegistry
import com.skyguard.flight.BoardingPass
import com.skyguard.flight.BuildConfig
import com.skyguard.flight.ProfileLoungeCode
import com.skyguard.flight.R
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.WalletTicket
import com.skyguard.flight.boardingBrand
import com.skyguard.flight.carrierPalette
import com.skyguard.flight.matchesBoardingPass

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
                            shape = MaterialTheme.shapes.small,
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
                                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }, shape = MaterialTheme.shapes.small) {
                                    Text(stringResource(R.string.ui_allow_camera))
                                }
                                OutlinedButton(onClick = { filePicker.launch(arrayOf("image/*", "application/pdf")) }, shape = MaterialTheme.shapes.small) {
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
internal fun resolvePassBrandColors(
    pass: BoardingPass,
    trackedFlight: TrackedFlight?,
): Triple<Color, Color, String?> {
    val issued = pass.pkPassFlightFields
    val carrierCode = pass.carrierCode?.takeIf(String::isNotBlank)
        ?: pass.flightNumber?.takeWhile(Char::isLetter)?.takeIf { it.length == 3 }
        ?: pass.flightNumber?.take(2)
    val palette by AviationRegistry.airlineBrandAccents.collectAsStateWithLifecycle()
    val suppliedName = issued?.carrierName ?: trackedFlight?.airlineName
    val brandCode = boardingBrand(carrierCode, suppliedName)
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
internal fun WalletCollapsedPeeks(
    rearGroups: List<List<WalletTicket>>,
    trackedFlights: List<TrackedFlight>,
    peekStep: Dp = 30.dp,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = rearGroups.reversed()
    val peekOverlap = 28.dp
    val totalHeight = peekStep * shown.size + peekOverlap
    val peekShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
    Box(
        modifier = modifier.fillMaxWidth().height(totalHeight).clickable { onExpand() },
        contentAlignment = Alignment.TopCenter,
    ) {
        shown.forEachIndexed { idx, group ->
            val pass = group.first().ticket
            val matched = trackedFlights.singleOrNull { it.matchesBoardingPass(pass) }
            val (bg, fg, brandCode) = resolvePassBrandColors(pass, matched)
            val brush = remember(brandCode, matched?.airlineName) { carrierPalette(brandCode, matched?.airlineName)?.headerBrush() }
            val topOffset = peekStep * idx
            Surface(
                shape = peekShape,
                color = if (brush != null) Color.Transparent else bg,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topOffset)
                    .zIndex(idx.toFloat())
                    .shadow(elevation = 4.dp, shape = peekShape)
                    .then(if (brush != null) Modifier.background(brush) else Modifier)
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
internal fun WalletExpandedFan(
    groups: List<List<WalletTicket>>,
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
            val brush = remember(brandCode, matched?.airlineName) { carrierPalette(brandCode, matched?.airlineName)?.headerBrush() }
            val isSelected = groupId == activeGroupId
            val cardShape = RoundedCornerShape(18.dp)
            Surface(
                onClick = { onSelectGroup(groupId) },
                shape = cardShape,
                color = if (brush != null) Color.Transparent else bg,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = step * idx)
                    .height(cardHeight)
                    .zIndex(idx.toFloat())
                    .shadow(elevation = if (isSelected) 10.dp else 5.dp, shape = cardShape)
                    .then(if (brush != null) Modifier.background(brush) else Modifier)
                    .then(
                        if (isSelected) Modifier.border(1.5.dp, fg.copy(alpha = 0.65f), cardShape)
                        else Modifier.border(0.75.dp, fg.copy(alpha = 0.16f), cardShape),
                    ),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (BuildConfig.DEBUG) {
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
                            shape = RoundedCornerShape(0.dp),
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
internal fun NextFlightQuickTile(
    group: List<WalletTicket>,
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
            if (BuildConfig.DEBUG) {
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
internal fun LoungeQuickTile(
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
