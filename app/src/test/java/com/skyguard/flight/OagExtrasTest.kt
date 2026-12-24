package com.skyguard.flight

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.util.concurrent.TimeUnit

class OagExtrasTest {
    @After fun clear() = OagCodeBook.clearForTest()

    private val now = Instant.parse("2027-01-10T04:00:00Z").toEpochMilli()

    private fun leg(number: String, from: String, to: String, dep: String, arr: String, estimated: String? = null, actual: String? = null) =
        TrackedFlight(id = number, flightNumber = number, date = "2027-01-10",
            departure = FlightEndpoint(iata = from, scheduledUtc = dep, actualUtc = actual),
            arrival = FlightEndpoint(iata = to, scheduledUtc = arr, revisedUtc = estimated),
        ).let { TripLegView(TripFlightRef.fromFlight(it), it, emptyList()) }

    private val first = leg("AF1141", "LED", "CDG", "2027-01-10T06:00:00Z", "2027-01-10T09:30:00Z")
    private val second = leg("AF0006", "CDG", "JFK", "2027-01-10T11:00:00Z", "2027-01-10T19:20:00Z")
    private fun pair(a: TripLegView = first, b: TripLegView = second) = OagPair.of(a, b, tripConnection(a, b, null, now))

    private fun row(n1: Int, n2: Int, gap: Int, dep: String = "09:00:00", arr: String = "14:20:00", via: String = "CDG", days: Int = 0,
        c1: String = "AF", c2: String = "AF", shared: String = "[]") = """
        {"departure":{"airport":{"iata":"LED"}},"arrivalIntervalDays":$days,"elapsedTime":800,"isSelfConnection":false,
         "leg1":{"departure":{"airport":{"iata":"LED"},"localTime":"$dep"},"arrival":{"airport":{"iata":"$via"},"localTime":"10:30:00"},
           "carrierCode":{"iata":"$c1"},"flightNumber":$n1,"arrivalIntervalDays":"0","connectionTime":$gap,"mctStatus":"II"},
         "leg2":{"departure":{"airport":{"iata":"$via"},"localTime":"12:00:00"},"arrival":{"airport":{"iata":"JFK"},"localTime":"$arr"},
           "carrierCode":{"iata":"$c2"},"flightNumber":$n2,"connectionTime":null,"codeshare":{"comments010":$shared,"comment050":null}}}"""
    private fun parse(vararg rows: String) =
        Gson().fromJson("{\"data\":[${rows.joinToString(",")}],\"paging\":{\"limit\":10,\"totalCount\":1,\"totalPages\":1,\"next\":\"\"}}", OagConnectionsResponse::class.java)

    @Test fun `pair is read from the card and round trips are skipped`() {
        val pair = requireNotNull(pair())
        assertEquals("2027-01-10", pair.date)
        assertEquals("CDG", pair.via)
        assertEquals(6, pair.second.number)
        assertEquals(90L, pair.plannedMinutes)
        assertNull(pair(b = leg("AF1140", "CDG", "LED", "2027-01-10T11:00:00Z", "2027-01-10T14:00:00Z")))
        assertEquals("CDG,ORY", pair(b = leg("AF6", "ORY", "JFK", "2027-01-10T13:00:00Z", "2027-01-10T21:00:00Z"))?.via)
    }

    @Test fun `only the same two flights confirm a connection`() {
        val pair = requireNotNull(pair())
        fun ok(json: String) = requireNotNull(parse(json).data?.single()).matches(pair)
        assertTrue(ok(row(1141, 6, 90)))
        assertTrue("small schedule shift", ok(row(1141, 6, 70)))
        assertFalse("another day's flight", ok(row(1141, 6, 1400)))
        assertFalse(ok(row(1141, 8, 90)))
        assertFalse(ok(row(1141, 6, 90, via = "AMS")))
        assertTrue("codeshare", ok(row(1141, 100, 90, c2 = "DL", shared = "[\"AF 0006\",\"KL 3006\"]")))
        assertFalse(ok(row(1141, 100, 90, c2 = "DL", shared = "[\"AF 0061\"]")))
        assertFalse("empty row", OagConnection().matches(pair))
    }

    @Test fun `before departure any later route of the day is an option`() {
        val pair = requireNotNull(pair())
        val rows = parse(row(1141, 6, 90), row(1141, 8, 45), row(1141, 10, 240, arr = "17:00:00"),
            row(1, 2, 50, via = "AMS", arr = "15:00:00", c1 = "KL", c2 = "KL"), row(3, 4, 50, dep = "06:30:00"),
            row(5, 6, 600, arr = "01:00:00", days = 1)).data.orEmpty()
        val options = oagOptions(rows, pair, OagOptionSearch(false, 60, "Europe/Moscow"), now)
        // 04:00Z = 07:00 в Петербурге: рейс в 06:30 уже ушёл. Своя пара и слишком короткая пересадка не предлагаются.
        assertEquals(listOf("AF 2", "AF 10", "AF 6").map { it.substringAfter(' ') }, options.map { it.second.substringAfter(' ') })
        assertEquals("AMS", options.first().via)
        assertEquals("15:00", options.first().arrives)
        assertEquals(1, options.last().arrivalDays)
    }

    @Test fun `after departure only the second flight can change`() {
        val pair = requireNotNull(pair())
        val rows = parse(row(1141, 8, 120), row(1141, 10, 240), row(1143, 10, 300)).data.orEmpty()
        assertEquals(listOf("AF 10"), oagOptions(rows, pair, OagOptionSearch(true, 180, "Europe/Moscow"), now).map { it.second })
    }

    @Test fun `delay raises the required gap`() {
        val late = leg("AF1141", "LED", "CDG", "2027-01-10T06:00:00Z", "2027-01-10T09:30:00Z", estimated = "2027-01-10T10:40:00Z")
        val info = tripConnection(late, second, null, now)
        val search = OagOptionSearch.of(late, info, now)
        assertEquals(70L + requireNotNull(info.mct).minutes, search.minimumMinutes)
        assertFalse(search.departed)
    }

    @Test fun `answers are reused while they are fresh`() {
        val day = TimeUnit.DAYS.toMillis(1)
        assertTrue(OagPairRecord(now, confirmed = true).checkIsFresh(now + 6 * day))
        assertFalse(OagPairRecord(now, confirmed = false).checkIsFresh(now + 2 * day))
        assertFalse(OagPairRecord().checkIsFresh(now))
        val search = OagOptionSearch(false, 60, null)
        val record = OagPairRecord(options = emptyList(), optionsAt = now, optionsMinimum = 60)
        assertTrue(record.optionsAreFresh(now, search))
        assertFalse(record.optionsAreFresh(now, search.copy(departed = true)))
        assertFalse(record.optionsAreFresh(now, search.copy(minimumMinutes = 120)))
        assertTrue(OagConnectionStore.parse("{\"a\":null,\"b\":{\"checkedAt\":5}}").keys == setOf("b"))
        assertTrue(OagConnectionStore.parse("broken").isEmpty())
    }

    @Test fun `next page cursor is taken from the link`() {
        assertEquals("abc=", OagPaging("https://api.oag.com/flight-connections/?version=v1&Cursor=abc%3D").nextCursor())
        assertEquals("x", OagPaging("/flight-connections?cursor=x").nextCursor())
        assertNull(OagPaging("").nextCursor())
        assertNull(OagPaging("https://api.oag.com/flight-connections/?version=v1").nextCursor())
    }

    @Test fun `master data fills only missing codes`() {
        val carrier = OagUnknownCode(OagCodeKind.CARRIER, "Q0")
        val body = """{"data":[{"code":{"iata":"Q0","icao":"QZZ"},"duplicateCarrier":false,"name":"Test Air Limited","alternativeName":{"iata":{"legal":"Test Air Limited","display":"dba Test Air"}}}]}"""
        val saved = readOagCode(carrier, JsonParser.parseString(body), now)
        assertEquals("Test Air", saved.name)
        assertNull("shared code", readOagCode(carrier, JsonParser.parseString(body.replace("false", "true")), now).name)
        assertNull("another code", readOagCode(carrier.copy(code = "Q9"), JsonParser.parseString(body), now).name)
        assertNull(readOagCode(carrier, null, now).name)
        assertNull(AviationRegistry.findAirline("Q0"))
        OagCodeBook.save(carrier, saved)
        assertEquals("Test Air", AviationRegistry.findAirline("Q0")?.nameEn)
        assertNotEquals("Test Air", AviationRegistry.findAirline("SU")?.nameEn)

        val port = OagUnknownCode(OagCodeKind.AIRPORT, "QQ9".replace('9', 'Q'))
        val single = """{"code":{"iata":"QQQ","icao":null},"name":"New Field","place":{"city":{"name":"Newtown"},"country":{"code":"US"},"latitude":{"decimalDegrees":10.5},"longitude":{"decimalDegrees":-20.25}}}"""
        OagCodeBook.save(port, readOagCode(port, JsonParser.parseString(single), now))
        assertEquals("Newtown", AviationRegistry.findAirport("QQQ")?.cityEn)
        assertEquals(-20.25, AviationRegistry.findAirport("QQQ")?.lon ?: 0.0, 0.0)

        val type = OagUnknownCode(OagCodeKind.AIRCRAFT, "Z99")
        val plane = """[{"code":{"iata":"Z99"},"specification":{"iata":{"manufacturer":{"name":"Airbus"},"model":"A999 Passenger"}}}]"""
        OagCodeBook.save(type, readOagCode(type, JsonParser.parseString(plane), now))
        assertEquals("Airbus A999 Passenger", first.flight?.copy(aircraftModel = "Z99")?.effectiveAircraftModel)
        assertEquals("Boeing 737-800", first.flight?.copy(aircraftModel = "Boeing 737-800")?.effectiveAircraftModel)
    }

    @Test fun `known codes and named airlines cost no requests`() {
        val flight = requireNotNull(first.flight)
        val none: (OagUnknownCode) -> Boolean = { false }
        // Здесь есть только встроенный короткий справочник, без CDG.
        val home = flight.copy(arrival = FlightEndpoint(iata = "IST"))
        assertEquals(emptyList<OagUnknownCode>(), unknownOagCodes(listOf(home), none, { false }))
        val odd = home.copy(flightNumber = "Q0123", departure = FlightEndpoint(iata = "QQQ"), aircraftModel = "Z99")
        assertEquals(listOf("CARRIER:Q0", "AIRPORT:QQQ", "AIRCRAFT:Z99"), unknownOagCodes(listOf(odd, odd), none, { false }).map { it.key })
        assertFalse(unknownOagCodes(listOf(odd.copy(airlineName = "Test Air")), none, { true }).any { it.kind != OagCodeKind.AIRPORT })
        assertTrue(unknownOagCodes(listOf(odd), { true }, { false }).isEmpty())
        val miss = OagUnknownCode(OagCodeKind.AIRPORT, "QQQ")
        OagCodeBook.save(miss, OagKnownCode(checkedAt = now))
        assertTrue(OagCodeBook.answered(miss, now + TimeUnit.DAYS.toMillis(29)))
        assertFalse(OagCodeBook.answered(miss, now + TimeUnit.DAYS.toMillis(31)))
        assertNull(AviationRegistry.findAirport("QQQ"))
    }
}
