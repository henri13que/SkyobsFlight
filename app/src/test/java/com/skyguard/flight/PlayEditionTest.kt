package com.skyguard.flight

import com.skyguard.flight.ui.ApiSource
import com.skyguard.flight.ui.licences
import com.skyguard.flight.ui.sourceGuides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class PlayEditionTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z").toEpochMilli()
    private val hour = 3_600_000L

    private fun flight(id: String, inHours: Double, status: FlightStatus = FlightStatus.EXPECTED) = TrackedFlight(
        id, "TK2", status = status,
        departure = FlightEndpoint(scheduledUtc = Instant.ofEpochMilli(now + (inHours * hour).toLong()).toString()),
        arrival = FlightEndpoint(scheduledUtc = Instant.ofEpochMilli(now + ((inHours + 3) * hour).toLong()).toString()),
    )

    @Test fun `personal edition keeps every source and module`() {
        val keys = ApiKeys(oagKey = "a", openSkyClientSecret = "b", rapidApi = "c", yandex = "")
        assertEquals(keys, Edition.keys(keys, play = false))
        assertEquals(AppModule.entries, Edition.modules(false))
        assertEquals(ApiSource.entries, ApiSource.offered(false))
        assertFalse("tests run on the personal edition", Edition.play)
        assertFalse(Economy.on)
    }

    @Test fun `play edition uses only the user's own keys and no intermediate servers`() {
        val full = ApiKeys(rapidApi = "r", yandex = "y", variFlightKey = "v", oagKey = "o", oagEnabled = true, oagConnectionsKey = "c",
            oagMasterDataKey = "m", openSkyClientId = "i", openSkyClientSecret = "s", openSkyLicenseConfirmed = true,
            openSkyProxyUrl = "https://docker.lan", openSkyProxyToken = "t", openSkyUseProxy = true,
            variFlightProxyUrl = "https://docker.lan", variFlightProxyToken = "t", variFlightUseProxy = true)
        assertEquals(ApiKeys(rapidApi = "r", yandex = "y", variFlightKey = "v", oagKey = "o", oagEnabled = true, oagConnectionsKey = "c",
            oagMasterDataKey = "m", openSkyClientId = "i", openSkyClientSecret = "s", openSkyLicenseConfirmed = true), Edition.keys(full, play = true))
        assertEquals("a new user has nothing to send", ApiKeys("", ""), Edition.keys(ApiKeys("", "", oagEnabled = true, openSkyLicenseConfirmed = true), play = true))
        assertFalse(Edition.keys(full.copy(openSkyClientSecret = ""), play = true).openSkyLicenseConfirmed)
        assertFalse(AppModule.GUEST in Edition.modules(true))
        assertTrue(AppModule.LOGOS in Edition.modules(true))
        assertEquals(ApiSource.entries.toSet(), ApiSource.offered(true).toSet())
        assertEquals(ApiSource.RAPID, ApiSource.offered(true).first())
    }

    @Test fun `play guide never mentions absent sources`() {
        val text = sourceGuides(true).joinToString { listOf(it.title, it.note, it.steps, it.links).joinToString() } +
            licences().joinToString()
        listOf("Docker", "Airfleets", "docker.lan").forEach { assertFalse(it, it in text) }
        assertTrue("http://rasp.yandex.ru/" in text)
        assertTrue("не представляет" in text)
        assertTrue("только бизнесу" in text && "письменная лицензия" in text)
        assertTrue(sourceGuides(false).any { it.source == ApiSource.OAG })
    }

    @Test fun `yandex gets the application id`() =
        assertEquals("http://com.skyobs.flight.yraspapp", Edition.yandexReferer("com.skyobs.flight"))

    @Test fun `economy mode is never more frequent than the usual one`() {
        for (left in listOf(72.0, 30.0, 20.0, 5.0, 3.0, 1.5, 0.5)) for (status in listOf(FlightStatus.EXPECTED, FlightStatus.EN_ROUTE)) {
            val f = flight("a", left, status)
            assertTrue("$left $status", FlightPolling.intervalMillis(f, now, economy = true)!! >= FlightPolling.intervalMillis(f, now, economy = false)!!)
        }
        assertEquals(FlightPolling.MANUAL_COOLDOWN, FlightPolling.intervalMillis(flight("a", 5.0), now, manual = true, economy = true))
        val asked = FlightPollState(attemptedAt = now - 40_000L)
        assertFalse(FlightPolling.due(flight("a", 3.0), asked, now, false, ProviderQuota.HIGH, economy = true))
    }

    @Test fun `forecast counts fewer checks in economy mode`() {
        val economy = Economy.expectedChecks(true)
        val usual = Economy.expectedChecks(false)
        println("checks per flight: economy $economy, usual $usual")
        assertTrue("$economy $usual", economy in 8..25 && economy * 3 < usual * 2)
        assertEquals(400L / (economy * 2), Economy.flightsLeft(400, true))
        assertEquals(0L, Economy.flightsLeft(0, true))
    }

    @Test fun `last quarter of the quota is kept for the nearest flight`() {
        assertTrue(Economy.inReserve(ProviderQuotaObservation(400, 100, now)))
        assertFalse(Economy.inReserve(ProviderQuotaObservation(400, 101, now)))
        assertFalse(Economy.inReserve(null))
        val flights = listOf(flight("late", 9.0), flight("next", 2.0), flight("gone", 1.0, FlightStatus.CANCELED), demoFlight(now))
        assertEquals("next", Economy.nearestFlight(flights, now))
    }

    @Test fun `demo flight looks complete and never asks a source`() {
        val demo = demoFlight(now)
        assertTrue(demo.hasCompleteLeg)
        assertNotNull(demo.date)
        assertEquals(20, demo.departure?.delayMinutes)
        assertNull(FlightPolling.intervalMillis(demo, now, manual = true))
        assertFalse(FlightPolling.due(demo, FlightPollState(), now, manual = true))
        assertFalse(FlightPolling.openSkyDue(demo, FlightPollState(), now + 3 * hour, manual = true))
        assertTrue(flightArchiveCandidates(listOf(demo), now + 48 * hour).isEmpty())
        assertFalse(demo.isExpiredDemo(now))
        assertTrue(demo.isExpiredDemo(now + 12 * hour))
        assertNull(AviationRegistry.findAirline("XX"))
    }

    @Test fun `map server can change without an app update`() {
        assertEquals(MapTiles.DEFAULT, MapTiles.parse(java.io.File("../config/play.json").readText()))
        assertEquals("https://tile.openstreetmap.org/3/1/2.png", MapTiles.DEFAULT.tile(3, 1, 2))
        assertEquals("https://tile.openstreetmap.org/" to ".png", MapTiles.DEFAULT.base to MapTiles.DEFAULT.ending)
        fun config(url: String) = MapTiles.parse("""{"url":"$url","attribution":"© Someone"}""")
        assertNotNull(config("https://maps.example.org/v1/{z}/{x}/{y}.png"))
        listOf("http://maps.example.org/{z}/{x}/{y}.png", "https://maps.example.org/{x}/{y}.png", "https://{z}/{x}/{y}.png", "").forEach { assertNull(it, config(it)) }
        assertNull(MapTiles.parse("<html>"))
        assertNull(MapTiles.parse(null))
    }

    @Test fun `every source with a key shows its rules and the disclaimer`() {
        val keyed = ApiSource.offered(true) - ApiSource.ADSB
        keyed.forEach { source ->
            val rules = com.skyguard.flight.ui.sourceRules(source)
            assertTrue("$source", rules != null && rules.rules.size >= 2 && rules.terms.startsWith("https://"))
        }
        assertEquals(keyed.toSet() - ApiSource.EXTRAS, com.skyguard.flight.ui.keyedSources.toSet())
        assertTrue("только бизнесу" in com.skyguard.flight.ui.sourceRules(ApiSource.OAG)!!.rules.joinToString())
        assertTrue("письменная лицензия" in com.skyguard.flight.ui.sourceRules(ApiSource.OPENSKY)!!.rules.joinToString())
    }

    @Test fun `planespotters answers live for a day in the play edition`() {
        val picture = AircraftPicture("TCJJZ", "https://t.plnspttrs.net/1.jpg", "Author", "https://www.planespotters.net/photo/1", fetchedAt = now)
        assertFalse(picture.expired(now + 23 * hour, play = true))
        assertTrue(picture.expired(now + 24 * hour, play = true))
        assertTrue("no time means unknown age", picture.copy(fetchedAt = null).expired(now, play = true))
        assertFalse("personal edition", picture.expired(now + 48 * hour, play = false))
        assertFalse(picture.copy(page = "https://airport-data.com/aircraft/photo/1").expired(now + 48 * hour, play = true))
    }

    @Test fun `a source can be switched off remotely`() {
        assertEquals(setOf("airport-data"), PlayConfig.switchedOff("""{"url":"x","off":["airport-data",3]}"""))
        assertEquals(emptySet<String>(), PlayConfig.switchedOff(java.io.File("../config/play.json").readText()))
        assertEquals(emptySet<String>(), PlayConfig.switchedOff("<html>"))
        assertEquals(emptySet<String>(), PlayConfig.switchedOff(null))
    }

    @Test fun `help lists a limit and a page for every source`() {
        val limits = com.skyguard.flight.ui.freeLimits()
        assertTrue(limits.all { it.limit.isNotBlank() && it.page.startsWith("https://") })
        val names = limits.map { it.name }
        com.skyguard.flight.ui.keyedSources.forEach { source -> assertTrue("$source", com.skyguard.flight.ui.sourceRules(source)!!.name in names) }
        println(com.skyguard.flight.ui.freeCoverage())
        assertFalse("80" in com.skyguard.flight.ui.freeCoverage())
    }

    /** Без этого правила R8 удаляет конструктор базы WorkManager, и сжатая сборка падает при запуске. */
    @Test fun `shrinking keeps the constructor of Room databases`() {
        val rules = java.io.File("proguard-rules.pro").readText()
        assertTrue(Regex("""(?m)^-keep class \* extends androidx\.room\.RoomDatabase \{ <init>\(\); }""").containsMatchIn(rules))
        assertTrue("proguardFiles(\"proguard-rules.pro\")" in java.io.File("build.gradle.kts").readText())
    }
}
