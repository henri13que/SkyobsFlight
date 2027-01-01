package com.skyguard.flight

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class Insight(val tools: List<String>, val airport: Boolean = false) {
    SERVICE(listOf("getFlightServiceProfile")),
    PUNCTUAL(listOf("flightAnalyze")),
    TRACK(listOf("getFlightTrackDetail", "getFlightTrackLine")),
    PLAN_B(listOf("getFlightList")),
    ROTATION(listOf("getAircraftRotation", "getFlightByAircraftNumber")),
    OPERATIONS(listOf("getAirportOperationOverview"), true),
    BRIEF(listOf("getAirportWeatherBriefing"), true),
    STRATEGY(listOf("getAirportStrategy"), true);

    val tool: String get() = tools.first()

    val ttlMs: Long get() = when (this) {
        OPERATIONS, BRIEF -> 1_800_000L
        TRACK -> 300_000L
        PLAN_B, ROTATION -> 900_000L
        SERVICE, PUNCTUAL, STRATEGY -> 86_400_000L
    }
}

internal data class InsightTarget(
    val number: String = "",
    val date: String = "",
    val from: String = "",
    val to: String = "",
    val station: String = "",
    val reg: String = "",
    val country: String = "",
)

internal data class InsightTrackPoint(
    val lat: Double,
    val lon: Double,
    val altitudeM: Double? = null,
    val speedKmh: Double? = null,
    val time: String? = null,
)

internal data class InsightTrack(
    val points: List<InsightTrackPoint>,
    val totalPoints: Int,
    val maxAltitudeM: Int? = null,
    val maxSpeedKmh: Int? = null,
    val lastTime: String? = null,
)

internal data class InsightFlightItem(
    val number: String,
    val airline: String? = null,
    val from: String = "",
    val to: String = "",
    val depTime: String? = null,
    val arrTime: String? = null,
    val statusKey: String? = null,
    val registration: String? = null,
    val depEpochMs: Long? = null,
    val arrEpochMs: Long? = null,
) {
    fun displayDepTime(): String? = resolveEpochClock(depEpochMs, from) ?: depTime
    fun displayArrTime(): String? = resolveEpochClock(arrEpochMs, to) ?: arrTime
}

internal data class InsightStrategy(
    val highlights: List<String>,
    val guideUrl: String? = null,
)

internal data class InsightPayload(
    val facts: Map<String, Double> = emptyMap(),
    val track: InsightTrack? = null,
    val flights: List<InsightFlightItem> = emptyList(),
    val strategy: InsightStrategy? = null,
) {
    val isEmpty: Boolean
        get() = facts.isEmpty() &&
            (track == null || track.points.isEmpty()) &&
            flights.isEmpty() &&
            (strategy == null || (strategy.highlights.isEmpty() && strategy.guideUrl == null))
}

internal fun insightArgs(
    schema: JsonObject,
    target: InsightTarget,
    kind: Insight = if (target.station.isNotEmpty()) Insight.OPERATIONS else Insight.SERVICE,
    toolName: String = kind.tool,
): Map<String, Any>? {
    val properties = schema.get("properties")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
    if (schema["type"]?.asString != "object" || listOf("anyOf","oneOf","allOf").any(schema::has)) return null
    val args = linkedMapOf<String, Any>()
    fun assign(value: String, vararg options: String): Boolean {
        if (value.isBlank()) return false
        val key = options.firstOrNull { key ->
            val spec = properties.get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: return@firstOrNull false
            spec["type"]?.asString == "string" && !spec.has("enum") &&
                (!spec.has("format") || (spec["format"].asString == "date" && value == target.date))
        } ?: return false
        args[key] = value
        return true
    }
    fun assignOptionalFixed(key: String, value: Any) {
        val spec = properties.get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: return
        val type = spec["type"]?.asString
        if (type == "integer" && value is Int) args[key] = value
        else if (type == "string" && value is String) args[key] = value
    }
    when {
        kind == Insight.STRATEGY -> {
            val iso = target.country.trim().uppercase().takeIf { Regex("^[A-Z]{2}$").matches(it) }
                ?: target.station.trim().uppercase().takeIf { it.length == 3 }
                    ?.let { AviationRegistry.findAirport(it)?.country?.trim()?.uppercase() }
                    ?.takeIf { Regex("^[A-Z]{2}$").matches(it) }
                ?: ""
            val assignedCountry = iso.isNotEmpty() && assign(iso, "country", "countryCode", "country_code", "region", "iso2")
            if (!assignedCountry && !assign(target.station, "local", "airportCode", "iata", "airport", "airportIata", "code")) return null
        }
        kind.airport || target.station.isNotEmpty() -> {
            if (!assign(target.station,"local","airportCode","iata","airport","airportIata","code")) return null
            if (kind == Insight.OPERATIONS) assignOptionalFixed("out", "2")
        }
        kind == Insight.PLAN_B -> {
            if (!assign(target.from,"dep","depCode","depAirportCode","origin","from")) return null
            if (!assign(target.to,"arr","arrCode","arrAirportCode","destination","to")) return null
            assign(target.date,"date","flightDate","depDate","flight_date")
        }
        kind == Insight.TRACK && toolName == "getFlightTrackLine" -> {
            val num = normalizeCanonicalFlightNumber(target.number)
            val from = target.from.trim().uppercase().takeIf { Regex("^[A-Z]{3}$").matches(it) }
            val to = target.to.trim().uppercase().takeIf { Regex("^[A-Z]{3}$").matches(it) }
            val date = target.date.trim().takeIf { Regex("^20\\d{2}-\\d{2}-\\d{2}$").matches(it) }
            val flightStr = if (num != null && from != null && to != null && date != null) "${num}_${from}_${to}_${date}_0" else ""
            val assignedLine = flightStr.isNotEmpty() && assign(flightStr, "flightStr", "flight_str")
            if (!assignedLine) {
                if (!assign(target.number,"fnum","flightNo","flightNumber","flightNum","flight_no")) return null
                assign(target.date,"date","flightDate","depDate","flight_date")
                assign(target.from,"dep","depCode","depAirportCode","origin","from")
                assign(target.to,"arr","arrCode","arrAirportCode","destination","to")
            }
        }
        kind == Insight.ROTATION && toolName == "getFlightByAircraftNumber" -> {
            val reg = target.reg.trim().uppercase().takeIf { Regex("^[A-Z0-9-]{3,12}$").matches(it) }.orEmpty()
            if (!assign(reg,"aircraftNumber","registration","reg","tailNumber")) return null
            assign(target.date,"date","flightDate","depDate","flight_date")
        }
        else -> {
            if (!assign(target.number,"fnum","flightNo","flightNumber","flightNum","flight_no")) return null
            assign(target.date,"date","flightDate","depDate","flight_date")
            assign(target.from,"dep","depCode","depAirportCode","origin","from")
            assign(target.to,"arr","arrCode","arrAirportCode","destination","to")
            if (kind == Insight.TRACK && toolName == "getFlightTrackDetail") assignOptionalFixed("isFull", 1)
        }
    }
    return args.takeIf { schema.getAsJsonArray("required")?.all { it.asString in args } != false }
}

private val factNames = mapOf(
    Insight.SERVICE to mapOf(
        "wifi" to "wifi hasWifi has_wifi wifiAvailable wifi_available isWifi wifiFlag wifiStatus wlan hasWlan internet",
        "meal" to "meal hasMeal has_meal mealAvailable meal_available food hasFood catering mealFlag mealStatus dining mealType foodType",
        "comfort" to "comfortScore comfort_score comfortIndex comfort_index",
        "remoteStand" to "arrivalRemoteStandRate arrival_remote_stand_rate remoteStandRate remote_stand_rate",
    ),
    Insight.PUNCTUAL to mapOf(
        "rate" to "onTimeRate on_time_rate punctualityRate punctuality_rate depOnTimeRate dep_on_time_rate ontimeRate historyOnTimeRate arrOnTimeRate onTimePercent normalRate normal_rate onTimeProb",
        "delay" to "averageDelayMinutes avgDelayMinutes avg_delay_minutes avgDelay avg_delay delayMinutes delay_minutes averageDelay depAvgDelay expectedDelay",
        "cancelRisk" to "cancelRisk cancel_risk cancellationRisk cancellation_risk_level",
        "advisoryRisk" to "advisoryRisk advisory_risk delayRisk delay_risk delay_risk_level",
    ),
    Insight.OPERATIONS to mapOf(
        "rate" to "onTimeRate on_time_rate onTimePercent departureOnTimeRate depOnTimeRate dep_on_time_rate normalRate normal_rate punctualityRate punctuality_rate",
        "cancel" to "cancelledFlights canceledFlights cancelCount cancel_count cancelled_flights canceled_flights cancelNum cancel_num",
        "delay" to "averageDelayMinutes avgDelayMinutes avg_delay_minutes avgDelay avg_delay delayMinutes delay_minutes",
    ),
    Insight.BRIEF to mapOf(
        "visibility" to "visibilityMeters visibilityM visibility_m visibility seefar vis",
        "wind" to "windSpeedMps windMps wind_mps windSpeed wind_speed wind",
        "temp" to "temperatureC tempC temp_c temperature temper temp",
    ),
)

internal fun insightFacts(kind: Insight, result: JsonObject): Map<String, Double> {
    val spec = factNames[kind] ?: return emptyMap()
    val facts = mutableMapOf<String,Double>()
    val containerKeys = listOf(
        "item","entity","record","detail","payload",
        "statusInfo","abnormalDelayChart","genericWeather","latestWeather","rows","airportForecast","airportReports",
        "flightService","flightData","pun","risk","etdRange",
        "data","result","results","items","list","profile","statistics","summary","weather","overview",
        "amenities","service","services","cabin","aircraft","analysis","rawResult","departure","arrival",
        "flight","info","metrics","impact","current","realtime","forecast","airport","operations",
    )
    fun visit(node: com.google.gson.JsonElement?, depth: Int = 0) {
        if (node == null || depth > 6) return
        if (node.isJsonArray) {
            node.asJsonArray.take(8).forEach { visit(it, depth + 1) }
            return
        }
        if (!node.isJsonObject) return
        val obj = node.asJsonObject
        for ((field,aliases) in spec) {
            if (field in facts) continue
            val matchedEntry = aliases.split(" ").firstNotNullOfOrNull { k ->
                obj[k]?.takeIf { v -> v.isJsonPrimitive }?.asString?.let { k to it }
                    ?: obj.entrySet().firstOrNull { (ek, ev) -> ek.equals(k, ignoreCase = true) && ev.isJsonPrimitive }?.let { it.key to it.value.asString }
            } ?: continue
            val matchedKey = matchedEntry.first.lowercase()
            val raw = matchedEntry.second.trim()
            if (field == "wifi" || field == "meal") {
                val low = raw.lowercase()
                facts[field] = when {
                    low in setOf("true","1","yes","y","available","free","paid","has","有") ||
                        Regex("\\b(wifi|wi-fi|meal|snack|hot|breakfast|lunch|dinner|refreshment|catering)\\b").containsMatchIn(low) -> 1.0
                    low in setOf("false","0","no","n","none","unavailable","null","无") -> 0.0
                    else -> continue
                }
                continue
            }
            if (field == "temp") {
                val m = Regex("^(-?[0-9]{1,3}(?:\\.[0-9]+)?)\\s*(?:°[Cc]?|℃)?$").matchEntire(raw) ?: continue
                val n = m.groupValues[1].toDoubleOrNull() ?: continue
                if (n in -100.0..70.0) facts[field] = n
                continue
            }
            if (field == "visibility") {
                val m = Regex("^[<>≥≤~\\s]*([0-9]{1,6}(?:\\.[0-9]+)?)\\s*(km|m|\u043a\u043c|\u043c|米|公里)?$", RegexOption.IGNORE_CASE).matchEntire(raw) ?: continue
                val base = m.groupValues[1].toDoubleOrNull() ?: continue
                val unit = m.groupValues[2].lowercase()
                val meters = if (unit in setOf("km", "\u043a\u043c", "公里")) base * 1000.0 else base
                if (meters in 0.0..100_000.0) facts[field] = kotlin.math.round(meters * 10.0) / 10.0
                continue
            }
            if (field == "wind") {
                val keyIsMps = matchedKey in setOf("windspeedmps", "windmps", "wind_mps")
                val m = Regex("([0-9]{1,3}(?:\\.[0-9]+)?)\\s*(m/s|mps|km/h|kph|kt|kts|knots|\u043c/\u0441|\u043a\u043c/\u0447|米/秒)?", RegexOption.IGNORE_CASE).find(raw)
                val pure = Regex("^[0-9]{1,3}(?:\\.[0-9]+)?$").matches(raw)
                if (m == null) continue
                val unit = m.groupValues[2].lowercase()
                if (unit.isEmpty() && !(keyIsMps && pure)) continue
                val base = m.groupValues[1].toDoubleOrNull() ?: continue
                val mps = when (unit) {
                    "km/h", "kph", "\u043a\u043c/\u0447" -> base / 3.6
                    "kt", "kts", "knots" -> base * 0.514444
                    else -> base
                }
                if (mps in 0.0..120.0) facts[field] = kotlin.math.round(mps * 10.0) / 10.0
                continue
            }
            if (field == "cancelRisk" || field == "advisoryRisk") {
                val low = raw.lowercase()
                facts[field] = when {
                    low in setOf("low", "no", "none", "normal", "0", "低", "无", "正常") -> 0.0
                    low in setOf("medium", "mid", "moderate", "1", "中", "中等") -> 1.0
                    low in setOf("high", "severe", "2", "高") -> 2.0
                    else -> continue
                }
                continue
            }
            if (!Regex("-?[0-9]{1,6}([.][0-9]+)?%?").matches(raw) || raw.endsWith("%") && field != "rate" && field != "remoteStand") continue
            val n = raw.removeSuffix("%").toDoubleOrNull() ?: continue
            facts[field] = when(field) {
                "rate", "remoteStand" -> if(n !in 0.0..100.0) continue else if (n <= 1.0 && !raw.endsWith("%")) kotlin.math.round(n * 1000.0) / 10.0 else n
                "comfort" -> if (n in 0.0..100.0) n else continue
                else -> if (n >= 0) n else continue
            }
        }
        for (k in containerKeys) visit(obj[k], depth+1)
    }
    insightStructuredRoots(result).forEach { visit(it) }
    if (facts.isEmpty()) insightTextRoots(result).forEach { visit(it) }
    return facts
}

private fun insightStructuredRoots(result: JsonObject): List<com.google.gson.JsonElement> =
    listOfNotNull(result["structuredContent"]?.takeIf { !it.isJsonNull })

internal fun parseInsightTextJson(text: String): com.google.gson.JsonElement? {
    val trimmed = text.trim()
        .replace(Regex("^```\\w*\\s*|\\s*```$"), "")
        .trim()
    fun tryParse(candidate: String): com.google.gson.JsonElement? {
        val c = candidate.trim()
        if (c.isEmpty()) return null
        return runCatching { JsonParser.parseString(c) }.getOrNull()
            ?.takeIf { it.isJsonObject || it.isJsonArray }
    }
    tryParse(trimmed)?.let { return it }
    Regex("(?:结果数据\\s*[（(]JSON[)）]\\s*[：:]|JSON\\s*[：:])\\s*([\\s\\S]+)", RegexOption.IGNORE_CASE)
        .find(trimmed)?.groupValues?.getOrNull(1)?.let { after ->
            tryParse(after)?.let { return it }
            val endObj = after.lastIndexOf('}')
            val endArr = after.lastIndexOf(']')
            val end = maxOf(endObj, endArr)
            if (end > 0) tryParse(after.substring(0, end + 1))?.let { return it }
        }
    val starts = buildList {
        var idx = trimmed.indexOf('{')
        while (idx >= 0 && size < 8) {
            add(idx to '}')
            idx = trimmed.indexOf('{', idx + 1)
        }
        var aIdx = trimmed.indexOf('[')
        while (aIdx >= 0 && size < 12) {
            add(aIdx to ']')
            aIdx = trimmed.indexOf('[', aIdx + 1)
        }
    }
    for ((start, closer) in starts) {
        tryParse(trimmed.substring(start))?.let { return it }
        val end = trimmed.lastIndexOf(closer)
        if (end > start) tryParse(trimmed.substring(start, end + 1))?.let { return it }
    }
    return null
}

private fun insightTextRoots(result: JsonObject): List<com.google.gson.JsonElement> {
    val roots = mutableListOf<com.google.gson.JsonElement>()
    result.getAsJsonArray("content")?.forEach { block ->
        val text = block.takeIf { it.isJsonObject }?.asJsonObject?.get("text")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEach
        parseInsightTextJson(text)?.let(roots::add)
    }
    return roots
}

internal fun summarizeInsightShape(el: com.google.gson.JsonElement?, depth: Int = 0): String {
    if (el == null || el.isJsonNull) return "null"
    if (el.isJsonPrimitive) {
        val p = el.asJsonPrimitive
        return when {
            p.isBoolean -> "bool"
            p.isNumber -> "num"
            else -> {
                val s = p.asString
                val kind = if (s.all { it.isDigit() || it == '.' || it == '-' || it == '%' }) "numStr" else "str"
                "$kind(${s.length})"
            }
        }
    }
    if (depth >= 4) return if (el.isJsonArray) "arr(${el.asJsonArray.size()})" else "obj(${el.asJsonObject.size()})"
    if (el.isJsonArray) {
        val arr = el.asJsonArray
        if (arr.size() == 0) return "arr(0)"
        return "arr(${arr.size()})[${summarizeInsightShape(arr[0], depth + 1)}]"
    }
    val obj = el.asJsonObject
    val parts = obj.entrySet().take(18).map { (k, v) -> "$k:${summarizeInsightShape(v, depth + 1)}" }
    val more = if (obj.size() > 18) ",+${obj.size() - 18}" else ""
    return "{${parts.joinToString(",")}$more}"
}

private fun extractIsoDate(raw: String?): String? =
    raw?.let { Regex("""\b(20\d{2}-\d{2}-\d{2})\b""").find(it)?.groupValues?.get(1) }

private fun insightNum(obj: JsonObject, vararg keys: String): Double? = keys.firstNotNullOfOrNull { key ->
    obj[key]?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }
}

private fun insightStr(obj: JsonObject, vararg keys: String): String? = keys.firstNotNullOfOrNull { key ->
    obj[key]?.takeIf { it.isJsonPrimitive }?.asString
        ?.replace(Regex("[\\u0000-\\u001F]"), " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}

private fun extractClockHHmm(raw: String?): String? {
    val text = raw?.trim() ?: return null
    val match = Regex("""(?:^|[T\s])([01]\d|2[0-3]):([0-5]\d)(?::\d{2})?""").find(text) ?: return null
    return "${match.groupValues[1]}:${match.groupValues[2]}"
}

private fun epochMillisFromRaw(rawNum: Double?): Long? {
    val v = rawNum?.takeIf { it.isFinite() && it > 946_684_800.0 } ?: return null
    return if (v < 10_000_000_000.0) (v * 1000.0).toLong() else v.toLong()
}

internal fun resolveEpochClock(epochMs: Long?, airportIata: String): String? {
    val ms = epochMs ?: return null
    val resolvedZone = airportIata.takeIf { it.length == 3 }
        ?.let { AviationRegistry.findAirport(it)?.timeZoneId }
        ?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
    val zoneId = resolvedZone ?: java.time.ZoneOffset.UTC
    val zdt = java.time.Instant.ofEpochMilli(ms).atZone(zoneId)
    val hhmm = "%02d:%02d".format(java.util.Locale.ROOT, zdt.hour, zdt.minute)
    return if (resolvedZone == null) "$hhmm UTC" else hhmm
}

private fun formatEpochClock(rawNum: Double?, airportIata: String): Pair<String, String>? {
    val ms = epochMillisFromRaw(rawNum) ?: return null
    val resolvedZone = airportIata.takeIf { it.length == 3 }
        ?.let { AviationRegistry.findAirport(it)?.timeZoneId }
        ?.let { runCatching { java.time.ZoneId.of(it) }.getOrNull() }
    val zoneId = resolvedZone ?: java.time.ZoneOffset.UTC
    val zdt = java.time.Instant.ofEpochMilli(ms).atZone(zoneId)
    val date = "%04d-%02d-%02d".format(java.util.Locale.ROOT, zdt.year, zdt.monthValue, zdt.dayOfMonth)
    val clock = "%02d:%02d".format(java.util.Locale.ROOT, zdt.hour, zdt.minute) + if (resolvedZone == null) " UTC" else ""
    return date to clock
}

private fun normalizeCanonicalFlightNumber(raw: String?): String? {
    val cleaned = raw?.trim()?.uppercase()?.replace(Regex("[^A-Z0-9]"), "") ?: return null
    val match = Regex("^([A-Z]{2}|[A-Z][0-9]|[0-9][A-Z])0*([1-9][0-9]{0,3})$").matchEntire(cleaned) ?: return null
    return match.groupValues[1] + match.groupValues[2]
}

internal fun normalizeInsightStatusKey(raw: String?): String? =
    FlightStatus.normalizeInsightToken(raw)

internal fun insightStatusLabel(statusKey: String?): String = when (statusKey) {
    "scheduled" -> tr("По расписанию", "On schedule")
    "delayed" -> tr("Задержан", "Delayed")
    "cancelled" -> tr("Отменён", "Cancelled")
    "departed" -> tr("В полёте", "In flight")
    "landed" -> tr("Приземлился", "Landed")
    "diverted" -> tr("Уход на запасной", "Diverted")
    "boarding" -> tr("Посадка", "Boarding")
    else -> ""
}

internal fun parseInsightTrack(result: JsonObject): InsightTrack? {
    val rawPoints = mutableListOf<InsightTrackPoint>()
    fun addPoint(lat: Double, lon: Double, altM: Double?, spdKmh: Double?, time: String?) {
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return
        if (kotlin.math.abs(lat) < 0.0001 && kotlin.math.abs(lon) < 0.0001) return
        val safeAlt = altM?.takeIf { it.isFinite() && it in -500.0..20_000.0 }
        val safeSpd = spdKmh?.takeIf { it.isFinite() && it in 0.0..1_500.0 }
        rawPoints += InsightTrackPoint(lat, lon, safeAlt, safeSpd, time?.take(24))
    }
    fun visit(node: com.google.gson.JsonElement?, depth: Int = 0) {
        if (node == null || depth > 6 || rawPoints.size >= 4_000) return
        if (node.isJsonArray) {
            node.asJsonArray.forEach { visit(it, depth + 1) }
            return
        }
        if (!node.isJsonObject) return
        val obj = node.asJsonObject
        if (insightStr(obj, "type")?.equals("LineString", ignoreCase = true) == true) {
            obj.getAsJsonArray("coordinates")?.forEach { coord ->
                if (coord.isJsonArray && coord.asJsonArray.size() >= 2) {
                    val arr = coord.asJsonArray
                    val lon = arr[0].takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()
                    val lat = arr[1].takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()
                    val alt = arr.takeIf { it.size() >= 3 }?.get(2)?.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()
                    if (lat != null && lon != null) addPoint(lat, lon, alt, null, null)
                }
            }
            return
        }
        val coordStr = insightStr(obj, "coordinates", "trackLine", "line")
        if (coordStr != null && coordStr.contains(',')) {
            val pairs = coordStr.split(Regex("[;|\\s]+")).map { it.trim() }.filter { it.contains(',') }
            if (pairs.size >= 2) {
                for (pair in pairs) {
                    val parts = pair.split(',')
                    if (parts.size >= 2) {
                        val a = parts[0].trim().toDoubleOrNull()
                        val b = parts[1].trim().toDoubleOrNull()
                        val alt = parts.getOrNull(2)?.trim()?.toDoubleOrNull()
                        if (a != null && b != null) {
                            // VariFlight track coordinates are typically lon,lat
                            val (lat, lon) = if (kotlin.math.abs(a) > 90.0 && kotlin.math.abs(b) <= 90.0) b to a else b to a
                            addPoint(lat, lon, alt, null, null)
                        }
                    }
                }
                if (rawPoints.isNotEmpty()) return
            }
        }
        val lat = insightNum(obj, "lat", "latitude", "Lat", "Latitude", "fLatitude", "flati", "y")
        val lon = insightNum(obj, "lon", "lng", "longitude", "Lon", "Lng", "Longitude", "fLongitude", "flong", "x")
        if (lat != null && lon != null) {
            val altM = insightNum(obj, "altitudeM", "altM", "altitudeMeters", "height", "heightM", "fHeight", "altitude", "alt", "h")
                ?: insightNum(obj, "altitudeFt", "altFt", "altitudeFeet")?.times(0.3048)
            val spdKmh = insightNum(obj, "speedKmh", "groundSpeedKmh", "speed", "fSpeed", "spd", "gs", "groundSpeed", "v")
                ?: insightNum(obj, "speedKt", "groundSpeedKt", "knots")?.times(1.852)
            val rawTime = insightStr(obj, "time", "timestamp", "updateTime", "fTime", "at", "utcTime")
            val time = extractClockHHmm(rawTime)
                ?: formatEpochClock(insightNum(obj, "timestamp", "time", "updateTime", "updatetime"), "")?.second
                ?: rawTime?.take(16)
            addPoint(lat, lon, altM, spdKmh, time)
            return
        }
        for (k in listOf("item", "entity", "detail", "lines", "flight_flow", "points", "track", "tracks", "trackList", "trackDetail", "path", "positions", "geometry", "features", "data", "result", "results", "items", "list")) {
            visit(obj[k], depth + 1)
        }
    }
    insightStructuredRoots(result).forEach { visit(it) }
    if (rawPoints.isEmpty()) insightTextRoots(result).forEach { visit(it) }
    if (rawPoints.isEmpty()) return null
    val maxAlt = rawPoints.mapNotNull { it.altitudeM }.maxOrNull()?.let { kotlin.math.round(it).toInt() }
    val maxSpd = rawPoints.mapNotNull { it.speedKmh }.maxOrNull()?.let { kotlin.math.round(it).toInt() }
    val lastTime = rawPoints.lastOrNull { !it.time.isNullOrBlank() }?.time
    val sampled = if (rawPoints.size <= 120) {
        rawPoints.toList()
    } else {
        val step = (rawPoints.size - 1).toDouble() / 119.0
        (0 until 120).map { i -> rawPoints[kotlin.math.round(i * step).toInt().coerceIn(0, rawPoints.lastIndex)] }
    }
    return InsightTrack(
        points = sampled,
        totalPoints = rawPoints.size,
        maxAltitudeM = maxAlt,
        maxSpeedKmh = maxSpd,
        lastTime = lastTime,
    )
}

internal fun parseInsightFlights(
    result: JsonObject,
    excludeNumber: String? = null,
    excludeCancelled: Boolean = false,
    expectedFrom: String = "",
    expectedTo: String = "",
    expectedDate: String = "",
    excludeDisruptedOrFlown: Boolean = false,
): List<InsightFlightItem> {
    val excludeNorm = normalizeCanonicalFlightNumber(excludeNumber)
    val expFrom = expectedFrom.trim().uppercase()
    val expTo = expectedTo.trim().uppercase()
    val expDate = expectedDate.trim().take(10)
    val found = mutableListOf<Pair<InsightFlightItem, String?>>()
    fun visit(node: com.google.gson.JsonElement?, depth: Int = 0) {
        if (node == null || depth > 6 || found.size >= 64) return
        if (node.isJsonArray) {
            node.asJsonArray.forEach { visit(it, depth + 1) }
            return
        }
        if (!node.isJsonObject) return
        val obj = node.asJsonObject
        val isRotationEnvelope = obj.has("currentFlight") || obj.has("predecessorFlights") || obj.has("successorFlights")
        val num = if (isRotationEnvelope) null else normalizeCanonicalFlightNumber(insightStr(obj, "FlightNo", "flightNo", "fnum", "flightNumber", "flight_no", "number", "flightNum"))
        if (num != null) {
            val from = insightStr(obj, "FlightDepcode", "departureCode", "depCode", "dep_code", "dep", "origin", "from", "depAirportCode", "depAirport", "dep_airport", "depIata")?.uppercase()?.takeIf { Regex("^[A-Z]{3}$").matches(it) }.orEmpty()
            val to = insightStr(obj, "FlightArrcode", "arrivalCode", "arrCode", "arr_code", "arr", "destination", "to", "arrAirportCode", "arrAirport", "arr_airport", "arrIata")?.uppercase()?.takeIf { Regex("^[A-Z]{3}$").matches(it) }.orEmpty()
            val depRaw = insightStr(obj, "FlightDeptimeReadyDate", "FlightDeptimeDate", "FlightDeptimePlanDate", "departureActualTime", "departureEstimateTime", "departurePlanTime", "depTime", "dep_time", "planDepTime", "plan_dep_time", "depPlanTime", "dep_plan_time", "scheduledDepTime", "scheduled_dep_time", "estDepTime", "actualDepTime", "departureTime", "departure_time", "std", "etd", "atd", "scheduledDeparture")
            val depPlanRaw = insightStr(obj, "FlightDeptimePlanDate", "departurePlanTime", "planDepTime", "plan_dep_time", "depPlanTime", "dep_plan_time", "depDate", "dep_date", "flightDate", "flight_date", "date", "scheduledDeparture") ?: depRaw
            val depRawNum = insightNum(obj, "departureActualTimestamp", "departureEstimateTimestamp", "departurePlanTimestamp")
            val arrRawNum = insightNum(obj, "arrivalActualTimestamp", "arrivalEstimateTimestamp", "arrivalPlanTimestamp")
            val depEpoch = formatEpochClock(depRawNum, from)
            val depPlanEpoch = formatEpochClock(insightNum(obj, "departurePlanTimestamp"), from) ?: depEpoch
            val arrEpoch = formatEpochClock(arrRawNum, to)
            val depTimeDirect = extractClockHHmm(depRaw)
            val arrTimeDirect = extractClockHHmm(insightStr(obj, "FlightArrtimeReadyDate", "FlightArrtimeDate", "FlightArrtimePlanDate", "arrivalActualTime", "arrivalEstimateTime", "arrivalPlanTime", "arrTime", "arr_time", "planArrTime", "plan_arr_time", "arrPlanTime", "arr_plan_time", "scheduledArrTime", "scheduled_arr_time", "estArrTime", "actualArrTime", "arrivalTime", "arrival_time", "sta", "eta", "ata", "scheduledArrival"))
            val depTime = depTimeDirect ?: depEpoch?.second
            val depDate = extractIsoDate(depPlanRaw) ?: depPlanEpoch?.first
            val arrTime = arrTimeDirect ?: arrEpoch?.second
            val statusKey = normalizeInsightStatusKey(insightStr(obj, "FlightState", "flightState", "flight_state", "flightStatus", "flight_status", "statusName", "status_name", "status", "state"))
            val airline = insightStr(obj, "FlightCompany", "airline", "carrier", "airlineName", "airline_name", "airlinesName")?.take(40)
            val reg = insightStr(obj, "AircraftNumber", "aircraftNumber", "aircraft_number", "Registration", "registration", "reg", "tailNumber", "tail_number", "acReg")
                ?.uppercase()?.takeIf { Regex("^[A-Z0-9-]{3,12}$").matches(it) }
            found += InsightFlightItem(
                number = num,
                airline = airline,
                from = from,
                to = to,
                depTime = depTime,
                arrTime = arrTime,
                statusKey = statusKey,
                registration = reg,
                depEpochMs = if (depTimeDirect == null) epochMillisFromRaw(depRawNum) else null,
                arrEpochMs = if (arrTimeDirect == null) epochMillisFromRaw(arrRawNum) else null,
            ) to depDate
        }
        for (k in listOf("predecessorFlights", "currentFlight", "successorFlights", "aircraftFlights", "item", "entity", "detail", "flights", "flight_list", "flightList", "candidates", "rotation", "rotations", "rotation_chain", "rotationChain", "preceding_flights", "precedingFlights", "preFlights", "nextFlights", "chain", "before", "after", "inbound", "outbound", "flightInfo", "legs", "segments", "previous", "next", "data", "result", "results", "items", "list")) {
            visit(obj[k], depth + 1)
        }
    }
    insightStructuredRoots(result).forEach { visit(it) }
    if (found.isEmpty()) insightTextRoots(result).forEach { visit(it) }
    val seen = linkedSetOf<String>()
    val inactivePlanB = setOf("cancelled", "diverted", "departed", "landed")
    return found
        .asSequence()
        .filter { (item, _) -> excludeNorm == null || !item.number.equals(excludeNorm, ignoreCase = true) }
        .filter { (item, _) -> expFrom.isEmpty() || item.from.isEmpty() || item.from == expFrom }
        .filter { (item, _) -> expTo.isEmpty() || item.to.isEmpty() || item.to == expTo }
        .filter { (_, depDate) -> expDate.isEmpty() || depDate.isNullOrEmpty() || depDate == expDate }
        .filter { (item, _) -> !excludeCancelled || item.statusKey != "cancelled" }
        .filter { (item, _) -> !excludeDisruptedOrFlown || item.statusKey !in inactivePlanB }
        .map { it.first }
        .sortedBy { it.depTime ?: "99:99" }
        .filter { item -> seen.add("${item.number}|${item.from}|${item.to}|${item.depTime.orEmpty()}") }
        .take(8)
        .toList()
}

internal fun sanitizeHttpsGuideUrl(raw: String?): String? {
    val trimmed = raw?.trim() ?: return null
    if (trimmed.length !in 12..240) return null
    if (trimmed.any { it.code < 0x20 || it.isWhitespace() }) return null
    val parsed = trimmed.toHttpUrlOrNull() ?: return null
    if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() || '.' !in parsed.host) return null
    return parsed.toString()
}

internal fun parseInsightStrategy(result: JsonObject): InsightStrategy? {
    val lines = linkedSetOf<String>()
    var guideUrl: String? = null
    fun addLine(raw: String?) {
        val cleaned = raw
            ?.replace(Regex("<(script|style|noscript)\\b[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE), " ")
            ?.replace(Regex("<[^>]*>"), " ")
            ?.replace(Regex("[\\u0000-\\u001F]"), "\n")
            ?: return
        for (part in cleaned.split('\n')) {
            val line = part
                .replace(Regex("^[#*\\-•\\s]+"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (line.length < 4 || line.startsWith("{") || line.startsWith("[") || line.startsWith("http://") || line.startsWith("https://")) continue
            if (line.contains("结果数据") || line.contains("\"kind\":") || Regex(":\\s*no data\\s*$", RegexOption.IGNORE_CASE).containsMatchIn(line)) continue
            lines.add(line.take(180))
            if (lines.size >= 6) return
        }
    }
    fun visit(node: com.google.gson.JsonElement?, depth: Int = 0) {
        if (node == null || node.isJsonNull || depth > 5) return
        if (node.isJsonArray) {
            node.asJsonArray.forEach { visit(it, depth + 1) }
            return
        }
        if (node.isJsonPrimitive && node.asJsonPrimitive.isString) {
            val s = node.asString
            if (guideUrl == null) guideUrl = sanitizeHttpsGuideUrl(s)
            addLine(s)
            return
        }
        if (!node.isJsonObject) return
        val obj = node.asJsonObject
        if (guideUrl == null) {
            guideUrl = listOf("url", "guideUrl", "mapUrl", "arrivalMapUrl", "link", "h5Url", "webUrl", "strategyUrl", "applyUrl", "entryCardUrl")
                .firstNotNullOfOrNull { k -> sanitizeHttpsGuideUrl(insightStr(obj, k)) }
        }
        for (k in listOf("item", "entity", "detail", "summary", "strategy", "arrivalGuide", "transferTip", "transfer", "transport", "terminalInfo", "checkInGuide", "baggageGuide", "tips", "notice", "content", "description", "text", "highlights", "items", "sections", "data", "result", "results", "list")) {
            visit(obj[k], depth + 1)
        }
    }
    val structuredRoots = insightStructuredRoots(result)
    structuredRoots.forEach { visit(it) }
    val textRoots = if (lines.isEmpty() && guideUrl == null) insightTextRoots(result) else emptyList()
    textRoots.forEach { visit(it) }
    val explicitEmptyJson = (structuredRoots + textRoots).any { root ->
        root.isJsonObject && (
            (root.asJsonObject.has("item") && root.asJsonObject["item"].isJsonNull) ||
                (root.asJsonObject.has("items") && root.asJsonObject["items"].isJsonArray && root.asJsonObject["items"].asJsonArray.size() == 0)
            )
    }
    if (lines.isEmpty() && guideUrl == null && !explicitEmptyJson) {
        result.getAsJsonArray("content")?.forEach { block ->
            val text = block.takeIf { it.isJsonObject }?.asJsonObject?.get("text")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEach
            if (guideUrl == null) {
                Regex("https://[^\\s)\"<>]{8,220}").find(text)?.value?.let { guideUrl = sanitizeHttpsGuideUrl(it) }
            }
            addLine(text)
        }
    }
    if (lines.isEmpty() && guideUrl == null) return null
    return InsightStrategy(highlights = lines.take(6), guideUrl = guideUrl)
}

internal fun insightPayload(
    kind: Insight,
    result: JsonObject,
    target: InsightTarget = InsightTarget(),
): InsightPayload = when (kind) {
    Insight.SERVICE, Insight.PUNCTUAL, Insight.OPERATIONS, Insight.BRIEF ->
        InsightPayload(facts = insightFacts(kind, result))
    Insight.TRACK -> {
        val track = parseInsightTrack(result)
        val facts = buildMap {
            if (track != null) {
                put("points", track.totalPoints.toDouble())
                track.maxAltitudeM?.let { put("maxAlt", it.toDouble()) }
                track.maxSpeedKmh?.let { put("maxSpeed", it.toDouble()) }
            }
        }
        InsightPayload(facts = facts, track = track)
    }
    Insight.PLAN_B -> InsightPayload(
        flights = parseInsightFlights(
            result = result,
            excludeNumber = target.number,
            excludeCancelled = true,
            expectedFrom = target.from,
            expectedTo = target.to,
            expectedDate = target.date,
            excludeDisruptedOrFlown = true,
        ),
    )
    Insight.ROTATION -> InsightPayload(flights = parseInsightFlights(result, excludeNumber = null, excludeCancelled = false))
    Insight.STRATEGY -> InsightPayload(strategy = parseInsightStrategy(result))
}

internal fun formatPlanBClientMessage(
    target: InsightTarget,
    items: List<InsightFlightItem>,
): String = buildString {
    val headerParts = buildList {
        add(tr("План Б", "Plan B"))
        if (target.from.isNotBlank() && target.to.isNotBlank()) add("${target.from} → ${target.to}")
        if (target.date.isNotBlank()) add(target.date)
    }
    append(headerParts.joinToString(" · "))
    if (items.isNotEmpty()) {
        append('\n')
        append(tr("Альтернативные рейсы по маршруту:", "Alternative flights on this route:"))
        for (item in items) {
            append("\n• ")
            val rowParts = buildList {
                add(item.number)
                val times = listOfNotNull(item.depTime, item.arrTime).joinToString(" → ")
                if (times.isNotEmpty()) add(times)
                val status = insightStatusLabel(item.statusKey)
                if (status.isNotEmpty()) add(status)
            }
            append(rowParts.joinToString(" · "))
        }
    }
}

internal enum class McpCatalogGroup(val tools: List<String>) {
    STATUS(listOf("getFlightStatus", "getFlightList")),
    SERVICE(listOf("getFlightServiceProfile", "flightAnalyze")),
    ROTATION(listOf("getAircraftRotation", "getFlightByAircraftNumber", "getFlightByPaintName")),
    AIRPORTS(listOf("getAirportFlightBoard", "getAirportOperationOverview", "getAirportWeatherBriefing", "getAirportStrategy", "getAirportUrl", "getAirportInfoByCode", "getAirlineInfoByCode")),
    TRACKS(listOf("getFlightTrackLine", "getFlightTrackDetail", "getRouteOperationSummary", "getRouteMapData")),
    RECOVERY(listOf("getFlightTicketPrice", "flight_price_calendar", "getRoutePriceData", "getAirportLowPriceRoutes", "internationalNearbySuggest", "domesticPriceForecast", "intermodalTransferSearch", "domesticDirectTrainSearch", "trainDetail", "flight_product_detail"));

    fun title(): String = when (this) {
        STATUS -> tr("Статус и поиск рейсов", "Flight status & search")
        SERVICE -> tr("Сервис и пунктуальность", "Service & punctuality")
        ROTATION -> tr("Ротация борта и спецливреи", "Aircraft rotation & special liveries")
        AIRPORTS -> tr("Табло, сводки и памятки аэропортов", "Airport boards, ops & guides")
        TRACKS -> tr("Траектория и маршруты", "Flight tracks & routes")
        RECOVERY -> tr("План Б: замены, цены и поезда", "Plan B: alternatives, fares & trains")
    }
}

internal val MCP_SAFE_ALLOWLIST: Set<String> = McpCatalogGroup.entries.flatMapTo(linkedSetOf()) { it.tools }

internal data class McpCatalogReport(val totalTools: Int, val availableTools: Set<String>) {
    val supportedCount: Int get() = availableTools.size
    val supportedTotal: Int get() = MCP_SAFE_ALLOWLIST.size
}

internal fun classifyMcpCatalog(toolNames: Collection<String>): McpCatalogReport =
    McpCatalogReport(
        totalTools = toolNames.size,
        availableTools = toolNames.filterTo(linkedSetOf()) { it in MCP_SAFE_ALLOWLIST },
    )

internal fun formatMcpCatalogReport(report: McpCatalogReport): String = buildString {
    append(
        tr(
            "Доступно %1\$s из %2\$s инструментов SkyObs (всего в MCP: %3\$s)",
            "%1\$s of %2\$s SkyObs tools available (%3\$s total in MCP)",
        ).format(java.util.Locale.ROOT, report.supportedCount, report.supportedTotal, report.totalTools),
    )
    for (group in McpCatalogGroup.entries) {
        val count = group.tools.count { it in report.availableTools }
        append('\n')
        append(if (count > 0) "✓ " else "– ")
        append(group.title())
        append(" (")
        append(count)
        append('/')
        append(group.tools.size)
        append(')')
    }
}

internal class InsightCache(private val now: () -> Long = System::currentTimeMillis) {
    private val lock = Mutex()
    private var owner = ""
    private var blocked = 0L
    private var schemas = emptyMap<String,JsonObject>()
    private var catalogReport: McpCatalogReport? = null
    private var expires = 0L
    private val entries = java.util.concurrent.ConcurrentHashMap<Pair<Insight,InsightTarget>,Pair<Long,InsightPayload>>()

    private fun cacheKey(kind: Insight, target: InsightTarget): Pair<Insight, InsightTarget> = when (kind) {
        Insight.STRATEGY -> kind to InsightTarget(
            station = target.station.trim().uppercase(),
            country = target.country.trim().uppercase(),
        )
        Insight.OPERATIONS, Insight.BRIEF -> kind to InsightTarget(station = target.station.trim().uppercase())
        Insight.PLAN_B -> kind to InsightTarget(date = target.date.trim(), from = target.from.trim().uppercase(), to = target.to.trim().uppercase())
        Insight.ROTATION -> kind to InsightTarget(number = target.number.trim().uppercase(), date = target.date.trim(), reg = target.reg.trim().uppercase())
        Insight.SERVICE, Insight.PUNCTUAL, Insight.TRACK -> kind to InsightTarget(
            number = target.number.trim().uppercase(),
            date = target.date.trim(),
            from = target.from.trim().uppercase(),
            to = target.to.trim().uppercase(),
        )
    }

    /** Zero-cost read-only lookup for cached Pro insights (never performs network calls). */
    fun peek(kind: Insight, target: InsightTarget, account: String? = null): Map<String, Double>? {
        if (account != null && account != owner) return null
        val hit = entries[cacheKey(kind, target)] ?: return null
        return if (hit.first > now()) hit.second.facts else null
    }

    fun peekPayload(kind: Insight, target: InsightTarget, account: String? = null): InsightPayload? {
        if (account != null && account != owner) return null
        val hit = entries[cacheKey(kind, target)] ?: return null
        return if (hit.first > now()) hit.second else null
    }

    fun clear() {
        owner = ""
        entries.clear()
        schemas = emptyMap()
        catalogReport = null
        expires = 0
        blocked = 0
    }

    private fun resetIfOwnerChanged(account: String) {
        if (account != owner) {
            owner=account
            entries.clear()
            schemas=emptyMap()
            catalogReport=null
            expires=0
            blocked=0
        }
    }

    private suspend fun ensureCatalog(
        instant: Long,
        send: suspend (String, Map<String, Any>) -> JsonObject?,
    ): Boolean {
        if (instant < expires && catalogReport != null) return true
        val result = send("tools/list", emptyMap()) ?: return false
        val rawNames = mutableListOf<String>()
        val knownTools = Insight.entries.flatMapTo(hashSetOf()) { it.tools }
        schemas = result.getAsJsonArray("tools")?.mapNotNull {
            val obj = it.takeIf { e -> e.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val tool = obj["name"]?.takeIf { e -> e.isJsonPrimitive }?.asString ?: return@mapNotNull null
            rawNames += tool
            if (tool !in knownTools) return@mapNotNull null
            tool to (obj.get("inputSchema")?.takeIf { e -> e.isJsonObject }?.asJsonObject ?: return@mapNotNull null)
        }?.toMap().orEmpty()
        catalogReport = classifyMcpCatalog(rawNames)
        expires = now() + 86_400_000L
        return true
    }

    suspend fun catalog(
        account: String,
        request: suspend (String, Map<String, Any>) -> VariFlightDirectResult<JsonObject>,
    ): McpCatalogReport? = lock.withLock {
        resetIfOwnerChanged(account)
        val instant = now()
        if (instant < expires && catalogReport != null) return@withLock catalogReport
        if (instant < blocked) return@withLock null
        suspend fun send(method: String, params: Map<String, Any>): JsonObject? {
            val reply = request(method, params)
            if (reply.value == null) blocked = now() + when (reply.statusCode) {
                401, 403 -> 86_400_000L
                429 -> 1_800_000L
                else -> 60_000L
            }
            return reply.value
        }
        if (!ensureCatalog(instant, ::send)) return@withLock null
        catalogReport
    }

    suspend fun loadPayload(
        account: String,
        kind: Insight,
        target: InsightTarget,
        request: suspend (String, Map<String, Any>) -> VariFlightDirectResult<JsonObject>,
    ): InsightPayload? = loadPayload(account, kind, target, onDiag = null, request = request)

    suspend fun loadPayload(
        account: String,
        kind: Insight,
        target: InsightTarget,
        onDiag: ((String) -> Unit)? = null,
        request: suspend (String, Map<String, Any>) -> VariFlightDirectResult<JsonObject>,
    ): InsightPayload? = lock.withLock {
        resetIfOwnerChanged(account)
        val id = cacheKey(kind, target)
        val instant = now()
        entries.entries.removeAll { it.value.first <= instant }
        entries[id]?.let { return@withLock it.second }
        if (instant < blocked) return@withLock null
        suspend fun send(method: String, params: Map<String, Any>): JsonObject? {
            val reply = request(method, params)
            if (reply.value == null) blocked = now() + when (reply.statusCode) {
                401, 403 -> 86_400_000L
                429 -> 1_800_000L
                else -> 60_000L
            }
            return reply.value
        }
        if (!ensureCatalog(instant, ::send)) return@withLock null
        val candidates = kind.tools.mapNotNull { toolName ->
            val schema = schemas[toolName]
            val args = schema?.let { insightArgs(it, target, kind, toolName) }
            if (args == null) {
                val props = schema?.getAsJsonObject("properties")?.keySet()?.joinToString(",").orEmpty()
                val req = schema?.getAsJsonArray("required")?.joinToString(",") { it.asString }.orEmpty()
                onDiag?.invoke("VariFlight MCP insight=$kind skip=$toolName schemaProps=[$props] req=[$req]")
                null
            } else {
                toolName to args
            }
        }
        if (candidates.isEmpty()) return@withLock null
        var lastPayload: InsightPayload? = null
        for ((toolName, args) in candidates) {
            val result = send("tools/call", mapOf("name" to toolName, "arguments" to args)) ?: continue
            val payload = insightPayload(kind, result, target)
            val rootShape = insightStructuredRoots(result).firstOrNull()?.let { "sc:" + summarizeInsightShape(it) }
                ?: insightTextRoots(result).firstOrNull()?.let { "txt:" + summarizeInsightShape(it) }
                ?: ("raw:" + summarizeInsightShape(result))
            onDiag?.invoke("VariFlight MCP insight=$kind tool=$toolName argKeys=${args.keys} empty=${payload.isEmpty} shape=$rootShape")
            lastPayload = payload
            if (!payload.isEmpty) break
        }
        val finalPayload = lastPayload ?: return@withLock null
        entries[id] = (now() + kind.ttlMs) to finalPayload
        finalPayload
    }

    suspend fun load(
        account: String,
        kind: Insight,
        target: InsightTarget,
        request: suspend (String, Map<String, Any>) -> VariFlightDirectResult<JsonObject>,
    ): Map<String, Double>? = loadPayload(account, kind, target, onDiag = null, request = request)?.facts
}
