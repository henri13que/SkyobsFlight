package com.skyguard.flight

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class Insight(val tool: String, val airport: Boolean = false) {
    SERVICE("getFlightServiceProfile"), PUNCTUAL("flightAnalyze"),
    OPERATIONS("getAirportOperationOverview", true), BRIEF("getAirportWeatherBriefing", true)
}

internal data class InsightTarget(
    val number: String = "", val date: String = "", val from: String = "", val to: String = "", val station: String = "",
)

internal fun insightArgs(schema: JsonObject, target: InsightTarget): Map<String, String>? {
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
    if (target.station.isNotEmpty()) {
        if (!assign(target.station,"local","airportCode","iata","airport","airportIata","code")) return null
    } else {
        if (!assign(target.number,"fnum","flightNo","flightNumber","flightNum","flight_no")) return null
        assign(target.date,"date","flightDate","depDate","flight_date")
        assign(target.from,"dep","depCode","depAirportCode","origin")
        assign(target.to,"arr","arrCode","arrAirportCode","destination")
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
    val facts = mutableMapOf<String,Double>()
    fun visit(node: com.google.gson.JsonElement?, depth: Int = 0) {
        if (node == null || depth > 5) return
        if (node.isJsonArray) return visit(node.asJsonArray.singleOrNull(),depth+1)
        if (!node.isJsonObject) return
        val obj = node.asJsonObject
        for ((field,aliases) in factNames.getValue(kind)) {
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
    private val entries = java.util.concurrent.ConcurrentHashMap<Pair<Insight,InsightTarget>,Pair<Long,Map<String,Double>>>()

    /** Zero-cost read-only lookup for cached Pro insights (never performs network calls). */
    fun peek(kind: Insight, target: InsightTarget): Map<String, Double>? {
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
        schemas = result.getAsJsonArray("tools")?.mapNotNull {
            val obj = it.takeIf { e -> e.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val tool = obj["name"]?.takeIf { e -> e.isJsonPrimitive }?.asString ?: return@mapNotNull null
            rawNames += tool
            if (Insight.entries.none { i -> i.tool == tool }) return@mapNotNull null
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

    suspend fun load(account: String, kind: Insight, target: InsightTarget,
                     request: suspend (String,Map<String,Any>) -> VariFlightDirectResult<JsonObject>): Map<String,Double>? = lock.withLock {
        resetIfOwnerChanged(account)
        val id=kind to target
        val instant=now()
        entries.entries.removeAll { it.value.first <= instant }
        entries[id]?.let { return@withLock it.second }
        if (instant < blocked) return@withLock null
        suspend fun send(method:String, params:Map<String,Any>):JsonObject? {
            val reply=request(method,params)
            if(reply.value==null) blocked=now()+when(reply.statusCode){
                401,403 -> 86_400_000L
                429 -> 1_800_000L
                else -> 60_000L
            }
            return reply.value
        }
        if (!ensureCatalog(instant, ::send)) return@withLock null
        val args=schemas[kind.tool]?.let { insightArgs(it,target) } ?: return@withLock null
        val result=send("tools/call",mapOf("name" to kind.tool,"arguments" to args)) ?: return@withLock null
        val facts=insightFacts(kind,result)
        entries[id]=(now()+if(kind.airport) 1_800_000L else 86_400_000L) to facts
        facts
    }
}
