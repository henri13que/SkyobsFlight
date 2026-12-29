package com.skyguard.flight

import java.time.LocalDate
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class ReleaseRegressionTest {
    @Test fun arrivalEarlierThanScheduleUsesActualEvenWithDelayedEstimate() {
        val flight = FlightEndpoint(timeZoneId = "America/New_York",
            scheduled = "2026-12-06T15:00:00-05:00", revised = "2026-12-06T15:30:00-05:00",
            actualUtc = "2026-12-06T19:47:00Z", apiDelayMinutes = 30)
        assertEquals(-13, flight.delayMinutes)
        assertEquals("14:47", timeOf(airportDisplayTime(flight.actual, flight.actualInstant, flight.effectiveTimeZoneId)))
    }

    @Test fun utcOnlyUpdateCannotDisplayOldLocalValue() {
        val old = FlightEndpoint(timeZoneId = "Europe/Istanbul", scheduled = "2026-12-06T15:00:00+03:00",
            actual = "2026-12-06T15:30:00+03:00")
        val merged = FlightEndpoint(actualUtc = "2026-12-06T11:50:00Z").mergeMissingFrom(old)
        assertNull(merged.actual)
        assertEquals(-10, merged.delayMinutes)
    }

    @Test fun airfleetsLocalizedAirframeDatesAreRecognized() {
        for ((host, dateLabel) in listOf("fr" to "Date premier vol", "es" to "Fecha primer vuelo")) {
            val meta = AircraftMetadataParser.parseDetail(
                Jsoup.parse("<h1>Boeing 777 TC-JJZ</h1><dl><dt>MSN</dt><dd>44122</dd><dt>$dateLabel</dt><dd>23/03/2015</dd></dl>"),
                "TC-JJZ", "https://www.airfleets.$host/ficheapp/plane-b777-44122.htm",
            )
            assertEquals("2015-03-23", meta?.firstFlightDate)
            assertEquals("44122", meta?.msn)
        }
    }

    @Test fun aircraftNoticeRequiresRegistrationAndAgeForAnActiveFlight() {
        val flight = TrackedFlight("tk", "TK0001", aircraftReg = "TC-ZZZ", status = FlightStatus.EXPECTED)
        assertNull(SkyGuardNotifications.aircraftAssignment(flight))
        val young = flight.copy(aircraftReferenceYear = LocalDate.now().year - 4)
        assertEquals("tk", SkyGuardNotifications.aircraftAssignment(young)?.flightId)
        val older = flight.copy(aircraftReferenceYear = LocalDate.now().year - 12)
        assertNull(SkyGuardNotifications.aircraftAssignment(older))
        assertNull(SkyGuardNotifications.aircraftAssignment(young.copy(aircraftReg = null)))
        assertNull(SkyGuardNotifications.aircraftAssignment(young.copy(status = FlightStatus.ARRIVED)))
    }

    @Test fun testerKeysRoundTripWithShortPasswordAndKeepPersonalRule() {
        val map = mapOf(
            "oag" to ApiKeysBackup.KeyEntry("oag-test-123"),
            "yandex" to ApiKeysBackup.KeyEntry("ya-test-456"),
        )
        val bytes = ApiKeysBackup.encodeTesterKeys(map, "1234")
        val decoded = ApiKeysBackup.decode(bytes, "1234")
        assertEquals("oag-test-123", decoded["oag"]?.key)
        assertEquals("ya-test-456", decoded["yandex"]?.key)
        val updated = ApiKeysBackup.applyImported(ApiKeys(rapidApi = "keep-me", yandex = ""), decoded)
        assertEquals("oag-test-123", updated.oagKey)
        assertTrue(updated.oagEnabled)
        assertEquals("ya-test-456", updated.yandex)
        assertEquals("keep-me", updated.rapidApi)
        assertTrue(runCatching { ApiKeysBackup.encodeTesterKeys(map, "123") }.isFailure)
        assertTrue(runCatching { ApiKeysBackup.encode(ApiKeys(rapidApi = "", yandex = "", oagKey = "x"), "shortpass") }.isFailure)
        assertEquals("SkyObs-alex.skyobs-keys", ApiKeysBackup.sanitizeTesterFileName(" alex "))
    }

    @Test fun threePartKeyKeepsLegacyFlightAndSeparateLegs() {
        val before = TrackedFlight("TK1_2026-12-06_IST", "TK0001", "2026-12-06",
            departure = FlightEndpoint(iata = "IST"), arrival = FlightEndpoint(iata = "JFK"), isPinnedForWidget = true)
        val refreshed = before.copy(id = "TK0001_2026-12-06_IST_JFK", isPinnedForWidget = false)
        val alternative = refreshed.copy(id = "TK0001_2026-12-06_IST_EWR", arrival = FlightEndpoint(iata = "EWR"))
        val saved = SkyGuardRepository.upsertFlight(SkyGuardRepository.upsertFlight(listOf(before), refreshed), alternative)
        assertEquals(listOf(before.id, alternative.id), saved.map { it.id })
        assertTrue(saved.first().isPinnedForWidget)
    }

    @Test fun faaLookupRejectsMismatchedIdentityAndRequiresFamilyForSerial() {
        val index = FaaAircraftRegistry.parse(sequenceOf(
            "N101DQ|A008C5|2020|09409|AIRBUS|A321-211|199",
            "N105JS|A01820|2021|9409|BOEING|737-8|175",
        ))
        assertEquals(2020, index.find("N101DQ", "a008c5", null, null)?.year)
        assertNull(index.find("N101DQ", "a01820", null, null))
        assertNull(index.find(null, null, null, "9409"))
        assertEquals(2021, index.find("TC-XYZ", null, "B38M", "9409")?.year)
    }

    @Test fun damagedOptionalLengthKeepsOriginalWithoutReadingNextSegment() {
        val raw = "M2" + "TRAVELER/TEST".padEnd(20) + "E" +
            "ABC123 ISTJFKTK 0001 340Y012A000010-1"
        val pass = IataBcbpParser.parse(raw, referenceDate = LocalDate.of(2026, 12, 6))
        assertEquals(raw, pass.rawValue)
        assertEquals(1, pass.segments?.size)
        assertEquals(2, pass.encodedSegmentCount)
    }

    @Test fun multiLegBoardingPassPreservesOriginalAndUsesSelectedRoute() {
        fun leg(from: String, to: String, number: String, day: String, seat: String, variable: String) =
            "ABC123 " + from + to + "TK " + number.padEnd(5) + day + "Y" + seat + "000010" +
                variable.length.toString(16).padStart(2, '0') + variable
        val optional = ">70B0WW6339B235" + "0F2351234567890 V"
        val code = "M2" + "TRAVELER/TEST".padEnd(20) + "E" +
            leg("IST", "JFK", "0001", "340", "012A", optional) +
            leg("JFK", "LAX", "0002", "341", "025C", "") + "\r\n"
        val pass = IataBcbpParser.parse(code, referenceDate = LocalDate.of(2026, 12, 6))
        assertEquals(code, pass.rawValue)
        assertEquals(2, pass.segments?.size)
        assertEquals("12A", pass.seat)
        val next = pass.forSegment(1)
        assertEquals("25C", next.seat)
        assertEquals("JFK → LAX", next.routeLabel)
        assertEquals("2026-12-07", next.flightDateIso)
        val arrival = TrackedFlight("tk", "TK0002", date = next.flightDateIso,
            departure = FlightEndpoint(iata = "JFK"), arrival = FlightEndpoint(iata = "LAX"))
        assertTrue(arrival.matchesBoardingPass(next))
        assertEquals(FlightPassShortcut(pass.id, 1), arrival.livePassShortcut(listOf(pass)))
        assertNull(arrival.livePassShortcut(listOf(pass, pass.copy(id = "another-pass"))))
        assertFalse(arrival.copy(arrival = FlightEndpoint(iata = "SFO")).matchesBoardingPass(next))
    }
}
