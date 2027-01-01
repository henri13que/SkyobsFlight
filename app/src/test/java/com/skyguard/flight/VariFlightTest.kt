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

    @Test fun recognizesDocumentedV3AndChineseStatuses() {
        val expected = mapOf(
            FlightStatus.EXPECTED to listOf("schedule", "scheduled", "计划"),
            FlightStatus.DELAYED to listOf("delay", "延误"),
            FlightStatus.CANCELED to listOf("cancel", "cancel in advance", "取消", "提前取消"),
            FlightStatus.DEPARTED to listOf("departure", "起飞"),
            FlightStatus.ARRIVED to listOf("arrival", "到达"),
            FlightStatus.EN_ROUTE to listOf("circling", "climbing", "cruising", "descending", "landing"),
            FlightStatus.DIVERTED to listOf("diversion", "return", "diverted flight arrival", "returned flight cancel", "备降", "返航"),
            FlightStatus.GATE_CLOSED to listOf("登机结束"),
            FlightStatus.BOARDING to listOf("正在登机"),
        )
        for ((status, words) in expected) for (word in words) assertEquals(word, status, variFlightStatus(word))
        assertNull(variFlightStatus("something new"))
    }

    @Test fun actualAndEstimatedTimesAreLocalToEachAirport() {
        fun search(status: String, arrivalActual: String?) = VariFlightSearchFlight(
            flightNumber = "SU2136", departureIata = "TGD", arrivalIata = "IST",
            departureScheduled = "2026-12-24 09:00:00", arrivalScheduled = "2026-12-24 14:05:00",
            departureEstimated = "2026-12-24 09:30:00", departureActual = "2026-12-24 09:40:00",
            arrivalEstimated = "2026-12-24 14:20:00", arrivalActual = arrivalActual, status = status,
        ).toTrackedFlight("SU2136", "2026-12-24")!!
        val landed = search("arrival", "2026-12-24 14:10:00")
        assertEquals(java.time.Instant.parse("2026-12-24T08:00:00Z"), landed.departure?.scheduledInstant)
        assertEquals(java.time.Instant.parse("2026-12-24T08:30:00Z"), landed.departure?.revisedInstant)
        assertEquals(java.time.Instant.parse("2026-12-24T08:40:00Z"), landed.departure?.actualInstant)
        assertEquals(java.time.Instant.parse("2026-12-24T11:10:00Z"), landed.arrival?.actualInstant)
        assertNull(search("departure", "0000-00-00 00:00:00").arrival?.actual)
        assertEquals(FlightStatus.DIVERTED, search("diversion", null).status)
        assertNull(search("diversion", null).arrival?.revised)
    }

    @Test fun readsTextAnswersAndSkipsDiversionLegs() {
        val text = "Flight details: {'data': [{'FlightNo': 'SU1', 'FlightDepcode': 'SVO', 'BoardGate': None, 'LegFlag': 0}, {'FlightNo': 'SU1', 'LegFlag': 1}]}"
        val result = com.google.gson.JsonObject().apply {
            add("content", Gson().toJsonTree(listOf(mapOf("type" to "text", "text" to text))))
        }
        val row = VariFlightDirectClient.extractRows(result).single()
        assertEquals("SVO", row.get("FlightDepcode").asString)
    }

    @Test fun applyToCannotRollBackConfirmedFlightStageEvenFromSameSource() {
        val depScheduled = "2027-01-01T16:30:00Z"
        val observed = java.time.Instant.parse("2027-01-01T16:38:00Z").epochSecond
        val airborne = TrackedFlight(
            id = "ju664", flightNumber = "JU0664",
            status = FlightStatus.EN_ROUTE,
            statusSource = "VariFlight MCP",
            statusUpdatedAt = (observed - 120) * 1_000L,
            departure = FlightEndpoint(
                iata = "BEG",
                scheduledUtc = depScheduled,
                actualUtc = "2027-01-01T16:32:00Z",
                timeZoneId = "Europe/Belgrade",
            ),
            arrival = FlightEndpoint(iata = "TGD", timeZoneId = "Europe/Podgorica"),
        )
        // Same-source lagging "boarding" or "delayed" must NEVER roll back EN_ROUTE
        val laggingBoarding = VariFlightObservation(observed, "2027-01-01 17:30:00", "boarding", null, "A4", null, null)
        val afterBoarding = laggingBoarding.applyTo(airborne, sourceLabel = "VariFlight MCP")
        assertEquals(FlightStatus.EN_ROUTE, afterBoarding.status)
        assertEquals("VariFlight MCP", afterBoarding.statusConflictSource)

        val laggingDelay = VariFlightObservation(observed + 60, "2027-01-01 17:30:00", "delayed", null, "A4", null, null)
        val afterDelay = laggingDelay.applyTo(airborne, sourceLabel = "VariFlight MCP")
        assertEquals(FlightStatus.EN_ROUTE, afterDelay.status)
        assertEquals("VariFlight MCP", afterDelay.statusConflictSource)

        // Forward progression to ARRIVED clears conflict and advances cleanly
        val arrived = VariFlightObservation(observed + 3600, "2027-01-01 17:30:00", "arrived", null, null, null, "T", arrivalActual = "2027-01-01 18:25:00", baggage = "4")
        val afterArrived = arrived.applyTo(afterDelay, sourceLabel = "VariFlight MCP")
        assertEquals(FlightStatus.ARRIVED, afterArrived.status)
        assertEquals("T", afterArrived.arrival?.terminal)
        assertEquals("4", afterArrived.arrival?.baggageBelt)
        assertNull(afterArrived.statusConflictSource)

        // P1-01: Diversion without new fields clears stale terminal & baggage
        val inFlightWithArr = airborne.copy(arrival = airborne.arrival?.copy(terminal = "T", baggageBelt = "4"))
        val divertObs = VariFlightObservation(observed + 300, "2027-01-01 17:30:00", "diversion", null, null, null, null)
        val afterDivert = divertObs.applyTo(inFlightWithArr, sourceLabel = "VariFlight MCP")
        assertEquals(FlightStatus.DIVERTED, afterDivert.status)
        assertNull(afterDivert.arrival?.terminal)
        assertNull(afterDivert.arrival?.baggageBelt)

        // P1-01 reverse: Rejected post-arrival cancel with X/7 must NOT overwrite confirmed terminal/baggage
        val cancelWithFakeArr = VariFlightObservation(observed + 4000, "2027-01-01 17:30:00", "cancel", null, null, null, "X", baggage = "7")
        val afterCancel = cancelWithFakeArr.applyTo(afterArrived, sourceLabel = "VariFlight MCP")
        assertEquals(FlightStatus.ARRIVED, afterCancel.status)
        assertEquals("T", afterCancel.arrival?.terminal)
        assertEquals("4", afterCancel.arrival?.baggageBelt)
        assertEquals("VariFlight MCP", afterCancel.statusConflictSource)
    }

    @Test fun rotationTimestampsMarkUtcWhenZoneUnknownAndResolveWhenLoaded() {
        // P2-03: Unknown timezone must label "UTC" explicitly instead of unlabeled 12:00
        val payload = com.google.gson.JsonParser.parseString(
            """{"structuredContent":{"kind":"entity","item":{"currentFlight":{"flightNo":"TK1","depCode":"ZZZ","arrCode":"TGD","departurePlanTimestamp":1798718400}}}}"""
        ).asJsonObject
        val items = parseInsightFlights(payload)
        assertEquals(1, items.size)
        assertEquals("12:00 UTC", items[0].depTime)
        assertEquals("12:00 UTC", items[0].displayDepTime())
        assertEquals(1798718400_000L, items[0].depEpochMs)

        // Bonus P2-02: InsightCache isolates cached concierge insights across VariFlight account switches
        val cache = InsightCache()
        val tgt = InsightTarget(number = "TK1", date = "2027-01-01", from = "IST", to = "JFK", reg = "TC-JJA")
        val tgtNoReg = tgt.copy(reg = "")
        val toolsResp = com.google.gson.JsonParser.parseString(
            """{"tools":[{"name":"getFlightServiceProfile","inputSchema":{"type":"object","properties":{"fnum":{"type":"string"},"date":{"type":"string"},"dep":{"type":"string"},"arr":{"type":"string"}},"required":["fnum","date"]}}]}"""
        ).asJsonObject
        val svcResp = com.google.gson.JsonParser.parseString(
            """{"structuredContent":{"kind":"entity","item":{"wifi":true,"meal":true}}}"""
        ).asJsonObject
        kotlinx.coroutines.runBlocking {
            val loaded = cache.load("acct-A", Insight.SERVICE, tgt) { method, _ ->
                VariFlightDirectResult(if (method == "tools/list") toolsResp else svcResp, 200)
            }
            assertEquals(1.0, loaded?.get("wifi"))
        }
        // Lookup without registration hits the same SERVICE cache entry for acct-A, but returns null for acct-B
        assertEquals(1.0, cache.peek(Insight.SERVICE, tgtNoReg, account = "acct-A")?.get("wifi"))
        assertNull(cache.peek(Insight.SERVICE, tgtNoReg, account = "acct-B"))
    }
}
