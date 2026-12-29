package com.skyguard.flight

import com.skyguard.flight.ui.airportDecimal
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class AirportDecimalTest {
    @Test fun airportReadingsFollowSelectedLocale() {
        for (tag in listOf("en","ru","sr","sr-ME","sr-Latn","bs-ME","bs","hr","de","es")) {
            val locale = Locale.forLanguageTag(tag)
            assertEquals(tag, if (tag == "en") "2.9" else "2,9", airportDecimal(2.9, locale))
            assertEquals(tag, if (tag == "en") "0.4" else "0,4", airportDecimal(0.4, locale))
        }
    }
}
