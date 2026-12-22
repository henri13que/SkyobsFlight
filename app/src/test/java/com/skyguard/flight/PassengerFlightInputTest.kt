package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class PassengerFlightInputTest {
    @Test
    fun manualDeadlineUsesTheFlightDayAndAirportZone() {
        val zone = "Europe/Podgorica"
        val at = java.time.Instant.parse("2026-12-07T07:15:00Z")
        assertEquals(at, deadlineFromClock("08:15", "2026-12-07", zone, null))
        assertEquals(null, deadlineFromClock("25:15", "2026-12-07", zone, null))
        assertEquals(null, deadlineFromClock("02:30", "2026-03-29", zone, null))
        assertEquals(at, deadlineFromClock("08:15", "2026-12-08", zone, at))
    }

    @Test
    fun bookingCanBeSavedOfflineWithAnOvernightArrival() {
        val flight = requireNotNull(manualFlight("ТК 1086", "2026-12-07", "LYPG", "IST", "23:30", "2026-12-08", "03:00"))
        assertEquals("TK1086", flight.flightNumber)
        assertEquals("TGD", flight.departure.airportKey())
        assertEquals("IST", flight.arrival.airportKey())
        assertEquals(Instant.parse("2026-12-07T22:30:00Z"), flight.departure?.scheduledInstant)
        assertEquals(Instant.parse("2026-12-08T00:00:00Z"), flight.arrival?.scheduledInstant)
        assertNull(flight.status)
        assertEquals(MANUAL_SCHEDULE_SOURCE, flight.scheduleSource)
    }

    @Test
    fun bookingAcceptsAnIncompleteScheduleButRejectsAnInvalidRouteOrTime() {
        assertNotNull(manualFlight("TK1086", "2026-12-07", "TGD", "IST", "", "", ""))
        assertNull(manualFlight("TK1086", "2026-12-07", "TGD", "LYPG", "", "", ""))
        assertNull(manualFlight("TK1086", "2026-12-07", "TGD", "IST", "23:30", "2026-12-07", "03:00"))
        assertNull(manualFlight("TK1086", "2026-10-25", "TGD", "IST", "02:30", "", ""))
    }

    @Test
    fun unknownCarrierUsesScheduledDepartureForEstimates() {
        val flight = scheduledFlight().copy(departure = scheduledFlight().departure?.copy(revisedUtc = "2026-12-07T13:00:00Z"))
        val gate = requireNotNull(flight.passengerDeadline(PassengerDeadlineKind.GATE))
        val baggage = requireNotNull(flight.passengerDeadline(PassengerDeadlineKind.BAG_DROP))
        assertEquals(Instant.parse("2026-12-07T11:40:00Z"), gate.at)
        assertEquals(Instant.parse("2026-12-07T11:00:00Z"), baggage.at)
        assertEquals(PassengerDeadlineBasis.ESTIMATED, gate.basis)
        assertEquals(PassengerDeadlineBasis.ESTIMATED, baggage.basis)
        assertNull(flight.status)
    }

    @Test
    fun usesPublishedDeadlineOnlyForKnownOperatorAndAirport() {
        val airMontenegro = scheduledFlight().copy(operatingCarrierIata = "4O")
        val deadline = requireNotNull(airMontenegro.passengerDeadline(PassengerDeadlineKind.CHECK_IN))
        assertEquals(Instant.parse("2026-12-07T11:30:00Z"), deadline.at)
        assertEquals(PassengerDeadlineBasis.AIR_MONTENEGRO, deadline.basis)
        assertEquals(PassengerDeadlineBasis.ESTIMATED, airMontenegro.passengerDeadline(PassengerDeadlineKind.BAG_DROP)?.basis)
        val turkish = scheduledFlight().copy(
            operatingCarrierIata = "TK",
            departure = scheduledFlight().departure?.copy(iata = "LOS", icao = null),
        )
        assertEquals(Instant.parse("2026-12-07T10:00:00Z"), turkish.passengerDeadline(PassengerDeadlineKind.CHECK_IN)?.at)
    }

    @Test
    fun explicitDeadlineSurvivesProviderMergeAndStaysWithItsAirport() {
        val entered = Instant.parse("2026-12-07T11:25:00Z")
        val flight = scheduledFlight().copy(passengerDeadlines = PassengerDeadlineOverrides("TGD", entered.toEpochMilli(), null, null))
        val fresh = scheduledFlight().copy(operatingCarrierIata = "4O")
        val merged = SkyGuardRepository.mergeFresh(flight, fresh)
        assertEquals(PassengerDeadline(entered, PassengerDeadlineBasis.MANUAL), merged.passengerDeadline(PassengerDeadlineKind.GATE))
        val reassigned = merged.copy(departure = merged.departure?.copy(iata = "TIV"))
        assertEquals(PassengerDeadlineBasis.AIR_MONTENEGRO, reassigned.passengerDeadline(PassengerDeadlineKind.GATE)?.basis)
    }

    private fun scheduledFlight() = TrackedFlight(
        id = "4O0210_2026-12-07_TGD_LJU",
        flightNumber = "4O0210",
        date = "2026-12-07",
        departure = FlightEndpoint(iata = "TGD", scheduledUtc = "2026-12-07T12:00:00Z"),
        arrival = FlightEndpoint(iata = "LJU"),
    )
}
