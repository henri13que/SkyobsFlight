package com.skyguard.flight

import com.google.gson.Gson
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class Release323Test {
    private val now = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()
    private val flight = TrackedFlight("test", "SU0295", status = FlightStatus.EN_ROUTE,
        departure = FlightEndpoint(scheduled = "2026-12-18T11:00:00Z", lat = 0.0, lon = 1.0),
        arrival = FlightEndpoint(scheduled = "2026-12-18T13:00:00Z", lat = 0.0, lon = 10.0),
        aircraftModeS = "151DC2")

    @Test fun directResponseToMapAndExpiry() {
        val t = now / 1000
        val response = Gson().fromJson("""{"time":$t,"states":[["151dc2","AFL295  ","Russia",$t,$t,8.0,2.0,10000,false,200,75,null,null,9900]]}""",
            OpenSkyStateVectors::class.java)
        val state = response.stateFor("151dc2")!!
        assertTrue(flight.acceptsSkyCallsign(state.callsign))
        val point = state.aircraftObservation(flight.aircraftModeS, now)!!
        val observed = flight.copy(lastOpenSky = point)
        assertEquals(8.0, observed.routeObservation(now)!!.lon, 0.0)
        assertNull(observed.routeProgress(now))
        assertEquals(point, observed.routeObservation(now + 7_200_000L))
        assertNull(observed.copy(status = FlightStatus.ARRIVED).routeObservation(now + 7_200_000L))
        assertNull(observed.copy(aircraftModeS = "000abc").routeObservation(now))
        assertNull(response.stateFor("000abc"))
    }

    @Test fun progressOnlyDuringFlight() {
        assertEquals(0.5f, flight.routeProgress(now)!!, 0.001f)
        assertNull(flight.copy(status = FlightStatus.EXPECTED).routeProgress(now))
        assertNull(flight.routeProgress(now + 3600_000))
        assertNull(flight.copy(status = FlightStatus.ARRIVED).routeProgress(now))
    }

    @Test fun transitionIsBoundedAndQuotaAware() {
        val start = now - 3600_000
        val upcoming = flight.copy(status = FlightStatus.EXPECTED)
        assertFalse(upcoming.transitionWindow(start - 1))
        assertTrue(upcoming.transitionWindow(start))
        assertFalse(upcoming.transitionWindow(start + 300_000))
        val poll = FlightPollState(attemptedAt = start)
        assertFalse(FlightPolling.due(upcoming, poll, start + 30_000, false))
        assertTrue(FlightPolling.due(upcoming, poll, start + 30_000, false, ProviderQuota.HIGH))
        assertTrue(flight.transitionWindow(now + 3600_000))
    }

    @Test fun imageCannotFollowReassignment() {
        val response = Gson().fromJson("""{"photos":[{"photographer":"Example","link":"https://www.planespotters.net/photo/123","thumbnail":{"src":"https://example.org/thumbnail.jpg"}}]}""",
            PlanespottersResponse::class.java)
        val withPicture = flight.copy(aircraftReg = "RA73154", aircraftPicture = response.picture("RA-73154"))
        assertEquals("Example", withPicture.matchedPicture?.author)
        assertNull(withPicture.copy(aircraftReg = "RA-73155").matchedPicture)
        assertNull(withPicture.copy(aircraftReg = null).matchedPicture)
    }

    @Test fun summaryOmitsNumberAndBirthDate() {
        val sample = "P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<\nL898902C36UTO7408122F1204159ZE184226B<<<<<10"
        val summary = documentSummary(sample, "2026-12-18")
        assertTrue(summary.contains("ERIKSSON"))
        assertFalse(summary.contains("L898902C3"))
        assertFalse(summary.contains("1974"))
        assertFalse(documentSummary(sample.replace("C36", "C37"), null).contains("ERIKSSON"))
    }
}
