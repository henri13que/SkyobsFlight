package com.skyguard.flight

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OagFlightInfoTest {
    private val requested = TrackedFlight(
        id = "saved",
        flightNumber = "AA0001",
        date = "2026-12-17",
        departure = FlightEndpoint(iata = "JFK"),
        arrival = FlightEndpoint(iata = "LAX"),
    )
    private val designator = OagDesignator("AA", 1, "")
    private val json = """
        {
          "carrier":{"iata":"AA"},
          "flightNumber":1,
          "departure":{"airport":{"iata":"JFK"},"date":{"local":"2026-12-17","utc":"2026-12-17"},
            "time":{"local":"08:29","utc":"13:29"}},
          "arrival":{"airport":{"iata":"LAX"}},
          "statusDetails":[{
            "state":"InAir",
            "departure":{"gate":"4","actualTerminal":"8",
              "actualTime":{"outGate":{"utc":"2026-12-17T13:40:00+00:00"},
                            "offGround":{"utc":"2026-12-17T14:00:00+00:00"}}}
          }]
        }
    """.trimIndent()

    @Test
    fun mapsOperationalFieldsWithoutUsingGateDepartureAsTakeoff() {
        val result = requireNotNull(Gson().fromJson(json, OagFlight::class.java)
            .toTrackedFlight(requested, designator, receivedAt = 123))
        assertEquals("AA0001", result.flightNumber)
        assertEquals(FlightStatus.EN_ROUTE, result.status)
        assertEquals("2026-12-17T14:00:00Z", result.departure?.actualUtc)
        assertEquals("2026-12-17T13:29:00Z", result.departure?.scheduledUtc)
        assertEquals("4", result.departure?.gate)
        assertEquals(AirportAssignmentSource.OAG, result.departure?.gateEvidence?.source)
        assertEquals(OAG_SOURCE, result.statusSource)
    }

    @Test
    fun doesNotAssignDiversionArrivalToOriginalDestination() {
        val row = Gson().fromJson(json, OagFlight::class.java)
        val status = row.statusDetails!!.single().copy(
            irregularOperationType = "Diversion",
            arrival = OagEndpointStatus(gate = "99"),
        )
        val result = requireNotNull(row.copy(statusDetails = listOf(status))
            .toTrackedFlight(requested, designator, receivedAt = 123))
        assertEquals(FlightStatus.DIVERTED, result.status)
        assertEquals("LAX", result.arrival?.iata)
        assertNull(result.arrival?.gate)
    }

    @Test
    fun rejectsWrongRouteDateOrSuffixAndScheduleOnlyResponses() {
        val row = Gson().fromJson(json, OagFlight::class.java)
        assertNotNull(row.toTrackedFlight(requested, designator, receivedAt = 123))
        assertNull(row.toTrackedFlight(requested.copy(date = "2026-12-18"), designator, receivedAt = 123))
        assertNull(row.toTrackedFlight(requested.copy(arrival = FlightEndpoint(iata = "SFO")), designator, receivedAt = 123))
        assertNull(row.toTrackedFlight(requested, designator.copy(suffix = "A"), receivedAt = 123))
        assertNull(row.copy(statusDetails = emptyList()).toTrackedFlight(requested, designator, receivedAt = 123))
    }
}
