package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test

class AirborneTest {
    private val now = 1800000000000L
    private val flight = TrackedFlight("f", "FR1234", date = "2027-01-15", callsign = "RYR1234",
        status = FlightStatus.EN_ROUTE, aircraftReg = "EI-ABC", aircraftModeS = "abc123",
        arrival = FlightEndpoint(scheduledUtc = java.time.Instant.ofEpochMilli(now + 6 * 3600000).toString()))

    @Test fun threeMinutesThroughoutFlight() {
        val poll = FlightPollState(openSkyAttemptedAt = now)
        assertFalse(FlightPolling.openSkyDue(flight, poll, now + 179999, false))
        assertTrue(FlightPolling.openSkyDue(flight, poll, now + 180000, false))
        for (status in listOf(FlightStatus.EXPECTED, FlightStatus.CANCELED, FlightStatus.ARRIVED)) {
            assertNull(FlightPolling.nextOpenSky(flight.copy(status = status), poll, now))
        }
        val divertedAirborne = flight.copy(status = FlightStatus.DIVERTED, statusUpdatedAt = now - 60_000L)
        assertNotNull(FlightPolling.nextOpenSky(divertedAirborne, poll, now))
        val divertedCompleted = divertedAirborne.copy(
            live = LiveTelemetry(42.0, 19.0, altitudeM = 0, speedKmh = 20, onGround = true, source = SOURCE_ADSB_LOL, fetchedAt = now - 10_000L)
        )
        assertNull(FlightPolling.nextOpenSky(divertedCompleted, poll, now))
    }

    @Test fun operationalIdIsNotATicket() {
        val normalized = flight.copy(callsign = "RYR4AZ").withNormalizedFlightIdentity()
        assertEquals("RYR4AZ", normalized.callsign)
        assertEquals("FR1234", normalized.flightNumber)
        val bound = flight.copy(operationalCallsign = "RYR4AZ")
        val state = OpenSkyProxyState(icao24 = "abc123", callsign = "RYR4AZ", observedAt = now/1000,
            latitude = 42.0, longitude = 19.0)
        assertNotNull(state.telemetryFor(bound, now))
        assertNull(state.telemetryFor(flight, now))
        assertNull(state.copy(icao24 = "abc124").telemetryFor(bound, now))
        val swapped = SkyGuardRepository.mergeFresh(bound, flight.copy(aircraftReg = "EI-XYZ", aircraftModeS = "abc124"))
        assertNull(swapped.operationalCallsign)
        assertNull(state.telemetryFor(swapped, now))
    }

    @Test fun registrationMustBeUnique() {
        val row = AdsbAircraftDto(hex = "ABC123", r = "EIABC", flight = "RYR4AZ", altBaro = 30000)
        assertEquals(row, flight.registrationMatch(listOf(row)))
        assertNull(flight.registrationMatch(listOf(row,row)))
        assertNull(flight.registrationMatch(listOf(row.copy(r = "EI-XYZ"))))
        assertNull(flight.registrationMatch(listOf(row.copy(flight = "RYR1235"))))
        assertNull(flight.registrationMatch(listOf(row.copy(flight = "WZZ4AZ"))))
    }
}
