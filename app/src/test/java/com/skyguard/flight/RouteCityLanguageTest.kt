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

    @Test fun centralEuropeanCitiesFollowAppLanguage() {
        val latin = "Beč" to "Minhen"
        val cyrillic = "Беч" to "Минхен"
        val names = mapOf(
            "ru" to ("Вена" to "Мюнхен"), "en" to ("Vienna" to "Munich"),
            "de" to ("Wien" to "München"), "es" to ("Viena" to "Múnich"),
            "hr" to ("Beč" to "München"), "bs" to latin, "sr-Latn" to latin, "bs-ME" to latin,
            "sr" to cyrillic, "sr-ME" to cyrillic,
        )
        names.forEach { (tag, expected) ->
            val locale = Locale.forLanguageTag(tag)
            assertEquals(tag, expected.first, localizedAirportLabel("Вена", "Vienna", locale))
            assertEquals(tag, expected.second, localizedAirportLabel("Мюнхен", "Munich", locale))
        }
    }
}
