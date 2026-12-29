package com.skyguard.flight

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class RouteCityLanguageTest {
    @Test fun sameAirportUsesSelectedCityName() {
        val city = mapOf("ru" to "Москва", "en" to "Moscow", "de" to "Moskau", "es" to "Moscú",
            "hr" to "Moskva", "bs" to "Moskva", "sr-Latn" to "Moskva", "bs-ME" to "Moskva",
            "sr" to "Москва", "sr-ME" to "Москва")
        city.forEach { (tag, expected) ->
            assertEquals(tag, expected, localizedAirportLabel("Москва", "Moscow", Locale.forLanguageTag(tag)))
        }
    }
}
