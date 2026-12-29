package com.skyguard.flight

import org.junit.Assert.assertEquals
import org.junit.Test

class VisaAvailabilityTest {
    @Test fun supportedLanguagesOnly() {
        for (lang in listOf("ru", "en", "hr", "bs", "sr", "sr-Latn", "cnr-Cyrl", "cnr-Latn", "de", "es", "fr")) {
            assertEquals(lang, lang in setOf("ru", "en"), visaAvailable(lang))
        }
    }
}
