package com.skyguard.flight

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class AirportBoardTest {
    private val day = "2026-12-19"
    private val zone = "Europe/Moscow"
    private val now = Instant.parse("2026-12-18T21:35:47Z")
    private fun row(utc: String?, local: String? = null) = AdbFidsItemDto(number = "SU123",
        movement = AdbMovementDto(airport = AdbAirportDto(iata = "SVO"), scheduledTime = AdbTimeDto(utc, local)))
    private val early = row("2026-12-18T21:10:00Z")
    private val current = row(null, "2026-12-19T00:35:00")
    private val later = row("2026-12-18T21:36:00Z")

    @Test fun tracksAirportDayAndCurrentMinute() {
        assertEquals(1, initialBoardIndex(listOf(early, current, later), day, zone, now, false))
        assertEquals(1, initialBoardIndex(listOf(early, later), day, zone, now, false))
        assertEquals(0, initialBoardIndex(listOf(early, later), "2026-12-20", zone, now, false))
        assertEquals(0, initialBoardIndex(listOf(early, later), "2026-12-18", zone, now, false))
    }

    @Test fun waitsForNextPageAndHandlesEndOfDay() {
        assertNull(initialBoardIndex(emptyList(), day, zone, now, false))
        assertNull(initialBoardIndex(listOf(early), day, zone, now, true))
        assertEquals(1, initialBoardIndex(listOf(early, later), day, zone, now, true))
        assertEquals(1, initialBoardIndex(listOf(early, later, row(null)), day, zone, now.plusSeconds(300), false))
    }

    @Test fun offsetFallbackAndAmbiguousClock() {
        val next = row(null, "2026-12-19T00:36:00+03:00")
        assertEquals(1, initialBoardIndex(listOf(early, next), day, null, now, false))
        assertNull(row(null, "2026-10-25T02:30").boardInstant("Europe/Berlin"))
        assertEquals(0, initialBoardIndex(listOf(row(null)), day, null, now, false))
    }

    @Test fun addingTwoPreservesBothPagesTabAndFilter() {
        val airport = AirportMonitorState("LED", "ULLI", "Petersburg")
        val board = FidsState(airport, day, false, FidsDirectionState(listOf(later)),
            FidsDirectionState(listOf(early, current), nextOffset = 2, isLoading = true), "SVO")
        val one = TrackedFlight("a", "SU123")
        val two = TrackedFlight("b", "SU456")
        for (tab in listOf(AppTab.AIRPORTS, AppTab.SCHEDULE)) {
            val state = DashboardUiState(tab = tab, fids = board, selectedAirportForDetails = airport)
                .afterBoardAdd(listOf(one), "1", "ok")
                .afterBoardAdd(listOf(one, two), "2", "ok")
            assertEquals(board.copy(addedKeys = setOf("1", "2")), state.fids)
            assertEquals(tab, state.tab)
            assertEquals(airport, state.selectedAirportForDetails)
            assertEquals(listOf(one, two), state.flights)
        }
    }

    @Test fun existingArrivalMatchedByTimeAndDirection() {
        val saved = TrackedFlight("a", "SU123", departure = FlightEndpoint(iata = "SVO"),
            arrival = FlightEndpoint(iata = "LED", scheduledUtc = "2026-12-18T21:35:00Z"))
        assertTrue(current.isTrackedOnBoard(listOf(saved), "LED", false, zone))
        assertFalse(later.isTrackedOnBoard(listOf(saved), "LED", false, zone))
        assertFalse(current.isTrackedOnBoard(listOf(saved), "LED", true, zone))
        assertNotEquals(early.boardAddKey("LED", false, day), later.boardAddKey("LED", false, day))
    }

    @Test fun lateResultDoesNotReopenDismissedBoard() {
        val state = DashboardUiState(tab = AppTab.STATS).afterBoardAdd(listOf(TrackedFlight("a", "SU123")), "1", "ok")
        assertNull(state.fids.airport)
        assertEquals(AppTab.STATS, state.tab)
        assertTrue(state.fids.addedKeys.isEmpty())
    }
}
