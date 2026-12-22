package com.skyguard.flight

import org.junit.Test
import org.junit.Assert.*
import com.google.gson.JsonParser

class Release326Test {
    @Test fun commons() {
        assertEquals("F-HTYD",commonsRegistration("FHTYD"))
        assertEquals("RA-73154",commonsRegistration("RA73154"))
        assertEquals("N123AB",commonsRegistration("N123AB"))
        val json = JsonParser.parseString("""{"query":{"pages":[{"imageinfo":[{"thumburl":"https://thumb.wikimedia.org/x.jpg","descriptionurl":"https://commons.wikimedia.org/wiki/File:F-HTYD.jpg","extmetadata":{"Artist":{"value":"Charles"},"LicenseShortName":{"value":"CC BY 2.0"}}}]}]}}""").asJsonObject
        assertEquals("CC BY 2.0",json.commonsPicture("FHTYD")?.license)
    }

    @Test fun trace() {
        val trace = SignalTrail()
        val first = LiveTelemetry(40.0, 20.0, source=OPEN_SKY_SOURCE, fetchedAt=1000000L)
        val flight = TrackedFlight("1","AF188",aircraftReg="FHTYD",live=first)
        assertEquals(1, trace.update(flight,1000000L).size)
        val next = flight.copy(live=first.copy(lat=40.1,fetchedAt=1060000L))
        assertEquals(2,trace.update(next,1060000L).size)
        assertEquals(1,trace.update(next.copy(aircraftReg="FHTYZ"),1060000L).size)
        assertTrue(trace.update(next,1060000L + 3_600_001L).isEmpty())
    }

    @Test fun oneResultPerChannel() {
        val start = TrackedFlight("a","AF188")
        val first = start.checked("OAG",Fetch(null,statusCode=429),null,false)
        val last = first.checked("OAG",Fetch("ok",statusCode=200),3,true)
        assertEquals(1,last.checks?.size)
        assertEquals(3,last.checks?.single()?.rows)
        assertEquals(1,last.checks?.single()?.accepted)
        assertEquals(last.checks,SkyGuardRepository.mergeFresh(last,start).checks)
    }

    @Test fun timeAndPositionUseSameSignal() {
        val live = LiveTelemetry(51.0, 10.0, source=OPEN_SKY_SOURCE, fetchedAt=1000000L)
        val flight = TrackedFlight("a","AF188",status=FlightStatus.EN_ROUTE,live=live)
        assertEquals(live,flight.currentPosition(1000000L + 3_600_000L))
        assertNull(flight.currentPosition(1000000L + 3_600_001L))
        assertEquals(live,flight.mapAircraft(1000000L + 3_600_000L))
        assertNull(flight.mapAircraft(1000000L + 3_600_001L))
        assertEquals(live,flight.routeObservation(1000000L + 3_600_000L))
        assertNull(flight.routeObservation(1000000L + 3_600_001L))
        assertNull(flight.copy(status=FlightStatus.ARRIVED).mapAircraft(1100000L))
        assertNull(flight.copy(status=FlightStatus.ARRIVED).currentPosition(1100000L))
    }
}
