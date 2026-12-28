package com.skyguard.flight

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class JournalLocaleTest {
    @Test fun translatedDistanceAndCalendarUseAppLanguage() {
        val before = appLanguageLocale
        try {
            for (tag in listOf("sr", "sr-ME", "bs-ME", "sr-Latn", "de", "es", "hr", "bs", "ru", "en")) {
                appLanguageLocale = Locale.forLanguageTag(tag)
                for (pattern in listOf(tr("%,d км","%,d km"), tr("≈ %,d км","≈ %,d km"))) {
                    check(pattern.format(uiTextLocale(), 12345L).contains("345"))
                }
                if (tag == "sr" || tag == "sr-ME") {
                    assertEquals("sr", uiTextLocale().language)
                    assertEquals("Београд", cyrillicCity("Belgrade", "Белград"))
                    check(calendarMonths.first().startsWith("Ј"))
                }
            }
        } finally { appLanguageLocale = before }
    }
}
