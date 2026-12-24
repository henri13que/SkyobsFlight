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
    fun englishAppShowsVisaNotesInEnglish() {
        val catalog = loadAsset()
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.ENGLISH)
            val today = LocalDate.of(2026, 12, 24)
            val profile = DocsProfile(setOf("RU"), RuPassportType.BIOMETRIC, "2035-05", emptySet())
            catalog.rules.keys.forEach { key ->
                val result = VisaRules.evaluateDestination(profile, key.substringAfter("->"), "2026-12-25", catalog, today)
                assertTrue(key + ": " + result?.detail, result == null || result.detail.none { it in 'А'..'я' })
            }
            val turkey = VisaRules.evaluateDestination(profile, "TR", "2026-12-25", catalog, today)!!
            assertTrue(turkey.detail, turkey.detail.startsWith("Visa-free entry for up to 60 days per trip"))
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

    @Test
    fun assetCovers88VerifiedRulesAndRespectsOptionARules() {
        assertEquals(false, DocsProfile().enabled)
        val catalog = loadAsset()
        assertTrue(catalog.rules.size >= 88)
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

        val awWithUs = VisaRules.evaluateDestination(ruBio.copy(visas = setOf("US")), "AW", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.ERROR, awWithUs.level)
        val kyWithUs = VisaRules.evaluateDestination(ruBio.copy(visas = setOf("US")), "KY", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.ERROR, kyWithUs.level)
        val kn = VisaRules.evaluateDestination(ruBio, "KN", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.WARN, kn.level)
        assertTrue(kn.detail.contains("KN-eTA"))
        val ncWithSchengen = VisaRules.evaluateDestination(ruBio.copy(visas = setOf("SCHENGEN")), "NC", "2026-12-25", catalog, today)!!
        assertEquals(VisaCheckLevel.ERROR, ncWithSchengen.level)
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

        val esAtv = VisaRules.evaluateTransit(noVisas, "TR", "MAD", "ES", "MAD", "ES", "MX", catalog)!!
        assertEquals(VisaCheckLevel.ERROR, esAtv.level)
        assertTrue(esAtv.detail.contains("12 июля 2025"))

        val frFromTr = VisaRules.evaluateTransit(noVisas, "TR", "CDG", "FR", "CDG", "FR", "MX", catalog)!!
        assertEquals(VisaCheckLevel.ERROR, frFromTr.level)
        assertTrue(frFromTr.detail.contains("французская ATV"))

        assertTrue(catalog.transitHubs.size >= 25)
        val muc = VisaRules.evaluateTransit(noVisas.copy(ruPassportType = RuPassportType.NON_BIOMETRIC), "TR", "MUC", "DE", "MUC", "DE", "MX", catalog)!!
        assertEquals(VisaCheckLevel.ERROR, muc.level)
        assertTrue(muc.detail.contains("23:30–04:30"))
        assertTrue(muc.detail.contains("НЕ принимает 5-летний"))
        val prg = VisaRules.evaluateTransit(noVisas, "TR", "PRG", "CZ", "PRG", "CZ", "MX", catalog)!!
        assertEquals(VisaCheckLevel.ERROR, prg.level)
        assertTrue(prg.detail.contains("Отказ гарантирован"))
    }
}
