package com.skyguard.flight

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/** Сбои источников на тестовом сервере: настоящие запросы, паузы и разбор ответов, без обращения к чужим API. */
class StatusSourcesTest {
    private val oag = MockWebServer()
    private val aero = MockWebServer()
    private val preferences = RequestBudgetTest.MemoryPreferences()
    private val sources = StatusSources(api("https://api.oag.com/", oag), api("https://aerodatabox.p.rapidapi.com/", aero),
        ProviderCalls({}) { id, args -> "$id " + args.joinToString() })

    @After fun stop() {
        oag.shutdown()
        aero.shutdown()
    }

    /** Как в приложении: сначала учёт запросов и паузы по настоящему адресу, затем сеть. Подменён только сервер. */
    private inline fun <reified T> api(baseUrl: String, server: MockWebServer): T {
        val client = OkHttpClient.Builder()
            .addInterceptor(RequestBudgetInterceptor(preferences, RequestBudgetTest.MemoryPreferences()))
            .addInterceptor { chain ->
                val local = server.url("/")
                chain.proceed(chain.request().newBuilder().url(chain.request().url.newBuilder()
                    .scheme(local.scheme).host(local.host).port(local.port).build()).build())
            }
            .readTimeout(400, TimeUnit.MILLISECONDS).retryOnConnectionFailure(false).build()
        return Retrofit.Builder().baseUrl(baseUrl).client(client)
            .addConverterFactory(GsonConverterFactory.create()).build().create(T::class.java)
    }

    // Кеш ответов общий для всех тестов, поэтому у каждого теста свой номер рейса.
    private fun flight(number: Int) = TrackedFlight(
        id = "AF$number", flightNumber = "AF$number", date = "2026-12-24",
        departure = FlightEndpoint(iata = "CDG", scheduled = "2026-12-24T10:00", scheduledUtc = "2026-12-24T09:00:00Z", gate = "K41"),
        arrival = FlightEndpoint(iata = "JFK", scheduled = "2026-12-24T12:30", scheduledUtc = "2026-12-24T17:30:00Z"),
        status = FlightStatus.BOARDING, statusRaw = "Boarding", statusSource = "AeroDataBox", statusUpdatedAt = 1_000L,
        dataSource = "AeroDataBox", scheduleSource = "AeroDataBox",
    )

    private fun aeroRow(number: Int, status: String) = """[{"number":"AF $number","status":"$status","codeshareStatus":"IsOperator",
        "airline":{"name":"Air France","iata":"AF","icao":"AFR"},
        "departure":{"airport":{"iata":"CDG","icao":"LFPG"},"scheduledTime":{"utc":"2026-12-24 09:00Z","local":"2026-12-24 10:00+01:00"}},
        "arrival":{"airport":{"iata":"JFK","icao":"KJFK"},"scheduledTime":{"utc":"2026-12-24 17:30Z","local":"2026-12-24 12:30-05:00"}}}]"""

    private fun answer(code: Int, body: String = "{}") = MockResponse().setResponseCode(code)
        .setHeader("Content-Type", "application/json").setBody(body)

    private fun refresh(flight: TrackedFlight): TrackedFlight = runBlocking {
        val designator = requireNotNull(OagDesignator.from(flight.flightNumber))
        sources.refresh(
            flight = flight, number = flight.flightNumber, date = requireNotNull(flight.date), now = System.currentTimeMillis(),
            oagChannel = "OAG", oagConfigured = true, aeroConfigured = true,
            refreshStatus = true, preferYandex = false, reuseSchedule = false,
            askOag = { sources.askOag("oag-key", designator, it.date!!, "CDG", "JFK") },
            allowAero = { true }, pausedUntil = { null },
        )
    }

    private fun TrackedFlight.check(channel: String) = checks.orEmpty().single { it.channel == channel }

    @Test fun oagFailureIsCoveredByAeroDataBox() {
        oag.enqueue(answer(500))
        aero.enqueue(answer(200, aeroRow(7101, "Departed")))
        val result = refresh(flight(7101))
        assertEquals("AF7101", result.flightNumber)
        assertEquals("2026-12-24", result.date)
        assertEquals(listOf("CDG", "JFK"), listOf(result.departure?.iata, result.arrival?.iata))
        assertEquals(FlightStatus.fromAeroDataBox("Departed"), result.status)
        assertEquals("AeroDataBox", result.statusSource)
        assertNull(result.statusIssue)
        // Резерв виден в диагностике рядом с отказом OAG.
        assertEquals(500, result.check("OAG").code)
        assertEquals(1, result.check("AeroDataBox").accepted)
    }

    @Test fun rejectedKeyIsNamedAndNotRetried() {
        oag.enqueue(answer(401))
        aero.enqueue(answer(500))
        val first = refresh(flight(7102))
        assertEquals(SourceIssue.UNAVAILABLE, first.statusIssue)
        assertTrue(first.statusErrorDetail, first.statusErrorDetail.orEmpty().contains("OAG HTTP 401"))
        assertEquals(FlightStatus.BOARDING, first.status)
        refresh(first)
        // Отказ ключа относится ко всему источнику, поэтому и другой рейс запрос не отправляет.
        refresh(flight(7112))
        assertEquals(1, oag.requestCount)
    }

    @Test fun rateLimitPausesOnlyThatSourceForAsLongAsItAsks() {
        oag.enqueue(answer(429).setHeader("Retry-After", "7200"))
        aero.enqueue(answer(200, aeroRow(7103, "Departed")))
        aero.enqueue(answer(200, aeroRow(7113, "Departed")))
        val started = System.currentTimeMillis()
        assertEquals("AeroDataBox", refresh(flight(7103)).statusSource)
        val other = refresh(flight(7113))
        assertEquals(1, oag.requestCount)
        assertEquals(2, aero.requestCount)
        assertEquals(1, other.check("AeroDataBox").accepted)
        val pauses = preferences.all.filterKeys { it.startsWith("host_") }.values.map { it as Long }
        assertEquals(1, pauses.size)
        assertTrue(pauses.single() - started in 7_200_000L..7_260_000L)
    }

    @Test fun timeoutKeepsTheLastConfirmedData() {
        oag.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        aero.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val before = flight(7104)
        val result = refresh(before)
        assertEquals(SourceIssue.UNAVAILABLE, result.statusIssue)
        assertEquals(before.status, result.status)
        assertEquals(before.statusSource, result.statusSource)
        // Время ответа прежнее, новое только время попытки.
        assertEquals(before.statusUpdatedAt, result.statusUpdatedAt)
        assertNotNull(result.statusAttemptedAt)
        assertEquals(before.departure?.gate, result.departure?.gate)
        assertEquals(listOf(408, 408), listOf(result.check("OAG").code, result.check("AeroDataBox").code))
    }

    @Test fun emptyAnswersDoNotEraseConfirmedData() {
        oag.enqueue(answer(200, """{"data":[]}"""))
        aero.enqueue(answer(200, "[]"))
        val before = flight(7105)
        val result = refresh(before)
        assertEquals(SourceIssue.NO_DATA, result.statusIssue)
        assertEquals(before.status, result.status)
        assertEquals(before.statusUpdatedAt, result.statusUpdatedAt)
        assertEquals(before.departure?.gate, result.departure?.gate)
    }

    @Test fun anotherLegAndUnknownStatusDoNotEraseConfirmedData() {
        oag.enqueue(answer(200, """{"data":[]}"""))
        aero.enqueue(answer(200, aeroRow(7106, "Unknown")))
        val unknown = refresh(flight(7106))
        assertEquals(FlightStatus.BOARDING, unknown.status)
        assertEquals("K41", unknown.departure?.gate)
        oag.enqueue(answer(200, """{"data":[]}"""))
        aero.enqueue(answer(200, aeroRow(7107, "Arrived").replace("JFK", "BOS")))
        val otherLeg = refresh(flight(7107))
        assertEquals(FlightStatus.BOARDING, otherLeg.status)
        assertEquals("JFK", otherLeg.arrival?.iata)
        assertEquals(0, otherLeg.check("AeroDataBox").accepted)
    }
}
