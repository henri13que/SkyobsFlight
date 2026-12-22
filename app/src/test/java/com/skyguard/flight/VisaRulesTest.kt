package com.skyguard.flight

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisaRulesTest {

    private fun loadAsset(): VisaRulesCatalog {
        val file = listOf(
            File("src/main/assets/visa-rules.json"),
            File("app/src/main/assets/visa-rules.json"),
        ).first { it.exists() }
        return VisaRules.parseJson(file.readText(Charsets.UTF_8))
    }

    @Test
    fun assetCoversAll47CountriesAndRespectsOptionARules() {
        val catalog = loadAsset()
        assertTrue(catalog.rules.size >= 47)
        val today = LocalDate.of(2026, 12, 22)

        val ruBio = DocsProfile(setOf("RU"), RuPassportType.BIOMETRIC, "2030-05", emptySet())
        val tr = VisaRules.evaluateDestination(ruBio, "TR", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.OK, tr.level)
        assertTrue(tr.caution.contains("исключительно к прямому въезду"))

        val fr5y = VisaRules.evaluateDestination(
            DocsProfile(setOf("RU"), RuPassportType.NON_BIOMETRIC, "2028-01", setOf("SCHENGEN")),
            "FR",
            "2026-12-25",
            catalog,
            today,
        )!!
        assertEquals(VisaCheckLevel.ERROR, fr5y.level)
        assertTrue(fr5y.detail.contains("5-летний"))

        val staleTr = VisaRules.evaluateDestination(ruBio, "TR", "2027-10-01", catalog, LocalDate.of(2027, 10, 1))!!
        assertTrue(staleTr.stale)
        assertEquals(VisaCheckLevel.WARN, staleTr.level)
    }

    @Test
    fun transitChecksSchengenTwoStopsAndNonTwovHubs() {
        val catalog = loadAsset()
        val noVisas = DocsProfile(setOf("RU"), RuPassportType.BIOMETRIC, "2030-05", emptySet())

        val schengen = VisaRules.evaluateTransit(noVisas, "TR", "FRA", "DE", "FRA", "DE", "MX", catalog)!!
        assertEquals(VisaCheckLevel.ERROR, schengen.level)
        assertTrue(schengen.detail.contains("Шенген"))

        val twoStops = VisaRules.evaluateTransit(noVisas, "DE", "CDG", "FR", "ORY", "FR", "MX", catalog)!!
        assertEquals(VisaCheckLevel.ERROR, twoStops.level)
        assertTrue(twoStops.detail.contains("Две остановки в Шенгене"))
        assertTrue(twoStops.detail.contains("Смена аэропорта"))

        val us = VisaRules.evaluateTransit(noVisas, "TR", "JFK", "US", "JFK", "US", "MX", catalog)!!
        assertEquals(VisaCheckLevel.ERROR, us.level)

        val gbExempt = VisaRules.evaluateTransit(noVisas.copy(visas = setOf("US")), "TR", "LHR", "GB", "LHR", "GB", "MX", catalog)
        assertNull(gbExempt)

        val cn = VisaRules.evaluateTransit(noVisas, "TR", "PEK", "CN", "PEK", "CN", "MX", catalog)
        assertNotNull(cn)
        assertEquals(VisaCheckLevel.WARN, cn!!.level)
    }
}
