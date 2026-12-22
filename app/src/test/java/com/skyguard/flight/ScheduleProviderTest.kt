package com.skyguard.flight

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class ScheduleProviderTest {
    private var clock = 0L
    private var calls = 0
    private val date = "2026-10-25"
    private val api = Retrofit.Builder().baseUrl("https://example.invalid/")
        .addConverterFactory(GsonConverterFactory.create()).build().create(YandexSchedulesApi::class.java)

    private fun provider(reply: () -> Fetch<YandexSearchResponse>) = YandexScheduleProvider(
        "fixture", api, request = { calls++; reply() }, message = { "error" }, now = { clock },
    )

    @Test fun boardPaginationAndRetry() = runBlocking {
        var offset = 0
        val source = provider {
            Fetch(YandexSearchResponse(schedule = listOf(YandexSegmentDto(thread = YandexThreadDto(number = "TK1"))),
                pagination = YandexPaginationDto(2, offset)), receivedAt = 123L)
        }
        val first = source.board("led", date, true, 0)
        assertEquals(ScheduleOutcome.PartialPage, first.outcome)
        assertEquals(1, first.value?.nextOffset)
        assertEquals(ScheduleOutcome.Failure, source.board("LED", date, true, 1).outcome)
        offset = 1
        val last = source.board("LED", date, true, 1)
        assertEquals(ScheduleOutcome.Supported, last.outcome)
        assertNull(last.value?.nextOffset)
        assertEquals(first, source.board("LED", date, true, 0))
        assertEquals(3, calls)
    }

    @Test fun pauseIsScopedAndExpires() = runBlocking {
        var code = 429
        val source = provider { Fetch(null, "error", code) }
        assertEquals(ScheduleOutcome.RateLimited, source.board("LED", date, true, 0).outcome)
        code = 204
        assertEquals(ScheduleOutcome.RateLimited, source.board("LED", date, true, 0, true).outcome)
        assertEquals(ScheduleOutcome.EmptyConfirmed, source.board("LED", date, false, 0).outcome)
        assertEquals(ScheduleOutcome.EmptyConfirmed, source.route("IST", "LED", date).outcome)
        clock = 60_000
        assertEquals(ScheduleOutcome.EmptyConfirmed, source.board("LED", date, true, 0).outcome)
        assertEquals(4, calls)
    }

    @Test fun routeUsesLocalDepartureDateAndRejectsConflictingCodes() = runBlocking {
        val flight = YandexSegmentDto(thread = YandexThreadDto(number = "TK1"),
            from = YandexStationDto(codes = mapOf("iata" to "IST")),
            to = YandexStationDto(codes = mapOf("iata" to "LED")),
            departure = "2026-10-25T00:05:00+03:00", arrival = "2026-10-25T03:10:00+03:00")
        val conflict = flight.copy(from = YandexStationDto(codes = mapOf("iata" to "IST", "icao" to "LTFJ")))
        val source = provider { Fetch(YandexSearchResponse(segments = listOf(
            flight, conflict, flight.copy(departure = "2026-10-24T23:59:00+03:00")))) }
        assertEquals(listOf(flight), source.route("IST", "LED", date).value)
        assertEquals(listOf(flight), source.route("LTFM", "LED", date).value)
        assertEquals(ScheduleOutcome.Unsupported, source.route("Istanbul", "LED", date).outcome)
        assertEquals(1, calls)
    }

    @Test fun timeoutAndAuthorizationAreDistinct() = runBlocking {
        var status = 504
        val source = provider { Fetch(null, "error", status) }
        assertEquals(ScheduleOutcome.Timeout, source.board("LED", date, true, 0).outcome)
        status = 403
        clock = 5000
        assertEquals(ScheduleOutcome.AuthOrQuotaError, source.board("LED", date, true, 0).outcome)
    }

    @Test fun concurrentRequestsShareOneLoad() = runBlocking {
        val requests = ScheduleRequests<String, Int> { clock }
        val ready = CompletableDeferred<Unit>()
        val jobs = List(3) {
            async(start = CoroutineStart.UNDISPATCHED) {
                requests.get("same") { calls++; ready.await(); ScheduleResult(ScheduleOutcome.Supported, 42) }
            }
        }
        ready.complete(Unit)
        jobs.forEach { assertEquals(42, it.await().value) }
        assertEquals(1, calls)
    }

    @Test fun waiterCanRetryAfterOwnerLeaves() = runBlocking {
        val requests = ScheduleRequests<String, Int> { clock }
        val owner = async(start = CoroutineStart.UNDISPATCHED) { requests.get("key") { awaitCancellation() } }
        val waiter = async(start = CoroutineStart.UNDISPATCHED) {
            requests.get("key") { ScheduleResult(ScheduleOutcome.Supported, 7) }
        }
        owner.cancelAndJoin()
        assertEquals(7, waiter.await().value)
    }
}
