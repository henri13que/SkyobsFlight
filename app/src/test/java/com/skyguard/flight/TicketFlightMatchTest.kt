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
}
