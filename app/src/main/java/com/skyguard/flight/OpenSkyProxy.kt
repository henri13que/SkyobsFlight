package com.skyguard.flight

import com.google.gson.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query
import java.net.InetAddress
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

internal const val OPEN_SKY_LAN_URL = "https://docker.lan"
internal const val OPEN_SKY_SOURCE = "OpenSky Network"
internal const val OPEN_SKY_HISTORY_SOURCE = "opensky"
internal const val SOURCE_ADSB_LOL = "ADSB.lol (ODbL)"
internal const val SOURCE_ADSB_LOL_APPROX = "ADSB.lol · район приёмника (без GPS)"
internal const val SOURCE_ADSB_FI = "ADSB.fi (ODbL)"
internal const val SOURCE_ADSB_FI_APPROX = "ADSB.fi · район приёмника (без GPS)"

internal fun requiresLocalNetworkPermission(host: String): Boolean {
    val normalized = host.trim().trimEnd('.').lowercase()
    if (normalized == "localhost" || normalized.endsWith(".lan") || normalized.endsWith(".local") ||
        normalized.endsWith(".home.arpa")) return true
    val isIpLiteral = normalized.contains(':') || normalized.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))
    if (!isIpLiteral) return false
    val address = runCatching { InetAddress.getByName(normalized) }.getOrNull() ?: return false
    val bytes = address.address
    val uniqueLocalIpv6 = bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc
    return uniqueLocalIpv6 || address.isAnyLocalAddress || address.isLoopbackAddress ||
        address.isLinkLocalAddress || address.isSiteLocalAddress
}

internal class ProxyConfig private constructor(val baseUrl: HttpUrl, val token: String) {
    val authorization: String get() = "Bearer $token"

    companion object {
        fun from(url: String, token: String): ProxyConfig? {
            val cleanToken = token.trim().takeIf { it.matches(Regex("[A-Za-z0-9._~-]{32,128}")) } ?: return null
            val parsed = url.trim().toHttpUrlOrNull()?.takeIf {
                it.isHttps && it.username.isEmpty() && it.password.isEmpty() &&
                    it.query == null && it.fragment == null
            } ?: return null
            val baseUrl = if (parsed.encodedPath.endsWith('/')) parsed else parsed.newBuilder().addPathSegment("").build()
            return ProxyConfig(baseUrl, cleanToken)
        }
    }
}

internal data class SharedBoard(val board: AdbFidsResponseDto?, val receivedAt: Long?)

internal interface OpenSkyProxyApi {
    @GET("v1/oag/status")
    suspend fun oagStatus(
        @Header("Authorization") authorization: String,
        @Query("carrier") carrier: String,
        @Query("number") number: Int,
        @Query("date") date: String,
        @Query("dep") departure: String,
        @Query("arr") arrival: String,
    ): Response<OagFlightResponse>

    @GET("v1/board")
    suspend fun board(@Header("Authorization") authorization: String, @Query("iata") iata: String): Response<SharedBoard>

    @GET("v1/health")
    suspend fun health(@Header("Authorization") authorization: String): Response<OpenSkyProxyHealth>

    @GET("v1/variflight/health")
    suspend fun variFlightHealth(@Header("Authorization") authorization: String): Response<OpenSkyProxyHealth>

    @GET("v1/variflight/status")
    suspend fun variFlight(@Header("Authorization") authorization: String, @Query("number") number: String,
        @Query("date") date: String, @Query("dep") dep: String, @Query("arr") arr: String,
        @Query("scheduled") scheduled: Long, @Query("phase") phase: String): Response<VariFlightObservation>

    @GET("v1/variflight/search")
    suspend fun searchVariFlight(
        @Header("Authorization") authorization: String,
        @Query("number") number: String,
        @Query("date") date: String,
        @Query("dep") dep: String? = null,
        @Query("arr") arr: String? = null,
    ): Response<JsonElement>

    @GET("v1/state")
    suspend fun state(
        @Header("Authorization") authorization: String,
        @Query("icao24") icao24: String,
    ): Response<OpenSkyProxyState>

    @GET("v1/inbound")
    suspend fun inbound(
        @Header("Authorization") authorization: String,
        @Query("icao24") icao24: String,
        @Query("airport") airport: String,
        @Query("before") before: Long,
    ): Response<OpenSkyProxyInbound>

    @GET("v1/history")
    suspend fun history(
        @Header("Authorization") authorization: String,
        @Query("airport") airport: String,
        @Query("from") from: String,
        @Query("callsign") callsign: String,
        @Query("begin") begin: Long,
        @Query("end") end: Long,
    ): Response<List<OpenSkyProxyHistoryFlight>>
}

internal data class OpenSkyProxyHealth(val status: String? = null)

internal data class VariFlightSearchFlight(
    val flightNumber: String? = null,
    val departureIata: String? = null,
    val arrivalIata: String? = null,
    val departureScheduled: String? = null,
    val arrivalScheduled: String? = null,
    val departureActual: String? = null,
    val arrivalActual: String? = null,
    val status: String? = null,
    val departureTerminal: String? = null,
    val arrivalTerminal: String? = null,
    val departureGate: String? = null,
    val checkInDesk: String? = null,
    val aircraftReg: String? = null,
    val aircraftModeS: String? = null,
    val observedAt: Long? = null,
    val departureEstimated: String? = null,
    val arrivalEstimated: String? = null,
)

data class VariFlightSearchDiagnostic(
    val fnum: String? = null,
    val date: String? = null,
    val dep: String? = null,
    val arr: String? = null,
    val mcpMethod: String? = null,
    val proxyStatus: Int? = null,
    val providerStatus: Int? = null,
    val parsedRows: Int? = null,
    val matchedRows: Int? = null,
    val category: String? = null,
)

internal data class VariFlightSearchEnvelope(
    val flights: List<VariFlightSearchFlight>? = null,
    val diagnostic: VariFlightSearchDiagnostic? = null,
    val error: String? = null,
    val providerStatus: Int? = null,
)

internal data class OpenSkyProxyState(
    val icao24: String? = null,
    val callsign: String? = null,
    val observedAt: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeMeters: Double? = null,
    val speedMetersPerSecond: Double? = null,
    val headingDegrees: Double? = null,
    val onGround: Boolean? = null,
    val originCountry: String? = null,
    val lastContact: Long? = null,
    val barometricMeters: Double? = null,
    val geometricMeters: Double? = null,
    val verticalRate: Double? = null,
    val squawk: String? = null,
    val spi: Boolean? = null,
    val positionSource: Int? = null,
    val category: Int? = null,
    val sensors: List<Long>? = null,
    val snapshotAt: Long? = null,
) {
    fun telemetryFor(flight: TrackedFlight, now: Long): LiveTelemetry? {
        val manualHex = flight.manualModeS.openSkyHex()
        if (manualHex == null && !flight.acceptsSkyCallsign(callsign)) return null
        return aircraftObservation(flight.effectiveModeS, now)
    }

    fun aircraftObservation(address: String?, now: Long): LiveTelemetry? {
        val hex = address.openSkyHex() ?: return null
        if (icao24.openSkyHex() != hex) return null
        val actualCallsign = callsign?.trim()?.takeIf(String::isNotEmpty)
        val observationTime = observedAt?.takeIf { it in (now / 1_000 - 3_600)..(now / 1_000) } ?: return null
        val lat = latitude?.takeIf { it in -90.0..90.0 } ?: return null
        val lon = longitude?.takeIf { it in -180.0..180.0 } ?: return null
        return LiveTelemetry(
            lat = lat,
            lon = lon,
            altitudeM = altitudeMeters?.takeIf { it in -2_000.0..100_000.0 }?.roundToInt(),
            speedKmh = speedMetersPerSecond?.takeIf { it in 0.0..2_000.0 }?.let { (it * 3.6).roundToInt() },
            headingDeg = headingDegrees?.takeIf { it in 0.0..<360.0 },
            onGround = onGround,
            squawk = squawk?.takeIf { it.matches(Regex("[0-7]{4}")) },
            openSky = OpenSkyDetails(
                hex, actualCallsign, originCountry?.trim()?.take(100),
                lastContact?.takeIf { it in observationTime..(now / 1000 + 10) },
                barometricMeters?.takeIf { it in -2000.0..100000.0 },
                geometricMeters?.takeIf { it in -2000.0..100000.0 },
                verticalRate?.takeIf { it.isFinite() }, spi, positionSource, category,
                sensors?.filterNotNull()?.take(128), snapshotAt?.takeIf { it in observationTime..(now / 1000 + 10) },
            ),
            source = OPEN_SKY_SOURCE,
            fetchedAt = observationTime * 1_000,
        )
    }
}

internal fun String?.openSkyHex(): String? =
    this?.trim()?.lowercase()?.removePrefix("0x")?.takeIf { it.matches(Regex("[a-f0-9]{6}")) }

internal data class OpenSkyProxyHistoryFlight(
    val icao24: String? = null,
    val callsign: String? = null,
    val from: String? = null,
    val to: String? = null,
    val firstSeen: Long? = null,
    val lastSeen: Long? = null,
    val estimates: Map<String, Long>? = null,
)

internal data class OpenSkyHistoryWindow(val begin: Long, val end: Long)

internal fun openSkyHistoryWindows(now: Long, days: Int): List<OpenSkyHistoryWindow> {
    if (days <= 0) return emptyList()
    val nowSeconds = now / 1_000
    val endExclusive = Math.floorDiv(nowSeconds, 86_400L) * 86_400L
    var begin = endExclusive - days * 86_400L
    return buildList {
        while (begin < endExclusive) {
            val windowEnd = minOf(begin + 2 * 86_400L, endExclusive)
            add(OpenSkyHistoryWindow(begin, windowEnd - 1))
            begin = windowEnd
        }
    }
}

internal fun openSkyFlightHistory(
    observations: List<OpenSkyProxyHistoryFlight>,
    expectedCallsign: String,
    departureIcao: String,
    arrivalIcao: String,
    routeKey: String,
    days: Int,
    loadedAt: Long,
    departureTimeZone: String?,
): FlightHistory {
    val now = loadedAt / 1_000
    val todayUtc = Math.floorDiv(now, 86_400L) * 86_400L
    val earliest = todayUtc - days * 86_400L
    val zone = departureTimeZone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneOffset.UTC
    val normalizedCallsign = expectedCallsign.normalizeOpenSkyCallsign()
    val entries = observations.distinctBy { Triple(it.icao24, it.firstSeen, it.lastSeen) }.mapNotNull { observation ->
        val aircraft = observation.icao24.openSkyHex() ?: return@mapNotNull null
        val callsign = observation.callsign.normalizeOpenSkyCallsign()
        val from = observation.from?.uppercase()?.takeIf(AviationRegistry::isValidIcao) ?: return@mapNotNull null
        val to = observation.to?.uppercase()?.takeIf(AviationRegistry::isValidIcao) ?: return@mapNotNull null
        val lastSeen = observation.lastSeen?.takeIf { it in earliest until todayUtc } ?: return@mapNotNull null
        val firstSeen = observation.firstSeen?.takeIf { it in 1..lastSeen } ?: return@mapNotNull null
        if (!FlightIdentity.callsignsMatch(callsign, normalizedCallsign) || from != departureIcao ||
            to != arrivalIcao) return@mapNotNull null
        HistoryEntry(
            observation = ObservedLeg(observation.callsign, aircraft, from, to, firstSeen, lastSeen, observation.estimates),
            icao24 = aircraft,
            date = Instant.ofEpochSecond(firstSeen).atZone(zone).toLocalDate().toString(),
            route = "${AviationRegistry.findAirport(from)?.iata ?: from} → ${AviationRegistry.findAirport(to)?.iata ?: to}",
        )
    }.sortedByDescending { it.date }
    return FlightHistory(
        entries = entries,
        days = days,
        loadedAt = loadedAt,
        routeKey = routeKey,
        partial = false,
        source = OPEN_SKY_HISTORY_SOURCE,
    )
}

private fun String?.normalizeOpenSkyCallsign(): String =
    this?.let { FlightIdentity.callsign(it) }.orEmpty()

internal data class OpenSkyProxyInbound(
    val icao24: String? = null,
    val callsign: String? = null,
    val from: String? = null,
    val to: String? = null,
    val firstSeen: Long? = null,
    val lastSeen: Long? = null,
    val estimates: Map<String, Long>? = null,
) {
    fun legFor(flight: TrackedFlight, departureIcao: String, now: Long): InboundAircraftLeg? {
        val hex = flight.aircraftModeS.openSkyHex() ?: return null
        if (icao24.openSkyHex() != hex || to != departureIcao) return null
        val origin = from?.takeIf { AviationRegistry.isValidIcao(it) && it != departureIcao } ?: return null
        val departure = flight.departure ?: return null
        val deadline = departure.scheduledInstant?.epochSecond ?: return null
        val todayUtc = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate()
            .atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        val observed = lastSeen?.takeIf { it in (deadline - 86_400)..<minOf(deadline, todayUtc) } ?: return null
        if (firstSeen == null || firstSeen <= 0 || firstSeen >= observed) return null
        val zone = departure.effectiveTimeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() }
        val clock = zone?.let { Instant.ofEpochSecond(observed).atZone(it).format(DateTimeFormatter.ofPattern("HH:mm")) }
        return InboundAircraftLeg(
            number = callsign?.let { FlightIdentity.normalize(it).ifBlank { it.trim().uppercase() } }
                ?.takeIf { it.matches(Regex("[A-Z0-9]{2,8}")) },
            from = AviationRegistry.findAirport(origin)?.iata ?: origin,
            to = departure.airportKey() ?: departureIcao,
            status = null,
            statusRaw = null,
            arrivalClock = clock,
            actual = false,
            localSource = false,
            observation = ObservedLeg(callsign, hex, origin, departureIcao, firstSeen, observed, estimates),
            openSkyObservation = true,
        )
    }
}

// Within the 120-second observation window an independently matched position wins
// over a status response whose timestamp can be the HTTP receipt time.
internal fun preferredPosition(previous: LiveTelemetry?, fresh: LiveTelemetry?, now: Long): LiveTelemetry? {
    if (previous == null) return fresh
    if (fresh == null) return previous
    fun rank(point: LiveTelemetry): Int = when {
        now - point.fetchedAt !in 0..3_600_000 -> 0
        point.source == OPEN_SKY_SOURCE -> 3
        point.source.contains("район приёмника", true) -> 1
        point.source.contains("airplanes.live", true) || point.source.contains("adsb.lol", true) ||
            point.source.contains("adsb.fi", true) || point.source.contains("ADS-B", true) -> 2
        else -> 1
    }
    if (previous.receiverArea != fresh.receiverArea) return if (previous.receiverArea) fresh else previous
    val difference = kotlin.math.abs(previous.fetchedAt - fresh.fetchedAt)
    if (difference > POSITION_WINDOW_MS || difference > 15_000L && rank(previous) >= 2 && rank(fresh) >= 2) {
        return if (previous.fetchedAt > fresh.fetchedAt) previous else fresh
    }
    val diff = rank(previous) - rank(fresh)
    return if (diff > 0 || (diff == 0 && previous.fetchedAt > fresh.fetchedAt)) previous else fresh
}

internal fun cleanManualCallsign(raw: String?): String? =
    raw?.trim()?.uppercase()?.replace(Regex("[^A-Z0-9]"), "")?.takeIf { it.matches(Regex("[A-Z0-9]{2,8}")) }

internal fun TrackedFlight.candidateSkyCallsigns(): List<String> = buildList {
    cleanManualCallsign(manualCallsign)?.let(::add)
    FlightIdentity.callsign(operationalCallsign)?.let(::add)
    FlightIdentity.callsign(callsign)?.let(::add)
    val op = operatingCarrierIata?.trim()?.uppercase().orEmpty()
    if (op.isNotEmpty()) {
        FlightIdentity.withCarrier(flightNumber, op)?.let(FlightIdentity::icaoCallsign)?.let(::add)
    }
    // A-06: Rossiya SU6xxx series prioritizes SDM over AFL when operating carrier is not explicitly another airline.
    val rossiyaDigits = FlightIdentity.rossiyaLeg(flightNumber)
    if (rossiyaDigits != null && (op.isEmpty() || op in setOf("SU", "AFL", "FV", "SDM"))) {
        add("SDM$rossiyaDigits")
        add("AFL$rossiyaDigits")
    }
    FlightIdentity.icaoCallsign(flightNumber)?.let(::add)
    if (isEmpty()) FlightIdentity.normalize(flightNumber).takeIf { it.isNotEmpty() }?.let(::add)
}.map { it.trim().uppercase() }.filter { it.matches(Regex("[A-Z0-9]{2,8}")) }.distinct().take(4)

internal fun AdsbAircraftDto.toAdsbLolTelemetry(
    now: Long,
    exactSource: String = SOURCE_ADSB_LOL,
    approxSource: String = SOURCE_ADSB_LOL_APPROX,
): LiveTelemetry? {
    val exactLat = lat?.takeIf { it.isFinite() && it in -90.0..90.0 }
    val exactLon = lon?.takeIf { it.isFinite() && it in -180.0..180.0 }
    val approxLat = rrLat?.takeIf { it.isFinite() && it in -90.0..90.0 }
    val approxLon = rrLon?.takeIf { it.isFinite() && it in -180.0..180.0 }
    val hasExact = exactLat != null && exactLon != null
    val latitude = (if (hasExact) exactLat else approxLat) ?: return null
    val longitude = (if (hasExact) exactLon else approxLon) ?: return null
    val onGround = (altBaro as? String)?.equals("ground", true) == true
    val altitudeFeet = (altBaro as? Number)?.toDouble()
    val altitudeMeters = if (onGround) 0 else altitudeFeet?.takeIf { it in -2000.0..100000.0 }?.let { (it * 0.3048).roundToInt() }
    val ageSec = (if (hasExact) seenPos else seen)?.takeIf { it.isFinite() && it >= 0.0 }
    val observedAt = ageSec?.let { (now - (it * 1000.0).toLong()).coerceAtLeast(0L) } ?: 0L
    val cleanHex = hex.openSkyHex()
    val cleanCallsign = flight?.trim()?.takeIf(String::isNotEmpty)
    val vRateMs = baroRate?.takeIf { it.isFinite() && it in -20000.0..20000.0 }?.let { it * 0.00508 }
    return LiveTelemetry(
        lat = latitude,
        lon = longitude,
        altitudeM = altitudeMeters,
        speedKmh = gs?.takeIf { it.isFinite() && it in 0.0..2000.0 }?.let { (it * 1.852).roundToInt() },
        headingDeg = track?.takeIf { it.isFinite() && it in 0.0..360.0 }?.let { if (it == 360.0) 0.0 else it },
        squawk = squawk?.trim()?.takeIf { it.matches(Regex("[0-7]{4}")) },
        onGround = if (!onGround && altitudeMeters == null) null else onGround,
        source = if (hasExact) exactSource else approxSource,
        fetchedAt = observedAt,
        openSky = if (cleanHex != null || cleanCallsign != null) {
            OpenSkyDetails(
                icao24 = cleanHex,
                callsign = cleanCallsign,
                originCountry = null,
                lastContact = observedAt / 1000,
                barometricMeters = altitudeMeters?.toDouble(),
                geometricMeters = null,
                verticalRate = vRateMs,
                spi = null,
                positionSource = if (hasExact) 0 else 2,
                category = null,
                sensors = null,
                snapshotAt = observedAt / 1000,
            )
        } else null,
    )
}

// Accept equivalent formats and an assigned ATC identifier, never a carrier prefix alone.
internal fun TrackedFlight.acceptsSkyCallsign(raw: String?): Boolean {
    if (raw.isNullOrBlank()) return true
    val reg = aircraftReg?.let { SkyGuardRepository.normalizeRegKey(it) }
    if (reg != null && reg.length in 4..10 && SkyGuardRepository.normalizeRegKey(raw) == reg) return true
    val rossiyaDigits = FlightIdentity.rossiyaLeg(flightNumber)
    val expected = listOfNotNull(
        cleanManualCallsign(manualCallsign),
        FlightIdentity.callsign(operationalCallsign),
        FlightIdentity.callsign(callsign),
        if (!operatingCarrierIata.isNullOrBlank()) {
            FlightIdentity.withCarrier(flightNumber, operatingCarrierIata)?.let(FlightIdentity::icaoCallsign)
        } else null,
        rossiyaDigits?.let { "SDM$it" },
        rossiyaDigits?.let { "AFL$it" },
        FlightIdentity.icaoCallsign(flightNumber),
        FlightIdentity.normalize(flightNumber).takeIf { it.isNotEmpty() }
    )
    return expected.any { FlightIdentity.callsignsMatch(it, raw) }
}

// Numeric Russian allocation. A candidate for a state query, never evidence of flight assignment.
internal fun russianAddressCandidate(registration: String?): String? {
    val reg = java.text.Normalizer.normalize(registration.orEmpty(), java.text.Normalizer.Form.NFKC)
        .trim().uppercase(java.util.Locale.ROOT)
    val digits = Regex("""RA[\p{Pd} ]?([0-9]{5})""").matchEntire(reg)?.groupValues?.get(1) ?: return null
    return (0x140000 + digits.toInt()).toString(16)
}
