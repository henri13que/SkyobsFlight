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
    val label = day.replace(Regex("""[\s\p{Zs}]+"""), " ").trim()
    val written = java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive()
        .appendPattern("d MMM uuuu").toFormatter(Locale.ENGLISH).withResolverStyle(java.time.format.ResolverStyle.STRICT)
    val date = runCatching { LocalDate.parse(label, written) }.getOrNull()
        ?: runCatching { LocalDate.parse(label) }.getOrNull()
        ?: runCatching { LocalDate.parse(day, DateTimeFormatter.ofPattern("dd-MM-uuuu", Locale.ROOT)
            .withResolverStyle(java.time.format.ResolverStyle.STRICT)) }.getOrNull() ?: run {
        val md = runCatching { MonthDay.parse(label, java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d MMM").toFormatter(Locale.ENGLISH)) }.getOrNull() ?: return null
        (reference.year - 1..reference.year + 1).filter(md::isValidYear).map(md::atYear)
            .minByOrNull { abs(it.toEpochDay() - reference.toEpochDay()) } ?: return null
    }
    if (abs(date.toEpochDay() - reference.toEpochDay()) > 3) return null
    return runCatching { date.atTime(LocalTime.parse(if (clock.getOrNull(1) == ':') "0$clock" else clock)) }.getOrNull()
}

internal fun skyLinkFeedback(reason: String): String = "SkyLink · HTTP 200 · " + when (reason) {
    "number" -> tr("В ответе другой номер рейса.", "The returned flight number does not match.")
    "date" -> tr("Местная дата вылета не совпадает с выбранной.", "The local departure date does not match.")
    "route" -> tr("Не удалось сопоставить аэропорты рейса.", "The airports could not be matched.")
    "time" -> tr("В расписании не хватает данных или время указано противоречиво.", "The schedule is incomplete or inconsistent.")
    else -> tr("Не удалось распознать формат ответа о рейсе.", "The flight response format was not recognized.")
}

private val skyPortCode = Regex("[A-Za-z]{3,4}")
private val skyPortPair = Regex("""([A-Za-z]{3,4})\s*[/|,–-]\s*([A-Za-z]{3,4})""")
private val skyPortDecorated = Regex("""(?:^|[(\[])\s*([A-Z]{3,4})(?:\s*[/|,–-]\s*|\s+)([A-Z]{3,4})\s*(?:$|[)\]])""")
private val skyPortEdge = Regex("""^([A-Z]{3,4})\s+[-–—:]\s+|\s+[-–—:]\s+([A-Z]{3,4})$""")
private val skyPortTag = Regex("""[(\[]\s*([A-Za-z]{3,4})\s*[)\]]""")

private fun skyLinkTokens(data: JsonObject): Pair<Set<String>, Set<String>> {
    val nested = data.get("airport")?.takeIf { it.isJsonObject }?.asJsonObject
    val codes = linkedSetOf<String>()
    val names = linkedSetOf<String>()
    fun collect(raw: String?) {
        val label = raw?.replace(Regex("""[\s\p{Zs}]+"""), " ")?.trim() ?: return
        val clean = label.replace(Regex("""[\u200b-\u200f\ufeff]"""), "").trim()
        if(clean!=label) { collect(clean); return }
        // A city alone is ambiguous. Accept explicit airport names and labelled codes only.
        val title=java.text.Normalizer.normalize(label,java.text.Normalizer.Form.NFKD)
            .replace(Regex("""\p{M}+"""),"").lowercase(Locale.ROOT).replace('ı','i').replace(Regex("[^a-z]+")," ").trim()
        when {
            Regex("""^(new york )?john f kennedy (international |intl )?airport( new york)?$""").matches(title) -> codes.add("JFK")
            title in setOf("istanbul airport","istanbul international airport","istanbul havalimani") -> codes.add("IST")
        }
        Regex("""\b(?:ICAO|IATA)\s*[:=]\s*([A-Z]{3,4})\b""").findAll(label).forEach { codes.add(it.groupValues[1]) }
        val pair = skyPortPair.matchEntire(label)
        when {
            skyPortCode.matches(label) -> codes.add(label)
            pair != null -> codes.addAll(pair.groupValues.drop(1))
            else -> {
                skyPortTag.findAll(label).forEach { codes.add(it.groupValues[1]) }
                skyPortDecorated.findAll(label).forEach { codes.addAll(it.groupValues.drop(1)) }
                skyPortEdge.findAll(label).forEach { codes.addAll(it.groupValues.drop(1).filter(String::isNotBlank)) }
                names.add(label)
            }
        }
    }
    for (obj in listOfNotNull(data, nested)) {
        for (key in listOf("iata", "icao", "iata_code", "icao_code", "airport_iata", "airport_icao", "airport_code", "airport", "airport_full", "airport_name", "airportCode", "iataCode", "icaoCode", "airportIata", "airportIcao")) collect(obj.field(key))
    }
    collect(nested?.field("code"))
    collect(nested?.field("name"))
    return codes.map { it.uppercase(Locale.ROOT) }.toSet() to names
}

internal fun skyLinkRouteHint(body: JsonObject): String {
    val flight = if (body.has("departure")) body else body.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: return ""
    fun hint(side: String): String {
        val part = flight.get(side)?.takeIf { it.isJsonObject }?.asJsonObject ?: return "?"
        return skyLinkTokens(part).first.take(4).joinToString("/").ifEmpty {
            listOf("airport","airport_full").joinToString(",") { k ->
                val field=part[k]
                k+"="+when {
                    field==null || field.isJsonNull -> "∅"
                    field.isJsonObject -> "{}"
                    field.isJsonArray -> "[]"
                    else -> "#"+field.asString.length
                }
            }
        }
    }
    return hint("departure") + " → " + hint("arrival")
}

internal fun skyLinkAirport(data: JsonObject, lookup: (String) -> AirportEntry?): AirportEntry? {
    val (codes, names) = skyLinkTokens(data)
    val matches = codes.mapNotNull { lookup(it) }.filter { it.iata.isNotBlank() }
    if (matches.isNotEmpty()) return matches.distinctBy { it.iata }.singleOrNull()
    return names.filter { it.length > 4 }.mapNotNull {
        AviationRegistry.findAirportUnambiguousBySkyLinkTitle(it)?.takeIf { a -> a.iata.isNotBlank() }
    }.distinctBy { it.iata }.singleOrNull()
}

internal fun skyLinkFlight(
    json: JsonObject, number: String, date: String, route: Pair<String, String>?, now: Long,
    rejected: (String) -> Unit = {},
    airport: (String) -> AirportEntry? = { code -> AviationRegistry.findAirport(code.takeIf { it.length == 3 }, code.takeIf { it.length == 4 }, null) },
): TrackedFlight? {
    fun reject(reason: String): Nothing? {
        rejected(reason)
        return null
    }
    val flight = if (json.has("flight_number")) json else json.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: return reject("format")
    val id = FlightIdentity.normalize(flight.field("flight_number") ?: return reject("format"))
    if (id.isBlank()) return reject("format")
    if (id != FlightIdentity.normalize(number)) return reject("number")
    val day = LocalDate.parse(date)
    val status = variFlightStatus(flight.field("status")) ?: FlightStatus.UNKNOWN
    val departed = status in setOf(FlightStatus.DEPARTED, FlightStatus.EN_ROUTE, FlightStatus.APPROACHING, FlightStatus.ARRIVED)
    val disrupted = status == FlightStatus.DIVERTED || status == FlightStatus.CANCELED
    fun endpoint(part: String, origin: Boolean): FlightEndpoint? {
        val data = flight.get(part)?.takeIf { it.isJsonObject }?.asJsonObject ?: return reject("format")
        val ref = skyLinkAirport(data, airport) ?: return reject("route")
        val zone = ref.timeZoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return reject("route")
        fun stamp(prefix: String) = skyLinkStamp(data.field(prefix + "_date"), data.field(prefix + "_time"), day)
            ?.takeIf { zone.rules.getValidOffsets(it).size == 1 }
        val scheduled = stamp("scheduled") ?: return reject("time")
        if (origin && scheduled.toLocalDate() != day) return reject("date")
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
    if (dep.iata == arr.iata || route != null && route != (dep.iata to arr.iata)) return reject("route")
    val duration = (arr.scheduledInstant ?: return reject("time")).toEpochMilli() - (dep.scheduledInstant ?: return reject("time")).toEpochMilli()
    if (duration !in 1L..TimeUnit.HOURS.toMillis(24)) return reject("time")
    return TrackedFlight(id = flightLegId(id, date, dep.iata, arr.iata), flightNumber = id, date = date,
        callsign = FlightIdentity.callsign(null, id), airlineName = flight.field("airline"),
        departure = dep, arrival = arr, status = status, statusSource = SKY_LINK, dataSource = SKY_LINK,
        scheduleSource = SKY_LINK, scheduleUpdatedAt = now, lastUpdated = now,
        statusUpdatedAt = now.takeUnless { status == FlightStatus.UNKNOWN },
        identityHistory = listOf(FlightIdentity.resolve(number, source = SKY_LINK).evidence))
}
