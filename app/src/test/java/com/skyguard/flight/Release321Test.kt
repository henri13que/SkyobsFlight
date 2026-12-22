package com.skyguard.flight

import com.skyguard.flight.ui.isTransfer
import org.junit.Assert.*
import org.junit.Test

class Release321Test {
    @Test fun stopoversUsePlannedDurationEvenWhenDelayed() {
        val connection = TripConnection(35L, 90L, 35L, "IST", "IST", null, null, null, null, true, false)
        assertTrue(connection.isTransfer())
        assertFalse(connection.copy(plannedMinutes = 1440L).isTransfer())
        assertTrue(connection.copy(plannedMinutes = 1439L).isTransfer())
    }

    @Test fun reportsStayWithProvider() {
        val old = TrackedFlight("a", "TK1", statusSource = "A", statusUpdatedAt = 100L,
            status = FlightStatus.EXPECTED, departure = FlightEndpoint(revisedUtc = "2026-12-18T10:10:00Z"))
        val next = old.copy(statusSource = "B", statusUpdatedAt = 200L,
            departure = FlightEndpoint(revisedUtc = "2026-12-18T10:20:00Z"))
        val reports = SkyGuardRepository.mergeFresh(old, next).statusObservations.orEmpty()
        assertEquals(2, reports.size)
        assertEquals(600000L, reports.single { it.source == "B" }.departureForecast!! -
            reports.single { it.source == "A" }.departureForecast!!)
    }

    @Test fun firstObservationImmediatelyThenThreeMinutes() {
        val now = 1_800_000_000_000L
        val old = TrackedFlight("id", "TK 0085", status = FlightStatus.EXPECTED)
        val departed = old.copy(status = FlightStatus.EN_ROUTE, aircraftModeS = "ABC123")
        val recent = FlightPollState(openSkyAttemptedAt = now - 1_000)
        assertNull(FlightPolling.nextOpenSky(old, recent, now))
        assertTrue(FlightPolling.openSkyDue(departed, recent.forSkyTransition(old, departed, now), now, false))
        assertEquals(now + 179_000L, FlightPolling.nextOpenSky(departed, recent.forSkyTransition(departed, departed, now), now))
        val changed = departed.copy(aircraftModeS = "123456")
        assertTrue(FlightPolling.openSkyDue(changed, recent.forSkyTransition(departed, changed, now), now, false))
    }

    @Test fun explicitAtcRegistrationAndTicketStillRequireHex() {
        val now = 1_800_000_000_000L
        val flight = TrackedFlight("id", "TK 0085", aircraftModeS = "0xABC123", aircraftReg = "TC-XYZ",
            operationalCallsign = "THY7AB")
        val position = OpenSkyProxyState(icao24 = "abc123", observedAt = now / 1000, latitude = 45.0, longitude = 20.0)
        for (id in listOf(" THY85 ", "THY0085", "thy7ab", "TCXYZ")) {
            assertNotNull(id, position.copy(callsign = id).telemetryFor(flight, now))
        }
        assertNull(position.copy(callsign = "THY9XZ").telemetryFor(flight, now))
        assertNull(position.copy(callsign = "THY85", icao24 = "ffffff").telemetryFor(flight, now))
        assertEquals("TCXYZ", SkyGuardRepository.normalizeRegKey("ＴＣ‐ＸＹＺ"))
    }

    @Test fun numericRussianAircraftCanBeObservedWithoutAssigningAnotherFlight() {
        val address = russianAddressCandidate("RA-73154")
        assertEquals("151dc2", address)
        assertEquals(address, russianAddressCandidate("ra73154"))
        assertNull(russianAddressCandidate("RA-7315A"))
        assertNull(russianAddressCandidate("RA-731540"))
        val point = OpenSkyProxyState(icao24 = address, callsign = "AFL1AB", observedAt = 1000, latitude = 20.0, longitude = 90.0)
        val flight = TrackedFlight("test", "SU0295", aircraftModeS = address)
        assertNotNull(point.aircraftObservation(address, 1000000))
        assertNull(point.telemetryFor(flight, 1000000))
        assertNotNull(point.copy(callsign = "AFL295").telemetryFor(flight, 1000000))
        assertNull(point.aircraftObservation("151dc3", 1000000))
        assertNull(point.aircraftObservation(address, 1000000 + 3_601_000L))
    }

    @Test fun aircraftAddressSeriesAreBounded() {
        assertEquals("aa3487", allocationCandidate("N757F"))
        assertEquals("a00001", allocationCandidate("N1"))
        assertEquals("840000", allocationCandidate("JA0000"))
        assertEquals("71ba00", allocationCandidate("HL7200"))
        assertEquals("4b8421", allocationCandidate("TC-AAA"))
        assertEquals("3c0001", allocationCandidate("D-APAA"))
        assertEquals("c044a9", allocationCandidate("C-GAAA"))
        assertEquals("390000", allocationCandidate("F-GAAA"))
        assertEquals("0b03e8", allocationCandidate("CU-T1000"))
        listOf("N0", "N123IO", "D-AAAAA", "TC-12A", "EI-ABC", "9H-ABC", "HA-ABC", "SU295")
            .forEach { assertNull(it, allocationCandidate(it)) }
    }
}
