package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ClientLinksTest {
    private val now = 1_760_000_000_000L

    private fun baseFlight(picture: AircraftPicture? = null, reg: String? = "F-HTYD") = TrackedFlight(
        id = "f1",
        flightNumber = "af 188",
        airlineName = "Air France",
        aircraftReg = reg,
        aircraftModel = "Airbus A350-941",
        aircraftPicture = picture,
        departure = FlightEndpoint(
            iata = "CDG",
            timeZoneId = "Europe/Paris",
            scheduledUtc = "2026-10-09T12:00:00Z",
            gate = "E42",
            terminal = "2E",
        ),
        arrival = FlightEndpoint(
            iata = "HKG",
            timeZoneId = "Asia/Hong_Kong",
            scheduledUtc = "2026-10-10T00:00:00Z",
            terminal = "1",
        ),
        status = FlightStatus.EXPECTED,
        lastUpdated = now - 60_000L,
    )

    @Test
    fun clientFieldsIncludesMatchingPhotoAndLicenseAndExcludesPrivateData() {
        val pic = AircraftPicture(
            registration = "FHTYD",
            url = "https://upload.wikimedia.org/wikipedia/commons/thumb/1/12/F-HTYD.jpg/640px-F-HTYD.jpg",
            author = "Charles",
            page = "https://commons.wikimedia.org/wiki/File:F-HTYD.jpg",
            license = "CC BY 2.0",
        )
        val fields = baseFlight(picture = pic).clientFields(now)

        assertEquals("AF188", fields["number"])
        assertEquals("CDG", fields["from"])
        assertEquals("HKG", fields["to"])
        assertEquals(pic.url, fields["photo"])
        assertEquals("Charles", fields["credit"])
        assertEquals(pic.page, fields["photoPage"])
        assertEquals("CC BY 2.0", fields["license"])
        assertFalse(fields.containsKey("pnr"))
        assertFalse(fields.containsKey("note"))
        assertFalse(fields.containsKey("seat"))
    }

    @Test
    fun savedLinksComeBackOnlyWhenCompleteAndStillActive() {
        val key = "a".repeat(64)
        val link = "b".repeat(64)
        fun row(owner: String = key, links: String = "\"$link\"", expires: Long = now + 1000) =
            "{\"owner\":\"$owner\",\"identity\":\"TK1\",\"signature\":\"\",\"links\":[$links],\"revision\":3," +
                "\"expires\":$expires,\"published\":1,\"previous\":\"{}\"}"
        val kept = validClientLinks(mapOf(
            "good" to row(), "old" to row(expires = now), "owner" to row(owner = "x"), "links" to row(links = ""),
            "null" to row(links = "null"), "empty" to "{}", "broken" to "{", "none" to null,
        ), now)
        assertEquals(setOf("good"), kept.keys)
        assertEquals(key, kept.getValue("good").owner)
        assertEquals(3, kept.getValue("good").revision)
        assertEquals(emptyMap<String, Any>(), validClientLinks(null, now))
    }

    @Test
    fun linkTokenIsFoundInPastedText() {
        val token = "0123456789abcdef".repeat(4)
        assertEquals(token, linkToken(" https://skyobs.pages.dev/track#$token\n"))
        assertEquals(token, linkToken(token))
        assertNull(linkToken("https://skyobs.pages.dev/track"))
        assertNull(linkToken("https://skyobs.pages.dev/track#airport=IST"))
    }

    @Test
    fun clientFieldsOmitsPhotoWhenRegistrationDoesNotMatch() {
        val mismatched = AircraftPicture(
            registration = "FHTYZ",
            url = "https://cdn.planespotters.net/photo/123.jpg",
            author = "Spotter",
            page = "https://www.planespotters.net/photo/123",
            license = "CC BY-SA 4.0",
        )
        val fields = baseFlight(picture = mismatched, reg = "F-HTYD").clientFields(now)

        assertNull(fields["photo"])
        assertNull(fields["credit"])
        assertNull(fields["photoPage"])
        assertNull(fields["license"])
    }
}
