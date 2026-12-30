package com.skyguard.flight

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SeatHintLocaleTest {
    private val before = Locale.getDefault()

    @After
    fun restore() = Locale.setDefault(before)

    @Test
    fun `SeatHint describe localizes position, side, sun and aircraft across all 10 locales`() {
        val locales = listOf(
            "ru" to "окно",
            "en" to "window",
            "de" to "Fenster",
            "es" to "ventanilla",
            "hr" to "prozor",
            "bs" to "prozor",
            "cnr-Latn" to "prozor",
            "cnr-Cyrl" to "прозор",
            "sr-Latn" to "prozor",
            "sr" to "прозор",
        )
        val dayMs = 1782032400000L // 2026-06-21T09:00:00Z
        val cyrillic = Regex("[а-яА-ЯёЁ]")
        for ((tag, expectedWindow) in locales) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            val out = SeatHint.describe(
                seat = "14A",
                fromLat = 55.97,
                fromLon = 37.41,
                toLat = 41.27,
                toLon = 28.75,
                depInstantMs = dayMs,
                aircraftModel = "Airbus A321",
                aircraftReg = "VP-BZZ",
            )
            assertNotNull("null seat hint for $tag", out)
            assertTrue("$tag expected '$expectedWindow' in: $out", out!!.contains(expectedWindow))
            if (tag !in setOf("ru", "sr", "cnr-Cyrl")) {
                assertFalse("$tag leaked Cyrillic: $out", cyrillic.containsMatchIn(out))
            }
            if (tag != "en") {
                assertFalse("$tag leaked English 'left side': $out", out.contains("left side"))
                assertFalse("$tag leaked English 'confirmed:': $out", out.contains("confirmed:"))
            }
        }
    }
}
