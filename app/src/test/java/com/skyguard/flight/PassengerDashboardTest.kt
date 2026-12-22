package com.skyguard.flight

import com.skyguard.flight.ui.focusFlight
import com.skyguard.flight.ui.passOptions
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class PassengerDashboardTest {
    private val now = Instant.parse("2026-12-13T10:00:00Z").toEpochMilli()
    private val flight = TrackedFlight("a", "FR123", "2026-12-13",
        departure = FlightEndpoint(iata = "TGD", scheduledUtc = "2026-12-13T11:00:00Z"),
        arrival = FlightEndpoint(iata = "IST"))

    @Test fun focusUsesUpdatedDepartureAndSkipsCancellation() {
        val delayed = flight.copy(id = "b", departure = flight.departure!!.copy(
            scheduledUtc = "2026-12-13T10:30:00Z", revisedUtc = "2026-12-13T14:00:00Z"))
        val cancelled = flight.copy(id = "c", status = FlightStatus.CANCELED)
        assertEquals("a", listOf(cancelled, delayed, flight).focusFlight(now)?.id)
        assertNull(listOf(cancelled).focusFlight(now))
    }

    @Test fun familyChooserExcludesArchiveAndOtherRoutes() {
        val pass = BoardingPass("one", "test", flightNumber = "FR123", flightDateIso = flight.date,
            fromIata = "TGD", toIata = "IST")
        val choices = flight.passOptions(listOf(pass, pass.copy(id = "two"), pass.copy(id = "old", archivedAt = now),
            pass.copy(id = "other", toIata = "SAW")))
        assertEquals(listOf("one", "two"), choices.map { it.passId })
    }

    @Test fun pulkovoAliasesSelectTheMonitoredStation() {
        val led = AirportMonitorState("LED", "ULLI", "Санкт-Петербург", "Пулково")
        listOf("СПб", "Санкт Петербург", "Питер", "Пулково", "Pulkovo", "LED", "ULLI", "Saint Petersburg")
            .forEach { assertTrue(it, AviationRegistry.matchesMonitor(led, it)) }
        assertFalse(AviationRegistry.matchesMonitor(led, "SVO"))
        assertEquals("ULLI", AviationRegistry.findAirport("LED", "ULLI", "Пулково")?.icao)
    }

    @Test fun failedWeatherRecoversEarlierThanFreshWeather() {
        assertFalse(weatherDue(now, true, now + 299_999))
        assertTrue(weatherDue(now, true, now + 300_000))
        assertFalse(weatherDue(now, false, now + 300_000))
        assertTrue(weatherDue(now, false, now + WEATHER_INTERVAL_MS))
    }

    @Test fun walletGroupsOnlyCompleteMatchingTicketsAndMovesPastFlightsDown() {
        val pass = BoardingPass("first", "abc", flightNumber = flight.flightNumber,
            flightDateIso = flight.date, fromIata = "TGD", toIata = "IST")
        val groups = walletGroups(listOf(pass.copy(id = "old", flightDateIso = "2026-12-10"),
            pass, pass.copy(id = "second"), pass.copy(id = "other", toIata = "SAW"),
            pass.copy(id = "x", fromIata = null), pass.copy(id = "y", fromIata = null),
            pass.copy(id = "archived", archivedAt = now)), listOf(flight), Instant.ofEpochMilli(now))
        assertEquals(5, groups.size)
        assertEquals(listOf("first", "second"), groups.first().map { it.ticket.id })
        assertEquals("old", groups.last().single().ticket.id)
    }

    @Test fun missingFieldsAreNotDifferences() {
        val pass = BoardingPass("p", "data", pkPassFlightFields =
            PkPassFlightFields(departureGate = "a1", departureTerminal = "2"))
        assertTrue(pass.passDifferences(flight).isEmpty())
        assertTrue(pass.passDifferences(flight.copy(departure = FlightEndpoint(gate = "A1"))).isEmpty())
        val changes = pass.passDifferences(flight.copy(departure = FlightEndpoint(gate = "B2")))
        assertEquals("a1" to "B2", changes.single().second)
    }

    @Test fun airlineColoursWorkBeforeAssetsLoad() {
        for (code in listOf("W4", "W6", "W9", "WZZ", "WMT", "WUK"))
            assertEquals(0xFFC6007EL, AviationRegistry.airlineBrandColor(code, emptyMap()))
        for (code in listOf("FR", "RYR"))
            assertEquals(0xFF073590L, AviationRegistry.airlineBrandColor(code, emptyMap()))
    }
}
