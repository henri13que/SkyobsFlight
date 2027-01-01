package com.skyguard.flight

import com.google.gson.JsonParser
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class SkyLinkTest {
    @Test fun airportVariantsAndConflicts() {
        val ports = AirportSnapshot.parse(java.io.File("src/main/assets/airport-registry-2026-12.txt").readLines().asSequence())
        fun port(code: String) = ports.singleOrNull { it.iata == code || it.icao == code }
        fun resolve(raw: String) = skyLinkAirport(JsonParser.parseString(raw).asJsonObject, ::port)?.iata
        assertEquals("JFK", resolve("""{"airport":"New York (JFK)"}"""))
        assertEquals("IST", resolve("""{"airport":"IST / LTFM"}"""))
        assertEquals("BEG", resolve("""{"airport":{"icao":"LYBE"}}"""))
        assertEquals("JFK", resolve("""{"airport":"New York","airport_iata":"JFK"}"""))
        assertNull(resolve("""{"airport":"JFK","icao":"LYBE"}"""))
        assertEquals("JFK", resolve("""{"airport":"New York (JFK / KJFK)"}"""))
        assertEquals("IST", resolve("""{"airport":"LTFM — Istanbul"}"""))
        assertEquals("JFK", resolve("""{"airport":"JFK KJFK"}"""))
        assertNull(resolve("""{"airport":"New York (JFK / LYBE)"}"""))
        assertEquals("KJFK → airport=#8,airport_full=∅", skyLinkRouteHint(JsonParser.parseString(
            """{"departure":{"airport":"KJFK"},"arrival":{"airport":"New York"},"key":"ignored"}"""
        ).asJsonObject))
        assertEquals("JFK",resolve("""{"airport":"New York, John F. Kennedy Intl Airport"}"""))
        assertEquals("IST",resolve("""{"airport":"İstanbul Havalimanı"}"""))
        assertNull(resolve("""{"airport":"New York"}"""))
    }

    @Test fun rejectedSuccessHasAnExplicitReason() {
        fun check(raw: String, expected: String) {
            var reason = ""
            val item = skyLinkFlight(JsonParser.parseString(raw).asJsonObject, "BA123", "2026-12-31", null, now,
                rejected = { reason = it }) { code ->
                if (code == "XXXX") null else AirportEntry(if (code == "EGLL") "LHR" else "FRA", code,
                    "", "", "", "", "", 0.0, 0.0, timeZoneId = "UTC")
            }
            assertNull(item)
            assertEquals(expected, reason)
        }
        check(sample.replace("31 Dec","30 Dec"), "date")
        check(sample.replace("23:30","--"), "time")
        check(sample.replace("BA 123","BA 128"), "number")
        check(sample.replace("EGLL","XXXX"), "route")
        check("{}", "format")
        assertNotNull(parse("""{"data":$sample}""".replace("31 Dec","31 Dec 2026")))
    }

    @Test fun shortIataLookupAndLocalDepartureDate() {
        for (raw in listOf("tk2", "TK 0002", "THY002", "TK-2")) assertEquals("TK2", skyLinkNumber(raw))
        assertEquals("S7123", skyLinkNumber("S70123"))
        assertNull(skyLinkNumber("TK0"))
        val response = JsonParser.parseString("""{"flight_number":"TK 2","status":"Scheduled",
            "departure":{"airport":"KJFK","scheduled_date":"31 DEC","scheduled_time":"19:30"},
            "arrival":{"airport":"LTFM","scheduled_date":"01-01-2027","scheduled_time":"13:00"}}""").asJsonObject
        fun result(day: String) = skyLinkFlight(response, "TK0002", day, "JFK" to "IST", now) {
            val jfk = it == "KJFK"
            AirportEntry(if (jfk) "JFK" else "IST", it, "", "", "", "", "", 0.0, 0.0,
                timeZoneId = if (jfk) "America/New_York" else "Europe/Istanbul")
        }
        assertEquals("TK0002", result("2026-12-31")?.flightNumber)
        assertEquals("2027-01-01T00:30:00Z", result("2026-12-31")?.departure?.scheduledInstant.toString())
        assertNull(result("2027-01-01"))
    }

    private val now = Instant.parse("2027-01-01T00:00:00Z").toEpochMilli()
    private val sample = """{"flight_number":"BA 123","status":"Boarding",
        "departure":{"airport":"EGLL","scheduled_date":"31 Dec","scheduled_time":"23:30","actual_date":"31 Dec","actual_time":"23:40","gate":"B3"},
        "arrival":{"airport":"EDDF","scheduled_date":"1 Jan","scheduled_time":"02:00","baggage":"2"}}"""

    private fun parse(raw: String) = skyLinkFlight(JsonParser.parseString(raw).asJsonObject, "BA123", "2026-12-31", "LHR" to "FRA", now) {
        val origin = it == "EGLL"
        AirportEntry(if (origin) "LHR" else "FRA", it, "", "", "", "", "", 0.0, 0.0,
            timeZoneId = if (origin) "Europe/London" else "Europe/Berlin")
    }

    @Test fun phaseAndIdentity() {
        val item = requireNotNull(parse(sample))
        assertEquals(FlightStatus.BOARDING, item.status)
        assertEquals("B3", item.departure?.gate)
        assertEquals("2", item.arrival?.baggageBelt)
        assertNull(item.departure?.actualInstant)
        assertEquals("2027-01-01T01:00:00Z", item.arrival?.scheduledInstant.toString())
        assertNull(parse(sample.replace("BA 123", "BA 124")))
        assertNull(parse(sample.replace("31 Dec", "30 Dec")))
        assertNull(parse(sample.replace("EDDF", "EGLL")))
        assertNull(parse(sample.replace("Boarding", "Diverted"))?.arrival?.baggageBelt)
        assertEquals("gate", skyLinkStage(now, now + 3600000, null, false, null, null))
        assertNull(skyLinkStage(now, now + 3600000, null, false, "A2", null))
        assertNull(skyLinkStage(now, now - 3600000, now + 3600000, true, null, null))
        assertEquals("arrival", skyLinkStage(now, null, now + 60000, true, null, null))
        assertEquals("belt", skyLinkStage(now, null, now - 60000, true, null, null))
        val reg = JsonParser.parseString("""{"found":true,"aircraft":{"registration":"G-ABCD","icao24":"40621d"}}""").asJsonObject
        assertEquals("40621d", skyLinkAircraftHex(reg,"GABCD"))
        assertNull(skyLinkAircraftHex(reg,"GABCE"))
    }

    @Test fun statusAndLocalClock() {
        val airborne = requireNotNull(parse(sample.replace("Boarding", "En Route")))
        assertEquals(FlightStatus.EN_ROUTE, airborne.status)
        assertEquals("2026-12-31T23:40:00Z", airborne.departure?.actualInstant.toString())
        assertNull(airborne.arrival?.actualInstant)
        assertNull(parse(sample.replace("Boarding", "Unrecognized"))?.departure?.actualInstant)
        val repeatedHour = sample.replace("31 Dec", "25 Oct").replace("1 Jan", "25 Oct").replace("23:30", "01:30")
        assertNull(skyLinkFlight(JsonParser.parseString(repeatedHour).asJsonObject, "BA123", "2026-10-25", "LHR" to "FRA", now) {
            AirportEntry(if (it == "EGLL") "LHR" else "FRA", it, "", "", "", "", "", 0.0, 0.0, timeZoneId = "Europe/London")
        })
    }

    @Test fun quotaAndBackup() {
        val prefs = RequestBudgetTest.MemoryPreferences()
        val budget = RequestBudgetInterceptor(prefs, prefs)
        budget.setQuotaSettings("skylink", 2, 0, null)
        assertTrue(budget.reserveSkyLink(now))
        assertFalse(budget.skyLinkAvailable(now + 999))
        assertTrue(budget.skyLinkAvailable(now + 1000))
        assertFalse(budget.reserveSkyLink(now+999))
        assertTrue(budget.reserveSkyLink(now+1000))
        assertFalse(budget.skyLinkAvailable(now + 2000))
        assertFalse(RequestBudgetInterceptor(prefs, prefs).reserveSkyLink(now+SKY_LINK_WINDOW-1))
        assertTrue(budget.reserveSkyLink(now+SKY_LINK_WINDOW))
        val base = ApiKeys("", "")
        val keys = base.copy(skyLinkKey = "synthetic-test")
        assertEquals("synthetic-test", ApiKeysBackup.applyImported(base, ApiKeysBackup.exportMap(keys)).skyLinkKey)
        assertEquals("", keys.forModules(emptySet(), false).skyLinkKey)
        assertEquals("synthetic-test", Edition.keys(keys, true).skyLinkKey)
    }

    @Test fun fullEnglishAirportTitlesWithoutCodesResolveUnambiguously() {
        val depLed = JsonParser.parseString("""{"airport":"Saint Petersburg Pulk","airport_full":"Saint Petersburg Pulkovo Airport"}""").asJsonObject
        val arrSvo = JsonParser.parseString("""{"airport":"Sheremetyevo","airport_full":"Moscow Sheremetyevo International Airport"}""").asJsonObject
        val arrUus = JsonParser.parseString("""{"airport":"Yuzhno-Sakhalinsk Airp","airport_full":"Yuzhno-Sakhalinsk Khomutovo Airport"}""").asJsonObject
        val ambiguousCity = JsonParser.parseString("""{"airport":"New York"}""").asJsonObject
        val lookup: (String) -> AirportEntry? = { code -> AviationRegistry.findAirport(code.takeIf { it.length == 3 }, code.takeIf { it.length == 4 }, null) }
        assertEquals("LED", skyLinkAirport(depLed, lookup)?.iata)
        assertEquals("SVO", skyLinkAirport(arrSvo, lookup)?.iata)
        assertEquals("UUS", skyLinkAirport(arrUus, lookup)?.iata)
        assertNull(skyLinkAirport(ambiguousCity, lookup))
    }
}
