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

internal class InsightCache(private val now: () -> Long = System::currentTimeMillis) {
    private val lock = Mutex()
    private var owner = ""
    private var blocked = 0L
    private var schemas = emptyMap<String,JsonObject>()
    private var expires = 0L
    private val entries = mutableMapOf<Pair<Insight,InsightTarget>,Pair<Long,Map<String,Double>>>()

    suspend fun load(account: String, kind: Insight, target: InsightTarget,
                     request: suspend (String,Map<String,Any>) -> VariFlightDirectResult<JsonObject>): Map<String,Double>? = lock.withLock {
        if (account != owner) {
            owner=account
            entries.clear()
            schemas=emptyMap()
            expires=0
            blocked=0
        }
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
        if(instant>=expires){
            val result=send("tools/list",emptyMap()) ?: return@withLock null
            schemas=result.getAsJsonArray("tools")?.mapNotNull {
                val obj=it.asJsonObject
                val tool=obj["name"]?.asString ?: return@mapNotNull null
                if(Insight.entries.none { i -> i.tool == tool }) return@mapNotNull null
                tool to (obj.getAsJsonObject("inputSchema") ?: return@mapNotNull null)
            }?.toMap().orEmpty()
            expires=now()+86_400_000L
        }
        val args=schemas[kind.tool]?.let { insightArgs(it,target) } ?: return@withLock null
        val result=send("tools/call",mapOf("name" to kind.tool,"arguments" to args)) ?: return@withLock null
        val facts=insightFacts(kind,result)
        entries[id]=(now()+if(kind.airport) 1_800_000L else 86_400_000L) to facts
        facts
    }
}
