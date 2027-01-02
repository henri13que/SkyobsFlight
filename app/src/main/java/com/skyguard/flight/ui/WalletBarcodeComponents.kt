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
import com.skyguard.flight.ui.theme.SkyTheme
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
import com.skyguard.flight.tr
import com.skyguard.flight.uiLocale
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PassAccessButton(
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
                    containerColor = SkyTheme.colors.goodBg,
                    contentColor = SkyTheme.colors.good,
                )
            } else {
                ButtonDefaults.filledTonalButtonColors()
            },
            border = if (saved) BorderStroke(1.dp, SkyTheme.colors.good.copy(alpha = 0.55f)) else null,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            shape = MaterialTheme.shapes.small,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (saved) Icon(Icons.Outlined.CheckCircle, null, modifier = Modifier.size(15.dp))
                    Text(title, fontWeight = FontWeight.SemiBold)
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
                shape = MaterialTheme.shapes.small,
            ) {
                Text(stringResource(R.string.ui_replace_code), fontSize = 12.sp)
            }
        }
    }
}

@Composable
internal fun AccessCodeDialog(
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
            shape = MaterialTheme.shapes.small,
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
                    TextButton(onClick = { isRevealed = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_hide_code)) }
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
internal fun AccessCodeValueBox(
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
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontSize = if (shortCode) 11.sp else 10.sp,
                lineHeight = 16.sp,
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
        shape = MaterialTheme.shapes.small,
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
                    tint = if (copied) SkyTheme.colors.good else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun SmallAccessCodeBox(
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
            .clip(MaterialTheme.shapes.small)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClickLabel = tapLabel, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        shape = MaterialTheme.shapes.small,
        color = Color.White,
        border = BorderStroke(
            width = if (revealed) 2.dp else 1.dp,
            color = if (revealed) SkyTheme.colors.good.copy(alpha = 0.8f) else SkyTheme.colors.good.copy(alpha = 0.35f),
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
                    shape = MaterialTheme.shapes.small,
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
                            fontSize = 12.sp,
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
private fun BarcodeUnavailableFallback(
    rawValue: String,
    format: BarcodeDisplayFormat,
) {
    val context = LocalContext.current
    var showRaw by remember(rawValue, format) { mutableStateOf(false) }
    var copied by remember(rawValue, format) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = tr(
                "Формат %1\$s не поддерживает длину или символы этого кода. Оригинальные данные сохранены без изменений. Можно открыть оригинал или вручную выбрать другой формат (учтите, что не каждый сканер в аэропорту принимает другой формат).",
                "Format %1\$s does not support the length or characters of this code. The original payload is preserved intact. You can inspect the original or manually switch format (note that not every airport scanner accepts another format).",
            ).format(java.util.Locale.ROOT, format.title),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { showRaw = !showRaw },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    if (showRaw) tr("Скрыть оригинал кода", "Hide original payload")
                    else tr("Показать оригинал кода", "Show original payload"),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            TextButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("SkyObs barcode", rawValue))
                    copied = true
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    if (copied) tr("Скопировано", "Copied")
                    else tr("Скопировать оригинал", "Copy original"),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        if (showRaw) {
            Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth().heightIn(max = 120.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = rawValue,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(8.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun BarcodePreviewBox(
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
    originalFormat: BarcodeDisplayFormat? = null,
) {
    val renderState by key(rawValue, format, scannable, encoding) {
        produceState<Pair<ImageBitmap?, Boolean>>(null to false) {
            if (scannable) {
                val bmp = withContext(Dispatchers.Default) {
                    BarcodeCodec.renderBarcodeBitmap(rawValue, format, encoding)?.asImageBitmap()
                }
                value = bmp to true
            } else {
                value = null to false
            }
        }
    }
    val bitmap = renderState.first
    val renderDone = renderState.second
    val formatMismatch = scannable && bitmap != null && originalFormat != null && format != originalFormat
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
            if (scannable && renderDone && bitmap == null) {
                BarcodeUnavailableFallback(rawValue, format)
            } else {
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
            }
            Box(Modifier.heightIn(min = 28.dp), contentAlignment = Alignment.Center) {
                Text(
                    when {
                        scannable && renderDone && bitmap == null -> "${format.title} · " + tr("Формат недоступен для этого кода", "Format unavailable for this payload")
                        large && scannable -> stringResource(R.string.wallet_barcode_double_tap, format.title)
                        large -> stringResource(R.string.ui_boarding_code_hidden)
                        opensFullScreen -> stringResource(R.string.wallet_enlarge_barcode)
                        scannable -> format.title
                        else -> stringResource(R.string.text_open_barcode, format.title)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                )
            }
            if (formatMismatch) {
                Text(
                    text = tr(
                        "Показан формат %1\$s (оригинал: %2\$s). Не каждый сканер в аэропорту принимает другой формат.",
                        "Showing %1\$s (original: %2\$s). Not every airport gate scanner accepts another format.",
                    ).format(java.util.Locale.ROOT, format.title, originalFormat!!.title),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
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
            .clip(MaterialTheme.shapes.small)
            .pointerInput(rawValue, format) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { onDoubleTap() },
                )
            },
        shape = MaterialTheme.shapes.small,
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
                    bitmap = bitmap,
                    contentDescription = stringResource(R.string.text_barcode_format, format.title),
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = sizeModifier,
                )
            } else if (renderDone) {
                BarcodeUnavailableFallback(rawValue, format)
            } else {
                Box(sizeModifier, contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
            }

            Text(
                text = when {
                    scannable && renderDone && bitmap == null -> "${format.title} · " + tr("Формат недоступен для этого кода", "Format unavailable for this payload")
                    scannable -> format.title
                    else -> stringResource(R.string.text_open_barcode, format.title)
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF44506A),
                textAlign = TextAlign.Center,
            )
            if (formatMismatch) {
                Text(
                    text = tr(
                        "Показан формат %1\$s (оригинал: %2\$s). Не каждый сканер в аэропорту принимает другой формат.",
                        "Showing %1\$s (original: %2\$s). Not every airport gate scanner accepts another format.",
                    ).format(java.util.Locale.ROOT, format.title, originalFormat!!.title),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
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
                            originalFormat = pass.safeOriginalFormat,
                        )
                    }
                }

                item { PassControls(pass, trackedFlight) }
                item {
                    SectionCard {
                        PassInfoRows(pass, trackedFlight)
                        if (trackedFlight != null) {
                            TextButton(onClick = { onOpenFlightDetails(trackedFlight) }, shape = MaterialTheme.shapes.small) {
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
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Fast Track
                            val hasFastTrack = !pass.fastTrackCode.isNullOrBlank()
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (hasFastTrack) SkyTheme.colors.goodBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = if (hasFastTrack) BorderStroke(1.dp, SkyTheme.colors.good.copy(alpha = 0.50f)) else null,
                                modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                    .then(if (!hasFastTrack) Modifier.clickable { onAttachFastTrack(pass.id) } else Modifier),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (hasFastTrack) Icon(Icons.Outlined.CheckCircle, null, tint = SkyTheme.colors.good, modifier = Modifier.size(16.dp))
                                            Text("Fast Track", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = if (hasFastTrack) SkyTheme.colors.good else MaterialTheme.colorScheme.onSurface)
                                        }
                                        Text(
                                            text = if (hasFastTrack) stringResource(R.string.ui_source_added) else stringResource(R.string.ui_source_not_added),
                                            fontSize = 12.sp,
                                            color = if (hasFastTrack) SkyTheme.colors.good else MaterialTheme.colorScheme.onSurfaceVariant,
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
                                            shape = MaterialTheme.shapes.small,
                                        ) { Text(stringResource(R.string.ui_replace_code)) }
                                    } else {
                                        Text(stringResource(R.string.ui_fast_track_add_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }

                            // Lounge
                            val hasLounge = !pass.loungeAccessCode.isNullOrBlank()
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = if (hasLounge) SkyTheme.colors.goodBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = if (hasLounge) BorderStroke(1.dp, SkyTheme.colors.good.copy(alpha = 0.50f)) else null,
                                modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                    .then(if (!hasLounge) Modifier.clickable { onAttachLounge(pass.id) } else Modifier),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (hasLounge) Icon(Icons.Outlined.CheckCircle, null, tint = SkyTheme.colors.good, modifier = Modifier.size(16.dp))
                                            Text(stringResource(R.string.ui_lounge_access), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = if (hasLounge) SkyTheme.colors.good else MaterialTheme.colorScheme.onSurface)
                                        }
                                        Text(
                                            text = if (hasLounge) stringResource(R.string.ui_source_added) else stringResource(R.string.ui_source_not_added),
                                            fontSize = 12.sp,
                                            color = if (hasLounge) SkyTheme.colors.good else MaterialTheme.colorScheme.onSurfaceVariant,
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
                                            shape = MaterialTheme.shapes.small,
                                        ) { Text(stringResource(R.string.ui_replace_code)) }
                                    } else {
                                        Text(stringResource(R.string.ui_lounge_add_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                    if (profileLoungeCodes.isNotEmpty()) {
                                        Text(stringResource(R.string.ui_saved_profile_codes), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                        profileLoungeCodes.forEach { savedCode ->
                                            TextButton(onClick = { onAttachLoungeFromProfile(pass.id, savedCode) }, shape = MaterialTheme.shapes.small) {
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
internal fun InlineAccessCodePreview(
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
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (revealed) {
            TextButton(
                onClick = onHide,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                shape = MaterialTheme.shapes.small,
            ) { Text(stringResource(R.string.ui_hide_code)) }
        }
    }
}
