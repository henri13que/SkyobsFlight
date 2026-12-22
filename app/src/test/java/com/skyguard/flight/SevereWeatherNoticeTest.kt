package com.skyguard.flight

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SevereWeatherNoticeTest {
    @Test
    fun formatsHazardsInPlainRussianWithoutRawMetar() {
        val ap = AirportMonitorState(
            iata = "SVO",
            icao = "UUEE",
            cityName = "Москва",
            weatherSeverity = WeatherSeverity.SEVERE,
            metarRaw = "UUEE 221630Z 24015G25KT 0600 +SN FZFG OVC002 M05/M06 Q0998",
            phenomena = "+SN FZFG",
            windMs = 12,
            gustMs = 22,
            visibilityMeters = 600,
            cloudCeilingMeters = 60,
            temperatureC = -5,
        )
        val text = formatSevereWeatherNoticeRu(ap)
        assertFalse(text.contains("UUEE"))
        assertFalse(text.contains("FZFG"))
        assertTrue(text.contains("Сильный снег"))
        assertTrue(text.contains("ледяной туман", ignoreCase = true))
        assertTrue(text.contains("порывы до 22 м/с"))
        assertTrue(text.contains("600 м"))
        assertTrue(text.contains("~60 м"))
        assertTrue(text.contains("противообледенительная"))
    }
}
