package com.skyguard.flight

import com.skyguard.flight.ui.mainPhenomenon
import com.skyguard.flight.ui.signalAgeLabel
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class FlightWeatherLanguageTest {
    @Test fun storedWeatherFollowsSelectedLanguage() {
        val before = appLanguageLocale
        try {
            for (tag in listOf("sr", "sr-ME", "bs-ME", "sr-Latn", "de", "es", "hr", "bs", "ru", "en")) {
                appLanguageLocale = Locale.forLanguageTag(tag)
                val line = arrivalLine("К прилёту · 29.12 15:00 · -11 °C · осадки 0% · ветер 1 м/с")
                assertEquals(tag, line, arrivalLine("On arrival · 29.12 15:00 · -11 °C · rain 0% · wind 1 m/s"))
                assertTrue(tag, line.contains("15:00 · -11 °C") && line.contains("0%"))
                val snow = mainPhenomenon("Небольшой снег, дымка")
                val clouds = mainPhenomenon("Переменная облачность")
                assertTrue(WuWeatherUtils.localizeWeatherText("Небольшой снег, дымка")!!.startsWith("$snow,"))
                assertEquals(tag, WuWeatherUtils.weatherCodeLabel(71), snow)
                assertEquals(tag, WuWeatherUtils.weatherCodeLabel(2), clouds)
                val caption = tr("Схема · не трек", "Route map · not live track")
                if (tag != "ru") assertFalse(tag, listOf("Схема", "К прилёту", "ветер", "осадки").any { it in caption + line })
                assertTrue(signalAgeLabel(0, 61 * 60000L).contains("1"))
                if (tag == "sr-Latn") {
                    assertEquals("Slab sneg", snow)
                    assertEquals("Delimično oblačno", clouds)
                    assertTrue(line.startsWith("Pri dolasku") && line.endsWith("Padavine 0% · Vetar 1 m/s"))
                    assertTrue(caption.startsWith("Šema rute"))
                }
            }
        } finally { appLanguageLocale = before }
    }
}
