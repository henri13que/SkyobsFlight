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

    @Test
    fun preDepartureLivePhasesAndAlertFilteringMatchSpec() {
        val depMs = java.time.Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
        val flight = TrackedFlight(
            id = "f1",
            flightNumber = "SU2404",
            date = "2026-12-29",
            departure = FlightEndpoint(iata = "SVO", scheduledUtc = "2026-12-29T12:00:00Z"),
            arrival = FlightEndpoint(iata = "FCO", scheduledUtc = "2026-12-29T15:00:00Z"),
        )
        assertEquals(PreDepartureLivePhase.BEFORE_BOARDING, flight.preDepartureLiveState(depMs - 120 * 60_000L).phase)
        assertEquals(PreDepartureLivePhase.BOARDING, flight.preDepartureLiveState(depMs - 30 * 60_000L).phase)
        assertEquals(PreDepartureLivePhase.BEFORE_DEPARTURE, flight.preDepartureLiveState(depMs - 10 * 60_000L).phase)
        assertEquals(PreDepartureLivePhase.AWAITING_DEPARTURE, flight.preDepartureLiveState(depMs + 5 * 60_000L).phase)
        assertEquals(true, flight.liveWindow(depMs - 150 * 60_000L)?.promote)
        assertEquals(true, SkyGuardNotifications.isCriticalWhenLiveActive(FlightChange("f1", FlightChange.Kind.GATE, "SU2404 · Gate D9", "SVO → FCO")))
        assertEquals(false, SkyGuardNotifications.isCriticalWhenLiveActive(FlightChange("f1", FlightChange.Kind.STATUS, "SU2404 · Boarding", "SVO → FCO")))
        val cancelChanges = FlightChangeDetector.detect(flight, flight.copy(status = FlightStatus.CANCELED))
        assertEquals(true, cancelChanges.any { SkyGuardNotifications.isCriticalWhenLiveActive(it) })
        // Aircraft age alert fires only when aircraft is younger than 10 years.
        val young = flight.copy(aircraftReg = "RA-73701", aircraftAgeText = "4.2 yr")
        val older = flight.copy(aircraftReg = "RA-73702", aircraftAgeText = "14 yr")
        assertEquals(true, SkyGuardNotifications.aircraftAssignment(young) != null)
        assertEquals(true, SkyGuardNotifications.aircraftAssignment(older) == null)

        // Custom notification modes: STATUS_BAR_ONLY mutes pushes, CRITICAL_ONLY filters when live bar is active, ALL allows all.
        val gateChange = FlightChange("f1", FlightChange.Kind.GATE, "SU2404 · Gate D9", "SVO → FCO")
        val routineChange = FlightChange("f1", FlightChange.Kind.STATUS, "SU2404 · Boarding", "SVO → FCO")
        assertEquals(false, SkyGuardNotifications.shouldPostChange(gateChange, FlightAlertMode.STATUS_BAR_ONLY, liveActive = true))
        assertEquals(false, SkyGuardNotifications.shouldPostChange(gateChange, FlightAlertMode.STATUS_BAR_ONLY, liveActive = false))
        assertEquals(true, SkyGuardNotifications.shouldPostChange(gateChange, FlightAlertMode.CRITICAL_ONLY, liveActive = true))
        assertEquals(false, SkyGuardNotifications.shouldPostChange(routineChange, FlightAlertMode.CRITICAL_ONLY, liveActive = true))
        assertEquals(true, SkyGuardNotifications.shouldPostChange(routineChange, FlightAlertMode.CRITICAL_ONLY, liveActive = false))
        assertEquals(true, SkyGuardNotifications.shouldPostChange(routineChange, FlightAlertMode.ALL, liveActive = true))
    }

    @Test
    fun dateClockValidationAndTicketDedupPreventTesterBugs() {
        assertEquals(true, com.skyguard.flight.ui.isValidIsoDate("2027-03-05"))
        assertEquals(false, com.skyguard.flight.ui.isValidIsoDate("2027-03-50"))
        assertEquals(false, com.skyguard.flight.ui.isValidIsoDate("2026-02-29"))
        assertEquals(true, com.skyguard.flight.ui.isValidIsoDate("2028-02-29"))
        assertEquals(true, com.skyguard.flight.ui.isValidClock("11:20"))
        assertEquals(false, com.skyguard.flight.ui.isValidClock("25:00"))
        assertEquals(false, com.skyguard.flight.ui.isValidClock("11:65"))

        val dateTx = com.skyguard.flight.ui.IsoDateVisualTransformation()
            .filter(androidx.compose.ui.text.AnnotatedString("20270305"))
        assertEquals("2027-03-05", dateTx.text.text)
        assertEquals(10, dateTx.offsetMapping.originalToTransformed(8))
        assertEquals(8, dateTx.offsetMapping.transformedToOriginal(10))

        val clockTx = com.skyguard.flight.ui.ClockVisualTransformation()
            .filter(androidx.compose.ui.text.AnnotatedString("1120"))
        assertEquals("11:20", clockTx.text.text)
        assertEquals(5, clockTx.offsetMapping.originalToTransformed(4))
        assertEquals(4, clockTx.offsetMapping.transformedToOriginal(5))

        val first = TicketRecord("t1", pnr = "ABC123", ticketNumber = "555-2100012345", route = "SVO → FCO", vendor = "", baggageFare = "", price = "", addedAt = 1L)
        val dupPnr = TicketRecord("t2", pnr = "abc123", ticketNumber = "", route = "", vendor = "", baggageFare = "23 kg", price = "", addedAt = 2L)
        val (merged, wasDup) = TicketStore.upsertDedup(listOf(first), dupPnr)
        assertEquals(true, wasDup)
        assertEquals(1, merged.size)
        assertEquals("23 kg", merged.first().baggageFare)
        assertEquals("555-2100012345", merged.first().ticketNumber)

        val dupTicket = TicketRecord("t3", pnr = "", ticketNumber = "5552100012345", route = "", vendor = "", baggageFare = "", price = "120 EUR", addedAt = 3L)
        val (merged2, wasDup2) = TicketStore.upsertDedup(merged, dupTicket)
        assertEquals(true, wasDup2)
        assertEquals(1, merged2.size)
        assertEquals("120 EUR", merged2.first().price)
    }

    @Test
    fun wave2WeatherCurveAndInboundFlightCandidatesWork() {
        assertEquals(listOf("TK409", "TK411"), candidateInboundFlightNumbers("TK410"))
        assertEquals(listOf("SU1201", "SU1203"), candidateInboundFlightNumbers("SU 1202"))
        assertEquals(listOf("W95799", "W95801"), candidateInboundFlightNumbers("W95800"))

        val points = com.skyguard.flight.ui.parseOutlookPoints(
            listOf(
                "29 дек. 13:00 · -13 °C · осадки 10% · ветер 2 м/с",
                "К прилёту · 29 дек. 15:00 · -12 °C · осадки 40% · ветер 3 м/с",
                "29 дек. 17:00 · -10 °C · осадки 0% · ветер 1 м/с",
            ),
        )
        assertEquals(3, points.size)
        assertEquals("15:00", points[1].hour)
        assertEquals(-12, points[1].tempC)
        assertEquals(40, points[1].precipPct)
        assertEquals(3, points[1].windMs)
        assertEquals(true, points[1].isArrival)
    }

    @Test
    fun wave3LiveStatusBarV3AndAllEightDictionariesComplete() {
        val leg1 = TrackedFlight(
            id = "l1",
            flightNumber = "TK410",
            departure = FlightEndpoint(iata = "VKO", scheduledUtc = "2026-12-30T07:00:00Z", timeZoneId = "Europe/Moscow"),
            arrival = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-30T11:00:00Z", timeZoneId = "Europe/Istanbul"),
        )
        val leg2 = TrackedFlight(
            id = "l2",
            flightNumber = "TK1825",
            departure = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-30T11:50:00Z", timeZoneId = "Europe/Istanbul", gate = "D12"),
            arrival = FlightEndpoint(iata = "CDG", scheduledUtc = "2026-12-30T14:30:00Z", timeZoneId = "Europe/Paris"),
        )
        val conn = findNextConnection(leg1, listOf(leg1, leg2))
        assertEquals("TK1825", conn?.flightNumber)
        assertEquals(50L, conn?.gapMinutes)
        assertEquals(true, conn?.isTight)
        assertEquals("D12", conn?.nextGate)
        assertEquals("(-2ч)", arrivalTzDeltaLabel(leg2))

        val arrivedAt = java.time.Instant.parse("2026-12-30T14:30:00Z").toEpochMilli()
        val arrivedWithBelt = leg2.copy(
            status = FlightStatus.ARRIVED,
            arrival = leg2.arrival?.copy(actualUtc = "2026-12-30T14:30:00Z", baggageBelt = "5"),
        )
        assertEquals(true, arrivedWithBelt.liveWindow(arrivedAt + 10 * 60_000L)?.postArrival)
        assertNull(arrivedWithBelt.liveWindow(arrivedAt + 40 * 60_000L))

        val depMs = java.time.Instant.parse("2026-12-30T07:00:00Z").toEpochMilli()
        assertEquals("09:40", gateCloseClock(leg1, depMs - 45 * 60_000L))
        assertNull(gateCloseClock(leg1, depMs - 90 * 60_000L))

        val requiredKeys = listOf(
            "Notifications and status bar", "Source quotas", "Sources & METAR",
            "Format: YYYY-MM-DD", "00:00 to 23:59", "Wallet entry updated without duplicating.",
            "Connection ", "restrictions", "by approval", "Gate until ", "Map",
        )
        val locales = listOf("de", "es", "hr", "bs", "sr-Latn", "sr", "cnr-Latn", "cnr-Cyrl")
        for (loc in locales) {
            val stream = javaClass.classLoader!!.getResourceAsStream("i18n/tr-$loc.json")
            assertEquals("Missing i18n/tr-$loc.json", true, stream != null)
            val txt = stream!!.bufferedReader().use { it.readText() }
            val obj = com.google.gson.JsonParser.parseString(txt).asJsonObject
            for (k in requiredKeys) {
                val v = obj.get(k)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                assertEquals("Missing or empty key '$k' in tr-$loc.json", true, v.isNotBlank())
            }
        }
    }
}
