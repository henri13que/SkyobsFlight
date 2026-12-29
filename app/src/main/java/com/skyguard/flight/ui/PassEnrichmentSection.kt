package com.skyguard.flight.ui

import com.skyguard.flight.showVisaHints
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.res.stringResource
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
import com.skyguard.flight.R
import com.skyguard.flight.ui.theme.SkyTheme
import com.skyguard.flight.uiLocale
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
    val isEnglish = context.uiLocale().language.equals("en", ignoreCase = true)
    val seatHint = remember(pass.seat, fromPort, toPort, flight?.departure?.bestInstant, flight?.aircraftModel, flight?.aircraftReg, isEnglish) {
        SeatHint.describe(
            seat = pass.seat,
            fromLat = fromPort?.lat,
            fromLon = fromPort?.lon,
            toLat = toPort?.lat,
            toLon = toPort?.lon,
            depInstantMs = flight?.departure?.bestInstant?.toEpochMilli(),
            aircraftModel = flight?.aircraftModel,
            aircraftReg = flight?.aircraftReg,
            english = isEnglish,
        )
    }
    val isInternational = fromPort != null && toPort != null && !fromPort.country.equals(toPort.country, true)
    val visaEval = remember(docsProfile.showVisaHints(), isInternational, toPort?.country, pass.flightDateIso, visaCatalog, docsProfile) {
        if (!docsProfile.showVisaHints() || !isInternational) null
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
                context.getString(R.string.pe_mrz_failed)
            } else {
                val refDate = pass.flightDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
                val daysLeft = ChronoUnit.DAYS.between(refDate, mrz.expiryDate)
                val expNote = when {
                    daysLeft < 0 -> context.getString(R.string.pe_mrz_expired, mrz.expiryDate.toString())
                    daysLeft < 183 -> context.getString(R.string.pe_mrz_exp_soon, daysLeft, mrz.expiryDate.toString())
                    else -> context.getString(R.string.pe_mrz_valid, mrz.expiryDate.toString(), daysLeft)
                }
                val paxMatch = pass.passengerName?.takeIf(String::isNotBlank)?.let { pax ->
                    val up = pax.uppercase()
                    if (up.contains(mrz.family) && up.contains(mrz.given.substringBefore(" "))) context.getString(R.string.pe_mrz_name_ok)
                    else if (up.contains(mrz.family)) context.getString(R.string.pe_mrz_name_partial, pax)
                    else context.getString(R.string.pe_mrz_name_diff, mrz.fullName, pax)
                } ?: context.getString(R.string.pe_mrz_name_missing)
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
            val label = listOfNotNull(stringResource(R.string.pe_ticket_prefix, validatingCode), validatingName).joinToString(" · ")
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Text(label, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), fontSize = 12.sp)
            }
        }
        extractedFromDetails?.eTicket?.let { et ->
            Text("e-ticket: $et", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selfTransferHint) {
            Surface(shape = MaterialTheme.shapes.small, color = SkyTheme.colors.badBg) {
                Text(
                    stringResource(if (docsProfile.showVisaHints()) R.string.pe_self_transfer_visa else R.string.pe_self_transfer),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    fontSize = 12.sp,
                    color = SkyTheme.colors.onBadBg,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        seatHint?.let { hint ->
            Text(stringResource(R.string.pe_seat_hint, pass.seat.orEmpty(), hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (visaEval != null) {
            val bg = when (visaEval.level) {
                VisaCheckLevel.OK -> SkyTheme.colors.goodBg
                VisaCheckLevel.WARN -> SkyTheme.colors.warnBg
                VisaCheckLevel.ERROR -> SkyTheme.colors.badBg
            }
            val fg = when (visaEval.level) {
                VisaCheckLevel.OK -> SkyTheme.colors.onGoodBg
                VisaCheckLevel.WARN -> SkyTheme.colors.onWarnBg
                VisaCheckLevel.ERROR -> SkyTheme.colors.onBadBg
            }
            Surface(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(visaEval.iataUrl.ifBlank { IATA_TIMATIC_URL })))
                    }
                },
                shape = MaterialTheme.shapes.small,
                color = bg,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${com.skyguard.flight.visaScope()} · ${visaEval.badge} (${toPort?.country.orEmpty()}) · Timatic ↗",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                    )
                }
            }
        }
        if (docsProfile.showVisaHints()) {
            MetroFold(stringResource(R.string.pe_mrz_fold), docOpen) { docOpen = !docOpen }
            if (docOpen) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = SkyTheme.colors.goodBg,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            stringResource(R.string.pe_mrz_privacy),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = SkyTheme.colors.onGoodBg,
                        )
                    }
                    visaEval?.let {
                        Text(it.detail, style = MaterialTheme.typography.bodySmall)
                        if (it.caution.isNotBlank()) {
                            Text(it.caution, style = MaterialTheme.typography.labelSmall, color = SkyTheme.colors.warn)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !busy, onClick = {
                            runCatching { photoPicker.launch("image/*") }
                        }, shape = MaterialTheme.shapes.small) { Text(stringResource(if (busy) R.string.pe_mrz_reading else R.string.pe_mrz_photo)) }
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(IATA_TIMATIC_URL)))
                            }
                        }, shape = MaterialTheme.shapes.small) { Text("IATA Timatic ↗") }
                    }
                }
            }
        }
    }

    mrzSummary?.let { text ->
        AlertDialog(
            onDismissRequest = { mrzSummary = null },
            title = { Text(stringResource(R.string.pe_mrz_dialog_title)) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { mrzSummary = null }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.ui_close)) } },
        )
    }
}
