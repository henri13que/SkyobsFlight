package com.skyguard.flight

import com.google.gson.Gson
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun clientConciergeSnapshotIncludesInsightsInboundWeatherTipAndTzShift() {
        val inbound = TrackedFlight(
            id = "in1",
            flightNumber = "AF187",
            aircraftReg = "F-HTYD",
            aircraftModeS = "39cf0d",
            departure = FlightEndpoint(
                iata = "NRT",
                timeZoneId = "Asia/Tokyo",
                scheduledUtc = "2026-10-08T22:00:00Z",
            ),
            arrival = FlightEndpoint(
                iata = "CDG",
                timeZoneId = "Europe/Paris",
                scheduledUtc = "2026-10-09T09:00:00Z",
                revisedUtc = "2026-10-09T09:30:00Z",
            ),
            status = FlightStatus.EN_ROUTE,
            lastUpdated = now - 30_000L,
        )
        val mainFlight = baseFlight().copy(
            aircraftModeS = "39cf0d",
            depWeather = AirportWeatherSummary(iata = "CDG", tempC = 22, weatherDescription = "Clear", windMs = 3),
            arrWeather = AirportWeatherSummary(iata = "HKG", tempC = 12, weatherDescription = "Light rain", windMs = 5),
        )
        val concierge = mainFlight.clientConciergeSnapshot(
            now = now,
            all = listOf(mainFlight, inbound),
            serviceFacts = mapOf("wifi" to 1.0, "meal" to 1.0),
            punctualFacts = mapOf("rate" to 88.4, "delay" to 12.2),
            operationsFacts = mapOf("rate" to 81.0, "cancel" to 3.0),
        )!!

        assertEquals(true, concierge["wifi"])
        assertEquals(true, concierge["meal"])
        assertEquals(88, concierge["onTimePct"])
        assertEquals(12, concierge["avgDelayMin"])
        assertEquals(81, concierge["airportOnTimePct"])
        assertEquals(3, concierge["airportCancelled"])
        assertEquals("AF187", concierge["inboundNumber"])
        assertEquals("NRT", concierge["inboundFrom"])
        assertEquals(30, concierge["inboundDelayMin"])
        assertEquals("rain", concierge["arrivalTip"])
        assertEquals(360, concierge["tzShiftMin"])

        val fields = mainFlight.clientFields(now, listOf(mainFlight, inbound))
        @Suppress("UNCHECKED_CAST")
        val attached = fields["concierge"] as? Map<String, Any>
        assertEquals("AF187", attached?.get("inboundNumber"))
        assertEquals("rain", attached?.get("arrivalTip"))
        assertFalse(fields.containsKey("pnr"))
    }

    @Test
    fun c05RootScheduleShiftWithSameIdNeverReportsUpToDateWhileForecastDelaySends() {
        val gson = Gson()
        val leg1 = baseFlight()
        val prevCard = leg1.clientFields(now, listOf(leg1))
        val stream = Stream(
            owner = "a".repeat(64),
            identity = streamIdentity(leg1),
            signature = "Agent",
            links = listOf("b".repeat(64)),
            revision = 1,
            expires = now + 86_400_000L,
            published = now - 60_000L,
            previous = gson.toJson(prevCard),
        )

        // 1) Identical card -> truly UP_TO_DATE, 0 network calls
        var calls = 0
        val (upStatus, upRes) = evaluateClientPublish(leg1, stream, listOf(leg1), now = now) { _, _ ->
            calls++
            PublishReceipt(2, stream.expires, now)
        }
        assertEquals(ClientPublishStatus.UP_TO_DATE, upStatus)
        assertNull(upRes)
        assertEquals(0, calls)

        // 2) Same flight id, scheduledInstant shifted +15 min -> SCHEDULE_OR_ROUTE_CHANGED (NEVER UP_TO_DATE!)
        val shiftedRoot = leg1.copy(
            departure = leg1.departure!!.copy(scheduledUtc = "2026-10-09T12:15:00Z", gate = "E45"),
        )
        assertEquals(leg1.id, shiftedRoot.id)
        val (shiftStatus, shiftRes) = evaluateClientPublish(shiftedRoot, stream, listOf(shiftedRoot), now = now) { _, _ ->
            calls++
            PublishReceipt(2, stream.expires, now)
        }
        assertEquals(ClientPublishStatus.SCHEDULE_OR_ROUTE_CHANGED, shiftStatus)
        assertNull(shiftRes)
        assertEquals(0, calls)

        // 3) Same flight id, only revisedInstant (depEstimate) shifted +40 min -> SENT normally
        val delayedForecast = leg1.copy(
            departure = leg1.departure!!.copy(revisedUtc = "2026-10-09T12:40:00Z"),
        )
        val (delayStatus, delayRes) = evaluateClientPublish(delayedForecast, stream, listOf(delayedForecast), now = now) { _, rev ->
            calls++
            assertEquals(1, rev)
            PublishReceipt(2, stream.expires + 40 * 60_000L, now)
        }
        assertEquals(ClientPublishStatus.SENT, delayStatus)
        assertEquals(1, calls)
        assertEquals(2, delayRes?.first?.revision)
    }

    @Test
    fun c05MultiLegScheduleShiftBlocksShiftedLegAndFlagsStaleBindingOnUrgentRootUpdate() {
        val gson = Gson()
        val leg1 = baseFlight()
        val leg2 = TrackedFlight(
            id = "f2",
            flightNumber = "CX100",
            departure = FlightEndpoint(
                iata = "HKG",
                timeZoneId = "Asia/Hong_Kong",
                scheduledUtc = "2026-10-10T03:00:00Z",
                gate = "D9",
            ),
            arrival = FlightEndpoint(
                iata = "SYD",
                timeZoneId = "Australia/Sydney",
                scheduledUtc = "2026-10-10T12:00:00Z",
            ),
            status = FlightStatus.EXPECTED,
            lastUpdated = now - 60_000L,
        )
        val prevCard = leg1.clientFields(now, listOf(leg1, leg2)) + ("legs" to listOf(leg2.clientFields(now, listOf(leg1, leg2))))
        val stream = Stream(
            owner = "a".repeat(64),
            identity = streamIdentity(leg1),
            signature = "Agent",
            links = listOf("b".repeat(64)),
            revision = 1,
            expires = now + 2 * 86_400_000L,
            published = now - 60_000L,
            previous = gson.toJson(prevCard),
            following = listOf(streamIdentity(leg2)),
            followingIds = listOf(leg2.id),
        )

        // Leg 2 scheduled departure shifts +10m and gate changes D9 -> E1
        val leg2Shifted = leg2.copy(
            departure = leg2.departure!!.copy(scheduledUtc = "2026-10-10T03:10:00Z", gate = "E1"),
        )
        // Clicking Send from shifted leg 2 -> SCHEDULE_OR_ROUTE_CHANGED (0 network calls)
        var calls = 0
        val (s2, _) = evaluateClientPublish(leg1, stream, listOf(leg1, leg2Shifted), clickedFlight = leg2Shifted, now = now) { _, _ ->
            calls++
            PublishReceipt(2, stream.expires, now)
        }
        assertEquals(ClientPublishStatus.SCHEDULE_OR_ROUTE_CHANGED, s2)
        assertEquals(0, calls)

        // Urgent gate update on leg 1 (E42 -> E99) still sends while flagging leg 2 with staleBinding=true
        val leg1Gate = leg1.copy(departure = leg1.departure!!.copy(gate = "E99"))
        var sentCard: Map<String, Any?>? = null
        val (s1, _) = evaluateClientPublish(leg1Gate, stream, listOf(leg1Gate, leg2Shifted), clickedFlight = leg1Gate, now = now) { card, _ ->
            calls++
            sentCard = card
            PublishReceipt(2, stream.expires, now)
        }
        assertEquals(ClientPublishStatus.SENT_WITH_STALE_LEG, s1)
        assertEquals(1, calls)
        assertEquals("E99", sentCard?.get("gate"))
        @Suppress("UNCHECKED_CAST")
        val sentLegs = sentCard?.get("legs") as List<Map<String, Any?>>
        assertEquals("D9", sentLegs[0]["gate"])
        assertEquals(true, sentLegs[0]["staleBinding"])
    }

    @Test
    fun c07PreviewLinkExpiryMatchesServerFormula() {
        val depPlan = java.time.Instant.parse("2026-10-09T12:00:00Z").toEpochMilli()
        val arrPlan = java.time.Instant.parse("2026-10-10T00:00:00Z").toEpochMilli()
        val refNow = depPlan - 3 * 3_600_000L

        // +120m departure delay without arrival estimate shifts expiry by +120m
        val delayed = baseFlight().copy(
            departure = baseFlight().departure!!.copy(revisedUtc = "2026-10-09T14:00:00Z"),
        )
        assertEquals(arrPlan + 120 * 60_000L + 86_400_000L, previewLinkExpiry(delayed, refNow))

        // Actual arrival takes precedence
        val landed = delayed.copy(
            arrival = delayed.arrival!!.copy(actualUtc = "2026-10-10T00:30:00Z"),
        )
        assertEquals(arrPlan + 30 * 60_000L + 86_400_000L, previewLinkExpiry(landed, refNow))

        // Delay beyond 7 days clamps to arrPlan + 7 days
        val hugeDelay = baseFlight().copy(
            departure = baseFlight().departure!!.copy(revisedUtc = "2026-10-20T12:00:00Z"),
        )
        assertEquals(arrPlan + 7L * 86_400_000L, previewLinkExpiry(hugeDelay, refNow))

        // Far-future flight clamps to now + 31 days
        val farNow = depPlan - 40L * 86_400_000L
        assertEquals(farNow + 31L * 86_400_000L, previewLinkExpiry(baseFlight(), farNow))
    }

    @Test
    fun c05ClientPublishMessagesLocalizedAcrossAll10Languages() {
        val prevLocale = appLanguageLocale
        val tags = listOf("ru", "en", "de", "es", "hr", "bs", "sr-Latn", "sr", "bs-ME", "sr-ME")
        try {
            for (status in ClientPublishStatus.values()) {
                appLanguageLocale = Locale.forLanguageTag("en")
                val enMsg = clientPublishMessage(status)
                for (tag in tags) {
                    appLanguageLocale = Locale.forLanguageTag(tag)
                    val localized = clientPublishMessage(status)
                    assertTrue("Empty message for $status/$tag", localized.isNotBlank())
                    if (tag !in setOf("ru", "sr", "sr-ME")) {
                        assertFalse("Cyrillic leaked in $status/$tag: $localized", Regex("[А-Яа-яЁё]").containsMatchIn(localized))
                    }
                    if (tag != "en") {
                        assertNotEquals("EN fallback in $status/$tag", enMsg, localized)
                    }
                }
            }
        } finally {
            appLanguageLocale = prevLocale
        }
    }
}
