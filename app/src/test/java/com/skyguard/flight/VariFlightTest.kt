package com.skyguard.flight

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class VariFlightTest {
    @Test fun controlCheckAndFollowUpsAreOnlyEnabledAfterAChange() {
        val scheduled = java.time.Instant.parse("2027-01-15T12:00:00Z").epochSecond
        val observedAt = scheduled - 600
        val flight = TrackedFlight("id", "TK0001", status = FlightStatus.EXPECTED, statusSource = "VariFlight",
            statusUpdatedAt = observedAt * 1_000,
            departure = FlightEndpoint(iata = "TGD", scheduledUtc = java.time.Instant.ofEpochSecond(scheduled).toString(), timeZoneId = "Europe/Podgorica"))
        val unchanged = VariFlightObservation(observedAt, "2027-01-15 13:00:00", "scheduled", null, null, null, null)
        val changed = unchanged.copy(status = "delayed")
        assertFalse(unchanged.hasMaterialChanges(flight))
        assertTrue(changed.hasMaterialChanges(flight))
    }

    @Test fun pollingWindows() {
        for (hour in listOf(5, 3, 1)) {
            val start = hour * 3600L
            assertNull(variFlightSlot(start + 1))
            assertEquals(hour, variFlightSlot(start))
            assertEquals(hour, variFlightSlot(start - 900))
            assertNull(variFlightSlot(start - 901))
        }
    }

    @Test fun detectsMaterialStatusAndScheduleChanges() {
        val flight = TrackedFlight("id", "TK0001", status = FlightStatus.EXPECTED, statusSource = "Яндекс",
            departure = FlightEndpoint(iata = "TGD", scheduledUtc = "2026-12-08T12:00:00Z", timeZoneId = "Europe/Podgorica"))
        val delayed = VariFlightObservation(1796700000, "2026-12-08 14:00:00", "delayed", null, null, null, null)
        assertTrue(delayed.hasMaterialChanges(flight))
        assertEquals(FlightStatus.DELAYED, delayed.applyTo(flight).status)
        assertEquals("2026-12-08T14:00", delayed.applyTo(flight).departure?.revised)
    }

    @Test fun fillsMissingFieldsOnMatchingMovement() {
        val flight = TrackedFlight("id", "TK0001", departure = FlightEndpoint(iata = "TGD",
            scheduledUtc = "2026-12-08T12:00:00Z", timeZoneId = "Europe/Podgorica", terminal = "T2"))
        val obs = VariFlightObservation(1796700000, "2026-12-08 13:00:00", "scheduled", "T1", "A3", "15", null)
        val enriched = obs.applyTo(flight)
        assertEquals("A3", enriched.departure?.gate)
        assertEquals("T2", enriched.departure?.terminal)
        assertEquals("VariFlight", enriched.statusSource)
        val withoutZone = obs.applyTo(flight.copy(departure = FlightEndpoint()))
        assertEquals("A3", withoutZone.departure?.gate)
        assertEquals(FlightStatus.EXPECTED, withoutZone.status)
        val moved = obs.copy(scheduled = "2026-12-08 14:00:00").applyTo(flight)
        assertEquals("2026-12-08T14:00", moved.departure?.revised)
    }

    @Test fun formatsFlightEvidenceAndFiltersUnsupportedProviderNumbers() {
        assertEquals("TK0001", variFlightQueryNumber("THY 0001"))
        assertEquals("PC0398", variFlightQueryNumber("Flight: PC0398"))
        assertEquals("PC0398", variFlightQueryNumber("РС0398"))
        assertEquals("TK0123A", variFlightQueryNumber("TK0123A"))
        assertEquals("PC0398", variFlightProviderNumber("PC0398"))
        assertNull(variFlightProviderNumber("TK0123A"))
        assertEquals("W67609", variFlightQueryNumber("W67609"))
        assertEquals("JU0665", variFlightQueryNumber("JU0665"))
        assertNull(variFlightQueryNumber("PC00000"))
        assertEquals("SVO", variFlightIata(FlightEndpoint(icao = "UUEE")))
    }

    @Test fun savedFlightSearchPrefersOriginalNumberEvidence() {
        val flight = TrackedFlight(
            id = "saved",
            flightNumber = "JU665",
            identityHistory = listOf(
                FlightIdentity.resolve("JU0665", source = "manual input").evidence,
                FlightIdentity.resolve("JU665", source = "provider").evidence,
            ),
        )

        assertEquals("JU0665", variFlightQueryNumber(flight))
    }

    @Test fun manualFlightKeepsTheOriginalVariFlightNumber() {
        val flight = manualFlight("PC0398", "2026-12-08", "TGD", "IST", "13:00", "2026-12-08", "16:00")

        assertNotNull(flight)
        assertEquals("PC0398", variFlightQueryNumber(flight!!))
    }

    @Test fun parsesSearchDiagnosticEnvelopeAndMapsFailureCategories() {
        val envelope = Gson().fromJson(
            """{"flights":[],"diagnostic":{"fnum":"PC0398","date":"2026-12-08","dep":"TGD","arr":"IST","mcpMethod":"tools/call","proxyStatus":502,"providerStatus":403,"parsedRows":0,"matchedRows":0,"category":"provider_http_error"},"error":"VariFlight provider returned an HTTP error","providerStatus":403}""",
            VariFlightSearchEnvelope::class.java,
        )

        assertEquals("PC0398", envelope.diagnostic?.fnum)
        assertEquals("tools/call", envelope.diagnostic?.mcpMethod)
        assertEquals(502, envelope.diagnostic?.proxyStatus)
        assertEquals(403, envelope.providerStatus)
        assertEquals(0, envelope.diagnostic?.parsedRows)
        assertEquals(0, envelope.diagnostic?.matchedRows)
        assertEquals("provider_http_error", envelope.diagnostic?.category)
        assertEquals(R.string.api_variflight_result_empty, variFlightSearchResultCategoryString("empty"))
        assertEquals(R.string.api_variflight_result_tool_error, variFlightSearchResultCategoryString("tool_error"))
        assertEquals(R.string.api_variflight_result_provider_http_error,
            variFlightSearchResultCategoryString("provider_http_error"))
        assertEquals(R.string.api_variflight_result_parse_error, variFlightSearchResultCategoryString("parse_error"))
    }

    @Test fun searchDiagnosticFlowsIntoMessagesShownWithFlightResults() = kotlinx.coroutines.runBlocking {
        val diagnostic = "VariFlight: fnum=PC0398, HTTP proxy=200, provider=200, 1 match"
        val outcome = firstFlightSearchResults(listOf { Fetch(emptyList(), diagnostic = diagnostic) })

        assertEquals(listOf(diagnostic), outcome.messages)
    }

    @Test fun mapsVariFlightSearchResultsIntoNormalizedTrackedFlights() {
        val flight = VariFlightSearchFlight(
            flightNumber = "TK1",
            departureIata = "TGD",
            arrivalIata = "IST",
            departureScheduled = "2026-12-08 13:00:00",
            arrivalScheduled = "2026-12-08 15:00:00",
            status = "delayed",
            departureTerminal = "2",
            departureGate = "A3",
            checkInDesk = "15",
            observedAt = 1_796_700_000,
        ).toTrackedFlight("THY0001", "2026-12-08")

        assertNotNull(flight)
        assertEquals("TK0001", flight?.flightNumber)
        assertEquals("2026-12-08", flight?.date)
        assertEquals("TGD", flight?.departure?.iata)
        assertEquals("LYPG", flight?.departure?.icao)
        assertEquals("IST", flight?.arrival?.iata)
        assertEquals(FlightStatus.DELAYED, flight?.status)
        assertEquals("A3", flight?.departure?.gate)
        assertEquals("VariFlight", flight?.scheduleSource)
        assertEquals("TK0001", variFlightQueryNumber(flight!!))
        assertNull(VariFlightSearchFlight(flightNumber = "TK2", departureIata = "TGD", arrivalIata = "IST")
            .toTrackedFlight("TK1", "2026-12-08"))
    }
}
