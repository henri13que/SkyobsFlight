package com.skyguard.flight

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/*
 * OAG Connections и Master Data: отдельные продукты OAG с отдельными ключами.
 * Адреса и поля сверены 24.12.2026 с developers.oag.com/apis: flight-info-connections-v1, carriers-v1, locations-v1, equipment-v1.
 */

internal const val OAG_CONNECTIONS_SOURCE = "OAG Connections"
internal const val OAG_MASTER_SOURCE = "OAG Master Data"

internal interface OagConnectionsApi {
    @GET("flight-connections/")
    suspend fun connections(
        @Header("Subscription-Key") key: String,
        @Query("DepartureDate") date: String,
        @Query("DepartureAirport") departure: String,
        @Query("ArrivalAirport") arrival: String,
        @Query("ViaPoint") via: String? = null,
        @Query("Leg1CarrierCode") firstCarrier: String? = null,
        @Query("Leg2CarrierCode") secondCarrier: String? = null,
        @Query("MinConnectingTime") minMinutes: Long? = null,
        @Query("MaxConnectingTime") maxMinutes: Long? = null,
        @Query("Cursor") cursor: String? = null,
        @Query("Service") service: String = "p",
        @Query("Limit") limit: Int = 10,
        @Query("version") version: String = "v1",
    ): Response<OagConnectionsResponse>
}

internal interface OagMasterDataApi {
    @GET("carriers/")
    suspend fun carriers(
        @Header("Subscription-Key") key: String,
        @Query("CarrierCode") code: String,
        @Query("CodeType") type: String,
        @Query("Limit") limit: Int = 1,
        @Query("version") version: String = "v1",
    ): Response<JsonElement>

    @GET("locations/")
    suspend fun locations(
        @Header("Subscription-Key") key: String,
        @Query("AirportCode") code: String,
        @Query("CodeType") type: String,
        @Query("Limit") limit: Int = 1,
        @Query("version") version: String = "v1",
    ): Response<JsonElement>

    @GET("equipment/")
    suspend fun equipment(
        @Header("Subscription-Key") key: String,
        @Query("AircraftCode") code: String,
        @Query("CodeType") type: String,
        @Query("Limit") limit: Int = 1,
        @Query("version") version: String = "v1",
    ): Response<JsonElement>
}

internal data class OagConnectionsResponse(val data: List<OagConnection?>? = null, val paging: OagPaging? = null)

internal data class OagConnection(
    val arrivalIntervalDays: Int? = null,
    val elapsedTime: Int? = null,
    val isSelfConnection: Boolean? = null,
    val leg1: OagConnectionLeg? = null,
    val leg2: OagConnectionLeg? = null,
)

internal data class OagConnectionLeg(
    val departure: OagLegPoint? = null,
    val arrival: OagLegPoint? = null,
    val carrierCode: OagCodes? = null,
    val flightNumber: Int? = null,
    val connectionTime: Int? = null,
    val codeshare: OagCodeshare? = null,
)

internal data class OagLegPoint(val airport: OagCodes? = null, val localTime: String? = null)
internal data class OagCodeshare(val comments010: List<String?>? = null, val comment050: String? = null)

/** Что спросить у OAG про пару рейсов. Null, если данных о рейсах не хватает. */
internal data class OagPair(
    val date: String,
    val from: String,
    val to: String,
    val arrivesAt: String,
    val leavesFrom: String,
    val first: OagDesignator,
    val second: OagDesignator,
    val plannedMinutes: Long,
) {
    val via: String get() = listOf(arrivesAt, leavesFrom).distinct().joinToString(",")
    val key: String get() = listOf(date, from, via, to, first, second, plannedMinutes).joinToString("|") {
        if (it is OagDesignator) it.carrier + it.number + it.suffix else it.toString()
    }

    companion object {
        private fun iata(code: String?): String? = code?.trim()?.uppercase()?.takeIf(AviationRegistry::isValidIata)
            ?: AviationRegistry.findAirport(code)?.iata?.takeIf(String::isNotBlank)

        fun of(arriving: TripLegView, next: TripLegView, info: TripConnection): OagPair? {
            val from = iata(arriving.from) ?: return null
            val to = iata(next.to) ?: return null
            // Туда и обратно через один город: такой «пересадки» в OAG нет, запрос был бы потрачен зря.
            if (from == to) return null
            return OagPair(
                date = (arriving.flight?.date ?: arriving.reference.date)
                    ?.takeIf { runCatching { LocalDate.parse(it) }.isSuccess } ?: return null,
                from = from, to = to,
                arrivesAt = iata(arriving.to) ?: return null,
                leavesFrom = iata(next.from) ?: return null,
                first = OagDesignator.from(arriving.reference.flightNumber) ?: return null,
                second = OagDesignator.from(next.reference.flightNumber) ?: return null,
                plannedMinutes = info.plannedMinutes?.takeIf { it in 0L..1439L } ?: return null,
            )
        }
    }
}

/** Расписание OAG обновляется раз в неделю, поэтому небольшой сдвиг времени не считается другой стыковкой. */
internal const val OAG_PAIR_TOLERANCE = 30L

private fun OagConnectionLeg.isFlight(wanted: OagDesignator): Boolean {
    if (carrierCode?.iata.equals(wanted.carrier, true) && flightNumber == wanted.number) return true
    val shared = codeshare?.comments010.orEmpty().filterNotNull() + listOfNotNull(codeshare?.comment050)
    return shared.any { text ->
        Regex("\\b([A-Z0-9]{2}) ?0*([0-9]{1,4})(?![0-9])").findAll(text.uppercase()).any {
            it.groupValues[1] == wanted.carrier && it.groupValues[2].toInt() == wanted.number
        }
    }
}

private fun OagLegPoint?.isAt(code: String) = this?.airport?.iata.equals(code, true)

internal fun OagConnection.matches(pair: OagPair): Boolean {
    val a = leg1 ?: return false
    val b = leg2 ?: return false
    val gap = a.connectionTime?.toLong() ?: return false
    return a.isFlight(pair.first) && b.isFlight(pair.second) &&
        a.departure.isAt(pair.from) && a.arrival.isAt(pair.arrivesAt) &&
        b.departure.isAt(pair.leavesFrom) && b.arrival.isAt(pair.to) &&
        gap in pair.plannedMinutes - OAG_PAIR_TOLERANCE..pair.plannedMinutes + OAG_PAIR_TOLERANCE
}

internal data class OagOption(
    val first: String,
    val second: String,
    val via: String,
    val departs: String,
    val arrives: String,
    val arrivalDays: Int,
    val gapMinutes: Int,
    val selfConnection: Boolean,
)

internal data class OagPairRecord(
    val checkedAt: Long = 0,
    val confirmed: Boolean = false,
    val selfConnection: Boolean = false,
    val options: List<OagOption>? = null,
    val optionsAt: Long = 0,
    val optionsAfterDeparture: Boolean = false,
    val optionsMinimum: Long = 0,
) {
    fun checkIsFresh(now: Long): Boolean = checkedAt > 0 &&
        now - checkedAt in 0 until TimeUnit.DAYS.toMillis(if (confirmed) 7 else 1)

    /** Прежний ответ не подходит, если рейс уже вылетел или опаздывает заметно сильнее. */
    fun optionsAreFresh(now: Long, search: OagOptionSearch): Boolean = options != null &&
        now - optionsAt in 0 until TimeUnit.HOURS.toMillis(12) &&
        optionsAfterDeparture == search.departed && search.minimumMinutes - optionsMinimum in -60L..15L
}

/** @property minimumMinutes запас между рейсами по расписанию, с учётом опоздания первого рейса. */
internal data class OagOptionSearch(val departed: Boolean, val minimumMinutes: Long, val originZone: String?) {
    companion object {
        fun of(arriving: TripLegView, info: TripConnection, now: Long): OagOptionSearch {
            val planned = info.plannedMinutes ?: 0
            val delay = (planned - (info.minutes ?: planned)).coerceAtLeast(0)
            return OagOptionSearch(
                departed = arriving.flight?.hasDeparted(now) == true || arriving.flight?.hasLandedAtDestination(now) == true,
                minimumMinutes = delay + (info.mct?.minutes ?: 45),
                originZone = arriving.flight?.departure?.effectiveTimeZoneId,
            )
        }
    }
}

private fun clock(value: String?): LocalTime? = value?.let { runCatching { LocalTime.parse(it) }.getOrNull() }

/**
 * До вылета подходят любые маршруты этого дня, а после вылета только другие вторые рейсы к тому же первому.
 * Время в ответе местное, для уже улетевших вариантов оно сверяется с часами города вылета.
 */
internal fun oagOptions(rows: List<OagConnection?>, pair: OagPair, search: OagOptionSearch, now: Long): List<OagOption> {
    val local = search.originZone?.let { zone ->
        runCatching { Instant.ofEpochMilli(now).atZone(ZoneId.of(zone)).toLocalDateTime() }.getOrNull()
    }
    return rows.asSequence().filterNotNull().filterNot { it.matches(pair) }.mapNotNull { row ->
        val a = row.leg1 ?: return@mapNotNull null
        val b = row.leg2 ?: return@mapNotNull null
        val gap = a.connectionTime ?: return@mapNotNull null
        val departs = clock(a.departure?.localTime) ?: return@mapNotNull null
        val arrives = clock(b.arrival?.localTime) ?: return@mapNotNull null
        val firstCarrier = a.carrierCode?.iata ?: return@mapNotNull null
        val secondCarrier = b.carrierCode?.iata ?: return@mapNotNull null
        val firstNumber = a.flightNumber ?: return@mapNotNull null
        val secondNumber = b.flightNumber ?: return@mapNotNull null
        val sameFirst = a.isFlight(pair.first)
        if (search.departed && !sameFirst || sameFirst && gap < search.minimumMinutes) return@mapNotNull null
        if (!search.departed && local != null && !LocalDate.parse(pair.date).atTime(departs).isAfter(local)) return@mapNotNull null
        OagOption(
            first = "$firstCarrier $firstNumber", second = "$secondCarrier $secondNumber",
            via = listOfNotNull(a.arrival?.airport?.iata, b.departure?.airport?.iata).distinct().joinToString(" → "),
            departs = departs.toString().take(5), arrives = arrives.toString().take(5),
            arrivalDays = row.arrivalIntervalDays ?: 0, gapMinutes = gap, selfConnection = row.isSelfConnection == true,
        )
    }.distinctBy { listOf(it.first, it.second, it.departs) }
        .sortedWith(compareBy<OagOption> { it.arrivalDays }.thenBy { it.arrives }.thenBy { it.departs }).toList()
}

internal fun OagPaging.nextCursor(): String? {
    val url = next?.takeIf(String::isNotBlank)?.let { if (it.startsWith("http")) it else "https://api.oag.com/" + it.trimStart('/') }
        ?.toHttpUrlOrNull() ?: return null
    val name = url.queryParameterNames.firstOrNull { it.equals("cursor", true) || it.equals("after", true) } ?: return null
    return url.queryParameter(name)?.takeIf(String::isNotBlank)
}

/** Ответы хранятся на телефоне, чтобы открытие карточки не тратило квоту повторно. */
internal object OagConnectionStore {
    private const val KEY = "pairs"
    private const val KEEP = 40
    private val gson = Gson()
    private val state = MutableStateFlow<Map<String, OagPairRecord>>(emptyMap())
    @Volatile private var prefs: SharedPreferences? = null

    fun observe(context: Context): StateFlow<Map<String, OagPairRecord>> {
        ensureLoaded(context)
        return state.asStateFlow()
    }

    fun get(context: Context, pair: OagPair): OagPairRecord? = observe(context).value[pair.key]

    @Synchronized
    fun update(context: Context, pair: OagPair, change: (OagPairRecord) -> OagPairRecord) {
        ensureLoaded(context)
        val next = (state.value + (pair.key to change(state.value[pair.key] ?: OagPairRecord()))).entries
            .sortedByDescending { maxOf(it.value.checkedAt, it.value.optionsAt) }.take(KEEP).associate { it.toPair() }
        prefs?.edit { putString(KEY, gson.toJson(next)) }
        state.value = next
    }

    @Synchronized
    private fun ensureLoaded(context: Context) {
        if (prefs != null) return
        val stored = context.applicationContext.getSharedPreferences("skyobs_oag_connections", Context.MODE_PRIVATE)
        state.value = parse(stored.getString(KEY, null))
        prefs = stored
    }

    fun parse(json: String?): Map<String, OagPairRecord> = json?.let {
        runCatching { gson.fromJson<Map<String, OagPairRecord?>>(it, object : TypeToken<Map<String, OagPairRecord?>>() {}.type) }.getOrNull()
    }.orEmpty().mapNotNull { (key, value) -> value?.let { key to it } }.toMap()
}

// ---------------- Master Data ----------------

internal enum class OagCodeKind { CARRIER, AIRPORT, AIRCRAFT }

internal data class OagUnknownCode(val kind: OagCodeKind, val code: String) {
    val key: String get() = "$kind:$code"
    /** У авиакомпаний и самолётов длина кода ИАТА и ИКАО разная, у аэропортов тоже. */
    val type: String get() = when (kind) {
        OagCodeKind.CARRIER -> if (code.length == 2) "IATA" else "ICAO"
        OagCodeKind.AIRPORT -> if (code.length == 3) "IATA" else "ICAO"
        OagCodeKind.AIRCRAFT -> if (code.length == 3) "IATA" else "ICAO"
    }
}

internal data class OagKnownCode(
    val checkedAt: Long = 0,
    val name: String? = null,
    val iata: String? = null,
    val icao: String? = null,
    val city: String? = null,
    val country: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
)

private fun JsonObject.child(name: String): JsonObject? = get(name)?.takeIf(JsonElement::isJsonObject)?.asJsonObject
private fun JsonObject.text(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf(String::isNotEmpty)
private fun JsonObject.number(name: String): Double? =
    get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() }?.takeIf(Double::isFinite)

/** На портале показан один объект, а остальные продукты OAG отдают список в data. Читаются оба вида. */
internal fun oagRows(body: JsonElement?): List<JsonObject> {
    val rows = when {
        body == null -> null
        body.isJsonArray -> body
        body.isJsonObject -> body.asJsonObject.get("data") ?: body
        else -> null
    } ?: return emptyList()
    return if (rows.isJsonArray) rows.asJsonArray.filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject)
    else listOfNotNull(rows.takeIf(JsonElement::isJsonObject)?.asJsonObject)
}

/** Возвращает запись без имени, если OAG такого кода не знает или код принадлежит сразу нескольким компаниям. */
internal fun readOagCode(wanted: OagUnknownCode, body: JsonElement?, now: Long): OagKnownCode {
    val miss = OagKnownCode(checkedAt = now)
    val row = oagRows(body).firstOrNull { row ->
        row.child("code")?.let { it.text(if (wanted.type == "IATA") "iata" else "icao") }.equals(wanted.code, true)
    } ?: return miss
    val iata = row.child("code")?.text("iata")?.uppercase()
    val icao = row.child("code")?.text("icao")?.uppercase()
    return when (wanted.kind) {
        OagCodeKind.CARRIER -> {
            if (row.get("duplicateCarrier")?.takeIf { it.isJsonPrimitive }?.asBoolean == true) return miss
            val name = row.child("alternativeName")?.child("iata")?.text("display")?.removePrefix("dba ") ?: row.text("name")
            miss.copy(name = name, iata = iata, icao = icao)
        }
        OagCodeKind.AIRPORT -> {
            val place = row.child("place")
            val lat = place?.child("latitude")?.number("decimalDegrees")?.takeIf { it in -90.0..90.0 }
            val lon = place?.child("longitude")?.number("decimalDegrees")?.takeIf { it in -180.0..180.0 }
            // Без координат аэропорт нельзя показать на карте и посчитать расстояние.
            if (lat == null || lon == null) return miss
            miss.copy(name = row.text("name") ?: row.child("alternativeName")?.text("iata"), iata = iata, icao = icao,
                city = place.child("city")?.text("name"), country = place.child("country")?.text("code")?.uppercase(), lat = lat, lon = lon)
        }
        OagCodeKind.AIRCRAFT -> {
            val spec = row.child("specification")?.child("iata")
            val maker = spec?.child("manufacturer")?.text("name")
            val model = spec?.text("model")
            miss.copy(name = model?.let { if (maker == null || it.startsWith(maker, true)) it else "$maker $it" }, iata = iata, icao = icao)
        }
    }
}

/** Коды, которых нет во встроенных справочниках. Пока справочники не загружены, список пуст: иначе незнакомыми были бы все. */
internal fun unknownOagCodes(
    flights: List<TrackedFlight>,
    known: (OagUnknownCode) -> Boolean,
    classified: (String) -> Boolean,
): List<OagUnknownCode> = flights.flatMap { flight ->
    val carrier = flight.flightNumber.uppercase().replace(" ", "")
        .let { Regex("^([A-Z]{3}|[A-Z][A-Z0-9]|[0-9][A-Z])0*[0-9]{1,4}[A-Z]?$").find(it)?.groupValues?.get(1) }
        ?.takeIf { code -> flight.airlineName.let { it.isNullOrBlank() || it.equals(code, true) } }
        ?.takeIf { AviationRegistry.findAirline(it) == null }
    val airports = listOfNotNull(flight.departure, flight.arrival).mapNotNull { point ->
        (point.iata?.takeIf(String::isNotBlank) ?: point.icao)?.trim()?.uppercase()
            ?.takeIf { AviationRegistry.isValidAirportCode(it) && AviationRegistry.findAirport(it) == null }
    }
    val aircraft = flight.aircraftModel?.trim()?.uppercase()
        ?.takeIf { it.matches(Regex("[A-Z0-9]{3,4}")) && it.any(Char::isDigit) && !classified(it) }
    listOfNotNull(carrier?.let { OagUnknownCode(OagCodeKind.CARRIER, it) }) +
        airports.map { OagUnknownCode(OagCodeKind.AIRPORT, it) } +
        listOfNotNull(aircraft?.let { OagUnknownCode(OagCodeKind.AIRCRAFT, it) })
}.distinct().filterNot(known)

/** Ответы Master Data. Найденное хранится всегда, ненайденное спрашивается снова не раньше чем через 30 дней. */
internal object OagCodeBook {
    private const val KEY = "codes"
    private val gson = Gson()
    private val codes = ConcurrentHashMap<String, OagKnownCode>()
    @Volatile private var prefs: SharedPreferences? = null

    @Synchronized
    fun load(context: Context) {
        if (prefs != null) return
        val stored = context.applicationContext.getSharedPreferences("skyobs_oag_master", Context.MODE_PRIVATE)
        codes.putAll(parse(stored.getString(KEY, null)))
        prefs = stored
    }

    fun parse(json: String?): Map<String, OagKnownCode> = json?.let {
        runCatching { gson.fromJson<Map<String, OagKnownCode?>>(it, object : TypeToken<Map<String, OagKnownCode?>>() {}.type) }.getOrNull()
    }.orEmpty().mapNotNull { (key, value) -> value?.let { key to it } }.toMap()

    @Synchronized
    fun save(code: OagUnknownCode, value: OagKnownCode) {
        codes[code.key] = value
        prefs?.edit { putString(KEY, gson.toJson(codes.toMap())) }
    }

    fun answered(code: OagUnknownCode, now: Long): Boolean = codes[code.key]?.let {
        it.name != null || now - it.checkedAt in 0 until TimeUnit.DAYS.toMillis(30)
    } == true

    private fun find(kind: OagCodeKind, code: String?): OagKnownCode? =
        code?.trim()?.uppercase()?.takeIf(String::isNotEmpty)?.let { codes["$kind:$it"] }?.takeIf { it.name != null }

    fun airline(code: String?): AirlineEntry? = find(OagCodeKind.CARRIER, code)?.let {
        AirlineEntry(it.iata.orEmpty(), it.icao.orEmpty(), it.name.orEmpty(), it.name.orEmpty())
    }

    fun airport(code: String?): AirportEntry? = find(OagCodeKind.AIRPORT, code)?.let {
        val name = it.name.orEmpty()
        val city = it.city ?: name
        AirportEntry(it.iata.orEmpty(), it.icao.orEmpty(), name, name, city, city, it.country.orEmpty(),
            it.lat ?: return null, it.lon ?: return null)
    }

    fun aircraft(code: String?): String? = find(OagCodeKind.AIRCRAFT, code)?.name

    internal fun clearForTest() = codes.clear()
}
