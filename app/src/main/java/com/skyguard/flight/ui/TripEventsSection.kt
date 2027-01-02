package com.skyguard.flight.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.skyguard.flight.*
import com.skyguard.flight.ui.theme.SkyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

private fun formatMoney(amount: Double, currency: String, locale: java.util.Locale): String {
    val nf = NumberFormat.getNumberInstance(locale).apply {
        maximumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
        minimumFractionDigits = 0
    }
    return "${nf.format(amount)} $currency"
}

@Composable
internal fun TripLedgerSummaryCard(
    events: List<TripEvent>,
    showInactive: Boolean,
    onToggleShowInactive: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val locale = remember(context) { context.uiLocale() }
    val sky = SkyTheme.colors
    var expanded by remember { mutableStateOf(false) }
    var useFxBuffer by remember { mutableStateOf(true) }
    val summary = remember(events) { summarizeTripLedger(events) }
    if (!summary.hasFinancials) return

    val dueMap = if (useFxBuffer) summary.dueWithBufferByCurrency else summary.dueByCurrency
    val dueLine = dueMap.entries.joinToString(" · ") { formatMoney(it.value, it.key, locale) }
    val paidLine = summary.paidByCurrency.entries.joinToString(" · ") { formatMoney(it.value, it.key, locale) }
    val depPeakLine = summary.depositPeakByCurrency.entries.joinToString(" · ") { formatMoney(it.value, it.key, locale) }
    val depSumLine = summary.depositSumByCurrency.entries.joinToString(" · ") { formatMoney(it.value, it.key, locale) }
    val nextDeadline = summary.deadlines.firstOrNull()

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    tr("Бюджет, депозиты и отмены", "Budget, deposits & cancellations"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = sky.heading,
                )
                val preview = listOfNotNull(
                    dueLine.takeIf(String::isNotBlank)?.let { tr("К оплате: ", "Due: ") + it },
                    depPeakLine.takeIf(String::isNotBlank)?.let { tr("Депозит (пик): ", "Deposit peak: ") + it },
                    nextDeadline?.let {
                        tr("Отмена до ", "Cancel by ") + (uiDate(it.untilDate.take(10)) ?: it.untilDate)
                    },
                ).joinToString(" · ")
                if (preview.isNotBlank()) {
                    Text(preview, style = MaterialTheme.typography.bodySmall, color = sky.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = sky.accent,
            )
        }
        if (expanded) {
            HorizontalDivider(color = sky.line)
            if (paidLine.isNotBlank()) {
                Text(
                    tr("Оплачено: ", "Paid: ") + paidLine,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = sky.good,
                )
            }
            if (dueLine.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        (if (useFxBuffer) tr("К оплате (+3% FX): ", "Due (+3% FX): ") else tr("К оплате на месте: ", "Due at property: ")) + dueLine,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = sky.heading,
                        modifier = Modifier.weight(1f),
                    )
                    FilterChip(
                        selected = useFxBuffer,
                        onClick = { useFxBuffer = !useFxBuffer },
                        label = { Text("+3% FX", fontSize = 11.sp) },
                    )
                }
            }
            if (depSumLine.isNotBlank()) {
                Text(
                    tr("Депозиты (холд): пик ", "Deposit holds: peak ") + depPeakLine +
                        if (depSumLine != depPeakLine) tr(" · всего ", " · total ") + depSumLine else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = sky.warn,
                )
            }
            if (summary.deadlines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    summary.deadlines.take(3).forEach { dl ->
                        Text(
                            "⏳ ${dl.title} · " + tr("бесплатная отмена до ", "free cancel until ") +
                                (uiDate(dl.untilDate.take(10)) ?: dl.untilDate),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (dl.urgent) sky.warn else sky.muted,
                            fontWeight = if (dl.urgent) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
            if (summary.inactiveCount > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = !showInactive,
                        onClick = { onToggleShowInactive(false) },
                        label = { Text(tr("Активные", "Active") + " (${summary.activeCount})", fontSize = 12.sp) },
                    )
                    FilterChip(
                        selected = showInactive,
                        onClick = { onToggleShowInactive(true) },
                        label = { Text(tr("С отменёнными", "With cancelled") + " (${summary.activeCount + summary.inactiveCount})", fontSize = 12.sp) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun TripEventCard(
    event: TripEvent,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onShowTaxi: () -> Unit,
    onOpenDoc: (File, String?) -> Unit,
) {
    val context = LocalContext.current
    val locale = remember(context) { context.uiLocale() }
    val kind = event.eventKind
    val status = event.statusKind
    val sky = SkyTheme.colors
    val docFile = remember(event.id, event.docFileName) { TripEventStore.findDocFile(context, event.id) }

    SectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
            ) {
                Text(
                    text = "${kind.glyph} ${kind.label()}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            if (!event.bookingStatus.isNullOrBlank()) {
                val (sBg, sFg) = when (status) {
                    TripBookingStatus.PAID -> sky.goodBg to sky.good
                    TripBookingStatus.PAY_LATER -> sky.infoBg to sky.accent
                    TripBookingStatus.CANCELLED, TripBookingStatus.REFUNDED -> sky.track to sky.muted
                    TripBookingStatus.CONFIRMED -> sky.track to sky.body
                }
                Surface(shape = RoundedCornerShape(999.dp), color = sBg) {
                    Text(
                        text = status.label(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = sFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            event.confirmationCode?.takeIf(String::isNotBlank)?.let { pnr ->
                Surface(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("PNR", pnr))
                        Toast.makeText(context, tr("Код скопирован", "Code copied"), Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                ) {
                    Text(
                        text = "PNR · $pnr",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Outlined.Edit,
                    contentDescription = tr("Изменить бронь", "Edit booking"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = tr("Удалить бронь", "Delete booking"),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Text(
            text = event.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (event.isInactive) sky.muted else sky.heading,
            textDecoration = if (event.isInactive) TextDecoration.LineThrough else TextDecoration.None,
        )

        val d1 = uiDate(event.startDate) ?: event.startDate
        val d2 = event.endDate?.let { uiDate(it) ?: it }
        val nights = event.nightsCount()
        val dateText = buildString {
            append(listOfNotNull(d1, event.startTime).joinToString(" "))
            if (!d2.isNullOrBlank() || !event.endTime.isNullOrBlank()) {
                append(" → ")
                append(listOfNotNull(d2?.takeIf { it != d1 }, event.endTime).joinToString(" "))
            }
            if (nights != null) {
                append(" · ")
                append(tr("Ночей: %1\$d", "Nights: %1\$d").format(java.util.Locale.ROOT, nights))
            }
        }
        Text(
            text = dateText,
            style = MaterialTheme.typography.bodySmall,
            color = sky.muted,
        )

        if (!event.fromStation.isNullOrBlank() && !event.toStation.isNullOrBlank()) {
            Text(
                text = "${event.fromStation} → ${event.toStation}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = sky.heading,
            )
        }

        val ccy = event.currency?.trim()?.uppercase()?.takeIf { it.length == 3 }
        val cost = event.effectiveCost()
        val chips = listOfNotNull(
            event.trainNumber?.takeIf(String::isNotBlank),
            event.coach?.takeIf(String::isNotBlank)?.let { "${tr("Вагон", "Coach")} $it" },
            event.seat?.takeIf(String::isNotBlank)?.let { "${tr("Место", "Seat")} $it" },
            if (event.direct == true) tr("Прямой", "Direct") else null,
            if (ccy != null && cost > 0.0) {
                val shareSuffix = event.shareLabel?.takeIf(String::isNotBlank)?.let { " ($it)" }.orEmpty()
                formatMoney(cost, ccy, locale) + shareSuffix
            } else null,
            if (ccy != null && (event.mandatoryFee ?: 0.0) > 0.0) {
                tr("Сбор ", "Fee ") + formatMoney(event.mandatoryFee!!, ccy, locale)
            } else null,
            if (ccy != null && (event.depositHold ?: 0.0) > 0.0) {
                tr("Депозит ", "Deposit ") + formatMoney(event.depositHold!!, ccy, locale)
            } else null,
            event.cardLabel?.takeIf(String::isNotBlank)?.let { tr("Карта: ", "Card: ") + it },
            event.roomOrDetails?.takeIf(String::isNotBlank),
            event.provider?.takeIf(String::isNotBlank),
        )
        if (chips.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                chips.forEach { chip ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
                    ) {
                        Text(
                            chip,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        event.freeCancelUntil?.takeIf { it.isNotBlank() && !event.isInactive }?.let { until ->
            val daysLeft = runCatching { ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(until.take(10))).toInt() }.getOrNull()
            val urgent = daysLeft != null && daysLeft in 0..7
            Text(
                text = "⏳ " + tr("Бесплатная отмена до ", "Free cancellation until ") + (uiDate(until.take(10)) ?: until),
                style = MaterialTheme.typography.labelSmall,
                color = if (urgent) sky.warn else sky.muted,
                fontWeight = if (urgent) FontWeight.SemiBold else FontWeight.Normal,
            )
        }

        event.address?.takeIf(String::isNotBlank)?.let { addr ->
            Text(addr, style = MaterialTheme.typography.bodySmall, color = sky.muted)
        }

        event.notes?.takeIf(String::isNotBlank)?.let { note ->
            Text(note, style = MaterialTheme.typography.bodySmall, color = sky.body)
        }

        val safeExtUrl = remember(event.externalUrl) { sanitizeTripExternalUrl(event.externalUrl) }
        val hasTaxi = kind == TripEventKind.HOTEL && (!event.address.isNullOrBlank() || !event.localAddress.isNullOrBlank() || !event.localTitle.isNullOrBlank())
        val hasMap = (event.lat != null && event.lon != null) || !event.address.isNullOrBlank()
        if (!event.docFileName.isNullOrBlank() && docFile == null) {
            Text(
                text = "\u26A0 " + tr("Файл вложения отсутствует на устройстве", "Attachment not on this device"),
                style = MaterialTheme.typography.labelSmall,
                color = sky.muted,
            )
        }
        if (hasTaxi || hasMap || docFile != null || safeExtUrl != null) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasTaxi) {
                    FilledTonalButton(
                        onClick = onShowTaxi,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("\uD83D\uDE95 " + tr("Таксисту", "Show to taxi"), style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (hasMap) {
                    OutlinedButton(
                        onClick = {
                            val uri = if (event.lat != null && event.lon != null) {
                                Uri.parse("geo:${event.lat},${event.lon}?q=${event.lat},${event.lon}(${Uri.encode(event.title)})")
                            } else {
                                Uri.parse("geo:0,0?q=${Uri.encode(listOfNotNull(event.title, event.address).joinToString(", "))}")
                            }
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.75.dp, sky.line),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("\uD83D\uDCCD " + tr("Карта", "Map"), style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (safeExtUrl != null) {
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeExtUrl))) }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.75.dp, sky.line),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("\uD83D\uDD17 " + tr("Ссылка", "Link"), style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (docFile != null) {
                    OutlinedButton(
                        onClick = { onOpenDoc(docFile, event.docMime) },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.75.dp, sky.line),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        val isImg = docFile.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp") || event.docMime?.startsWith("image/", true) == true
                        val docLabel = when {
                            isImg -> tr("Скриншот", "Screenshot")
                            kind == TripEventKind.HOTEL -> tr("Ваучер", "Voucher")
                            else -> tr("Билет", "Ticket")
                        }
                        Text("\uD83D\uDCC4 $docLabel", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TaxiDriverDialog(event: TripEvent, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val mainTitle = event.localTitle?.takeIf(String::isNotBlank) ?: event.title
    val mainAddress = event.localAddress?.takeIf(String::isNotBlank) ?: event.address.orEmpty()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    tr("Покажите этот экран водителю", "Show this screen to the driver"),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = mainTitle,
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (mainTitle != event.title) {
                    Text(event.title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (mainAddress.isNotBlank()) {
                    Text(
                        text = mainAddress,
                        fontSize = 20.sp,
                        lineHeight = 27.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (!event.localAddress.isNullOrBlank() && !event.address.isNullOrBlank() && event.localAddress != event.address) {
                    Text(event.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    if (mainAddress.isNotBlank()) {
                        OutlinedButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Address", "$mainTitle, $mainAddress"))
                            Toast.makeText(context, tr("Скопировано", "Copied"), Toast.LENGTH_SHORT).show()
                        }) {
                            Text(tr("Скопировать адрес", "Copy address"))
                        }
                    }
                    Button(onClick = onDismiss) {
                        Text(tr("Закрыть", "Close"))
                    }
                }
            }
        }
    }
}

@Composable
internal fun OfflineHtmlDocDialog(title: String, html: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, tr("Закрыть", "Close"))
                    }
                }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.blockNetworkLoads = true
                            loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                        }
                    },
                )
            }
        }
    }
}

private fun decodeSampledBitmap(path: String, maxDim: Int = 2048): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(path, opts)
}

@Composable
internal fun OfflineImageDocDialog(title: String, file: File, onDismiss: () -> Unit) {
    val bmp = remember(file.absolutePath) { runCatching { decodeSampledBitmap(file.absolutePath) }.getOrNull() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, tr("Закрыть", "Close"))
                    }
                }
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(8.dp),
                    )
                } else {
                    Text(
                        tr("Не удалось открыть изображение.", "Could not open image."),
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

internal fun openLocalTripDocument(
    context: Context,
    file: File,
    mime: String?,
    onShowHtml: (String, String) -> Unit,
    onShowImage: (String, File) -> Unit = { _, _ -> },
) {
    val isImg = file.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp") || mime?.startsWith("image/", true) == true
    if (isImg) {
        onShowImage(file.name, file)
        return
    }
    val isPdf = file.extension.equals("pdf", true) || mime?.contains("pdf", true) == true
    if (isPdf) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, tr("Не удалось открыть PDF.", "Could not open PDF."), Toast.LENGTH_SHORT).show()
        }
        return
    }
    val raw = runCatching { file.readText(StandardCharsets.UTF_8) }.getOrDefault("")
    val content = if (file.extension.equals("eml", true) || mime?.contains("rfc822", true) == true) {
        TripDocumentParser.decodeEmlToHtmlOrText(raw)
    } else raw
    val safeHtml = if (content.contains("<html", true) || content.contains("<body", true) || content.contains("<div", true)) {
        content
    } else {
        "<html><body style='font-family:sans-serif;padding:16px;white-space:pre-wrap'>" +
            android.text.TextUtils.htmlEncode(content) +
            "</body></html>"
    }
    onShowHtml(file.name, safeHtml)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddTripEventDialog(
    initial: TripEvent? = null,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember(initial?.id) { mutableStateOf(initial?.eventKind ?: TripEventKind.HOTEL) }
    var bookingStatus by remember(initial?.id) { mutableStateOf(initial?.statusKind ?: TripBookingStatus.CONFIRMED) }
    var title by remember(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var startDate by remember(initial?.id) { mutableStateOf(initial?.startDate ?: LocalDate.now().toString()) }
    var endDate by remember(initial?.id) { mutableStateOf(initial?.endDate.orEmpty()) }
    var confirmation by remember(initial?.id) { mutableStateOf(initial?.confirmationCode.orEmpty()) }
    var address by remember(initial?.id) { mutableStateOf(initial?.address.orEmpty()) }
    var localAddress by remember(initial?.id) { mutableStateOf(initial?.localAddress.orEmpty()) }
    var roomOrDetails by remember(initial?.id) { mutableStateOf(initial?.roomOrDetails.orEmpty()) }
    var notes by remember(initial?.id) { mutableStateOf(initial?.notes.orEmpty()) }
    var externalUrl by remember(initial?.id) { mutableStateOf(initial?.externalUrl.orEmpty()) }
    var priceText by remember(initial?.id) { mutableStateOf(initial?.priceAmount?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty()) }
    var currency by remember(initial?.id) { mutableStateOf(initial?.currency ?: "USD") }
    var feeText by remember(initial?.id) { mutableStateOf(initial?.mandatoryFee?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty()) }
    var depositText by remember(initial?.id) { mutableStateOf(initial?.depositHold?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty()) }
    var shareText by remember(initial?.id) { mutableStateOf(initial?.shareLabel ?: initial?.personalShare?.takeIf { it < 0.999 }?.toString().orEmpty()) }
    var freeCancelUntil by remember(initial?.id) { mutableStateOf(initial?.freeCancelUntil.orEmpty()) }
    var cardLabel by remember(initial?.id) { mutableStateOf(initial?.cardLabel.orEmpty()) }
    var financeOpen by remember(initial?.id) {
        mutableStateOf(
            initial?.priceAmount != null || initial?.depositHold != null ||
                !initial?.freeCancelUntil.isNullOrBlank() || !initial?.bookingStatus.isNullOrBlank(),
        )
    }
    var pendingBytes by remember(initial?.id) { mutableStateOf<ByteArray?>(null) }
    var pendingName by remember(initial?.id) { mutableStateOf(initial?.docFileName) }
    var pendingMime by remember(initial?.id) { mutableStateOf(initial?.docMime) }
    var importHint by remember(initial?.id) { mutableStateOf<String?>(null) }
    var saving by remember(initial?.id) { mutableStateOf(false) }
    var attemptedSave by remember(initial?.id) { mutableStateOf(false) }
    var datePickerTarget by remember(initial?.id) { mutableStateOf<String?>(null) }
    val dateValidation = remember(startDate, endDate, freeCancelUntil) {
        validateTripEventDates(startDate, endDate, freeCancelUntil)
    }
    val showStartErr = dateValidation.startError != null && (attemptedSave || startDate.trim().length >= 10)
    val showEndErr = dateValidation.endError != null && (attemptedSave || endDate.trim().length >= 10)
    val showCancelErr = dateValidation.cancelError != null && (attemptedSave || freeCancelUntil.trim().length >= 10)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val name = BarcodeCodec.queryDisplayName(context, uri) ?: "booking"
                    val mime = context.contentResolver.getType(uri)
                    val bytes = TripEventStore.readBoundedBytes(context, uri) ?: return@runCatching Triple(null as ByteArray?, name, mime)
                    Triple(bytes, name, mime)
                }.getOrNull()
            } ?: return@launch
            val (bytes, name, mime) = loaded
            if (bytes == null) {
                importHint = tr("Файл слишком большой (макс. 12 МБ).", "File is too large (max 12 MB).")
                return@launch
            }
            if (!TripEventStore.hasValidDocSignature(bytes, name, mime)) {
                importHint = tr("Файл не распознан или повреждён.", "File is invalid or unsupported.")
                return@launch
            }
            val parsed = withContext(Dispatchers.Default) {
                TripDocumentParser.parseDocumentBytes(bytes, name, mime)
            }
            if (parsed.size > 1 && initial == null) {
                withContext(Dispatchers.IO) {
                    parsed.forEach { ev ->
                        val savedFile = TripEventStore.saveDocBytes(context, ev.id, bytes, name, mime)
                        TripEventStore.upsert(context, if (savedFile != null) ev else ev.copy(docFileName = null, docMime = null))
                    }
                }
                Toast.makeText(
                    context,
                    tr("Добавлено броней: %1\$d", "Imported bookings: %1\$d").format(java.util.Locale.ROOT, parsed.size),
                    Toast.LENGTH_SHORT,
                ).show()
                onSaved()
                onDismiss()
                return@launch
            }
            pendingBytes = bytes
            pendingName = name
            pendingMime = mime
            val single = parsed.firstOrNull()
            val isImg = mime?.startsWith("image/", true) == true ||
                name.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "webp")
            if (single != null) {
                kind = single.eventKind
                title = single.title
                startDate = single.startDate
                endDate = single.endDate.orEmpty()
                confirmation = single.confirmationCode.orEmpty()
                address = single.address.orEmpty()
                roomOrDetails = single.roomOrDetails.orEmpty()
                single.priceAmount?.let { priceText = it.toString(); financeOpen = true }
                single.currency?.let { currency = it }
                single.freeCancelUntil?.let { freeCancelUntil = it; financeOpen = true }
                importHint = tr("Прикреплено локально: %1\$s", "Attached locally: %1\$s").format(java.util.Locale.ROOT, name)
            } else if (isImg) {
                importHint = tr("Скриншот прикреплён локально: %1\$s", "Screenshot attached locally: %1\$s").format(java.util.Locale.ROOT, name)
            } else {
                importHint = tr("Бронирования в файле не распознаны. Поля можно заполнить вручную.", "No bookings recognized in this file. You can fill in the fields manually.")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initial == null) tr("Отель / Поезд / Бронь", "Hotel / Train / Booking")
                else tr("Изменить бронь", "Edit booking"),
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    tr("Разбирается локально на устройстве · никуда не отправляется", "Parsed locally on device · never uploaded"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = {
                        picker.launch(
                            arrayOf("text/html", "message/rfc822", "application/pdf", "image/png", "image/jpeg", "image/webp", "text/plain", "*/*"),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Outlined.UploadFile, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Импорт HTML / EML / PDF / Фото", "Import HTML / EML / PDF / Photo"))
                }
                importHint?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TripEventKind.entries.forEach { k ->
                        FilterChip(
                            selected = kind == k,
                            onClick = { kind = k },
                            label = { Text("${k.glyph} ${k.label()}") },
                        )
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(tr("Название или отель", "Title or hotel name")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startDate,
                        onValueChange = { startDate = it },
                        label = { Text(tr("Дата заезда", "Check-in date")) },
                        placeholder = { Text("YYYY-MM-DD") },
                        isError = showStartErr,
                        supportingText = if (showStartErr) {
                            { Text(dateValidation.startError.orEmpty()) }
                        } else null,
                        trailingIcon = {
                            IconButton(onClick = { datePickerTarget = "start" }) {
                                Icon(Icons.Outlined.CalendarMonth, contentDescription = tr("Выбрать дату", "Choose date"))
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = endDate,
                        onValueChange = { endDate = it },
                        label = { Text(tr("Дата выезда", "Check-out date")) },
                        placeholder = { Text("YYYY-MM-DD") },
                        isError = showEndErr,
                        supportingText = if (showEndErr) {
                            { Text(dateValidation.endError.orEmpty()) }
                        } else null,
                        trailingIcon = {
                            IconButton(onClick = { datePickerTarget = "end" }) {
                                Icon(Icons.Outlined.CalendarMonth, contentDescription = tr("Выбрать дату", "Choose date"))
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = confirmation,
                    onValueChange = { confirmation = it },
                    label = { Text(tr("Код брони / PIN", "Confirmation / PIN")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(tr("Адрес", "Address")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = localAddress,
                    onValueChange = { localAddress = it },
                    label = { Text(tr("Название или адрес на местном языке (для такси)", "Local name or address (for taxi)")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = roomOrDetails,
                    onValueChange = { roomOrDetails = it },
                    label = { Text(tr("Номер / детали", "Room / details")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = externalUrl,
                    onValueChange = { externalUrl = it },
                    label = { Text(tr("Ссылка на бронь или карту (https://…)", "Booking or map link (https://…)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(tr("Заметки", "Notes")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { financeOpen = !financeOpen },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                tr("Оплата, депозит и отмена", "Payment, deposit & cancellation"),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Icon(
                                if (financeOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                            )
                        }
                        if (financeOpen) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                TripBookingStatus.entries.forEach { st ->
                                    FilterChip(
                                        selected = bookingStatus == st,
                                        onClick = { bookingStatus = st },
                                        label = { Text(st.label(), fontSize = 12.sp) },
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = priceText,
                                    onValueChange = { priceText = it },
                                    label = { Text(tr("Сумма", "Price")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.3f),
                                )
                                OutlinedTextField(
                                    value = currency,
                                    onValueChange = { currency = it.uppercase().take(3) },
                                    label = { Text(tr("Валюта", "Currency")) },
                                    placeholder = { Text("USD") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.9f),
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = feeText,
                                    onValueChange = { feeText = it },
                                    label = { Text(tr("Обязат. сбор", "Mandatory fee")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = depositText,
                                    onValueChange = { depositText = it },
                                    label = { Text(tr("Депозит (холд)", "Deposit hold")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = shareText,
                                    onValueChange = { shareText = it },
                                    label = { Text(tr("Доля (напр. 1/4)", "Share (e.g. 1/4)")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = cardLabel,
                                    onValueChange = { cardLabel = it.take(24) },
                                    label = { Text(tr("Ярлык карты", "Card label")) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            OutlinedTextField(
                                value = freeCancelUntil,
                                onValueChange = { freeCancelUntil = it },
                                label = { Text(tr("Бесплатная отмена до", "Free cancellation until")) },
                                placeholder = { Text("YYYY-MM-DD") },
                                isError = showCancelErr,
                                supportingText = if (showCancelErr) {
                                    { Text(dateValidation.cancelError.orEmpty()) }
                                } else null,
                                trailingIcon = {
                                    IconButton(onClick = { datePickerTarget = "cancel" }) {
                                        Icon(Icons.Outlined.CalendarMonth, contentDescription = tr("Выбрать дату", "Choose date"))
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !saving && title.isNotBlank(),
                onClick = {
                    if (saving) return@Button
                    attemptedSave = true
                    val validation = validateTripEventDates(startDate, endDate, freeCancelUntil)
                    if (!validation.isValid) {
                        if (validation.cancelError != null) financeOpen = true
                        return@Button
                    }
                    saving = true
                    val priceVal = priceText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
                    val feeVal = feeText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
                    val depVal = depositText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
                    val ccyVal = currency.trim().uppercase().takeIf { it.matches(Regex("[A-Z]{3}")) && (priceVal != null || feeVal != null || depVal != null) }
                    val shareFrac = parseShareFraction(shareText)
                    val targetId = initial?.id ?: java.util.UUID.randomUUID().toString()
                    val bytesToSave = pendingBytes
                    val nameToSave = pendingName
                    val mimeToSave = pendingMime
                    scope.launch {
                        val candidate = (initial ?: TripEvent(id = targetId, title = title.trim(), startDate = startDate.trim())).copy(
                            kind = kind.wire,
                            title = title.trim(),
                            startDate = startDate.trim(),
                            endDate = endDate.trim().takeIf(String::isNotBlank),
                            confirmationCode = confirmation.trim().takeIf(String::isNotBlank),
                            address = address.trim().takeIf(String::isNotBlank),
                            localAddress = localAddress.trim().takeIf(String::isNotBlank),
                            roomOrDetails = roomOrDetails.trim().takeIf(String::isNotBlank),
                            notes = notes.trim().takeIf(String::isNotBlank),
                            externalUrl = sanitizeTripExternalUrl(externalUrl),
                            bookingStatus = bookingStatus.wire,
                            priceAmount = priceVal,
                            currency = ccyVal,
                            mandatoryFee = feeVal,
                            depositHold = depVal,
                            personalShare = shareFrac,
                            shareLabel = shareText.trim().takeIf(String::isNotBlank),
                            freeCancelUntil = freeCancelUntil.trim().takeIf(String::isNotBlank),
                            cardLabel = sanitizeTripCardLabel(cardLabel),
                            docFileName = if (bytesToSave != null) nameToSave else pendingName,
                            docMime = if (bytesToSave != null) mimeToSave else pendingMime,
                        )
                        val persisted = withContext(Dispatchers.IO) { TripEventStore.upsertChecked(context, candidate) }
                        if (!persisted) {
                            saving = false
                            Toast.makeText(
                                context,
                                tr("Не удалось сохранить изменения. Данные не изменены.", "Could not save changes. Data was not changed."),
                                Toast.LENGTH_SHORT,
                            ).show()
                            return@launch
                        }
                        val docSaved = withContext(Dispatchers.IO) {
                            bytesToSave?.let { bytes ->
                                TripEventStore.saveDocBytes(context, targetId, bytes, nameToSave, mimeToSave) != null
                            } ?: true
                        }
                        if (!docSaved) {
                            withContext(Dispatchers.IO) {
                                TripEventStore.upsertChecked(
                                    context,
                                    candidate.copy(docFileName = initial?.docFileName, docMime = initial?.docMime),
                                )
                            }
                        }
                        saving = false
                        Toast.makeText(
                            context,
                            if (docSaved) tr("Бронь сохранена", "Booking saved")
                            else tr("Бронь сохранена, но файл не удалось прикрепить (макс. 12 МБ).", "Booking saved, but the file could not be attached (max 12 MB)."),
                            Toast.LENGTH_SHORT,
                        ).show()
                        onSaved()
                        onDismiss()
                    }
                },
            ) { Text(tr("Сохранить", "Save")) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )

    datePickerTarget?.let { target ->
        val currentRaw = when (target) {
            "start" -> startDate
            "end" -> endDate.ifBlank { startDate }
            else -> freeCancelUntil.take(10).ifBlank { startDate }
        }
        val initialMillis = runCatching {
            LocalDate.parse(currentRaw.trim().take(10)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrElse { System.currentTimeMillis() }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { datePickerTarget = null },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        when (target) {
                            "start" -> startDate = picked
                            "end" -> endDate = picked
                            else -> {
                                val trimmed = freeCancelUntil.trim()
                                freeCancelUntil = if (trimmed.length > 10 && isValidIsoCancelDeadline(trimmed)) {
                                    picked + trimmed.substring(10)
                                } else picked
                            }
                        }
                    }
                    datePickerTarget = null
                }) { Text(tr("Готово", "Done")) }
            },
            dismissButton = {
                TextButton(onClick = { datePickerTarget = null }) { Text(tr("Отмена", "Cancel")) }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}
