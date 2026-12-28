package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.Locale

class WeatherI18nTest {

    private fun withLocale(tag: String, block: () -> Unit) {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag(tag))
            block()
        } finally {
            Locale.setDefault(prev)
        }
    }

    @Test
    fun weatherCodeAndCachedRussianPrecipitationLocalizeForAllLatinLocales() {
        val cyrillic = Regex("[А-Яа-яЁё]")
        for (tag in listOf("en", "de", "es", "hr", "bs", "bs-ME", "sr-Latn")) {
            withLocale(tag) {
                for (code in listOf(0, 1, 2, 3, 45, 51, 56, 61, 63, 65, 66, 71, 73, 75, 77, 80, 85, 95, 96)) {
                    val label = WuWeatherUtils.weatherCodeLabel(code)
                    assertFalse("Leaked Cyrillic for $tag code=$code: $label", cyrillic.containsMatchIn(label))
                }
                val localized = WuWeatherUtils.localizeWeatherText("Снежные зерна")
                assertFalse("Leaked Cyrillic in localizeWeatherText($tag): $localized", cyrillic.containsMatchIn(localized.orEmpty()))
                val aqi = WuWeatherUtils.aqiLabel(15)
                assertFalse("Leaked Cyrillic in aqiLabel($tag): $aqi", cyrillic.containsMatchIn(aqi.orEmpty()))
            }
        }
        withLocale("en") {
            assertEquals("Snow grains", WuWeatherUtils.weatherCodeLabel(77))
            assertEquals("Snow grains", WuWeatherUtils.localizeWeatherText("Снежные зерна"))
            assertEquals("Good", WuWeatherUtils.aqiLabel(15))
        }
        withLocale("de") {
            assertEquals("Schneegriesel", WuWeatherUtils.weatherCodeLabel(77))
            assertEquals("Gut", WuWeatherUtils.aqiLabel(15))
        }
        withLocale("es") {
            assertEquals("Granos de nieve", WuWeatherUtils.weatherCodeLabel(77))
            assertEquals("Bueno", WuWeatherUtils.aqiLabel(15))
        }
    }
}
