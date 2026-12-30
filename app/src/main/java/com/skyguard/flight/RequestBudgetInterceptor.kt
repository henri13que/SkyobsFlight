package com.skyguard.flight

import android.content.Context
import android.content.SharedPreferences
import java.util.Collections
import androidx.core.content.edit
import com.google.gson.Gson
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.security.MessageDigest
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal class RequestDeferredException(message: String) : IOException(message)

internal data class RequestAttemptState(
    val attemptedAt: Long = 0,
    val succeededAt: Long = 0,
    val failures: Int = 0,
    val nextAllowedAt: Long = 0,
)

internal object RequestBackoff {
    fun delayMillis(code: Int?, retryAfter: String?, failures: Int, now: Long): Long {
        if (code == 429) {
            val seconds = retryAfter?.trim()?.toLongOrNull()?.coerceAtLeast(0)?.coerceAtMost(86_400)
            val date = runCatching {
                ZonedDateTime.parse(retryAfter, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            }.getOrNull()
            return maxOf(30 * 60_000L, seconds?.times(1000) ?: date?.minus(now) ?: 0)
        }
        return if (failures <= 1) 15 * 60_000L else 30 * 60_000L
    }
}

/** Shared request locks/cache across repository instances. Persistent attempts survive process restarts. */
internal data class SourceQuotaRow(
    val key: String,
    val label: String,
    val used: Long,
    val limit: Int,
    val customLimit: Int?,
    val isDaily: Boolean,
    val resetDay: Int? = null,
    val serverRemaining: Int? = null,
)

internal class RequestBudgetInterceptor(
    private val prefs: SharedPreferences,
    private val credentials: SharedPreferences,
) : Interceptor {
    constructor(context: Context) : this(
        context.getSharedPreferences("skyguard_request_budget", Context.MODE_PRIVATE),
        context.getSharedPreferences("skyguard_prefs", Context.MODE_PRIVATE),
    )
    private val gson = Gson()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        // Direct OAuth and REST must never enter the generic response cache.
        val sky = skyRequestType(host, request.url.encodedPath)
        if (sky != null) {
            val lock = locks[(sky.hashCode() and Int.MAX_VALUE) % locks.size]
            synchronized(lock) {
                val now = System.currentTimeMillis()
                if (prefs.getLong("sky_pause", 0) > now) {
                    count(sky, "blocked")
                    throw RequestDeferredException("OpenSky 429")
                }
                count(sky, "network")
                return chain.proceed(request).also { response ->
                    if (response.code == 429) prefs.edit {
                        putLong("sky_pause", now + RequestBackoff.delayMillis(429, response.header("X-Rate-Limit-Retry-After-Seconds") ?: response.header("Retry-After"), 1, now))
                    }
                }
            }
        }
        if (host !in sources || request.method != "GET") return chain.proceed(request)
        val oag = if (host == OAG_HOST) OagProduct.of(request.url.encodedPath) else null
        val counter = oag?.counter ?: host
        val providerKey = when (host) {
            // У продуктов OAG свои подписки: отказ одного не должен останавливать остальные.
            OAG_HOST -> oag?.keyPrefix.orEmpty() + request.header("Subscription-Key").orEmpty()
            AERODATABOX_HOST -> credentials.getString("key_rapidapi", "").orEmpty()
            else -> request.url.queryParameter("apikey").orEmpty()
        }
        val key = digest(request.url.toString() + providerKey)
        val lock = locks[(key.hashCode() and Int.MAX_VALUE) % locks.size]
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val cached = cache.get(key)
            if (cached != null && now - cached.at in 0 until cached.ttl) {
                count(counter, "cache")
                return cached.response.newBuilder().request(request)
                    .body(cached.bytes.toResponseBody(cached.response.body?.contentType())).build()
            }
            val stateKey = "state_$key"
            val previous = prefs.getString(stateKey, null)?.let {
                runCatching { gson.fromJson(it, RequestAttemptState::class.java) }.getOrNull()
            } ?: RequestAttemptState()
            val hostKey = "host_" + digest(host + providerKey)
            val hostUntil = prefs.getLong(hostKey, 0)
            if (now < maxOf(previous.nextAllowedAt, hostUntil)) {
                count(counter, "blocked")
                throw RequestDeferredException(tr("Источник временно на паузе после ошибки или ограничения запросов", "This source is paused for now after an error or a request limit"))
            }
            if (host == "opendata.adsb.fi") {
                synchronized(fiLock) {
                    val wait = nextFi - android.os.SystemClock.elapsedRealtime()
                    if (wait > 0) android.os.SystemClock.sleep(wait)
                    nextFi = android.os.SystemClock.elapsedRealtime() + 1_000L
                }
            }
            if (host == "api.adsb.lol") synchronized(lolLock) {
                val day = now / 86_400_000L
                val used = if (prefs.getLong("lol_day", -1L) == day) prefs.getInt("lol_used", 0) else 0
                if (used >= 500) {
                    count(counter, "blocked")
                    throw RequestDeferredException("adsb.lol HTTP 429")
                }
                prefs.edit { putLong("lol_day", day); putInt("lol_used", used + 1) }
            }
            if (oag != null && !reserveOag(oag, providerKey, now)) {
                count(counter, "blocked")
                throw RequestDeferredException(tr("Исчерпана бесплатная квота", "The free quota is used up") + " · " + oag.label)
            }
            prefs.edit { putString(stateKey, gson.toJson(previous.copy(attemptedAt = now))) }
            count(counter, "network")
            val response = try {
                chain.proceed(request)
            } catch (error: IOException) {
                recordNetworkFailure(stateKey, previous, now)
                throw error
            }
            if (host == AERODATABOX_HOST && request.url.pathSegments.let {
                    it.size == 4 && it[0] == "flights" && (it[1] == "number" || it[1] == "airports")
                }
            ) {
                val apiKey = response.request.header("X-RapidAPI-Key").orEmpty()
                recordAeroDataBoxQuota(apiKey, response, System.currentTimeMillis())
            }
            if (host == "opensky-network.org") {
                response.header("X-Rate-Limit-Remaining")?.trim()?.toIntOrNull()?.takeIf { it >= 0 }?.let { rem ->
                    prefs.edit {
                        putInt("opensky_remaining", rem)
                        putLong("opensky_remaining_at", System.currentTimeMillis())
                    }
                }
            }
            val code = response.code
            if (code == 429 || code == 401 || code == 403 || code >= 500) {
                val failures = previous.failures + 1
                val until = now + RequestBackoff.delayMillis(code, response.header("Retry-After"), failures, now)
                prefs.edit {
                    putString(stateKey, gson.toJson(previous.copy(attemptedAt = now, failures = failures, nextAllowedAt = until)))
                    if (code in setOf(401, 403, 429)) putLong(hostKey, until)
                }
            } else {
                prefs.edit { putString(stateKey, gson.toJson(RequestAttemptState(now, if (response.isSuccessful) now else previous.succeededAt))) }
            }
            val body = response.body?.let { original ->
                object : ResponseBody() {
                    private val guardedSource = object : ForwardingSource(original.source()) {
                        override fun read(sink: Buffer, byteCount: Long): Long = try {
                            super.read(sink, byteCount)
                        } catch (error: IOException) {
                            runCatching { close() }
                            recordNetworkFailure(stateKey, previous, now)
                            throw error
                        }
                    }.buffer()
                    override fun contentType() = original.contentType()
                    override fun contentLength() = original.contentLength()
                    override fun source() = guardedSource
                }
            }
            val guardedResponse = response.newBuilder().body(body).build()
            // ADS-B ages are relative to the original snapshot. Never replay a live
            // response (including an empty list) with a newly computed timestamp.
            if (host == "api.adsb.lol" || host == "opendata.adsb.fi") return guardedResponse
            if ((response.isSuccessful || code == 404) && body != null && !body.source().request(1_048_577)) {
                val bytes = body.bytes()
                val ttl = when {
                    host.contains("airplanes") -> 60_000L
                    host == "api.planespotters.net" -> 3_600_000L
                    host == "commons.wikimedia.org" || host.contains("planespotters") || host.contains("airfleets") || request.url.encodedPath.startsWith("/aircrafts/") -> 86_400_000L
                    host == AERODATABOX_HOST && request.url.encodedPath.startsWith("/flights/number/") -> 30_000L
                    else -> 120_000L
                }
                val rebuilt = guardedResponse.newBuilder().body(bytes.toResponseBody(body.contentType())).build()
                cache.put(key, CachedResponse(rebuilt, bytes, now, ttl))
                return rebuilt
            }
            return guardedResponse
        }
    }

    private fun reserveOag(product: OagProduct, key: String, now: Long): Boolean = synchronized(oagLock) {
        val quotaKey = "oag_flight_info_" + digest(key)
        val cutoff = now - 30L * 86_400_000L
        val active = prefs.getString(quotaKey, "").orEmpty().split(',')
            .mapNotNull(String::toLongOrNull).filter { it > cutoff }
        active.size < product.monthly && prefs.edit().putString(quotaKey, (active + now).joinToString(",")).commit()
    }

    private fun recordNetworkFailure(key: String, previous: RequestAttemptState, now: Long) {
        val failures = previous.failures + 1
        prefs.edit { putString(key, gson.toJson(previous.copy(
            attemptedAt = now, failures = failures,
            nextAllowedAt = now + RequestBackoff.delayMillis(null, null, failures, now),
        ))) }
    }

    private fun recordAeroDataBoxQuota(apiKey: String, response: Response, now: Long) {
        if (apiKey.isBlank()) return
        val observation = ProviderQuotaObservation.fromHeaders(
            response.header("X-RapidAPI-API-Units-Limit"),
            response.header("X-RapidAPI-API-Units-Remaining"),
            now,
        ) ?: ProviderQuotaObservation.fromHeaders(
            response.header("X-RapidAPI-Requests-Limit"),
            response.header("X-RapidAPI-Requests-Remaining"),
            now,
        ) ?: ProviderQuotaObservation.fromHeaders(
            response.header("X-RateLimit-Requests-Limit"),
            response.header("X-RateLimit-Requests-Remaining"),
            now,
        ) ?: return
        prefs.edit { putString(quotaKey(apiKey), gson.toJson(observation)) }
    }

    fun aeroDataBoxQuota(apiKey: String, now: Long): ProviderQuota {
        return aeroDataBoxObservation(apiKey)?.level(now) ?: ProviderQuota.UNKNOWN
    }

    /** Последний остаток лимита, который сообщил AeroDataBox. */
    fun aeroDataBoxObservation(apiKey: String): ProviderQuotaObservation? {
        if (apiKey.isBlank()) return null
        return prefs.getString(quotaKey(apiKey), null)?.let { value ->
            runCatching { gson.fromJson(value, ProviderQuotaObservation::class.java) }.getOrNull()
        }
    }

    fun skyPause() = prefs.getLong("sky_pause", 0L).takeIf { it > System.currentTimeMillis() }

    fun statusPause(rapid: String, oag: String, now: Long): Long? {
        val quota = prefs.getString(quotaKey(rapid), null)?.let {
            runCatching { gson.fromJson(it, ProviderQuotaObservation::class.java) }.getOrNull()
        }
        val exhausted = quota?.takeIf { it.level(now) == ProviderQuota.EXHAUSTED }?.observedAt?.plus(21_600_000L)
        val oagCalls = prefs.getString("oag_flight_info_" + digest(oag), "").orEmpty().split(',')
            .mapNotNull(String::toLongOrNull).filter { it > now - 30L * 86_400_000L }
        return listOfNotNull(
            if (rapid.isNotBlank()) maxOf(exhausted ?: 0L, prefs.getLong("host_" + digest(AERODATABOX_HOST + rapid), 0L)) else null,
            if (oag.isNotBlank()) maxOf(prefs.getLong("host_" + digest(OAG_HOST + oag), 0L),
                if (oagCalls.size >= 1000) oagCalls.min() + 30L * 86_400_000L else 0L) else null
        ).filter { it > now }.minOrNull()
    }

    private fun quotaKey(apiKey: String) = "quota_aerodatabox_" + digest(apiKey)

    fun proxyPause(kind: String) = prefs.getLong("proxy_pause_$kind", 0L).takeIf { it > System.currentTimeMillis() }

    fun proxyRequest(kind: String, chain: Interceptor.Chain): Response {
        if (proxyPause(kind) != null) {
            count(kind, "blocked")
            throw RequestDeferredException("HTTP 429")
        }
        recordExternalRequest(kind)
        return chain.proceed(chain.request()).also { response ->
            if (response.code == 429) {
                val now = System.currentTimeMillis()
                val until = now + RequestBackoff.delayMillis(429, response.header("X-Rate-Limit-Retry-After-Seconds") ?: response.header("Retry-After"), 1, now)
                prefs.edit { putLong("proxy_pause_$kind", until) }
            }
        }
    }

    fun recordExternalRequest(host: String) { count(host, "network") }

    private fun count(host: String, kind: String) = synchronized(counterLock) {
        val nowMs = System.currentTimeMillis()
        val day = nowMs / 86_400_000L
        val month = java.time.Instant.ofEpochMilli(nowMs).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString().take(7)
        prefs.edit {
            val sameDay = prefs.getLong("counter_day", -1) == day
            if (!sameDay) {
                sources.keys.forEach { source ->
                    listOf("network", "cache", "blocked").forEach { putLong("$source:$it", 0) }
                }
                putLong("counter_day", day)
            }
            val key = "$host:$kind"
            putLong(key, if (sameDay) prefs.getLong(key, 0) + 1 else 1)

            if (kind == "network") {
                val sameMonth = prefs.getString("counter_month", null) == month
                if (!sameMonth) {
                    defaultQuotas.forEach { q -> putLong("month:${q.key}", 0) }
                    putLong("month:$host", 0)
                    putString("counter_month", month)
                }
                val mKey = "month:$host"
                putLong(mKey, if (sameMonth) prefs.getLong(mKey, 0) + 1 else 1)
            }
        }
    }

    private fun billingPeriodKey(nowMs: Long, isDaily: Boolean, resetDay: Int?): String {
        val date = java.time.Instant.ofEpochMilli(nowMs).atZone(java.time.ZoneOffset.UTC).toLocalDate()
        if (isDaily) return date.toString()
        val rDay = resetDay?.coerceIn(1, 28) ?: 1
        val cycleDate = if (date.dayOfMonth < rDay) date.minusMonths(1) else date
        return "${cycleDate.year}-${"%02d".format(cycleDate.monthValue)}-d$rDay"
    }

    internal fun monthlyQuotaRows(): List<SourceQuotaRow> = synchronized(counterLock) {
        val nowMs = System.currentTimeMillis()
        val day = nowMs / 86_400_000L
        val month = java.time.Instant.ofEpochMilli(nowMs).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString().take(7)
        val sameDay = prefs.getLong("counter_day", -1) == day
        val sameMonth = prefs.getString("counter_month", null) == month
        val openSkyRem = prefs.getInt("opensky_remaining", -1)
            .takeIf { it >= 0 && prefs.getLong("opensky_remaining_at", 0L) / 86_400_000L == day }
        defaultQuotas
            .filter { q -> !Edition.play || absentInPlay.none { it in q.key } }
            .map { q ->
                val resetDay = if (q.isDaily) null else prefs.getInt("reset_day:${q.key}", -1).takeIf { it in 1..28 }
                val periodKey = billingPeriodKey(nowMs, q.isDaily, resetDay)
                val rawUsed = if (q.isDaily) {
                    if (sameDay) q.hosts.sumOf { prefs.getLong("$it:network", 0) } else 0L
                } else {
                    if (sameMonth) q.hosts.sumOf { prefs.getLong("month:$it", 0) } else 0L
                }
                val offset = if (prefs.getString("used_offset_period:${q.key}", null) == periodKey) {
                    prefs.getLong("used_offset:${q.key}", 0L).coerceAtLeast(0L)
                } else 0L
                val custom = prefs.getInt("custom_limit:${q.key}", -1).takeIf { it > 0 }
                val limit = custom ?: q.defaultLimit
                val srvRem = if (q.key == "opensky_states") openSkyRem else null
                val used = if (srvRem != null) {
                    (limit - srvRem).coerceAtLeast(0).toLong()
                } else {
                    rawUsed + offset
                }
                SourceQuotaRow(
                    key = q.key,
                    label = q.label(),
                    used = used,
                    limit = limit,
                    customLimit = custom,
                    isDaily = q.isDaily,
                    resetDay = resetDay,
                    serverRemaining = srvRem,
                )
            }
    }

    internal fun setCustomQuotaLimit(key: String, limit: Int?) = setQuotaSettings(key, limit, null, null)

    internal fun setQuotaSettings(key: String, limit: Int?, usedNow: Int?, resetDay: Int?) = synchronized(counterLock) {
        val q = defaultQuotas.firstOrNull { it.key == key }
        val nowMs = System.currentTimeMillis()
        val day = nowMs / 86_400_000L
        val month = java.time.Instant.ofEpochMilli(nowMs).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString().take(7)
        val sameDay = prefs.getLong("counter_day", -1) == day
        val sameMonth = prefs.getString("counter_month", null) == month
        val rawUsed = if (q == null) 0L else if (q.isDaily) {
            if (sameDay) q.hosts.sumOf { prefs.getLong("$it:network", 0) } else 0L
        } else {
            if (sameMonth) q.hosts.sumOf { prefs.getLong("month:$it", 0) } else 0L
        }
        val cleanResetDay = if (q?.isDaily == true) null else resetDay?.takeIf { it in 1..28 }
        val periodKey = billingPeriodKey(nowMs, q?.isDaily == true, cleanResetDay)
        prefs.edit {
            if (limit != null && limit > 0) putInt("custom_limit:$key", limit)
            else remove("custom_limit:$key")
            if (cleanResetDay != null && cleanResetDay > 1) putInt("reset_day:$key", cleanResetDay)
            else remove("reset_day:$key")
            if (usedNow != null && usedNow >= 0) {
                putLong("used_offset:$key", (usedNow.toLong() - rawUsed).coerceAtLeast(0L))
                putString("used_offset_period:$key", periodKey)
            } else if (limit == null && resetDay == null) {
                remove("used_offset:$key")
                remove("used_offset_period:$key")
            }
        }
    }

    fun summary(): String = synchronized(counterLock) {
        if (prefs.getLong("counter_day", -1) != System.currentTimeMillis() / 86_400_000L) return tr("Сегодня запросов ещё нет", "No requests yet today")
        visibleSources.entries.joinToString("\n") { (host, label) ->
            usageLine(prefs, label, host)
        }
    }

    fun positioningSummary(): String = synchronized(counterLock) {
        if (prefs.getLong("counter_day", -1) != System.currentTimeMillis() / 86_400_000L) return tr("Сегодня запросов позиционирования ещё нет", "No position requests yet today")
        visibleSources.entries.filter { (host, _) -> host in positioningSources }.joinToString("\n") { (host, label) ->
            usageLine(prefs, label, host)
        }
    }

    private data class CachedResponse(val response: Response, val bytes: ByteArray, val at: Long, val ttl: Long)
    companion object {
        private val fiLock = Any()
        private var nextFi = 0L
        private val lolLock = Any()
        private val locks = Array(64) { Any() }
        private val counterLock = Any()
        private val oagLock = Any()
        private const val OAG_HOST = "api.oag.com"

        /** Бесплатные лимиты OAG за 30 дней на 24.12.2026, developers.oag.com. */
        private enum class OagProduct(val counter: String, val label: String, val monthly: Int, val keyPrefix: String) {
            FLIGHT_INFO(OAG_HOST, "OAG Flight Info", 1000, ""),
            CONNECTIONS("oag_connections", OAG_CONNECTIONS_SOURCE, 1000, "connections:"),
            MASTER_DATA("oag_master", OAG_MASTER_SOURCE, 100, "master:");

            companion object {
                fun of(path: String): OagProduct = when (path.trim('/').substringBefore('/')) {
                    "flight-connections" -> CONNECTIONS
                    "carriers", "locations", "equipment" -> MASTER_DATA
                    else -> FLIGHT_INFO
                }
            }
        }
        private val cache = Collections.synchronizedMap(
            object : LinkedHashMap<String, CachedResponse>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedResponse>?): Boolean =
                    size > 32
            }
        )
        private const val AERODATABOX_HOST = "aerodatabox.p.rapidapi.com"
        private data class QuotaSpec(
            val key: String,
            val hosts: List<String>,
            val defaultLimit: Int,
            val isDaily: Boolean,
            val label: () -> String,
        )
        private val defaultQuotas = listOf(
            QuotaSpec(OAG_HOST, listOf(OAG_HOST), 1000, false) { "OAG Flight Info" },
            QuotaSpec("oag_connections", listOf("oag_connections"), 1000, false) { OAG_CONNECTIONS_SOURCE },
            QuotaSpec("oag_master", listOf("oag_master"), 100, false) { OAG_MASTER_SOURCE },
            QuotaSpec(AERODATABOX_HOST, listOf(AERODATABOX_HOST), 400, false) { "AeroDataBox" },
            QuotaSpec("api.aviationstack.com", listOf("api.aviationstack.com"), 100, false) { "AviationStack" },
            QuotaSpec("variflight_search", listOf("variflight_search", "variflight_proxy"), 100, false) { "VariFlight MCP" },
            QuotaSpec("api.rasp.yandex-net.ru", listOf("api.rasp.yandex-net.ru", "api.rasp.yandex.net"), 500, true) { tr("Яндекс Расписания", "Yandex Schedules") },
            QuotaSpec("opensky_states", listOf("opensky_states", "opensky_tracks", "opensky_flights"), 4000, true) { "OpenSky Network" },
        )
        private val positioningSources = setOf(
            "api.airplanes.live",
            "api.adsb.lol",
            "opendata.adsb.fi",
            "opensky_tracks",
            "opensky_states",
            "opensky_flights",
            "opensky_oauth",
            SkyGuardRepository.OPEN_SKY_STATISTICS,
            "opensky_health",
        )
        private val absentInPlay = listOf("oag_status", "opensky_health", SkyGuardRepository.OPEN_SKY_STATISTICS, "variflight", "board_proxy", "www.planespotters", "airfleets")
        /** Источники, которых в этой версии приложения нет, в статистике не показываются. */
        private val visibleSources: Map<String, String> get() =
            if (Edition.play) sources.filterKeys { host -> absentInPlay.none { it in host } } else sources
        private fun usageLine(prefs: android.content.SharedPreferences, label: String, host: String): String {
            val network = prefs.getLong("$host:network", 0)
            val cache = prefs.getLong("$host:cache", 0)
            val blocked = prefs.getLong("$host:blocked", 0)
            return tr("%1\$s — сеть %2\$s, кэш %3\$s, пауза %4\$s", "%1\$s: network %2\$s, cache %3\$s, paused %4\$s").format(java.util.Locale.ROOT, label, network, cache, blocked)
        }
        private val sources: Map<String, String> get() = linkedMapOf(
            AERODATABOX_HOST to "AeroDataBox",
            OAG_HOST to "OAG Flight Info",
            "oag_connections" to OAG_CONNECTIONS_SOURCE,
            "oag_master" to OAG_MASTER_SOURCE,
            "api.rasp.yandex.net" to tr("Яндекс", "Yandex"),
            "api.rasp.yandex-net.ru" to tr("Яндекс", "Yandex"),
            "api.airplanes.live" to "airplanes.live",
            "variflight_search" to tr("VariFlight: поиск через прокси", "VariFlight: search via proxy"),
            "variflight_status" to tr("VariFlight: обновление карточки через прокси", "VariFlight: card refresh via proxy"),
            "board_proxy" to tr("Табло · Docker", "Boards · Docker"),
            "oag_status" to tr("OAG Flight Info: статус через прокси", "OAG Flight Info: status via proxy"),
            "variflight_health" to tr("VariFlight: проверка подключения", "VariFlight: connection check"),
            "opensky_tracks" to tr("OpenSky · история траектории", "OpenSky · track history"),
            "opensky_states" to "OpenSky · API /states",
            "opensky_flights" to "OpenSky · API /flights",
            "opensky_oauth" to "OpenSky · OAuth",
            SkyGuardRepository.OPEN_SKY_STATISTICS to "OpenSky · Docker",
            "opensky_health" to "OpenSky · Docker /health",
            "api.adsb.lol" to "adsb.lol",
            "opendata.adsb.fi" to "adsb.fi",
            "airport-data.com" to tr("Airport-Data · фото", "Airport-Data · photos"),
            "commons.wikimedia.org" to "Wikimedia Commons",
            "api.planespotters.net" to "Planespotters Photo",
            "www.planespotters.net" to "Planespotters Registry",
            "www.airfleets.fr" to "Airfleets FR",
            "www.airfleets.es" to "Airfleets ES",
            "aviationweather.gov" to "METAR",
            "api.open-meteo.com" to "Open-Meteo",
            "t.me" to tr("Росавиация", "Rosaviatsia"),
        )
        private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

internal fun skyRequestType(host: String, path: String): String? = when {
    host == "auth.opensky-network.org" && path.endsWith("/token") -> "opensky_oauth"
    host == "opensky-network.org" && path.startsWith("/api/states/") -> "opensky_states"
    host == "opensky-network.org" && path.startsWith("/api/tracks/") -> "opensky_tracks"
    host == "opensky-network.org" && path.startsWith("/api/flights/") -> "opensky_flights"
    else -> null
}
