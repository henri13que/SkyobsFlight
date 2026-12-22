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
    fun assetCovers67VerifiedRulesAndRespectsOptionARules() {
        val catalog = loadAsset()
        assertTrue(catalog.rules.size >= 67)
        val today = LocalDate.of(2026, 12, 22)

        val ruBio = DocsProfile(setOf("RU"), RuPassportType.BIOMETRIC, "2030-05", emptySet())
        val ro5y = VisaRules.evaluateDestination(
            ruBio.copy(ruPassportType = RuPassportType.NON_BIOMETRIC, visas = setOf("SCHENGEN")),
            "RO",
            "2026-12-25",
            catalog,
            today,
        )!!
        assertEquals(VisaCheckLevel.ERROR, ro5y.level)
        assertTrue(ro5y.detail.contains("5-летний"))

        val pfWithSchengen = VisaRules.evaluateDestination(ruBio.copy(visas = setOf("SCHENGEN")), "PF", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.ERROR, pfWithSchengen.level)

        val pg = VisaRules.evaluateDestination(ruBio, "PG", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.WARN, pg.level)
        assertTrue(pg.detail.contains("PNGDAC"))

        val cu = VisaRules.evaluateDestination(ruBio, "CU", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.OK, cu.level)
        assertTrue(cu.detail.contains("D'Viajeros"))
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

        val de5y = VisaRules.evaluateDestination(
            DocsProfile(setOf("RU"), RuPassportType.NON_BIOMETRIC, "2028-01", setOf("SCHENGEN")),
            "DE",
            "2026-12-25",
            catalog,
            today,
        )!!
        assertEquals(VisaCheckLevel.ERROR, de5y.level)
        assertTrue(de5y.detail.contains("5-летний"))

        val meNoVisa = VisaRules.evaluateDestination(ruBio, "ME", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.ERROR, meNoVisa.level)
        val meWithUs = VisaRules.evaluateDestination(ruBio.copy(visas = setOf("US")), "ME", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.WARN, meWithUs.level)
        assertEquals("По вашей визе*", meWithUs.badge)

        val th = VisaRules.evaluateDestination(ruBio, "TH", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.OK, th.level)
        assertTrue(th.badge.contains("30 дн."))
        assertTrue(th.detail.contains("TDAC"))

        val cn = VisaRules.evaluateDestination(ruBio, "CN", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.OK, cn.level)
        assertTrue(cn.badge.contains("30 дн."))

        val alNoVisa = VisaRules.evaluateDestination(ruBio, "AL", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.WARN, alNoVisa.level)
        assertEquals("Нужна e-Visa / ETA", alNoVisa.badge)
        val alWithSchengen = VisaRules.evaluateDestination(ruBio.copy(visas = setOf("SCHENGEN")), "AL", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.WARN, alWithSchengen.level)
        assertEquals("По вашей визе*", alWithSchengen.badge)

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
