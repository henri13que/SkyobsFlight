package com.skyguard.flight

import com.skyguard.flight.ui.computeTransparentTrimBounds
import com.skyguard.flight.ui.shouldTintCarrierMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarrierLogoTest {
    @Test
    fun transparentLogoIsTintable() {
        val w = 70
        val h = 70
        val tintable = shouldTintCarrierMark(w, h) { x, y ->
            if (x in 20..50 && y in 20..50) 255 else 0
        }
        assertTrue(tintable)
    }

    @Test
    fun opaqueRgbLogoIsNotTintable() {
        assertFalse(shouldTintCarrierMark(70, 70) { _, _ -> 255 })
    }

    @Test
    fun semiOpaqueCornerLogoIsNotTintable() {
        val tintable = shouldTintCarrierMark(70, 70) { x, y ->
            if ((x == 0 || x == 69) && (y == 0 || y == 69)) 115 else 255
        }
        assertFalse(tintable)
    }

    @Test
    fun fullBleedRoundedIconIsNotTintable() {
        val tintable = shouldTintCarrierMark(70, 70) { x, y ->
            val corner = (x < 2 || x > 67) && (y < 2 || y > 67)
            if (corner) 0 else 255
        }
        assertFalse(tintable)
    }

    @Test
    fun emptyImageIsNotTintable() {
        assertFalse(shouldTintCarrierMark(0, 70) { _, _ -> 0 })
        assertFalse(shouldTintCarrierMark(70, 0) { _, _ -> 0 })
    }

    @Test
    fun normalizesDisplayFlightNumbers() {
        assertEquals("TK414", displayFlightNumber("TK0414"))
        assertEquals("TK1", displayFlightNumber("TK0001"))
        assertEquals("AS361", displayFlightNumber("AS0361"))
        assertEquals("VS22", displayFlightNumber("VS0022"))
        assertEquals("FJ822", displayFlightNumber("FJ 0822"))
        assertEquals("UA1346", displayFlightNumber("UA1346"))
        assertEquals("W6123", displayFlightNumber("W60123"))
        assertEquals("5N123", displayFlightNumber("5N0123"))
        assertEquals("AFL12", displayFlightNumber("AFL0012"))
        assertEquals("TK0", displayFlightNumber("TK0000"))
        assertEquals("", displayFlightNumber(""))
    }

    @Test
    fun enrichesInternationalAndPacificAirportsInRussian() {
        fun raw(iata: String, icao: String, name: String, city: String, country: String) =
            AirportEntry(iata, icao, name, name, city, city, country, 0.0, 0.0)
        assertEquals("Гонолулу", AviationRegistry.withRussianAirportLabels(raw("HNL", "PHNL", "Daniel K Inouye", "Honolulu", "US")).cityRu)
        assertEquals("Нади", AviationRegistry.withRussianAirportLabels(raw("NAN", "NFFN", "Nadi", "Nadi", "FJ")).cityRu)
        assertEquals("Киритимати", AviationRegistry.withRussianAirportLabels(raw("CXI", "PLCH", "Cassidy", "Banana", "KI")).cityRu)
        assertEquals("Сан-Франциско", AviationRegistry.withRussianAirportLabels(raw("SFO", "KSFO", "San Francisco", "San Francisco", "US")).cityRu)
        assertEquals("Лос-Анджелес", AviationRegistry.withRussianAirportLabels(raw("LAX", "KLAX", "Los Angeles", "Los Angeles", "US")).cityRu)
        assertEquals("Нью-Йорк", AviationRegistry.withRussianAirportLabels(raw("EWR", "KEWR", "Newark", "Newark", "US")).cityRu)
        assertEquals("Вашингтон", AviationRegistry.withRussianAirportLabels(raw("DCA", "KDCA", "Reagan", "Washington", "US")).cityRu)
        assertEquals("Лондон", AviationRegistry.withRussianAirportLabels(raw("LHR", "EGLL", "Heathrow", "London", "GB")).cityRu)
    }

    @Test
    fun trimsTransparentMarginsOnWide200x200WordmarksOnly() {
        // Wide wordmark inside 200x200 transparent box (e.g. JU / AF / OS)
        val wide = computeTransparentTrimBounds(200, 200) { x, y ->
            if (x in 10..189 && y in 85..114) 255 else 0
        }
        assertTrue(wide != null)
        assertEquals(8, wide!!.x)
        assertEquals(83, wide.y)
        assertEquals(184, wide.width)
        assertEquals(34, wide.height)

        // Already filled emblem (e.g. EK) should not be cropped
        val square = computeTransparentTrimBounds(200, 200) { x, y ->
            if (x in 4..195 && y in 4..195) 255 else 0
        }
        assertEquals(null, square)
    }
}
