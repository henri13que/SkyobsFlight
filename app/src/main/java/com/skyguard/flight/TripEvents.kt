package com.skyguard.flight

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

internal enum class TripEventKind(val wire: String, val glyph: String) {
    HOTEL("hotel", "\uD83C\uDFE8"),
    TRAIN("train", "\uD83D\uDE84"),
    BUS("bus", "\uD83D\uDE8C"),
    TRANSFER("transfer", "\uD83D\uDE90"),
    CAR_RENTAL("car", "\uD83D\uDE97"),
    ACTIVITY("activity", "\uD83C\uDFAB"),
    INSURANCE("insurance", "\uD83D\uDEE1\uFE0F");

    fun label(): String = when (this) {
        HOTEL -> tr("Отель", "Hotel")
        TRAIN -> tr("Поезд", "Train")
        BUS -> tr("Автобус", "Bus")
        TRANSFER -> tr("Трансфер", "Transfer")
        CAR_RENTAL -> tr("Аренда авто", "Car rental")
        ACTIVITY -> tr("Активность", "Activity")
        INSURANCE -> tr("Страховка", "Insurance")
    }

    companion object {
        fun fromWire(raw: String?): TripEventKind = entries.firstOrNull {
            it.wire.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true)
        } ?: HOTEL
    }
}

internal enum class TripBookingStatus(val wire: String) {
    CONFIRMED("confirmed"),
    PAY_LATER("pay_later"),
    PAID("paid"),
    CANCELLED("cancelled"),
    REFUNDED("refunded");

    val isInactive: Boolean get() = this == CANCELLED || this == REFUNDED

    fun label(): String = when (this) {
        CONFIRMED -> tr("Подтверждено", "Confirmed")
        PAY_LATER -> tr("Оплата на месте", "Pay at property")
        PAID -> tr("Оплачено", "Paid")
        CANCELLED -> tr("Отменено", "Cancelled")
        REFUNDED -> tr("Возврат", "Refunded")
    }

    companion object {
        fun fromWire(raw: String?): TripBookingStatus = entries.firstOrNull {
            it.wire.equals(raw?.trim(), ignoreCase = true)
        } ?: CONFIRMED
    }
}

internal fun sanitizeTripCardLabel(raw: String?): String? {
    val trimmed = raw?.trim()?.takeIf(String::isNotBlank) ?: return null
    // Count all Unicode decimal digits (including astral blocks like U+1D7CE..U+1D7FF) BEFORE truncating.
    val digits = trimmed.codePoints().filter { Character.isDigit(it) }.count()
    if (digits >= 8L) return null
    val sb = StringBuilder()
    var count = 0
    var i = 0
    while (i < trimmed.length && count < 24) {
        val cp = trimmed.codePointAt(i)
        sb.appendCodePoint(cp)
        i += Character.charCount(cp)
        count++
    }
    return sb.toString().trim().takeIf(String::isNotBlank)
}

internal fun sanitizeTripExternalUrl(raw: String?): String? {
    val clean = raw?.trim()?.take(500) ?: return null
    if (clean.isEmpty() || clean.any { it.code < 0x20 || it.isWhitespace() }) return null
    val parsed = clean.toHttpUrlOrNull() ?: return null
    if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() || '.' !in parsed.host) return null
    return parsed.toString()
}

internal fun isValidIsoCalendarDate(raw: String?): Boolean {
    val s = raw?.trim()?.take(10) ?: return false
    if (!s.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) return false
    return runCatching { LocalDate.parse(s).toString() == s }.getOrDefault(false)
}

private val ISO_CANCEL_DEADLINE_RE = Regex(
    """^(\d{4}-\d{2}-\d{2})(?:[T\s](\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?(Z|[+-]\d{2}:?\d{2})?)?$""",
)

internal fun isValidIsoCancelDeadline(raw: String?): Boolean {
    val s = raw?.trim()?.take(32) ?: return false
    val m = ISO_CANCEL_DEADLINE_RE.matchEntire(s) ?: return false
    if (!isValidIsoCalendarDate(m.groupValues[1])) return false
    val hhStr = m.groupValues[2]
    if (hhStr.isEmpty()) return true
    val hh = hhStr.toIntOrNull() ?: return false
    val mm = m.groupValues[3].toIntOrNull() ?: return false
    val ss = m.groupValues[4].takeIf(String::isNotEmpty)?.toIntOrNull() ?: 0
    if (hh !in 0..23 || mm !in 0..59 || ss !in 0..59) return false
    val offset = m.groupValues[5]
    if (offset.isNotEmpty() && offset != "Z") {
        val clean = offset.removePrefix("+").removePrefix("-").replace(":", "")
        if (clean.length != 4) return false
        val oh = clean.substring(0, 2).toIntOrNull() ?: return false
        val om = clean.substring(2, 4).toIntOrNull() ?: return false
        if (oh !in 0..23 || om !in 0..59) return false
    }
    return true
}

internal data class TripEventDateValidation(
    val startError: String? = null,
    val endError: String? = null,
    val cancelError: String? = null,
) {
    val isValid: Boolean get() = startError == null && endError == null && cancelError == null
}

internal fun validateTripEventDates(
    startDate: String?,
    endDate: String?,
    freeCancelUntil: String?,
): TripEventDateValidation {
    val s = startDate?.trim().orEmpty()
    val e = endDate?.trim().orEmpty()
    val c = freeCancelUntil?.trim().orEmpty()
    val startOk = isValidIsoCalendarDate(s)
    val startErr = if (!startOk) tr("Укажите существующую дату (ГГГГ-ММ-ДД).", "Enter a valid date (YYYY-MM-DD).") else null
    val endErr = when {
        e.isEmpty() -> null
        !isValidIsoCalendarDate(e) -> tr("Укажите существующую дату (ГГГГ-ММ-ДД).", "Enter a valid date (YYYY-MM-DD).")
        startOk && LocalDate.parse(e).isBefore(LocalDate.parse(s)) ->
            tr("Дата выезда не может быть раньше даты заезда.", "Check-out date cannot be earlier than check-in.")
        else -> null
    }
    val cancelErr = when {
        c.isEmpty() -> null
        !isValidIsoCancelDeadline(c) ->
            tr("Укажите корректную дату отмены (ГГГГ-ММ-ДД).", "Enter a valid cancellation deadline (YYYY-MM-DD).")
        else -> null
    }
    return TripEventDateValidation(startErr, endErr, cancelErr)
}

internal fun TripEvent.sanitized(): TripEvent {
    val cleanStatus = bookingStatus?.trim()?.takeIf(String::isNotBlank)?.let { TripBookingStatus.fromWire(it).wire }
    val cleanCcy = currency?.trim()?.uppercase()?.takeIf { it.matches(Regex("[A-Z]{3}")) }
    val cleanStart = startDate.trim().take(10)
    val startOk = isValidIsoCalendarDate(cleanStart)
    val cleanEnd = endDate?.trim()?.take(10)?.takeIf { end ->
        isValidIsoCalendarDate(end) && (!startOk || !LocalDate.parse(end).isBefore(LocalDate.parse(cleanStart)))
    }
    val cleanCancel = freeCancelUntil?.trim()?.take(32)?.takeIf(::isValidIsoCancelDeadline)
    return copy(
        title = title.trim().take(120),
        startDate = cleanStart,
        endDate = cleanEnd,
        bookingStatus = cleanStatus,
        currency = cleanCcy,
        priceAmount = priceAmount?.takeIf { it.isFinite() && it > 0.0 },
        mandatoryFee = mandatoryFee?.takeIf { it.isFinite() && it > 0.0 },
        depositHold = depositHold?.takeIf { it.isFinite() && it > 0.0 },
        personalShare = personalShare?.takeIf { it.isFinite() && it in 0.01..1.0 },
        freeCancelUntil = cleanCancel,
        cardLabel = sanitizeTripCardLabel(cardLabel),
        externalUrl = sanitizeTripExternalUrl(externalUrl),
    )
}

internal fun parseShareFraction(raw: String?): Double? {
    val s = raw?.trim()?.replace(',', '.') ?: return null
    if (s.isBlank()) return null
    val slash = Regex("""^(\d+(?:\.\d+)?)\s*/\s*(\d+(?:\.\d+)?)$""").matchEntire(s)
    if (slash != null) {
        val num = slash.groupValues[1].toDoubleOrNull() ?: return null
        val den = slash.groupValues[2].toDoubleOrNull() ?: return null
        if (den <= 0.0) return null
        return (num / den).takeIf { it in 0.01..1.0 }
    }
    val pct = s.removeSuffix("%").trim().toDoubleOrNull() ?: return null
    val v = if (s.endsWith("%") || pct > 1.0) pct / 100.0 else pct
    return v.takeIf { it in 0.01..1.0 }
}

/**
 * Cross-platform multimodal trip event (Hotel, Train, Bus, Transfer, Car Rental, Activity, Insurance).
 * Wire-compatible 1:1 with skyguard-web/trip-events.mjs and .skyobs-wallet backups.
 */
data class TripEvent(
    val id: String = UUID.randomUUID().toString(),
    val kind: String = TripEventKind.HOTEL.wire,
    val title: String,
    val localTitle: String? = null,
    val startDate: String,
    val startTime: String? = null,
    val endDate: String? = null,
    val endTime: String? = null,
    val city: String? = null,
    val address: String? = null,
    val localAddress: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val fromStation: String? = null,
    val toStation: String? = null,
    val trainNumber: String? = null,
    val coach: String? = null,
    val seat: String? = null,
    val direct: Boolean? = null,
    val confirmationCode: String? = null,
    val provider: String? = null,
    val roomOrDetails: String? = null,
    val notes: String? = null,
    val docFileName: String? = null,
    val docMime: String? = null,
    val tripGroupId: String? = null,
    val bookingStatus: String? = null,
    val priceAmount: Double? = null,
    val currency: String? = null,
    val mandatoryFee: Double? = null,
    val depositHold: Double? = null,
    val personalShare: Double? = null,
    val shareLabel: String? = null,
    val freeCancelUntil: String? = null,
    val cardLabel: String? = null,
    val externalUrl: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
) {
    internal val eventKind: TripEventKind get() = TripEventKind.fromWire(kind)
    internal val statusKind: TripBookingStatus get() = TripBookingStatus.fromWire(bookingStatus)
    internal val isInactive: Boolean get() = statusKind.isInactive

    fun nightsCount(): Int? {
        if (eventKind != TripEventKind.HOTEL) return null
        val s = runCatching { LocalDate.parse(startDate.take(10)) }.getOrNull() ?: return null
        val e = endDate?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val diff = ChronoUnit.DAYS.between(s, e).toInt()
        return diff.takeIf { it > 0 }
    }

    fun effectiveShare(): Double = personalShare?.takeIf { it in 0.01..1.0 } ?: 1.0

    fun effectiveCost(): Double {
        val base = priceAmount?.takeIf { it > 0.0 } ?: 0.0
        val fee = mandatoryFee?.takeIf { it > 0.0 } ?: 0.0
        return (base + fee) * effectiveShare()
    }

    fun sortKey(): String = startDate.take(10) + "T" + (startTime?.take(5) ?: "00:00")
}

internal data class TripCancelDeadline(
    val eventId: String,
    val title: String,
    val untilDate: String,
    val daysLeft: Int,
    val urgent: Boolean,
)

internal data class TripLedgerSummary(
    val activeCount: Int,
    val inactiveCount: Int,
    val paidByCurrency: Map<String, Double>,
    val dueByCurrency: Map<String, Double>,
    val dueWithBufferByCurrency: Map<String, Double>,
    val depositSumByCurrency: Map<String, Double>,
    val depositPeakByCurrency: Map<String, Double>,
    val deadlines: List<TripCancelDeadline>,
) {
    val hasFinancials: Boolean
        get() = paidByCurrency.isNotEmpty() || dueByCurrency.isNotEmpty() ||
            depositSumByCurrency.isNotEmpty() || deadlines.isNotEmpty() || inactiveCount > 0
}

private fun round2(v: Double): Double = kotlin.math.floor(v * 100.0 + 0.5 + 1e-9) / 100.0

internal fun summarizeTripLedger(
    events: List<TripEvent>,
    today: LocalDate = LocalDate.now(),
    fxBufferPct: Double = 3.0,
): TripLedgerSummary {
    val active = events.filterNot { it.isInactive }
    val inactiveCount = events.size - active.size
    val paid = linkedMapOf<String, Double>()
    val due = linkedMapOf<String, Double>()
    val depSum = linkedMapOf<String, Double>()
    val depIntervals = linkedMapOf<String, MutableList<Triple<LocalDate, LocalDate, Double>>>()
    val deadlines = mutableListOf<TripCancelDeadline>()

    for (ev in active) {
        val ccy = ev.currency?.trim()?.uppercase()?.takeIf { it.matches(Regex("[A-Z]{3}")) }
        val cost = ev.effectiveCost()
        if (ccy != null && cost > 0.0) {
            if (ev.statusKind == TripBookingStatus.PAID) {
                paid[ccy] = (paid[ccy] ?: 0.0) + cost
            } else {
                due[ccy] = (due[ccy] ?: 0.0) + cost
            }
        }
        val hold = ev.depositHold?.takeIf { it > 0.0 }
        if (ccy != null && hold != null) {
            depSum[ccy] = (depSum[ccy] ?: 0.0) + hold
            val s = runCatching { LocalDate.parse(ev.startDate.take(10)) }.getOrNull()
            val e = ev.endDate?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: s
            if (s != null && e != null) {
                val end = if (e.isBefore(s)) s else e
                depIntervals.getOrPut(ccy) { mutableListOf() }.add(Triple(s, end, hold))
            }
        }
        val cancelStr = ev.freeCancelUntil?.trim()?.take(10)
        if (!cancelStr.isNullOrBlank()) {
            val d = runCatching { LocalDate.parse(cancelStr) }.getOrNull()
            if (d != null) {
                val days = ChronoUnit.DAYS.between(today, d).toInt()
                if (days >= 0) {
                    deadlines.add(TripCancelDeadline(ev.id, ev.title, ev.freeCancelUntil.trim(), days, days <= 7))
                }
            }
        }
    }

    val depPeak = linkedMapOf<String, Double>()
    for ((ccy, spans) in depIntervals) {
        val pts = mutableListOf<Pair<LocalDate, Double>>()
        for ((s, e, amt) in spans) {
            pts.add(s to amt)
            pts.add(e.plusDays(1) to -amt)
        }
        // Sort by date ascending, removals before additions on the same day -> inclusive [s, e] overlap!
        pts.sortWith(compareBy<Pair<LocalDate, Double>> { it.first }.thenBy { it.second })
        var cur = 0.0
        var peak = 0.0
        for ((_, delta) in pts) {
            cur += delta
            if (cur > peak) peak = cur
        }
        if (peak > 0.0) depPeak[ccy] = round2(peak)
    }

    val mult = 1.0 + fxBufferPct.coerceIn(0.0, 25.0) / 100.0
    val dueBuf = due.mapValues { round2(it.value * mult) }
    return TripLedgerSummary(
        activeCount = active.size,
        inactiveCount = inactiveCount,
        paidByCurrency = paid.mapValues { round2(it.value) },
        dueByCurrency = due.mapValues { round2(it.value) },
        dueWithBufferByCurrency = dueBuf,
        depositSumByCurrency = depSum.mapValues { round2(it.value) },
        depositPeakByCurrency = depPeak,
        deadlines = deadlines.sortedBy { it.daysLeft },
    )
}

internal object TripEventStore {
    private const val PREFS = "skyobs_trip_events_v1"
    private const val KEY = "events_json"
    private const val DOCS_DIR = "trip_docs"
    private const val MAX_DOC_BYTES = 12 * 1024 * 1024
    private val gson = Gson()
    private val listType = object : TypeToken<List<TripEvent>>() {}.type
    private val state = MutableStateFlow<List<TripEvent>>(emptyList())
    @Volatile private var loaded = false

    fun observe(context: Context): StateFlow<List<TripEvent>> {
        if (!loaded) load(context)
        return state.asStateFlow()
    }

    fun load(context: Context): List<TripEvent> {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        val parsed = if (raw.isNullOrBlank()) emptyList() else runCatching {
            gson.fromJson<List<TripEvent>>(raw, listType).orEmpty()
        }.getOrDefault(emptyList())
        val sorted = parsed.map(TripEvent::sanitized).filter { it.title.isNotBlank() && isValidIsoCalendarDate(it.startDate) }.sortedBy(TripEvent::sortKey)
        loaded = true
        state.value = sorted
        return sorted
    }

    fun saveAll(context: Context, items: List<TripEvent>) {
        val sorted = items.map(TripEvent::sanitized)
            .filter { it.title.isNotBlank() && isValidIsoCalendarDate(it.startDate) }
            .distinctBy { it.id }
            .sortedBy(TripEvent::sortKey)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY, gson.toJson(sorted))
        }
        loaded = true
        state.value = sorted
    }

    private fun saveAllCommitted(context: Context, list: List<TripEvent>): Boolean {
        val sorted = list.map(TripEvent::sanitized)
            .filter { it.title.isNotBlank() && isValidIsoCalendarDate(it.startDate) }
            .distinctBy { it.id }
            .sortedBy(TripEvent::sortKey)
        val ok = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, gson.toJson(sorted))
            .commit()
        if (ok) {
            loaded = true
            state.value = sorted
        }
        return ok
    }

    fun upsertChecked(context: Context, event: TripEvent): Boolean {
        val clean = event.sanitized()
        if (clean.title.isBlank() || !validateTripEventDates(clean.startDate, clean.endDate, clean.freeCancelUntil).isValid) {
            return false
        }
        val current = load(context).filterNot { it.id == clean.id } + clean
        return saveAllCommitted(context, current)
    }

    fun upsert(context: Context, event: TripEvent): List<TripEvent> {
        upsertChecked(context, event)
        return state.value
    }

    fun delete(context: Context, id: String): List<TripEvent> {
        val current = load(context).filterNot { it.id == id }
        // Only remove linked offline attachment AFTER persisted booking list commit succeeds.
        if (saveAllCommitted(context, current)) {
            deleteDoc(context, id)
        }
        return state.value
    }

    fun mergeFromBackup(context: Context, incoming: List<TripEvent>): Int {
        if (incoming.isEmpty()) return 0
        val existing = load(context)
        val existingKeys = existing.map { "${it.kind}|${it.startDate}|${it.title.lowercase()}|${it.confirmationCode.orEmpty()}" }.toMutableSet()
        var added = 0
        val next = existing.toMutableList()
        for (rawEv in incoming) {
            val ev = rawEv.sanitized()
            if (ev.title.isBlank() || !isValidIsoCalendarDate(ev.startDate)) continue
            val k = "${ev.kind}|${ev.startDate}|${ev.title.lowercase()}|${ev.confirmationCode.orEmpty()}"
            if (existing.none { it.id == ev.id } && existingKeys.add(k)) {
                next.add(ev)
                added++
            }
        }
        if (added > 0) saveAll(context, next)
        return added
    }

    fun docDir(context: Context): File = File(context.applicationContext.filesDir, DOCS_DIR).apply { mkdirs() }

    private fun safeExt(fileName: String?, mime: String?): String {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase()?.filter(Char::isLetterOrDigit).orEmpty()
        return when {
            ext in setOf("pdf", "html", "htm", "eml", "txt", "png", "jpg", "jpeg", "webp") -> ext
            mime?.contains("pdf", true) == true -> "pdf"
            mime?.contains("html", true) == true -> "html"
            mime?.contains("rfc822", true) == true -> "eml"
            mime?.contains("png", true) == true -> "png"
            mime?.contains("jpeg", true) == true || mime?.contains("jpg", true) == true -> "jpg"
            mime?.contains("webp", true) == true -> "webp"
            else -> "bin"
        }
    }

    internal fun hasValidDocSignature(bytes: ByteArray, fileName: String?, mime: String?): Boolean {
        if (bytes.isEmpty()) return false
        val ext = safeExt(fileName, mime)
        return when (ext) {
            "png" -> {
                if (bytes.size < 8) return false
                val fullSig = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                    bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
                    bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
                    bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()
                if (!fullSig) return false
                if (bytes.size >= 24) {
                    val isIhdr = bytes[12] == 0x49.toByte() && bytes[13] == 0x48.toByte() &&
                        bytes[14] == 0x44.toByte() && bytes[15] == 0x52.toByte()
                    if (!isIhdr) return false
                    val w = ((bytes[16].toInt() and 0xFF) shl 24) or ((bytes[17].toInt() and 0xFF) shl 16) or
                        ((bytes[18].toInt() and 0xFF) shl 8) or (bytes[19].toInt() and 0xFF)
                    val h = ((bytes[20].toInt() and 0xFF) shl 24) or ((bytes[21].toInt() and 0xFF) shl 16) or
                        ((bytes[22].toInt() and 0xFF) shl 8) or (bytes[23].toInt() and 0xFF)
                    if (w !in 1..16384 || h !in 1..16384) return false
                }
                true
            }
            "jpg", "jpeg" -> bytes.size >= 4 &&
                bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() &&
                (bytes[3].toInt() and 0xFF) in 0xC0..0xFE
            "webp" -> bytes.size >= 16 &&
                bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
                bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() && bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()
            "pdf" -> bytes.size >= 5 &&
                bytes[0] == 0x25.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x44.toByte() && bytes[3] == 0x46.toByte() && bytes[4] == 0x2D.toByte()
            else -> true
        }
    }

    fun readBoundedBytes(context: Context, uri: android.net.Uri, maxBytes: Int = MAX_DOC_BYTES): ByteArray? {
        runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                if (afd.length > maxBytes) return null
            }
        }
        return context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buf, 0, read)
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        }
    }

    internal fun saveDocBytesToDir(
        dir: File,
        eventId: String,
        bytes: ByteArray,
        fileName: String?,
        mime: String?,
        writer: ((File, ByteArray) -> Unit)? = null,
    ): File? {
        if (bytes.isEmpty() || bytes.size > MAX_DOC_BYTES) return null
        if (!hasValidDocSignature(bytes, fileName, mime)) return null
        if (!dir.exists() && !dir.mkdirs()) return null
        val safeId = eventId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64).ifBlank { "doc" }
        val ext = safeExt(fileName, mime)
        val target = File(dir, "$safeId.$ext")
        val previousFiles = dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("$safeId.") && !it.name.contains(".tmp.") && !it.name.contains(".bak.") }
            .orEmpty()
        val token = java.util.UUID.randomUUID().toString().replace("-", "").take(12)
        val tmp = File(dir, "$safeId.$ext.tmp.$token")
        var backup: File? = null
        return try {
            if (writer != null) {
                writer(tmp, bytes)
            } else {
                java.io.FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
            }
            if (!tmp.isFile || tmp.length() != bytes.size.toLong()) {
                tmp.delete()
                return null
            }
            if (target.exists()) {
                val bak = File(dir, "$safeId.$ext.bak.$token")
                moveFileSafe(target, bak)
                backup = bak
            }
            moveFileSafe(tmp, target)
            if (!target.isFile || target.length() != bytes.size.toLong()) {
                throw java.io.IOException("Verified target size mismatch")
            }
            // Only remove previous attachments (including extension changes PDF <-> image) AFTER success.
            previousFiles.filter { it.absolutePath != target.absolutePath }.forEach { runCatching { it.delete() } }
            backup?.let { runCatching { it.delete() } }
            target
        } catch (_: Throwable) {
            runCatching { if (tmp.exists()) tmp.delete() }
            val bak = backup
            if (bak != null && bak.exists() && !target.exists()) {
                runCatching { moveFileSafe(bak, target) }
            }
            null
        }
    }

    private fun moveFileSafe(from: File, to: File) {
        try {
            java.nio.file.Files.move(
                from.toPath(),
                to.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: Throwable) {
            if (to.exists() && !to.delete()) {
                throw java.io.IOException("Could not replace target file")
            }
            if (!from.renameTo(to)) {
                throw java.io.IOException("Could not rename temp file into place")
            }
        }
    }

    fun saveDocBytes(context: Context, eventId: String, bytes: ByteArray, fileName: String?, mime: String?): File? =
        saveDocBytesToDir(docDir(context), eventId, bytes, fileName, mime)

    internal fun findDocFileInDir(dir: File, eventId: String): File? {
        val safeId = eventId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64)
        if (safeId.isBlank()) return null
        return dir.listFiles()?.firstOrNull {
            it.isFile && it.name.startsWith("$safeId.") && !it.name.contains(".tmp.") && !it.name.contains(".bak.")
        }
    }

    fun findDocFile(context: Context, eventId: String): File? = findDocFileInDir(docDir(context), eventId)

    fun deleteDoc(context: Context, eventId: String) {
        val safeId = eventId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64)
        if (safeId.isBlank()) return
        docDir(context).listFiles()
            ?.filter { it.isFile && it.name.startsWith("$safeId.") && !it.name.contains(".tmp.") && !it.name.contains(".bak.") }
            ?.forEach { it.delete() }
    }
}

/**
 * 100% local, zero-cloud booking parser for HTML/EML confirmation emails and PDFs.
 * Priority 1: schema.org JSON-LD (Booking.com, Trip.com, Agoda, Airbnb, Trainline, Eurostar, DB).
 * Priority 2: cleaned HTML / PDF text heuristics.
 */
internal object TripDocumentParser {
    private val SCRIPT_LD_RE = Regex(
        """<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>([\s\S]*?)</script>""",
        RegexOption.IGNORE_CASE,
    )
    private val ISO_DATE_RE = Regex("""\b(20\d{2}-\d{2}-\d{2})(?:[T\s](\d{2}:\d{2}))?""")
    private val DMY_DATE_RE = Regex("""\b(\d{1,2})[./-](\d{1,2})[./-](20\d{2})\b""")
    private val TAG_RE = Regex("""<[^>]+>""")
    private val STYLE_SCRIPT_RE = Regex("""<(?:script|style)\b[^>]*>[\s\S]*?</(?:script|style)>""", RegexOption.IGNORE_CASE)

    fun decodeQuotedPrintable(input: String): String {
        val unwrapped = input.replace("=\r\n", "").replace("=\n", "")
        val out = ByteArrayOutputStream(unwrapped.length)
        var i = 0
        while (i < unwrapped.length) {
            val ch = unwrapped[i]
            if (ch == '=' && i + 2 < unwrapped.length) {
                val hex = unwrapped.substring(i + 1, i + 3)
                val b = hex.toIntOrNull(16)
                if (b != null) {
                    out.write(b)
                    i += 3
                    continue
                }
            }
            out.write(ch.code and 0xFF)
            i++
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    /** Extracts the richest HTML or plain-text payload from a raw .eml RFC-822 email message locally. */
    fun decodeEmlToHtmlOrText(raw: String): String {
        val normalized = raw.replace("\r\n", "\n")
        val splitIdx = normalized.indexOf("\n\n")
        if (splitIdx < 0) return raw
        val headerBlock = normalized.substring(0, splitIdx)
        val body = normalized.substring(splitIdx + 2)
        val boundaryMatch = Regex("""boundary\s*=\s*"?([^";\s]+)"?""", RegexOption.IGNORE_CASE).find(headerBlock)
        if (boundaryMatch != null) {
            val boundary = "--" + boundaryMatch.groupValues[1]
            val parts = body.split(boundary).drop(1).filterNot { it.startsWith("--") }
            var htmlCandidate: String? = null
            var textCandidate: String? = null
            for (part in parts) {
                val trimmed = part.trimStart('\n')
                val pSplit = trimmed.indexOf("\n\n")
                if (pSplit < 0) continue
                val pHead = trimmed.substring(0, pSplit)
                val pBody = trimmed.substring(pSplit + 2).trim()
                val decoded = decodeMimeBody(pHead, pBody)
                if (pHead.contains("multipart/", ignoreCase = true)) {
                    val nested = decodeEmlToHtmlOrText(trimmed)
                    if (nested.contains("<script", ignoreCase = true) || nested.contains("<html", ignoreCase = true)) {
                        htmlCandidate = nested
                    } else if (textCandidate == null) {
                        textCandidate = nested
                    }
                } else if (pHead.contains("text/html", ignoreCase = true)) {
                    htmlCandidate = decoded
                } else if (pHead.contains("text/plain", ignoreCase = true) && textCandidate == null) {
                    textCandidate = decoded
                }
            }
            return htmlCandidate ?: textCandidate ?: raw
        }
        return decodeMimeBody(headerBlock, body)
    }

    private fun decodeMimeBody(headers: String, body: String): String = when {
        headers.contains("quoted-printable", ignoreCase = true) -> decodeQuotedPrintable(body)
        headers.contains("base64", ignoreCase = true) -> runCatching {
            val clean = body.replace(Regex("\\s+"), "")
            val bytes = runCatching { Base64.decode(clean, Base64.DEFAULT) }
                .getOrElse { java.util.Base64.getMimeDecoder().decode(clean) }
            String(bytes, StandardCharsets.UTF_8)
        }.getOrDefault(body)
        else -> body
    }

    /** Priority 1: Parse schema.org JSON-LD reservation blocks from confirmation HTML/EML emails. */
    fun parseJsonLdReservations(html: String): List<TripEvent> {
        val out = mutableListOf<TripEvent>()
        for (m in SCRIPT_LD_RE.findAll(html)) {
            val rawJson = m.groupValues[1].trim()
            if (rawJson.isEmpty()) continue
            val root = runCatching { JsonParser.parseString(rawJson) }.getOrNull() ?: continue
            collectJsonLdObjects(root).forEach { obj ->
                parseReservationObject(obj)?.let(out::add)
            }
        }
        return out.distinctBy { "${it.kind}|${it.startDate}|${it.title}|${it.confirmationCode.orEmpty()}" }
    }

    private fun collectJsonLdObjects(el: JsonElement): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        when {
            el.isJsonArray -> el.asJsonArray.forEach { out.addAll(collectJsonLdObjects(it)) }
            el.isJsonObject -> {
                val obj = el.asJsonObject
                out.add(obj)
                obj.get("@graph")?.let { out.addAll(collectJsonLdObjects(it)) }
            }
        }
        return out
    }

    private fun str(obj: JsonObject?, vararg keys: String): String? {
        if (obj == null) return null
        for (k in keys) {
            val el = obj.get(k) ?: continue
            if (el.isJsonPrimitive) {
                val v = el.asString.trim()
                if (v.isNotEmpty()) return v
            }
        }
        return null
    }

    private fun obj(parent: JsonObject?, key: String): JsonObject? =
        parent?.get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun extractDateAndTime(raw: String?): Pair<String?, String?> {
        if (raw.isNullOrBlank()) return null to null
        val m = ISO_DATE_RE.find(raw)
        if (m != null) return m.groupValues[1] to m.groupValues[2].takeIf(String::isNotBlank)
        val dmy = DMY_DATE_RE.find(raw)
        if (dmy != null) {
            val d = dmy.groupValues[1].padStart(2, '0')
            val mo = dmy.groupValues[2].padStart(2, '0')
            return "${dmy.groupValues[3]}-$mo-$d" to null
        }
        return null to null
    }

    private fun formatPostalAddress(addrEl: JsonElement?): Pair<String?, String?> {
        if (addrEl == null) return null to null
        if (addrEl.isJsonPrimitive) return addrEl.asString.trim().takeIf(String::isNotBlank) to null
        if (!addrEl.isJsonObject) return null to null
        val a = addrEl.asJsonObject
        val city = str(a, "addressLocality")
        val full = listOfNotNull(
            str(a, "streetAddress"),
            city,
            str(a, "addressRegion"),
            str(a, "postalCode"),
            str(a, "addressCountry"),
        ).distinct().joinToString(", ").takeIf(String::isNotBlank)
        return full to city
    }

    private fun parseReservationObject(o: JsonObject): TripEvent? {
        val rawType = (str(o, "@type") ?: o.get("@type")?.takeIf { it.isJsonArray }?.asJsonArray?.firstOrNull()?.asString)
            ?.substringAfterLast('/')
            ?.lowercase()
            ?: return null
        val resFor = obj(o, "reservationFor")
        val confirmation = str(o, "reservationNumber", "reservationId")
        val provider = str(obj(o, "provider"), "name") ?: str(obj(o, "broker"), "name")
        val priceAmt = str(o, "totalPrice")?.replace(",", ".")?.toDoubleOrNull()?.takeIf { it > 0.0 }
        val priceCcy = str(o, "priceCurrency")?.uppercase()?.takeIf { it.matches(Regex("[A-Z]{3}")) }
        val rawStatus = str(o, "reservationStatus")?.substringAfterLast('/')?.lowercase()
        val statusWire = when {
            rawStatus?.contains("cancel") == true -> TripBookingStatus.CANCELLED.wire
            else -> null
        }
        return when (rawType) {
            "lodgingreservation" -> {
                val (inDate, inTime) = extractDateAndTime(str(o, "checkinTime", "checkinDate"))
                val (outDate, outTime) = extractDateAndTime(str(o, "checkoutTime", "checkoutDate"))
                val hotelName = str(resFor, "name") ?: return null
                val (addr, city) = formatPostalAddress(resFor?.get("address"))
                val geo = obj(resFor, "geo")
                val lat = geo?.get("latitude")?.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()
                val lon = geo?.get("longitude")?.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()
                val room = str(o, "lodgingUnitDescription") ?: str(obj(o, "lodgingUnitType"), "name")
                TripEvent(
                    kind = TripEventKind.HOTEL.wire,
                    title = hotelName,
                    startDate = inDate ?: return null,
                    startTime = inTime,
                    endDate = outDate,
                    endTime = outTime,
                    city = city,
                    address = addr,
                    lat = lat,
                    lon = lon,
                    confirmationCode = confirmation,
                    provider = provider,
                    roomOrDetails = room,
                    bookingStatus = statusWire,
                    priceAmount = priceAmt,
                    currency = priceCcy,
                )
            }
            "trainreservation" -> {
                val (depDate, depTime) = extractDateAndTime(str(resFor, "departureTime") ?: str(o, "departureTime"))
                val (arrDate, arrTime) = extractDateAndTime(str(resFor, "arrivalTime") ?: str(o, "arrivalTime"))
                val from = str(obj(resFor, "departureStation"), "name") ?: str(resFor, "departureStation")
                val to = str(obj(resFor, "arrivalStation"), "name") ?: str(resFor, "arrivalStation")
                val trainNum = str(resFor, "trainNumber", "trainName")
                val seatObj = obj(obj(o, "reservedTicket"), "ticketedSeat")
                val coach = str(seatObj, "seatSection")
                val seat = str(seatObj, "seatNumber")
                val title = listOfNotNull(trainNum, if (from != null && to != null) "$from → $to" else null)
                    .joinToString(" · ").ifBlank { from ?: to ?: return null }
                TripEvent(
                    kind = TripEventKind.TRAIN.wire,
                    title = title,
                    startDate = depDate ?: return null,
                    startTime = depTime,
                    endDate = arrDate,
                    endTime = arrTime,
                    fromStation = from,
                    toStation = to,
                    trainNumber = trainNum,
                    coach = coach,
                    seat = seat,
                    confirmationCode = confirmation,
                    provider = provider ?: str(obj(resFor, "provider"), "name"),
                )
            }
            "busreservation" -> {
                val (depDate, depTime) = extractDateAndTime(str(resFor, "departureTime"))
                val (arrDate, arrTime) = extractDateAndTime(str(resFor, "arrivalTime"))
                val from = str(obj(resFor, "departureBusStop"), "name") ?: str(resFor, "departureBusStop")
                val to = str(obj(resFor, "arrivalBusStop"), "name") ?: str(resFor, "arrivalBusStop")
                val busNum = str(resFor, "busNumber", "busName")
                val seatObj = obj(obj(o, "reservedTicket"), "ticketedSeat")
                val title = listOfNotNull(busNum, if (from != null && to != null) "$from → $to" else null)
                    .joinToString(" · ").ifBlank { from ?: to ?: return null }
                TripEvent(
                    kind = TripEventKind.BUS.wire,
                    title = title,
                    startDate = depDate ?: return null,
                    startTime = depTime,
                    endDate = arrDate,
                    endTime = arrTime,
                    fromStation = from,
                    toStation = to,
                    trainNumber = busNum,
                    seat = str(seatObj, "seatNumber"),
                    confirmationCode = confirmation,
                    provider = provider ?: str(obj(resFor, "provider"), "name"),
                )
            }
            "rentalcarreservation" -> {
                val (pDate, pTime) = extractDateAndTime(str(o, "pickupTime"))
                val (dDate, dTime) = extractDateAndTime(str(o, "dropoffTime"))
                val carName = str(resFor, "name", "model") ?: tr("Аренда авто", "Car rental")
                val pickupLoc = obj(o, "pickupLocation")
                val (addr, city) = formatPostalAddress(pickupLoc?.get("address"))
                TripEvent(
                    kind = TripEventKind.CAR_RENTAL.wire,
                    title = carName,
                    startDate = pDate ?: return null,
                    startTime = pTime,
                    endDate = dDate,
                    endTime = dTime,
                    city = city,
                    address = addr ?: str(pickupLoc, "name"),
                    confirmationCode = confirmation,
                    provider = provider,
                )
            }
            "taxireservation" -> {
                val (pDate, pTime) = extractDateAndTime(str(o, "pickupTime"))
                val pickupLoc = obj(o, "pickupLocation")
                val (addr, city) = formatPostalAddress(pickupLoc?.get("address"))
                TripEvent(
                    kind = TripEventKind.TRANSFER.wire,
                    title = str(resFor, "name") ?: tr("Трансфер", "Transfer"),
                    startDate = pDate ?: return null,
                    startTime = pTime,
                    city = city,
                    address = addr ?: str(pickupLoc, "name"),
                    confirmationCode = confirmation,
                    provider = provider,
                )
            }
            "eventreservation", "foodestablishmentreservation" -> {
                val (sDate, sTime) = extractDateAndTime(str(resFor, "startDate") ?: str(o, "startTime"))
                val name = str(resFor, "name") ?: return null
                val loc = obj(resFor, "location") ?: resFor
                val (addr, city) = formatPostalAddress(loc?.get("address"))
                TripEvent(
                    kind = TripEventKind.ACTIVITY.wire,
                    title = name,
                    startDate = sDate ?: return null,
                    startTime = sTime,
                    city = city,
                    address = addr ?: str(loc, "name"),
                    confirmationCode = confirmation,
                    provider = provider,
                )
            }
            else -> null
        }
    }

    /** Priority 2: Fallback heuristic parser for plain text / stripped HTML / PDF text streams. */
    fun parseHeuristicText(rawInput: String, fileName: String? = null): List<TripEvent> {
        val cleaned = TAG_RE.replace(STYLE_SCRIPT_RE.replace(rawInput, " "), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{2,}"), "\n")
            .trim()
        if (cleaned.length < 12) return emptyList()
        val lower = cleaned.lowercase()
        val isTrain = Regex("""\b(train|eurostar|frecciarossa|italo|tgv|ice\s+\d|поезд|вагон|ржд|sapsan|сапсан|rail|trainline)\b""").containsMatchIn(lower)
        val isBus = Regex("""\b(flixbus|autobus|bus ticket|автобус|coach station)\b""").containsMatchIn(lower)
        val isTransfer = Regex("""\b(transfer|трансфер|shuttle|аэроэкспресс|aeroexpress|taxi)\b""").containsMatchIn(lower)
        val isHotel = Regex("""\b(check-?in|check-?out|hotel|resort|hostel|apartment|заезд|выезд|отель|гостиница|booking\.com|agoda|airbnb|trip\.com)\b""").containsMatchIn(lower)
        val kind = when {
            isHotel && !isTrain -> TripEventKind.HOTEL
            isTrain -> TripEventKind.TRAIN
            isBus -> TripEventKind.BUS
            isTransfer -> TripEventKind.TRANSFER
            else -> return emptyList()
        }
        val dates = ISO_DATE_RE.findAll(cleaned).map { it.groupValues[1] }.distinct().toList()
            .ifEmpty {
                DMY_DATE_RE.findAll(cleaned).map {
                    "${it.groupValues[3]}-${it.groupValues[2].padStart(2, '0')}-${it.groupValues[1].padStart(2, '0')}"
                }.distinct().toList()
            }
        val startDate = dates.firstOrNull() ?: return emptyList()
        val endDate = dates.getOrNull(1)?.takeIf { it != startDate }
        val conf = Regex("""(?:confirmation|booking\s*(?:no|number|id|#)|pin|pnr|номер\s*брони|код\s*брони)[:\s#]*([A-Z0-9-]{4,18})""", RegexOption.IGNORE_CASE)
            .find(cleaned)?.groupValues?.getOrNull(1)
        val coach = Regex("""(?:coach|car|вагон)[:\s#]*([A-Z0-9]{1,4})""", RegexOption.IGNORE_CASE)
            .find(cleaned)?.groupValues?.getOrNull(1)
        val seat = Regex("""(?:seat|место)[:\s#]*([0-9]{1,3}[A-Z]?)""", RegexOption.IGNORE_CASE)
            .find(cleaned)?.groupValues?.getOrNull(1)
        val titleLine = Regex("""(?:hotel|property|отель|гостиница)[:\s]+([^\n]{3,70})""", RegexOption.IGNORE_CASE)
            .find(cleaned)?.groupValues?.getOrNull(1)?.trim()
            ?: fileName?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.takeIf { it.length >= 3 }
            ?: kind.label()
        val addressLine = Regex("""(?:address|адрес)[:\s]+([^\n]{5,110})""", RegexOption.IGNORE_CASE)
            .find(cleaned)?.groupValues?.getOrNull(1)?.trim()
        val priceMatch = Regex("""(?:total|price|amount|итого|сумма|стоимость)[:\s]*([0-9]+(?:[.,][0-9]{1,2})?)\s*(USD|EUR|GBP|CNY|AUD|FJD|RUB)\b""", RegexOption.IGNORE_CASE)
            .find(cleaned)
        val priceAmount = priceMatch?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0.0 }
        val currency = priceMatch?.groupValues?.getOrNull(2)?.uppercase()
        val freeCancel = Regex("""(?:free\s+cancellation\s+(?:until|before)|бесплатная\s+отмена\s+до)[:\s]*(\d{4}-\d{2}-\d{2})""", RegexOption.IGNORE_CASE)
            .find(cleaned)?.groupValues?.getOrNull(1)
        return listOf(
            TripEvent(
                kind = kind.wire,
                title = titleLine,
                startDate = startDate,
                endDate = endDate,
                address = addressLine,
                coach = coach,
                seat = seat,
                confirmationCode = conf,
                priceAmount = priceAmount,
                currency = currency,
                freeCancelUntil = freeCancel,
            ),
        )
    }

    /** Unified zero-cloud parser for HTML, EML, plain text, PDF, or image screenshot bytes. */
    fun parseDocumentBytes(bytes: ByteArray, fileName: String? = null, mime: String? = null): List<TripEvent> {
        if (bytes.isEmpty()) return emptyList()
        val lowerName = fileName?.lowercase().orEmpty()
        val lowerMime = mime?.lowercase().orEmpty()
        val isImage = lowerMime.startsWith("image/") ||
            lowerName.endsWith(".png") || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") || lowerName.endsWith(".webp")
        if (isImage) return emptyList()
        val isPdf = lowerName.endsWith(".pdf") || lowerMime.contains("pdf") ||
            (bytes.size >= 4 && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte())
        if (isPdf) {
            val extracted = extractPrintablePdfStrings(bytes)
            return parseHeuristicText(extracted, fileName).map {
                it.copy(docFileName = fileName, docMime = "application/pdf")
            }
        }
        val rawStr = String(bytes, StandardCharsets.UTF_8)
        val isEml = lowerName.endsWith(".eml") || lowerMime.contains("rfc822") ||
            (rawStr.contains("MIME-Version:", ignoreCase = true) && rawStr.contains("Content-Type:", ignoreCase = true))
        val htmlOrText = if (isEml) decodeEmlToHtmlOrText(rawStr) else rawStr
        val jsonLd = parseJsonLdReservations(htmlOrText)
        val found = jsonLd.ifEmpty { parseHeuristicText(htmlOrText, fileName) }
        val storedMime = when {
            isEml -> "message/rfc822"
            lowerName.endsWith(".html") || lowerName.endsWith(".htm") || lowerMime.contains("html") || htmlOrText.contains("<html", true) -> "text/html"
            else -> mime ?: "text/plain"
        }
        return found.map { it.copy(docFileName = fileName, docMime = storedMime) }
    }

    private fun extractPrintablePdfStrings(bytes: ByteArray): String {
        // Lightweight local extraction of PDF text literals (...) without external libraries
        val latin = String(bytes, StandardCharsets.ISO_8859_1)
        val sb = StringBuilder()
        for (m in Regex("""\(([^()\\]{2,120})\)""").findAll(latin)) {
            val chunk = m.groupValues[1]
            if (chunk.all { it.code in 32..126 || it.code >= 160 }) {
                sb.append(chunk).append(' ')
            }
        }
        return sb.toString()
    }
}
