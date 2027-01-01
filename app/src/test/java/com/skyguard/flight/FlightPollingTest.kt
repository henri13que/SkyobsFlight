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
            arrival = FlightEndpoint(iata = "TGD", actualUtc = Instant.ofEpochMilli(now - 10_000L).toString()),
        )
        val staleCancel = arrived.copy(status = FlightStatus.CANCELED, statusSource = "AeroDataBox", statusUpdatedAt = now + 10_000L)
        assertEquals(FlightStatus.ARRIVED, SkyGuardRepository.mergeFresh(arrived, staleCancel).status)
    }
}
