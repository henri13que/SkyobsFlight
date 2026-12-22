package com.skyguard.flight

import org.junit.Test
import org.junit.Assert.*

class Release330Test {
    private val flight = TrackedFlight("1", "AF188", status = FlightStatus.EN_ROUTE,
        aircraftReg = "FHTYD", statusUpdatedAt = 200L, lastUpdated = 200L, statusSource = "OAG Flight Info",
        arrival = FlightEndpoint(baggageBelt = "7"), skyAttempt = SkyAttempt(200, "ok"),
        lastOpenSky = LiveTelemetry(40.0, 20.0, source = OPEN_SKY_SOURCE, fetchedAt = 200))

    @Test fun lateAircraftSwap() {
        val other = flight.copy(aircraftReg = "FHTYA", lastUpdated = 100, statusUpdatedAt = 100,
            arrival = FlightEndpoint(baggageBelt = "1"), lastOpenSky = null)
        val merged = SkyGuardRepository.mergeFresh(flight, other)
        assertEquals("FHTYD", merged.aircraftReg)
        assertEquals("7", merged.arrival?.baggageBelt)
        assertEquals(200L, merged.lastUpdated)
        assertEquals(flight.lastOpenSky, merged.lastOpenSky)
        assertNull(SkyGuardRepository.mergeFresh(flight, other.copy(statusUpdatedAt = 300)).lastOpenSky)
    }

    @Test fun independentClocks() {
        val other = flight.copy(skyAttempt = SkyAttempt(100, "old"), lastOpenSky = flight.lastOpenSky?.copy(fetchedAt = 300))
        val merged = SkyGuardRepository.mergeFresh(flight, other)
        assertEquals(300L, merged.lastOpenSky?.fetchedAt)
        assertEquals(200L, merged.skyAttempt?.time)
    }

    @Test fun channels() {
        val saved = ChannelCheck("a", 200, 200, 1, 1)
        val second = saved.copy(channel = "b", time = 150)
        assertEquals(listOf(second, saved), mergeChannelChecks(listOf(saved), listOf(saved.copy(time = 100), second)))
    }

    @Test fun confirmedOnly() {
        val done = flight.copy(status = FlightStatus.ARRIVED, departure = FlightEndpoint(actualUtc = "2026-01-01T23:00:00Z"),
            arrival = FlightEndpoint(actualUtc = "2026-01-02T01:00:00Z"))
        val rows = listOf(done, done, done.copy(id = "2", archivedByEstimate = true),
            done.copy(id = "3", status = FlightStatus.DIVERTED), done.copy(id = "4", status = FlightStatus.CANCELED))
        assertEquals(ArchiveTotals(1,0,0,120,1), archiveTotals(rows, Long.MAX_VALUE))
    }

    @Test fun hideCounters() {
        assertFalse(flight.showCheckIn(200))
        assertTrue(flight.copy(status = FlightStatus.CHECK_IN).showCheckIn(200))
    }
}
