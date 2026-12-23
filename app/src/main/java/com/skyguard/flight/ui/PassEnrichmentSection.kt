package com.skyguard.flight.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.skyguard.flight.AirlineTicketPrefix
import com.skyguard.flight.AviationRegistry
import com.skyguard.flight.BoardingPass
import com.skyguard.flight.DocsProfileStore
import com.skyguard.flight.IATA_TIMATIC_URL
import com.skyguard.flight.MrzParser
import com.skyguard.flight.PassTextExtractor
import com.skyguard.flight.SeatHint
import com.skyguard.flight.TrackedFlight
import com.skyguard.flight.VisaCheckLevel
import com.skyguard.flight.VisaRules
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun PassEnrichmentSection(pass: BoardingPass, flight: TrackedFlight?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fromPort = remember(pass.fromIata) { AviationRegistry.findAirport(pass.fromIata) }
    val toPort = remember(pass.toIata) { AviationRegistry.findAirport(pass.toIata) }
    val visaCatalog = remember { VisaRules.load(context) }
    val docsProfile by DocsProfileStore.observe(context).collectAsState()
    var docOpen by rememberSaveable(pass.id) { mutableStateOf(false) }
    var mrzSummary by remember(pass.id) { mutableStateOf<String?>(null) }
    var busy by remember(pass.id) { mutableStateOf(false) }

    val extractedFromDetails = remember(pass.pkPassDetails) {
        val raw = pass.pkPassDetails.orEmpty().joinToString("\n") { "${it.label} ${it.value}" }
        PassTextExtractor.extract(raw)
    }

    val validatingCode = pass.airlineNumericCode ?: extractedFromDetails?.airlineNumericCode
    val validatingName = remember(validatingCode) { AirlineTicketPrefix.nameFor(validatingCode) }
    val seatHint = remember(pass.seat, fromPort, toPort, flight?.departure?.bestInstant, flight?.aircraftModel, flight?.aircraftReg) {
        SeatHint.describe(
            seat = pass.seat,
            fromLat = fromPort?.lat,
            fromLon = fromPort?.lon,
            toLat = toPort?.lat,
            toLon = toPort?.lon,
            depInstantMs = flight?.departure?.bestInstant?.toEpochMilli(),
            aircraftModel = flight?.aircraftModel,
            aircraftReg = flight?.aircraftReg,
        )
    }
    val isInternational = fromPort != null && toPort != null && !fromPort.country.equals(toPort.country, true)
    val visaEval = remember(docsProfile.enabled, isInternational, toPort?.country, pass.flightDateIso, visaCatalog, docsProfile) {
        if (!docsProfile.enabled || !isInternational) null
        else VisaRules.evaluateDestination(docsProfile, toPort?.country, pass.flightDateIso, visaCatalog)
    }
    val selfTransferHint = extractedFromDetails?.ticketLinkType == "self_transfer"

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    val img = InputImage.fromFilePath(context, uri)
                    val reader = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    try {
                        Tasks.await(reader.process(img)).text
                    } finally {
                        reader.close()
                    }
                }.getOrDefault("")
            }
            val mrz = MrzParser.parse(text)
            mrzSummary = if (mrz == null) {
                "MRZ не распознана или не сошлась контрольная сумма (7-3-1). Попробуйте более чёткое фото нижней строки паспорта."
            } else {
                val refDate = pass.flightDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
                val daysLeft = ChronoUnit.DAYS.between(refDate, mrz.expiryDate)
                val expNote = when {
                    daysLeft < 0 -> "⚠️ Просрочен на дату рейса (${mrz.expiryDate})"
                    daysLeft < 183 -> "⚠️ До окончания менее 6 мес. ($daysLeft дн., до ${mrz.expiryDate})"
                    else -> "✓ Действителен до ${mrz.expiryDate} (запас $daysLeft дн.)"
                }
                val paxMatch = pass.passengerName?.takeIf(String::isNotBlank)?.let { pax ->
                    val up = pax.uppercase()
                    if (up.contains(mrz.family) && up.contains(mrz.given.substringBefore(" "))) "✓ ФИО совпадает с талоном"
                    else if (up.contains(mrz.family)) "⚠️ Совпадает фамилия, проверьте имя ($pax)"
                    else "⚠️ Проверьте ФИО: в паспорте ${mrz.fullName}, в талоне $pax"
                } ?: "Имя в талоне не указано"
                listOf(
                    "${mrz.format} · ${mrz.fullName} · ${mrz.nationality} · №${mrz.number}",
                    paxMatch,
                    expNote,
                ).joinToString("\n")
            }
            busy = false
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!validatingCode.isNullOrBlank()) {
            val label = listOfNotNull("Билет: $validatingCode", validatingName).joinToString(" · ")
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(label, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), fontSize = 12.sp)
            }
        }
        extractedFromDetails?.eTicket?.let { et ->
            Text("e-ticket: $et", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selfTransferHint) {
            Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFF3A1A1F)) {
                Text(
                    if (docsProfile.enabled) "⚠️ Самостоятельная пересадка (self-transfer): проверьте транзитную визу и повторную сдачу багажа!"
                    else "⚠️ Самостоятельная пересадка (self-transfer): проверьте повторную сдачу багажа!",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    fontSize = 12.sp,
                    color = Color(0xFFFFB4AA),
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        seatHint?.let { hint ->
            Text("Место ${pass.seat}: $hint", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (visaEval != null) {
            val bg = when (visaEval.level) {
                VisaCheckLevel.OK -> Color(0xFF143025)
                VisaCheckLevel.WARN -> Color(0xFF302612)
                VisaCheckLevel.ERROR -> Color(0xFF38191E)
            }
            val fg = when (visaEval.level) {
                VisaCheckLevel.OK -> Color(0xFF8EE5BE)
                VisaCheckLevel.WARN -> Color(0xFFFFD580)
                VisaCheckLevel.ERROR -> Color(0xFFFFABA1)
            }
            Surface(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(visaEval.iataUrl.ifBlank { IATA_TIMATIC_URL })))
                    }
                },
                shape = RoundedCornerShape(10.dp),
                color = bg,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${visaEval.badge} (${toPort?.country.orEmpty()}) · Timatic ↗",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                    )
                }
            }
        }
        if (docsProfile.enabled) {
            MetroFold("Паспорт / виза (MRZ · офлайн)", docOpen) { docOpen = !docOpen }
            if (docOpen) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF132A23),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "🔒 Считывание нужно только для удобства ввода: фото и цифры проверяются в памяти, не сохраняются и никуда не отправляются (сверка ICAO 9303).",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFA6E9CA),
                        )
                    }
                    visaEval?.let {
                        Text(it.detail, style = MaterialTheme.typography.bodySmall)
                        if (it.caution.isNotBlank()) {
                            Text(it.caution, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFD580))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !busy, onClick = {
                            runCatching { photoPicker.launch("image/*") }
                        }) { Text(if (busy) "Читаю MRZ…" else "Фото паспорта (MRZ)") }
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(IATA_TIMATIC_URL)))
                            }
                        }) { Text("IATA Timatic ↗") }
                    }
                }
            }
        }
    }

    mrzSummary?.let { text ->
        AlertDialog(
            onDismissRequest = { mrzSummary = null },
            title = { Text("Результат проверки MRZ") },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { mrzSummary = null }) { Text("Закрыть") } },
        )
    }
}
