package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test

class Release322Test {
    private val start = java.time.Instant.parse("2026-12-18T09:00:00Z").toEpochMilli()
    private val flight = TrackedFlight("flight", "TK1", status = FlightStatus.EN_ROUTE,
        departure = FlightEndpoint(lat = 0.0, lon = 0.0, actualUtc = "2026-12-18T09:00:00Z"),
        arrival = FlightEndpoint(lat = 0.0, lon = 10.0, scheduledUtc = "2026-12-18T11:00:00Z"))

    @Test fun realAndOfflineDistanceAreDistinct() {
        val now = start + 3600000L
        val estimate = flight.journeyRemaining(now)!!
        assertEquals(60, estimate.minutes)
        assertTrue(estimate.estimated)
        assertTrue(estimate.km!! in 555..557)
        val located = flight.copy(live = LiveTelemetry(0.0, 9.0, source = OPEN_SKY_SOURCE, fetchedAt = now))
        assertFalse(located.journeyRemaining(now)!!.estimated)
        assertTrue(located.journeyRemaining(now)!!.km!! in 110..112)
        assertTrue(located.journeyRemaining(now + 3_600_001L)!!.estimated)
        assertNull(flight.journeyRemaining(start + 7200000)!!.minutes)
        assertNull(flight.journeyRemaining(start + 7200000)!!.km)
        assertNull(flight.copy(status = FlightStatus.ARRIVED).journeyRemaining(now))
        assertNull(flight.copy(status = FlightStatus.CANCELED).journeyRemaining(now))
    }

    @Test fun manualDockerOnlyAndNoSilentCredentialFallback() {
        val base = ApiKeys("", "", openSkyProxyUrl = "https://docker.lan", openSkyProxyToken = "x".repeat(32))
        assertEquals(SkyChannel.PUBLIC, base.skyChannel)
        assertEquals(SkyChannel.INVALID, base.copy(openSkyClientId = "client").skyChannel)
        val personal = base.copy(openSkyClientId = "client", openSkyClientSecret = "test")
        assertEquals(SkyChannel.PERSONAL, personal.skyChannel)
        assertEquals(SkyChannel.PROXY, personal.copy(openSkyUseProxy = true).skyChannel)
        assertEquals(SkyChannel.INVALID, personal.copy(openSkyUseProxy = true, openSkyProxyToken = "").skyChannel)
    }

    @Test fun normalizesHexWithoutLosingZerosAndSeparatesFailures() {
        assertEquals("001a2b", " 0x001A2B ".openSkyHex())
        assertEquals("151dc2", "151DC2".openSkyHex())
        assertNull("xyzxyz".openSkyHex())
        assertNull("1234567".openSkyHex())
        assertEquals("empty", skyError(200))
        assertEquals("network", skyError(null))
        assertEquals("auth", skyError(401))
        assertEquals("quota", skyError(429))
    }

    @Test fun oneAlertForMultipleChangesKeepsEachFlightAndRoute() {
        val gate = FlightChange("one", FlightChange.Kind.GATE, "TK1 · Gate 4", "IST → TGD · 3 → 4")
        val status = FlightChange("one", FlightChange.Kind.STATUS, "TK1 · Boarding", "IST → TGD")
        val result = flightAlertSummaries(listOf(status, gate, gate, status.copy(flightId = "two")))
        assertEquals(2, result.size)
        val (title, body) = result.getValue("one")
        assertEquals(gate.title, title)
        assertEquals(1, Regex("IST → TGD").findAll(body).count())
        assertTrue(body.contains("3 → 4"))
        assertTrue(body.contains("Boarding"))
    }
}
