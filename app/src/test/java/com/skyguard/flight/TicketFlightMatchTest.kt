package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TicketFlightMatchTest {

    private fun sampleFlight(number: String, from: String, to: String, date: String) = TrackedFlight(
        id = "$number-$date",
        flightNumber = number,
        date = date,
        departure = FlightEndpoint(iata = from),
        arrival = FlightEndpoint(iata = to),
    )

    @Test
    fun matchesBookingByNormalizedFlightNumberOrRouteAndDate() {
        val tickets = listOf(
            TicketRecord(
                id = "1",
                pnr = "KLM789",
                ticketNumber = "5551234567890",
                route = "SVO → FCO",
                vendor = "",
                baggageFare = "23 kg",
                price = "",
                addedAt = 2L,
                flightDate = "2026-12-29",
                flightNumber = "SU02404",
            ),
            TicketRecord(
                id = "2",
                pnr = "WZZ111",
                ticketNumber = "",
                route = "TGD → LTN",
                vendor = "",
                baggageFare = "10 kg",
                price = "",
                addedAt = 1L,
                flightDate = "2027-01-08",
                flightNumber = "",
            ),
        )
        assertEquals("KLM789", matchTicketForFlight(tickets, sampleFlight("SU2404", "SVO", "FCO", "2026-12-29"))?.pnr)
        assertNull(matchTicketForFlight(tickets, sampleFlight("SU2404", "SVO", "FCO", "2027-02-01")))
        assertEquals("WZZ111", matchTicketForFlight(tickets, sampleFlight("W95800", "TGD", "LTN", "2027-01-08"))?.pnr)
    }

    @Test
    fun preDepartureLivePhasesAndAlertFilteringMatchSpec() {
        val depMs = java.time.Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        val flight = TrackedFlight(
            id = "f1",
            flightNumber = "SU2404",
            date = "2026-12-29",
            departure = FlightEndpoint(iata = "SVO", scheduledUtc = "2026-12-29T12:00:00Z"),
            arrival = FlightEndpoint(iata = "FCO", scheduledUtc = "2026-12-29T15:00:00Z"),
        )
        assertEquals(PreDepartureLivePhase.BEFORE_BOARDING, flight.preDepartureLiveState(depMs - 120 * 60_000L).phase)
        assertEquals(PreDepartureLivePhase.BOARDING, flight.preDepartureLiveState(depMs - 30 * 60_000L).phase)
        assertEquals(PreDepartureLivePhase.BEFORE_DEPARTURE, flight.preDepartureLiveState(depMs - 10 * 60_000L).phase)
        assertEquals(PreDepartureLivePhase.AWAITING_DEPARTURE, flight.preDepartureLiveState(depMs + 5 * 60_000L).phase)
        assertEquals(true, flight.liveWindow(depMs - 150 * 60_000L)?.promote)
        assertEquals(true, SkyGuardNotifications.isCriticalWhenLiveActive(FlightChange("f1", FlightChange.Kind.GATE, "SU2404 · Gate D9", "SVO → FCO")))
        assertEquals(false, SkyGuardNotifications.isCriticalWhenLiveActive(FlightChange("f1", FlightChange.Kind.STATUS, "SU2404 · Boarding", "SVO → FCO")))
        val cancelChanges = FlightChangeDetector.detect(flight, flight.copy(status = FlightStatus.CANCELED))
        assertEquals(true, cancelChanges.any { SkyGuardNotifications.isCriticalWhenLiveActive(it) })
        // Aircraft age alert fires only when aircraft is younger than 10 years.
        val young = flight.copy(aircraftReg = "RA-73701", aircraftAgeText = "4.2 yr")
        val older = flight.copy(aircraftReg = "RA-73702", aircraftAgeText = "14 yr")
        assertEquals(true, SkyGuardNotifications.aircraftAssignment(young) != null)
        assertEquals(true, SkyGuardNotifications.aircraftAssignment(older) == null)

        // Custom notification modes: STATUS_BAR_ONLY mutes pushes, CRITICAL_ONLY filters when live bar is active, ALL allows all.
        val gateChange = FlightChange("f1", FlightChange.Kind.GATE, "SU2404 · Gate D9", "SVO → FCO")
        val routineChange = FlightChange("f1", FlightChange.Kind.STATUS, "SU2404 · Boarding", "SVO → FCO")
        assertEquals(false, SkyGuardNotifications.shouldPostChange(gateChange, FlightAlertMode.STATUS_BAR_ONLY, liveActive = true))
        assertEquals(false, SkyGuardNotifications.shouldPostChange(gateChange, FlightAlertMode.STATUS_BAR_ONLY, liveActive = false))
        assertEquals(true, SkyGuardNotifications.shouldPostChange(gateChange, FlightAlertMode.CRITICAL_ONLY, liveActive = true))
        assertEquals(false, SkyGuardNotifications.shouldPostChange(routineChange, FlightAlertMode.CRITICAL_ONLY, liveActive = true))
        assertEquals(true, SkyGuardNotifications.shouldPostChange(routineChange, FlightAlertMode.CRITICAL_ONLY, liveActive = false))
        assertEquals(true, SkyGuardNotifications.shouldPostChange(routineChange, FlightAlertMode.ALL, liveActive = true))
    }
}
