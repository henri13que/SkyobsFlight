package com.skyguard.flight

import com.google.gson.JsonObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query

internal interface SkyLinkApi {
    @GET("flight_status/{number}")
    suspend fun status(
        @Header("x-api-key") key: String, @Path("number") number: String,
        @Query("date") date: String, @Query("origin") origin: String?, @Query("destination") destination: String?,
    ): Response<JsonObject>

    @GET("aircraft/registration/{reg}")
    suspend fun aircraft(@Header("x-api-key") key: String, @Path("reg") reg: String): Response<JsonObject>
}

// Internal flight IDs are padded. SkyLink lookup and the budget cache share one compact IATA key.
internal fun skyLinkNumber(raw: String): String? {
    val parts = FlightIdentity.parse(raw) ?: return null
    if (parts.suffix.isNotEmpty()) return null
    val digits = parts.digits.trimStart('0').ifEmpty { return null }
    return parts.iataCarrier + digits
}

internal const val SKY_LINK = "SkyLink"
internal const val SKY_LINK_WINDOW = 30L * 86_400_000L

// These are windows for missing facts, never a separate timer or a position poll.
internal fun skyLinkStage(now: Long, departure: Long?, arrival: Long?, departed: Boolean, gate: String?, belt: String?): String? =
    when {
        !departed && departure != null && departure - now in 1_800_001L..7_200_000L && gate.isNullOrBlank() -> "gate"
        !departed && departure != null && departure - now in -1_200_000L..1_800_000L -> "departure"
        departed && arrival != null && arrival - now in 1L..2_700_000L -> "arrival"
        departed && arrival != null && arrival - now in -2_100_000L..0L && belt.isNullOrBlank() -> "belt"
        else -> null
    }

private fun JsonObject.field(name: String) = get(name)?.takeIf { it.isJsonPrimitive }?.asString
    ?.trim()?.takeIf { it.length in 1..80 && it.lowercase() !in setOf("-", "null", "n/a", "unknown", "--") && it.none(Char::isISOControl) }

internal fun skyLinkAircraftHex(root: JsonObject, registration: String): String? {
    if (root.get("found")?.asString != "true") return null
    val aircraft = root.getAsJsonObject("aircraft") ?: return null
    val actual = aircraft.field("registration") ?: return null
    if (!actual.replace("-", "").equals(registration.replace("-", ""), true)) return null
    return aircraft.field("icao24")?.takeIf { it.matches(Regex("[0-9a-fA-F]{6}")) }?.openSkyHex()
}

internal fun skyLinkStamp(day: String?, clock: String?, reference: LocalDate): LocalDateTime? {
    if (day == null || clock == null) return null
    val date = runCatching { LocalDate.parse(day) }.getOrNull()
        ?: runCatching { LocalDate.parse(day, DateTimeFormatter.ofPattern("dd-MM-uuuu", Locale.ROOT)
            .withResolverStyle(java.time.format.ResolverStyle.STRICT)) }.getOrNull() ?: run {
        val md = runCatching { MonthDay.parse(day, java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM").toFormatter(Locale.ENGLISH)) }.getOrNull() ?: return null
        (reference.year - 1..reference.year + 1).filter(md::isValidYear).map(md::atYear)
            .minByOrNull { abs(it.toEpochDay() - reference.toEpochDay()) } ?: return null
    }
    if (abs(date.toEpochDay() - reference.toEpochDay()) > 3) return null
    return runCatching { date.atTime(LocalTime.parse(if (clock.getOrNull(1) == ':') "0$clock" else clock)) }.getOrNull()
}

internal fun skyLinkFlight(
    json: JsonObject, number: String, date: String, route: Pair<String, String>?, now: Long,
    airport: (String) -> AirportEntry? = { code -> AviationRegistry.findAirport(code.takeIf { it.length == 3 }, code.takeIf { it.length == 4 }, null) },
): TrackedFlight? {
    val id = FlightIdentity.normalize(json.field("flight_number") ?: return null)
    if (id.isBlank() || id != FlightIdentity.normalize(number)) return null
    val day = LocalDate.parse(date)
    val status = variFlightStatus(json.field("status")) ?: FlightStatus.UNKNOWN
    val departed = status in setOf(FlightStatus.DEPARTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING, FlightStatus.ARRIVED)
    val disrupted = status == FlightStatus.DIVERTED || status == FlightStatus.CANCELED
    fun endpoint(part: String, origin: Boolean): FlightEndpoint? {
        val data = json.getAsJsonObject(part) ?: return null
        val ref = airport(data.field("airport")?.uppercase(Locale.ROOT) ?: return null) ?: return null
        val zone = ref.timeZoneId?.let(ZoneId::of) ?: return null
        fun stamp(prefix: String) = skyLinkStamp(data.field(prefix + "_date"), data.field(prefix + "_time"), day)
            ?.takeIf { zone.rules.getValidOffsets(it).size == 1 }
        val scheduled = stamp("scheduled") ?: return null
        if (origin && scheduled.toLocalDate() != day) return null
        val update = if (disrupted) null else stamp(if (origin) "actual" else "estimated")
        // actual_time also means latest known time. A clock alone cannot confirm takeoff.
        val actual = update?.takeIf { origin && departed && it.atZone(zone).toInstant().toEpochMilli() <= now }
        return FlightEndpoint(
            iata = ref.iata, icao = ref.icao, city = ref.cityRu, airportName = ref.nameRu,
            lat = ref.lat, lon = ref.lon, timeZoneId = ref.timeZoneId,
            scheduled = scheduled.toString(), actual = actual?.toString(),
            revised = update?.takeIf { actual == null && it != scheduled }?.toString(),
            terminal = data.field("terminal").takeUnless { !origin && disrupted },
            gate = data.field("gate").takeUnless { !origin && disrupted },
            checkInDesk = data.field("checkin").takeIf { origin },
            baggageBelt = data.field("baggage").takeUnless { origin || disrupted },
        ).withAssignmentObservation(AirportAssignmentSource.SKYLINK, now)
    }
    val dep = endpoint("departure", true) ?: return null
    val arr = endpoint("arrival", false) ?: return null
    if (dep.iata == arr.iata || route != null && route != (dep.iata to arr.iata)) return null
    val duration = (arr.scheduledInstant ?: return null).toEpochMilli() - (dep.scheduledInstant ?: return null).toEpochMilli()
    if (duration !in 1L..TimeUnit.HOURS.toMillis(24)) return null
    return TrackedFlight(id = flightLegId(id, date, dep.iata, arr.iata), flightNumber = id, date = date,
        callsign = FlightIdentity.callsign(null, id), airlineName = json.field("airline"),
        departure = dep, arrival = arr, status = status, statusSource = SKY_LINK, dataSource = SKY_LINK,
        scheduleSource = SKY_LINK, scheduleUpdatedAt = now, lastUpdated = now,
        statusUpdatedAt = now.takeUnless { status == FlightStatus.UNKNOWN },
        identityHistory = listOf(FlightIdentity.resolve(number, source = SKY_LINK).evidence))
}
