package com.skyguard.flight

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
)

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
): Map<String, String>? {
    val properties = schema.get("properties")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
    if (schema["type"]?.asString != "object" || listOf("anyOf","oneOf","allOf").any(schema::has)) return null
    val args = mutableMapOf<String,String>()
    fun assign(value: String, vararg options: String): Boolean {
        if (value.isBlank()) return false
        val key = options.firstOrNull { key ->
            val spec = properties.get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: return@firstOrNull false
            spec["type"]?.asString == "string" && !spec.has("enum") && !spec.has("pattern") &&
                (!spec.has("format") || (spec["format"].asString == "date" && value == target.date))
        } ?: return false
        args[key] = value
        return true
    }
    when {
        kind.airport || target.station.isNotEmpty() -> {
            if (!assign(target.station,"local","airportCode","iata","airport","airportIata","code")) return null
        }
        kind == Insight.PLAN_B -> {
            if (!assign(target.from,"dep","depCode","depAirportCode","origin","from")) return null
            if (!assign(target.to,"arr","arrCode","arrAirportCode","destination","to")) return null
            assign(target.date,"date","flightDate","depDate","flight_date")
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
        }
    }
    return args.takeIf { schema.getAsJsonArray("required")?.all { it.asString in args } != false }
}

private val factNames = mapOf(
    Insight.SERVICE to mapOf("wifi" to "wifi hasWifi wifiAvailable", "meal" to "meal hasMeal mealAvailable"),
    Insight.PUNCTUAL to mapOf("rate" to "onTimeRate punctualityRate depOnTimeRate", "delay" to "averageDelayMinutes avgDelayMinutes"),
    Insight.OPERATIONS to mapOf("rate" to "onTimeRate departureOnTimeRate", "cancel" to "cancelledFlights canceledFlights cancelCount", "delay" to "averageDelayMinutes avgDelayMinutes"),
    Insight.BRIEF to mapOf("visibility" to "visibilityMeters visibilityM", "wind" to "windSpeedMps windMps", "temp" to "temperatureC tempC")
)

internal fun insightFacts(kind: Insight, result: JsonObject): Map<String, Double> {
    val spec = factNames[kind] ?: return emptyMap()
    val facts = mutableMapOf<String,Double>()
    fun visit(node: com.google.gson.JsonElement?, depth: Int = 0) {
        if (node == null || depth > 5) return
        if (node.isJsonArray) return visit(node.asJsonArray.singleOrNull(),depth+1)
        if (!node.isJsonObject) return
        val obj = node.asJsonObject
        for ((field,aliases) in spec) {
            if (field in facts) continue
            val raw = aliases.split(" ").firstNotNullOfOrNull { obj[it]?.takeIf { v -> v.isJsonPrimitive }?.asString }?.trim() ?: continue
            if (field == "wifi" || field == "meal") {
                facts[field] = when(raw.lowercase()) {
                    "true","1","yes" -> 1.0
                    "false","0","no" -> 0.0
                    else -> continue
                }
                continue
            }
            if (!Regex("-?[0-9]{1,6}([.][0-9]+)?%?").matches(raw) || raw.endsWith("%") && field != "rate") continue
            val n = raw.removeSuffix("%").toDoubleOrNull() ?: continue
            facts[field] = when(field) {
                "rate" -> if(n !in 0.0..100.0) continue else if (n <= 1 && !raw.endsWith("%")) n*100 else n
                "temp" -> if (n in -100.0..70.0) n else continue
                else -> if (n >= 0) n else continue
            }
        }
        for (k in listOf("data","result","results","items","list","profile","statistics","summary","weather","overview")) visit(obj[k], depth+1)
    }
    visit(result["structuredContent"])
    if(facts.isEmpty()) result.getAsJsonArray("content")?.forEach { block ->
        val text = block.takeIf { it.isJsonObject }?.asJsonObject?.get("text")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEach
        visit(runCatching { JsonParser.parseString(text.trim().removePrefix("```json").removeSuffix("```").trim()) }.getOrNull())
    }
    return facts
}

private fun insightRoots(result: JsonObject): List<com.google.gson.JsonElement> {
    val roots = mutableListOf<com.google.gson.JsonElement>()
    result["structuredContent"]?.takeIf { !it.isJsonNull }?.let(roots::add)
    result.getAsJsonArray("content")?.forEach { block ->
        val text = block.takeIf { it.isJsonObject }?.asJsonObject?.get("text")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEach
        val cleaned = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        runCatching { JsonParser.parseString(cleaned) }.getOrNull()?.takeIf { !it.isJsonNull }?.let(roots::add)
    }
    return roots
}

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

private fun normalizeCanonicalFlightNumber(raw: String?): String? {
    val cleaned = raw?.trim()?.uppercase()?.replace(Regex("[^A-Z0-9]"), "") ?: return null
    val match = Regex("^([A-Z]{2}|[A-Z][0-9]|[0-9][A-Z])0*([1-9][0-9]{0,3})$").matchEntire(cleaned) ?: return null
    return match.groupValues[1] + match.groupValues[2]
}

internal fun normalizeInsightStatusKey(raw: String?): String? {
    val s = raw?.trim()?.lowercase() ?: return null
    if (s.isEmpty()) return null
    return when {
        "cancel" in s || "取消" in s -> "cancelled"
        "divert" in s || "备降" in s || "返航" in s -> "diverted"
        "delay" in s || "延误" in s -> "delayed"
        "board" in s || "登机" in s -> "boarding"
        "arr" in s || "land" in s || "到达" in s || "降落" in s -> "landed"
        "dep" in s || "air" in s || "flight" in s || "route" in s || "起飞" in s || "飞行" in s -> "departed"
        "sched" in s || "plan" in s || "计划" in s || "on time" in s -> "scheduled"
        else -> null
    }
}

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
        val lat = insightNum(obj, "lat", "latitude", "Lat", "Latitude")
        val lon = insightNum(obj, "lon", "lng", "longitude", "Lon", "Lng", "Longitude")
        if (lat != null && lon != null) {
            val altM = insightNum(obj, "altitudeM", "altM", "altitudeMeters", "height", "altitude", "alt")
                ?: insightNum(obj, "altitudeFt", "altFt", "altitudeFeet")?.times(0.3048)
            val spdKmh = insightNum(obj, "speedKmh", "groundSpeedKmh", "speed", "gs", "groundSpeed")
                ?: insightNum(obj, "speedKt", "groundSpeedKt", "knots")?.times(1.852)
            val time = extractClockHHmm(insightStr(obj, "time", "timestamp", "updateTime", "at", "utcTime"))
                ?: insightStr(obj, "time", "updateTime")?.take(16)
            addPoint(lat, lon, altM, spdKmh, time)
            return
        }
        for (k in listOf("points", "track", "tracks", "trackList", "trackDetail", "path", "positions", "geometry", "features", "data", "result", "results", "items", "list")) {
            visit(obj[k], depth + 1)
        }
    }
    insightRoots(result).forEach { visit(it) }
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
): List<InsightFlightItem> {
    val excludeNorm = normalizeCanonicalFlightNumber(excludeNumber)
    val found = mutableListOf<InsightFlightItem>()
    fun visit(node: com.google.gson.JsonElement?, depth: Int = 0) {
        if (node == null || depth > 6 || found.size >= 64) return
        if (node.isJsonArray) {
            node.asJsonArray.forEach { visit(it, depth + 1) }
            return
        }
        if (!node.isJsonObject) return
        val obj = node.asJsonObject
        val num = normalizeCanonicalFlightNumber(insightStr(obj, "FlightNo", "flightNo", "fnum", "flightNumber", "flight_no", "number"))
        if (num != null) {
            val from = insightStr(obj, "FlightDepcode", "depCode", "dep", "origin", "from", "depAirportCode")?.uppercase()?.takeIf { Regex("^[A-Z]{3}$").matches(it) }.orEmpty()
            val to = insightStr(obj, "FlightArrcode", "arrCode", "arr", "destination", "to", "arrAirportCode")?.uppercase()?.takeIf { Regex("^[A-Z]{3}$").matches(it) }.orEmpty()
            val depTime = extractClockHHmm(insightStr(obj, "FlightDeptimeReadyDate", "FlightDeptimeDate", "FlightDeptimePlanDate", "depTime", "departureTime", "std", "scheduledDeparture"))
            val arrTime = extractClockHHmm(insightStr(obj, "FlightArrtimeReadyDate", "FlightArrtimeDate", "FlightArrtimePlanDate", "arrTime", "arrivalTime", "sta", "scheduledArrival"))
            val statusKey = normalizeInsightStatusKey(insightStr(obj, "FlightState", "flightState", "status", "state"))
            val airline = insightStr(obj, "FlightCompany", "airline", "carrier", "airlineName")?.take(40)
            val reg = insightStr(obj, "AircraftNumber", "aircraftNumber", "Registration", "registration", "reg", "tailNumber")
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
            )
        }
        for (k in listOf("flights", "rotation", "rotations", "legs", "segments", "previous", "next", "data", "result", "results", "items", "list")) {
            visit(obj[k], depth + 1)
        }
    }
    insightRoots(result).forEach { visit(it) }
    val seen = linkedSetOf<String>()
    return found
        .asSequence()
        .filter { item -> excludeNorm == null || !item.number.equals(excludeNorm, ignoreCase = true) }
        .filter { item -> !excludeCancelled || item.statusKey != "cancelled" }
        .sortedBy { it.depTime ?: "99:99" }
        .filter { item -> seen.add("${item.number}|${item.from}|${item.to}|${item.depTime.orEmpty()}") }
        .take(8)
        .toList()
}

internal fun sanitizeHttpsGuideUrl(raw: String?): String? {
    val trimmed = raw?.trim() ?: return null
    if (trimmed.length !in 12..240) return null
    if (!trimmed.startsWith("https://", ignoreCase = true)) return null
    if (trimmed.any { it.code < 0x20 || it.isWhitespace() }) return null
    val hostPart = trimmed.substring(8).substringBefore('/').substringBefore('?').substringBefore('#')
    if (hostPart.isEmpty() || '@' in hostPart || '.' !in hostPart) return null
    return trimmed
}

internal fun parseInsightStrategy(result: JsonObject): InsightStrategy? {
    val lines = linkedSetOf<String>()
    var guideUrl: String? = null
    fun addLine(raw: String?) {
        val cleaned = raw
            ?.replace(Regex("<[^>]*>"), " ")
            ?.replace(Regex("[\\u0000-\\u001F]"), "\n")
            ?: return
        for (part in cleaned.split('\n')) {
            val line = part
                .replace(Regex("^[#*\\-•\\s]+"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (line.length < 4 || line.startsWith("{") || line.startsWith("[") || line.startsWith("http://") || line.startsWith("https://")) continue
            lines.add(line.take(180))
            if (lines.size >= 6) return
        }
    }
    fun visit(node: com.google.gson.JsonElement?, depth: Int = 0) {
        if (node == null || depth > 5) return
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
            guideUrl = listOf("url", "guideUrl", "mapUrl", "arrivalMapUrl", "link", "h5Url", "webUrl", "strategyUrl")
                .firstNotNullOfOrNull { k -> sanitizeHttpsGuideUrl(insightStr(obj, k)) }
        }
        for (k in listOf("summary", "strategy", "arrivalGuide", "transferTip", "transfer", "transport", "terminalInfo", "checkInGuide", "baggageGuide", "tips", "notice", "content", "description", "text", "highlights", "items", "sections", "data", "result", "results", "list")) {
            visit(obj[k], depth + 1)
        }
    }
    val roots = insightRoots(result)
    roots.forEach { visit(it) }
    if (lines.isEmpty() && guideUrl == null) {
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
    Insight.PLAN_B -> InsightPayload(flights = parseInsightFlights(result, excludeNumber = target.number, excludeCancelled = true))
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

    /** Zero-cost read-only lookup for cached Pro insights (never performs network calls). */
    fun peek(kind: Insight, target: InsightTarget): Map<String, Double>? {
        val hit = entries[kind to target] ?: return null
        return if (hit.first > now()) hit.second.facts else null
    }

    fun peekPayload(kind: Insight, target: InsightTarget): InsightPayload? {
        val hit = entries[kind to target] ?: return null
        return if (hit.first > now()) hit.second else null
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
    ): InsightPayload? = lock.withLock {
        resetIfOwnerChanged(account)
        val id = kind to target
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
        val chosen = kind.tools.firstNotNullOfOrNull { toolName ->
            val args = schemas[toolName]?.let { insightArgs(it, target, kind, toolName) } ?: return@firstNotNullOfOrNull null
            toolName to args
        } ?: return@withLock null
        val result = send("tools/call", mapOf("name" to chosen.first, "arguments" to chosen.second)) ?: return@withLock null
        val payload = insightPayload(kind, result, target)
        entries[id] = (now() + kind.ttlMs) to payload
        payload
    }

    suspend fun load(
        account: String,
        kind: Insight,
        target: InsightTarget,
        request: suspend (String, Map<String, Any>) -> VariFlightDirectResult<JsonObject>,
    ): Map<String, Double>? = loadPayload(account, kind, target, request)?.facts
}
