package com.skyguard.flight

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Доменные модели. Все поля nullable и заполняются данными из API и локального реестра.
 * Единый источник правды для экрана, виджета и уведомлений.
 */

enum class StatusTone { NEUTRAL, ACTIVE, GOOD, WARN, BAD }

enum class FlightStatus(val title: String, val tone: StatusTone) {
    EXPECTED("По расписанию", StatusTone.NEUTRAL),
    CHECK_IN("Регистрация", StatusTone.ACTIVE),
    BOARDING("Посадка", StatusTone.ACTIVE),
    GATE_CLOSED("Выход закрыт", StatusTone.ACTIVE),
    DEPARTED("Вылетел", StatusTone.ACTIVE),
    EN_ROUTE("В полёте", StatusTone.ACTIVE),
    APPROACHING("Заход на посадку", StatusTone.ACTIVE),
    DELAYED("Задержан", StatusTone.WARN),
    ARRIVED("Прибыл", StatusTone.GOOD),
    CANCELED("Отменён", StatusTone.BAD),
    DIVERTED("Ушёл на запасной", StatusTone.BAD),
    INCIDENT("Инцидент", StatusTone.BAD),
    UNKNOWN("Статус не передан", StatusTone.NEUTRAL);

    val isFinal: Boolean get() = this == ARRIVED || this == CANCELED || this == DIVERTED

    companion object {
        fun fromAeroDataBox(raw: String?): FlightStatus? = when (raw?.trim()?.lowercase()) {
            null, "" -> null
            "expected" -> EXPECTED
            "checkin" -> CHECK_IN
            "boarding" -> BOARDING
            "gateclosed" -> GATE_CLOSED
            "departed" -> DEPARTED
            "enroute" -> EN_ROUTE
            "approaching" -> APPROACHING
            "delayed" -> DELAYED
            "arrived", "landed" -> ARRIVED
            "canceled", "cancelled", "canceleduncertain" -> CANCELED
            "diverted" -> DIVERTED
            else -> UNKNOWN
        }

        fun fromAviationStack(raw: String?): FlightStatus? = when (raw?.trim()?.lowercase()) {
            null, "" -> null
            "scheduled" -> EXPECTED
            "active" -> EN_ROUTE
            "landed" -> ARRIVED
            "cancelled" -> CANCELED
            "incident" -> INCIDENT
            "diverted" -> DIVERTED
            else -> UNKNOWN
        }
    }
}

/** Точка вылета или прилёта. Время хранится строкой в формате, присланным API. */
data class FlightEndpoint(
    val iata: String? = null,
    val icao: String? = null,
    val airportName: String? = null,
    val city: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val scheduled: String? = null,
    val revised: String? = null,
    val actual: String? = null,
    val scheduledUtc: String? = null,
    val revisedUtc: String? = null,
    val actualUtc: String? = null,
    val terminal: String? = null,
    val gate: String? = null,
    val checkInDesk: String? = null,
    val baggageBelt: String? = null,
    val apiDelayMinutes: Int? = null,
    val timeZoneId: String? = null,
    val terminalEvidence: AirportAssignmentEvidence? = null,
    val gateEvidence: AirportAssignmentEvidence? = null,
    val airportIdentityEvidence: List<AirportIdentityEvidence>? = null,
) {
    internal val resolvedAirport: AirportEntry?
        get() = AirportIdentityResolver.resolve(iata, icao, airportName).airport

    val effectiveTimeZoneId: String?
        get() = resolvedAirport?.timeZoneId
            ?: timeZoneId?.takeIf { runCatching { java.time.ZoneId.of(it) }.isSuccess }

    val displayTerminal get() = airportTerminal(airportKey(), terminal)
    val displayGate get() = knownField(gate)
    val scheduledDate get() = airportLocalDate(scheduled, scheduledUtc, effectiveTimeZoneId)

    val scheduledInstant get() = airportInstant(scheduled, scheduledUtc, effectiveTimeZoneId)
    val revisedInstant get() = airportInstant(revised, revisedUtc, effectiveTimeZoneId)
    val actualInstant get() = airportInstant(actual, actualUtc, effectiveTimeZoneId)
    val expectedInstant get() = revisedInstant ?: scheduledInstant
    val bestInstant get() = actualInstant ?: expectedInstant
    /** Возвращает эффективную широту с фолбэком на локальный реестр. */
    val effectiveLat: Double?
        get() = lat ?: resolvedAirport?.lat

    /** Возвращает эффективную долготу с фолбэком на локальный реестр. */
    val effectiveLon: Double?
        get() = lon ?: resolvedAirport?.lon

    /** Эффективное название аэропорта с фолбэком на реестр. */
    val effectiveName: String?
        get() = resolvedAirport?.let { internationalName(it.nameEn, it.nameRu) } ?: internationalName(airportName, iata, icao)

    /** Эффективный город с фолбэком на реестр. */
    val effectiveCity: String?
        get() = resolvedAirport?.cityRu ?: city

    /** Дополняет частичный ответ этого источника данными расписания, не затирая заполненные поля. */
    fun mergeMissingFrom(fallback: FlightEndpoint, protectLegacyAssignments: Boolean = false): FlightEndpoint {
        val (mergedTerminal, mergedTerminalEvidence) = mergeAirportAssignment(knownField(terminal), terminalEvidence,
            knownField(fallback.terminal), fallback.terminalEvidence, protectLegacyAssignments)
        val (mergedGate, mergedGateEvidence) = mergeAirportAssignment(displayGate, gateEvidence,
            fallback.displayGate, fallback.gateEvidence, protectLegacyAssignments)
        return copy(
            iata = iata?.takeIf(AviationRegistry::isValidIata) ?: fallback.iata?.takeIf(AviationRegistry::isValidIata),
            icao = icao?.takeIf(AviationRegistry::isValidIcao) ?: fallback.icao?.takeIf(AviationRegistry::isValidIcao),
            airportName = airportName?.takeIf(String::isNotBlank) ?: fallback.airportName,
            city = city?.takeIf(String::isNotBlank) ?: fallback.city,
            lat = lat ?: fallback.lat,
            lon = lon ?: fallback.lon,
            scheduled = scheduled?.takeIf(String::isNotBlank) ?: fallback.scheduled?.takeIf { scheduledUtc.isNullOrBlank() },
            revised = revised?.takeIf(String::isNotBlank) ?: fallback.revised?.takeIf { revisedUtc.isNullOrBlank() },
            actual = actual?.takeIf(String::isNotBlank) ?: fallback.actual?.takeIf { actualUtc.isNullOrBlank() },
            scheduledUtc = scheduledUtc?.takeIf(String::isNotBlank) ?: fallback.scheduledUtc?.takeIf { scheduled.isNullOrBlank() },
            revisedUtc = revisedUtc?.takeIf(String::isNotBlank) ?: fallback.revisedUtc?.takeIf { revised.isNullOrBlank() },
            actualUtc = actualUtc?.takeIf(String::isNotBlank) ?: fallback.actualUtc?.takeIf { actual.isNullOrBlank() },
            terminal = mergedTerminal,
            terminalEvidence = mergedTerminalEvidence,
            gate = mergedGate,
            gateEvidence = mergedGateEvidence,
            checkInDesk = checkInDesk?.takeIf(String::isNotBlank) ?: fallback.checkInDesk,
            baggageBelt = baggageBelt?.takeIf(String::isNotBlank) ?: fallback.baggageBelt,
            apiDelayMinutes = apiDelayMinutes ?: fallback.apiDelayMinutes,
            timeZoneId = timeZoneId?.takeIf(String::isNotBlank) ?: fallback.timeZoneId,
            airportIdentityEvidence = (fallback.airportIdentityEvidence.orEmpty() + airportIdentityEvidence.orEmpty())
                .distinctBy { listOf(it.rawIata, it.rawIcao, it.rawName, it.rawStationCode, it.source, it.confidence) }
                .takeLast(8)
        )
    }

    /** Сравнение фактического времени с расписанием (>0 позже, <0 быстрее расписания). */
    val actualDiffMinutes: Int?
        get() = airportDelayMinutes(scheduledInstant, actualInstant, scheduled, actual, effectiveTimeZoneId)

    /** Сравнение расчётного времени с расписанием (>0 позже, <0 быстрее расписания). */
    val revisedDiffMinutes: Int?
        get() = airportDelayMinutes(scheduledInstant, revisedInstant, scheduled, revised, effectiveTimeZoneId)

    /** Задержка: разница «фактическое/расчётное − плановое» либо прямо из API. */
    val delayMinutes: Int?
        get() = when {
            !actual.isNullOrBlank() || !actualUtc.isNullOrBlank() -> actualDiffMinutes
            !revised.isNullOrBlank() || !revisedUtc.isNullOrBlank() -> revisedDiffMinutes
            else -> apiDelayMinutes
        }
}

/** Живая телеметрия (ADS-B / API). */
data class OpenSkyDetails(
    val icao24: String?,
    val callsign: String?,
    val originCountry: String?,
    val lastContact: Long?,
    val barometricMeters: Double?,
    val geometricMeters: Double?,
    val verticalRate: Double?,
    val spi: Boolean?,
    val positionSource: Int?,
    val category: Int?,
    val sensors: List<Long>?,
    val snapshotAt: Long?,
)

data class ObservedLeg(
    val callsign: String?,
    val icao24: String?,
    val from: String?,
    val to: String?,
    val firstSeen: Long,
    val lastSeen: Long,
    val estimates: Map<String, Long>?,
)

data class LiveTelemetry(
    val lat: Double,
    val lon: Double,
    val altitudeM: Int? = null,
    val speedKmh: Int? = null,
    val headingDeg: Double? = null,
    val squawk: String? = null,
    val onGround: Boolean? = null,
    val source: String,
    val fetchedAt: Long,
    val openSky: OpenSkyDetails? = null,
)

data class FlightStatusObservation(
    val source: String,
    val observedAt: Long,
    val status: FlightStatus,
    val statusRaw: String? = null,
    val departureForecast: Long? = null,
    val arrivalForecast: Long? = null,
    val reportedGate: String? = null,
)

data class HistoryEntry(
    val date: String,
    val status: FlightStatus? = null,
    val statusRaw: String? = null,
    val route: String? = null,
    val depDelayMinutes: Int? = null,
    val arrDelayMinutes: Int? = null,
    val icao24: String? = null,
    val aircraftReg: String? = null,
    val aircraftModel: String? = null,
    val flightDurationMinutes: Int? = null,
    val departureTime: String? = null,
    val arrivalTime: String? = null,
    val observation: ObservedLeg? = null,
)

data class FlightHistory(
    val entries: List<HistoryEntry>,
    val days: Int,
    val loadedAt: Long,
    val routeKey: String? = null,
    val partial: Boolean? = null,
    val source: String? = null,
) {
    val total: Int get() = entries.size
    val canceled: Int get() = entries.count { it.status == FlightStatus.CANCELED }
    val delayed: Int get() = entries.count { (it.depDelayMinutes ?: 0) >= DELAY_THRESHOLD_MIN }
    val avgDelayMinutes: Int?
        get() = entries.mapNotNull { it.depDelayMinutes }.filter { it >= DELAY_THRESHOLD_MIN }
            .takeIf { it.isNotEmpty() }?.average()?.toInt()
}

internal const val YANDEX_HISTORY_SOURCE = "yandex"

internal fun yandexScheduleHistory(
    flights: List<TrackedFlight>,
    routeKey: String,
    days: Int,
    loadedAt: Long,
): FlightHistory? {
    val entries = flights.filter { it.routeKey == routeKey }.distinctBy { it.legKey }.mapNotNull { flight ->
        val departure = flight.departure ?: return@mapNotNull null
        val arrival = flight.arrival ?: return@mapNotNull null
        HistoryEntry(
            date = flight.date.orEmpty(),
            route = "${departure.airportKey()} → ${arrival.airportKey()}",
        )
    }.sortedByDescending { it.date }
    if (entries.isEmpty()) return null
    return FlightHistory(entries, days, loadedAt, routeKey = routeKey, partial = true, source = YANDEX_HISTORY_SOURCE)
}

const val DELAY_THRESHOLD_MIN = 15

data class AirportWeatherSummary(
    val iata: String,
    val tempC: Int? = null,
    val temperatureFromMetar: Boolean? = null,
    val weatherGlyph: String? = null,
    val weatherDescription: String? = null,
    val severity: WeatherSeverity? = null,
    val windMs: Int? = null,
    val gustMs: Int? = null,
    val visibilityMeters: Int? = null,
    val phenomenaRu: String? = null,
    val metarReading: WeatherReading? = null,
    val forecastReading: WeatherReading? = null,
)

data class TrackedFlight(
    val id: String,
    val flightNumber: String,
    val date: String? = null,
    val callsign: String? = null,
    val airlineName: String? = null,
    val status: FlightStatus? = null,
    val statusRaw: String? = null,
    val departure: FlightEndpoint? = null,
    val arrival: FlightEndpoint? = null,
    val aircraftReg: String? = null,
    val aircraftModeS: String? = null,
    val aircraftModel: String? = null,
    val aircraftPhotoUrl: String? = null,
    val aircraftPicture: AircraftPicture? = null,
    val arrivalAnchor: Long? = null,
    val photoIssue: String? = null,
    val locationIssue: String? = null,
    val retryAt: Long? = null,
    val skyRetryAt: Long? = null,
    val aircraftAgeText: String? = null,
    val aircraftMsn: String? = null,
    val aircraftReferenceYear: Int? = null,
    val aircraftFirstFlightDate: String? = null,
    val aircraftAgeSource: String? = null,
    val aircraftMetadataUpdatedAt: Long? = null,
    val live: LiveTelemetry? = null,
    val dataSource: String? = null,
    val preferYandexSchedule: Boolean? = null,
    val lastUpdated: Long? = null,
    val scheduleUpdatedAt: Long? = null,
    val statusUpdatedAt: Long? = null,
    val scheduleSource: String? = null,
    val statusSource: String? = null,
    val statusIssue: SourceIssue? = null,
    val statusAttemptedAt: Long? = null,
    val statusErrorDetail: String? = null,
    val statusObservations: List<FlightStatusObservation>? = null,
    val pendingArrivalLookup: Boolean? = null,
    val isPinnedForWidget: Boolean = false,
    val history: FlightHistory? = null,
    val depWeather: AirportWeatherSummary? = null,
    val arrWeather: AirportWeatherSummary? = null,
    val arrivalOutlook: List<String>? = null,
    val outlookEta: Long? = null,
    val operatingCarrierIata: String? = null,
    val passengerDeadlines: PassengerDeadlineOverrides? = null,
    val archivedByEstimate: Boolean? = null,
    val identityHistory: List<FlightIdentityEvidence>? = null,
    val operationalCallsign: String? = null,
    val lastOpenSky: LiveTelemetry? = null,
    val skyPath: List<SkySample>? = null,
    val journalOwner: String? = null,
    val skyAttempt: SkyAttempt? = null,
    val takeoffUtc: String? = null,
    val touchdownUtc: String? = null,
    val atGateUtc: String? = null,
    val changes: List<FlightRevision>? = null,
    val checks: List<ChannelCheck>? = null,
    val manualModeS: String? = null,
    val manualCallsign: String? = null,
) {
    val effectiveModeS: String?
        get() = manualModeS.openSkyHex() ?: aircraftModeS.openSkyHex()

    val effectiveCallsign: String?
        get() = manualCallsign?.trim()?.uppercase()?.takeIf(String::isNotEmpty)
            ?: operationalCallsign ?: callsign

    val hasManualTracker: Boolean
        get() = manualModeS.openSkyHex() != null || cleanManualCallsign(manualCallsign) != null

    val historyForRoute: FlightHistory?
        get() = history?.takeIf { it.routeKey != null && it.routeKey == routeKey }

    /** Текст статуса: нормализованный или «сырой» из API. */
    val statusLabel: String?
        get() = when {
            status == null -> statusRaw
            status == FlightStatus.UNKNOWN && !statusRaw.isNullOrBlank() -> statusRaw
            else -> status.title
        }

    /** Детальные метаданные борта из реестра: заводской номер MSN, год выпуска и возраст. */
    val aircraftDetails: AircraftDetails?
        get() = AircraftFleetRegistry.find(aircraftReg)

    val effectiveAircraftModel: String?
        get() = aircraftModel?.takeIf(String::isNotBlank) ?: aircraftDetails?.model

    val effectiveMsn: String?
        get() = aircraftMsn?.takeIf(String::isNotBlank) ?: aircraftDetails?.msn

    /** Единая надпись возраста борта (из сети/кэша либо локального реестра). */
    val ageLabel: String?
        get() = ageFromFirstFlight(aircraftFirstFlightDate) ?: ageFromYear(aircraftReferenceYear)
            ?: aircraftAgeText?.takeIf(String::isNotBlank) ?: aircraftDetails?.ageLabel

    /** Расстояние по ортодромии (в км) между аэропортами вылета и прилёта. */
    val distanceKm: Int?
        get() {
            val dLat = departure?.effectiveLat ?: return null
            val dLon = departure?.effectiveLon ?: return null
            val aLat = arrival?.effectiveLat ?: return null
            val aLon = arrival?.effectiveLon ?: return null
            return haversineKm(dLat, dLon, aLat, aLon)
        }

    /** Плановое время в полёте по расписанию (в минутах). */
    val scheduledFlightMinutes: Int?
        get() {
            return elapsedMinutes(departure?.scheduledInstant, arrival?.scheduledInstant)?.takeIf { it > 0 }
        }

    /** A revised departure alone gives no new estimate of flight duration. */
    val estimatedFlightMinutes: Int?
        get() {
            val dep = departure ?: return null
            val arr = arrival ?: return null
            val arrivalEstimate = arr.revisedInstant?.takeUnless { it == arr.scheduledInstant } ?: return null
            val departureTime = if (arr.actualInstant == null) dep.bestInstant else dep.expectedInstant
            return elapsedMinutes(departureTime, arrivalEstimate)?.takeIf { it > 0 && it != scheduledFlightMinutes }
        }

    /** Фактическое время в полёте (в минутах) при наличии фактического времени вылета и прилёта. */
    val actualFlightMinutes: Int?
        get() {
            return elapsedMinutes(departure?.actualInstant, arrival?.actualInstant)?.takeIf { it > 0 }
        }
}

/** Older rows and backups may still contain the original AviationStack strings. */
internal fun TrackedFlight.withNormalizedAviationStackTimes(): TrackedFlight {
    val source = statusSource.orEmpty()
    val stackStatus = source.equals("AviationStack", true) ||
        (source.isBlank() && dataSource.orEmpty().contains("AviationStack", true)) ||
        ((source.isBlank() || source.startsWith("Яндекс")) &&
            statusRaw.orEmpty().trim().lowercase() in setOf("landed", "active", "scheduled"))
    val stackSchedule = scheduleSource.equals("AviationStack", true) ||
        (scheduleSource.isNullOrBlank() && dataSource.equals("AviationStack", true))
    if (!stackStatus && !stackSchedule) return this

    fun normalize(endpoint: FlightEndpoint?): FlightEndpoint? = endpoint?.copy(
        scheduled = if (stackSchedule && endpoint.scheduledUtc.isNullOrBlank()) aviationStackAirportTime(endpoint.scheduled) else endpoint.scheduled,
        revised = if (stackStatus && endpoint.revisedUtc.isNullOrBlank()) aviationStackAirportTime(endpoint.revised) else endpoint.revised,
        actual = if (stackStatus && endpoint.actualUtc.isNullOrBlank()) aviationStackAirportTime(endpoint.actual) else endpoint.actual,
    )
    return copy(departure = normalize(departure), arrival = normalize(arrival),
        statusSource = if (stackStatus) "AviationStack" else statusSource)
}

enum class AirspaceStatus(val title: String) {
    OPEN("Ограничений нет"),
    RESTRICTED("По согласованию"),
    CLOSED("Ограничения введены"),
}

enum class WeatherSeverity(val title: String) {
    GOOD("Погода в норме"),
    MODERATE("Сложные метеоусловия"),
    SEVERE("Опасные явления"),
}

data class AirportMonitorState(
    val iata: String,
    val icao: String,
    val cityName: String,
    val airportName: String? = null,
    val airspaceStatus: AirspaceStatus? = null,
    val koverDetails: String? = null,
    val hasAirspaceReopeningNotice: Boolean = false,
    val weatherSeverity: WeatherSeverity? = null,
    val metarRaw: String? = null,
    val metarObservedAt: String? = null,
    val temperatureC: Int? = null,
    val temperatureFromMetar: Boolean? = null,
    val apparentTempC: Int? = null,
    val humidityPercent: Int? = null,
    val pressureHpa: Int? = null,
    val windMs: Int? = null,
    val gustMs: Int? = null,
    val visibilityMeters: Int? = null,
    val cloudCeilingMeters: Int? = null,
    val phenomena: String? = null,
    val phenomenaRu: String? = null,
    val sunrise: String? = null,
    val sunset: String? = null,
    val daylightHours: String? = null,
    val forecastSummary: String? = null,
    val maxTempC: Int? = null,
    val minTempC: Int? = null,
    val weatherGlyph: String? = null,
    val dailyForecast: List<DailyForecastItem> = emptyList(),
    val runwaysCount: Int? = null,
    val elevationMeters: Int? = null,
    val timeZoneId: String? = null,
    val countryCode: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val localTime: String? = null,
    val daylightProgress: Float? = null,
    val metarReading: WeatherReading? = null,
    val forecastReading: WeatherReading? = null,
) {
    val isRussianAirport: Boolean get() = countryCode.equals("RU", ignoreCase = true)
}

/** Вычисление расстояния по формуле гаверсинусов (в км). */
fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
    val r = 6371.0 // радиус Земли в км
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(dLon / 2) * sin(dLon / 2)
    val c = 2 * atan2(sqrt(a), sqrt(1 - a))
    return (r * c).toInt()
}

/** Перевод строковых кодов явлений METAR на русский язык. */
fun decodeMetarPhenomenaRu(wx: String?): String? {
    if (wx.isNullOrBlank()) return null
    val parts = wx.trim().split("\\s+".toRegex())
    val decoded = parts.mapNotNull { rawCode ->
        val code = rawCode.uppercase()
        when {
            code.contains("FC") -> "смерч / воронка"
            code.contains("VA") -> "вулканический пепел"
            code.contains("DS") || code.contains("SS") -> "пыльная / песчаная буря"
            code.contains("SQ") -> "шквал"
            code.contains("TS") && code.contains("GR") -> "гроза с градом"
            code.contains("TS") && code.contains("SN") -> "гроза со снегом"
            code.contains("TS") && code.contains("RA") -> "гроза с дождём"
            code.contains("TS") -> "гроза"
            code.contains("FZRA") -> "замерзающий дождь / гололёд"
            code.contains("FZDZ") -> "замерзающая морось / гололёд"
            code.contains("FZFG") -> "ледяной туман"
            code.contains("FZ") -> "замерзающие осадки"
            code.contains("BLSN") -> "метель"
            code.contains("DRSN") -> "поземок"
            code.contains("PL") || code.contains("PE") -> "ледяной дождь"
            code.contains("+SN") || code.contains("+SHSN") -> "сильный снег"
            code.contains("-SN") || code.contains("-SHSN") -> "небольшой снег"
            code.contains("SHSN") -> "снегопад (ливневый снег)"
            code.contains("SN") || code.contains("SG") -> "снег"
            code.contains("+RA") || code.contains("+SHRA") -> "сильный дождь / ливень"
            code.contains("-RA") || code.contains("-SHRA") -> "небольшой дождь"
            code.contains("SHRA") -> "ливневый дождь"
            code.contains("RA") -> "дождь"
            code.contains("GR") || code.contains("GS") -> "град"
            code.contains("FG") -> "туман"
            code.contains("BR") -> "дымка"
            code.contains("HZ") -> "мгла"
            code.contains("DZ") -> "морось"
            else -> null
        }
    }.distinct()
    if (decoded.isEmpty()) return null
    return decoded.joinToString(", ").replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}

/**
 * Человекопонятное описание опасной погоды для уведомлений (без сырого METAR).
 * Показывает, ЧТО именно опасно: явления, ветер/порывы, видимость и низкую облачность.
 */
fun formatSevereWeatherNoticeRu(ap: AirportMonitorState): String {
    val hazards = mutableListOf<String>()
    val details = mutableListOf<String>()

    val wxDecoded = decodeMetarPhenomenaRu(ap.phenomena)
        ?: ap.phenomenaRu?.takeIf { it.isNotBlank() && !it.matches(Regex("""[+\-A-Z0-9\s]{1,12}""")) }
    val wxRaw = ap.phenomena?.uppercase().orEmpty()
    if (!wxDecoded.isNullOrBlank()) {
        hazards += wxDecoded
    } else if (wxRaw.contains("TS")) {
        hazards += "Гроза"
    } else if (wxRaw.contains("FZ")) {
        hazards += "Замерзающие осадки / гололёд"
    }

    val wind = ap.windMs
    val gust = ap.gustMs
    when {
        gust != null && gust >= 18 -> hazards += if (wind != null && wind > 0) "Сильный ветер $wind м/с, порывы до $gust м/с" else "Порывы ветра до $gust м/с"
        wind != null && wind >= 18 -> hazards += "Штормовой ветер $wind м/с"
        gust != null && gust >= 12 -> details += if (wind != null && wind > 0) "ветер $wind м/с, порывы до $gust м/с" else "порывы до $gust м/с"
        wind != null && wind > 0 -> details += "ветер $wind м/с"
    }

    ap.visibilityMeters?.let { vis ->
        val visText = if (vis >= 1000) "${"%.1f".format(java.util.Locale.forLanguageTag("ru"), vis / 1000.0).replace(",0", "")} км" else "$vis м"
        when {
            vis < 1000 -> hazards += "Очень низкая видимость ($visText)"
            vis < 3000 -> details += "видимость $visText"
        }
    }

    ap.cloudCeilingMeters?.let { ceil ->
        when {
            ceil < 100 -> hazards += "Низкая облачность (~$ceil м)"
            ceil < 200 -> details += "низкая облачность (~$ceil м)"
        }
    }

    ap.temperatureC?.let { details += "${if (it > 0) "+$it" else "$it"} °C" }

    val mainLine = when {
        hazards.isNotEmpty() -> hazards.joinToString(" · ")
        else -> "Опасные метеоусловия в районе аэропорта"
    }
    val extraLine = details.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    val tip = if (wxRaw.contains("FZ") || wxRaw.contains("SN") || (ap.temperatureC != null && ap.temperatureC <= 1 && (wxRaw.contains("RA") || wxRaw.contains("DZ") || wxRaw.contains("FG")))) {
        "Возможны задержки, противообледенительная обработка и уходы на запасной."
    } else {
        "Возможны задержки вылетов и прилётов."
    }
    return listOfNotNull(mainLine, extraLine, tip).joinToString("\n")
}

data class FlightRevision(val at: Long, val source: String?, val field: String, val before: String, val after: String)

internal fun TrackedFlight.revisionsSince(old: TrackedFlight): List<FlightRevision>? {
    val records = old.changes.orEmpty().toMutableList()
    fun record(field: String, before: String?, after: String?) {
        if (!before.isNullOrBlank() && !after.isNullOrBlank() && before != after) {
            records += FlightRevision(lastUpdated ?: statusUpdatedAt ?: System.currentTimeMillis(),
                dataSource ?: statusSource, field, before, after)
        }
    }
    record("STATUS", old.status?.name, status?.name)
    record("GATE", old.departure?.displayGate, departure?.displayGate)
    record("T", old.departure?.displayTerminal, departure?.displayTerminal)
    if (SkyGuardRepository.normalizeRegKey(old.aircraftReg.orEmpty()) != SkyGuardRepository.normalizeRegKey(aircraftReg.orEmpty()))
        record("REG", old.aircraftReg, aircraftReg)
    record("BELT", old.arrival?.baggageBelt, arrival?.baggageBelt)
    record("ARR_GATE", old.arrival?.displayGate, arrival?.displayGate)
    record("CHECKIN", old.departure?.checkInDesk, departure?.checkInDesk)
    record("PLAN", old.departure?.scheduledInstant?.toString(), departure?.scheduledInstant?.toString())
    record("DEP", old.departure?.bestInstant?.toString(), departure?.bestInstant?.toString())
    record("ARR", old.arrival?.bestInstant?.toString(), arrival?.bestInstant?.toString())
    return records.takeLast(24).takeIf { it.isNotEmpty() }
}

data class SkyAttempt(
    val time: Long,
    val result: String,
    val address: String? = null,
    val aircraftOnly: LiveTelemetry? = null,
)

data class ChannelCheck(val channel: String, val time: Long, val code: Int?, val rows: Int?, val accepted: Int)

internal fun TrackedFlight.checked(channel: String, response: Fetch<*>?, rows: Int?, accepted: Boolean): TrackedFlight {
    if (response == null) return this
    val check = ChannelCheck(channel, System.currentTimeMillis(), response.statusCode, rows, if (accepted) 1 else 0)
    return copy(checks = (checks.orEmpty().filterNot { it.channel == channel } + check).takeLast(8))
}
