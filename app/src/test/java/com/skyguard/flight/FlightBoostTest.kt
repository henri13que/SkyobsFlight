package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FlightBoostTest {
    @Test
    fun completeFreshFlightSkipsPaidCalls() {
        val now = Instant.parse("2026-12-23T10:00:00Z").toEpochMilli()
        val flight = TrackedFlight(
            id = "f1",
            flightNumber = "TK414",
            status = FlightStatus.BOARDING,
            statusUpdatedAt = now - 60_000L,
            departure = FlightEndpoint(iata = "VKO", gate = "12"),
            arrival = FlightEndpoint(iata = "IST"),
            aircraftReg = "TC-JOD",
            live = LiveTelemetry(lat = 55.6, lon = 37.2, onGround = false, source = "adsb.lol", fetchedAt = now - 30_000L),
        )
        val gaps = flightDataGaps(flight, now)
        assertFalse(gaps.any)
        assertFalse(gaps.needsScheduleOrStatus)
        assertFalse(gaps.needsLive)
    }

    @Test
    fun missingGateOrAircraftOrStaleStatusFlagsCascade() {
        val now = Instant.parse("2026-12-23T10:00:00Z").toEpochMilli()
        val flight = TrackedFlight(
            id = "f2",
            flightNumber = "VJ775",
            status = FlightStatus.EXPECTED,
            statusUpdatedAt = now - 20 * 60_000L,
            statusIssue = SourceIssue.UNAVAILABLE,
            departure = FlightEndpoint(iata = "HAN"),
            arrival = FlightEndpoint(iata = "CXR"),
        )
        val gaps = flightDataGaps(flight, now)
        assertTrue(gaps.needsStatus)
        assertTrue(gaps.needsGate)
        assertTrue(gaps.needsAircraft)
        assertTrue(gaps.needsLive)
    }

    @Test
    fun distantFlightAndKnownHexSkipUnnecessaryPaidFields() {
        val now = Instant.parse("2026-12-23T10:00:00Z").toEpochMilli()
        val distant = TrackedFlight(
            id = "f4",
            flightNumber = "TK414",
            status = FlightStatus.EXPECTED,
            statusUpdatedAt = now - 2 * 3_600_000L, // 2h ago is fresh for >48h distant flight
            departure = FlightEndpoint(iata = "VKO", scheduledUtc = "2026-12-27T10:00:00Z"),
            arrival = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-27T14:30:00Z"),
        )
        val distantGaps = flightDataGaps(distant, now)
        assertFalse(distantGaps.needsStatus)
        assertFalse(distantGaps.needsGate)
        assertFalse(distantGaps.needsAircraft)
        assertFalse(distantGaps.needsLive)
        assertFalse(distantGaps.any)

        val nearWithHex = TrackedFlight(
            id = "f5",
            flightNumber = "TK414",
            status = FlightStatus.EXPECTED,
            statusUpdatedAt = now - 60_000L,
            aircraftModeS = "4ba9c1",
            departure = FlightEndpoint(iata = "VKO", scheduledUtc = "2026-12-23T16:00:00Z"), // T-6h (>4h gate window)
            arrival = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-23T20:30:00Z"),
        )
        val nearGaps = flightDataGaps(nearWithHex, now)
        assertFalse(nearGaps.needsGate)
        assertFalse(nearGaps.needsAircraft)
        assertFalse(nearGaps.needsLive)
        assertFalse(nearGaps.any)
    }

    @Test
    fun postArrivalMissingBaggageBeltFlagsWithin35mWindowOnly() {
        val now = Instant.parse("2026-12-23T15:10:00Z").toEpochMilli()
        val justLanded = TrackedFlight(
            id = "f6",
            flightNumber = "TK414",
            status = FlightStatus.ARRIVED,
            departure = FlightEndpoint(iata = "VKO", scheduledUtc = "2026-12-23T10:00:00Z", actualUtc = "2026-12-23T10:05:00Z"),
            arrival = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-23T14:55:00Z", actualUtc = "2026-12-23T15:00:00Z"),
        )
        val activeBaggage = flightDataGaps(justLanded, now)
        assertTrue(activeBaggage.needsBaggage)
        assertTrue(activeBaggage.needsScheduleOrStatus)
        assertFalse(activeBaggage.needsLive)

        val expiredBaggage = flightDataGaps(justLanded, now + 40 * 60_000L)
        assertFalse(expiredBaggage.needsBaggage)
        assertFalse(expiredBaggage.any)
    }

    @Test
    fun diffBoostFieldsAndSummaryReportExactAdditions() {
        val before = TrackedFlight(
            id = "f3",
            flightNumber = "TK414",
            status = FlightStatus.EXPECTED,
            departure = FlightEndpoint(iata = "VKO"),
            arrival = FlightEndpoint(iata = "IST"),
        )
        val after = before.copy(
            status = FlightStatus.BOARDING,
            departure = FlightEndpoint(iata = "VKO", gate = "14"),
            aircraftReg = "TC-JOD",
        )
        val filled = diffBoostFields(before, after)
        assertEquals(listOf("статус", "выход", "борт"), filled)
        assertEquals(
            "OAG + VariFlight → обновлено: статус, выход, борт",
            BoostReport(listOf("OAG", "VariFlight"), filled).summary(),
        )
    }
}
