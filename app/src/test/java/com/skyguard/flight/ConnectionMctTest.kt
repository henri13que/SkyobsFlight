package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ConnectionMctTest {
    private fun leg(
        id: String,
        num: String,
        from: String,
        to: String,
        dep: String,
        arr: String,
        depTerm: String? = null,
        arrTerm: String? = null,
    ): TripLegView {
        val f = TrackedFlight(
            id = id,
            flightNumber = num,
            departure = FlightEndpoint(iata = from, scheduledUtc = dep, terminal = depTerm),
            arrival = FlightEndpoint(iata = to, scheduledUtc = arr, terminal = arrTerm),
        )
        return TripLegView(TripFlightRef.fromFlight(f), f, emptyList())
    }

    @Test
    fun detectsAirportChangeTerminalChangeAndInternationalMct() {
        val now = Instant.parse("2026-12-22T08:00:00Z").toEpochMilli()
        val airportSwitch = tripConnection(
            leg("1", "DL1", "JFK", "DCA", "2026-12-22T09:00:00Z", "2026-12-22T10:30:00Z"),
            leg("2", "VS22", "IAD", "LHR", "2026-12-22T12:30:00Z", "2026-12-22T20:00:00Z"),
            bufferMinutes = null,
            now = now,
        )
        assertEquals(150, airportSwitch.mct?.minutes)
        assertTrue(airportSwitch.belowMct)

        val terminalSwitch = tripConnection(
            leg("3", "SU1", "LED", "SVO", "2026-12-22T09:00:00Z", "2026-12-22T10:30:00Z", arrTerm = "B"),
            leg("4", "SU2", "SVO", "IST", "2026-12-22T11:30:00Z", "2026-12-22T15:30:00Z", depTerm = "C"),
            bufferMinutes = null,
            now = now,
        )
        assertEquals(75, terminalSwitch.mct?.minutes)
        assertTrue(terminalSwitch.belowMct)

        val comfortable = tripConnection(
            leg("5", "TK414", "VKO", "IST", "2026-12-22T09:00:00Z", "2026-12-22T13:00:00Z"),
            leg("6", "TK1", "IST", "JFK", "2026-12-22T16:00:00Z", "2026-12-22T23:00:00Z"),
            bufferMinutes = null,
            now = now,
        )
        assertNotNull(comfortable.mct)
        assertEquals("Оценка SkyObs · эвристика", comfortable.mct?.source)
        assertFalse(comfortable.belowMct)
    }

    @Test
    fun skyobsBackupRoundTripsWithCyrillicPassword() {
        val legs = listOf(
            JournalLeg(
                day = "2026-12-22",
                from = "VKO",
                to = "IST",
                number = "TK414",
                clock = "14:00",
                arrivalClock = "18:00",
                minutes = 240,
                airline = "Turkish Airlines",
            )
        )
        val encoded = JournalBackup.encode(legs, "ПарольДляSkyObs2026!")
        val decoded = JournalBackup.decode(encoded, "ПарольДляSkyObs2026!")
        assertEquals(legs, decoded)
    }

    @Test
    fun formatsFriendlyTimeZonesInRussian() {
        val sample = Instant.parse("2026-12-22T12:00:00Z")
        assertTrue(friendlyTimeZoneLabel("Europe/London", sample)!!.startsWith("Гринвич"))
        assertTrue(friendlyTimeZoneLabel("Europe/Paris", sample)!!.startsWith("Центральноевропейское"))
        assertTrue(friendlyTimeZoneLabel("America/Los_Angeles", sample)!!.startsWith("Тихоокеанское время"))
        assertTrue(friendlyTimeZoneLabel("Pacific/Honolulu", sample)!!.startsWith("Гавайское время"))
        assertTrue(friendlyTimeZoneLabel("Europe/Moscow", sample)!!.startsWith("Московское время"))
    }
}
