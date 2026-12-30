package com.skyguard.flight

import com.skyguard.flight.ui.analyzeCarrierMarkArgb
import com.skyguard.flight.ui.carrierMarkNeedsLightBadge
import com.skyguard.flight.ui.computeTransparentTrimBounds
import com.skyguard.flight.ui.shouldTintCarrierMark
import com.skyguard.flight.ui.shouldTintCarrierMarkArgb
import androidx.compose.ui.graphics.Color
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

    @Test
    fun multicolorFilledTailLogosAreNeverFlattenedAndRedHeadersKeepWhiteText() {
        // Simulated Qantas / Virgin tail: red filled triangle with white interior graphic on transparent canvas
        val qfAnalysis = analyzeCarrierMarkArgb(64, 64) { x, y ->
            when {
                x !in 14..50 || y !in 12..52 -> 0x00000000
                x in 24..36 && y in 24..36 -> 0xFFFFFFFF.toInt() // white kangaroo / script interior
                else -> 0xFFD41322.toInt() // red tail fill
            }
        }
        assertFalse("White-on-red tail must not be monochrome-tinted", qfAnalysis.tintable)
        assertFalse(shouldTintCarrierMarkArgb(64, 64) { x, y ->
            when {
                x !in 14..50 || y !in 12..52 -> 0x00000000
                x in 24..36 && y in 24..36 -> 0xFFFFFFFF.toInt()
                else -> 0xFFD41322.toInt()
            }
        })
        assertTrue("Red tail on red Qantas header needs frosted porcelain badge", carrierMarkNeedsLightBadge(qfAnalysis, 0xD41322))
        assertFalse("Red tail on dark navy header does not clash", carrierMarkNeedsLightBadge(qfAnalysis, 0x06245E))

        // Uniform dark monochrome wordmark on transparent canvas remains tintable
        assertTrue(shouldTintCarrierMarkArgb(64, 64) { x, y ->
            if (x in 12..52 && y in 24..40) 0xFF05164D.toInt() else 0x00000000
        })

        // QF408 / LX / AA dark-red & metallic headers must use crisp white text; U2 orange & S7 lime keep dark ink
        val qfFlight = TrackedFlight("qf", "QF408", airlineName = "Qantas")
        val qfStyle = qfFlight.brandStyle(emptyMap())!!
        assertEquals(Color.White, qfStyle.foreground)
        assertEquals(false, qfStyle.knockoutLogo)

        val vsStyle = TrackedFlight("vs", "VS22", airlineName = "Virgin Atlantic").brandStyle(emptyMap())!!
        assertEquals(Color.White, vsStyle.foreground)
        assertEquals(false, vsStyle.knockoutLogo)

        val aaStyle = TrackedFlight("aa", "AA100", airlineName = "American Airlines").brandStyle(emptyMap())!!
        assertEquals(Color.White, aaStyle.foreground)

        val u2Style = TrackedFlight("u2", "U28501", airlineName = "easyJet").brandStyle(emptyMap())!!
        assertEquals(Color(0xFF0C1B2C), u2Style.foreground)
    }
}
