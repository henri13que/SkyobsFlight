package com.skyguard.flight

import com.skyguard.flight.ui.boardingFields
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

    @Test fun boardingFieldsRequireOneActivePassForTheExactFlight() {
        val fields = PkPassFlightFields(departureGate = "B2", boardingTime = "10:20")
        val pass = BoardingPass("a", "test", flightNumber = "FR123", flightDateIso = flight.date,
            fromIata = "TGD", toIata = "IST", pkPassFlightFields = fields)
        assertEquals(fields, flight.boardingFields(listOf(pass, pass.copy(id = "b", archivedAt = now))))
        assertNull(flight.boardingFields(listOf(pass, pass.copy(id = "c"))))
        assertNull(flight.boardingFields(listOf(pass.copy(flightDateIso = "2026-12-12"))))
        assertNull(flight.boardingFields(listOf(pass.copy(fromIata = "BEG"))))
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

    @Test fun walletGroupsOnlyCompleteMatchingTicketsAndArchivesPastFlights() {
        val pass = BoardingPass("first", "abc", flightNumber = flight.flightNumber,
            flightDateIso = flight.date, fromIata = "TGD", toIata = "IST")
        val old = pass.copy(id = "old", flightDateIso = "2026-12-10")
        assertTrue(old.isCompletedForWallet(listOf(flight), Instant.ofEpochMilli(now)))
        val groups = walletGroups(listOf(old,
            pass, pass.copy(id = "second"), pass.copy(id = "other", toIata = "SAW"),
            pass.copy(id = "x", fromIata = null), pass.copy(id = "y", fromIata = null),
            pass.copy(id = "archived", archivedAt = now)), listOf(flight), Instant.ofEpochMilli(now))
        assertEquals(4, groups.size)
        assertEquals(listOf("first", "second"), groups.first().map { it.ticket.id })
        assertTrue(groups.flatten().none { it.ticket.id == "old" })
    }

    @Test fun walletGroupsSortByUtcAcrossDateLine() {
        val nanCxi = TrackedFlight(
            id = "f1", flightNumber = "FJ822", date = "2027-03-16",
            departure = FlightEndpoint(iata = "NAN", scheduledUtc = "2027-03-16T11:50:00Z"),
            arrival = FlightEndpoint(iata = "CXI", scheduledUtc = "2027-03-16T16:35:00Z"),
        )
        val cxiHnl = TrackedFlight(
            id = "f2", flightNumber = "FJ822", date = "2027-03-17",
            departure = FlightEndpoint(iata = "CXI", scheduledUtc = "2027-03-16T17:50:00Z"),
            arrival = FlightEndpoint(iata = "HNL", scheduledUtc = "2027-03-16T20:45:00Z"),
        )
        val hnlSfo = TrackedFlight(
            id = "f3", flightNumber = "UA1346", date = "2027-03-16",
            departure = FlightEndpoint(iata = "HNL", scheduledUtc = "2027-03-17T08:05:00Z"),
            arrival = FlightEndpoint(iata = "SFO", scheduledUtc = "2027-03-17T13:03:00Z"),
        )
        val passes = listOf(
            BoardingPass("p3", "c", flightNumber = "UA1346", flightDateIso = "2027-03-16", fromIata = "HNL", toIata = "SFO"),
            BoardingPass("p2", "b", flightNumber = "FJ822", flightDateIso = "2027-03-17", fromIata = "CXI", toIata = "HNL"),
            BoardingPass("p1", "a", flightNumber = "FJ822", flightDateIso = "2027-03-16", fromIata = "NAN", toIata = "CXI"),
        )
        val groups = walletGroups(passes, listOf(nanCxi, cxiHnl, hnlSfo), Instant.parse("2026-12-23T01:41:00Z"))
        assertEquals(listOf("p1", "p2", "p3"), groups.map { it.single().ticket.id })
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

    @Test fun applyToSanitizesSeatAndStopWordsAndKeepsPerPageBoardingTime() {
        val pass = BoardingPass("p2", "data", seat = "14C")
        val page2Details = ExtractedPassDetails(
            boardingTime = "11:45",
            gate = "14C",
            terminal = "GATE",
        )
        val enriched = page2Details.applyTo(pass)
        assertEquals("11:45", enriched.pkPassFlightFields?.boardingTime)
        assertNull(enriched.pkPassFlightFields?.departureGate)
        assertNull(enriched.pkPassFlightFields?.departureTerminal)
    }
}
