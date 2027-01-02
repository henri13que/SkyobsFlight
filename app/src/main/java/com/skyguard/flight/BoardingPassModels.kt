package com.skyguard.flight

import com.google.mlkit.vision.barcode.common.Barcode
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.Year
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class BarcodeDisplayFormat(val title: String) {
    QR("QR"),
    PDF417("PDF417"),
    AZTEC("Aztec");

    fun next(): BarcodeDisplayFormat = when (this) {
        QR -> PDF417
        PDF417 -> AZTEC
        AZTEC -> QR
    }

    companion object {
        fun fromMlKitFormat(format: Int): BarcodeDisplayFormat = when (format) {
            Barcode.FORMAT_PDF417 -> PDF417
            Barcode.FORMAT_AZTEC -> AZTEC
            else -> QR
        }

        fun fromZxingName(name: String?): BarcodeDisplayFormat = when (name?.uppercase()) {
            "PDF_417", "PDF417" -> PDF417
            "AZTEC" -> AZTEC
            else -> QR
        }
    }
}

data class ProfileLoungeCode(
    val id: String,
    val service: String,
    val rawValue: String,
    val addedAt: Long = System.currentTimeMillis(),
    val format: BarcodeDisplayFormat? = null,
) {
    val safeFormat get() = format ?: BarcodeDisplayFormat.QR
}

data class BoardingPassSegment(
    val fromIata: String?,
    val toIata: String?,
    val carrierCode: String?,
    val flightNumber: String?,
    val flightDateIso: String?,
    val julianDay: Int?,
    val pnr: String?,
    val cabinCode: String?,
    val cabinTitle: String?,
    val seat: String?,
    val sequence: String?,
    val passengerStatus: String?,
    val docCheckStatus: String?,
    val airlineNumericCode: String?,
    val baggageInfo: String?,
)

data class PkPassFlightFields(
    val departureTime: String? = null,
    val arrivalTime: String? = null,
    val boardingTime: String? = null,
    val departureTerminal: String? = null,
    val departureGate: String? = null,
    val boardingGroup: String? = null,
    val departureCity: String? = null,
    val arrivalCity: String? = null,
    val arrivalTerminal: String? = null,
    val arrivalGate: String? = null,
    val fareClass: String? = null,
    val membershipStatus: String? = null,
    val priorityStatus: String? = null,
    val securityScreening: String? = null,
    val carrierName: String? = null,
    val arrivalInstantIso: String? = null,
)

data class PkPassDetail(val label: String, val value: String)

data class BoardingPass(
    val id: String,
    val rawValue: String,
    val originalFormat: BarcodeDisplayFormat? = BarcodeDisplayFormat.QR,
    val displayFormat: BarcodeDisplayFormat? = originalFormat ?: BarcodeDisplayFormat.QR,
    val source: String? = "Камера",
    val addedAt: Long = System.currentTimeMillis(),
    val passengerName: String? = null,
    val pnr: String? = null,
    val fromIata: String? = null,
    val toIata: String? = null,
    val carrierCode: String? = null,
    val flightNumber: String? = null,
    val flightDateIso: String? = null,
    val julianDay: Int? = null,
    val cabinCode: String? = null,
    val cabinTitle: String? = null,
    val seat: String? = null,
    val sequence: String? = null,
    val isIataBcbp: Boolean = false,
    val previousFlightNumber: String? = null,
    val previousRoute: String? = null,
    val fastTrackCode: String? = null,
    val fastTrackFormat: BarcodeDisplayFormat? = BarcodeDisplayFormat.QR,
    val loungeAccessCode: String? = null,
    val loungeProvider: String? = null,
    val loungeFormat: BarcodeDisplayFormat? = BarcodeDisplayFormat.QR,
    val passengerStatus: String? = null,
    val passengerDescription: String? = null,
    val docCheckStatus: String? = null,
    val checkInSource: String? = null,
    val issueSource: String? = null,
    val docType: String? = null,
    val airlineNumericCode: String? = null,
    val baggageInfo: String? = null,
    val segments: List<BoardingPassSegment>? = null,
    val encodedSegmentCount: Int? = null,
    val archivedAt: Long? = null,
    val pkPassEncoding: String? = null,
    val pkPassTitle: String? = null,
    val pkPassFlightFields: PkPassFlightFields? = null,
    val pkPassDetails: List<PkPassDetail>? = null,
) {
    fun forSegment(index: Int): BoardingPass {
        val segment = segments?.getOrNull(index) ?: return this
        return copy(
            fromIata = segment.fromIata,
            toIata = segment.toIata,
            carrierCode = segment.carrierCode,
            flightNumber = segment.flightNumber,
            flightDateIso = segment.flightDateIso,
            julianDay = segment.julianDay,
            pnr = segment.pnr,
            cabinCode = segment.cabinCode,
            cabinTitle = segment.cabinTitle,
            seat = segment.seat,
            sequence = segment.sequence,
            passengerStatus = segment.passengerStatus,
            docCheckStatus = segment.docCheckStatus,
            airlineNumericCode = segment.airlineNumericCode,
            baggageInfo = segment.baggageInfo,
        )
    }

    internal fun reparseLegacy(): BoardingPass {
        if (segments != null || !isIataBcbp) return this
        val reference = flightDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: java.time.Instant.ofEpochMilli(addedAt).atOffset(java.time.ZoneOffset.UTC).toLocalDate()
        val parsed = IataBcbpParser.parse(rawValue, safeOriginalFormat, safeSource, reference)
        if (parsed.segments.isNullOrEmpty()) return copy(
            passengerStatus = null, passengerDescription = null, docCheckStatus = null, checkInSource = null,
            issueSource = null, docType = null, airlineNumericCode = null,
        )
        return copy(
            segments = parsed.segments,
            encodedSegmentCount = parsed.encodedSegmentCount,
            passengerDescription = parsed.passengerDescription,
            checkInSource = parsed.checkInSource,
            issueSource = parsed.issueSource,
            docType = parsed.docType,
        ).forSegment(0)
    }

    val safeOriginalFormat: BarcodeDisplayFormat get() = originalFormat ?: BarcodeDisplayFormat.QR
    val safeDisplayFormat: BarcodeDisplayFormat get() = displayFormat ?: safeOriginalFormat
    val safeFastTrackFormat: BarcodeDisplayFormat get() = fastTrackFormat ?: BarcodeDisplayFormat.QR
    val safeLoungeFormat: BarcodeDisplayFormat get() = loungeFormat ?: BarcodeDisplayFormat.QR
    val safeSource: String get() = source ?: "Камера"

    val routeLabel: String?
        get() = if (!fromIata.isNullOrBlank() && !toIata.isNullOrBlank()) "$fromIata → $toIata" else null
}

internal fun BoardingPass.canArchive(
    now: Instant,
    flights: List<TrackedFlight>,
    departureZone: (String?) -> ZoneId?,
): Boolean {
    val cutoff = now.minus(Duration.ofDays(1))
    val count = segments?.size?.coerceAtLeast(1) ?: 1
    if ((encodedSegmentCount ?: count) > count) return false

    return (0 until count).all { index ->
        val pass = forSegment(index)
        val departure = flights.singleOrNull { it.matchesBoardingPass(pass) }?.departure
        val instant = departure?.let { it.actualInstant ?: it.revisedInstant ?: it.scheduledInstant }
        if (instant != null) {
            instant.isBefore(cutoff)
        } else {
            val date = pass.flightDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                ?: return@all false
            // With only a date, allow a full day after the latest possible departure.
            val zone = departureZone(pass.fromIata) ?: ZoneOffset.ofHours(-12)
            !date.plusDays(1).atStartOfDay(zone).toInstant().isAfter(cutoff)
        }
    }
}

internal object BcbpCodes {
    private fun localized(code: String?, lang: String, decode: (String?, Boolean) -> String?): String? {
        val en = decode(code, true) ?: return null
        if (en == code?.trim()?.uppercase()) return en
        val ru = decode(code, false) ?: return en
        return tr(ru, en, lang)
    }

    fun passengerStatus(code: String?, lang: String): String? = localized(code, lang, ::passengerStatus)

    fun passengerDescription(code: String?, lang: String): String? = localized(code, lang, ::passengerDescription)

    fun docCheckStatus(code: String?, lang: String): String? = localized(code, lang, ::docCheckStatus)

    fun source(code: String?, lang: String): String? = localized(code, lang, ::source)

    fun docType(code: String?, lang: String): String? = localized(code, lang, ::docType)

    fun passengerStatusRu(code: String?): String? = passengerStatus(code, english = false)
    fun passengerStatus(code: String?, english: Boolean): String? {
        val c = code?.trim()?.uppercase()?.takeIf(String::isNotBlank) ?: return null
        return if (english) when (c) {
            "0" -> "Not checked in"
            "1" -> "Checked in"
            "2" -> "Bag dropped (not checked in)"
            "3" -> "Checked in, pass issued"
            "4" -> "Bag dropped, security cleared"
            "5" -> "Security not cleared"
            "6" -> "Standby / reserve"
            "7" -> "Rebooked on another flight"
            "8" -> "Transfer"
            "9" -> "Special status"
            else -> c
        } else when (c) {
            "0" -> "Не зарегистрирован"
            "1" -> "Зарегистрирован"
            "2" -> "Багаж сдан (без регистрации)"
            "3" -> "Зарегистрирован, талон выдан"
            "4" -> "Багаж сдан, досмотр пройден"
            "5" -> "Не прошёл досмотр"
            "6" -> "Ожидание / резерв"
            "7" -> "Переоформлен на другой рейс"
            "8" -> "Пересадка"
            "9" -> "Особый статус"
            else -> c
        }
    }

    fun passengerDescriptionRu(code: String?): String? = passengerDescription(code, english = false)
    fun passengerDescription(code: String?, english: Boolean): String? {
        val c = code?.trim()?.uppercase()?.takeIf(String::isNotBlank) ?: return null
        return if (english) when (c) {
            "0" -> "Passenger: Adult"
            "1" -> "Passenger: Male"
            "2" -> "Passenger: Female"
            "3" -> "Passenger: Child"
            "4" -> "Passenger: Infant"
            "5" -> "Passenger: No seat"
            "6" -> "Passenger: Adult with infant"
            "7" -> "Passenger: Unaccompanied minor"
            else -> c
        } else when (c) {
            "0" -> "Пассажир: Взрослый"
            "1" -> "Пассажир: Мужчина"
            "2" -> "Пассажир: Женщина"
            "3" -> "Пассажир: Ребёнок"
            "4" -> "Пассажир: Младенец"
            "5" -> "Пассажир: Без места"
            "6" -> "Пассажир: Взрослый с младенцем"
            "7" -> "Пассажир: Ребёнок без сопровождения"
            else -> c
        }
    }

    // Official IATA Resolution 792 International Documentation Verification.
    fun docCheckStatusRu(code: String?): String? = docCheckStatus(code, english = false)
    fun docCheckStatus(code: String?, english: Boolean): String? {
        val c = code?.trim()?.uppercase()?.takeIf(String::isNotBlank) ?: return null
        return if (english) when (c) {
            "0" -> "Not required"
            "1" -> "Check required at counter"
            "2" -> "Documents verified"
            else -> c
        } else when (c) {
            "0" -> "Не требуется"
            "1" -> "Требуется проверка на стойке"
            "2" -> "Документы уже проверены"
            else -> c
        }
    }

    fun sourceRu(code: String?): String? = source(code, english = false)
    fun source(code: String?, english: Boolean): String? {
        val c = code?.trim()?.uppercase()?.takeIf(String::isNotBlank) ?: return null
        return if (english) when (c) {
            "W" -> "Web site"
            "M" -> "Mobile app"
            "K" -> "Self-service kiosk"
            "O" -> "Airport counter"
            "R" -> "Remote check-in"
            "T" -> "Transfer desk"
            "V" -> "Phone / agency"
            else -> c
        } else when (c) {
            "W" -> "Веб-сайт"
            "M" -> "Мобильное приложение"
            "K" -> "Киоск саморегистрации"
            "O" -> "Стойка в аэропорту"
            "R" -> "Удалённая регистрация"
            "T" -> "Трансферная стойка"
            "V" -> "По телефону / агентство"
            else -> c
        }
    }

    fun docTypeRu(code: String?): String? = docType(code, english = false)
    fun docType(code: String?, english: Boolean): String? {
        val c = code?.trim()?.uppercase()?.takeIf(String::isNotBlank) ?: return null
        return if (english) when (c) {
            "B" -> "Boarding pass"
            "I" -> "Itinerary receipt"
            else -> c
        } else when (c) {
            "B" -> "Посадочный талон"
            "I" -> "Маршрутная квитанция"
            else -> c
        }
    }
}

internal fun formatBaggageAllowanceRu(raw: String?): String = formatBaggageAllowance(raw, english = false)
internal fun formatBaggageAllowance(raw: String?, english: Boolean): String {
    val clean = raw?.trim()?.uppercase()?.takeIf(String::isNotBlank)
        ?: return if (english) "Not listed on pass" else "Не указан в талоне"
    if (clean in setOf("NIL", "NO", "NON", "NONE", "0", "00")) {
        return if (english) "No checked bag" else "Без багажа"
    }
    // Multiplier format: e.g. 2X23KG, 2×23K, 1X20KG, 2X1PC
    val mult = Regex("""^(\d{1,2})\s*[X×]\s*(\d{1,2})\s*(K|KG|КГ|L|LB|LBS|P|PC)$""").matchEntire(clean)
    if (mult != null) {
        val count = mult.groupValues[1].toIntOrNull() ?: return raw.trim()
        val amount = mult.groupValues[2].toIntOrNull() ?: return raw.trim()
        val unit = mult.groupValues[3]
        if (count == 0 || amount == 0) return if (english) "No checked bag" else "Без багажа"
        return when (unit) {
            "K", "KG", "КГ" -> {
                val total = count * amount
                if (english) "$count × $amount kg ($total kg)" else "$count × $amount кг ($total кг)"
            }
            "L", "LB", "LBS" -> {
                val approxKg = kotlin.math.round(amount * 0.453592).toInt()
                if (english) "$count × $amount lb (≈ $approxKg kg)" else "$count × $amount фунтов (≈ $approxKg кг)"
            }
            else -> formatBaggagePieces(count * amount, english)
        }
    }
    val kg = Regex("""^(\d{1,2})\s*(?:K|KG|КГ)$""").matchEntire(clean)
    if (kg != null) {
        val n = kg.groupValues[1].toIntOrNull() ?: return clean
        return if (n == 0) {
            if (english) "No checked bag" else "Без багажа"
        } else if (english) "$n kg" else "$n кг"
    }
    val lb = Regex("""^(\d{1,2})\s*(?:L|LB|LBS)$""").matchEntire(clean)
    if (lb != null) {
        val n = lb.groupValues[1].toIntOrNull() ?: return clean
        if (n == 0) return if (english) "No checked bag" else "Без багажа"
        val approxKg = kotlin.math.round(n * 0.453592).toInt()
        if (english) return "$n lb (≈ $approxKg kg)"
        val unit = when {
            n % 100 in 11..14 -> "фунтов"
            n % 10 == 1 -> "фунт"
            n % 10 in 2..4 -> "фунта"
            else -> "фунтов"
        }
        return "$n $unit (≈ $approxKg кг)"
    }
    val pc = Regex("""^(\d{1,2})\s*(?:PC|P)$""").matchEntire(clean)
    if (pc != null) {
        val n = pc.groupValues[1].toIntOrNull() ?: return clean
        if (n == 0) return if (english) "No checked bag" else "Без багажа"
        return formatBaggagePieces(n, english)
    }
    return raw.trim()
}

internal fun normalizedBcbpPassengerName(value: String?): String? {
    val cleaned = value?.replace('\\', '/')?.replace(Regex("""\s+"""), " ")?.trim()?.takeIf(String::isNotBlank) ?: return null
    val slash = cleaned.indexOf('/')
    if (slash < 0) return cleaned
    val surname = cleaned.substring(0, slash).trim()
    val givenNames = cleaned.substring(slash + 1).replace('/', ' ').replace(Regex("""\s+"""), " ").trim()
    return listOf(givenNames, surname).filter(String::isNotBlank).joinToString(" ").takeIf(String::isNotBlank)
}

internal fun BoardingPass.displayCarrierCode(): String? =
    if (FlightIdentity.rossiyaLeg(flightNumber) != null) "FV"
    else carrierCode?.takeIf(String::isNotBlank)
        ?: flightNumber?.takeWhile(Char::isLetter)?.takeIf { it.length == 3 }
        ?: flightNumber?.take(2)

fun TrackedFlight.matchesBoardingPass(pass: BoardingPass): Boolean =
    (matchesFlightNumber(pass.flightNumber.orEmpty()) ||
        FlightIdentity.rossiyaLeg(flightNumber)?.let { it == FlightIdentity.rossiyaLeg(pass.flightNumber) } == true) &&
        pass.flightDateIso != null && date == pass.flightDateIso &&
        pass.fromIata != null && departure.airportKey() == pass.fromIata &&
        pass.toIata != null && arrival.airportKey() == pass.toIata

internal fun BoardingPass.trackingRequestKey(): String =
    "bp_${id}_" + flightLegId(SkyGuardRepository.normalizeFlightNumber(flightNumber.orEmpty()), flightDateIso, fromIata, toIata)

/**
 * Парсер стандартных посадочных талонов IATA Resolution 792 (BCBP).
 * Извлекает ФИО, PNR, маршрут, рейс, юлианскую дату, класс, место и sequence-номер.
 * Если строка нестандартная (например, ссылка или кастомный QR), сохраняет талон с rawValue.
 */
object IataBcbpParser {

    fun parse(
        rawValue: String,
        originalFormat: BarcodeDisplayFormat = BarcodeDisplayFormat.QR,
        source: String = "Камера",
        referenceDate: LocalDate = LocalDate.now(),
    ): BoardingPass {
        // Parsing may ignore trailing separators, but the original payload is always rendered and backed up verbatim.
        val raw = rawValue.trimEnd('\r', '\n')
        val pass = BoardingPass(stableId(raw), rawValue, originalFormat, originalFormat, source)
        val count = raw.getOrNull(1)?.digitToIntOrNull() ?: 0
        if (raw.firstOrNull() != 'M' || count !in 1..9 || raw.length < 58) return pass

        var cursor = 23
        var unique = ""
        var dateHint = referenceDate
        val legs = mutableListOf<BoardingPassSegment>()
        repeat(count) { index ->
            if (cursor + 35 > raw.length) return@repeat
            val mandatory = raw.substring(cursor, cursor + 35)
            val size = raw.hexLength(cursor + 35)
            val variableStart = cursor + 37
            val variableEnd = size?.let { variableStart + it }
            val variable = if (variableEnd != null && variableEnd <= raw.length) raw.substring(variableStart, variableEnd) else ""
            cursor = variableEnd?.takeIf { it <= raw.length } ?: raw.length
            var repeatedOffset = 0
            if (index == 0 && variable.startsWith('>') && variable.length >= 4) {
                val uniqueSize = variable.hexLength(2)
                if (uniqueSize != null && 4 + uniqueSize <= variable.length) {
                    repeatedOffset = 4 + uniqueSize
                    unique = variable.substring(4, repeatedOffset)
                } else repeatedOffset = variable.length
            }
            val repeated = if (repeatedOffset + 2 <= variable.length) {
                val bodyStart = repeatedOffset + 2
                val length = variable.hexLength(repeatedOffset) ?: 0
                if (bodyStart + length <= variable.length) variable.substring(bodyStart, bodyStart + length) else ""
            } else ""
            val from = mandatory.field(7, 3)?.uppercase()?.takeIf(AviationRegistry::isValidIata)
            val to = mandatory.field(10, 3)?.uppercase()?.takeIf(AviationRegistry::isValidIata)
            val carrier = mandatory.field(13, 3)?.uppercase()
            val digits = mandatory.field(16, 5)?.uppercase()?.trimStart('0')?.ifEmpty { "0" }
            val flight = if (carrier != null && digits != null) carrier + digits else null
            val day = mandatory.field(21, 3)?.toIntOrNull()
            val date = day?.let { resolveJulianDate(it, dateHint) }
            if (date != null) dateHint = date
            val cabin = mandatory.field(24, 1)?.uppercase()
            legs += BoardingPassSegment(
                from, to, carrier, flight, date?.toString(), day,
                mandatory.field(0, 7)?.uppercase(), cabin, cabin?.let(::formatCabinTitle),
                mandatory.field(25, 4)?.uppercase()?.let(::parseSeat),
                mandatory.field(29, 5)?.let { it.trimStart('0').ifEmpty { "0" } },
                mandatory.field(34, 1), repeated.field(14, 1),
                repeated.field(0, 3)?.takeIf { it.length == 3 && it.all(Char::isDigit) },
                repeated.field(38, 3)?.takeIf { it.matches(Regex("[0-9]{2}[KL]|[0-9]PC")) },
            )
        }
        if (legs.isEmpty()) return pass
        return pass.copy(
            passengerName = normalizedBcbpPassengerName(raw.substring(2, 22)),
            isIataBcbp = true,
            segments = legs,
            encodedSegmentCount = count,
            passengerDescription = unique.field(0, 1),
            checkInSource = unique.field(1, 1),
            issueSource = unique.field(2, 1),
            docType = unique.field(7, 1),
        ).forSegment(0)
    }

    /**
     * Strictly verifies BCBP structural completeness: declared segment count matches valid IATA legs,
     * every segment's mandatory 35+2 bytes and declared hex variable-field lengths fit within the payload.
     */
    fun isStructurallyComplete(rawValue: String): Boolean {
        val raw = rawValue.trimEnd('\r', '\n')
        val count = raw.getOrNull(1)?.digitToIntOrNull() ?: 0
        if (raw.firstOrNull() != 'M' || count !in 1..9 || raw.length < 60) return false
        var cursor = 23
        var hasConditional = false
        var validLegs = 0
        repeat(count) { index ->
            if (cursor + 37 > raw.length) return false
            val mandatory = raw.substring(cursor, cursor + 35)
            val size = raw.hexLength(cursor + 35) ?: return false
            val variableStart = cursor + 37
            val variableEnd = variableStart + size
            if (variableEnd > raw.length) return false
            val variable = raw.substring(variableStart, variableEnd)
            cursor = variableEnd
            var repeatedOffset = 0
            if (index == 0 && variable.startsWith('>')) {
                hasConditional = true
                if (variable.length < 4) return false
                val uniqueSize = variable.hexLength(2) ?: return false
                if (4 + uniqueSize > variable.length) return false
                repeatedOffset = 4 + uniqueSize
            }
            if (hasConditional && repeatedOffset < variable.length) {
                if (repeatedOffset + 2 > variable.length) return false
                val repLen = variable.hexLength(repeatedOffset) ?: return false
                if (repeatedOffset + 2 + repLen > variable.length) return false
            }
            val from = mandatory.field(7, 3)?.uppercase()?.takeIf(AviationRegistry::isValidIata) ?: return false
            val to = mandatory.field(10, 3)?.uppercase()?.takeIf(AviationRegistry::isValidIata) ?: return false
            if (from == to) return false
            validLegs++
        }
        if (cursor < raw.length && raw[cursor] == '^') {
            if (cursor + 4 > raw.length) return false
            val secLen = raw.hexLength(cursor + 2) ?: return false
            if (cursor + 4 + secLen > raw.length) return false
        }
        return validLegs == count
    }

    private fun String.hexLength(start: Int): Int? =
        substring(start, minOf(length, start + 2)).takeIf { it.matches(Regex("[A-Fa-f0-9]{2}")) }?.toInt(16)

    private fun String.field(start: Int, length: Int): String? =
        if (this.length < start + length) null else substring(start, start + length).trim().takeIf(String::isNotBlank)

    internal fun stableId(raw: String): String =
        "bp_${raw.hashCode().toUInt().toString(16)}_${raw.length}"


    private fun parseSeat(raw: String): String? {
        if (raw.isBlank()) return null
        return if (raw.all { it.isDigit() || it.isLetter() } && raw.firstOrNull()?.isDigit() == true) {
            raw.trimStart('0').ifEmpty { raw }
        } else {
            raw
        }
    }

    private fun formatCabinTitle(code: String): String = when (code) {
        "F", "A" -> tr("Первый (%1\$s)", "First (%1\$s)").format(java.util.Locale.ROOT, code)
        "J", "C", "D", "I", "Z" -> tr("Бизнес (%1\$s)", "Business (%1\$s)").format(java.util.Locale.ROOT, code)
        "W", "P", "E" -> tr("Комфорт (%1\$s)", "Premium economy (%1\$s)").format(java.util.Locale.ROOT, code)
        "Y", "B", "M", "H", "K", "L", "Q", "T", "V", "S", "N", "O", "G", "U", "X" -> tr("Эконом (%1\$s)", "Economy (%1\$s)").format(java.util.Locale.ROOT, code)
        else -> code
    }

    /** Переводит юлианский день года (1..366) в ближайшую дату относительно [referenceDate]. */
    internal fun resolveJulianDate(julianDay: Int, referenceDate: LocalDate = LocalDate.now()): LocalDate? {
        if (julianDay !in 1..366) return null
        val candidates = listOf(referenceDate.year - 1, referenceDate.year, referenceDate.year + 1)
            .mapNotNull { year ->
                val maxDay = if (Year.isLeap(year.toLong())) 366 else 365
                if (julianDay <= maxDay) LocalDate.ofYearDay(year, julianDay) else null
            }
        return candidates.minByOrNull { abs(ChronoUnit.DAYS.between(referenceDate, it)) }
    }
}

internal fun BoardingPass.sameImportedPass(other: BoardingPass) =
    rawValue.isNotBlank() && rawValue == other.rawValue && seat == other.seat &&
    flightNumber == other.flightNumber && flightDateIso == other.flightDateIso &&
    fromIata == other.fromIata && toIata == other.toIata &&
    normalizedBcbpPassengerName(passengerName) == normalizedBcbpPassengerName(other.passengerName)

private fun formatBaggagePieces(n: Int, english: Boolean): String {
    if (english) return if (n == 1) "1 piece" else "$n pieces"
    val unit = when {
        n % 100 in 11..14 -> "мест"
        n % 10 == 1 -> "место"
        n % 10 in 2..4 -> "места"
        else -> "мест"
    }
    return "$n $unit"
}

internal fun localizedBaggageAllowance(raw: String?, locale: java.util.Locale): String {
    val lang = activeUiLang(locale)
    val value = formatBaggageAllowance(raw, english = lang != "ru")
    if (lang == "ru" || lang == "en" || value == raw?.trim()) return value
    return when (value) {
        "Not listed on pass" -> tr("Не указан в талоне", "Not listed on pass", lang)
        "No checked bag" -> tr("Без багажа", "No checked bag", lang)
        else -> {
            val pieces = Regex("""(\d+) (pieces?)""").matchEntire(value)
            if (pieces != null) {
                val (count, unit) = pieces.destructured
                "$count " + tr("", unit, lang)
            } else {
                value.replace(" kg", " " + tr("кг", "kg", lang))
                    .replace(" lb", " " + tr("фунт", "lb", lang))
            }
        }
    }
}
