package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyGuardRepositoryTest {

    private fun flight(
        status: FlightStatus? = FlightStatus.EXPECTED,
        gate: String? = null,
        terminal: String? = null,
        revised: String? = null,
    ) = TrackedFlight(
        id = "SU1124_2026-12-05_SVO",
        flightNumber = "SU1124",
        status = status,
        departure = FlightEndpoint(
            iata = "SVO",
            scheduled = "2026-12-05 11:30+03:00",
            scheduledUtc = "2026-12-05 08:30Z",
            revised = revised?.let { "2026-12-05 $it+03:00" },
            gate = gate,
            terminal = terminal,
        ),
        arrival = FlightEndpoint(iata = "AER"),
    )

    @Test
    fun verifiedTcJjzMetadataIsAvailableWithoutNetwork() {
        val aircraft = AircraftFleetRegistry.find("tcjjz")
        assertEquals(2015, aircraft?.firstFlightYear)
        assertEquals("44122", aircraft?.msn)
        val saved = flight().copy(aircraftReg = "TC-JJZ")
        assertEquals(ageFromFirstFlight("2015-03-23"), saved.ageLabel)
        assertEquals("44122", saved.effectiveMsn)
    }

    @Test
    fun existingRegistrationStillNeedsMissingAge() {
        val saved = flight().copy(
            aircraftReg = "RA-99999", aircraftModel = "Boeing 777-300ER",
            aircraftPhotoUrl = "https://example.com/photo.jpg", aircraftMsn = "44122",
        )
        assertTrue(SkyGuardRepository.needsAircraftDetails(saved))
        val updated = SkyGuardRepository.applyAircraftMeta(saved, SkyGuardRepository.AircraftMeta(
            ageLabel = "11 лет (выпущен в 2015 г.)",
        ))
        assertEquals("11 лет (выпущен в 2015 г.)", updated.ageLabel)
        assertEquals("RA-99999", updated.aircraftReg)
        assertEquals("44122", updated.aircraftMsn)
        assertEquals(saved.aircraftPhotoUrl, updated.aircraftPhotoUrl)
        assertTrue(!SkyGuardRepository.needsAircraftDetails(updated))
    }

    @Test
    fun emptyAgeFieldDoesNotBlockResolvedMetadata() {
        val saved = flight().copy(aircraftReg = "TC-JJZ", aircraftAgeText = "", aircraftMsn = "")
        val updated = SkyGuardRepository.applyAircraftMeta(saved, SkyGuardRepository.AircraftMeta(
            ageLabel = "11 лет", msn = "44122", model = "Boeing 777-300ER",
        ))
        assertEquals("11 лет", updated.ageLabel)
        assertEquals("44122", updated.effectiveMsn)
        assertEquals("Boeing 777-300ER", updated.effectiveAircraftModel)
        assertTrue(!SkyGuardRepository.needsAircraftDetails(flight()))
    }

    @Test
    fun yandexSchedulePreservesAircraftResolvedByStatusProvider() {
        val resolved = flight().copy(
            aircraftReg = "D-AIAB", aircraftModel = "Airbus A321",
            aircraftPhotoUrl = "https://example.com/aircraft.jpg",
            aircraftMsn = "1234", aircraftAgeText = "8 лет",
        )
        val schedule = flight().copy(
            preferYandexSchedule = true, aircraftModel = "Airbus A320",
        )
        val merged = SkyGuardRepository.mergeFresh(resolved, schedule)
        assertEquals(resolved.aircraftReg, merged.aircraftReg)
        assertEquals(resolved.aircraftModel, merged.aircraftModel)
        assertEquals(resolved.aircraftPhotoUrl, merged.aircraftPhotoUrl)
        assertEquals(resolved.aircraftMsn, merged.aircraftMsn)
        assertEquals(resolved.aircraftAgeText, merged.aircraftAgeText)
    }

    @Test
    fun aircraftReplacementClearsPreviousAircraftMetadata() {
        val previous = flight().copy(
            aircraftReg = "D-AIAB", aircraftModel = "Airbus A321",
            aircraftPhotoUrl = "https://example.com/old.jpg",
            aircraftMsn = "1234", aircraftAgeText = "8 лет", aircraftModeS = "abc123",
        )
        val replacement = flight().copy(aircraftReg = "D-AIAC")
        val merged = SkyGuardRepository.mergeFresh(previous, replacement)
        assertEquals("D-AIAC", merged.aircraftReg)
        assertNull(merged.aircraftModel)
        assertNull(merged.aircraftPhotoUrl)
        assertNull(merged.aircraftMsn)
        assertNull(merged.aircraftAgeText)
        assertNull(merged.aircraftModeS)
        val sameAircraft = SkyGuardRepository.mergeFresh(previous, replacement.copy(aircraftReg = "DAIAB"))
        assertEquals(previous.aircraftPhotoUrl, sameAircraft.aircraftPhotoUrl)
    }

    @Test
    fun upsertEnrichesTheSameMovementAcrossCodeshareFlightNumbers() {
        val saved = flight().copy(
            date = "2026-12-05",
            flightNumber = "LH2460",
            callsign = "THY1085",
            operatingCarrierIata = "TK",
            departure = flight().departure?.copy(scheduledUtc = "2026-12-05T08:30:00Z"),
            arrival = flight().arrival?.copy(scheduledUtc = "2026-12-05T11:30:00Z"),
        )
        val refreshed = saved.copy(
            id = "TK1085_2026-12-05_SVO_AER",
            flightNumber = "TK1085",
            callsign = "THY1085",
            status = FlightStatus.DELAYED,
        )

        val result = SkyGuardRepository.upsertFlight(listOf(saved), refreshed)

        assertEquals(1, result.size)
        assertEquals("LH2460", result.single().flightNumber)
        assertEquals(FlightStatus.DELAYED, result.single().status)
    }

    @Test
    fun upsertKeepsDistinctSameDayMovementsWithTheSameFlightNumber() {
        val early = flight().copy(
            date = "2026-12-05",
            departure = flight().departure?.copy(scheduledUtc = "2026-12-05T08:30:00Z"),
            arrival = flight().arrival?.copy(scheduledUtc = "2026-12-05T11:30:00Z"),
        )
        val later = early.copy(
            departure = early.departure?.copy(scheduledUtc = "2026-12-05T15:00:00Z"),
            arrival = early.arrival?.copy(scheduledUtc = "2026-12-05T18:00:00Z"),
        )

        val result = SkyGuardRepository.upsertFlight(listOf(early), later)

        assertEquals(2, result.size)
        assertEquals(2, result.map(TrackedFlight::id).distinct().size)
    }

    @Test
    fun mergeFreshDoesNotReplaceNewerStatusWithOlderProviderObservation() {
        val saved = flight(FlightStatus.DELAYED).copy(
            statusRaw = "Delayed",
            statusSource = "AeroDataBox",
            statusUpdatedAt = 2_000L,
        )
        val stale = flight(FlightStatus.ARRIVED).copy(
            statusRaw = "Landed",
            statusSource = "VariFlight",
            statusUpdatedAt = 1_000L,
        )

        val merged = SkyGuardRepository.mergeFresh(saved, stale)

        assertEquals(FlightStatus.DELAYED, merged.status)
        assertEquals("AeroDataBox", merged.statusSource)
        assertEquals(2_000L, merged.statusUpdatedAt)
        assertEquals(2, merged.statusObservations?.size)
    }

    @Test
    fun newerStatusObservationReplacesOlderStatusAndKeepsBothSources() {
        val saved = flight(FlightStatus.DELAYED).copy(
            statusRaw = "Delayed",
            statusSource = "AeroDataBox",
            statusUpdatedAt = 2_000L,
        )
        val newer = flight(FlightStatus.ARRIVED).copy(
            statusRaw = "Landed",
            statusSource = "VariFlight",
            statusUpdatedAt = 3_000L,
        )

        val merged = SkyGuardRepository.mergeFresh(saved, newer)

        assertEquals(FlightStatus.ARRIVED, merged.status)
        assertEquals("VariFlight", merged.statusSource)
        assertEquals(3_000L, merged.statusUpdatedAt)
        assertEquals(2, merged.statusObservations?.size)
    }

    @Test
    fun olderScheduleResponseDoesNotRollbackTimesWhenItsStatusIsNewer() {
        val saved = flight().copy(
            scheduleSource = "AeroDataBox",
            scheduleUpdatedAt = 3_000L,
        )
        val staleSchedule = saved.copy(
            scheduleSource = "AviationStack",
            scheduleUpdatedAt = 2_000L,
            departure = saved.departure?.copy(
                scheduled = "2026-12-05T09:30:00Z",
                scheduledUtc = "2026-12-05T09:30:00Z",
            ),
            status = FlightStatus.DELAYED,
            statusRaw = "Delayed",
            statusSource = "VariFlight",
            statusUpdatedAt = 4_000L,
        )

        val merged = SkyGuardRepository.mergeFresh(saved, staleSchedule)

        assertEquals(saved.departure?.scheduledUtc, merged.departure?.scheduledUtc)
        assertEquals(FlightStatus.DELAYED, merged.status)
        assertEquals("VariFlight", merged.statusSource)
    }

    @Test
    fun newerScheduleResponseCanUpdateTheSavedSchedule() {
        val saved = flight().copy(scheduleSource = "AeroDataBox", scheduleUpdatedAt = 2_000L)
        val newerSchedule = saved.copy(
            scheduleSource = "AviationStack",
            scheduleUpdatedAt = 3_000L,
            departure = saved.departure?.copy(
                scheduled = "2026-12-05T09:30:00Z",
                scheduledUtc = "2026-12-05T09:30:00Z",
            ),
        )

        val merged = SkyGuardRepository.mergeFresh(saved, newerSchedule)

        assertEquals("2026-12-05T09:30:00Z", merged.departure?.scheduledUtc)
        assertEquals("AviationStack", merged.scheduleSource)
    }

    @Test
    fun normalizesFlightNumber() {
        assertEquals("SU1124", SkyGuardRepository.normalizeFlightNumber(" su 1124 "))
        assertEquals("S72039", SkyGuardRepository.normalizeFlightNumber("S7-2039"))
        listOf("tk1", "TK01", "TK001", "TK0001", "TK-1").forEach {
            assertEquals("TK0001", SkyGuardRepository.normalizeFlightNumber(it))
        }
        assertEquals("", SkyGuardRepository.normalizeFlightNumber("TК1"))
        assertEquals("", SkyGuardRepository.normalizeFlightNumber("TK10000"))
        assertEquals("TK0010", SkyGuardRepository.normalizeFlightNumber("TK10"))
        assertEquals(
            SkyGuardRepository.flightTrackingKey("TK1_2026-12-06_IST"),
            SkyGuardRepository.flightTrackingKey("TK0001_2026-12-06_IST"),
        )
    }

    @Test
    fun matchesYandexFlightNumberSpacingAndLeadingZeros() {
        val variants = listOf(
            "lh1", "LH01", "LH001", "LH0001", "LH 1", "lh 01",
            "LH 0001", "LH\u00A01", "LH\u202F01", "LH\u20070001",
        )
        variants.forEach { number ->
            assertEquals("LH0001", SkyGuardRepository.normalizeFlightNumber(number))
        }
        assertEquals("", SkyGuardRepository.normalizeFlightNumber("LН 1"))
        assertEquals("", SkyGuardRepository.normalizeFlightNumber("LH 1 2"))
        assertEquals("LH0010", SkyGuardRepository.normalizeFlightNumber("LH 10"))
    }

    @Test
    fun resolvesBoardArrivalUsingArrivalTimeAndPreviousDepartureDay() {
        val full = flight().copy(
            date = "2026-12-05",
            arrival = FlightEndpoint(iata = "AER", scheduled = "2026-12-06T01:00:00+03:00"),
        )
        val board = full.copy(
            date = null,
            departure = FlightEndpoint(),
            pendingArrivalLookup = true,
        )
        assertEquals(full, SkyGuardRepository.selectBoardFlight(listOf(full), board, false))
        assertNull(SkyGuardRepository.selectBoardFlight(
            listOf(full.copy(arrival = full.arrival?.copy(iata = "DME"))), board, false,
        ))
        assertNull(SkyGuardRepository.selectBoardFlight(
            listOf(full.copy(arrival = full.arrival?.copy(scheduled = "2026-12-06T02:00:00+03:00"))),
            board, false,
        ))
    }

    @Test
    fun nearbyBoardTimeRequiresBothAirportsAndAnUnambiguousMovement() {
        val full = flight().copy(date = "2026-12-05")
        val time = requireNotNull(full.departure?.scheduledInstant)
        fun later(minutes: Long) = full.copy(
            departure = full.departure?.copy(scheduled = null, scheduledUtc = time.plusSeconds(minutes * 60).toString()),
        )

        assertEquals(later(5), SkyGuardRepository.selectBoardFlight(listOf(later(5)), full, true))
        assertNull(SkyGuardRepository.selectBoardFlight(listOf(later(6)), full, true))
        assertNull(SkyGuardRepository.selectBoardFlight(listOf(later(3), later(4)), full, true))
        assertNull(SkyGuardRepository.selectBoardFlight(listOf(later(3)), full.copy(arrival = null), true))
        assertEquals(full, SkyGuardRepository.selectRefreshLeg(listOf(later(3), full), full))
        assertNull(SkyGuardRepository.selectRefreshLeg(listOf(later(3), later(4)), full))
    }

    @Test
    fun incomingBoardHintUsesLocalDepartureDateAndOriginalDirection() {
        val arrival = AdbFidsItemDto(
            number = "TK1085",
            oppositeScheduledTime = "2026-12-06T23:30:00+03:00",
            movement = AdbMovementDto(airport = AdbAirportDto(iata = "IST")),
        )
        assertEquals("IST" to "TGD", SkyGuardRepository.boardRouteHint("TGD", "2026-12-07", false, arrival, "2026-12-06"))
        assertNull(SkyGuardRepository.boardRouteHint("TGD", "2026-12-07", false, arrival, "2026-12-07"))
        assertNull(SkyGuardRepository.boardRouteHint("TGD", "2026-12-07", false,
            arrival.copy(oppositeScheduledTime = null), "2026-12-06"))
        assertEquals("TGD" to "IST", SkyGuardRepository.boardRouteHint("TGD", "2026-12-07", true, arrival, "2026-12-07"))
    }

    @Test
    fun recentlyResolvedScheduleCanBeReusedWhileStatusIsFetched() {
        val flight = flight().copy(
            scheduleUpdatedAt = 1_000L, scheduleSource = "Яндекс.Расписания",
            arrival = FlightEndpoint(iata = "AER", scheduled = "2026-12-05T13:30:00+03:00"),
        )
        assertTrue(SkyGuardRepository.hasRecentPublishedSchedule(flight, 120_999L))
        assertFalse(SkyGuardRepository.hasRecentPublishedSchedule(flight, 121_000L))
        assertFalse(SkyGuardRepository.hasRecentPublishedSchedule(flight.copy(arrival = null), 2_000L))
        assertFalse(SkyGuardRepository.hasRecentPublishedSchedule(flight.copy(scheduleSource = "AeroDataBox"), 2_000L))
    }

    @Test
    fun rejectsAmbiguousOrIncompleteBoardRoutes() {
        val full = flight().copy(date = "2026-12-05")
        val board = full.copy(arrival = FlightEndpoint())
        assertEquals(full, SkyGuardRepository.selectBoardFlight(listOf(full), board, true))
        assertNull(SkyGuardRepository.selectBoardFlight(
            listOf(full, full.copy(arrival = FlightEndpoint(iata = "DME"))), board, true,
        ))
        assertNull(SkyGuardRepository.selectBoardFlight(listOf(board), board, true))
        assertNull(SkyGuardRepository.selectBoardFlight(
            listOf(full.copy(flightNumber = "SU1125")), board, true,
        ))
    }

    @Test
    fun parsesAeroDataBoxTimes() {
        assertEquals("11:30", timeOf("2026-12-05 11:30+03:00"))
        assertEquals("08:30", timeOf("2026-12-05T08:30:00+00:00"))
        assertEquals(45, minutesBetween("2026-12-05 08:30Z", "2026-12-05 12:15+03:00"))
        assertNull(timeOf(null))
    }

    @Test
    fun noChangesForIdenticalFlights() {
        assertTrue(FlightChangeDetector.detect(flight(), flight()).isEmpty())
    }

    @Test
    fun detectsStatusChange() {
        val changes = FlightChangeDetector.detect(flight(FlightStatus.EXPECTED), flight(FlightStatus.EN_ROUTE))
        assertEquals(listOf(FlightChange.Kind.STATUS), changes.map { it.kind })
    }

    @Test
    fun detectsDelayOnlyOnce() {
        val delayed = flight(revised = "12:15")
        assertEquals(45, delayed.departure?.delayMinutes)
        assertEquals(listOf(FlightChange.Kind.DELAY), FlightChangeDetector.detect(flight(), delayed).map { it.kind })
        // та же задержка при следующем обновлении — без повторного уведомления
        assertTrue(FlightChangeDetector.detect(delayed, delayed).isEmpty())
    }

    @Test
    fun detectsGateAndTerminalChange() {
        val kinds = FlightChangeDetector.detect(flight(gate = "12", terminal = "B"), flight(gate = "28", terminal = "C")).map { it.kind }
        assertEquals(setOf(FlightChange.Kind.GATE, FlightChange.Kind.TERMINAL), kinds.toSet())
    }

    @Test
    fun mapsAeroDataBoxStatuses() {
        assertEquals(FlightStatus.EN_ROUTE, FlightStatus.fromAeroDataBox("EnRoute"))
        assertEquals(FlightStatus.CANCELED, FlightStatus.fromAeroDataBox("CanceledUncertain"))
        assertEquals(FlightStatus.UNKNOWN, FlightStatus.fromAeroDataBox("SomethingNew"))
        assertNull(FlightStatus.fromAeroDataBox(null))
    }

    @Test
    fun resolvesAirportsFromRegistry() {
        val svo = AviationRegistry.findAirport("SVO")
        assertNotNull(svo)
        assertEquals("UUEE", svo?.icao)
        assertEquals("Москва", svo?.cityRu)

        val aeroflot = AviationRegistry.findAirline("SU")
        assertNotNull(aeroflot)
        assertEquals("AFL", aeroflot?.icao)
        assertEquals("Аэрофлот", aeroflot?.nameRu)
    }

    @Test
    fun normalizesBothAirportStandardsOnTrackedFlightEndpoints() {
        val flight = flight().copy(
            departure = FlightEndpoint(iata = "SVO"),
            arrival = FlightEndpoint(iata = "URSS"),
        ).withNormalizedFlightIdentity()

        assertEquals("SVO", flight.departure?.iata)
        assertEquals("UUEE", flight.departure?.icao)
        assertEquals("AER", flight.arrival?.iata)
        assertEquals("URSS", flight.arrival?.icao)
        assertEquals("SVO", flight.departure.airportKey())
        assertEquals("AER", flight.arrival.airportKey())
    }

    @Test
    fun calculatesFlightDistanceAndEffectiveCoordinates() {
        val f = flight()
        val dist = f.distanceKm
        assertNotNull(dist)
        assertTrue("Distance SVO -> AER should be ~1300-1500km", dist in 1300..1500)
    }

    @Test
    fun decodesMetarPhenomena() {
        assertEquals("Сильный снег, дымка", decodeMetarPhenomenaRu("+SN BR"))
        assertEquals("Гроза", decodeMetarPhenomenaRu("TS"))
        assertNull(decodeMetarPhenomenaRu(null))
    }

    @Test
    fun resolvesAircraftAgeFromRegistry() {
        val details = AircraftFleetRegistry.find("RA-89015")
        assertNotNull(details)
        assertEquals("95029", details?.msn)
        assertEquals(2013, details?.firstFlightYear)
        assertTrue(details?.ageLabel?.contains("первый полёт в 2013 г.") == true)

        val f = flight().copy(aircraftReg = "RA-89015")
        assertNotNull(f.aircraftDetails)
        assertEquals("Sukhoi Superjet 100-95B", f.effectiveAircraftModel)
        assertEquals("95029", f.effectiveMsn)
    }

    @Test
    fun formatsAircraftAgeGrammatically() {
        assertEquals("Новый борт (< 1 года)", formatAircraftAge(0))
        assertEquals("1 год", formatAircraftAge(1))
        assertEquals("3 года", formatAircraftAge(3))
        assertEquals("12 лет (выпущен в 2014 г.)", formatAircraftAge(12, 2014))
        assertEquals("21 год (выпущен в 2005 г.)", formatAircraftAge(21, 2005))
        assertNull(ageFromYear(1900))
        assertNotNull(ageFromYear(2018))
    }

    @Test
    fun prefersNetworkAgeAndMsnOverNullRegistry() {
        val f = flight().copy(
            aircraftReg = "RA-99999",
            aircraftAgeText = "8 лет (выпущен в 2018 г.)",
            aircraftMsn = "12345",
        )
        assertEquals("8 лет (выпущен в 2018 г.)", f.ageLabel)
        assertEquals("12345", f.effectiveMsn)
    }

    @Test
    fun parsesTar1090CsvLineWithYear() {
        val row = SkyGuardRepository.parseTar1090CsvLine("151FE4;RA-73700;B738;0;Boeing 737-800;2017;Aeroflot")
        assertNotNull(row)
        assertEquals("RA73700", row?.normReg)
        assertEquals("151fe4", row?.hex)
        assertEquals(2017, row?.year)
        assertEquals("Boeing 737-800", row?.model)

        val withoutYear = SkyGuardRepository.parseTar1090CsvLine("151FE4;RA-73700;B738;0;Boeing 737-800;;Aeroflot")
        assertNotNull(withoutYear)
        assertNull(withoutYear?.year)
        assertEquals("Boeing 737-800", withoutYear?.model)
    }

    @Test
    fun parsesAirfleetsPageText() {
        val meta = SkyGuardRepository.parseAirfleetsText("Boeing 737-800 MSN 41200 First flight : 15/09/2017 Age : 9.2 years")
        assertNotNull(meta)
        assertEquals("41200", meta?.msn)
        assertTrue(meta?.ageLabel?.contains("выпущен в 2017 г.") == true)

        val ageOnly = SkyGuardRepository.parseAirfleetsText("Airbus A320 Age : 11.4 years")
        assertEquals("11 лет", ageOnly?.ageLabel)
    }

    @Test
    fun calculatesActualVsScheduledDiffAndFlightDurations() {
        val f = TrackedFlight(
            id = "SU1124_2026-12-05_SVO",
            flightNumber = "SU1124",
            date = "2026-12-05",
            departure = FlightEndpoint(
                iata = "SVO",
                scheduled = "2026-12-05 10:00+03:00",
                scheduledUtc = "2026-12-05 07:00Z",
                revised = "2026-12-05 10:15+03:00",
                revisedUtc = "2026-12-05 07:15Z",
                actual = "2026-12-05 10:20+03:00",
                actualUtc = "2026-12-05 07:20Z",
            ),
            arrival = FlightEndpoint(
                iata = "AER",
                scheduled = "2026-12-05 13:30+03:00",
                scheduledUtc = "2026-12-05 10:30Z",
                revised = "2026-12-05 13:25+03:00",
                revisedUtc = "2026-12-05 10:25Z",
                actual = "2026-12-05 13:20+03:00",
                actualUtc = "2026-12-05 10:20Z",
            ),
        )

        assertEquals(20, f.departure?.actualDiffMinutes)   // +20 мин позже расписания
        assertEquals(-10, f.arrival?.actualDiffMinutes)    // -10 мин быстрее расписания
        assertEquals(210, f.scheduledFlightMinutes)        // 3 ч 30 мин по расписанию
        assertEquals(190, f.estimatedFlightMinutes)        // 3 ч 10 мин расчётное (10:15 -> 13:25)
        assertEquals(180, f.actualFlightMinutes)           // 3 ч 00 мин фактическое (10:20 -> 13:20)
    }

    @Test
    fun selectRefreshLegHandlesScheduleShiftsMidnightRolloverDiversionAndRejectsYesterdayTodayMix() {
        val base = TrackedFlight(
            id = "TK2_2027-05-10_IST_JFK",
            flightNumber = "TK2",
            date = "2027-05-10",
            departure = FlightEndpoint(iata = "IST", scheduled = "2027-05-10T23:30:00+03:00", timeZoneId = "Europe/Istanbul"),
            arrival = FlightEndpoint(iata = "JFK", scheduled = "2027-05-11T03:30:00-04:00", timeZoneId = "America/New_York"),
        )
        // Cross-midnight shift: 23:30 -> 00:15 next local day (+45 min)
        val crossMidnight = base.copy(
            date = "2027-05-11",
            departure = base.departure?.copy(scheduled = "2027-05-11T00:15:00+03:00"),
        )
        assertEquals(crossMidnight, SkyGuardRepository.selectRefreshLeg(listOf(crossMidnight), base))

        // Yesterday vs Today (24h apart) MUST NEVER mix!
        val dayBase = base.copy(
            departure = base.departure?.copy(scheduled = "2027-05-10T10:00:00+03:00"),
        )
        val yesterday = dayBase.copy(
            date = "2027-05-09",
            departure = dayBase.departure?.copy(scheduled = "2027-05-09T10:00:00+03:00"),
        )
        val tomorrow = dayBase.copy(
            date = "2027-05-11",
            departure = dayBase.departure?.copy(scheduled = "2027-05-11T10:00:00+03:00"),
        )
        assertNull(SkyGuardRepository.selectRefreshLeg(listOf(yesterday, tomorrow), dayBase))

        // Same-day schedule shift (+45 min)
        val shifted = dayBase.copy(departure = dayBase.departure?.copy(scheduled = "2027-05-10T10:45:00+03:00"))
        assertEquals(shifted, SkyGuardRepository.selectRefreshLeg(listOf(shifted), dayBase))

        // Confirmed diversion (different destination airport with DIVERTED status)
        val diverted = dayBase.copy(
            arrival = FlightEndpoint(iata = "ESB", scheduled = "2027-05-10T11:30:00+03:00", timeZoneId = "Europe/Istanbul"),
            status = FlightStatus.DIVERTED,
        )
        val nonDivertedWrongDest = diverted.copy(status = FlightStatus.SCHEDULED)
        assertNull(SkyGuardRepository.selectRefreshLeg(listOf(nonDivertedWrongDest), dayBase))
        assertEquals(diverted, SkyGuardRepository.selectRefreshLeg(listOf(diverted), dayBase))

        // Unknown scheduled time matches unique leg on same local date and rejects ambiguous pair
        val unknownTime = dayBase.copy(departure = dayBase.departure?.copy(scheduled = null, scheduledUtc = null))
        assertEquals(shifted, SkyGuardRepository.selectRefreshLeg(listOf(shifted), unknownTime))
        val secondSameDay = dayBase.copy(departure = dayBase.departure?.copy(scheduled = "2027-05-10T20:00:00+03:00"))
        assertNull(SkyGuardRepository.selectRefreshLeg(listOf(shifted, secondSameDay), unknownTime))
    }
}
