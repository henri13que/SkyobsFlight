package com.skyguard.flight

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class FlightPollingTest {
    private val now = Instant.parse("2026-12-06T12:00:00Z").toEpochMilli()
    private fun flight(minutesToDeparture: Long, status: FlightStatus = FlightStatus.EXPECTED) =
        TrackedFlight(
            id = "LH0001_2026-12-06_FRA", flightNumber = "LH0001",
            date = "2026-12-06", status = status,
            departure = FlightEndpoint(iata = "FRA", scheduled = Instant.ofEpochMilli(now + minutesToDeparture * 60_000).toString()),
            arrival = FlightEndpoint(iata = "LHR", scheduled = Instant.ofEpochMilli(now + (minutesToDeparture + 120) * 60_000).toString()),
        )

    @Test fun intervalsRespectTimeBoundaries() {
        assertEquals(6 * 60 * 60_000L, FlightPolling.intervalMillis(flight(1441), now))
        val distant = FlightPollState(attemptedAt = now)
        assertFalse(FlightPolling.due(flight(4320), distant, now + 6 * 60 * 60_000L - 1, false))
        assertTrue(FlightPolling.due(flight(4320), distant, now + 6 * 60 * 60_000L, false))
        assertEquals(120 * 60_000L, FlightPolling.intervalMillis(flight(1440), now))
        assertEquals(120 * 60_000L, FlightPolling.intervalMillis(flight(241), now))
        assertEquals(25 * 60_000L, FlightPolling.intervalMillis(flight(240), now))
        assertEquals(25 * 60_000L, FlightPolling.intervalMillis(flight(61), now))
        assertEquals(7 * 60_000L, FlightPolling.intervalMillis(flight(60), now))
    }

    @Test fun schedulePollingHasItsOwnDeadlineInsteadOfFollowingStatusAttempts() {
        val f = flight(60)
        val statusJustChecked = FlightPollState(attemptedAt = now)

        assertFalse(FlightPolling.due(f, statusJustChecked, now + 60_000L, false))
        assertTrue(FlightPolling.scheduleDue(f, statusJustChecked, now + 60_000L, manual = false))

        val scheduleJustChecked = statusJustChecked.copy(scheduleAttemptedAt = now)
        assertFalse(FlightPolling.scheduleDue(f, scheduleJustChecked, now + 6 * 60_000L, manual = false))
        assertTrue(FlightPolling.scheduleDue(f, scheduleJustChecked, now + 7 * 60_000L, manual = false))
    }

    @Test fun openSkyTelemetryPollingHasItsOwnDeadline() {
        val airborne = flight(-60, FlightStatus.EN_ROUTE)
        val passengerStatusJustChecked = FlightPollState(attemptedAt = now)

        assertFalse(FlightPolling.due(airborne, passengerStatusJustChecked, now + 60_000L, false))
        assertTrue(FlightPolling.openSkyDue(airborne, passengerStatusJustChecked, now, manual = false))

        val openSkyJustChecked = passengerStatusJustChecked.copy(openSkyAttemptedAt = now)
        assertFalse(FlightPolling.openSkyDue(airborne, openSkyJustChecked, now + 89_000L, manual = false))
        assertTrue(FlightPolling.openSkyDue(airborne, openSkyJustChecked, now + 90_000L, manual = false))
    }

    @Test fun enRouteUsesArrivalAndDelayedFlightNeverExpiresBySchedule() {
        assertEquals(30 * 60_000L, FlightPolling.intervalMillis(flight(-30, FlightStatus.EN_ROUTE), now))
        assertEquals(10 * 60_000L, FlightPolling.intervalMillis(flight(-60, FlightStatus.EN_ROUTE), now))
        assertEquals(5 * 60_000L, FlightPolling.intervalMillis(flight(-118, FlightStatus.EN_ROUTE), now))
        assertEquals(7 * 60_000L, FlightPolling.intervalMillis(flight(-600, FlightStatus.DELAYED), now))
        assertNotNull(FlightPolling.intervalMillis(flight(-600, FlightStatus.DIVERTED), now))
    }

    @Test fun adaptiveSkyPollingAndTouchdownTriggerSaveQuota() {
        assertEquals(180_000L, FlightPolling.openSkyIntervalMillis(flight(-30, FlightStatus.EN_ROUTE), now))
        assertEquals(90_000L, FlightPolling.openSkyIntervalMillis(flight(-70, FlightStatus.EN_ROUTE), now))
        assertEquals(45_000L, FlightPolling.openSkyIntervalMillis(flight(-110, FlightStatus.EN_ROUTE), now))

        val approaching = flight(-115, FlightStatus.EN_ROUTE).copy(
            arrival = FlightEndpoint(
                iata = "LHR",
                lat = 51.47,
                lon = -0.454,
                scheduled = Instant.ofEpochMilli(now + 5 * 60_000).toString(),
            ),
            live = LiveTelemetry(lat = 51.475, lon = -0.46, onGround = true, source = "adsb.lol", fetchedAt = now - 5_000L),
        )
        assertTrue(FlightPolling.detectLandingTrigger(approaching, now))
        assertEquals(180_000L, FlightPolling.intervalMillis(approaching, now))
        assertFalse(FlightPolling.detectLandingTrigger(approaching.copy(
            live = approaching.live!!.copy(lat = 50.0, lon = 2.0),
        ), now))
        assertFalse(FlightPolling.detectLandingTrigger(approaching.copy(
            live = approaching.live!!.copy(onGround = false, altitudeM = 9500, speedKmh = 820),
        ), now))
    }

    @Test fun earlyLandingThirtyMinutesBeforeEtaTriggersFastPoll() {
        // Without ADS-B: ETA - 30 min switches from 10 min to 5 min approach polling.
        assertEquals(5 * 60_000L, FlightPolling.intervalMillis(flight(-90, FlightStatus.EN_ROUTE), now))
        // With ADS-B touchdown 30 min early: triggers 3 min confirming poll immediately.
        val earlyTouchdown = flight(-90, FlightStatus.EN_ROUTE).copy(
            arrival = FlightEndpoint(
                iata = "LHR",
                lat = 51.47,
                lon = -0.454,
                scheduled = Instant.ofEpochMilli(now + 30 * 60_000).toString(),
            ),
            live = LiveTelemetry(lat = 51.472, lon = -0.455, onGround = true, source = "adsb.lol", fetchedAt = now - 5_000L),
        )
        assertTrue(FlightPolling.detectLandingTrigger(earlyTouchdown, now))
        assertEquals(FlightPolling.LANDING_TRIGGER_COOLDOWN, FlightPolling.intervalMillis(earlyTouchdown, now))
    }

    @Test fun variFlightControlAndFollowUpRunAtTenAndFifteenMinuteBoundaries() {
        val f = flight(10)
        val control = variFlightPhase(f, FlightPollState(), now)
        assertEquals(VariFlightPhase.CONTROL, control)

        val changed = FlightPollState(
            variFlightAttemptedAt = now,
            variFlightControlChecked = true,
            variFlightFollowUp = true,
            variFlightNextAttemptAt = now + VARIFLIGHT_FOLLOW_UP_INTERVAL_MS,
        )
        assertNull(variFlightPhase(f, changed, now + VARIFLIGHT_FOLLOW_UP_INTERVAL_MS - 1))
        assertEquals(VariFlightPhase.FOLLOW_UP, variFlightPhase(f, changed, now + VARIFLIGHT_FOLLOW_UP_INTERVAL_MS))
        assertNull(variFlightPhase(f.copy(status = FlightStatus.DEPARTED), changed, now + VARIFLIGHT_FOLLOW_UP_INTERVAL_MS))
    }

    @Test fun manualCooldownAndRestartState() {
        val f = flight(100)
        val persisted = FlightPollState(attemptedAt = now)
        assertFalse(FlightPolling.due(f, persisted, now + 119_999, true))
        assertTrue(FlightPolling.due(f, persisted, now + 120_000, true))
        assertFalse(FlightPolling.due(f, persisted, now + 120_000, false))
        assertTrue(FlightPolling.due(f, persisted, now - 1, true))
    }

    @Test fun landingStopsPollingAndArchivesAfterOneHour() {
        val arrived = flight(-120, FlightStatus.ARRIVED).copy(statusUpdatedAt = now, isPinnedForWidget = true)
        val state = FlightPollState()
        assertFalse(FlightPolling.due(arrived, state, now, false))
        assertFalse(FlightPolling.due(arrived, state, now + 20 * 60_000, true))
        assertFalse(arrived.shouldArchiveAfterLanding(now + 3_599_999L))
        assertTrue(arrived.shouldArchiveAfterLanding(now + 3_600_000L))

        val actual = flight(-120, FlightStatus.EN_ROUTE).copy(
            arrival = FlightEndpoint(iata = "LHR", actualUtc = Instant.ofEpochMilli(now).toString()),
        )
        assertFalse(FlightPolling.due(actual, state, now, true))
        assertTrue(actual.shouldArchiveAfterLanding(now + 3_600_000L))
        assertFalse(actual.copy(status = FlightStatus.DIVERTED).shouldArchiveAfterLanding(now + 3_600_000L))
        assertFalse(FlightPolling.due(flight(0, FlightStatus.CANCELED), state, now, true))
    }

    @Test fun livePassWindowUsesExpectedDepartureAndClosesOnConfirmedDeparture() {
        assertNull(flight(181).liveWindow(now))
        assertTrue(flight(180).liveWindow(now)?.offerPass == true)
        assertTrue(flight(180).liveWindow(now)?.promote == true)
        assertTrue(flight(0, FlightStatus.BOARDING).liveWindow(now)?.offerPass == true)
        assertTrue(flight(0, FlightStatus.BOARDING).liveWindow(now)?.promote == true)
        assertFalse(flight(-1, FlightStatus.EN_ROUTE).liveWindow(now)?.offerPass == true)
        assertNull(flight(-120, FlightStatus.ARRIVED).liveWindow(now))
        val delayed = flight(90, FlightStatus.DELAYED)
        val revised = delayed.copy(departure = delayed.departure?.copy(revisedUtc = Instant.ofEpochMilli(now + 181 * 60_000L).toString()))
        assertNull(revised.liveWindow(now))
    }

    @Test fun movingPublishedOrEstimatedDepartureTriggersOneTimeChange() {
        val original = flight(4320)
        val changed = flight(4330)
        assertEquals(listOf(FlightChange.Kind.DEPARTURE_TIME), FlightChangeDetector.detect(original, changed).map { it.kind })
        // Estimated shifts <= 15 min stay silent; > 15 min triggers DEPARTURE_TIME.
        val minorRevised = original.copy(departure = original.departure?.copy(
            revisedUtc = Instant.ofEpochMilli(now + 4305 * 60_000L).toString(),
        ))
        assertTrue(FlightChangeDetector.detect(original, minorRevised).isEmpty())
        val majorRevised = original.copy(departure = original.departure?.copy(
            revisedUtc = Instant.ofEpochMilli(now + 4300 * 60_000L).toString(),
        ))
        assertEquals(listOf(FlightChange.Kind.DEPARTURE_TIME), FlightChangeDetector.detect(original, majorRevised).map { it.kind })
        assertTrue(FlightChangeDetector.detect(changed, changed).isEmpty())
    }

    @Test fun pollKeyIsStableForTheFlightInstanceWhenScheduleDetailsChange() {
        val f = flight(10)
        assertEquals(FlightPolling.key(f), FlightPolling.key(f.copy(flightNumber = "LH 1")))
        assertEquals(FlightPolling.key(f), FlightPolling.key(f.copy(date = "2026-12-07", departure = f.departure?.copy(
            scheduled = "2026-12-07T12:00:00Z",
        ))))
        assertNotEquals(FlightPolling.key(f), FlightPolling.key(f.copy(id = "another-instance")))
        assertEquals(FlightPolling.key(f), FlightPolling.key(f.copy(
            departure = f.departure?.copy(iata = " fra "), arrival = f.arrival?.copy(iata = "lhr"),
        )))
    }

    @Test fun progressSupportsYandexIsoTimesAndPreservesActualPhase() {
        val airborne = flight(-60, FlightStatus.EN_ROUTE)
        assertEquals(0.5f, flightProgress(airborne, now).fraction, 0.001f)
        val scheduleOnly = flightProgress(flight(-60), now)
        assertEquals(0.5f, scheduleOnly.fraction, 0.001f)
        assertTrue(scheduleOnly.label.startsWith("По плану"))
        assertEquals(0f, flightProgress(flight(-60, FlightStatus.DELAYED), now).fraction)
        assertEquals("Отменён", flightProgress(flight(-60, FlightStatus.CANCELED), now).label)
        assertEquals(1f, flightProgress(flight(-60, FlightStatus.ARRIVED), now).fraction)
        assertEquals(0.99f, flightProgress(flight(-200, FlightStatus.EN_ROUTE), now).fraction)
    }

    @Test fun backoffSupportsSecondsHttpDateAndEscalation() {
        assertEquals(15 * 60_000L, RequestBackoff.delayMillis(null, null, 1, now))
        assertEquals(30 * 60_000L, RequestBackoff.delayMillis(503, null, 2, now))
        assertEquals(30 * 60_000L, RequestBackoff.delayMillis(429, "invalid", 1, now))
        assertEquals(3600_000L, RequestBackoff.delayMillis(429, "3600", 1, now))
        assertEquals(3600_000L, RequestBackoff.delayMillis(429, "Sun, 6 Dec 2026 13:00:00 GMT", 1, now))
    }

    @Test fun takeoffTriggerAndHonestInboundMapLabel() {
        val depScheduled = Instant.ofEpochMilli(now - 5 * 60_000L).toString()
        val climbingObs = LiveTelemetry(
            lat = 55.45, lon = 37.05, altitudeM = 950, speedKmh = 360,
            onGround = false, source = "ADSB.lol", fetchedAt = now - 30_000L,
            openSky = OpenSkyDetails(
                icao24 = "4ba94b", callsign = "THY409", originCountry = "Turkey",
                lastContact = now / 1000, barometricMeters = 950.0, geometricMeters = 980.0,
                verticalRate = 8.0, spi = false, positionSource = 0, category = 0,
                sensors = null, snapshotAt = now / 1000,
            ),
        )
        val preDep = TrackedFlight(
            id = "tk410", flightNumber = "TK0410", status = FlightStatus.EXPECTED,
            departure = FlightEndpoint(iata = "VKO", lat = 55.5915, lon = 37.2615, scheduledUtc = depScheduled),
            arrival = FlightEndpoint(iata = "IST", lat = 41.2753, lon = 28.7519),
            aircraftReg = "TC-JSK",
            live = climbingObs,
        )
        assertTrue(FlightPolling.detectTakeoffTrigger(preDep, now))
        assertFalse(FlightPolling.detectTakeoffTrigger(preDep.copy(live = climbingObs.copy(onGround = true, altitudeM = 0, speedKmh = 20)), now))
        // Pre-departure map label must NEVER call inbound THY409 as TK0410
        assertEquals(
            "Inbound aircraft · THY409",
            com.skyguard.flight.ui.mapAircraftTitle(preDep, climbingObs, now, "Inbound aircraft"),
        )
        // Once departed, label switches to our flight number
        val departed = preDep.copy(status = FlightStatus.EN_ROUTE)
        assertEquals(
            "TK0410",
            com.skyguard.flight.ui.mapAircraftTitle(departed, climbingObs, now, "Inbound aircraft"),
        )
    }

    @Test fun landingTriggerIgnoresStaleAdsbAndExtendedPostEtaApproachWindow() {
        val depScheduled = Instant.ofEpochMilli(now - 140 * 60_000L).toString()
        val arrScheduled = Instant.ofEpochMilli(now - 40 * 60_000L).toString()
        val staleObs = LiveTelemetry(
            lat = 41.28, lon = 28.75, altitudeM = 500, speedKmh = 200,
            onGround = false, source = "ADSB.lol", fetchedAt = now - 25 * 60_000L,
        )
        val airborneOverdue = TrackedFlight(
            id = "tk411", flightNumber = "TK411", status = FlightStatus.EN_ROUTE,
            departure = FlightEndpoint(iata = "VKO", lat = 55.59, lon = 37.26, actualUtc = depScheduled),
            arrival = FlightEndpoint(iata = "IST", lat = 41.2753, lon = 28.7519, scheduledUtc = arrScheduled),
            live = staleObs,
        )
        assertFalse("Stale (>15m) ADS-B must not trigger landing", FlightPolling.detectLandingTrigger(airborneOverdue, now))
        assertEquals(
            "40 min past ETA still keeps 5-min approach polling",
            5 * 60_000L,
            FlightPolling.intervalMillis(airborneOverdue, now, manual = false, economy = false),
        )
    }

    @Test fun incompleteSecondarySourceCannotRegressConfirmedLifecycleAndDiversionClearsArrivalBelt() {
        val arrived = TrackedFlight(
            id = "su100", flightNumber = "SU100", status = FlightStatus.ARRIVED,
            statusSource = "OAG Flight Info", statusUpdatedAt = now - 120_000L,
            departure = FlightEndpoint(iata = "SVO", actualUtc = Instant.ofEpochMilli(now - 3 * 3600_000L).toString()),
            arrival = FlightEndpoint(iata = "IST", actualUtc = Instant.ofEpochMilli(now - 180_000L).toString(), baggageBelt = "7"),
        )
        val staleSchedule = arrived.copy(
            status = FlightStatus.EXPECTED,
            statusSource = "Яндекс.Расписания",
            statusUpdatedAt = now,
            arrival = FlightEndpoint(iata = "IST"),
        )
        assertEquals(FlightStatus.ARRIVED, SkyGuardRepository.mergeFresh(arrived, staleSchedule).status)

        val enRoute = arrived.copy(
            status = FlightStatus.EN_ROUTE,
            arrival = FlightEndpoint(iata = "IST", baggageBelt = "7", terminal = "1"),
        )
        val laggingExpected = enRoute.copy(
            status = FlightStatus.EXPECTED,
            statusSource = "AeroDataBox",
            statusUpdatedAt = now,
        )
        assertEquals(FlightStatus.EN_ROUTE, SkyGuardRepository.mergeFresh(enRoute, laggingExpected).status)

        val diverted = enRoute.copy(
            status = FlightStatus.DIVERTED,
            statusSource = "OAG Flight Info",
            statusUpdatedAt = now + 60_000L,
        )
        val afterDivert = SkyGuardRepository.mergeFresh(enRoute, diverted)
        assertEquals(FlightStatus.DIVERTED, afterDivert.status)
        assertNull("Diverted flight clears planned airport baggage belt", afterDivert.arrival?.baggageBelt)
        assertNull("Diverted flight clears planned airport terminal", afterDivert.arrival?.terminal)
    }

    @Test fun monotonicFlowPreventsSameSourceAndIntermediateStageRollbackAndFlagsConflict() {
        val depUtc = Instant.ofEpochMilli(now - 30 * 60_000L).toString()
        val base = TrackedFlight(
            id = "ju664", flightNumber = "JU664",
            status = FlightStatus.GATE_CLOSED,
            statusSource = "OAG Flight Info",
            statusUpdatedAt = now - 60_000L,
            departure = FlightEndpoint(iata = "BEG", scheduledUtc = depUtc),
            arrival = FlightEndpoint(iata = "TGD"),
        )
        // Intermediate stage rollback (GATE_CLOSED -> BOARDING / CHECK_IN / DELAYED without >=20m push) is blocked
        val sameSourceBoarding = base.copy(status = FlightStatus.BOARDING, statusUpdatedAt = now)
        val keptGateClosed = SkyGuardRepository.mergeFresh(base, sameSourceBoarding)
        assertEquals(FlightStatus.GATE_CLOSED, keptGateClosed.status)
        assertEquals("OAG Flight Info", keptGateClosed.statusConflictSource)

        val otherSourceCheckIn = base.copy(status = FlightStatus.CHECK_IN, statusSource = "AeroDataBox", statusUpdatedAt = now)
        val keptOverOther = SkyGuardRepository.mergeFresh(base, otherSourceCheckIn)
        assertEquals(FlightStatus.GATE_CLOSED, keptOverOther.status)
        assertEquals("AeroDataBox", keptOverOther.statusConflictSource)

        // Genuine >=20m pre-departure reschedule allows GATE_CLOSED -> DELAYED and clears conflict
        val pushedDelayed = base.copy(
            status = FlightStatus.DELAYED,
            statusSource = "OAG Flight Info",
            statusUpdatedAt = now + 60_000L,
            departure = FlightEndpoint(iata = "BEG", scheduledUtc = depUtc, revisedUtc = Instant.ofEpochMilli(now + 10 * 60_000L).toString()),
        )
        val afterPush = SkyGuardRepository.mergeFresh(keptOverOther, pushedDelayed)
        assertEquals(FlightStatus.DELAYED, afterPush.status)
        assertNull(afterPush.statusConflictSource)

        // Same-source airborne rollback (EN_ROUTE -> DEPARTED / BOARDING / EXPECTED) is blocked
        val airborne = base.copy(
            status = FlightStatus.EN_ROUTE,
            statusSource = "VariFlight MCP",
            statusUpdatedAt = now - 30_000L,
            departure = FlightEndpoint(iata = "BEG", scheduledUtc = depUtc, actualUtc = depUtc),
        )
        val regressedSame = airborne.copy(status = FlightStatus.BOARDING, statusUpdatedAt = now)
        val keptAirborne = SkyGuardRepository.mergeFresh(airborne, regressedSame)
        assertEquals(FlightStatus.EN_ROUTE, keptAirborne.status)
        assertEquals("VariFlight MCP", keptAirborne.statusConflictSource)

        val regressedDeparted = airborne.copy(status = FlightStatus.DEPARTED, statusSource = "SkyLink", statusUpdatedAt = now)
        val keptEnRoute = SkyGuardRepository.mergeFresh(airborne, regressedDeparted)
        assertEquals(FlightStatus.EN_ROUTE, keptEnRoute.status)
        assertEquals("SkyLink", keptEnRoute.statusConflictSource)

        // Confirmed ARRIVED cannot even be overridden by lagging CANCELED/DIVERTED
        val arrived = airborne.copy(
            status = FlightStatus.ARRIVED,
            arrival = FlightEndpoint(iata = "TGD", actualUtc = Instant.ofEpochMilli(now - 10_000L).toString(), terminal = "T", baggageBelt = "4"),
        )
        val staleCancel = arrived.copy(
            status = FlightStatus.CANCELED,
            statusSource = "AeroDataBox",
            statusUpdatedAt = now + 10_000L,
            arrival = FlightEndpoint(iata = "TGD", terminal = "X", baggageBelt = "7"),
        )
        val afterStaleCancel = SkyGuardRepository.mergeFresh(arrived, staleCancel)
        assertEquals(FlightStatus.ARRIVED, afterStaleCancel.status)
        assertEquals("T", afterStaleCancel.arrival?.terminal)
        assertEquals("4", afterStaleCancel.arrival?.baggageBelt)
    }

    @Test fun unifiedConfirmedTakeoffAndLandingHelpersAgreeWithMergePolicy() {
        val depPlanned = Instant.ofEpochMilli(now - 40 * 60_000L).toString()
        val withTakeoffOnly = TrackedFlight(
            id = "tk1", flightNumber = "TK1",
            status = FlightStatus.BOARDING,
            statusSource = "OAG Flight Info",
            statusUpdatedAt = now - 10 * 60_000L,
            takeoffUtc = Instant.ofEpochMilli(now - 5 * 60_000L).toString(),
            departure = FlightEndpoint(iata = "IST", scheduledUtc = depPlanned),
            arrival = FlightEndpoint(iata = "JFK"),
        )
        assertTrue("takeoffUtc must mark flight departed in polling", withTakeoffOnly.hasDeparted(now))
        val regressPre = withTakeoffOnly.copy(status = FlightStatus.CHECK_IN, statusSource = "AeroDataBox", statusUpdatedAt = now)
        assertEquals(FlightStatus.DEPARTED, SkyGuardRepository.mergeFresh(withTakeoffOnly, regressPre).status)

        val withTouchdownOnly = withTakeoffOnly.copy(
            status = FlightStatus.EN_ROUTE,
            touchdownUtc = Instant.ofEpochMilli(now - 60_000L).toString(),
        )
        assertTrue("touchdownUtc must mark flight landed in polling", withTouchdownOnly.hasLandedAtDestination(now))
        val withAtGateOnly = withTakeoffOnly.copy(
            status = FlightStatus.EN_ROUTE,
            atGateUtc = Instant.ofEpochMilli(now - 30_000L).toString(),
        )
        assertTrue("atGateUtc must mark flight landed in polling", withAtGateOnly.hasLandedAtDestination(now))
    }

    @Test fun stabilization4052CardLabelAstralDigitsPngSignatureSkyLinkAndConciergeParity() {
        // P1-06: Astral Unicode mathematical bold digits U+1D7D8..U+1D7DF and digits past char 24 must be rejected
        val astralPan = buildString {
            for (cp in 0x1D7D8..0x1D7DF) appendCodePoint(cp)
        }
        assertNull(sanitizeTripCardLabel(astralPan))
        assertNull(sanitizeTripCardLabel("My Travel Corporate Card 12345678"))
        assertEquals("Visa ••1234", sanitizeTripCardLabel("Visa ••1234"))
        val sanitizedEv = TripEvent(
            id = "e1", kind = TripEventKind.HOTEL.wire, title = "Hotel", startDate = "2027-02-01",
            cardLabel = astralPan,
        ).sanitized()
        assertNull(sanitizedEv.cardLabel)

        // P2-04: Full 8-byte PNG signature & IHDR dimensions
        assertFalse(TripEventStore.hasValidDocSignature(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0, 0, 0, 0), "a.png", "image/png"))
        val validPng24 = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52,
            0, 0, 0, 100, 0, 0, 0, 80,
        )
        assertTrue(TripEventStore.hasValidDocSignature(validPng24, "a.png", "image/png"))
        val zeroDimPng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52,
            0, 0, 0, 0, 0, 0, 0, 80,
        )
        assertFalse(TripEventStore.hasValidDocSignature(zeroDimPng, "a.png", "image/png"))

        // P2-02: SkyLink Belgrade Airport matches BEG; multi-airport cities return null
        assertEquals("BEG", AviationRegistry.findAirportUnambiguousBySkyLinkTitle("Belgrade Airport")?.iata)
        assertEquals("LED", AviationRegistry.findAirportUnambiguousBySkyLinkTitle("Saint Petersburg Pulkovo Airport")?.iata)
        assertEquals("SVO", AviationRegistry.findAirportUnambiguousBySkyLinkTitle("Moscow Sheremetyevo International Airport")?.iata)
        assertEquals("UUS", AviationRegistry.findAirportUnambiguousBySkyLinkTitle("Yuzhno-Sakhalinsk Khomutovo Airport")?.iata)
        for (amb in listOf("Moscow", "Moscow Airport", "Saint Petersburg", "Saint Petersburg Airport", "London", "London Airport", "New York", "New York Airport", "Paris", "Paris Airport")) {
            assertNull("Expected $amb to be rejected", AviationRegistry.findAirportUnambiguousBySkyLinkTitle(amb))
        }

        // P2-05: Current airport rain must NOT trigger raincoat advice when arrival-time forecast is dry (10%)
        val flight = TrackedFlight(
            id = "ju664", flightNumber = "JU664",
            status = FlightStatus.EXPECTED,
            departure = FlightEndpoint(iata = "BEG", scheduledUtc = Instant.ofEpochMilli(now + 2 * 3_600_000L).toString(), timeZoneId = "Europe/Belgrade"),
            arrival = FlightEndpoint(iata = "TGD", scheduledUtc = Instant.ofEpochMilli(now + 3 * 3_600_000L).toString(), timeZoneId = "Europe/Podgorica"),
            depWeather = AirportWeatherSummary(iata = "BEG", tempC = 15, windMs = 3, weatherDescription = "Ясно"),
            arrWeather = AirportWeatherSummary(iata = "TGD", tempC = 15, windMs = 3, weatherDescription = "Сильный дождь"),
            arrivalOutlook = listOf("К прилёту: +15 °C, осадки 10%, ветер 3 м/с"),
        )
        val concierge = flight.clientConciergeSnapshot(now)
        assertNull("Dry arrival outlook must not emit rain tip from current rain", concierge?.get("arrivalTip"))

        // Fallback to current rain ONLY when arrival forecast is absent
        val withoutOutlook = flight.copy(arrivalOutlook = null)
        assertEquals("rain", withoutOutlook.clientConciergeSnapshot(now)?.get("arrivalTip"))
    }

    @Test fun staleObservationAndDiversionLifecycleParity() {
        val dep = now - 70 * 60_000L
        val arr = now + 50 * 60_000L
        val depUtc = Instant.ofEpochMilli(dep).toString()
        val arrUtc = Instant.ofEpochMilli(arr).toString()
        val tFresh = now - 10 * 60_000L
        val tStale = now - 30 * 60_000L
        val tNewer = now - 2 * 60_000L

        // A-08: Stale snapshot must NOT overwrite CANCELED, DIVERTED, or fresher gate B12 -> A1
        val canceled = TrackedFlight(
            id = "ju663", flightNumber = "JU663",
            status = FlightStatus.CANCELED, statusSource = "OAG Flight Info", statusUpdatedAt = tFresh,
            departure = FlightEndpoint(iata = "BEG", scheduledUtc = depUtc, gate = "B12"),
            arrival = FlightEndpoint(iata = "TGD", scheduledUtc = arrUtc),
        )
        val staleScheduled = canceled.copy(
            status = FlightStatus.EXPECTED, statusSource = "AeroDataBox", statusUpdatedAt = tStale,
            departure = FlightEndpoint(iata = "BEG", scheduledUtc = depUtc, gate = "A1"),
        )
        val keptCanceled = SkyGuardRepository.mergeFresh(canceled, staleScheduled)
        assertEquals(FlightStatus.CANCELED, keptCanceled.status)
        assertEquals("B12", keptCanceled.departure?.displayGate)

        // Unreliable schedule source (Yandex) cannot reinstate CANCELED even with newer timestamp
        val yandexReinst = canceled.copy(status = FlightStatus.EXPECTED, statusSource = "yandex", statusUpdatedAt = tNewer)
        assertEquals(FlightStatus.CANCELED, SkyGuardRepository.mergeFresh(canceled, yandexReinst).status)

        // Strictly newer reliable live source DOES reinstate CANCELED
        val reliableReinst = canceled.copy(status = FlightStatus.EXPECTED, statusSource = "OAG Flight Info", statusUpdatedAt = tNewer)
        assertEquals(FlightStatus.EXPECTED, SkyGuardRepository.mergeFresh(canceled, reliableReinst).status)

        // Fresher gate B12 is not overwritten by stale snapshot gate A1
        val boardingB12 = canceled.copy(status = FlightStatus.BOARDING)
        val staleBoardingA1 = boardingB12.copy(
            statusSource = "AeroDataBox", statusUpdatedAt = tStale,
            departure = FlightEndpoint(iata = "BEG", scheduledUtc = depUtc, gate = "A1", terminal = "1"),
        )
        val mergedGate = SkyGuardRepository.mergeFresh(boardingB12, staleBoardingA1)
        assertEquals("B12", mergedGate.departure?.displayGate)

        // A-11: Diverted flight stays tracked via bounded ADS-B, does not archive while airborne, blocks original arrival
        val diverted = TrackedFlight(
            id = "ju663-div", flightNumber = "JU663",
            status = FlightStatus.DIVERTED, statusSource = "OAG Flight Info", statusUpdatedAt = tFresh,
            departure = FlightEndpoint(iata = "BEG", scheduledUtc = depUtc, actualUtc = depUtc),
            arrival = FlightEndpoint(iata = "TGD", scheduledUtc = arrUtc),
            live = LiveTelemetry(43.5, 20.1, altitudeM = 5500, speedKmh = 620, onGround = false, source = SOURCE_ADSB_LOL, fetchedAt = now - 30_000L),
            skyAttempt = SkyAttempt(now - 30_000L, "ok"),
        )
        assertTrue(diverted.isDivertedActive(now))
        assertFalse(diverted.hasLandedAtDestination(now))
        assertNotNull(FlightPolling.nextOpenSky(diverted, FlightPollState(), now))
        assertNotNull(diverted.trackingLabel(now))
        assertTrue(flightArchiveCandidates(listOf(diverted), now).isEmpty())

        // False ARRIVED at original TGD is blocked
        val falseOrigArr = diverted.copy(status = FlightStatus.ARRIVED, statusSource = "AeroDataBox", statusUpdatedAt = tNewer)
        assertEquals(FlightStatus.DIVERTED, SkyGuardRepository.mergeFresh(diverted, falseOrigArr).status)

        // Re-approach (APPROACHING) on strictly newer observation is allowed
        val reApproach = diverted.copy(status = FlightStatus.APPROACHING, statusSource = "OAG Flight Info", statusUpdatedAt = tNewer)
        assertEquals(FlightStatus.APPROACHING, SkyGuardRepository.mergeFresh(diverted, reApproach).status)

        // Arrival at alternate airport SOF is allowed
        val altArr = diverted.copy(
            status = FlightStatus.ARRIVED, statusSource = "OAG Flight Info", statusUpdatedAt = tNewer,
            arrival = FlightEndpoint(iata = "SOF", actualUtc = Instant.ofEpochMilli(tNewer).toString()),
        )
        val mergedAlt = SkyGuardRepository.mergeFresh(diverted, altArr)
        assertEquals(FlightStatus.ARRIVED, mergedAlt.status)
        assertEquals("SOF", mergedAlt.arrival?.iata)

        // Grounded ADS-B completes diversion, stops radar & paid polling, and allows archive after 1h
        val groundedDiverted = diverted.copy(
            live = LiveTelemetry(42.69, 23.41, altitudeM = 0, speedKmh = 15, onGround = true, source = SOURCE_ADSB_LOL, fetchedAt = tNewer),
        )
        assertTrue(groundedDiverted.hasDivertedCompleted(now))
        assertNull(FlightPolling.nextOpenSky(groundedDiverted, FlightPollState(), now))
        assertNull(FlightPolling.intervalMillis(groundedDiverted, now))
        assertTrue(flightArchiveCandidates(listOf(groundedDiverted), tNewer + 3_600_000L).containsKey("ju663-div"))
    }
}
