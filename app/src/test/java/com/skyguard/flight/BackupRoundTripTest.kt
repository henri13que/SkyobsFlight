package com.skyguard.flight

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BackupRoundTripTest {
    private val gson = Gson()

    @Test
    fun sanitizeFlightsDeduplicatesByLegKeyKeepingNewest() {
        val dep = FlightEndpoint(iata = "IST", scheduled = "2026-12-23T15:20:00+03:00")
        val arr = FlightEndpoint(iata = "JFK", scheduled = "2026-12-23T18:20:00-05:00")
        val older = TrackedFlight(id = "f1", flightNumber = "TK1", date = "2026-12-23", departure = dep, arrival = arr, lastUpdated = 100L)
        val newer = TrackedFlight(id = "f2", flightNumber = "TK1", date = "2026-12-23", departure = dep, arrival = arr, lastUpdated = 500L)
        val other = TrackedFlight(
            id = "f3",
            flightNumber = "TK414",
            date = "2026-12-24",
            departure = FlightEndpoint(iata = "VKO", scheduled = "2026-12-24T12:00:00+03:00"),
            arrival = FlightEndpoint(iata = "IST", scheduled = "2026-12-24T16:00:00+03:00"),
            lastUpdated = 200L,
        )

        val cleaned = BackupSanitizer.sanitizeFlights(listOf(older, newer, other))
        assertNotNull(cleaned)
        assertEquals(2, cleaned!!.size)
        assertEquals(listOf("f2", "f3"), cleaned.map { it.id })
    }

    @Test
    fun sanitizePassesPreservesBlankRawValueWhenIdentityExistsAndDeduplicates() {
        val manualPass = BoardingPass(
            id = "p-manual",
            rawValue = "",
            flightNumber = "TK1",
            fromIata = "IST",
            toIata = "JFK",
            source = "Вручную",
        )
        val duplicate = manualPass.copy(seat = "12A")
        val qrPass = BoardingPass(id = "p-qr", rawValue = "M1TEST", flightNumber = "SU100", source = "Камера")
        val broken = BoardingPass(id = "p-bad", rawValue = "", flightNumber = null, fromIata = null, toIata = null)

        val result = BackupSanitizer.sanitizePasses(listOf(manualPass, duplicate, qrPass, broken))
        assertNotNull(result)
        assertEquals(listOf("p-manual", "p-qr"), result!!.map { it.id })
    }

    @Test
    fun sanitizePassesKeepsEveryPassWithContent() {
        val passes = listOf(
            BoardingPass(id = "seat", rawValue = "", seat = "12A"),
            BoardingPass(id = "pnr", rawValue = "", pnr = "ABC123"),
            BoardingPass(id = "ticket", rawValue = "", pkPassTitle = "Aeroexpress"),
        )
        assertEquals(listOf("seat", "pnr", "ticket"), BackupSanitizer.sanitizePasses(passes)!!.map { it.id })

        val withoutCode = gson.fromJson("{\"id\":\"old\",\"flightNumber\":\"TK1\"}", BoardingPass::class.java)
        assertEquals("", BackupSanitizer.sanitizePasses(listOf(withoutCode))!!.single().rawValue)
    }

    @Test
    fun sanitizePassesRejectsAllInvalidNonEmptyList() {
        val broken = BoardingPass(id = "", rawValue = "", flightNumber = null)
        assertNull(BackupSanitizer.sanitizePasses(listOf(broken)))
    }

    @Test
    fun sanitizeLoungesDropsMalformedAndDuplicateEntries() {
        val valid = ProfileLoungeCode(id = "l1", service = "LoungeKey", rawValue = "QR1", format = BarcodeDisplayFormat.QR)
        val dup = valid.copy(rawValue = "QR2")
        val bad = ProfileLoungeCode(id = "l2", service = "", rawValue = "QR3", format = BarcodeDisplayFormat.QR)
        val json = gson.toJson(listOf(valid, dup, bad))
        val parsed = gson.fromJson(json, Array<ProfileLoungeCode>::class.java).toList()

        val result = BackupSanitizer.sanitizeLounges(parsed)
        assertEquals(1, result!!.size)
        assertEquals("QR1", result[0].rawValue)
    }
}
