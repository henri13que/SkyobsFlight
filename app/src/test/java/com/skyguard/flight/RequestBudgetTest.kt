package com.skyguard.flight

import android.content.SharedPreferences
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okio.buffer
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class RequestBudgetTest {
    @Test fun actualSkyBalanceAndSeparateProviderCounters() {
        val budget = RequestBudgetInterceptor(MemoryPreferences(), MemoryPreferences())
        val http = OkHttpClient.Builder().addInterceptor(budget).addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").header("X-Rate-Limit-Remaining", "3996")
                .body("{}".toResponseBody()).build()
        }.build()
        http.newCall(Request.Builder().url("https://opensky-network.org/api/states/all").build()).execute().close()
        listOf("variflight_api", "variflight_mcp", "variflight_mcp", "variflight_status", "variflight_search", "variflight_health",
            "air-quality-api.open-meteo.com", "api.open-meteo.com").forEach(budget::recordExternalRequest)
        val rows = budget.monthlyQuotaRows().associateBy { it.key }
        assertEquals(4L, rows.getValue("opensky_states").used)
        assertEquals(2L, rows.getValue("variflight_mcp").used)
        assertEquals(1L, rows.getValue("variflight_api").used)
        if (!Edition.play) assertEquals(2L, rows.getValue("variflight_search").used)
        assertTrue("Open-Meteo · AQI" in budget.summary())
        budget.setQuotaSettings("variflight_api", 500, 23, 15)
        budget.recordExternalRequest("variflight_api")
        assertEquals(24L, budget.monthlyQuotaRows().first { it.key == "variflight_api" }.used)
    }

    @Test fun openSkyApiAndProxyHaveSeparateDailyCountsAndNoSharedCache() {
        val budget = RequestBudgetInterceptor(MemoryPreferences(), MemoryPreferences())
        val count = AtomicInteger()
        val http = client(budget, count)
        repeat(2) {
            http.newCall(Request.Builder().url("https://opensky-network.org/api/states/all?icao24=151dc2").build())
                .execute().close()
        }
        http.newCall(Request.Builder().url("https://auth.opensky-network.org/auth/realms/opensky-network/protocol/openid-connect/token")
            .post(okhttp3.FormBody.Builder().build()).build()).execute().close()
        http.newCall(Request.Builder().url("https://opensky-network.org/api/flights/arrival").build()).execute().close()
        budget.recordExternalRequest(SkyGuardRepository.OPEN_SKY_STATISTICS)
        val stats = budget.summary()
        assertEquals(4, count.get())
        assertTrue(stats.contains("OpenSky · API /states — сеть 2"))
        assertTrue(stats.contains("OpenSky · API /flights — сеть 1"))
        assertTrue(stats.contains("OpenSky · OAuth — сеть 1"))
        assertTrue(stats.contains("OpenSky · Docker — сеть 1"))
        assertFalse(stats.contains("151dc2"))
    }

    private fun client(budget: RequestBudgetInterceptor, requests: AtomicInteger, code: Int = 200) =
        OkHttpClient.Builder().addInterceptor(budget).addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("Test response").body("test payload".toResponseBody()).build()
        }.build()

    @Test fun separatesVariFlightHealthChecksFromActualFlightSearchesInDailyStatistics() {
        val prefs = MemoryPreferences()
        val budget = RequestBudgetInterceptor(prefs, MemoryPreferences())
        budget.recordExternalRequest("variflight_health")
        budget.recordExternalRequest("variflight_search")
        val stats = budget.summary()
        assertTrue(stats.contains("VariFlight: поиск через прокси"))
        assertTrue(stats.contains("VariFlight: проверка подключения"))
        assertTrue(stats.contains("сеть 1"))
    }

    @Test fun oagProductsHaveTheirOwnQuotaPauseAndCounter() {
        val budget = RequestBudgetInterceptor(MemoryPreferences(), MemoryPreferences())
        val count = AtomicInteger()
        fun get(http: OkHttpClient, path: String) = http.newCall(Request.Builder().url("https://api.oag.com/$path")
            .header("Subscription-Key", "same-key").build()).execute().close()
        val http = client(budget, count)
        repeat(100) { get(http, "carriers/?CarrierCode=$it") }
        assertThrows(RequestDeferredException::class.java) { get(http, "locations/?AirportCode=QQQ") }
        get(http, "flight-connections/?DepartureAirport=LED")
        // Отказ Connections не должен останавливать статусы рейсов.
        assertThrows(RequestDeferredException::class.java) {
            repeat(2) { get(client(budget, count, 401), "flight-connections/?DepartureAirport=AMS") }
        }
        get(http, "flight-instances/?CarrierCode=AF")
        assertEquals(103, count.get())
        val stats = budget.summary()
        assertTrue(stats, stats.contains("OAG Master Data — сеть 100"))
        assertTrue(stats, stats.contains("OAG Connections — сеть 2"))
        assertTrue(stats, stats.contains("OAG Flight Info — сеть 1"))
    }

    @Test fun concurrentRepositoryClientsShareOneResponse() {
        val prefs = MemoryPreferences()
        val credentials = MemoryPreferences()
        val requests = AtomicInteger()
        val clients = List(2) { client(RequestBudgetInterceptor(prefs, credentials), requests) }
        val request = Request.Builder().url("https://api.rasp.yandex.net/test/${UUID.randomUUID()}").build()
        val executor = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        try {
            val tasks = (0 until 8).map { index ->
                executor.submit(Callable {
                    start.await()
                    clients[index % 2].newCall(request).execute().use { it.body!!.string() }
                })
            }
            start.countDown()
            tasks.forEach { assertEquals("test payload", it.get(30, TimeUnit.SECONDS)) }
            assertEquals(1, requests.get())
            val stats = RequestBudgetInterceptor(prefs, credentials).summary()
            assertTrue(stats.contains("сеть 1"))
            assertTrue(stats.contains("кэш 7"))
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun readsAeroDataBoxBillingQuotaAfterAuthenticationAndKeepsItPerKey() {
        val prefs = MemoryPreferences()
        val credentials = MemoryPreferences()
        val key = UUID.randomUUID().toString()
        val client = OkHttpClient.Builder().addInterceptor(RequestBudgetInterceptor(prefs, credentials)).addInterceptor { chain ->
            val authenticated = chain.request().newBuilder().header("X-RapidAPI-Key", key).build()
            Response.Builder().request(authenticated).protocol(Protocol.HTTP_1_1)
                .code(200).message("Test response").body("[]".toResponseBody())
                .header("X-RapidAPI-Requests-Limit", "100")
                .header("X-RapidAPI-Requests-Remaining", "5")
                .header("X-RateLimit-Remaining", "0")
                .build()
        }.build()
        val request = Request.Builder().url("https://aerodatabox.p.rapidapi.com/flights/number/TK1/2026-12-08").build()
        client.newCall(request).execute().close()
        val restarted = RequestBudgetInterceptor(prefs, credentials)
        val now = System.currentTimeMillis()
        assertEquals(ProviderQuota.LOW, restarted.aeroDataBoxQuota(key, now))
        assertEquals(ProviderQuota.UNKNOWN, restarted.aeroDataBoxQuota("another-key", now))
    }

    @Test fun backoffSurvivesNewInterceptorAndProtectsOtherRequestsOn429() {
        val prefs = MemoryPreferences()
        val credentials = MemoryPreferences()
        val requests = AtomicInteger()
        val token = UUID.randomUUID().toString()
        val first = client(RequestBudgetInterceptor(prefs, credentials), requests, 429)
        val request = Request.Builder().url("https://aerodatabox.p.rapidapi.com/test/$token").build()
        first.newCall(request).execute().close()
        val afterRestart = client(RequestBudgetInterceptor(prefs, credentials), requests)
        try {
            afterRestart.newCall(request.newBuilder().url("https://aerodatabox.p.rapidapi.com/other/$token").build()).execute()
            fail("429 must pause other requests to the same provider")
        } catch (_: RequestDeferredException) {
            assertEquals(1, requests.get())
        }
    }

    @Test fun networkFailurePausesRepeatedRequest() {
        val prefs = MemoryPreferences()
        val credentials = MemoryPreferences()
        val requests = AtomicInteger()
        val budget = RequestBudgetInterceptor(prefs, credentials)
        val failing = OkHttpClient.Builder().addInterceptor(budget).addInterceptor {
            requests.incrementAndGet()
            throw java.io.IOException("Test network failure")
        }.build()
        val request = Request.Builder().url("https://api.airplanes.live/test/${UUID.randomUUID()}").build()
        try {
            failing.newCall(request).execute()
            fail("Expected network failure")
        } catch (_: java.io.IOException) { }
        try {
            client(RequestBudgetInterceptor(prefs, credentials), requests).newCall(request).execute()
            fail("Expected persistent cooldown")
        } catch (_: RequestDeferredException) {
            assertEquals(1, requests.get())
        }
    }

    @Test fun responseBodyFailureAlsoStartsPersistentBackoff() {
        val prefs = MemoryPreferences()
        val credentials = MemoryPreferences()
        val requests = AtomicInteger()
        val failing = OkHttpClient.Builder()
            .addInterceptor(RequestBudgetInterceptor(prefs, credentials))
            .addInterceptor { chain ->
                requests.incrementAndGet()
                val body = object : okhttp3.ResponseBody() {
                    override fun contentType(): okhttp3.MediaType? = null
                    override fun contentLength() = -1L
                    override fun source(): okio.BufferedSource =
                        object : okio.ForwardingSource(okio.Buffer()) {
                            override fun read(sink: okio.Buffer, byteCount: Long): Long =
                                throw java.io.IOException("Connection interrupted while reading")
                        }.buffer()
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(body).build()
            }.build()
        val request = Request.Builder().url("https://api.airplanes.live/test/${UUID.randomUUID()}").build()
        try {
            failing.newCall(request).execute().use { it.body!!.string() }
            fail("Expected interrupted body")
        } catch (_: java.io.IOException) { }
        try {
            client(RequestBudgetInterceptor(prefs, credentials), requests).newCall(request).execute()
            fail("Expected pause after interrupted body")
        } catch (_: RequestDeferredException) {
            assertEquals(1, requests.get())
        }
    }

    @Test fun variFlightMcpBudgetAtomicallyCapsConcurrentCallsAndStopsFallbackAndFailover() {
        val prefs = MemoryPreferences()
        val budget = RequestBudgetInterceptor(prefs, MemoryPreferences())
        budget.setQuotaSettings("variflight_mcp", limit = 2, usedNow = 0, resetDay = null)

        // 1. Concurrent multi-threaded reservations with limit=2 must grant strictly 2 slots
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val tasks = List(10) {
            pool.submit(Callable {
                start.await(5, TimeUnit.SECONDS)
                budget.tryReserveExternalRequest("variflight_mcp", isBillable = true)
            })
        }
        start.countDown()
        val granted = tasks.count { it.get(5, TimeUnit.SECONDS) }
        pool.shutdownNow()
        assertEquals(2, granted)
        assertFalse(budget.hasExternalBudget("variflight_mcp"))
        assertEquals(2L, budget.monthlyQuotaRows().first { it.key == "variflight_mcp" }.used)

        // 2. End-to-end VariFlightDirectClient with mock HTTP:
        //    - session initialize retry does NOT double-charge quota
        //    - exhausted quota stops key failover and stops lookupAircraftRotation second tool
        val prefs2 = MemoryPreferences()
        val budget2 = RequestBudgetInterceptor(prefs2, MemoryPreferences())
        budget2.setQuotaSettings("variflight_mcp", limit = 1, usedNow = 0, resetDay = null)
        val httpCalls = AtomicInteger(0)
        val mockHttp = OkHttpClient.Builder().addInterceptor { chain ->
            val callNum = httpCalls.incrementAndGet()
            val bodyStr = okio.Buffer().also { chain.request().body?.writeTo(it) }.readUtf8()
            when {
                bodyStr.contains("\"initialize\"") -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").header("Mcp-Session-Id", "sid-1")
                    .body("""{"jsonrpc":"2.0","id":0,"result":{"protocolVersion":"2025-03-26"}}""".toResponseBody()).build()
                bodyStr.contains("\"notifications/initialized\"") -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body("{}".toResponseBody()).build()
                callNum == 1 -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(400).message("Bad Request").body("""{"error":{"message":"session required"}}""".toResponseBody()).build()
                else -> Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK")
                    .body("""{"jsonrpc":"2.0","id":1,"result":{"structuredContent":{"data":[]}}}""".toResponseBody()).build()
            }
        }.build()

        val prevReserve = VariFlightDirectClient.reserveBudget
        val prevHttp = VariFlightDirectClient.httpClientOverride
        try {
            VariFlightDirectClient.reserveBudget = budget2::tryReserveExternalRequest
            VariFlightDirectClient.httpClientOverride = mockHttp
            val twoKeysCfg = VariFlightDirectConfig.universal("vf_usr_aaaaaaaaaaaaaaaa,vf_usr_bbbbbbbbbbbbbbbb")!!
            // lookupAircraftRotation has reg + flightNumber (2 tools) AND 2 keys:
            // with limit=1, 1st tool uses the 1 slot (even with session init retry -> still 1!),
            // and 2nd fallback tool + 2nd key MUST be blocked with 429 and 0 extra tool HTTP calls!
            val rot = kotlinx.coroutines.runBlocking {
                VariFlightDirectClient.lookupAircraftRotation(twoKeysCfg, "TC-JSK", "2027-01-02", flightNumber = "TK410")
            }
            assertEquals(429, rot.statusCode)
            assertEquals(1L, budget2.monthlyQuotaRows().first { it.key == "variflight_mcp" }.used)
            assertFalse(budget2.hasExternalBudget("variflight_mcp"))
            // Subsequent call with 0 remaining budget makes 0 HTTP calls
            val before = httpCalls.get()
            val blocked = kotlinx.coroutines.runBlocking {
                VariFlightDirectClient.lookupStatus(twoKeysCfg, "TK410", "2027-01-02", "VKO", "IST")
            }
            assertEquals(429, blocked.statusCode)
            assertEquals(before, httpCalls.get())
        } finally {
            VariFlightDirectClient.reserveBudget = prevReserve
            VariFlightDirectClient.httpClientOverride = prevHttp
        }
    }

    internal class MemoryPreferences : SharedPreferences {
        private val values = java.util.Collections.synchronizedMap(mutableMapOf<String, Any>())
        override fun getAll(): MutableMap<String, *> = synchronized(values) { values.toMutableMap() }
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false
            private fun put(key: String?, value: Any?): SharedPreferences.Editor {
                pending[requireNotNull(key)] = value
                return this
            }
            override fun putString(key: String?, value: String?) = put(key, value)
            override fun putLong(key: String?, value: Long) = put(key, value)
            override fun putInt(key: String?, value: Int) = put(key, value)
            override fun putFloat(key: String?, value: Float) = put(key, value)
            override fun putBoolean(key: String?, value: Boolean) = put(key, value)
            override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values?.toSet())
            override fun remove(key: String?) = put(key, null)
            override fun clear(): SharedPreferences.Editor { clearAll = true; return this }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() = synchronized(values) {
                if (clearAll) values.clear()
                pending.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
            }
        }
    }
}
