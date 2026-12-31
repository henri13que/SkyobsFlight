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
}
