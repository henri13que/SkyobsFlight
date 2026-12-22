package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class OpenSkyHistoryTest {
    private val loadedAt = Instant.parse("2026-12-07T05:00:00Z").toEpochMilli()
    private val firstSeen = Instant.parse("2026-12-06T21:40:00Z").epochSecond
    private val lastSeen = Instant.parse("2026-12-06T22:30:00Z").epochSecond

    @Test fun historyContainsOnlyTheRequestedObservedRouteAndCallsign() {
        val history = openSkyFlightHistory(
            observations = listOf(
                observation(callsign = " THY1085 "),
                observation(callsign = "THY1085", from = "LTFM"),
                observation(callsign = "THY9999"),
                observation(callsign = "THY1085", icao24 = "invalid"),
                observation(callsign = "THY1085", firstSeen = loadedAt / 1_000 + 1),
            ),
            expectedCallsign = "TK01085",
            departureIcao = "LYPG",
            arrivalIcao = "LTFM",
            routeKey = "TGD-IST",
            days = 30,
            loadedAt = loadedAt,
            departureTimeZone = "Europe/Podgorica",
        )

        assertEquals(1, history.total)
        assertEquals("2026-12-06", history.entries.single().date)
        assertEquals("TGD → IST", history.entries.single().route)
        assertNull(history.entries.single().status)
        assertNull(history.entries.single().depDelayMinutes)
        assertNull(history.entries.single().arrDelayMinutes)
        assertEquals(OPEN_SKY_HISTORY_SOURCE, history.source)
        assertTrue(history.partial == false)
    }

    @Test fun liveStateMatchesIataFlightNumberWhenStoredCallsignIsMissing() {
        val flight = TrackedFlight(
            id = "TK1085_2026-12-06_LYPG_LTFM",
            flightNumber = "TK1085",
            aircraftModeS = "abc123",
        )
        val state = OpenSkyProxyState(
            icao24 = "abc123",
            callsign = "THY1085",
            observedAt = loadedAt / 1_000,
            latitude = 42.0,
            longitude = 19.0,
        )

        assertNotNull(state.telemetryFor(flight, loadedAt))
        assertNull(state.copy(callsign = "THY9999").telemetryFor(flight, loadedAt))
    }

    @Test fun includesFlightWhoseDeparturePredatesWindowButArrivalIsInside() {
        val history = mapHistory(listOf(observation(
            firstSeen = Instant.parse("2026-11-06T23:00:00Z").epochSecond,
            lastSeen = Instant.parse("2026-11-07T01:00:00Z").epochSecond,
        )))

        assertEquals(1, history.total)
        assertEquals("2026-11-07", history.entries.single().date)
    }

    @Test fun sameDayFlightsAreNotCollapsedAndEmptyResultRemainsAnOpenSkyHistory() {
        val observations = listOf(
            observation(firstSeen = firstSeen, lastSeen = lastSeen),
            observation(firstSeen = firstSeen + 3_600, lastSeen = lastSeen + 3_600),
        )
        val history = mapHistory(observations)

        assertEquals(2, history.total)
        assertEquals(0, mapHistory(emptyList()).total)
        assertEquals(OPEN_SKY_HISTORY_SOURCE, mapHistory(emptyList()).source)
    }

    @Test fun thirtyDayArchiveUsesFifteenNonOverlappingTwoDayUtcWindows() {
        val windows = openSkyHistoryWindows(loadedAt, 30)
        val todayUtc = Instant.parse("2026-12-07T00:00:00Z").epochSecond

        assertEquals(15, windows.size)
        assertEquals(todayUtc - 30 * 86_400L, windows.first().begin)
        assertEquals(todayUtc - 1, windows.last().end)
        assertTrue(windows.all { it.end - it.begin < 2 * 86_400L })
        assertTrue(windows.zipWithNext().all { (first, next) -> first.end + 1 == next.begin })
        assertTrue(openSkyHistoryWindows(loadedAt, 0).isEmpty())
    }

    private fun mapHistory(observations: List<OpenSkyProxyHistoryFlight>) = openSkyFlightHistory(
        observations = observations,
        expectedCallsign = "THY1085",
        departureIcao = "LYPG",
        arrivalIcao = "LTFM",
        routeKey = "TGD-IST",
        days = 30,
        loadedAt = loadedAt,
        departureTimeZone = "Europe/Podgorica",
    )

    private fun observation(
        icao24: String = "abc123",
        callsign: String = "THY1085",
        from: String = "LYPG",
        to: String = "LTFM",
        firstSeen: Long = this.firstSeen,
        lastSeen: Long = this.lastSeen,
    ) = OpenSkyProxyHistoryFlight(icao24, callsign, from, to, firstSeen, lastSeen)
}