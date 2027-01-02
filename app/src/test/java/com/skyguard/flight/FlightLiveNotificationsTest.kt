package com.skyguard.flight

import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightLiveNotificationsTest {

    private fun sampleFlight(depEpochMs: Long, status: FlightStatus = FlightStatus.EXPECTED): TrackedFlight =
        TrackedFlight(
            id = "tk410",
            flightNumber = "TK410",
            airlineName = "Turkish Airlines",
            status = status,
            departure = FlightEndpoint(
                iata = "BEG",
                scheduledUtc = Instant.ofEpochMilli(depEpochMs).toString(),
            ),
            arrival = FlightEndpoint(
                iata = "IST",
                scheduledUtc = Instant.ofEpochMilli(depEpochMs + TimeUnit.MINUTES.toMillis(95)).toString(),
            ),
        )

    @Test
    fun preDepartureLiveState_switchesToDepartureAtBoardingStart_neverCountsNegative() {
        val depMs = 1_800_000_000_000L
        val boardingStart = depMs - TimeUnit.MINUTES.toMillis(40)
        val flight = sampleFlight(depMs)

        // 55 min before departure -> BEFORE_BOARDING targeting boardingStart
        val before = flight.preDepartureLiveState(depMs - TimeUnit.MINUTES.toMillis(55))
        assertEquals(PreDepartureLivePhase.BEFORE_BOARDING, before.phase)
        assertEquals(boardingStart, before.countdownTargetMs)

        // 39 min before departure (1 min after boardingStart) -> BOARDING targeting departure (depMs), NOT past boardingStart!
        val boarding = flight.preDepartureLiveState(depMs - TimeUnit.MINUTES.toMillis(39))
        assertEquals(PreDepartureLivePhase.BOARDING, boarding.phase)
        assertEquals(depMs, boarding.countdownTargetMs)
        assertTrue(boarding.countdownTargetMs!! > depMs - TimeUnit.MINUTES.toMillis(39))

        // 15 min before departure -> BEFORE_DEPARTURE targeting departure (depMs)
        val preDep = flight.preDepartureLiveState(depMs - TimeUnit.MINUTES.toMillis(15))
        assertEquals(PreDepartureLivePhase.BEFORE_DEPARTURE, preDep.phase)
        assertEquals(depMs, preDep.countdownTargetMs)

        // At or after scheduled departure -> AWAITING_DEPARTURE with null countdown (never negative!)
        val awaiting = flight.preDepartureLiveState(depMs + TimeUnit.MINUTES.toMillis(5))
        assertEquals(PreDepartureLivePhase.AWAITING_DEPARTURE, awaiting.phase)
        assertNull(awaiting.countdownTargetMs)
    }

    @Test
    fun liveCountdownHeaderLabel_isExplicitAcrossAllSupportedLocales() {
        val depMs = 1_800_000_000_000L
        val states = listOf(
            PreDepartureLiveState(PreDepartureLivePhase.BEFORE_BOARDING, depMs - 40 * 60_000L),
            PreDepartureLiveState(PreDepartureLivePhase.BOARDING, depMs),
            PreDepartureLiveState(PreDepartureLivePhase.BEFORE_DEPARTURE, depMs),
        )
        val tags = listOf("ru", "en", "hr", "bs", "bs-ME", "sr-ME", "sr-Latn", "sr", "de", "es")
        val prev = appLanguageLocale
        try {
            for (tag in tags) {
                appLanguageLocale = Locale.forLanguageTag(tag)
                val expected = mapOf(
                    "ru" to "До начала посадки", "en" to "Until boarding starts", "de" to "Bis zum Boardingbeginn",
                    "es" to "Hasta el inicio del embarque", "hr" to "Do početka ukrcaja",
                    "bs" to "Do početka ukrcavanja", "bs-ME" to "Do početka ukrcavanja", "sr-ME" to "До почетка укрцавања",
                    "sr-Latn" to "Do početka ukrcavanja", "sr" to "До почетка укрцавања",
                )
                assertEquals(expected[tag], liveCountdownHeaderLabel(false, false, states.first(), true))
                for (st in states) {
                    val label = liveCountdownHeaderLabel(departed = false, hasEta = false, preState = st, hasDepTarget = true)
                    assertNotNull("Missing label for $tag / ${st.phase}", label)
                    assertTrue("Blank label for $tag", label!!.isNotBlank())
                }
                val arrLabel = liveCountdownHeaderLabel(departed = true, hasEta = true, preState = null, hasDepTarget = false)
                assertNotNull("Missing arrival label for $tag", arrLabel)
                assertTrue("Blank arrival label for $tag", arrLabel!!.isNotBlank())
                if (tag != "en") {
                    assertTrue("Untranslated arrival label for $tag: $arrLabel", arrLabel != "Until arrival")
                }
            }
        } finally {
            appLanguageLocale = prev
        }
    }

    @Test
    fun computeLiveTimeline_movesSuitcaseRightBeforeBoarding_andScalesProportionally() {
        val depMs = 1_800_000_000_000L
        // 1-hour short flight: 3h airport phase is longer than the 1h flight itself
        val shortFlight = sampleFlight(depMs).copy(
            arrival = FlightEndpoint(
                iata = "IST",
                scheduledUtc = Instant.ofEpochMilli(depMs + TimeUnit.MINUTES.toMillis(60)).toString(),
            ),
        )
        val t150 = computeLiveTimeline(shortFlight, depMs - TimeUnit.MINUTES.toMillis(150))
        val t90 = computeLiveTimeline(shortFlight, depMs - TimeUnit.MINUTES.toMillis(90))
        val t45 = computeLiveTimeline(shortFlight, depMs - TimeUnit.MINUTES.toMillis(45))
        assertEquals(1000, t150.preBoardingLen + t150.boardingLen + t150.flightLen + t150.postArrivalLen)
        assertTrue("Short flight airport wait must exceed 1h flight", t150.preBoardingLen + t150.boardingLen > t150.flightLen)
        assertNotNull("Short flight shows boarding tick", t150.boardingPoint)
        assertTrue("Suitcase moves right as boarding approaches", t150.progress < t90.progress && t90.progress < t45.progress)
        assertTrue("Before boarding stays left of boarding tick", t45.progress <= t45.boardingPoint!!)

        // 12-hour long-haul flight: zoomed before departure, true chronological once airborne (no crowded boarding tick)
        val longFlight = sampleFlight(depMs).copy(
            arrival = FlightEndpoint(
                iata = "JFK",
                scheduledUtc = Instant.ofEpochMilli(depMs + TimeUnit.HOURS.toMillis(12)).toString(),
            ),
        )
        val longPre = computeLiveTimeline(longFlight, depMs - TimeUnit.MINUTES.toMillis(90))
        assertTrue("Long-haul zooms pre-departure runway", longPre.zoomedPreDeparture)
        assertNotNull("Zoomed pre-departure keeps boarding tick visible", longPre.boardingPoint)

        val longAirborne = computeLiveTimeline(
            longFlight.copy(status = FlightStatus.EN_ROUTE),
            depMs + TimeUnit.HOURS.toMillis(4),
        )
        assertTrue("Airborne uses full chronological scale", !longAirborne.zoomedPreDeparture)
        assertTrue("12h flight dominates chronological bar", longAirborne.flightLen > 700)
        assertNull("12h airborne omits crowded boarding tick", longAirborne.boardingPoint)

        // Post-arrival tail advances from arrivalPoint toward 1000
        val postArr = computeLiveTimeline(
            shortFlight.copy(status = FlightStatus.ARRIVED),
            depMs + TimeUnit.MINUTES.toMillis(75),
        )
        assertTrue("Post-arrival moves into short tail", postArr.progress > postArr.arrivalPoint && postArr.progress < 1000)

        // Early Boarding (>40 min before departure) advances timeline straight into the boarding segment
        val earlyBoarding = computeLiveTimeline(
            shortFlight.copy(status = FlightStatus.BOARDING),
            depMs - TimeUnit.MINUTES.toMillis(55),
        )
        assertTrue("Early BOARDING must not stay left of boardingPoint", earlyBoarding.progress >= earlyBoarding.preBoardingLen)
    }

    @Test
    fun formatLiveSeatBadge_showsSeatAndConfirmedWindowOnlyWhenAircraftConfirms() {
        assertEquals("\uD83D\uDCBA 14A", formatLiveSeatBadge("14A", null))
        assertEquals("\uD83D\uDCBA\uD83E\uDE9F 14A", formatLiveSeatBadge("014A", "Airbus A321"))
        assertEquals("\uD83D\uDCBA\uD83E\uDE9F 12D", formatLiveSeatBadge("12D", "Embraer E195"))
        assertEquals("\uD83D\uDCBA 12D", formatLiveSeatBadge("12D", "Airbus A321"))
        assertEquals("\uD83D\uDCBA\uD83E\uDE9F 24K", formatLiveSeatBadge("24K", "Boeing 777-300ER"))
        assertEquals("\uD83D\uDCBA 14C", formatLiveSeatBadge("14C", "Boeing 737-800"))
    }

    @Test
    fun liveWindow_keepsPostArrivalActiveFor35MinEvenBeforeBeltAppears() {
        val depMs = 1_800_000_000_000L
        val arrMs = depMs + TimeUnit.MINUTES.toMillis(95)
        val landed = sampleFlight(depMs, FlightStatus.ARRIVED).copy(
            arrival = FlightEndpoint(iata = "IST", actualUtc = Instant.ofEpochMilli(arrMs).toString()),
        )
        val win = landed.liveWindow(arrMs + TimeUnit.MINUTES.toMillis(5))
        assertNotNull("Post-arrival window stays open before belt/terminal arrives", win)
        assertTrue(win!!.postArrival)
        assertNull("Post-arrival window closes after 35 min", landed.liveWindow(arrMs + TimeUnit.MINUTES.toMillis(36)))
    }

    @Test
    fun liveWindow_dropsStuckOverdueBarsWithoutFreshAirborneTelemetry() {
        val depMs = 1_800_000_000_000L
        val arrMs = depMs + TimeUnit.MINUTES.toMillis(95)
        // Schedule-only flight (no departure confirmation): drops promotion at ETA and closes at ETA+15m
        val schedOnly = sampleFlight(depMs, FlightStatus.EXPECTED)
        val schedPast = schedOnly.liveWindow(arrMs + TimeUnit.MINUTES.toMillis(5))
        assertNotNull(schedPast)
        assertTrue("Schedule-only past ETA must not stay promoted", !schedPast!!.promote)
        assertNull("Schedule-only expires 15 min after ETA", schedOnly.liveWindow(arrMs + TimeUnit.MINUTES.toMillis(16)))

        // Departed flight without ARRIVED and without fresh ADS-B: drops promotion at ETA and closes at ETA+35m
        val departedStuck = sampleFlight(depMs, FlightStatus.DEPARTED).copy(
            statusUpdatedAt = arrMs + TimeUnit.MINUTES.toMillis(30),
        )
        val depPast = departedStuck.liveWindow(arrMs + TimeUnit.MINUTES.toMillis(10))
        assertNotNull(depPast)
        assertTrue("Overdue departed flight without live airborne fix must not stay promoted", !depPast!!.promote)
        assertNull("Overdue departed flight must not stick for +2h via statusUpdatedAt", departedStuck.liveWindow(arrMs + TimeUnit.MINUTES.toMillis(40)))

        // Departed flight WITH fresh airborne ADS-B fix (<5m old, onGround=false): stays promoted past ETA
        val holdingInAir = departedStuck.copy(
            live = LiveTelemetry(
                lat = 49.0, lon = 2.5, altitudeM = 3200, speedKmh = 460,
                headingDeg = 270.0, onGround = false, fetchedAt = arrMs + TimeUnit.MINUTES.toMillis(48),
                source = "adsb.fi",
            ),
        )
        val holdingWin = holdingInAir.liveWindow(arrMs + TimeUnit.MINUTES.toMillis(50))
        assertNotNull("Holding aircraft with fresh airborne telemetry stays active", holdingWin)
        assertTrue("Holding aircraft stays promoted", holdingWin!!.promote)

        // Late ARRIVED received 3h after ETA without actualUtc must NOT resurrect a 35-min live bar
        val lateArrived = sampleFlight(depMs, FlightStatus.ARRIVED).copy(
            statusUpdatedAt = arrMs + TimeUnit.HOURS.toMillis(3),
        )
        assertNull("Late ARRIVED without actualUtc must not resurrect expired bar", lateArrived.liveWindow(arrMs + TimeUnit.HOURS.toMillis(3) + 60_000L))
    }

    @Test
    fun targetedRefreshSelectsOnlyRequestedFlightAcrossListSizes_B02() {
        val depMs = 1_800_000_000_000L
        for (count in listOf(1, 5, 20, 50)) {
            val flights = (1..count).map { i ->
                sampleFlight(depMs + i * TimeUnit.HOURS.toMillis(2)).copy(id = "f-$i", flightNumber = "TK${100 + i}")
            }
            val midId = "f-${(count + 1) / 2}"
            val single = SkyGuardRepository.selectTrackedRefreshTargets(flights, midId)
            assertEquals("Expected strictly 1 target for list size $count", 1, single.size)
            assertEquals(midId, single.single().id)
            assertEquals(count, SkyGuardRepository.selectTrackedRefreshTargets(flights, null).size)
            assertEquals(0, SkyGuardRepository.selectTrackedRefreshTargets(flights, "deleted-id").size)
        }
    }

    @Test
    fun connectionSignatureTracksGateTerminalGapStatusCancelAndManualSplit_B08() {
        val dep1 = 1_800_000_000_000L
        val arr1 = dep1 + TimeUnit.MINUTES.toMillis(95)
        val leg1 = sampleFlight(dep1, FlightStatus.EN_ROUTE).copy(id = "leg1")
        val leg2Base = TrackedFlight(
            id = "leg2", flightNumber = "TK1825", status = FlightStatus.EXPECTED,
            departure = FlightEndpoint(
                iata = "IST", terminal = "1", gate = "D12",
                scheduledUtc = Instant.ofEpochMilli(arr1 + TimeUnit.MINUTES.toMillis(50)).toString(),
            ),
            arrival = FlightEndpoint(
                iata = "CDG",
                scheduledUtc = Instant.ofEpochMilli(arr1 + TimeUnit.MINUTES.toMillis(230)).toString(),
            ),
        )
        val c1 = findNextConnection(leg1, listOf(leg1, leg2Base))
        assertNotNull(c1)
        val sig1 = liveConnectionSignature(c1)

        // Gate-only change must change redraw signature
        val cGate = findNextConnection(leg1, listOf(leg1, leg2Base.copy(departure = leg2Base.departure?.copy(gate = "F4"))))
        assertTrue("Gate change must change signature", sig1 != liveConnectionSignature(cGate))

        // Terminal-only change must change redraw signature
        val cTerm = findNextConnection(leg1, listOf(leg1, leg2Base.copy(departure = leg2Base.departure?.copy(terminal = "2"))))
        assertTrue("Terminal change must change signature", sig1 != liveConnectionSignature(cTerm))

        // Duration/gap change must change redraw signature
        val cGap = findNextConnection(leg1, listOf(leg1, leg2Base.copy(
            departure = leg2Base.departure?.copy(revisedUtc = Instant.ofEpochMilli(arr1 + TimeUnit.MINUTES.toMillis(85)).toString()),
        )))
        assertTrue("Gap change must change signature", sig1 != liveConnectionSignature(cGap))

        // Next-leg status change must change redraw signature
        val cStatus = findNextConnection(leg1, listOf(leg1, leg2Base.copy(status = FlightStatus.DELAYED)))
        assertTrue("Status change must change signature", sig1 != liveConnectionSignature(cStatus))

        // Next-leg cancellation removes connection
        assertNull(findNextConnection(leg1, listOf(leg1, leg2Base.copy(status = FlightStatus.CANCELED))))

        // Manual split / detach removes connection cleanly
        assertNull(findNextConnection(leg1, listOf(leg1, leg2Base), detachedIds = setOf("leg2")))
        assertNull(findNextConnection(leg1, listOf(leg1, leg2Base), detachedIds = setOf("leg1")))

        // Unrelated airport or gap outside 20..720m never creates false transfer
        val unrelatedAirport = leg2Base.copy(departure = leg2Base.departure?.copy(iata = "SAW"))
        assertNull(findNextConnection(leg1, listOf(leg1, unrelatedAirport)))
        val tooLongGap = leg2Base.copy(departure = leg2Base.departure?.copy(
            scheduledUtc = Instant.ofEpochMilli(arr1 + TimeUnit.HOURS.toMillis(15)).toString(),
        ))
        assertNull(findNextConnection(leg1, listOf(leg1, tooLongGap)))
    }

    @Test
    fun preDepartureLiveStatePrioritizesConfirmedBoardingOverMinus20MinCutoff_B09() {
        val depMs = 1_800_000_000_000L
        val atMinus15 = depMs - TimeUnit.MINUTES.toMillis(15)
        val atMinus30 = depMs - TimeUnit.MINUTES.toMillis(30)

        // Fresh confirmed BOARDING at -15 min MUST stay BOARDING (not switch to BEFORE_DEPARTURE at -20m)
        val confirmedBoarding = sampleFlight(depMs, FlightStatus.BOARDING).copy(statusUpdatedAt = depMs - TimeUnit.MINUTES.toMillis(25))
        assertEquals(PreDepartureLivePhase.BOARDING, confirmedBoarding.preDepartureLiveState(atMinus15).phase)
        assertEquals(depMs, confirmedBoarding.preDepartureLiveState(atMinus15).countdownTargetMs)

        // Fresh confirmed GATE_CLOSED at -30 min immediately transitions to BEFORE_DEPARTURE
        val gateClosed = sampleFlight(depMs, FlightStatus.GATE_CLOSED).copy(statusUpdatedAt = depMs - TimeUnit.MINUTES.toMillis(32))
        assertEquals(PreDepartureLivePhase.BEFORE_DEPARTURE, gateClosed.preDepartureLiveState(atMinus30).phase)

        // Unconfirmed EXPECTED still falls back to calculated -40m/-20m windows
        val expectedFlight = sampleFlight(depMs, FlightStatus.EXPECTED)
        assertEquals(PreDepartureLivePhase.BOARDING, expectedFlight.preDepartureLiveState(atMinus30).phase)
        assertEquals(PreDepartureLivePhase.BEFORE_DEPARTURE, expectedFlight.preDepartureLiveState(atMinus15).phase)
    }

    @Test
    fun backgroundMonitorCancelsWhenIdleOrDisabledOrDenied_B10() {
        val now = 1_800_000_000_000L
        val activeFlight = sampleFlight(now + TimeUnit.HOURS.toMillis(2), FlightStatus.EXPECTED)
        val demoFlight = activeFlight.copy(id = DEMO_FLIGHT_ID)
        val canceledFlight = activeFlight.copy(status = FlightStatus.CANCELED)
        val landedOld = activeFlight.copy(
            status = FlightStatus.ARRIVED,
            statusSource = "OAG Flight Info",
            statusUpdatedAt = now - TimeUnit.HOURS.toMillis(2),
            arrival = FlightEndpoint(iata = "IST", actualUtc = Instant.ofEpochMilli(now - TimeUnit.HOURS.toMillis(2)).toString()),
        )

        // 0 flights & 0 subscribed airports -> false (cancels worker)
        assertTrue(!SkyGuardWorker.shouldRunBackgroundMonitor(emptyList(), notifyAirports = true, subscribedAirports = emptySet(), now = now))
        // Demo-only -> false
        assertTrue(!SkyGuardWorker.shouldRunBackgroundMonitor(listOf(demoFlight), notifyAirports = true, subscribedAirports = emptySet(), now = now))
        // Canceled / old landed -> false
        assertTrue(!SkyGuardWorker.shouldRunBackgroundMonitor(listOf(canceledFlight, landedOld), notifyAirports = true, subscribedAirports = emptySet(), now = now))
        // Notifications denied -> false
        assertTrue(!SkyGuardWorker.shouldRunBackgroundMonitor(listOf(activeFlight), notifyAirports = true, subscribedAirports = setOf("SVO"), now = now, notificationsAllowed = false))
        // Active real flight -> true
        assertTrue(SkyGuardWorker.shouldRunBackgroundMonitor(listOf(activeFlight), notifyAirports = false, subscribedAirports = emptySet(), now = now))
        // Subscribed airport with airport alerts enabled -> true; disabled -> false
        assertTrue(SkyGuardWorker.shouldRunBackgroundMonitor(emptyList(), notifyAirports = true, subscribedAirports = setOf("SVO"), now = now))
        assertTrue(!SkyGuardWorker.shouldRunBackgroundMonitor(emptyList(), notifyAirports = false, subscribedAirports = setOf("SVO"), now = now))
    }

    @Test
    fun lateLandingGetsFull35MinPostArrivalWindowAcrossAnchorBeltChangeAndRelaunch_B07() {
        val depMs = 1_800_000_000_000L
        val arrMs = depMs + TimeUnit.MINUTES.toMillis(95)
        val lateLandedAt = arrMs + TimeUnit.MINUTES.toMillis(90)

        // 1. Late landing confirmed 90 min after ETA without actualUtc keeps full 35-min window
        val lateByStatus = sampleFlight(depMs, FlightStatus.ARRIVED).copy(
            statusUpdatedAt = lateLandedAt,
        )
        val winAt5 = lateByStatus.liveWindow(lateLandedAt + TimeUnit.MINUTES.toMillis(5))
        assertNotNull("90m late arrival must open 35m post-arrival window", winAt5)
        assertTrue(winAt5!!.postArrival)
        assertEquals(lateLandedAt + TimeUnit.MINUTES.toMillis(35), winAt5.expiresAt)
        assertNotNull(lateByStatus.liveWindow(lateLandedAt + TimeUnit.MINUTES.toMillis(34)))
        assertNull(lateByStatus.liveWindow(lateLandedAt + TimeUnit.MINUTES.toMillis(36)))

        // 2. Persisted arrivalAnchor preserves exact 35-min window across belt update & app relaunch (even >2h late)
        val veryLateAnchor = arrMs + TimeUnit.HOURS.toMillis(3)
        val withAnchor = sampleFlight(depMs, FlightStatus.ARRIVED).copy(
            arrivalAnchor = veryLateAnchor,
            statusUpdatedAt = veryLateAnchor + TimeUnit.MINUTES.toMillis(10),
            arrival = FlightEndpoint(iata = "IST", scheduledUtc = Instant.ofEpochMilli(arrMs).toString(), baggageBelt = "7"),
        )
        val anchorWin = withAnchor.liveWindow(veryLateAnchor + TimeUnit.MINUTES.toMillis(20))
        assertNotNull("Persisted arrivalAnchor must survive belt change and relaunch", anchorWin)
        assertEquals(veryLateAnchor + TimeUnit.MINUTES.toMillis(35), anchorWin!!.expiresAt)
        assertNull(withAnchor.liveWindow(veryLateAnchor + TimeUnit.MINUTES.toMillis(36)))

        // 3. Explicit touchdownUtc / atGateUtc also anchors late landing cleanly
        val withTouchdown = sampleFlight(depMs, FlightStatus.ARRIVED).copy(
            touchdownUtc = Instant.ofEpochMilli(veryLateAnchor).toString(),
        )
        assertNotNull(withTouchdown.liveWindow(veryLateAnchor + TimeUnit.MINUTES.toMillis(15)))
        assertNull(withTouchdown.liveWindow(veryLateAnchor + TimeUnit.MINUTES.toMillis(36)))
    }

    @Test
    fun phaseAlarmIncludesTMinus20BoundaryOfflineAndClosedApp_B08() {
        val depMs = 1_800_000_000_000L
        val tMinus40 = depMs - TimeUnit.MINUTES.toMillis(40)
        val tMinus20 = depMs - TimeUnit.MINUTES.toMillis(20)
        val flight = sampleFlight(depMs, FlightStatus.EXPECTED)

        // At T-50m (BEFORE_BOARDING): countdown & next phase boundary are both T-40m
        val at50 = depMs - TimeUnit.MINUTES.toMillis(50)
        val s50 = flight.preDepartureLiveState(at50)
        assertEquals(PreDepartureLivePhase.BEFORE_BOARDING, s50.phase)
        assertEquals(tMinus40, s50.countdownTargetMs)
        assertEquals(tMinus40, s50.nextPhaseBoundaryMs)
        assertEquals(tMinus40, nextPhaseAlarmBoundaryMs(listOf(flight to flight.liveWindow(at50)!!), at50))

        // At T-35m (estimated BOARDING): countdown stays on departure (T), while phase alarm MUST fire at T-20m!
        val at35 = depMs - TimeUnit.MINUTES.toMillis(35)
        val s35 = flight.preDepartureLiveState(at35)
        assertEquals(PreDepartureLivePhase.BOARDING, s35.phase)
        assertEquals(depMs, s35.countdownTargetMs)
        assertEquals(tMinus20, s35.nextPhaseBoundaryMs)
        assertEquals(tMinus20, nextPhaseAlarmBoundaryMs(listOf(flight to flight.liveWindow(at35)!!), at35))

        // Once alarm fires at T-20m + 1.5s (even offline), phase transitions to BEFORE_DEPARTURE and next boundary is T
        val after20 = tMinus20 + 1_500L
        val sAfter20 = flight.preDepartureLiveState(after20)
        assertEquals(PreDepartureLivePhase.BEFORE_DEPARTURE, sAfter20.phase)
        assertEquals(depMs, sAfter20.nextPhaseBoundaryMs)
        assertEquals(depMs, nextPhaseAlarmBoundaryMs(listOf(flight to flight.liveWindow(after20)!!), after20))

        // Confirmed BOARDING stays BOARDING across T-20m so its next boundary is departure T
        val confirmedBoarding = flight.copy(status = FlightStatus.BOARDING, statusUpdatedAt = at35)
        val sb35 = confirmedBoarding.preDepartureLiveState(at35)
        assertEquals(PreDepartureLivePhase.BOARDING, sb35.phase)
        assertEquals(depMs, sb35.nextPhaseBoundaryMs)
    }
}
