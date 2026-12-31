package com.skyguard.flight

import android.content.Context
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun Context.uiLocale(): Locale = resources.configuration.locales[0].let { locale ->
    uiTextLocale(activeUiLang(locale))
}

internal fun Context.flightStatus(status: FlightStatus?, raw: String? = null): String? {
    if (status == null) return raw
    if (status == FlightStatus.UNKNOWN && !raw.isNullOrBlank()) return raw
    val label = when (status) {
        FlightStatus.EXPECTED -> R.string.status_expected
        FlightStatus.CHECK_IN -> R.string.status_check_in
        FlightStatus.BOARDING -> R.string.status_boarding
        FlightStatus.GATE_CLOSED -> R.string.status_gate_closed
        FlightStatus.DEPARTED -> R.string.status_departed
        FlightStatus.EN_ROUTE -> R.string.status_en_route
        FlightStatus.APPROACHING -> R.string.status_approaching
        FlightStatus.DELAYED -> R.string.status_delayed
        FlightStatus.ARRIVED -> R.string.status_arrived
        FlightStatus.CANCELED -> R.string.status_cancelled
        FlightStatus.DIVERTED -> R.string.status_diverted
        FlightStatus.INCIDENT -> R.string.status_incident
        FlightStatus.UNKNOWN -> R.string.status_unknown
    }
    return getString(label)
}

internal fun Context.durationText(minutes: Int): String {
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> getString(R.string.unit_minute_only, rest)
        rest == 0 -> getString(R.string.unit_hour_only, hours)
        else -> getString(R.string.unit_hour_minute, hours, rest)
    }
}

internal fun Context.airportAssignmentDetails(evidence: AirportAssignmentEvidence?, zoneId: String?, now: Long): String {
    val source = when (evidence?.source) {
        AirportAssignmentSource.AERODATABOX -> "AeroDataBox"
        AirportAssignmentSource.SKYLINK -> "SkyLink"
        AirportAssignmentSource.OAG -> OAG_SOURCE
        AirportAssignmentSource.VARIFLIGHT -> "VariFlight"
        AirportAssignmentSource.AVIATIONSTACK -> "AviationStack"
        AirportAssignmentSource.YANDEX -> getString(R.string.assignment_source_yandex)
        null -> getString(R.string.assignment_no_source)
    }
    val qualifier = airportAssignmentQualifier(evidence, now)
    val received = evidence?.confirmedAt?.let { time ->
        val zone = zoneId?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
        val local = java.time.Instant.ofEpochMilli(time).atZone(zone ?: java.time.ZoneOffset.UTC)
        val date = dateText(local.toLocalDate().toString()).orEmpty()
        val clock = local.toLocalTime().toString().take(5)
        getString(R.string.assignment_checked_at, "$date $clock" + if (zone == null) " UTC" else "")
    }
    return listOfNotNull(qualifier, source, received).joinToString(" · ")
}

internal fun Context.airportAssignmentQualifier(evidence: AirportAssignmentEvidence?, now: Long): String? = when {
    evidence?.isLastKnown(now) == true -> getString(R.string.assignment_last_known)
    evidence?.source == AirportAssignmentSource.YANDEX -> getString(R.string.assignment_scheduled)
    else -> null
}

internal fun Context.airportAssignmentValue(value: String, evidence: AirportAssignmentEvidence?, now: Long): String =
    if (evidence?.isLastKnown(now) == true) getString(R.string.assignment_last_known_value, value) else value

internal fun Context.sourceIssueText(issue: SourceIssue): String = getString(when (issue) {
    SourceIssue.NO_DATA -> R.string.source_no_data
    SourceIssue.UNAVAILABLE -> R.string.source_unavailable
    SourceIssue.NOT_CONFIGURED -> R.string.source_not_configured
})

internal fun Context.sourceReceipt(timestamp: Long, zoneId: String?): String =
    getString(R.string.source_received, sourceClockStamp(timestamp, zoneId))

internal fun Context.sourceAttempt(timestamp: Long, zoneId: String?): String =
    getString(R.string.source_attempt, sourceClockStamp(timestamp, zoneId))

private fun Context.sourceClockStamp(timestamp: Long, zoneId: String?): String {
    val zone = zoneId?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
    val local = java.time.Instant.ofEpochMilli(timestamp).atZone(zone ?: java.time.ZoneOffset.UTC)
    val date = dateText(local.toLocalDate().toString()).orEmpty()
    val clock = local.toLocalTime().toString().take(5)
    val suffix = if (zone == null) " UTC" else ""
    return "$date $clock$suffix"
}

internal fun Context.statusSourceDetails(flight: TrackedFlight, now: Long): String {
    val received = flight.statusUpdatedAt
    val issue = flight.statusIssue?.let(::sourceIssueText)
    val detail = flight.statusErrorDetail?.takeIf { flight.statusIssue != null && it.isNotBlank() }
    val attempt = flight.statusAttemptedAt?.takeIf { flight.statusIssue != null }
        ?.let { sourceAttempt(it, flight.departure?.effectiveTimeZoneId) }
    if (received == null) {
        val unknownReceipt = flight.statusSource?.let {
            listOf(sourceName(it), getString(R.string.source_saved), getString(R.string.source_time_unknown)).joinToString(" · ")
        }
        return listOfNotNull(unknownReceipt, issue, detail, attempt).joinToString(" · ").ifBlank { getString(R.string.source_no_data) }
    }
    return listOfNotNull(
        flight.statusSource?.let(::sourceName),
        getString(R.string.source_saved).takeIf { flight.isSavedStatus(now) },
        sourceReceipt(received, flight.departure?.effectiveTimeZoneId),
        issue,
        detail,
        attempt,
    ).joinToString(" · ")
}

internal fun Context.weatherSourceDetails(reading: WeatherReading?, zoneId: String?, now: Long): String {
    if (reading == null) return getString(R.string.source_no_data)
    val received = reading.receivedAt?.takeUnless { reading.isExpired(now) }
    val issue = reading.issue?.let(::sourceIssueText)
    if (received == null) return issue ?: getString(R.string.source_no_data)
    return listOfNotNull(
        getString(R.string.source_saved).takeIf { reading.isSaved(now) },
        sourceReceipt(received, zoneId),
        issue,
    ).joinToString(" · ")
}

internal fun Context.countdownDuration(minutes: Int): String =
    if (minutes < 1440) durationText(minutes)
    else getString(R.string.live_days_hours_minutes, minutes / 1440, minutes / 60 % 24, minutes % 60)

internal fun Context.dateText(isoDate: String?, withWeekday: Boolean = false): String? {
    val date = isoDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return isoDate
    val locale = uiLocale()
    val pattern = if (withWeekday) "EEE, d MMM" else "d MMM"
    return date.format(DateTimeFormatter.ofPattern(pattern, locale))
}

private val airportLabelWhitespace = Regex("""[\s\p{Zs}]+""")

internal fun normalizedAirportLabel(value: String?): String? = value?.let {
    java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFC)
        .replace(airportLabelWhitespace, " ").trim()
        .takeIf(String::isNotBlank)
}

private val airlinePrefix = Regex("^([A-Z]{3}|[A-Z0-9]{2})(?=\\d)")
private val displayFlightZeros = Regex("^([A-Z]{3}|[A-Z]\\d|\\d[A-Z]|[A-Z]{2})0+(?=\\d)")

internal fun displayFlightNumber(raw: String?): String =
    raw.orEmpty().replace(airportLabelWhitespace, "").uppercase(Locale.ROOT)
        .replace(displayFlightZeros, "$1")

internal fun internationalName(vararg candidates: String?): String? =
    candidates.asSequence().mapNotNull(::normalizedAirportLabel).firstOrNull { it.none { ch -> Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.CYRILLIC } }

internal fun carrierPrefix(number: String?) =
    number?.uppercase(Locale.ROOT)?.replace(" ", "")?.let { airlinePrefix.find(it)?.groupValues?.get(1) }

internal fun carrierLabel(code: String?, supplied: String?): String? {
    val carrier = AviationRegistry.findAirline(code)
    // Prefer the live airline name supplied by the flight provider over static CSV fallbacks.
    return internationalName(supplied, carrier?.nameEn, carrier?.nameRu, code)
}

@Suppress("UNUSED_PARAMETER")
internal fun AirportEntry.displayName(locale: Locale): String =
    internationalName(nameEn, nameRu) ?: identityLabel

internal fun AirportEntry.displayCity(locale: Locale): String =
    localizedAirportLabel(cityRu, cityEn, locale)

internal fun localizedAirportLabel(russian: String, english: String, locale: Locale): String {
    val lang = activeUiLang(locale)
    if (lang in setOf("sr", "cnr-Cyrl")) return cyrillicCity(english, russian)
    latinCityName(english, lang)?.let { return it }
    val (preferred, alternative) = if (locale.language != "ru") english to russian else russian to english
    return normalizedAirportLabel(preferred) ?: normalizedAirportLabel(alternative).orEmpty()
}

internal fun scheduleAirportLabel(
    airport: AirportEntry?,
    locale: Locale,
    fallbackCode: String? = null,
    fallbackCity: String? = null,
    fallbackName: String? = null,
): String? {
    val code = sequenceOf(airport?.iata, fallbackCode, airport?.icao)
        .mapNotNull { normalizedAirportLabel(it)?.uppercase(Locale.ROOT) }
        .firstOrNull(AviationRegistry::isValidAirportCode)
    val place = sequenceOf(airport?.displayCity(locale), fallbackCity, airport?.displayName(locale), internationalName(fallbackName))
        .mapNotNull(::normalizedAirportLabel)
        .firstOrNull { !it.equals(code, ignoreCase = true) }
    return listOfNotNull(code, place).joinToString(" · ").ifBlank { null }
}

internal fun AirportMonitorState.displayCity(locale: Locale): String =
    AviationRegistry.findAirport(iata, icao, airportName)?.displayCity(locale)
        ?: normalizedAirportLabel(cityName).orEmpty()

internal fun AirportMonitorState.displayName(locale: Locale): String? =
    AviationRegistry.findAirport(iata, icao, airportName)?.displayName(locale)
        ?: internationalName(airportName, iata, icao)

internal fun FlightEndpoint.departureClock(): String? =
    airportClock(actual, actualUtc, effectiveTimeZoneId)
        ?: airportClock(revised, revisedUtc, effectiveTimeZoneId)
        ?: scheduledClock()

internal fun FlightEndpoint.scheduledClock(): String? =
    airportClock(scheduled, scheduledUtc, effectiveTimeZoneId)

internal fun Context.localizedAirportCity(point: FlightEndpoint?): String? =
    point?.let {
        val locale = uiLocale()
        val found = AviationRegistry.findAirport(it.iata, it.icao, it.airportName)
        if (found != null) {
            val city = found.displayCity(locale)
            if (locale.language == "ru" && city.equals(found.cityEn, ignoreCase = true)) {
                AviationRegistry.russianCity(found.iata) ?: city
            } else city
        } else {
            when (activeUiLang(locale)) {
                "ru" -> AviationRegistry.russianCity(it.iata) ?: it.city
                else -> localizedAirportLabel(AviationRegistry.russianCity(it.iata).orEmpty(), it.city.orEmpty(), locale).ifBlank { null }
            }
        }
    }

internal fun Context.flightHeaderRoute(flight: TrackedFlight): String? =
    listOfNotNull(
        localizedAirportCity(flight.departure)?.takeIf(String::isNotBlank) ?: flight.departure.airportKey()?.takeIf(String::isNotBlank),
        localizedAirportCity(flight.arrival)?.takeIf(String::isNotBlank) ?: flight.arrival.airportKey()?.takeIf(String::isNotBlank),
    ).takeIf { it.isNotEmpty() }?.joinToString(" → ")

internal fun Context.localizedAirportName(point: FlightEndpoint?): String? =
    point?.let { AviationRegistry.findAirport(it.iata, it.icao, it.airportName)?.displayName(uiLocale()) ?: internationalName(it.airportName, it.iata, it.icao) }

internal fun rossiyaDisplayName(locale: Locale): String {
    val carrier = AviationRegistry.findAirline("FV")
    return (if (locale.language == "ru") carrier?.nameRu else carrier?.nameEn)
        ?.takeIf(String::isNotBlank) ?: "Rossiya Airlines"
}

internal fun Context.localizedAirline(flight: TrackedFlight): String? =
    if (FlightIdentity.rossiyaLeg(flight.flightNumber) != null) rossiyaDisplayName(uiLocale())
    else carrierLabel(carrierPrefix(flight.flightNumber), flight.airlineName)

internal fun operatingCarrierSubtitle(flight: TrackedFlight): String? {
    val opCode = flight.operatingCarrierIata?.trim()?.uppercase()?.takeIf(String::isNotBlank) ?: return null
    val marketing = carrierPrefix(flight.flightNumber)?.uppercase()
    if (opCode == marketing) return null
    if (opCode in setOf("FV", "SDM") && FlightIdentity.rossiyaLeg(flight.flightNumber) != null) return null
    val name = carrierLabel(opCode, null)?.takeIf(String::isNotBlank) ?: opCode
    return "↳ " + tr("Выполняется %1\$s", "Operated by %1\$s").format(java.util.Locale.ROOT, name)
}

internal fun Context.localizedAircraftAge(flight: TrackedFlight): String? {
    if (uiLocale().language != "en") return flight.ageLabel
    val today = LocalDate.now()
    val firstFlight = (flight.aircraftFirstFlightDate ?: flight.aircraftDetails?.firstFlightDate)
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        ?.takeUnless { it.isAfter(today) }
    if (firstFlight != null) return getString(R.string.age_year_exact, java.time.Period.between(firstFlight, today).years, firstFlight.year)
    val built = flight.aircraftReferenceYear ?: flight.aircraftDetails?.firstFlightYear
        ?: flight.aircraftAgeText?.let { Regex("\\b(?:19|20)\\d{2}\\b").find(it)?.value?.toIntOrNull() }
    if (built != null && built in 1950..today.year) return getString(R.string.age_year_approx, today.year - built, built)
    return flight.ageLabel
}

internal fun Context.localizedCabin(pass: BoardingPass): String? {
    val code = pass.cabinCode ?: return pass.cabinTitle
    val label = when (code) {
        "F", "A" -> R.string.cabin_first
        "J", "C", "D", "I", "Z" -> R.string.cabin_business
        "W", "P", "E" -> R.string.cabin_premium
        "Y", "B", "M", "H", "K", "L", "Q", "T", "V", "S", "N", "O", "G", "U", "X" -> R.string.cabin_economy
        else -> return code
    }
    return getString(label, code)
}

internal fun Context.localizedPassSource(pass: BoardingPass): String = when (pass.safeSource) {
    "Камера" -> getString(R.string.pass_camera)
    "Файл / PDF" -> getString(R.string.pass_file)
    else -> pass.safeSource
}

