package com.skyguard.flight

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal const val VARIFLIGHT_DEFAULT_MCP_URL = "https://ai.variflight.com/servers/aviation/mcp"
internal const val VARIFLIGHT_CN_MCP_URL = "https://c-gw.variflight.com/chat_message/mcp/api"

internal fun isVariFlightBearerKey(key: String): Boolean =
    key.startsWith("vf_usr_", ignoreCase = true) || key.startsWith("sk-user-", ignoreCase = true)

internal data class VariFlightStream(
    val endpoint: String,
    val key: String,
    val isUniversal: Boolean = isVariFlightBearerKey(key) || endpoint.contains("c-gw.variflight.com", ignoreCase = true),
)

internal data class VariFlightDirectConfig(
    val streams: List<VariFlightStream>,
) {
    companion object {
        private fun parseTokens(rawTokens: String): List<String> = rawTokens
            .split(',', ';', '\n', '\r')
            .map { it.trim().replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "") }
            .filter { it.length >= 16 && !it.any(Char::isWhitespace) }
            .distinct()

        /** VariFlight Aviation API (ai.variflight.com · X-API-Key · searchFlightsByNumber). */
        fun aviation(rawTokens: String): VariFlightDirectConfig? {
            val keys = parseTokens(rawTokens)
            if (keys.isEmpty()) return null
            return VariFlightDirectConfig(keys.map { VariFlightStream(VARIFLIGHT_DEFAULT_MCP_URL, it, isUniversal = false) })
        }

        /** VariFlight Universal MCP (c-gw.variflight.com · Authorization: Bearer · getFlightStatus / getAirportFlightBoard). */
        fun universal(rawTokens: String): VariFlightDirectConfig? {
            val keys = parseTokens(rawTokens)
            if (keys.isEmpty()) return null
            return VariFlightDirectConfig(keys.map { VariFlightStream(VARIFLIGHT_CN_MCP_URL, it, isUniversal = true) })
        }

        fun from(rawUrl: String, rawTokens: String): VariFlightDirectConfig? {
            val keys = parseTokens(rawTokens)
            if (keys.isEmpty()) return null
            val rawUrls = rawUrl
                .split(',', ';', '\n', '\r')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val resolvedUrls = if (rawUrls.isEmpty()) {
                emptyList()
            } else {
                rawUrls.map { candidate ->
                    val parsed = candidate.toHttpUrlOrNull() ?: return null
                    if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
                    val host = parsed.host.lowercase()
                    if (host != "variflight.com" && !host.endsWith(".variflight.com")) return null
                    parsed.toString()
                }
            }
            val streams = keys.mapIndexed { idx, key ->
                val url = if (resolvedUrls.isNotEmpty()) {
                    resolvedUrls.getOrElse(idx) { resolvedUrls.last() }
                } else if (isVariFlightBearerKey(key)) {
                    VARIFLIGHT_CN_MCP_URL
                } else {
                    VARIFLIGHT_DEFAULT_MCP_URL
                }
                VariFlightStream(url, key, isUniversal = isVariFlightBearerKey(key) || url.contains("c-gw.variflight.com", ignoreCase = true))
            }
            return VariFlightDirectConfig(streams)
        }
    }
}

internal data class VariFlightDirectResult<T>(
    val value: T?,
    val statusCode: Int? = null,
    val error: String? = null,
)

internal object VariFlightDirectClient {
    @Volatile internal var onRequest: ((String) -> Unit)? = null
    @Volatile internal var reserveBudget: ((counterKey: String, isBillable: Boolean) -> Boolean)? = null
    @Volatile internal var insightAllowed: () -> Boolean = { false }
    @Volatile internal var httpClientOverride: OkHttpClient? = null
    private const val QUOTA_BLOCKED_ERR = "Quota limit reached"
    private val insights = InsightCache()
    private fun accountId(key: String) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    internal suspend fun inspectCatalog(config: VariFlightDirectConfig): McpCatalogReport? {
        val stream = config.streams.firstOrNull { it.isUniversal && it.endpoint == VARIFLIGHT_CN_MCP_URL } ?: return null
        if (!Feed.VARIFLIGHT_MCP.enabled || Edition.play) return null
        return withContext(Dispatchers.IO) {
            try {
                insights.catalog(accountId(stream.key)) { method, params ->
                    gate.withLock {
                        if (!Feed.VARIFLIGHT_MCP.enabled) VariFlightDirectResult(null, 403)
                        else executeSingle(stream.endpoint, stream.key, true, method, params, allowSessionInit = true)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { null }
        }
    }

    internal fun peekInsight(kind: Insight, target: InsightTarget, config: VariFlightDirectConfig? = null): Map<String, Double>? {
        if (Edition.play || !Feed.VARIFLIGHT_MCP.enabled) return null
        val acct = config?.streams?.firstOrNull { it.isUniversal && it.endpoint == VARIFLIGHT_CN_MCP_URL }?.let { accountId(it.key) }
        return insights.peek(kind, target, acct)
    }

    internal fun clearInsightCache() {
        insights.clear()
    }

    internal suspend fun insightPayload(
        config: VariFlightDirectConfig,
        kind: Insight,
        target: InsightTarget,
    ): InsightPayload? {
        val stream = config.streams.firstOrNull { it.isUniversal && it.endpoint == VARIFLIGHT_CN_MCP_URL } ?: return null
        if (!Feed.VARIFLIGHT_MCP.enabled || Edition.play) return null
        return withContext(Dispatchers.IO) {
            try {
                insights.loadPayload(accountId(stream.key), kind, target, onDiag = ::logNet) { method, params ->
                    gate.withLock {
                        if (!Feed.VARIFLIGHT_MCP.enabled || !insightAllowed()) VariFlightDirectResult(null, 429)
                        else executeSingle(stream.endpoint, stream.key, true, method, params, allowSessionInit = true)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { null }
        }
    }

    internal suspend fun insight(config: VariFlightDirectConfig, kind: Insight, target: InsightTarget): Map<String,Double>? =
        insightPayload(config, kind, target)?.facts

    private val gson = Gson()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val gate = Mutex()
    private val activeKeyIndex = AtomicInteger(0)
    private val mcpSessions = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun hasUniversalStream(config: VariFlightDirectConfig?): Boolean =
        config?.streams?.any { it.isUniversal } == true

    private fun logNet(message: String) {
        runCatching { android.util.Log.i("SkyGuardNet", message) }
    }

    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }
    private val client: OkHttpClient get() = httpClientOverride ?: defaultClient

    suspend fun checkHealth(config: VariFlightDirectConfig): Int {
        val started = System.currentTimeMillis()
        val res = callMcp(config, "tools/list", emptyMap())
        val tools = res.value?.getAsJsonArray("tools")
        val names = tools?.mapNotNull { el -> el.takeIf { it.isJsonObject }?.asJsonObject?.str("name") }.orEmpty().toSet()
        val universal = hasUniversalStream(config)
        val hasExpected = if (universal) {
            "getFlightStatus" in names || "getAirportFlightBoard" in names || "searchFlightsByNumber" in names
        } else {
            "searchFlightsByNumber" in names || "getFlightStatus" in names
        }
        logNet("VariFlight ${if (universal) "MCP" else "API"} health code=${res.statusCode} tools=${names.size} ms=${System.currentTimeMillis() - started}")
        return when {
            hasExpected -> R.string.api_variflight_ready
            res.statusCode == 401 || res.statusCode == 403 -> R.string.api_variflight_rejected
            res.statusCode == 429 -> R.string.api_variflight_rate_limited
            res.statusCode == 503 -> R.string.api_variflight_not_configured
            else -> R.string.api_variflight_unavailable
        }
    }

    suspend fun lookupStatus(
        config: VariFlightDirectConfig,
        number: String,
        date: String,
        dep: String,
        arr: String,
    ): VariFlightDirectResult<VariFlightObservation> {
        val args = mapOf("fnum" to number, "date" to date, "dep" to dep, "arr" to arr)
        val res = callMcp(config, "tools/call", mapOf("name" to "searchFlightsByNumber", "arguments" to args))
        val root = res.value ?: return VariFlightDirectResult(null, res.statusCode, res.error)
        val rows = extractRows(root)
        val matched = rows.firstOrNull { row ->
            matchesFlight(row, number, date, dep, arr)
        // Код-шеринг приходит под номером перевозчика. Дата и маршрут должны совпасть и тогда.
        } ?: rows.singleOrNull { row -> matchesFlight(row, row.anyStr("FlightNo", "fnum", "flightNo", "flight_no", "flightNumber").orEmpty(), date, dep, arr) } ?: run {
            logNet("VariFlight MCP status $number $dep-$arr code=204 raw=${rows.size} shape=${summarizeInsightShape(root.get("structuredContent")?.takeIf { !it.isJsonNull } ?: root.getAsJsonArray("content")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject?.str("text")?.let(::parseInsightTextJson) ?: root)}")
            return VariFlightDirectResult(null, 204, null)
        }
        val obs = VariFlightObservation(
            observedAt = System.currentTimeMillis() / 1_000L,
            scheduled = matched.anyStr("FlightDeptimePlanDate", "planDepTime", "plan_dep_time", "depPlanTime", "depTime", "dep_time", "std"),
            status = matched.anyStr("FlightState", "flightState", "flight_state", "flightStatus", "flight_status", "status", "state"),
            terminal = matched.anyStr("FlightHTerminal", "depTerminal", "dep_terminal"),
            gate = matched.anyStr("BoardGate", "gate", "boardGate", "depGate"),
            desk = matched.anyStr("CheckinTable", "CheckInTable", "checkIn", "checkin", "checkInDesk"),
            arrivalTerminal = matched.anyStr("FlightTerminal", "arrTerminal", "arr_terminal"),
            estimated = matched.anyStr("FlightDeptimeReadyDate", "VeryZhunReadyDeptimeDate", "estDepTime", "est_dep_time", "etd"),
            actual = matched.anyStr("FlightDeptimeDate", "actualDepTime", "actual_dep_time", "atd"),
            arrivalEstimated = matched.anyStr("FlightArrtimeReadyDate", "VeryZhunReadyArrtimeDate", "estArrTime", "est_arr_time", "eta"),
            arrivalActual = matched.anyStr("FlightArrtimeDate", "actualArrTime", "actual_arr_time", "ata"),
            baggage = matched.anyStr("BaggageID", "baggage", "baggageBelt", "baggage_belt"),
            aircraftReg = matched.anyStr("AircraftNumber", "aircraftNumber", "aircraft_number", "Registration", "registration", "reg"),
            aircraftModeS = matched.anyStr("Icao24", "icao24", "ModeS", "modeS", "hex"),
        )
        return VariFlightDirectResult(obs, 200, null)
    }

    suspend fun searchFlights(
        config: VariFlightDirectConfig,
        number: String,
        date: String,
        dep: String? = null,
        arr: String? = null,
    ): VariFlightDirectResult<List<VariFlightSearchFlight>> {
        val args = linkedMapOf("fnum" to number, "date" to date).apply {
            if (!dep.isNullOrBlank() && !arr.isNullOrBlank()) {
                put("dep", dep)
                put("arr", arr)
            }
        }
        val res = callMcp(config, "tools/call", mapOf("name" to "searchFlightsByNumber", "arguments" to args))
        val root = res.value ?: return VariFlightDirectResult(null, res.statusCode, res.error)
        val observed = System.currentTimeMillis() / 1_000L
        val flights = mapSearchRows(extractRows(root), number, observed)
        return VariFlightDirectResult(flights, 200, null)
    }

    /**
     * Запрос ротации борта по его регистрации (VariFlight Universal MCP:
     * getFlightByAircraftNumber с параметром aircraftNumber, плюс getAircraftRotation по fnum при наличии).
     */
    suspend fun lookupAircraftRotation(
        config: VariFlightDirectConfig,
        registration: String,
        date: String,
        flightNumber: String? = null,
    ): VariFlightDirectResult<List<VariFlightSearchFlight>> {
        val reg = registration.trim().uppercase()
        if (reg.isEmpty() && flightNumber.isNullOrBlank()) return VariFlightDirectResult(emptyList(), 400, "Missing registration")
        val cnStreams = config.streams.filter { it.isUniversal }
        if (cnStreams.isEmpty()) return VariFlightDirectResult(null, 204, null)
        val cnConfig = VariFlightDirectConfig(cnStreams)
        val observed = System.currentTimeMillis() / 1_000L
        if (reg.isNotEmpty()) {
            val res = callMcp(cnConfig, "tools/call", mapOf("name" to "getFlightByAircraftNumber", "arguments" to mapOf("aircraftNumber" to reg, "date" to date)))
            if (res.statusCode == 429 || res.statusCode == 403) return VariFlightDirectResult(null, res.statusCode, res.error)
            val root = res.value
            if (root != null) {
                val flights = mapSearchRows(extractRows(root), "", observed)
                if (flights.isNotEmpty()) return VariFlightDirectResult(flights, 200, null)
            }
        }
        val fnum = flightNumber?.trim()?.uppercase()?.takeIf(String::isNotEmpty)
        if (fnum != null) {
            val res = callMcp(cnConfig, "tools/call", mapOf("name" to "getAircraftRotation", "arguments" to mapOf("fnum" to fnum)))
            if (res.statusCode == 429 || res.statusCode == 403) return VariFlightDirectResult(null, res.statusCode, res.error)
            val root = res.value
            if (root != null) {
                val flights = mapSearchRows(extractRows(root), "", observed)
                if (flights.isNotEmpty()) return VariFlightDirectResult(flights, 200, null)
            }
        }
        return VariFlightDirectResult(emptyList(), 204, null)
    }

    /**
     * Живое табло аэропорта мира через VariFlight Universal MCP (getAirportFlightBoard).
     * Официальная схема cmcp.variflight.com: local (IATA) + out ("0" вылеты / "1" прилёты).
     */
    suspend fun lookupAirportBoard(
        config: VariFlightDirectConfig,
        iata: String,
        date: String,
        isDeparture: Boolean,
    ): VariFlightDirectResult<AirportBoardPage> {
        val station = iata.trim().uppercase()
        if (!AviationRegistry.isValidIata(station)) return VariFlightDirectResult(null, 400, "Invalid IATA")
        val cnStreams = config.streams.filter { it.isUniversal }
        if (cnStreams.isEmpty()) return VariFlightDirectResult(null, 204, null)
        val cnConfig = VariFlightDirectConfig(cnStreams)
        val started = System.currentTimeMillis()
        val outFlag = if (isDeparture) "0" else "1"
        val args = linkedMapOf<String, Any>(
            "local" to station,
            "out" to outFlag,
        )
        val res = callMcp(cnConfig, "tools/call", mapOf("name" to "getAirportFlightBoard", "arguments" to args))
        val root = res.value ?: run {
            logNet("VariFlight MCP board $station out=$outFlag failed code=${res.statusCode} err=${res.error} ms=${System.currentTimeMillis() - started}")
            return VariFlightDirectResult(null, res.statusCode, res.error)
        }
        val receivedAt = System.currentTimeMillis()
        val rawRows = extractRows(root)
        val items = mapBoardRows(rawRows, station, isDeparture, receivedAt)
        val shapeHint = if (items.isEmpty()) " shape=" + summarizeInsightShape(
            root.get("structuredContent")?.takeIf { !it.isJsonNull }
                ?: root.getAsJsonArray("content")?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject?.str("text")?.let(::parseInsightTextJson)
                ?: root,
        ) else ""
        logNet("VariFlight MCP board $station out=$outFlag code=200 raw=${rawRows.size} rows=${items.size} ms=${receivedAt - started}$shapeHint")
        return VariFlightDirectResult(
            AirportBoardPage(items, nextOffset = null, total = items.size, receivedAt = receivedAt),
            200,
            null,
        )
    }

    internal fun mapBoardRows(
        rows: List<JsonObject>,
        station: String,
        isDeparture: Boolean,
        receivedAt: Long,
    ): List<AdbFidsItemDto> = rows.mapNotNull { row ->
        val num = row.anyStr("FlightNo", "fnum", "flightNo", "flight_no", "flightNumber") ?: return@mapNotNull null
        val depCode = row.anyStr("FlightDepcode", "depCode", "dep_code", "dep", "depAirportCode", "origin")?.uppercase()
        val arrCode = row.anyStr("FlightArrcode", "arrCode", "arr_code", "arr", "arrAirportCode", "destination")?.uppercase()
        val otherCode = (if (isDeparture) arrCode else depCode)?.takeIf(AviationRegistry::isValidIata)
        val otherEntry = otherCode?.let { AviationRegistry.findAirport(it) }
        val otherName = if (isDeparture) row.anyStr("FlightArrAirport", "FlightArr", "arrAirport", "arrName") else row.anyStr("FlightDepAirport", "FlightDep", "depAirport", "depName")
        val schedLocal = (if (isDeparture) row.anyStr("FlightDeptimePlanDate", "planDepTime", "plan_dep_time", "depPlanTime", "depTimePlan", "depTime", "dep_time", "std") else row.anyStr("FlightArrtimePlanDate", "planArrTime", "plan_arr_time", "arrPlanTime", "arrTimePlan", "arrTime", "arr_time", "sta"))?.replace(' ', 'T')
        val revLocal = (if (isDeparture) row.anyStr("FlightDeptimeReadyDate", "VeryZhunReadyDeptimeDate", "estDepTime", "est_dep_time", "etd") else row.anyStr("FlightArrtimeReadyDate", "VeryZhunReadyArrtimeDate", "estArrTime", "est_arr_time", "eta"))?.replace(' ', 'T')
        val actLocal = (if (isDeparture) row.anyStr("FlightDeptimeDate", "actualDepTime", "actual_dep_time", "atd") else row.anyStr("FlightArrtimeDate", "actualArrTime", "actual_arr_time", "ata"))?.replace(' ', 'T')
        val oppSched = (if (isDeparture) row.anyStr("FlightArrtimePlanDate", "planArrTime", "plan_arr_time", "arrPlanTime", "arrTime", "arr_time", "sta") else row.anyStr("FlightDeptimePlanDate", "planDepTime", "plan_dep_time", "depPlanTime", "depTime", "dep_time", "std"))?.replace(' ', 'T')
        val terminal = knownField(if (isDeparture) row.anyStr("FlightHTerminal", "depTerminal", "dep_terminal") else row.anyStr("FlightTerminal", "arrTerminal", "arr_terminal"))
        val gate = knownField(row.anyStr("BoardGate", "gate", "boardGate", "depGate"))
        val desk = knownField(row.anyStr("CheckinTable", "CheckInTable", "checkIn", "checkin", "checkInDesk"))
        val belt = knownField(row.anyStr("BaggageID", "baggage", "baggageBelt", "baggage_belt"))
        val movement = AdbMovementDto(
            airport = if (otherCode != null || otherName != null) {
                AdbAirportDto(
                    iata = otherCode,
                    icao = otherEntry?.icao,
                    name = otherEntry?.nameRu ?: otherName,
                    shortName = otherEntry?.cityRu ?: otherName,
                    municipalityName = otherEntry?.cityRu,
                    timeZone = otherEntry?.timeZoneId,
                )
            } else null,
            scheduledTime = schedLocal?.let { AdbTimeDto(local = it) },
            revisedTime = (actLocal ?: revLocal)?.let { AdbTimeDto(local = it) },
            terminal = terminal,
            gate = gate,
            checkInDesk = desk,
            baggageBelt = if (isDeparture) null else belt,
        )
        val reg = row.str("AircraftNumber") ?: row.str("Registration")
        val hex = (row.str("Icao24") ?: row.str("ModeS")).openSkyHex()
        val model = row.str("FtypeDetail") ?: row.str("ftype") ?: row.str("AircraftType") ?: row.str("Generic")
        val airlineName = row.str("FlightCompany")
        AdbFidsItemDto(
            number = num,
            oppositeScheduledTime = oppSched,
            receivedAt = receivedAt,
            fromVariFlightBoard = true,
            status = row.str("FlightState"),
            movement = movement,
            aircraft = if (reg != null || hex != null || model != null) AdbAircraftDto(reg = reg, modeS = hex, model = model) else null,
            airline = airlineName?.let { AdbAirlineDto(name = it) },
        )
    }

    private fun mapSearchRows(rows: List<JsonObject>, fallbackNumber: String, observed: Long): List<VariFlightSearchFlight> =
        rows.mapNotNull { row ->
            val depCode = row.anyStr("FlightDepcode", "depCode", "dep_code", "dep", "depAirportCode", "origin")?.uppercase() ?: return@mapNotNull null
            val arrCode = row.anyStr("FlightArrcode", "arrCode", "arr_code", "arr", "arrAirportCode", "destination")?.uppercase() ?: return@mapNotNull null
            val num = row.anyStr("FlightNo", "fnum", "flightNo", "flight_no", "flightNumber") ?: fallbackNumber.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            VariFlightSearchFlight(
                flightNumber = num,
                departureIata = depCode,
                arrivalIata = arrCode,
                departureScheduled = row.anyStr("FlightDeptimePlanDate", "planDepTime", "plan_dep_time", "depPlanTime", "depTime", "dep_time", "std"),
                departureActual = row.anyStr("FlightDeptimeDate", "actualDepTime", "actual_dep_time", "atd"),
                arrivalScheduled = row.anyStr("FlightArrtimePlanDate", "planArrTime", "plan_arr_time", "arrPlanTime", "arrTime", "arr_time", "sta"),
                arrivalActual = row.anyStr("FlightArrtimeDate", "actualArrTime", "actual_arr_time", "ata"),
                status = row.anyStr("FlightState", "flightState", "flight_state", "flightStatus", "flight_status", "status", "state"),
                departureTerminal = row.anyStr("FlightHTerminal", "depTerminal", "dep_terminal"),
                departureGate = row.anyStr("BoardGate", "gate", "boardGate", "depGate"),
                checkInDesk = row.anyStr("CheckinTable", "CheckInTable", "checkIn", "checkin", "checkInDesk"),
                departureEstimated = row.anyStr("FlightDeptimeReadyDate", "VeryZhunReadyDeptimeDate", "estDepTime", "est_dep_time", "etd"),
                arrivalEstimated = row.anyStr("FlightArrtimeReadyDate", "VeryZhunReadyArrtimeDate", "estArrTime", "est_arr_time", "eta"),
                arrivalTerminal = row.anyStr("FlightTerminal", "arrTerminal", "arr_terminal"),
                aircraftReg = row.anyStr("AircraftNumber", "aircraftNumber", "aircraft_number", "Registration", "registration", "reg"),
                aircraftModeS = row.anyStr("Icao24", "icao24", "ModeS", "modeS", "hex"),
                observedAt = observed,
            )
        }

    /** Strictly serialized (1 request at a time) + sequential failover from Key 1 to Key 2. */
    private suspend fun callMcp(
        config: VariFlightDirectConfig,
        method: String,
        params: Map<String, Any>,
    ): VariFlightDirectResult<JsonObject> = withContext(Dispatchers.IO) {
        gate.withLock {
            val streams = config.streams
            val start = activeKeyIndex.get().coerceIn(0, streams.lastIndex)
            var lastError: VariFlightDirectResult<JsonObject> = VariFlightDirectResult(null, null, "VariFlight MCP failed")
            for (offset in streams.indices) {
                val idx = (start + offset) % streams.size
                val stream = streams[idx]
                val attempt = executeSingle(stream.endpoint, stream.key, stream.isUniversal, method, params)
                if (attempt.value != null) {
                    if (offset > 0) activeKeyIndex.set(idx)
                    return@withLock attempt
                }
                lastError = attempt
                // Never failover to a second key when local budget or disabled-source guard blocked the call.
                if (attempt.statusCode == 429 && attempt.error == QUOTA_BLOCKED_ERR) break
                if (attempt.statusCode == 403 && attempt.error == "Source disabled") break
            }
            lastError
        }
    }

    private fun executeSingle(
        endpoint: String,
        apiKey: String,
        isUniversal: Boolean,
        method: String,
        params: Map<String, Any>,
        allowSessionInit: Boolean = true,
        alreadyReserved: Boolean = false,
    ): VariFlightDirectResult<JsonObject> {
        val feedKey = if (isUniversal) "variflight_mcp" else "variflight_api"
        if (Feed.forCounter(feedKey)?.enabled == false) {
            return VariFlightDirectResult(null, 403, "Source disabled")
        }
        val toolName = if (isUniversal) "getFlightStatus" else "searchFlightsByNumber"
        val effectiveParams = if (method == "tools/call" && params["name"] == "searchFlightsByNumber") {
            params + ("name" to toolName)
        } else params
        val payload = linkedMapOf<String, Any>(
            "jsonrpc" to "2.0",
            "id" to 1,
            "method" to method,
        )
        if (effectiveParams.isNotEmpty()) payload["params"] = effectiveParams
        val body = gson.toJson(payload).toRequestBody(jsonMediaType)
        val sessionKey = "$endpoint|${accountId(apiKey)}"
        val reqBuilder = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .post(body)
        if (isUniversal) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        } else {
            reqBuilder.header("X-API-Key", apiKey)
        }
        mcpSessions[sessionKey]?.let { reqBuilder.header("Mcp-Session-Id", it) }
        val req = reqBuilder.build()
        return try {
            Feed.requireEnabled(feedKey)
            val counterKey = when {
                method == "tools/list" && isUniversal -> "variflight_mcp"
                method != "tools/call" -> "variflight_health"
                isUniversal -> "variflight_mcp"
                else -> "variflight_api"
            }
            val isBillable = method == "tools/call" || (method == "tools/list" && isUniversal)
            if (!alreadyReserved) {
                val guard = reserveBudget
                if (guard != null) {
                    if (!guard(counterKey, isBillable)) {
                        return VariFlightDirectResult(null, 429, QUOTA_BLOCKED_ERR)
                    }
                } else {
                    onRequest?.invoke(counterKey)
                }
            }
            client.newCall(req).execute().use { resp ->
                resp.header("Mcp-Session-Id")?.trim()?.takeIf(String::isNotEmpty)?.let {
                    mcpSessions[sessionKey] = it
                }
                val raw = resp.body?.string().orEmpty()
                // Streamable HTTP MCP servers may require an initial handshake before tools/call.
                if (allowSessionInit && method != "initialize" && resp.code !in setOf(401, 403, 429) &&
                    (resp.code == 400 || resp.code == 404 || raw.contains("session", ignoreCase = true) || raw.contains("initialize", ignoreCase = true))
                ) {
                    mcpSessions.remove(sessionKey)
                    if (initializeMcpSession(endpoint, apiKey, isUniversal, sessionKey)) {
                        return executeSingle(endpoint, apiKey, isUniversal, method, params, allowSessionInit = false, alreadyReserved = true)
                    }
                }
                if (resp.code != 200) {
                    return VariFlightDirectResult(null, resp.code, "VariFlight HTTP ${resp.code}")
                }
                val envelope = parseMcpEnvelope(raw)
                    ?: return VariFlightDirectResult(null, 502, "VariFlight MCP parse error")
                if (envelope.has("error") && !envelope.get("error").isJsonNull) {
                    val msg = envelope.getAsJsonObject("error")?.str("message") ?: "VariFlight MCP error"
                    if (allowSessionInit && method != "initialize" &&
                        (msg.contains("session", ignoreCase = true) || msg.contains("initialize", ignoreCase = true))
                    ) {
                        mcpSessions.remove(sessionKey)
                        if (initializeMcpSession(endpoint, apiKey, isUniversal, sessionKey)) {
                            return executeSingle(endpoint, apiKey, isUniversal, method, params, allowSessionInit = false, alreadyReserved = true)
                        }
                    }
                    return VariFlightDirectResult(null, 502, msg)
                }
                val result = envelope.getAsJsonObject("result")
                    ?: return VariFlightDirectResult(null, 502, "VariFlight MCP empty result")
                if (result.has("isError") && result.get("isError").asBoolean) {
                    return VariFlightDirectResult(null, 502, "VariFlight tool error")
                }
                VariFlightDirectResult(result, 200, null)
            }
        } catch (e: RequestDeferredException) {
            VariFlightDirectResult(null, 403, "Source disabled")
        } catch (e: IOException) {
            VariFlightDirectResult(null, null, e.message ?: "Network error")
        }
    }

    private fun initializeMcpSession(endpoint: String, apiKey: String, isUniversal: Boolean, sessionKey: String): Boolean {
        val feedKey = if (isUniversal) "variflight_mcp" else "variflight_api"
        if (Feed.forCounter(feedKey)?.enabled == false) return false
        val initPayload = linkedMapOf<String, Any>(
            "jsonrpc" to "2.0",
            "id" to 0,
            "method" to "initialize",
            "params" to mapOf(
                "protocolVersion" to "2025-03-26",
                "capabilities" to emptyMap<String, Any>(),
                "clientInfo" to mapOf("name" to "SkyObs", "version" to BuildConfig.VERSION_NAME),
            ),
        )
        val initReq = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .apply {
                if (isUniversal) header("Authorization", "Bearer $apiKey") else header("X-API-Key", apiKey)
            }
            .post(gson.toJson(initPayload).toRequestBody(jsonMediaType))
            .build()
        return runCatching {
            client.newCall(initReq).execute().use { resp ->
                if (resp.code != 200) return false
                val sid = resp.header("Mcp-Session-Id")?.trim()?.takeIf(String::isNotEmpty)
                if (sid != null) mcpSessions[sessionKey] = sid
                // Best-effort initialized notification per MCP spec
                val notifyPayload = mapOf("jsonrpc" to "2.0", "method" to "notifications/initialized")
                val notifyReq = Request.Builder()
                    .url(endpoint)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json, text/event-stream")
                    .apply {
                        if (isUniversal) header("Authorization", "Bearer $apiKey") else header("X-API-Key", apiKey)
                        if (sid != null) header("Mcp-Session-Id", sid)
                    }
                    .post(gson.toJson(notifyPayload).toRequestBody(jsonMediaType))
                    .build()
                runCatching { client.newCall(notifyReq).execute().close() }
                true
            }
        }.getOrDefault(false)
    }

    private fun parseMcpEnvelope(body: String): JsonObject? {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            return runCatching { JsonParser.parseString(trimmed).asJsonObject }.getOrNull()
        }
        val dataBuf = StringBuilder()
        val messages = mutableListOf<String>()
        for (line in trimmed.lineSequence()) {
            if (line.isBlank()) {
                if (dataBuf.isNotEmpty()) {
                    messages += dataBuf.toString()
                    dataBuf.clear()
                }
            } else if (line.trimStart().startsWith("data:")) {
                if (dataBuf.isNotEmpty()) dataBuf.append('\n')
                dataBuf.append(line.trimStart().removePrefix("data:").trimStart())
            }
        }
        if (dataBuf.isNotEmpty()) messages += dataBuf.toString()
        for (msg in messages) {
            val obj = runCatching { JsonParser.parseString(msg).asJsonObject }.getOrNull() ?: continue
            if (obj.has("result") || obj.has("error")) return obj
        }
        return null
    }

    internal fun extractRows(result: JsonObject): List<JsonObject> {
        val out = mutableListOf<JsonObject>()
        fun isFlightRow(obj: JsonObject): Boolean =
            obj.has("FlightNo") || obj.has("FlightDepcode") ||
                obj.has("fnum") || obj.has("flightNo") || obj.has("flight_no") || obj.has("flightNumber")
        fun collect(el: JsonElement?) {
            if (el == null || el.isJsonNull) return
            when {
                el.isJsonArray -> el.asJsonArray.forEach(::collect)
                el.isJsonObject -> {
                    val obj = el.asJsonObject
                    if (isFlightRow(obj)) {
                        out += obj
                    } else {
                        for (k in listOf("item", "entity", "data", "flights", "flight_list", "flightList", "results", "list", "items", "result", "board", "records")) {
                            if (obj.has(k)) collect(obj.get(k))
                        }
                    }
                }
            }
        }
        if (result.has("structuredContent")) collect(result.get("structuredContent"))
        if (out.isEmpty() && result.has("content") && result.get("content").isJsonArray) {
            for (block in result.getAsJsonArray("content")) {
                val text = block.takeIf { it.isJsonObject }?.asJsonObject?.str("text") ?: continue
                parseInsightTextJson(text)?.let(::collect)
            }
        }
        // При уходе на запасной приходят и дополнительные участки (LegFlag 1 и 2) рядом с плановым.
        return out.filter { it.str("LegFlag") !in setOf("1", "2") }.ifEmpty { out }
    }

    private fun matchesFlight(row: JsonObject, number: String, date: String, dep: String, arr: String): Boolean {
        val rowNum = FlightIdentity.normalize(row.anyStr("FlightNo", "fnum", "flightNo", "flight_no", "flightNumber").orEmpty())
        val expectedNum = FlightIdentity.normalize(number)
        if (rowNum.isNotEmpty() && rowNum != expectedNum) return false
        val rowDep = row.anyStr("FlightDepcode", "depCode", "dep_code", "dep", "depAirportCode", "origin")?.uppercase()
        val rowArr = row.anyStr("FlightArrcode", "arrCode", "arr_code", "arr", "arrAirportCode", "destination")?.uppercase()
        if (rowDep != null && rowDep != dep.uppercase()) return false
        if (rowArr != null && rowArr != arr.uppercase()) return false
        val rowDate = row.anyStr("FlightDeptimePlanDate", "planDepTime", "plan_dep_time", "depPlanTime", "depDate", "date")?.take(10)
        if (rowDate != null && rowDate != date) return false
        return true
    }

    private fun JsonObject.str(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() && it != "None" }

    private fun JsonObject.anyStr(vararg names: String): String? =
        names.firstNotNullOfOrNull { str(it) }
}
