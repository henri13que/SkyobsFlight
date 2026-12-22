package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AirportIdentityResolverTest {
    @Test
    fun explicitIataAndIcaoResolveToTheSameAirport() {
        val byIata = AirportIdentityResolver.resolveSearchInput("IST")
        val byIcao = AirportIdentityResolver.resolveSearchInput("LTFM")

        assertTrue(byIata.isResolved)
        assertTrue(byIcao.isResolved)
        assertEquals(byIata.airport?.registryKey, byIcao.airport?.registryKey)
    }

    @Test
    fun citiesWithSeveralAirportsAreAmbiguousUntilAirportCodeIsSelected() {
        val istanbul = AirportIdentityResolver.resolveSearchInput("Istanbul")
        val moscow = AirportIdentityResolver.resolveSearchInput("Москва")

        assertEquals(AirportIdentityConfidence.AMBIGUOUS, istanbul.confidence)
        assertFalse(istanbul.isResolved)
        assertTrue(istanbul.candidates.mapNotNull { it.iata }.containsAll(listOf("IST", "SAW")))
        assertEquals(AirportIdentityConfidence.AMBIGUOUS, moscow.confidence)
        assertFalse(moscow.isResolved)
    }

    @Test
    fun boardLabelsResolveKnownAirportNamesWithoutGuessingBetweenAirports() {
        assertEquals("LED", AirportIdentityResolver.resolveBoardAirportLabel("Пулково")?.iata)
        assertEquals("SAW", AirportIdentityResolver.resolveBoardAirportLabel("SAW")?.iata)
        assertEquals("SAW", AirportIdentityResolver.resolveBoardAirportLabel("LTFJ")?.iata)
        assertEquals(null, AirportIdentityResolver.resolveBoardAirportLabel("Москва"))
        assertEquals(null, AirportIdentityResolver.resolveBoardAirportLabel("Неизвестная станция"))
    }

    @Test
    fun scheduleLabelPrefersLocalCityAndKeepsTheAirportCode() {
        val airport = requireNotNull(AirportIdentityResolver.resolveBoardAirportLabel("LED"))

        assertEquals("LED · Санкт-Петербург", scheduleAirportLabel(airport, java.util.Locale.forLanguageTag("ru")))
        assertEquals("LED · ${airport.displayCity(java.util.Locale.ENGLISH)}", scheduleAirportLabel(airport, java.util.Locale.ENGLISH))
        assertEquals("LTFJ · Istanbul", scheduleAirportLabel(null, java.util.Locale.ENGLISH, " ltfj ", " Istanbul ", "Sabiha Gökçen"))
        assertEquals("Unknown airport", scheduleAirportLabel(null, java.util.Locale.ENGLISH, "s12345", fallbackName = "Unknown airport"))
    }

    @Test
    fun conflictingAirportCodesCannotBeResolvedOrMerged() {
        val conflict = AirportIdentityResolver.resolve("IST", "LTFJ")
        val requested = flight("TK1").copy(
            departure = FlightEndpoint(iata = "IST", icao = "LTFJ"),
        ).withNormalizedFlightIdentity()
        val confirmed = flight("TK1").copy(
            departure = FlightEndpoint(iata = "IST"),
        ).withNormalizedFlightIdentity()

        assertEquals(AirportIdentityConfidence.CONFLICT, conflict.confidence)
        assertEquals(null, AviationRegistry.findAirport("IST", "LTFJ", "Istanbul"))
        assertEquals("SVO", AviationRegistry.findAirport("ZZZ", "UUEE", null)?.iata)
        assertFalse(requested.sameFlightInstanceCandidate(confirmed))
    }

    @Test
    fun knownIcaoCanReplaceUnrecognizedIataWhilePreservingProviderValue() {
        val normalized = FlightEndpoint(iata = "ZZZ", icao = "UUEE")
            .withRegistryAirportCodes("fixture")

        assertEquals("SVO", normalized?.iata)
        assertEquals("UUEE", normalized?.icao)
        assertEquals("ZZZ", normalized?.airportIdentityEvidence?.last()?.rawIata)
        assertEquals(AirportIdentityConfidence.EXACT_ICAO, normalized?.airportIdentityEvidence?.last()?.confidence)
    }

    @Test
    fun unknownStandardCodeDoesNotFallBackToAnUnrelatedLocalIdentifier() {
        val unknown = AirportIdentityResolver.resolveProviderCode("ZZZ")

        assertEquals(AirportIdentityConfidence.UNRESOLVED, unknown.confidence)
        assertFalse(unknown.isResolved)
    }

    @Test
    fun yandexStationMustResolveToItsOwnAirportInsteadOfRequestedCityAirport() {
        val sabiha = AirportIdentityResolver.resolveProviderStation(
            rawIata = "SAW",
            rawIcao = "LTFJ",
            stationCode = "SAW",
            title = "Istanbul",
        )
        val conflict = AirportIdentityResolver.resolveProviderStation(
            rawIata = "IST",
            rawIcao = "LTFJ",
            stationCode = "SAW",
            title = "Istanbul",
        )
        val stationCodeConflict = AirportIdentityResolver.resolveProviderStation(
            rawIata = null,
            rawIcao = null,
            stationCode = "IST",
            title = AviationRegistry.findAirport("SAW")?.nameEn,
        )

        assertEquals("SAW", sabiha.airport?.iata)
        assertEquals(AirportIdentityConfidence.CONFLICT, conflict.confidence)
        assertFalse(conflict.isResolved)
        assertEquals(AirportIdentityConfidence.CONFLICT, stationCodeConflict.confidence)
    }

    @Test
    fun carrierCallsignAndIataFlightNumberRemainAliasesOfOneFlight() {
        val marketing = flight("JU0665").withNormalizedFlightIdentity()
        val operating = flight("ASL0665").withNormalizedFlightIdentity()

        assertEquals("JU0665", marketing.flightNumber)
        assertEquals("JU0665", operating.flightNumber)
        assertTrue(marketing.sameFlightIdentity(operating))
        assertTrue(marketing.identityHistory.orEmpty().any { "JU0665" in it.aliases })
    }

    private fun flight(number: String) = TrackedFlight(
        id = number,
        flightNumber = number,
        date = "2026-12-08",
        departure = FlightEndpoint(iata = "TGD", scheduledUtc = "2026-12-08T17:00:00Z"),
        arrival = FlightEndpoint(iata = "BEG", scheduledUtc = "2026-12-08T18:00:00Z"),
    )
}