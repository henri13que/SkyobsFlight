package com.skyguard.flight

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cross-platform encrypted wallet backup (.skyobs-wallet), wire-compatible with
 * skyguard-web/skyobs-backup.mjs ("SkyWal01" + 16B salt + 12B IV + AES-256-GCM, PBKDF2 600k).
 * Schema v2 transfers baggageItems, loungeCards, travelWalletItems, boardingPasses, tickets, and guestPassIds
 * (backward-compatible with v1 files).
 */
internal data class WalletBackupBundle(
    val baggageItems: List<BaggageItem>,
    val loungeCards: List<ProfileLoungeCode>,
    val travelWalletItems: List<TravelWalletItem>,
    val boardingPasses: List<BoardingPass> = emptyList(),
    val tickets: List<TicketRecord> = emptyList(),
    val guestPassIds: Set<String> = emptySet(),
    val tripEvents: List<TripEvent> = emptyList(),
)

internal object WalletBackup {
    private val header = "SkyWal01".toByteArray()
    private const val LIMIT = 16_777_216
    private const val ITERATIONS = 600_000
    private val gson = Gson()

    private data class WireBaggage(
        val id: String? = null,
        val passId: String? = null,
        val kind: String? = null,
        val status: String? = null,
        val label: String? = null,
        val tagNumber: String? = null,
        val weightKg: Double? = null,
        val notes: String? = null,
        val updatedAt: Long? = null,
    )

    private data class WireLounge(
        val id: String? = null,
        val service: String? = null,
        val rawValue: String? = null,
        val payload: String? = null,
        val format: String? = null,
    )

    private data class WireTravelItem(
        val id: String? = null,
        val kind: String? = null,
        val title: String? = null,
        val subtitle: String? = null,
        val code: String? = null,
        val validUntil: String? = null,
        val phone: String? = null,
        val notes: String? = null,
        val qrPayload: String? = null,
        val addedAt: Long? = null,
    )

    private data class WirePass(
        val id: String? = null,
        val rawValue: String? = null,
        val raw: String? = null,
        val format: String? = null,
        val barcodeFormat: String? = null,
        val displayFormat: String? = null,
        val source: String? = null,
        val addedAt: Long? = null,
        val archivedAt: Long? = null,
        val passengerName: String? = null,
        val passenger: String? = null,
        val pnr: String? = null,
        val fromIata: String? = null,
        val from: String? = null,
        val toIata: String? = null,
        val to: String? = null,
        val flightNumber: String? = null,
        val number: String? = null,
        val flightDateIso: String? = null,
        val date: String? = null,
        val seat: String? = null,
        val fastTrackCode: String? = null,
        val loungeAccessCode: String? = null,
        val loungeProvider: String? = null,
        val baggageInfo: String? = null,
    )

    private data class WireTicket(
        val id: String? = null,
        val pnr: String? = null,
        val ticketNumber: String? = null,
        val route: String? = null,
        val vendor: String? = null,
        val baggageFare: String? = null,
        val price: String? = null,
        val addedAt: Long? = null,
    )

    private data class WireBundle(
        val schemaVersion: Int = 2,
        val timestamp: Long = System.currentTimeMillis(),
        val baggageItems: List<WireBaggage>? = null,
        val loungeCards: List<WireLounge>? = null,
        val travelWalletItems: List<WireTravelItem>? = null,
        val boardingPasses: List<WirePass>? = null,
        val tickets: List<WireTicket>? = null,
        val guestPassIds: List<String>? = null,
        val tripEvents: List<TripEvent>? = null,
    )

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            key.fill(0)
            updateAAD(header)
        }
    }

    private fun BaggageKind.toWire(): String = when (this) {
        BaggageKind.CHECKED -> "checked"
        BaggageKind.CABIN -> "cabin"
        BaggageKind.SPECIAL -> "special"
    }

    private fun parseBaggageKind(raw: String?): BaggageKind = when (raw?.trim()?.lowercase()) {
        "cabin" -> BaggageKind.CABIN
        "special" -> BaggageKind.SPECIAL
        else -> BaggageKind.CHECKED
    }

    private fun BaggageStatus.toWire(): String = when (this) {
        BaggageStatus.AT_HOME -> "home"
        BaggageStatus.DROPPED -> "dropped"
        BaggageStatus.IN_TRANSIT -> "transit"
        BaggageStatus.RECEIVED -> "received"
        BaggageStatus.DELAYED -> "delayed"
    }

    private fun parseBaggageStatus(raw: String?): BaggageStatus = when (raw?.trim()?.lowercase()) {
        "home", "at_home" -> BaggageStatus.AT_HOME
        "transit", "in_transit" -> BaggageStatus.IN_TRANSIT
        "received" -> BaggageStatus.RECEIVED
        "delayed" -> BaggageStatus.DELAYED
        else -> BaggageStatus.DROPPED
    }

    private fun parseTravelKind(raw: String?): TravelWalletKind = when (raw?.trim()?.lowercase()) {
        "transit" -> TravelWalletKind.TRANSIT
        "insurance" -> TravelWalletKind.INSURANCE
        "stay" -> TravelWalletKind.STAY
        "entry_doc", "entry" -> TravelWalletKind.ENTRY_DOC
        "esim" -> TravelWalletKind.ESIM
        else -> TravelWalletKind.LOYALTY
    }

    fun encode(bundle: WalletBackupBundle, password: String): ByteArray {
        require(password.length >= 12)
        val wire = WireBundle(
            baggageItems = bundle.baggageItems.map {
                WireBaggage(
                    id = it.id,
                    passId = it.passId,
                    kind = it.kind.toWire(),
                    status = it.status.toWire(),
                    label = it.label,
                    tagNumber = it.tagNumber,
                    weightKg = it.weightKg,
                    notes = it.notes,
                    updatedAt = it.updatedAt,
                )
            },
            loungeCards = bundle.loungeCards.map {
                WireLounge(
                    id = it.id,
                    service = it.service,
                    rawValue = it.rawValue,
                    format = it.format?.name,
                )
            },
            travelWalletItems = bundle.travelWalletItems.map {
                WireTravelItem(
                    id = it.id,
                    kind = it.kind.name.lowercase(),
                    title = it.title,
                    subtitle = it.subtitle,
                    code = it.code,
                    validUntil = it.validUntil,
                    phone = it.phone,
                    notes = it.notes,
                    qrPayload = it.qrPayload,
                    addedAt = it.addedAt,
                )
            },
            boardingPasses = bundle.boardingPasses.map {
                WirePass(
                    id = it.id,
                    rawValue = it.rawValue,
                    raw = it.rawValue,
                    format = it.safeOriginalFormat.name,
                    displayFormat = it.safeDisplayFormat.name,
                    source = it.source,
                    addedAt = it.addedAt,
                    archivedAt = it.archivedAt,
                    passengerName = it.passengerName,
                    passenger = it.passengerName,
                    pnr = it.pnr,
                    fromIata = it.fromIata,
                    from = it.fromIata,
                    toIata = it.toIata,
                    to = it.toIata,
                    flightNumber = it.flightNumber,
                    number = it.flightNumber,
                    flightDateIso = it.flightDateIso,
                    date = it.flightDateIso,
                    seat = it.seat,
                    fastTrackCode = it.fastTrackCode,
                    loungeAccessCode = it.loungeAccessCode,
                    loungeProvider = it.loungeProvider,
                    baggageInfo = it.baggageInfo,
                )
            },
            tickets = bundle.tickets.map {
                WireTicket(
                    id = it.id,
                    pnr = it.pnr,
                    ticketNumber = it.ticketNumber,
                    route = it.route,
                    vendor = it.vendor,
                    baggageFare = it.baggageFare,
                    price = it.price,
                    addedAt = it.addedAt,
                )
            },
            guestPassIds = bundle.guestPassIds.toList(),
            tripEvents = bundle.tripEvents,
        )
        val bytes = gson.toJson(wire).toByteArray(Charsets.UTF_8)
        require(bytes.size + 52 <= LIMIT)
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        return header + salt + iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(bytes)
    }

    fun decode(bytes: ByteArray, password: String): WalletBackupBundle {
        require(bytes.size in 53..LIMIT && bytes.copyOfRange(0, 8).contentEquals(header))
        require(password.isNotEmpty())
        val plain = cipher(Cipher.DECRYPT_MODE, password, bytes.copyOfRange(8, 24), bytes.copyOfRange(24, 36))
            .doFinal(bytes, 36, bytes.size - 36)
        val wire = gson.fromJson(plain.toString(Charsets.UTF_8), WireBundle::class.java)
            ?: error("Invalid wallet backup JSON")
        val baggage = wire.baggageItems.orEmpty().mapNotNull { w ->
            val id = w.id?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val passId = w.passId?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            BaggageItem(
                id = id,
                passId = passId,
                kind = parseBaggageKind(w.kind),
                status = parseBaggageStatus(w.status),
                label = w.label.orEmpty(),
                tagNumber = w.tagNumber,
                weightKg = w.weightKg,
                notes = w.notes,
                updatedAt = w.updatedAt ?: System.currentTimeMillis(),
            ).normalized()
        }
        val lounge = wire.loungeCards.orEmpty().mapNotNull { w ->
            val id = w.id?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val service = w.service?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val raw = (w.rawValue ?: w.payload)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val fmt = w.format?.let { runCatching { BarcodeDisplayFormat.valueOf(it.uppercase()) }.getOrNull() }
                ?: BarcodeDisplayFormat.QR
            ProfileLoungeCode(id = id, service = service, rawValue = raw, format = fmt)
        }
        val travel = wire.travelWalletItems.orEmpty().mapNotNull { w ->
            val id = w.id?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val title = w.title?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            TravelWalletItem(
                id = id,
                kind = parseTravelKind(w.kind),
                title = title,
                subtitle = w.subtitle,
                code = w.code,
                validUntil = w.validUntil,
                phone = w.phone,
                notes = w.notes,
                qrPayload = w.qrPayload,
                addedAt = w.addedAt ?: System.currentTimeMillis(),
            )
        }
        val passes = wire.boardingPasses.orEmpty().mapNotNull { w ->
            val raw = (w.rawValue ?: w.raw).orEmpty()
            fun parseFmt(s: String?): BarcodeDisplayFormat? =
                s?.uppercase()?.replace("_", "")?.replace("-", "")?.let {
                    runCatching { BarcodeDisplayFormat.valueOf(it) }.getOrNull()
                }
            val fmt = parseFmt(w.barcodeFormat ?: w.format) ?: BarcodeDisplayFormat.QR
            val dispFmt = parseFmt(w.displayFormat) ?: fmt
            val dateIso = (w.flightDateIso ?: w.date)?.takeIf(String::isNotBlank)
            val refDate = dateIso?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                ?: java.time.LocalDate.now()
            val base = if (raw.isNotBlank()) {
                IataBcbpParser.parse(raw, fmt, w.source ?: "Backup", refDate)
            } else {
                val id = w.id?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                BoardingPass(id = id, rawValue = "", originalFormat = fmt, displayFormat = dispFmt, source = w.source ?: "Backup")
            }
            base.copy(
                id = w.id?.takeIf(String::isNotBlank) ?: base.id,
                displayFormat = dispFmt,
                addedAt = w.addedAt ?: base.addedAt,
                archivedAt = w.archivedAt?.takeIf { it > 0L },
                passengerName = (w.passengerName ?: w.passenger)?.takeIf(String::isNotBlank) ?: base.passengerName,
                pnr = w.pnr?.takeIf(String::isNotBlank) ?: base.pnr,
                fromIata = (w.fromIata ?: w.from)?.takeIf(String::isNotBlank) ?: base.fromIata,
                toIata = (w.toIata ?: w.to)?.takeIf(String::isNotBlank) ?: base.toIata,
                flightNumber = (w.flightNumber ?: w.number)?.takeIf(String::isNotBlank) ?: base.flightNumber,
                flightDateIso = dateIso ?: base.flightDateIso,
                seat = w.seat?.takeIf(String::isNotBlank) ?: base.seat,
                fastTrackCode = w.fastTrackCode?.takeIf(String::isNotBlank),
                loungeAccessCode = w.loungeAccessCode?.takeIf(String::isNotBlank),
                loungeProvider = w.loungeProvider?.takeIf(String::isNotBlank),
                baggageInfo = w.baggageInfo?.takeIf(String::isNotBlank) ?: base.baggageInfo,
            )
        }
        val tickets = wire.tickets.orEmpty().mapNotNull { w ->
            val id = w.id?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            TicketRecord(
                id = id,
                pnr = w.pnr.orEmpty(),
                ticketNumber = w.ticketNumber.orEmpty(),
                route = w.route.orEmpty(),
                vendor = w.vendor.orEmpty(),
                baggageFare = w.baggageFare.orEmpty(),
                price = w.price.orEmpty(),
                addedAt = w.addedAt ?: System.currentTimeMillis(),
            )
        }
        val guestIds = wire.guestPassIds.orEmpty().filter(String::isNotBlank).toSet()
        val tripEvents = wire.tripEvents.orEmpty()
            .map(TripEvent::sanitized)
            .filter { it.title.isNotBlank() && it.startDate.isNotBlank() }
        return WalletBackupBundle(
            baggageItems = baggage,
            loungeCards = lounge,
            travelWalletItems = travel,
            boardingPasses = passes,
            tickets = tickets,
            guestPassIds = guestIds,
            tripEvents = tripEvents,
        )
    }

    fun applyToDevice(context: android.content.Context, bundle: WalletBackupBundle) {
        BaggageStore.saveAll(context, bundle.baggageItems)
        TravelWalletStore.replaceAll(context, bundle.travelWalletItems)
        if (bundle.tripEvents.isNotEmpty()) {
            TripEventStore.mergeFromBackup(context, bundle.tripEvents)
        }
        if (bundle.tickets.isNotEmpty()) {
            val existingTickets = TicketStore.load(context)
            val mergedTickets = (existingTickets + bundle.tickets).associateBy { it.id }.values.toList()
            TicketStore.save(context, mergedTickets)
        }
        if (bundle.guestPassIds.isNotEmpty()) {
            val mergedGuests = GuestPassStore.load(context) + bundle.guestPassIds
            GuestPassStore.replaceAll(context, mergedGuests)
        }
        context.getSharedPreferences("skyguard_prefs", android.content.Context.MODE_PRIVATE).edit {
            putString("profile_lounge_codes_v1", gson.toJson(bundle.loungeCards))
            if (bundle.boardingPasses.isNotEmpty()) {
                val existing = SkyGuardRepository(context).getSavedBoardingPasses()
                val merged = (existing + bundle.boardingPasses).associateBy { it.id }.values.toList()
                putString("boarding_passes_v1", gson.toJson(merged))
            }
        }
    }
}

@Composable
internal fun WalletBackupPanel(
    profileLoungeCodes: List<ProfileLoungeCode>,
    onRestored: () -> Unit = {},
) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val scope = rememberCoroutineScope()
    var writing by remember { mutableStateOf<Boolean?>(null) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<WalletBackupBundle?>(null) }

    val msgSaved = stringResource(R.string.wb_saved)
    val msgError = stringResource(R.string.wb_error)
    val msgRestored = stringResource(R.string.wb_restored)

    fun reset() { writing = null; password = ""; repeat = "" }
    fun process(uri: Uri?, save: Boolean) {
        val secret = password
        reset()
        if (uri == null || secret.isEmpty()) return
        working = true
        scope.launch {
            try {
                pending = withContext(Dispatchers.IO) {
                    if (save) {
                        val bundle = WalletBackupBundle(
                            baggageItems = BaggageStore.loadAll(context),
                            loungeCards = profileLoungeCodes,
                            travelWalletItems = TravelWalletStore.load(context),
                            boardingPasses = SkyGuardRepository(context).getSavedBoardingPasses(),
                            tickets = TicketStore.load(context),
                            guestPassIds = GuestPassStore.load(context),
                            tripEvents = TripEventStore.load(context),
                        )
                        val bytes = WalletBackup.encode(bundle, secret)
                        requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                        null
                    } else {
                        val data = requireNotNull(resolver.openInputStream(uri)).use { it.readUpTo(16_777_217) }
                        WalletBackup.decode(data, secret)
                    }
                }
                if (save) {
                    BackupReminder.markSaved(context, BackupKind.WALLET)
                    statusText = msgSaved
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                statusText = msgError
            } finally {
                working = false
            }
        }
    }

    val output = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { process(it, true) }
    val input = rememberLauncherForActivityResult(OpenDocument()) { process(it, false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.wb_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.wb_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !working, onClick = { writing = true }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.wb_export)) }
            TextButton(enabled = !working, onClick = { writing = false }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.wb_import)) }
        }
        statusText?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    }

    writing?.let { save ->
        AlertDialog(
            onDismissRequest = { reset() },
            title = { Text(stringResource(if (save) R.string.wb_export else R.string.wb_import)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.wb_password_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it.take(256) },
                        label = { Text(stringResource(R.string.wb_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    if (save) {
                        OutlinedTextField(
                            value = repeat,
                            onValueChange = { repeat = it.take(256) },
                            label = { Text(stringResource(R.string.wb_password_repeat)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = password.length >= 12 && (!save || repeat == password),
                    onClick = {
                        if (save) output.launch("skyobs-wallet.skyobs-wallet") else input.launch(arrayOf("*/*"))
                    },
                    shape = MaterialTheme.shapes.small,
                ) { Text(stringResource(R.string.wb_choose_file)) }
            },
            dismissButton = { TextButton(onClick = { reset() }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.bag_cancel)) } },
        )
    }

    pending?.let { bundle ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.wb_confirm_title)) },
            text = {
                val base = stringResource(
                    R.string.wb_confirm_body,
                    bundle.baggageItems.size,
                    bundle.loungeCards.size,
                    bundle.travelWalletItems.size,
                )
                val extras = listOfNotNull(
                    bundle.boardingPasses.takeIf { it.isNotEmpty() }?.let {
                        tr("Посадочные талоны: ", "Boarding passes: ") + it.size
                    },
                    bundle.tickets.takeIf { it.isNotEmpty() }?.let {
                        stringResource(R.string.tickets_title) + ": " + it.size
                    },
                ).joinToString("\n")
                Text(if (extras.isNotBlank()) "$base\n\n$extras" else base)
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    WalletBackup.applyToDevice(context, bundle)
                    onRestored()
                    statusText = "\u2713 $msgRestored"
                }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.wb_restore)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }, shape = MaterialTheme.shapes.small) { Text(stringResource(R.string.bag_cancel)) } },
        )
    }
}
