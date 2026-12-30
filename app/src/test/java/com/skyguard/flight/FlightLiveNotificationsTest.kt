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
}
