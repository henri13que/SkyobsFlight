package com.skyguard.flight

import kotlinx.coroutines.async
import org.junit.Test
import org.junit.Assert.*
import java.time.Instant

class Source325Test {
    private val now = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()
    private val schema = SkyRegistrySchema("model,status,registration,built,icao24,firstflightdate")
    @Test fun registryByName() {
        assertEquals("ABC123\tabcdef\t2015\tAir, Bus\t2016-01-01\tActive",
            schema.row("\"Air, Bus\",Active,ABC-123,2015,ABCDEF,2016-01-01"))
    }
    @Test fun hexWithoutYearAndAmbiguity() {
        val row = requireNotNull(schema.row(",,ABC-123,,ABCDEF,"))
        assertEquals("abcdef", uniqueRegistrationHex(sequenceOf(row), "ABC123"))
        assertNull(uniqueRegistrationHex(sequenceOf(row,row.replace("abcdef","abc123")), "ABC123"))
    }
    @Test fun utcAndFuture() {
        assertEquals(now, sourceUtc("2026-12-18 12:00:00",now))
        assertNull(sourceUtc("2026-12-18T12:01:00Z",now))
        assertNull(sourceUtc(null,now))
    }
    @Test fun landingFollowUpBounded() {
        val landed = TrackedFlight("a","SU123",status=FlightStatus.ARRIVED,touchdownUtc="2026-12-18T12:00:00Z")
        assertEquals(300000L, FlightPolling.intervalMillis(landed,now))
        assertEquals(300000L, FlightPolling.intervalMillis(landed,now+2_099_999L))
        assertNull(FlightPolling.intervalMillis(landed,now+2_100_000L))
        val landedNoTouchdown = TrackedFlight("b","SU123",status=FlightStatus.ARRIVED,statusSource="SkyLink",statusUpdatedAt=now)
        assertEquals(300000L, FlightPolling.intervalMillis(landedNoTouchdown,now+1_900_000L))
        assertNull(FlightPolling.intervalMillis(landedNoTouchdown,now+2_100_000L))
        val complete = landed.copy(atGateUtc="2026-12-18T12:19:00Z",
            arrival=FlightEndpoint(gate="A",baggageBelt="2"),statusUpdatedAt=now+1200000)
        assertNull(FlightPolling.intervalMillis(complete,now+1200000))
        assertTrue(complete.shouldArchiveAfterLanding(now+3600000))
    }
    @Test fun replacementClearsOldData() {
        val old = TrackedFlight("a","SU123",aircraftReg="RA-11111",aircraftPhotoUrl="https://example.test/a",aircraftModeS="aabbcc",photoIssue="403")
        val fresh = TrackedFlight("a","SU123",aircraftReg="RA-22222")
        val merged = SkyGuardRepository.mergeFresh(old,fresh)
        assertNull(merged.aircraftModeS)
        assertNull(merged.aircraftPhotoUrl)
        assertNull(merged.photoIssue)
    }
    @Test fun retryAfter() {
        assertEquals(7200000L,RequestBackoff.delayMillis(429,"7200",1,now))
    }

    @Test fun staleResponseIsNotLive() {
        val location = AdbLocationDto(10.0,12.0,reportedAtUtc="2026-12-18T11:40:00Z")
        assertNotNull(location.problem(now))
        assertNull(location.copy(reportedAtUtc="2026-12-18T11:59:59Z").problem(now))
        assertNotNull(location.copy(lat=91.0,reportedAtUtc="2026-12-18T11:59:59Z").problem(now))
    }

    @Test fun duplicatePendingRequestsShareOnlyInFlightResult() = kotlinx.coroutines.runBlocking {
        val requests = PendingRequests<Int>()
        var calls = 0
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val pair = List(2) { async(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            requests.get("abc") { calls++; gate.await(); calls }
        } }
        gate.complete(Unit)
        assertEquals(listOf(1,1),pair.map { it.await() })
        assertEquals(2,requests.get("abc") { ++calls })
    }
}
