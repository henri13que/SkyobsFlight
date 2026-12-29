package com.skyguard.flight.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.skyguard.flight.AviationRegistry
import com.skyguard.flight.BarcodeCodec
import com.skyguard.flight.BookingTextParser
import com.skyguard.flight.R
import com.skyguard.flight.TicketRecord
import com.skyguard.flight.TicketStore
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.manualFlight
import com.skyguard.flight.tr
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

internal fun formatIsoDateInput(previous: String, raw: String): String {
    val digits = raw.filter(Char::isDigit).take(8)
    val deleting = raw.length < previous.length
    return when {
        digits.length > 6 -> "${digits.substring(0, 4)}-${digits.substring(4, 6)}-${digits.substring(6)}"
        digits.length == 6 && !deleting -> "${digits.substring(0, 4)}-${digits.substring(4, 6)}-"
        digits.length > 4 -> "${digits.substring(0, 4)}-${digits.substring(4)}"
        digits.length == 4 && !deleting -> "$digits-"
        else -> digits
    }
}

private val ISO_DATE_RE = Regex("""\b(20\d{2}-\d{2}-\d{2})\b""")
private val DOT_DATE_RE = Regex("""\b(\d{2})\.(\d{2})\.(20\d{2})\b""")
private val CLOCK_RE = Regex("""\b([01]\d|2[0-3]):([0-5]\d)\b""")
private val ROUTE_PAIR_RE = Regex("""\b([A-Z]{3})\s*(?:\u2192|->|-|\u2013|\u2014)\s*([A-Z]{3})\b""")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddBookingDialog(
    onDismiss: () -> Unit,
    onSaved: (TicketRecord, TrackedFlight?) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rawText by rememberSaveable { mutableStateOf("") }
    var pnr by rememberSaveable { mutableStateOf("") }
    var ticketNo by rememberSaveable { mutableStateOf("") }
    var route by rememberSaveable { mutableStateOf("") }
    var flightNo by rememberSaveable { mutableStateOf("") }
    var date by rememberSaveable { mutableStateOf("") }
    var depTime by rememberSaveable { mutableStateOf("") }
    var vendor by rememberSaveable { mutableStateOf("") }
    var baggageFare by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var alsoTrack by rememberSaveable { mutableStateOf(true) }
    var parsedOnce by remember { mutableStateOf(false) }
    var ocrBusy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun applyParsedText(text: String) {
        val parsed = BookingTextParser.parse(text)
        parsed.pnr?.let { pnr = it }
        parsed.ticketNumber?.let { ticketNo = it }
        parsed.route?.let { route = it }
        parsed.flightNumber?.let { flightNo = it }
        parsed.baggageFare?.let { baggageFare = it }
        parsed.price?.let { price = it }
        if (date.isBlank()) {
            val iso = ISO_DATE_RE.find(text)?.groupValues?.get(1)
                ?: DOT_DATE_RE.find(text)?.let { "${it.groupValues[3]}-${it.groupValues[2]}-${it.groupValues[1]}" }
            if (iso != null) date = iso
        }
        if (depTime.isBlank()) {
            CLOCK_RE.find(text)?.value?.let { depTime = it }
        }
        parsedOnce = true
        val missing = buildList {
            if (pnr.isBlank()) add(tr("PNR", "PNR"))
            if (ticketNo.isBlank()) add(tr("билет", "e-ticket"))
            if (route.isBlank()) add(tr("маршрут", "route"))
            if (flightNo.isBlank()) add(tr("рейс", "flight"))
            if (date.isBlank()) add(tr("дата", "date"))
            if (baggageFare.isBlank()) add(tr("багаж", "baggage"))
        }
        status = if (parsed.hasAny || date.isNotBlank()) {
            if (missing.isEmpty()) tr("\u2713 Все основные поля распознаны. Проверьте перед сохранением.", "\u2713 All key fields detected. Review before saving.")
            else tr("\u2713 Часть полей заполнена. Не найдены: ", "\u2713 Partially filled. Not found: ") + missing.joinToString(", ")
        } else {
            tr("Не удалось распознать PNR, билет или маршрут — заполните поля ниже.", "Could not detect PNR, ticket or route — fill in below.")
        }
    }

    val ocrPicker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ocrBusy = true
        status = tr("Распознаю текст PDF / фото локально…", "Running on-device OCR on PDF / photo…")
        scope.launch {
            val text = runCatching { BarcodeCodec.extractTextFromDocument(context, uri) }.getOrDefault("")
            ocrBusy = false
            if (text.isBlank()) {
                status = tr("Текст не найден в файле. Попробуйте вставить текст письма вручную.", "No text found in file. Try pasting confirmation text manually.")
            } else {
                rawText = text.take(4000)
                applyParsedText(rawText)
            }
        }
    }

    val routeMatch = ROUTE_PAIR_RE.find(route.uppercase())
    val validRoute = routeMatch != null && routeMatch.groupValues[1] != routeMatch.groupValues[2]
    val validDate = date.matches(Regex("""\d{4}-\d{2}-\d{2}""")) &&
        runCatching { java.time.LocalDate.parse(date) }.isSuccess
    val canAlsoTrack = flightNo.isNotBlank() && validRoute && validDate

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { SkyGuardBrandMark(screenTitle = stringResource(R.string.add_booking)) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, stringResource(R.string.ui_close))
                        }
                    },
                )
            },
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).imePadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        tr(
                            "Считайте PDF или скриншот квитанции, вставьте текст письма или введите данные вручную. Всё хранится только на телефоне.",
                            "Scan a PDF or screenshot receipt, paste confirmation text, or enter details manually. Stored locally only.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    OutlinedButton(
                        onClick = { ocrPicker.launch(arrayOf("application/pdf", "image/*")) },
                        enabled = !ocrBusy,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (ocrBusy) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.DocumentScanner, null, Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Распознать PDF / фото (OCR офлайн)", "Scan PDF / photo (offline OCR)"))
                    }
                }
                item {
                    OutlinedTextField(
                        value = rawText,
                        onValueChange = { rawText = it.take(4000) },
                        label = { Text(tr("Текст подтверждения / письма (необязательно)", "Confirmation text / email (optional)")) },
                        minLines = 5, maxLines = 9,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedButton(
                        onClick = { applyParsedText(rawText) },
                        enabled = rawText.isNotBlank() && !ocrBusy,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(tr("Распознать текст брони", "Parse booking text")) }
                }
                if (status.isNotBlank()) {
                    item {
                        Text(
                            status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.startsWith("\u2713")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item {
                    OutlinedTextField(
                        pnr,
                        { pnr = it.uppercase().take(12) },
                        label = { Text(tr("PNR / код брони · ABC123", "PNR / booking code · ABC123")) },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(
                        ticketNo,
                        { ticketNo = it.take(24) },
                        label = { Text(tr("Номер эл. билета (13 цифр)", "E-ticket number (13 digits)")) },
                        supportingText = if (parsedOnce && ticketNo.isBlank()) {{ Text(tr("Не распознано — введите вручную", "Not detected — enter manually")) }} else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(
                        route,
                        { route = it.take(64) },
                        label = { Text(tr("Маршрут · SVO → FCO", "Route · SVO → FCO")) },
                        supportingText = if (parsedOnce && route.isBlank()) {{ Text(tr("Не распознано — введите коды IATA", "Not detected — enter IATA codes")) }} else null,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            flightNo,
                            { flightNo = it.uppercase().take(10) },
                            label = { Text(tr("Рейс · SU2404", "Flight · SU2404")) },
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            date,
                            { date = formatIsoDateInput(date, it) },
                            label = { Text(tr("Дата · YYYY-MM-DD", "Date · YYYY-MM-DD")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1.2f),
                        )
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            depTime,
                            { depTime = formatClockInput(depTime, it) },
                            label = { Text(tr("Вылет · HH:mm", "Dep · HH:mm")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            price,
                            { price = it.take(32) },
                            label = { Text(tr("Цена", "Price")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                item {
                    OutlinedTextField(
                        vendor,
                        { vendor = it.take(64) },
                        label = { Text(tr("Авиакомпания или агентство", "Airline or agency")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(
                        baggageFare,
                        { baggageFare = it.take(120) },
                        label = { Text(tr("Тариф и багаж", "Fare & baggage")) },
                        supportingText = if (parsedOnce && baggageFare.isBlank()) {{ Text(tr("Не распознано — укажите при необходимости", "Not detected — add if needed")) }} else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (canAlsoTrack) {
                    item {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = alsoTrack, onCheckedChange = { alsoTrack = it })
                            Text(
                                tr("Также добавить рейс в «Рейсы»", "Also add flight to Flights"),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                } else {
                    item {
                        Text(
                            tr(
                                "Без номера рейса, маршрута (IATA) и даты сохранится только билет в Кошельке.",
                                "Without flight number, IATA route and date, only the ticket will be saved to Wallet.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item {
                    Button(
                        onClick = {
                            scope.launch {
                                val record = TicketRecord(
                                    id = "tk-" + UUID.randomUUID().toString().take(8),
                                    pnr = pnr.trim(),
                                    ticketNumber = ticketNo.trim(),
                                    route = route.trim(),
                                    vendor = vendor.trim(),
                                    baggageFare = baggageFare.trim(),
                                    price = price.trim(),
                                    addedAt = System.currentTimeMillis(),
                                    flightDate = date.trim(),
                                    flightNumber = flightNo.trim(),
                                )
                                val existing = TicketStore.load(context)
                                TicketStore.save(context, listOf(record) + existing)
                                val tracked = if (alsoTrack && canAlsoTrack && routeMatch != null) {
                                    withTimeoutOrNull(8_000L) { AviationRegistry.airportTimeZonesLoaded.first { it } }
                                    manualFlight(
                                        flightNo.trim(),
                                        date.trim(),
                                        routeMatch.groupValues[1],
                                        routeMatch.groupValues[2],
                                        depTime.trim(),
                                        date.trim(),
                                        "",
                                    )
                                } else null
                                onSaved(record, tracked)
                            }
                        },
                        enabled = !ocrBusy && (pnr.isNotBlank() || ticketNo.isNotBlank() || route.isNotBlank() || flightNo.isNotBlank()),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(tr("Сохранить билет", "Save ticket")) }
                }
            }
        }
    }
}
