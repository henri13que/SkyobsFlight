package com.skyguard.flight

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightSearchTest {
    @Test
    fun matchesKnownIcaoAndKeyboardSpellings() {
        listOf("THY001", "tk 1", "ТК 01", "TК-001", "ＴＫ－０００１").forEach { input ->
            assertEquals("TK0001", flightNumberFromSearch(input))
        }
        assertEquals("LH0001", flightNumberFromSearch("LН 01"))
        assertEquals("S70019", flightNumberFromSearch("S7–19"))
        assertEquals("", flightNumberFromSearch("XYZ12"))
        assertEquals("", flightNumberFromSearch("TK1 2"))
        assertEquals("", SkyGuardRepository.normalizeFlightNumber("TК1"))
    }

    @Test
    fun copiedFlightLabelsAndBoardingPassPaddingMatchTheSameNumber() {
        listOf("Рейс № ТК‑001", "Flight: THY\u200B001", "TK № 00001", "TK\u00A0001").forEach {
            assertEquals("TK0001", flightNumberFromSearch(it))
        }
        assertEquals("TK0001A", flightNumberFromSearch("thy 001 A"))
        listOf("TK12345", "TK12 34", "TK1 / LH2").forEach {
            assertEquals("", flightNumberFromSearch(it))
        }
    }

    @Test
    fun suffixAndAllNumericWidthsArePreserved() {
        assertEquals("TK0001A", flightNumberFromSearch("thy-01a"))
        assertEquals("TK0001B", flightNumberFromSearch("TK0001B"))
        assertEquals(listOf("TK1A", "TK01A", "TK001A", "TK0001A"), providerFlightNumberVariants("TK0001A"))
        assertEquals(listOf("S72039"), providerFlightNumberVariants("S72039"))
        assertEquals(listOf("TK0A", "TK00A", "TK000A", "TK0000A"), providerFlightNumberVariants("TK0000A"))
    }

    @Test
    fun convertsProviderNumbersToCanonicalIataAndIcaoFormats() {
        assertEquals("TK1085", SkyGuardRepository.normalizeFlightNumber("THY 01085"))
        assertEquals("AFL1124", FlightIdentity.icaoCallsign("SU01124"))
        assertEquals("THY1085", FlightIdentity.callsign("TK01085"))
        assertEquals("AFL1124", FlightIdentity.callsign("SU01124"))
        assertEquals("TK1085", FlightIdentity.normalize("THY1085"))
        assertTrue(FlightIdentity.callsignsMatch("TK01085", "THY1085"))
        assertEquals(listOf("TK1A", "TK01A", "TK001A", "TK0001A", "THY1A", "THY01A", "THY001A", "THY0001A"),
            flightNumberFormats("THY0001A"))
    }

    @Test
    fun mapsWizzAirIataNumberToIcaoCallsign() {
        assertEquals("Wizz Air", AviationRegistry.findAirline("W6")?.nameEn)
        assertEquals("W67609", FlightIdentity.normalize("W67609"))
        assertEquals("WZZ7609", FlightIdentity.callsign("W67609"))
        assertEquals("WZZ7609", FlightIdentity.callsign(null, "W67609"))
        assertTrue(FlightIdentity.callsignsMatch("W67609", "WZZ7609"))
        assertTrue(flightNumberFormats("W67609").contains("WZZ7609"))
    }

    @Test
    fun matchesCodeshareNumbersOnlyWhenTheirOperatingCallsignLinksThem() {
        val marketed = flight("IST").copy(
            flightNumber = "LH2460",
            callsign = "THY1085",
            operatingCarrierIata = "TK",
        )
        assertTrue(marketed.matchesFlightNumber("TK01085"))
        assertTrue(marketed.matchesFlightNumber("THY1085"))
        assertTrue(!marketed.matchesFlightNumber("TK9999"))
        assertTrue(!marketed.matchesFlightNumber("LH9999"))
        assertTrue(FlightIdentity.withCarrier("LH2460", "TK") == null)
        assertEquals("TK1085", FlightIdentity.withCarrier("QXZ1085", "TK"))
    }

    @Test
    fun boardingPassMatchesTheAlternateIcaoFlightNumber() {
        val tracked = flight("JFK").copy(
            departure = FlightEndpoint(iata = "IST"),
            arrival = FlightEndpoint(iata = "JFK"),
        )
        val pass = BoardingPass(
            id = "pass-1",
            rawValue = "test",
            fromIata = "IST",
            toIata = "JFK",
            flightNumber = "THY0001",
            flightDateIso = "2026-12-07",
        )

        assertTrue(tracked.matchesBoardingPass(pass))
    }

    @Test
    fun rossiyaBoardingAliasIsLocalToTheSameLeg() {
        val row = flight("JFK").copy(flightNumber = "FV6123", departure = FlightEndpoint(iata = "IST"),
            arrival = FlightEndpoint(iata = "JFK"))
        val pass = BoardingPass(id = "wallet", rawValue = "test", fromIata = "IST", toIata = "JFK",
            flightNumber = "SU 06123", carrierCode = "SU", flightDateIso = "2026-12-07")
        assertEquals("FV", pass.displayCarrierCode())
        assertTrue(row.matchesBoardingPass(pass))
        assertTrue(row.copy(flightNumber = "SU6123").matchesBoardingPass(pass.copy(flightNumber = "FV6123")))
        assertTrue(!row.matchesBoardingPass(pass.copy(toIata = "LED")))
        assertTrue(!row.matchesBoardingPass(pass.copy(flightDateIso = "2026-12-08")))
        assertTrue(!row.matchesBoardingPass(pass.copy(flightNumber = "SU6124")))
        assertEquals("SU6123", FlightIdentity.normalize(pass.flightNumber.orEmpty()))
        for (n in listOf("SU6000", "su 6999", "AFL6123", "SDM6123")) {
            assertEquals("FV", pass.copy(flightNumber = n).displayCarrierCode())
        }
        for (n in listOf("SU600", "SU5999", "SU7000", "SU61234", "SU60")) {
            assertEquals("SU", pass.copy(flightNumber = n).displayCarrierCode())
        }
    }

    @Test
    fun refreshCandidateWithTheOperatingCallsignMatchesTheTrackedMarketingNumber() {
        val tracked = flight("IST").copy(flightNumber = "LH2460", callsign = "THY1085", operatingCarrierIata = "TK")
        val refresh = flight("IST").copy(flightNumber = "TK1085", callsign = "THY1085")

        assertEquals(refresh, SkyGuardRepository.selectRefreshLeg(listOf(refresh), tracked))
    }

    @Test
    fun triesMissingNumberVariantsButStopsOnAuthenticationOrQuota() = runBlocking {
        val attempts = mutableListOf<String>()
        val expected = flight("JFK")
        val found = lookupFlightNumberVariants("TK0001") { query ->
            attempts += query
            when (query) {
                "TK1" -> Fetch(emptyList())
                "TK01" -> Fetch(null, "No flight", 404)
                "TK001" -> Fetch(listOf(expected))
                else -> error("Unexpected retry for $query")
            }
        }
        assertEquals(listOf("TK1", "TK01", "TK001"), attempts)
        assertEquals(listOf(expected), found.value)

        for (status in listOf(401, 429)) {
            attempts.clear()
            val blocked = lookupFlightNumberVariants("TK0001") { query ->
                attempts += query
                Fetch(null, "Source unavailable", status)
            }
            assertEquals(listOf("TK1"), attempts)
            assertEquals(status, blocked.statusCode)
        }
    }

    @Test
    fun continuesToOtherProvidersAndKeepsDistinctMovements() = runBlocking {
        val attempts = mutableListOf<String>()
        val expected = flight("JFK")
        val result = firstFlightSearchResults(listOf(
            {
                attempts += "first"
                Fetch(null, "Source unavailable", 429)
            },
            {
                attempts += "second"
                Fetch(listOf(expected, expected))
            },
            {
                attempts += "third"
                Fetch(listOf(flight("EWR")))
            },
        ))
        assertEquals(listOf("first", "second", "third"), attempts)
        assertEquals(
            listOf(expected.withNormalizedFlightIdentity(), flight("EWR").withNormalizedFlightIdentity()),
            result.flights,
        )
        assertEquals(listOf("Source unavailable"), result.messages)
    }

    @Test
    fun aggregatesProviderResultsForTheSameMovement() = runBlocking {
        val attempts = mutableListOf<String>()
        val base = flight("JFK").copy(
            departure = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-07T08:00:00Z"),
            arrival = FlightEndpoint(iata = "JFK", scheduledUtc = "2026-12-07T12:00:00Z"),
            status = FlightStatus.DELAYED,
            statusRaw = "Delayed",
            statusSource = "AeroDataBox",
            statusUpdatedAt = 2_000L,
        )
        val supplement = base.copy(
            id = "provider-copy",
            status = FlightStatus.BOARDING,
            statusRaw = "Boarding",
            statusSource = "VariFlight",
            statusUpdatedAt = 3_000L,
            departure = base.departure?.copy(gate = "A12"),
        )
        val outcome = firstFlightSearchResults(listOf(
            { attempts += "first"; Fetch(listOf(base)) },
            { attempts += "second"; Fetch(listOf(supplement)) },
        ))

        assertEquals(listOf("first", "second"), attempts)
        assertEquals(1, outcome.flights.size)
        assertEquals(FlightStatus.BOARDING, outcome.flights.single().status)
        assertEquals("A12", outcome.flights.single().departure?.gate)
    }

    @Test
    fun aggregatesSameCanonicalRouteAndDepartureTimeEvenWhenProviderNumbersDiffer() = runBlocking {
        val base = flight("JFK").copy(
            date = "2026-12-07",
            flightNumber = "TK0001",
            departure = FlightEndpoint(iata = "SVO", scheduledUtc = "2026-12-07T08:00:00Z"),
            arrival = FlightEndpoint(iata = "AER", scheduledUtc = "2026-12-07T12:00:00Z"),
        )
        val equivalent = base.copy(
            id = "provider-alias",
            flightNumber = "LH0001",
            departure = FlightEndpoint(icao = "UUEE", scheduledUtc = "2026-12-07T08:04:00Z"),
            arrival = FlightEndpoint(icao = "URSS", scheduledUtc = "2026-12-07T12:04:00Z"),
        )

        val outcome = firstFlightSearchResults(listOf({ Fetch(listOf(base)) }, { Fetch(listOf(equivalent)) }))

        assertEquals(1, outcome.flights.size)
        assertEquals("SVO", outcome.flights.single().departure?.iata)
        assertEquals("UUEE", outcome.flights.single().departure?.icao)
        assertEquals("AER", outcome.flights.single().arrival?.iata)
        assertEquals("URSS", outcome.flights.single().arrival?.icao)
    }

    @Test
    fun keepsTwoLegsWithSameFlightNumberAndDateWhenTheirEndpointsDiffer() = runBlocking {
        val first = flight("JFK").copy(
            date = "2026-12-07",
            departure = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-07T08:00:00Z"),
        )
        val second = first.copy(
            id = "second-leg",
            arrival = FlightEndpoint(iata = "EWR", scheduledUtc = "2026-12-07T12:00:00Z"),
        )

        val outcome = firstFlightSearchResults(listOf({ Fetch(listOf(first, second)) }))

        assertEquals(2, outcome.flights.size)
        assertEquals(setOf("JFK", "EWR"), outcome.flights.mapNotNull { it.arrival?.iata }.toSet())
    }

    @Test
    fun keepsSameRouteAndNumberWhenScheduledTimesShowDifferentMovements() = runBlocking {
        val early = flight("JFK").copy(
            departure = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-07T08:00:00Z"),
        )
        val later = early.copy(
            departure = early.departure?.copy(scheduledUtc = "2026-12-07T15:00:00Z"),
        )

        val outcome = firstFlightSearchResults(listOf({ Fetch(listOf(later, early)) }))

        assertEquals(2, outcome.flights.size)
        assertEquals(early.id, outcome.flights.first().id)
        assertNotEquals(outcome.flights.first().id, outcome.flights.last().id)
        assertEquals(early.departure?.scheduledUtc, outcome.flights.first().departure?.scheduledUtc)
        assertEquals(later.departure?.scheduledUtc, outcome.flights.last().departure?.scheduledUtc)
    }

    @Test
    fun preservesProviderFailuresWhenNoSourceReturnsTheFlight() = runBlocking {
        val result = firstFlightSearchResults(listOf(
            { Fetch(emptyList()) },
            { Fetch(null, "No flight", 404) },
            { Fetch(null, "Source unavailable", 503) },
        ))
        assertTrue(result.flights.isEmpty())
        assertEquals(listOf("Source unavailable"), result.messages)
    }

    @Test
    fun keepsTwoMovementsWithTheSameNumberAndAirportsForSelection() = runBlocking {
        val early = flight("JFK").copy(departure = FlightEndpoint(iata = "IST", scheduledUtc = "2026-12-07T08:00:00Z"))
        val late = early.copy(departure = early.departure?.copy(scheduledUtc = "2026-12-07T15:00:00Z"))
        val result = firstFlightSearchResults(listOf({ Fetch(listOf(late, early, early)) }))
        assertEquals(2, result.flights.size)
        assertEquals(early.departure?.scheduledUtc, result.flights.first().departure?.scheduledUtc)
        assertEquals(late.departure?.scheduledUtc, result.flights.last().departure?.scheduledUtc)
        assertNotEquals(result.flights.first().id, result.flights.last().id)
        assertEquals(late.departure?.scheduledUtc, SkyGuardRepository.selectRefreshLeg(result.flights, late)?.departure?.scheduledUtc)
    }

    private fun flight(destination: String) = TrackedFlight(
        id = "TK0001_2026-12-07_IST_${destination}",
        flightNumber = "TK0001",
        date = "2026-12-07",
        departure = FlightEndpoint(iata = "IST"),
        arrival = FlightEndpoint(iata = destination),
    )
}
