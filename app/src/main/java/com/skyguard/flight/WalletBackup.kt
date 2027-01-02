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
    val rejectedTotal: Int = 0,
    val rejectedByCategory: Map<String, Int> = emptyMap(),
)

internal enum class WalletRestoreMode { MERGE, REPLACE }

internal enum class WalletRollbackState { NONE, COMPLETE, PARTIAL }

internal data class WalletRestoreResult(
    val ok: Boolean,
    val rollbackState: WalletRollbackState,
    val failedCategory: String? = null,
    val failedRollbackCategories: List<String> = emptyList(),
    val recoverySnapshotSaved: Boolean = false,
    val abortedBeforeWrite: Boolean = false,
)

internal interface WalletCategoryStorage {
    fun canSafelyOverwrite(): String? = null
    fun readRaw(category: String): String?
    fun writeRaw(category: String, value: String): Boolean
    fun removeRaw(category: String): Boolean
    fun readPreRestoreSnapshot(): String?
    fun writePreRestoreSnapshot(value: String): Boolean
    fun clearPreRestoreSnapshot(): Boolean
}

internal data class WalletRestorePlan(
    val incoming: WalletBackupBundle,
    val merged: WalletBackupBundle,
    val incomingTotal: Int,
    val existingTotal: Int,
    val newCount: Int,
    val matchingCount: Int,
    val conflictingCount: Int,
    val missingCategories: List<String>,
    val replaceRemovedCount: Int,
    val missingAttachmentsCount: Int,
    val rejectedTotal: Int = 0,
    val rejectedByCategory: Map<String, Int> = emptyMap(),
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
        val messageEncoding: String? = null,
        val pkPassEncoding: String? = null,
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
        val fastTrackFormat: String? = null,
        val loungeAccessCode: String? = null,
        val loungeFormat: String? = null,
        val loungeAccessFormat: String? = null,
        val loungeProvider: String? = null,
        val baggageInfo: String? = null,
    )

    private data class WireTicket(
        val id: String? = null,
        val pnr: String? = null,
        val ticketNumber: String? = null,
        val route: String? = null,
        val flightDate: String? = null,
        val date: String? = null,
        val flightNumber: String? = null,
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

    internal fun parseBarcodeFormat(raw: String?): BarcodeDisplayFormat? {
        val norm = raw?.trim()?.lowercase()?.replace(Regex("[^a-z0-9]"), "").orEmpty()
        return when {
            norm.isEmpty() -> null
            norm.contains("pdf417") -> BarcodeDisplayFormat.PDF417
            norm.contains("aztec") -> BarcodeDisplayFormat.AZTEC
            norm == "qr" || norm == "qrcode" || norm == "pkbarcodeformatqr" -> BarcodeDisplayFormat.QR
            else -> null
        }
    }

    private fun normalizeEncoding(raw: String?): String? {
        val clean = raw?.trim()?.takeIf(String::isNotBlank) ?: return null
        return when (clean.lowercase().replace('_', '-')) {
            "utf-8", "utf8" -> "UTF-8"
            "iso-8859-1", "iso8859-1", "iso88591", "latin1", "latin-1" -> "ISO-8859-1"
            "windows-1252", "cp1252" -> "windows-1252"
            "us-ascii", "ascii" -> "US-ASCII"
            else -> clean.take(32)
        }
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
                val enc = normalizeEncoding(it.pkPassEncoding)
                WirePass(
                    id = it.id,
                    rawValue = it.rawValue,
                    raw = it.rawValue,
                    format = it.safeOriginalFormat.name,
                    barcodeFormat = it.safeOriginalFormat.name,
                    displayFormat = it.displayFormat?.takeIf { d -> d != it.safeOriginalFormat }?.name,
                    messageEncoding = enc,
                    pkPassEncoding = enc,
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
                    fastTrackFormat = it.fastTrackCode?.takeIf(String::isNotBlank)?.let { _ -> it.safeFastTrackFormat.name },
                    loungeAccessCode = it.loungeAccessCode,
                    loungeFormat = it.loungeAccessCode?.takeIf(String::isNotBlank)?.let { _ -> it.safeLoungeFormat.name },
                    loungeAccessFormat = it.loungeAccessCode?.takeIf(String::isNotBlank)?.let { _ -> it.safeLoungeFormat.name },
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
                    flightDate = it.flightDate.takeIf(String::isNotBlank),
                    date = it.flightDate.takeIf(String::isNotBlank),
                    flightNumber = it.flightNumber.takeIf(String::isNotBlank),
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
        val rawBaggage = wire.baggageItems.orEmpty()
        val baggage = rawBaggage.mapNotNull { w ->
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
        val rawLounge = wire.loungeCards.orEmpty()
        val lounge = rawLounge.mapNotNull { w ->
            val id = w.id?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val service = w.service?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val raw = (w.rawValue ?: w.payload)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val fmt = parseBarcodeFormat(w.format) ?: BarcodeDisplayFormat.QR
            ProfileLoungeCode(id = id, service = service, rawValue = raw, format = fmt)
        }
        val rawTravel = wire.travelWalletItems.orEmpty()
        val travel = rawTravel.mapNotNull { w ->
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
        val rawPasses = wire.boardingPasses.orEmpty()
        val passes = rawPasses.mapNotNull { w ->
            val raw = (w.rawValue ?: w.raw).orEmpty()
            val fmt = parseBarcodeFormat(w.barcodeFormat ?: w.format) ?: BarcodeDisplayFormat.QR
            val dispFmt = parseBarcodeFormat(w.displayFormat) ?: fmt
            val dateIso = (w.flightDateIso ?: w.date)?.takeIf(String::isNotBlank)
            val refDate = dateIso?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                ?: java.time.LocalDate.now()
            val hasFlightMeta = !(w.flightNumber ?: w.number).isNullOrBlank() ||
                (!(w.fromIata ?: w.from).isNullOrBlank() && !(w.toIata ?: w.to).isNullOrBlank())
            if (raw.isBlank() && !hasFlightMeta) return@mapNotNull null
            val base = if (raw.isNotBlank()) {
                IataBcbpParser.parse(raw, fmt, w.source ?: "Backup", refDate)
            } else {
                val id = w.id?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                BoardingPass(id = id, rawValue = "", originalFormat = fmt, displayFormat = dispFmt, source = w.source ?: "Backup")
            }
            val enc = normalizeEncoding(w.pkPassEncoding ?: w.messageEncoding)
            base.copy(
                id = w.id?.takeIf(String::isNotBlank) ?: base.id,
                originalFormat = fmt,
                displayFormat = dispFmt,
                pkPassEncoding = enc ?: base.pkPassEncoding,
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
                fastTrackFormat = parseBarcodeFormat(w.fastTrackFormat) ?: base.fastTrackFormat,
                loungeAccessCode = w.loungeAccessCode?.takeIf(String::isNotBlank),
                loungeFormat = parseBarcodeFormat(w.loungeFormat ?: w.loungeAccessFormat) ?: base.loungeFormat,
                loungeProvider = w.loungeProvider?.takeIf(String::isNotBlank),
                baggageInfo = w.baggageInfo?.takeIf(String::isNotBlank) ?: base.baggageInfo,
            )
        }
        val rawTickets = wire.tickets.orEmpty()
        val tickets = rawTickets.mapNotNull { w ->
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
                flightDate = (w.flightDate ?: w.date).orEmpty(),
                flightNumber = w.flightNumber.orEmpty(),
            )
        }
        val guestIds = wire.guestPassIds.orEmpty().filter(String::isNotBlank).toSet()
        val rawEvents = wire.tripEvents.orEmpty()
        val tripEvents = rawEvents
            .map(TripEvent::sanitized)
            .filter { it.title.isNotBlank() && isValidIsoCalendarDate(it.startDate) }
        val rejectedMap = buildMap {
            if (rawBaggage.size > baggage.size) put("baggageItems", rawBaggage.size - baggage.size)
            if (rawLounge.size > lounge.size) put("loungeCards", rawLounge.size - lounge.size)
            if (rawTravel.size > travel.size) put("travelWalletItems", rawTravel.size - travel.size)
            if (rawPasses.size > passes.size) put("boardingPasses", rawPasses.size - passes.size)
            if (rawTickets.size > tickets.size) put("tickets", rawTickets.size - tickets.size)
            if (rawEvents.size > tripEvents.size) put("tripEvents", rawEvents.size - tripEvents.size)
        }
        return WalletBackupBundle(
            baggageItems = baggage,
            loungeCards = lounge,
            travelWalletItems = travel,
            boardingPasses = passes,
            tickets = tickets,
            guestPassIds = guestIds,
            tripEvents = tripEvents,
            rejectedTotal = rejectedMap.values.sum(),
            rejectedByCategory = rejectedMap,
        )
    }

    private data class MatchedPair<T>(
        val existing: T,
        val incoming: T,
        val finalId: String,
    )

    private data class MergeOutcome<T>(
        val merged: List<T>,
        val newCount: Int,
        val matchingCount: Int,
        val conflictingCount: Int,
        val idRemap: Map<String, String> = emptyMap(),
        val matchedPairs: List<MatchedPair<T>> = emptyList(),
    )

    private fun <T> mergeCategory(
        existing: List<T>,
        incoming: List<T>,
        idOf: (T) -> String,
        fingerprintOf: (T) -> String,
        timestampOf: (T) -> Long,
        contentEqual: (T, T) -> Boolean,
        preserveId: (T, String) -> T = { item, _ -> item },
    ): MergeOutcome<T> {
        val out = existing.toMutableList()
        val idRemap = linkedMapOf<String, String>()
        val matchedPairs = mutableListOf<MatchedPair<T>>()
        var newCount = 0
        var matchingCount = 0
        var conflictingCount = 0
        for (inc in incoming) {
            val incId = idOf(inc)
            val incFp = fingerprintOf(inc)
            val idx = out.indexOfFirst { ex ->
                (incId.isNotBlank() && idOf(ex) == incId) || (incFp.isNotBlank() && fingerprintOf(ex) == incFp)
            }
            if (idx == -1) {
                out.add(inc)
                newCount++
                continue
            }
            val ex = out[idx]
            val finalId = idOf(ex).ifBlank { incId }
            if (incId.isNotBlank() && finalId.isNotBlank() && incId != finalId) {
                idRemap[incId] = finalId
            }
            matchedPairs += MatchedPair(ex, inc, finalId)
            if (contentEqual(ex, inc)) {
                matchingCount++
                continue
            }
            conflictingCount++
            // Preserve newer user edits: incoming wins ONLY when strictly newer (keeping existing ID stable).
            if (timestampOf(inc) > timestampOf(ex)) {
                out[idx] = preserveId(inc, finalId)
            }
        }
        return MergeOutcome(out, newCount, matchingCount, conflictingCount, idRemap, matchedPairs)
    }

    fun collectFromDevice(
        context: android.content.Context,
        profileLoungeCodes: List<ProfileLoungeCode>? = null,
    ): WalletBackupBundle {
        val prefs = context.getSharedPreferences("skyguard_prefs", android.content.Context.MODE_PRIVATE)
        val storedLounges = profileLoungeCodes ?: runCatching {
            val raw = prefs.getString("profile_lounge_codes_v1", null)
            if (raw.isNullOrBlank()) emptyList()
            else gson.fromJson(raw, Array<ProfileLoungeCode>::class.java)?.toList().orEmpty()
        }.getOrDefault(emptyList())
        return WalletBackupBundle(
            baggageItems = BaggageStore.loadAll(context),
            loungeCards = storedLounges,
            travelWalletItems = TravelWalletStore.load(context),
            boardingPasses = SkyGuardRepository(context).getSavedBoardingPasses(),
            tickets = TicketStore.load(context),
            guestPassIds = GuestPassStore.load(context),
            tripEvents = TripEventStore.load(context),
        )
    }

    fun planRestore(
        incoming: WalletBackupBundle,
        current: WalletBackupBundle,
        existingDocIds: Set<String> = emptySet(),
    ): WalletRestorePlan {
        // D08: Merge boardingPasses FIRST so passIdRemap keeps baggageItems and guestPassIds aligned with final pass IDs.
        val passM = mergeCategory(
            existing = current.boardingPasses,
            incoming = incoming.boardingPasses,
            idOf = { it.id },
            fingerprintOf = {
                it.rawValue.takeIf(String::isNotBlank)
                    ?: "${it.flightNumber.orEmpty().trim().uppercase()}|${it.fromIata.orEmpty().uppercase()}|${it.toIata.orEmpty().uppercase()}|${it.flightDateIso.orEmpty()}|${it.passengerName.orEmpty().trim().uppercase()}"
            },
            timestampOf = { it.addedAt },
            contentEqual = { a, b ->
                a.rawValue == b.rawValue && a.safeOriginalFormat == b.safeOriginalFormat &&
                    a.safeDisplayFormat == b.safeDisplayFormat &&
                    normalizeEncoding(a.pkPassEncoding) == normalizeEncoding(b.pkPassEncoding) &&
                    a.archivedAt == b.archivedAt &&
                    a.seat.orEmpty().trim() == b.seat.orEmpty().trim() &&
                    a.pnr.orEmpty().trim() == b.pnr.orEmpty().trim() &&
                    a.fastTrackCode.orEmpty() == b.fastTrackCode.orEmpty() &&
                    a.safeFastTrackFormat == b.safeFastTrackFormat &&
                    a.loungeAccessCode.orEmpty() == b.loungeAccessCode.orEmpty() &&
                    a.safeLoungeFormat == b.safeLoungeFormat &&
                    a.loungeProvider.orEmpty().trim() == b.loungeProvider.orEmpty().trim() &&
                    a.baggageInfo.orEmpty().trim() == b.baggageInfo.orEmpty().trim()
            },
            preserveId = { item, finalId -> item.copy(id = finalId) },
        )
        val remappedBaggage = incoming.baggageItems.map { b ->
            val mappedPassId = passM.idRemap[b.passId]
            if (mappedPassId != null) b.copy(passId = mappedPassId) else b
        }
        val bagM = mergeCategory(
            existing = current.baggageItems,
            incoming = remappedBaggage,
            idOf = { it.id },
            fingerprintOf = { "${it.passId}|${(it.tagNumber?.takeIf(String::isNotBlank) ?: it.label).trim().lowercase()}" },
            timestampOf = { it.updatedAt },
            contentEqual = { a, b ->
                a.passId == b.passId && a.kind == b.kind && a.status == b.status &&
                    a.label.trim() == b.label.trim() && a.tagNumber.orEmpty().trim() == b.tagNumber.orEmpty().trim() &&
                    a.weightKg == b.weightKg && a.notes.orEmpty().trim() == b.notes.orEmpty().trim()
            },
            preserveId = { item, finalId -> item.copy(id = finalId) },
        )
        val loungeM = mergeCategory(
            existing = current.loungeCards,
            incoming = incoming.loungeCards,
            idOf = { it.id },
            fingerprintOf = { "${it.service.trim().lowercase()}|${it.rawValue.trim()}" },
            timestampOf = { 0L },
            contentEqual = { a, b ->
                a.service.trim() == b.service.trim() && a.rawValue.trim() == b.rawValue.trim() && a.safeFormat == b.safeFormat
            },
            preserveId = { item, finalId -> item.copy(id = finalId) },
        )
        val travelM = mergeCategory(
            existing = current.travelWalletItems,
            incoming = incoming.travelWalletItems,
            idOf = { it.id },
            fingerprintOf = { "${it.kind.name}|${it.title.trim().lowercase()}|${it.code.orEmpty().trim().lowercase()}|${it.qrPayload.orEmpty().trim()}" },
            timestampOf = { it.addedAt },
            contentEqual = { a, b ->
                a.kind == b.kind && a.title.trim() == b.title.trim() &&
                    a.subtitle.orEmpty().trim() == b.subtitle.orEmpty().trim() &&
                    a.code.orEmpty().trim() == b.code.orEmpty().trim() &&
                    a.validUntil.orEmpty().trim() == b.validUntil.orEmpty().trim() &&
                    a.phone.orEmpty().trim() == b.phone.orEmpty().trim() &&
                    a.notes.orEmpty().trim() == b.notes.orEmpty().trim() &&
                    a.qrPayload.orEmpty().trim() == b.qrPayload.orEmpty().trim()
            },
            preserveId = { item, finalId -> item.copy(id = finalId) },
        )
        val ticketM = mergeCategory(
            existing = current.tickets,
            incoming = incoming.tickets,
            idOf = { it.id },
            fingerprintOf = {
                val digits = it.ticketNumber.filter(Char::isDigit)
                if (digits.length >= 10) "tn:$digits"
                else "${it.pnr.trim().lowercase()}|${it.flightNumber.trim().lowercase()}|${it.route.trim().lowercase()}|${it.flightDate.trim()}"
            },
            timestampOf = { it.addedAt },
            contentEqual = { a, b ->
                a.pnr.trim() == b.pnr.trim() && a.ticketNumber.trim() == b.ticketNumber.trim() &&
                    a.route.trim() == b.route.trim() && a.flightDate.trim() == b.flightDate.trim() &&
                    a.flightNumber.trim() == b.flightNumber.trim() && a.vendor.trim() == b.vendor.trim() &&
                    a.baggageFare.trim() == b.baggageFare.trim() && a.price.trim() == b.price.trim()
            },
            preserveId = { item, finalId -> item.copy(id = finalId) },
        )
        val eventM = mergeCategory(
            existing = current.tripEvents,
            incoming = incoming.tripEvents,
            idOf = { it.id },
            fingerprintOf = { "${it.kind}|${it.startDate.take(10)}|${it.title.trim().lowercase()}|${it.confirmationCode.orEmpty().trim().lowercase()}" },
            timestampOf = { it.addedAt },
            contentEqual = { a, b ->
                a.kind == b.kind && a.title == b.title && a.startDate == b.startDate && a.endDate == b.endDate &&
                    a.confirmationCode == b.confirmationCode && a.address == b.address && a.localAddress == b.localAddress &&
                    a.roomOrDetails == b.roomOrDetails && a.externalUrl == b.externalUrl && a.notes == b.notes &&
                    a.bookingStatus == b.bookingStatus && a.priceAmount == b.priceAmount && a.currency == b.currency &&
                    a.mandatoryFee == b.mandatoryFee && a.depositHold == b.depositHold &&
                    a.personalShare == b.personalShare && a.shareLabel == b.shareLabel &&
                    a.cardLabel == b.cardLabel && a.freeCancelUntil == b.freeCancelUntil &&
                    a.docFileName == b.docFileName
            },
            preserveId = { item, finalId -> item.copy(id = finalId) },
        )

        // D08: Resolve guestPassIds ownership through passIdRemap without dangling IDs or silent ownership flips.
        val mergedGuests = current.guestPassIds.toMutableSet()
        val handledIncomingGuestIds = mutableSetOf<String>()
        var guestNew = 0
        var guestMatching = 0
        var guestOwnershipConflicts = 0
        for (pair in passM.matchedPairs) {
            val localGuest = pair.existing.id in current.guestPassIds
            val incGuest = pair.incoming.id in incoming.guestPassIds || pair.finalId in incoming.guestPassIds
            handledIncomingGuestIds += pair.incoming.id
            handledIncomingGuestIds += pair.finalId
            when {
                localGuest && incGuest -> {
                    mergedGuests += pair.finalId
                    guestMatching++
                }
                !localGuest && incGuest -> {
                    guestOwnershipConflicts++
                    if (pair.incoming.addedAt >= pair.existing.addedAt) {
                        mergedGuests += pair.finalId
                    }
                }
                localGuest && !incGuest -> {
                    guestOwnershipConflicts++
                    if (pair.incoming.addedAt > pair.existing.addedAt) {
                        mergedGuests -= pair.finalId
                    }
                }
            }
        }
        for (rawGid in incoming.guestPassIds) {
            if (rawGid in handledIncomingGuestIds) continue
            val gid = passM.idRemap[rawGid] ?: rawGid
            if (gid in current.guestPassIds) {
                guestMatching++
            } else {
                mergedGuests += gid
                guestNew++
            }
        }
        for ((oldId, newId) in passM.idRemap) {
            if (oldId != newId) mergedGuests -= oldId
        }

        val merged = WalletBackupBundle(
            baggageItems = bagM.merged,
            loungeCards = loungeM.merged,
            travelWalletItems = travelM.merged,
            boardingPasses = passM.merged,
            tickets = ticketM.merged,
            guestPassIds = mergedGuests.toSet(),
            tripEvents = eventM.merged,
            rejectedTotal = incoming.rejectedTotal,
            rejectedByCategory = incoming.rejectedByCategory,
        )
        val counts = listOf(
            "baggageItems" to (incoming.baggageItems.size to current.baggageItems.size),
            "loungeCards" to (incoming.loungeCards.size to current.loungeCards.size),
            "travelWalletItems" to (incoming.travelWalletItems.size to current.travelWalletItems.size),
            "boardingPasses" to (incoming.boardingPasses.size to current.boardingPasses.size),
            "tickets" to (incoming.tickets.size to current.tickets.size),
            "guestPassIds" to (incoming.guestPassIds.size to current.guestPassIds.size),
            "tripEvents" to (incoming.tripEvents.size to current.tripEvents.size),
        )
        val incomingTotal = counts.sumOf { it.second.first }
        val existingTotal = counts.sumOf { it.second.second }
        val newCount = bagM.newCount + loungeM.newCount + travelM.newCount + passM.newCount + ticketM.newCount + eventM.newCount + guestNew
        val matchingCount = bagM.matchingCount + loungeM.matchingCount + travelM.matchingCount + passM.matchingCount + ticketM.matchingCount + eventM.matchingCount + guestMatching
        val conflictingCount = bagM.conflictingCount + loungeM.conflictingCount + travelM.conflictingCount + passM.conflictingCount + ticketM.conflictingCount + eventM.conflictingCount + guestOwnershipConflicts
        val missingCategories = counts.filter { it.second.first == 0 }.map { it.first }
        val replaceRemovedCount = (existingTotal - matchingCount - conflictingCount).coerceAtLeast(0)
        val missingAttachments = incoming.tripEvents.count { ev ->
            !ev.docFileName.isNullOrBlank() && ev.id !in existingDocIds
        }
        return WalletRestorePlan(
            incoming = incoming,
            merged = merged,
            incomingTotal = incomingTotal,
            existingTotal = existingTotal,
            newCount = newCount,
            matchingCount = matchingCount,
            conflictingCount = conflictingCount,
            missingCategories = missingCategories,
            replaceRemovedCount = replaceRemovedCount,
            missingAttachmentsCount = missingAttachments,
            rejectedTotal = incoming.rejectedTotal,
            rejectedByCategory = incoming.rejectedByCategory,
        )
    }

    private data class PreRestoreSnapshot(
        val savedAt: Long = 0L,
        val mode: String = "merge",
        val present: Map<String, String> = emptyMap(),
        val absent: List<String> = emptyList(),
    )

    internal val CATEGORY_ORDER: List<String> = listOf(
        "baggageItems",
        "loungeCards",
        "travelWalletItems",
        "boardingPasses",
        "tickets",
        "guestPassIds",
        "tripEvents",
    )

    private fun parsePreRestoreSnapshot(raw: String?): PreRestoreSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val snap = gson.fromJson(raw, PreRestoreSnapshot::class.java) ?: return null
            if (snap.present.isEmpty() && snap.absent.isEmpty()) null else snap
        }.getOrNull()
    }

    internal fun serializePayloads(
        target: WalletBackupBundle,
        ticketSerializer: (List<TicketRecord>) -> String = { list -> gson.toJson(list) },
    ): LinkedHashMap<String, String> {
        val cleanBags = target.baggageItems
            .filter { it.id.isNotBlank() && it.passId.isNotBlank() }
            .distinctBy(BaggageItem::id)
            .map(BaggageItem::normalized)
        val cleanTravel = target.travelWalletItems
            .mapNotNull(TravelWalletStore::sanitize)
            .sortedByDescending { it.addedAt }
        val cleanEvents = target.tripEvents
            .map(TripEvent::sanitized)
            .filter { it.title.isNotBlank() && isValidIsoCalendarDate(it.startDate) }
            .distinctBy { it.id }
            .sortedBy(TripEvent::sortKey)
        return linkedMapOf(
            "baggageItems" to gson.toJson(cleanBags),
            "loungeCards" to gson.toJson(target.loungeCards),
            "travelWalletItems" to gson.toJson(cleanTravel),
            "boardingPasses" to gson.toJson(target.boardingPasses),
            "tickets" to ticketSerializer(target.tickets),
            "guestPassIds" to gson.toJson(target.guestPassIds.sorted()),
            "tripEvents" to gson.toJson(cleanEvents),
        )
    }

    internal fun applyWithStorage(
        storage: WalletCategoryStorage,
        payloads: Map<String, String>,
        mode: WalletRestoreMode = WalletRestoreMode.MERGE,
    ): WalletRestoreResult {
        val blocked = runCatching { storage.canSafelyOverwrite() }.getOrElse { "storage" }
        if (blocked != null) {
            return WalletRestoreResult(
                ok = false,
                rollbackState = WalletRollbackState.NONE,
                failedCategory = blocked,
                recoverySnapshotSaved = parsePreRestoreSnapshot(runCatching { storage.readPreRestoreSnapshot() }.getOrNull()) != null,
                abortedBeforeWrite = true,
            )
        }

        val present = linkedMapOf<String, String>()
        val absent = mutableListOf<String>()
        for (cat in CATEGORY_ORDER) {
            val raw = try {
                storage.readRaw(cat)
            } catch (_: Throwable) {
                return WalletRestoreResult(
                    ok = false,
                    rollbackState = WalletRollbackState.NONE,
                    failedCategory = cat,
                    recoverySnapshotSaved = false,
                    abortedBeforeWrite = true,
                )
            }
            if (raw == null) absent += cat else present[cat] = raw
        }

        val existingSnap = parsePreRestoreSnapshot(runCatching { storage.readPreRestoreSnapshot() }.getOrNull())
        val createdNewSnap = if (existingSnap != null) {
            false
        } else {
            val snapJson = gson.toJson(
                PreRestoreSnapshot(
                    savedAt = System.currentTimeMillis(),
                    mode = if (mode == WalletRestoreMode.REPLACE) "replace" else "merge",
                    present = present,
                    absent = absent,
                ),
            )
            runCatching {
                storage.writePreRestoreSnapshot(snapJson) && storage.readPreRestoreSnapshot() == snapJson
            }.getOrDefault(false)
        }

        val written = mutableListOf<String>()
        for (cat in CATEGORY_ORDER) {
            val value = payloads[cat] ?: continue
            val wroteAndVerified = runCatching {
                storage.writeRaw(cat, value) && storage.readRaw(cat) == value
            }.getOrDefault(false)
            if (!wroteAndVerified) {
                if (written.isEmpty()) {
                    if (createdNewSnap) runCatching { storage.clearPreRestoreSnapshot() }
                    val hasSnap = parsePreRestoreSnapshot(runCatching { storage.readPreRestoreSnapshot() }.getOrNull()) != null
                    return WalletRestoreResult(
                        ok = false,
                        rollbackState = WalletRollbackState.NONE,
                        failedCategory = cat,
                        recoverySnapshotSaved = hasSnap,
                        abortedBeforeWrite = true,
                    )
                }
                val failedRollback = mutableListOf<String>()
                for (prevCat in written.asReversed()) {
                    val restored = runCatching {
                        if (prevCat in absent) {
                            storage.removeRaw(prevCat) && storage.readRaw(prevCat) == null
                        } else {
                            val prevVal = present[prevCat]!!
                            storage.writeRaw(prevCat, prevVal) && storage.readRaw(prevCat) == prevVal
                        }
                    }.getOrDefault(false)
                    if (!restored) failedRollback += prevCat
                }
                if (failedRollback.isEmpty()) {
                    if (createdNewSnap) runCatching { storage.clearPreRestoreSnapshot() }
                    val hasSnap = parsePreRestoreSnapshot(runCatching { storage.readPreRestoreSnapshot() }.getOrNull()) != null
                    return WalletRestoreResult(
                        ok = false,
                        rollbackState = WalletRollbackState.COMPLETE,
                        failedCategory = cat,
                        recoverySnapshotSaved = hasSnap,
                    )
                }
                val hasSnap = parsePreRestoreSnapshot(runCatching { storage.readPreRestoreSnapshot() }.getOrNull()) != null
                return WalletRestoreResult(
                    ok = false,
                    rollbackState = WalletRollbackState.PARTIAL,
                    failedCategory = cat,
                    failedRollbackCategories = failedRollback,
                    recoverySnapshotSaved = hasSnap,
                )
            }
            written += cat
        }

        runCatching { storage.clearPreRestoreSnapshot() }
        return WalletRestoreResult(ok = true, rollbackState = WalletRollbackState.NONE)
    }

    internal fun recoverFromPreRestoreSnapshot(storage: WalletCategoryStorage): WalletRestoreResult {
        val snap = parsePreRestoreSnapshot(runCatching { storage.readPreRestoreSnapshot() }.getOrNull())
            ?: return WalletRestoreResult(ok = false, rollbackState = WalletRollbackState.NONE)
        val failed = mutableListOf<String>()
        for (cat in CATEGORY_ORDER) {
            when {
                cat in snap.present -> {
                    val prevVal = snap.present[cat]!!
                    val ok = runCatching {
                        storage.writeRaw(cat, prevVal) && storage.readRaw(cat) == prevVal
                    }.getOrDefault(false)
                    if (!ok) failed += cat
                }
                cat in snap.absent -> {
                    val ok = runCatching {
                        storage.removeRaw(cat) && storage.readRaw(cat) == null
                    }.getOrDefault(false)
                    if (!ok) failed += cat
                }
            }
        }
        if (failed.isEmpty()) {
            runCatching { storage.clearPreRestoreSnapshot() }
            return WalletRestoreResult(ok = true, rollbackState = WalletRollbackState.COMPLETE)
        }
        val hasSnap = parsePreRestoreSnapshot(runCatching { storage.readPreRestoreSnapshot() }.getOrNull()) != null
        return WalletRestoreResult(
            ok = false,
            rollbackState = WalletRollbackState.PARTIAL,
            failedRollbackCategories = failed,
            recoverySnapshotSaved = hasSnap,
        )
    }

    private class SharedPreferencesWalletStorage(private val context: android.content.Context) : WalletCategoryStorage {
        private val appContext = context.applicationContext
        private val baggagePrefs = context.getSharedPreferences("skyobs_baggage_v1", android.content.Context.MODE_PRIVATE)
        private val travelPrefs = context.getSharedPreferences("skyobs_travel_wallet_v1", android.content.Context.MODE_PRIVATE)
        private val mainPrefs = context.getSharedPreferences("skyguard_prefs", android.content.Context.MODE_PRIVATE)
        private val ticketPrefs = context.getSharedPreferences("skyobs_tickets_v1", android.content.Context.MODE_PRIVATE)
        private val guestPrefs = context.getSharedPreferences("skyobs_guest_passes_v1", android.content.Context.MODE_PRIVATE)
        private val tripPrefs = appContext.getSharedPreferences("skyobs_trip_events_v1", android.content.Context.MODE_PRIVATE)
        private val recoveryPrefs = appContext.getSharedPreferences("skyobs_wallet_recovery_v1", android.content.Context.MODE_PRIVATE)

        override fun canSafelyOverwrite(): String? {
            val rawBag = baggagePrefs.getString("items_json", null)
            if (rawBag != null) {
                val stored = decodeStored(rawBag, BaggageItem::class.java, gson) { item ->
                    item.takeIf { it.id.isNotBlank() && it.passId.isNotBlank() }?.normalized()
                }
                if (!DamagedRecords.keep(baggagePrefs, "baggage", stored.damaged, rawOriginal = rawBag).kept) {
                    return "baggageItems"
                }
            }
            val rawTravel = travelPrefs.getString("items_json", null)
            if (rawTravel != null) {
                val stored = decodeStored(rawTravel, TravelWalletItem::class.java, gson) { item ->
                    item.takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
                }
                if (!DamagedRecords.keep(travelPrefs, "travel_wallet", stored.damaged, rawOriginal = rawTravel).kept) {
                    return "travelWalletItems"
                }
            }
            return null
        }

        override fun readRaw(category: String): String? = when (category) {
            "baggageItems" -> baggagePrefs.getString("items_json", null)
            "loungeCards" -> mainPrefs.getString("profile_lounge_codes_v1", null)
            "travelWalletItems" -> travelPrefs.getString("items_json", null)
            "boardingPasses" -> mainPrefs.getString("boarding_passes_v1", null)
            "tickets" -> ticketPrefs.getString("items", null)
            "guestPassIds" -> guestPrefs.getStringSet("ids", null)?.let { gson.toJson(it.sorted()) }
            "tripEvents" -> tripPrefs.getString("events_json", null)
            else -> null
        }

        override fun writeRaw(category: String, value: String): Boolean = when (category) {
            "baggageItems" -> baggagePrefs.edit().putString("items_json", value).commit()
            "loungeCards" -> mainPrefs.edit().putString("profile_lounge_codes_v1", value).commit()
            "travelWalletItems" -> travelPrefs.edit().putString("items_json", value).commit()
            "boardingPasses" -> mainPrefs.edit().putString("boarding_passes_v1", value).commit()
            "tickets" -> ticketPrefs.edit().putString("items", value).commit()
            "guestPassIds" -> {
                val parsed = gson.fromJson(value, Array<String>::class.java)?.toSet().orEmpty()
                guestPrefs.edit().putStringSet("ids", parsed).commit()
            }
            "tripEvents" -> tripPrefs.edit().putString("events_json", value).commit()
            else -> false
        }

        override fun removeRaw(category: String): Boolean = when (category) {
            "baggageItems" -> baggagePrefs.edit().remove("items_json").commit()
            "loungeCards" -> mainPrefs.edit().remove("profile_lounge_codes_v1").commit()
            "travelWalletItems" -> travelPrefs.edit().remove("items_json").commit()
            "boardingPasses" -> mainPrefs.edit().remove("boarding_passes_v1").commit()
            "tickets" -> ticketPrefs.edit().remove("items").commit()
            "guestPassIds" -> guestPrefs.edit().remove("ids").commit()
            "tripEvents" -> tripPrefs.edit().remove("events_json").commit()
            else -> false
        }

        override fun readPreRestoreSnapshot(): String? = recoveryPrefs.getString("pre_restore_snapshot_v1", null)

        override fun writePreRestoreSnapshot(value: String): Boolean =
            recoveryPrefs.edit().putString("pre_restore_snapshot_v1", value).commit()

        override fun clearPreRestoreSnapshot(): Boolean =
            recoveryPrefs.edit().remove("pre_restore_snapshot_v1").commit()
    }

    fun hasPreRestoreSnapshot(context: android.content.Context): Boolean {
        val raw = context.applicationContext
            .getSharedPreferences("skyobs_wallet_recovery_v1", android.content.Context.MODE_PRIVATE)
            .getString("pre_restore_snapshot_v1", null)
        return parsePreRestoreSnapshot(raw) != null
    }

    fun recoverPreRestoreSnapshot(context: android.content.Context): WalletRestoreResult {
        val res = recoverFromPreRestoreSnapshot(SharedPreferencesWalletStorage(context))
        if (res.ok) {
            TripEventStore.load(context)
            GuestPassStore.notifyChanged()
            TicketStore.notifyChanged()
        }
        return res
    }

    fun applyToDeviceDetailed(
        context: android.content.Context,
        bundle: WalletBackupBundle,
        mode: WalletRestoreMode = WalletRestoreMode.MERGE,
    ): WalletRestoreResult {
        val current = collectFromDevice(context)
        val plan = planRestore(bundle, current)
        val target = if (mode == WalletRestoreMode.REPLACE) plan.incoming else plan.merged
        val payloads = serializePayloads(target, TicketStore::serialize)
        val res = applyWithStorage(SharedPreferencesWalletStorage(context), payloads, mode)
        if (res.ok) {
            TripEventStore.load(context)
            GuestPassStore.notifyChanged()
            TicketStore.notifyChanged()
        }
        return res
    }

    fun applyToDevice(
        context: android.content.Context,
        bundle: WalletBackupBundle,
        mode: WalletRestoreMode = WalletRestoreMode.MERGE,
    ): Boolean = applyToDeviceDetailed(context, bundle, mode).ok

    internal fun formatRestoreFailureMessage(result: WalletRestoreResult): String = when (result.rollbackState) {
        WalletRollbackState.PARTIAL -> {
            val cats = result.failedRollbackCategories.joinToString(", ", transform = ::walletCategoryLabel)
            if (result.recoverySnapshotSaved) {
                tr(
                    "Восстановление прервано, откат завершён не полностью. Требуют проверки разделы: %1\$s. Исходная копия до импорта сохранена — повторите откат после освобождения места.",
                    "Restore was interrupted and rollback was incomplete. Categories needing recovery: %1\$s. Your pre-import copy was kept — retry rollback after freeing space.",
                ).format(java.util.Locale.ROOT, cats)
            } else {
                tr(
                    "Восстановление прервано, откат завершён не полностью. Требуют проверки разделы: %1\$s. Свободного места не хватило даже для снимка отката — экспортируйте текущие данные вручную.",
                    "Restore was interrupted and rollback was incomplete. Categories needing recovery: %1\$s. Not enough space remained to save a rollback snapshot — export your data manually.",
                ).format(java.util.Locale.ROOT, cats)
            }
        }
        WalletRollbackState.NONE -> tr(
            "Восстановление отменено до записи. Предыдущие данные не затронуты.",
            "Restore stopped before writing. Previous data was not modified.",
        )
        WalletRollbackState.COMPLETE -> tr(
            "Не удалось восстановить копию. Предыдущие данные возвращены и проверены.",
            "Restore failed. Previous data was rolled back and verified.",
        )
    }

    internal fun formatRollbackRetryMessage(result: WalletRestoreResult): String = if (result.ok) {
        tr(
            "Предыдущие данные кошелька полностью восстановлены из снимка отката.",
            "Previous wallet data was fully recovered from the rollback snapshot.",
        )
    } else {
        val cats = result.failedRollbackCategories.joinToString(", ", transform = ::walletCategoryLabel)
        tr(
            "Откат снова выполнен не полностью. Требуют проверки разделы: %1\$s. Снимок до импорта сохранён.",
            "Rollback was still incomplete. Categories needing recovery: %1\$s. The pre-import snapshot was kept.",
        ).format(java.util.Locale.ROOT, cats)
    }
}

private fun walletCategoryLabel(key: String): String = when (key) {
    "baggageItems" -> tr("Багаж", "Baggage")
    "loungeCards" -> tr("Карты бизнес-залов", "Lounge cards")
    "travelWalletItems" -> tr("Другие карточки", "Travel cards")
    "boardingPasses" -> tr("Посадочные талоны", "Boarding passes")
    "tickets" -> tr("Билеты", "Tickets")
    "guestPassIds" -> tr("Чужие талоны", "Guest passes")
    "tripEvents" -> tr("Бронирования", "Bookings")
    else -> key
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
    var pending by remember { mutableStateOf<WalletRestorePlan?>(null) }
    var confirmFullReplace by remember { mutableStateOf(false) }
    var hasRecoverySnapshot by remember { mutableStateOf(WalletBackup.hasPreRestoreSnapshot(context)) }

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
                var excludedAttachments = 0
                pending = withContext(Dispatchers.IO) {
                    if (save) {
                        val bundle = WalletBackup.collectFromDevice(context, profileLoungeCodes)
                        excludedAttachments = bundle.tripEvents.count { !it.docFileName.isNullOrBlank() }
                        val bytes = WalletBackup.encode(bundle, secret)
                        requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                        null
                    } else {
                        val data = requireNotNull(resolver.openInputStream(uri)).use { it.readUpTo(16_777_217) }
                        val decoded = WalletBackup.decode(data, secret)
                        val current = WalletBackup.collectFromDevice(context, profileLoungeCodes)
                        val localDocIds = decoded.tripEvents
                            .filter { TripEventStore.findDocFile(context, it.id) != null }
                            .map { it.id }
                            .toSet()
                        WalletBackup.planRestore(decoded, current, localDocIds)
                    }
                }
                confirmFullReplace = false
                if (save) {
                    BackupReminder.markSaved(context, BackupKind.WALLET)
                    statusText = if (excludedAttachments > 0) {
                        "$msgSaved\n" + tr(
                            "Вложения броней (%1\$d) не входят в .skyobs-wallet — экспортируются только данные броней.",
                            "Booking attachments (%1\$d) are not included in .skyobs-wallet — only booking details are exported.",
                        ).format(java.util.Locale.ROOT, excludedAttachments)
                    } else msgSaved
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
        if (hasRecoverySnapshot) {
            TextButton(
                enabled = !working,
                onClick = {
                    val rec = WalletBackup.recoverPreRestoreSnapshot(context)
                    hasRecoverySnapshot = WalletBackup.hasPreRestoreSnapshot(context)
                    if (rec.ok) onRestored()
                    statusText = WalletBackup.formatRollbackRetryMessage(rec)
                },
                shape = MaterialTheme.shapes.small,
            ) {
                Text(tr("Повторить откат кошелька", "Retry wallet rollback"), color = MaterialTheme.colorScheme.error)
            }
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

    pending?.let { plan ->
        val bundle = plan.incoming
        AlertDialog(
            onDismissRequest = { pending = null; confirmFullReplace = false },
            title = { Text(stringResource(R.string.wb_confirm_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        tr("Записей в копии: %1\$d", "Records in backup: %1\$d")
                            .format(java.util.Locale.ROOT, plan.incomingTotal),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        tr("Новых: %1\$d · Совпадающих: %2\$d · Конфликтов: %3\$d", "New: %1\$d · Matching: %2\$d · Conflicts: %3\$d")
                            .format(java.util.Locale.ROOT, plan.newCount, plan.matchingCount, plan.conflictingCount),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (plan.conflictingCount > 0) {
                        Text(
                            tr("При конфликтах сохраняются более свежие изменения.", "Conflict resolution: newer edits are kept."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        stringResource(
                            R.string.wb_confirm_body,
                            bundle.baggageItems.size,
                            bundle.loungeCards.size,
                            bundle.travelWalletItems.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val extras = listOfNotNull(
                        bundle.boardingPasses.takeIf { it.isNotEmpty() }?.let {
                            tr("Посадочные талоны: ", "Boarding passes: ") + it.size
                        },
                        bundle.tickets.takeIf { it.isNotEmpty() }?.let {
                            stringResource(R.string.tickets_title) + ": " + it.size
                        },
                        bundle.tripEvents.takeIf { it.isNotEmpty() }?.let {
                            tr("Бронирования", "Bookings") + ": " + it.size
                        },
                    ).joinToString("\n")
                    if (extras.isNotBlank()) {
                        Text(extras, style = MaterialTheme.typography.bodySmall)
                    }
                    if (plan.missingCategories.isNotEmpty()) {
                        val names = plan.missingCategories.joinToString(", ", transform = ::walletCategoryLabel)
                        Text(
                            tr(
                                "Отсутствуют в копии (при объединении сохранятся): %1\$s",
                                "Empty categories in backup (kept in merge): %1\$s",
                            ).format(java.util.Locale.ROOT, names),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (plan.existingTotal > 0) {
                        Text(
                            tr(
                                "Сейчас на устройстве: %1\$d записей. Полная замена удалит существующих записей: %2\$d.",
                                "Current data on device: %1\$d records. Full replace will remove %2\$d existing records.",
                            ).format(java.util.Locale.ROOT, plan.existingTotal, plan.replaceRemovedCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (plan.rejectedTotal > 0) {
                        Text(
                            tr(
                                "Невозможно импортировать повреждённых или пустых записей: %1\$d.",
                                "Records that cannot be imported (invalid or empty): %1\$d.",
                            ).format(java.util.Locale.ROOT, plan.rejectedTotal),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (plan.missingAttachmentsCount > 0) {
                        Text(
                            tr(
                                "Файлы вложений (%1\$d) отсутствуют на этом устройстве и не перенесены из копии.",
                                "Attachment files (%1\$d) are not on this device and were not transferred from the backup.",
                            ).format(java.util.Locale.ROOT, plan.missingAttachmentsCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (confirmFullReplace) {
                        Text(
                            tr(
                                "Существующие данные кошелька будут полностью заменены данными из копии. Продолжить?",
                                "Existing wallet data will be replaced with the backup snapshot. Continue?",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!confirmFullReplace) {
                        TextButton(onClick = {
                            val res = WalletBackup.applyToDeviceDetailed(context, bundle, WalletRestoreMode.MERGE)
                            pending = null
                            hasRecoverySnapshot = WalletBackup.hasPreRestoreSnapshot(context)
                            if (res.ok) {
                                onRestored()
                                statusText = if (plan.missingAttachmentsCount > 0) {
                                    "\u2713 $msgRestored\n" + tr(
                                        "Файлы вложений (%1\$d) отсутствуют на этом устройстве и не перенесены из копии.",
                                        "Attachment files (%1\$d) are not on this device and were not transferred from the backup.",
                                    ).format(java.util.Locale.ROOT, plan.missingAttachmentsCount)
                                } else "\u2713 $msgRestored"
                            } else {
                                statusText = WalletBackup.formatRestoreFailureMessage(res)
                            }
                        }, shape = MaterialTheme.shapes.small) {
                            Text(tr("Объединить данные", "Merge data"))
                        }
                        TextButton(onClick = { confirmFullReplace = true }, shape = MaterialTheme.shapes.small) {
                            Text(tr("Полностью заменить", "Replace all"), color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        TextButton(onClick = {
                            val res = WalletBackup.applyToDeviceDetailed(context, bundle, WalletRestoreMode.REPLACE)
                            pending = null
                            confirmFullReplace = false
                            hasRecoverySnapshot = WalletBackup.hasPreRestoreSnapshot(context)
                            if (res.ok) {
                                onRestored()
                                statusText = "\u2713 $msgRestored"
                            } else {
                                statusText = WalletBackup.formatRestoreFailureMessage(res)
                            }
                        }, shape = MaterialTheme.shapes.small) {
                            Text(tr("Подтвердить полную замену", "Confirm full replacement"), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pending = null; confirmFullReplace = false }, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.bag_cancel))
                }
            },
        )
    }
}
